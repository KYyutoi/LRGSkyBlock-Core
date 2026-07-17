package me.lrg.skyblock.core.player.application;

import me.lrg.skyblock.core.infra.db.RepositoryException;
import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.infra.scheduling.GameScheduler;
import me.lrg.skyblock.core.player.adapter.PlayerRepository;
import me.lrg.skyblock.core.player.domain.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * プレイヤーデータのセッションライフサイクル・キャッシュ・永続化を司るアプリケーションサービス。
 *
 * <p>旧 {@code PlayerManager} の「参加時ロード(無ければ作成)」「退出時キャッシュ除去+非同期保存」
 * を引き継ぐ。このクラスの役割:
 * <ul>
 *     <li>参加時に {@link PlayerProfile} を読み込む(無ければ新規作成する)</li>
 *     <li>読み込んだ {@link PlayerProfile} をメモリに保持する</li>
 *     <li>退出時にキャッシュから除去し、DBへ非同期保存する</li>
 * </ul>
 * SQLは書かず、{@link PlayerRepository} に任せる。
 */
public final class PlayerSessionService {

    private final GameScheduler scheduler;
    private final PlayerRepository repository;
    private final long defaultCoins;
    private final Messages messages;
    private final Logger logger;

    private final ConcurrentMap<UUID, PlayerProfile> profiles = new ConcurrentHashMap<>();

    /**
     * @param scheduler    同期/非同期タスクの実行器
     * @param repository   プレイヤーデータ永続化リポジトリ
     * @param defaultCoins 新規プレイヤー作成時のデフォルトCoins
     * @param messages     ユーザー向け文字列カタログ
     * @param logger       ログ出力先
     */
    public PlayerSessionService(
            GameScheduler scheduler,
            PlayerRepository repository,
            long defaultCoins,
            Messages messages,
            Logger logger
    ) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.defaultCoins = defaultCoins;
        this.messages = Objects.requireNonNull(messages, "messages");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * プレイヤー参加時に呼ぶ。
     *
     * <p>DB処理は重い可能性があるため非同期でロード(無ければ作成)し、結果はメインスレッドへ
     * 戻してからキャッシュへ反映する。読み込みに失敗した場合はメインスレッドでキックする
     * (旧 {@code kickPlayerIfOnline} 相当。{@code messages} の {@code player.kick-load-failed} を使用)。</p>
     *
     * @param player 参加したプレイヤー
     */
    public void handleJoin(Player player) {
        Objects.requireNonNull(player, "player");

        UUID uuid = player.getUniqueId();
        String name = player.getName();

        scheduler.runAsync(() -> loadAsync(uuid, name));
    }

    /**
     * プレイヤー退出時に呼ぶ。
     *
     * <p>まずキャッシュから除去し、除去できた場合のみDBへ非同期保存する
     * (旧 {@code saveAndRemovePlayer} 相当)。</p>
     *
     * @param uuid 退出したプレイヤーのUUID
     */
    public void handleQuit(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        PlayerProfile profile = profiles.remove(uuid);
        if (profile == null) {
            return;
        }

        scheduler.runAsync(() -> saveProfile(profile));
    }

    /**
     * キャッシュ済みプレイヤーデータを返す。
     *
     * @param uuid 対象UUID
     * @return キャッシュにあればプレイヤーデータ、無ければ空
     */
    public Optional<PlayerProfile> profile(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        return Optional.ofNullable(profiles.get(uuid));
    }

    /**
     * サーバー停止時に、キャッシュ済み全プレイヤーデータを呼び出しスレッドで直列に保存する
     * (旧 {@code saveAllSynchronously} 相当)。
     */
    public void saveAllBlocking() {
        for (PlayerProfile profile : List.copyOf(profiles.values())) {
            saveProfile(profile);
        }
    }

    /**
     * キャッシュを全消去する(保存はしない。旧 {@code clear} 相当)。
     */
    public void clearCache() {
        profiles.clear();
    }

    // --- 内部処理 ---

    /**
     * 非同期スレッドでロード(無ければ作成)し、結果をメインスレッドへ戻す
     * (旧 {@code loadPlayerAsync} 相当)。
     *
     * <p>ログはジョインごとに「開始」「完了」の2行のみとし、旧実装の冗長なINFOログ
     * (存在確認/作成/読込完了など毎ジョイン3-4行)を削減する。</p>
     */
    private void loadAsync(UUID uuid, String name) {
        logger.info("[LRG] PlayerData load start. uuid=" + uuid);

        try {
            PlayerProfile profile = loadOrCreate(uuid, name);
            logger.info("[LRG] PlayerData load complete. uuid=" + uuid);

            scheduler.runSync(() -> cachePlayerIfOnline(uuid, profile));
        } catch (RepositoryException exception) {
            markLoadFailed(uuid, "プレイヤーデータの読み込みに失敗しました。", exception);
        } catch (RuntimeException exception) {
            markLoadFailed(uuid, "プレイヤーデータの読み込み中に想定外のエラーが発生しました。", exception);
        }
    }

    /**
     * ロード、無ければデフォルト生成+作成(旧 {@code loadPlayerAsync} 内の分岐 と
     * {@code createAndReturnPlayerData} を {@link #createProfile(UUID, String)} へ統一)。
     */
    private PlayerProfile loadOrCreate(UUID uuid, String name) {
        boolean exists = repository.exists(uuid);
        if (!exists) {
            return createProfile(uuid, name);
        }

        return repository.load(uuid)
                .orElseGet(() -> {
                    logger.warning("[LRG] load が空でした。フォールバックしてデータを作成します。uuid=" + uuid);
                    return createProfile(uuid, name);
                });
    }

    /**
     * デフォルトのプレイヤーデータを生成し、DBへ作成する
     * (旧コードで2箇所に重複していた「デフォルト生成+create」を統一した唯一の生成経路)。
     */
    private PlayerProfile createProfile(UUID uuid, String name) {
        PlayerProfile profile = new PlayerProfile(uuid, name, defaultCoins);
        repository.create(profile);
        return profile;
    }

    /**
     * メインスレッドでロード完了処理を行う(旧 {@code cachePlayerIfOnline} 相当)。
     *
     * <p>プレイヤーが既にオフラインならキャッシュへ反映せず破棄する。オンラインなら
     * 名前を現在のプレイヤー名で上書きしてからキャッシュへ格納する。</p>
     */
    private void cachePlayerIfOnline(UUID uuid, PlayerProfile profile) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || !player.isOnline()) {
            return;
        }

        profile.setName(player.getName());
        profiles.put(uuid, profile);
    }

    /**
     * ロード失敗を記録し、メインスレッドで対象プレイヤーをキックする
     * (旧 {@code RepositoryException}/{@code Exception} の重複catchを共通ハンドラへ統一)。
     * {@link RepositoryException} のメッセージは汎用文言のため、ここで uuid 文脈を付けて記録する。
     */
    private void markLoadFailed(UUID uuid, String message, Exception exception) {
        logger.log(Level.SEVERE, message + " uuid=" + uuid, exception);
        scheduler.runSync(() -> kickPlayerIfOnline(uuid));
    }

    /**
     * オンラインならキックする(旧 {@code kickPlayerIfOnline} 相当)。
     *
     * <p>旧実装の {@code LegacyComponentSerializer} 直接変換を、
     * {@code messages.component("player.kick-load-failed", Map.of())} を用いた
     * メッセージカタログ経由の変換に置き換える。</p>
     */
    private void kickPlayerIfOnline(UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null || !player.isOnline()) {
            return;
        }

        player.kick(messages.component("player.kick-load-failed", Map.of()));
    }

    /**
     * プレイヤーデータをDBへ保存する(旧 {@code savePlayer} 相当)。
     * {@link RepositoryException} のメッセージは汎用文言のため、ログには uuid 文脈を付与する。
     */
    private void saveProfile(PlayerProfile profile) {
        try {
            repository.save(profile);
        } catch (RepositoryException exception) {
            logger.log(Level.SEVERE, "プレイヤーデータの保存に失敗しました。uuid=" + profile.uuid(), exception);
        }
    }
}
