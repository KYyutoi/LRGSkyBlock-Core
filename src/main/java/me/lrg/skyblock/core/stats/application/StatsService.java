package me.lrg.skyblock.core.stats.application;

import me.lrg.skyblock.core.infra.db.RepositoryException;
import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.infra.scheduling.GameScheduler;
import me.lrg.skyblock.core.stats.adapter.StatsRepository;
import me.lrg.skyblock.core.stats.domain.BaseStatsType;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatModifiers;
import me.lrg.skyblock.core.stats.domain.StatsCalculator;
import me.lrg.skyblock.core.stats.domain.StatsDefaults;
import me.lrg.skyblock.core.stats.domain.StatsLayer;
import me.lrg.skyblock.core.stats.domain.StatsLoadState;
import me.lrg.skyblock.core.stats.domain.StatsProfile;
import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * ステータスのセッションライフサイクル・キャッシュ・永続化を司るアプリケーションサービス。
 *
 * <p>旧 {@code StatsManager} の「キャッシュ/ロード/保存」半分と、旧
 * {@code StatsCalculationManager} のレイヤーAPIを引き継ぐ。プレイヤーごとの状態は
 * {@link Entry} 封印インターフェース({@link Loading}/{@link Loaded}/{@link Failed})として
 * 単一の {@link ConcurrentMap} に統一し、遷移の原子性で以下2つの旧バグを構造的に修正する。</p>
 *
 * <ul>
 *     <li><b>バグ7(ロードのTOCTOU)</b>: 「未ロードなら LOADING を置いて非同期ロード開始」を
 *         {@link ConcurrentMap#compute(Object, java.util.function.BiFunction) compute} 一発の
 *         原子操作にし、二重ロード({@code create} の重複INSERT)を不可能にする。</li>
 *     <li><b>バグ8(退出時保存とオートセーブの二重保存)</b>: 全保存経路(退出時・オートセーブ・
 *         シャットダウン)が同一の {@link #saving} in-flight ガードを通り、UUID単位で直列化する。</li>
 * </ul>
 *
 * <p>体力/マナ等のリソース値・属性適用は本サービスの責務ではない。ステータス変化時は
 * {@link #setStatsChangedCallback(Consumer) 配線されたコールバック} を発火し、bootstrap が
 * 束ねた適用処理(属性/リソース/アクションバー更新)へ通知する。</p>
 */
public final class StatsService {

    /** 保存リトライ回数(旧 {@code SAVE_RETRY_COUNT} を維持)。総試行回数は +1 の 3 回。 */
    private static final int SAVE_RETRY_COUNT = 2;

    private final GameScheduler scheduler;
    private final StatsRepository repository;
    private final Messages messages;
    private final Logger logger;

    private final ConcurrentMap<UUID, Entry> entries = new ConcurrentHashMap<>();

    /** 全保存経路共通の in-flight ガード。UUID が入っている間、その UUID の保存は1つだけ。 */
    private final Set<UUID> saving = ConcurrentHashMap.newKeySet();

    /** ステータス変化通知先。既定は no-op(bootstrap が {@link #setStatsChangedCallback} で差し替える)。 */
    private volatile Consumer<UUID> statsChangedCallback = uuid -> { };

    /**
     * @param scheduler  同期/非同期タスクの実行器
     * @param repository ステータス永続化リポジトリ
     * @param messages   ユーザー向け文字列カタログ
     * @param logger     ログ出力先
     */
    public StatsService(GameScheduler scheduler, StatsRepository repository, Messages messages, Logger logger) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    // --- セッションライフサイクル ---

    /**
     * ログイン時のロードを開始する。
     *
     * <p>「未ロード/失敗状態のときだけ LOADING を置く」判定を {@link ConcurrentMap#compute compute}
     * 一発で原子的に行うため(バグ7修正)、check-then-put の隙間が存在しない。既に LOADING/LOADED の
     * ときは何もしない。実際の非同期ロードは compute の外(このスレッドの状態確定後)で起動する。</p>
     *
     * @param player 対象プレイヤー
     */
    public void handleJoin(Player player) {
        Objects.requireNonNull(player, "player");

        UUID uuid = player.getUniqueId();
        boolean[] started = {false};

        entries.compute(uuid, (key, current) -> {
            if (current instanceof Loading || current instanceof Loaded) {
                return current;
            }
            started[0] = true;
            return new Loading();
        });

        if (started[0]) {
            scheduler.runAsync(() -> loadAsync(uuid));
        }
    }

    /**
     * 退出時に非同期保存し、保存成功かつ除去時点でなおオフラインの場合のみキャッシュから除去する。
     *
     * <p>全保存経路共通の {@link #saving} ガードを通す(バグ8修正)。除去はメインスレッドへ戻し、
     * 「その時点でプレイヤーがオフラインなら」だけ {@code entries.remove(uuid, entry)}(2引数形)で行う。
     * これにより、保存中に素早く再ログインしたプレイヤー(エントリは Loaded のまま据え置かれ
     * {@link #handleJoin} は no-op)を、完了した旧保存が誤ってアンロードする事故を防ぐ。
     * オンラインに戻っている場合は、保存成功済みで clean なエントリをそのまま維持する
     * (in-memory を正とするキャッシュ方針と整合)。{@code PlayerJoinEvent} もメインスレッドで
     * 処理されるため、この「オフライン確認→除去」は {@link #handleJoin} と競合しない。</p>
     *
     * <p>保存に失敗した場合はエントリ(dirty のまま)を残し {@code SEVERE} を記録する。
     * 旧実装ではここで諦めていたが、本実装ではエントリが dirty のまま残るため、
     * 次回オートセーブが自動的に再試行する(旧挙動の改善)。</p>
     *
     * <p>まれに退出時点でその UUID のオートセーブ保存が進行中(ガード取得失敗)の場合は、
     * 二重保存を避けるため新たな保存を開始しない。この場合エントリは進行中の保存で永続化された後も
     * キャッシュに残る。{@link #saveDirtyAsync() オートセーブ} と {@link #saveAllBlocking()} は
     * 保存するだけで除去はしないため、オフラインのまま残ったエントリは
     * {@link #clearCache()}(プラグイン無効化時)まで残存する(dirty なら次回オートセーブが再永続化する)。</p>
     *
     * @param uuid 退出したプレイヤーの UUID
     */
    public void handleQuit(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        Entry entry = entries.get(uuid);
        if (!(entry instanceof Loaded loaded)) {
            // LOADING / FAILED / 未キャッシュ: 保存対象なし。残っていれば状態を除去する(旧挙動維持)。
            entries.remove(uuid);
            return;
        }

        if (!saving.add(uuid)) {
            // 既にオートセーブ等が保存中。二重保存(旧バグ8)を避けるため保存を開始しない。
            return;
        }

        StatsProfile profile = loaded.profile;
        scheduler.runAsync(() -> {
            try {
                if (saveWithRetry(profile)) {
                    profile.markClean();
                    // 除去判定はメインスレッドへ戻し「なおオフラインのとき」だけ行う。
                    // 保存中に素早く再ログインした場合(エントリは Loaded のまま据え置かれ handleJoin は no-op)、
                    // 完了した旧保存がオンライン中のセッションを誤ってアンロードするのを防ぐ。
                    // PlayerJoinEvent もメインスレッドで処理されるため、この判定は handleJoin と競合しない。
                    scheduler.runSync(() -> {
                        Player player = Bukkit.getPlayer(uuid);
                        if (player == null || !player.isOnline()) {
                            entries.remove(uuid, entry);
                        }
                    });
                } else {
                    logger.severe("ステータスデータを保存できなかったため、キャッシュを保持します。uuid=" + uuid);
                }
            } finally {
                saving.remove(uuid);
            }
        });
    }

    /**
     * ロード状態を返す。
     *
     * @param uuid 対象 UUID
     * @return 現在の {@link StatsLoadState}(未キャッシュは {@link StatsLoadState#NOT_LOADED})
     */
    public StatsLoadState loadState(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        return switch (entries.get(uuid)) {
            case null -> StatsLoadState.NOT_LOADED;
            case Loading ignored -> StatsLoadState.LOADING;
            case Loaded ignored -> StatsLoadState.LOADED;
            case Failed ignored -> StatsLoadState.FAILED;
        };
    }

    /**
     * ロード完了済みかを返す。
     *
     * @param uuid 対象 UUID
     * @return LOADED なら true
     */
    public boolean isLoaded(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        return entries.get(uuid) instanceof Loaded;
    }

    // --- 読み取り ---

    /**
     * ロード済みプロファイルを返す。
     *
     * @param uuid 対象 UUID
     * @return LOADED ならプロファイル、そうでなければ空
     */
    public Optional<StatsProfile> profile(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        return entries.get(uuid) instanceof Loaded loaded ? Optional.of(loaded.profile) : Optional.empty();
    }

    /**
     * ベース値へレイヤー補正を合算した最終ステータスを都度計算して返す(キャッシュしない)。
     *
     * @param uuid 対象 UUID
     * @return LOADED なら計算結果、そうでなければ空
     */
    public Optional<CalculatedStats> calculated(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        if (entries.get(uuid) instanceof Loaded loaded) {
            return Optional.of(StatsCalculator.calculate(loaded.profile, loaded.layers));
        }
        return Optional.empty();
    }

    /**
     * 合算後のエクストラステータス値を返す。未ロード時は {@code type.getDefaultValue()}。
     *
     * @param uuid 対象 UUID
     * @param type エクストラステータス種別
     * @return 合算値(未ロード時はデフォルト値)
     */
    public double extraStat(UUID uuid, StatsType type) {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(type, "type");
        return calculated(uuid).map(stats -> stats.getExtraStat(type)).orElse(type.getDefaultValue());
    }

    // --- レイヤー操作(旧 StatsCalculationManager API 相当。変更後は statsChangedCallback を発火)---

    /**
     * 指定レイヤーのベース補正を設定する。未ロード時は何もしない。
     *
     * @param uuid  対象 UUID
     * @param layer レイヤー
     * @param type  ベースステータス種別
     * @param value 補正値
     */
    public void setLayerBase(UUID uuid, StatsLayer layer, BaseStatsType type, double value) {
        Objects.requireNonNull(type, "type");
        mutateLayer(uuid, layer, modifiers -> modifiers.setBase(type, value));
    }

    /**
     * 指定レイヤーのエクストラ補正を設定する。未ロード時は何もしない。
     *
     * @param uuid  対象 UUID
     * @param layer レイヤー
     * @param type  エクストラステータス種別
     * @param value 補正値
     */
    public void setLayerExtra(UUID uuid, StatsLayer layer, StatsType type, double value) {
        Objects.requireNonNull(type, "type");
        mutateLayer(uuid, layer, modifiers -> modifiers.setExtra(type, value));
    }

    /**
     * 指定レイヤーを丸ごと差し替える。空補正なら当該レイヤーを除去する。未ロード時は何もしない。
     *
     * @param uuid      対象 UUID
     * @param layer     レイヤー
     * @param modifiers 差し替える補正(独立コピーを格納する)
     */
    public void replaceLayer(UUID uuid, StatsLayer layer, StatModifiers modifiers) {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(modifiers, "modifiers");

        if (!(entries.get(uuid) instanceof Loaded loaded)) {
            return;
        }

        synchronized (loaded.layers) {
            if (modifiers.isEmpty()) {
                loaded.layers.remove(layer);
            } else {
                loaded.layers.put(layer, StatModifiers.copyOf(modifiers));
            }
        }
        notifyStatsChanged(uuid);
    }

    /**
     * 指定レイヤーを除去する。未ロード時は何もしない。
     *
     * @param uuid  対象 UUID
     * @param layer レイヤー
     */
    public void clearLayer(UUID uuid, StatsLayer layer) {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(layer, "layer");

        if (!(entries.get(uuid) instanceof Loaded loaded)) {
            return;
        }

        synchronized (loaded.layers) {
            loaded.layers.remove(layer);
        }
        notifyStatsChanged(uuid);
    }

    /**
     * レイヤーのスナップショット(各補正の独立コピー)を返す。未ロード時は空マップ。
     *
     * @param uuid 対象 UUID
     * @return レイヤーごとの補正コピー
     */
    public Map<StatsLayer, StatModifiers> layerSnapshot(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        if (!(entries.get(uuid) instanceof Loaded loaded)) {
            return Map.of();
        }

        synchronized (loaded.layers) {
            if (loaded.layers.isEmpty()) {
                return Map.of();
            }

            EnumMap<StatsLayer, StatModifiers> snapshot = new EnumMap<>(StatsLayer.class);
            for (Map.Entry<StatsLayer, StatModifiers> entry : loaded.layers.entrySet()) {
                snapshot.put(entry.getKey(), StatModifiers.copyOf(entry.getValue()));
            }
            return Map.copyOf(snapshot);
        }
    }

    // --- ベースステータス変更(コマンド用。dirty 化 + callback 発火)---

    /**
     * プロファイルのベースステータスを設定する(コマンド用)。
     *
     * @param uuid  対象 UUID
     * @param type  ベースステータス種別
     * @param value 設定値
     * @return ロード済みで反映した場合 true、未ロードで反映できなかった場合 false
     */
    public boolean setBase(UUID uuid, BaseStatsType type, double value) {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(type, "type");

        if (!(entries.get(uuid) instanceof Loaded loaded)) {
            return false;
        }

        loaded.profile.setBase(type, value);
        notifyStatsChanged(uuid);
        return true;
    }

    /**
     * プロファイルのエクストラステータスを設定する(コマンド用)。
     *
     * @param uuid  対象 UUID
     * @param type  エクストラステータス種別
     * @param value 設定値
     * @return ロード済みで反映した場合 true、未ロードで反映できなかった場合 false
     */
    public boolean setExtra(UUID uuid, StatsType type, double value) {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(type, "type");

        if (!(entries.get(uuid) instanceof Loaded loaded)) {
            return false;
        }

        loaded.profile.setExtra(type, value);
        notifyStatsChanged(uuid);
        return true;
    }

    // --- 永続化 ---

    /**
     * dirty なプロファイルを非同期保存する(オートセーブ本体)。
     *
     * <p>旧 {@code saveDirtyStatsAsynchronously} と同じ構造。{@link #saving} ガードを
     * add できたものだけを非同期保存し、終了時に必ずガードを解放する。</p>
     */
    public void saveDirtyAsync() {
        for (Map.Entry<UUID, Entry> entry : entries.entrySet()) {
            if (!(entry.getValue() instanceof Loaded loaded)) {
                continue;
            }

            StatsProfile profile = loaded.profile;
            if (!profile.isDirty()) {
                continue;
            }

            UUID uuid = entry.getKey();
            if (!saving.add(uuid)) {
                continue;
            }

            scheduler.runAsync(() -> {
                try {
                    if (saveWithRetry(profile)) {
                        profile.markClean();
                    }
                } finally {
                    saving.remove(uuid);
                }
            });
        }
    }

    /**
     * dirty なプロファイルを呼び出しスレッドで直列に保存する(シャットダウン専用)。
     *
     * <p>旧 {@code saveAllSynchronously} を維持しつつ {@link #saving} ガードを共有する。
     * 進行中の保存がある UUID はそれに委ね、二重保存しない。メインスレッドからの同期DB呼び出しの
     * 警告は {@link me.lrg.skyblock.core.infra.db.Database#setShutdownMode(boolean) shutdownMode}
     * で抑制される前提。</p>
     */
    public void saveAllBlocking() {
        for (Map.Entry<UUID, Entry> entry : entries.entrySet()) {
            if (!(entry.getValue() instanceof Loaded loaded)) {
                continue;
            }

            StatsProfile profile = loaded.profile;
            if (!profile.isDirty()) {
                continue;
            }

            UUID uuid = entry.getKey();
            if (!saving.add(uuid)) {
                continue;
            }

            try {
                if (saveWithRetry(profile)) {
                    profile.markClean();
                }
            } finally {
                saving.remove(uuid);
            }
        }
    }

    /**
     * キャッシュとガードを全消去する(保存はしない)。旧 {@code clear} 相当。
     */
    public void clearCache() {
        entries.clear();
        saving.clear();
    }

    // --- 診断(/lrg cache 用)---

    /**
     * キャッシュ診断値。
     *
     * @param cached  ロード済みエントリ数
     * @param dirty   ロード済みかつ dirty なエントリ数
     * @param loading ロード中エントリ数
     * @param failed  ロード失敗エントリ数
     * @param saving  保存中(in-flight ガード保持中)の UUID 数
     */
    public record CacheDiagnostics(int cached, int dirty, int loading, int failed, int saving) {
    }

    /**
     * 現在のキャッシュ診断値を集計して返す。
     *
     * @return 診断値
     */
    public CacheDiagnostics diagnostics() {
        int cached = 0;
        int dirty = 0;
        int loading = 0;
        int failed = 0;

        for (Entry entry : entries.values()) {
            switch (entry) {
                case Loaded loaded -> {
                    cached++;
                    if (loaded.profile.isDirty()) {
                        dirty++;
                    }
                }
                case Loading ignored -> loading++;
                case Failed ignored -> failed++;
            }
        }

        return new CacheDiagnostics(cached, dirty, loading, failed, saving.size());
    }

    // --- 配線 ---

    /**
     * ステータス変化時に発火するコールバックを設定する(bootstrap が配線)。
     *
     * @param callback 変化した UUID を受け取るコールバック
     */
    public void setStatsChangedCallback(Consumer<UUID> callback) {
        this.statsChangedCallback = Objects.requireNonNull(callback, "callback");
    }

    // --- 内部処理 ---

    /**
     * 非同期スレッドでロードし、結果をメインスレッドへ戻す(旧 {@code loadStatsAsync} 相当)。
     */
    private void loadAsync(UUID uuid) {
        try {
            StatsProfile profile = loadOrCreate(uuid);
            scheduler.runSync(() -> completeLoad(uuid, profile));
        } catch (RepositoryException exception) {
            markLoadFailed(uuid, "ステータスデータの読み込みに失敗しました。", exception);
        } catch (RuntimeException exception) {
            markLoadFailed(uuid, "ステータスデータの読み込み中に想定外のエラーが発生しました。", exception);
        }
    }

    /**
     * ロード、無ければデフォルト生成+作成(旧 {@code loadOrCreateStats} 相当)。
     */
    private StatsProfile loadOrCreate(UUID uuid) {
        Optional<StatsProfile> loaded = repository.load(uuid);
        if (loaded.isPresent()) {
            return loaded.get();
        }

        StatsProfile created = StatsDefaults.newDefaultProfile(uuid);
        repository.create(created);
        return created;
    }

    /**
     * メインスレッドでロード完了処理を行う(旧 {@code cacheAndApplyIfOnline} 相当)。
     *
     * <p>プレイヤーがオフラインなら LOADING エントリを除去して終了。オンラインなら
     * clean 状態で LOADED へ遷移し、コールバックで適用処理へ通知する。
     * メインスレッドで直列化されるため({@link #handleJoin} も {@code completeLoad} も
     * メインスレッド)、進行中ロードのエントリ差し替えは起きない。</p>
     */
    private void completeLoad(UUID uuid, StatsProfile profile) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || !player.isOnline()) {
            entries.remove(uuid);
            return;
        }

        profile.markClean();
        entries.put(uuid, new Loaded(profile));
        notifyStatsChanged(uuid);
        logger.info("[LRG] StatsData loaded and applied. uuid=" + uuid);
    }

    /**
     * ロード失敗を FAILED として記録し、メインスレッドで対象プレイヤーへ通知する
     * (旧 {@code markLoadFailed} 相当)。{@link RepositoryException} のメッセージは
     * 汎用文言のため、ここで uuid 文脈を付けて記録する。
     */
    private void markLoadFailed(UUID uuid, String message, Exception exception) {
        entries.put(uuid, new Failed());
        logger.log(Level.SEVERE, message + " uuid=" + uuid, exception);

        scheduler.runSync(() -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null && player.isOnline()) {
                player.sendMessage(messages.get("stats.load-failed"));
            }
        });
    }

    /**
     * 指定レイヤーを取得(無ければ生成)して補正を適用し、空になれば除去する。
     *
     * <p>「取得/生成 → 変更 → 空プルーニング」を {@code synchronized(loaded.layers)} の
     * 単一ロック下で行うことで、複数の変更経路間の同期不整合(旧コードの問題)を排除する。
     * 未ロード時は何もしない。</p>
     */
    private void mutateLayer(UUID uuid, StatsLayer layer, Consumer<StatModifiers> mutation) {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(layer, "layer");

        if (!(entries.get(uuid) instanceof Loaded loaded)) {
            return;
        }

        synchronized (loaded.layers) {
            StatModifiers modifiers = loaded.layers.computeIfAbsent(layer, ignored -> new StatModifiers());
            mutation.accept(modifiers);
            if (modifiers.isEmpty()) {
                loaded.layers.remove(layer);
            }
        }
        notifyStatsChanged(uuid);
    }

    /**
     * 保存を最大 {@code SAVE_RETRY_COUNT + 1} 回試行する(旧 {@code saveStatsWithRetry} 相当)。
     * {@link RepositoryException} のメッセージは汎用文言のため、ログには uuid 文脈を付与する。
     *
     * @return 保存に成功した場合 true
     */
    private boolean saveWithRetry(StatsProfile profile) {
        UUID uuid = profile.uuid();
        RepositoryException lastException = null;

        for (int attempt = 1; attempt <= SAVE_RETRY_COUNT + 1; attempt++) {
            try {
                repository.save(profile);
                return true;
            } catch (RepositoryException exception) {
                lastException = exception;
                logger.log(
                        Level.WARNING,
                        "ステータスデータの保存に失敗しました。再試行します。uuid=" + uuid + ", attempt=" + attempt,
                        exception
                );
            }
        }

        logger.log(Level.SEVERE, "ステータスデータの保存に最終的に失敗しました。uuid=" + uuid, lastException);
        return false;
    }

    private void notifyStatsChanged(UUID uuid) {
        statsChangedCallback.accept(uuid);
    }

    /**
     * プレイヤーごとのステータス状態。封印インターフェースにより {@code switch} 網羅性を保証する。
     */
    private sealed interface Entry permits Loading, Loaded, Failed {
    }

    /** ロード中。 */
    private record Loading() implements Entry {
    }

    /**
     * ロード済み。プロファイルとレイヤー補正を保持する。
     * {@code layers} への変更・プルーニングは常に {@code synchronized(layers)} 下で行う。
     */
    private static final class Loaded implements Entry {

        private final StatsProfile profile;
        private final ConcurrentMap<StatsLayer, StatModifiers> layers = new ConcurrentHashMap<>();

        private Loaded(StatsProfile profile) {
            this.profile = profile;
        }
    }

    /** ロード失敗。 */
    private record Failed() implements Entry {
    }
}
