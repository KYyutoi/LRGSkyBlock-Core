package me.lrg.skyblock.core.resource.application;

import me.lrg.skyblock.core.resource.domain.ManaRegenPolicy;
import me.lrg.skyblock.core.resource.domain.ResourcePool;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatsDefaults;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 体力・マナ(プレイヤーの「リソース」)の現在値管理・見た目反映を司るアプリケーションサービス。
 *
 * <p>旧 {@code StatsManager} のうち体力・マナに関する部分(f1aa796 573-803行、
 * {@code applyHealth}/{@code applyVisualHealth}/{@code applyMana}/
 * {@code regenerateManaForOnlinePlayers}/{@code syncCurrentHealthFromBukkit} 等)を切り出す。
 * ステータスの計算そのものは {@link StatsService} の責務であり、本サービスは
 * {@link StatsService#calculated(UUID)} が返す {@link CalculatedStats} を読み取って
 * 「現在値」の増減・クランプ・リスケール・見た目反映のみを行う。</p>
 *
 * <p>体力・マナはプレイヤー1人あたり1つの {@link Vitals} にまとめて保持する。旧実装は
 * 体力用・マナ用・マナの適用済み最大値用の3つの {@code Map} を個別に管理しており、
 * 退出時クリーンアップが体力側だけ漏れていた(マナは {@code ManaListener} が明示的に除去して
 * いたが、体力側には対応する除去処理が存在しなかった)。本実装では1つのMapに統一することで、
 * {@link #handleQuit(UUID)} 一箇所で両方を確実に除去する。</p>
 */
public final class ResourceService {

    private final StatsService stats;
    private final HealthDisplay display;

    private final ConcurrentMap<UUID, Vitals> vitals = new ConcurrentHashMap<>();

    /**
     * @param stats   ステータス計算・キャッシュを保持するサービス
     * @param display 体力の見た目反映ポート
     */
    public ResourceService(StatsService stats, HealthDisplay display) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.display = Objects.requireNonNull(display, "display");
    }

    // --- 体力 ---

    /**
     * 最大体力を返す(旧 {@code getMaxHealth} 相当、f1aa796 644-649行)。
     *
     * <p>計算後の値を {@link StatsDefaults#MIN_HEALTH}〜{@link StatsDefaults#MAX_HEALTH} へ
     * クランプする。未ロード時は {@link StatsDefaults#HEALTH}(100)を返す。</p>
     *
     * @param player 対象プレイヤー
     * @return 最大体力
     */
    public double maxHealth(Player player) {
        Objects.requireNonNull(player, "player");
        return stats.calculated(player.getUniqueId())
                .map(CalculatedStats::getHealth)
                .map(value -> ResourcePool.clamp(value, StatsDefaults.MIN_HEALTH, StatsDefaults.MAX_HEALTH))
                .orElse(StatsDefaults.HEALTH);
    }

    /**
     * 現在体力を返す(旧 {@code getCurrentHealth} 相当、f1aa796 651-658行)。
     *
     * <p>未登録(このプレイヤーに対する体力の記録が一度も行われていない)場合は、
     * 旧 {@code Map#getOrDefault} と同じく最大体力(満タン)を返す。</p>
     *
     * @param player 対象プレイヤー
     * @return 現在体力(0〜最大体力にクランプ済み)
     */
    public double currentHealth(Player player) {
        Objects.requireNonNull(player, "player");
        double maxHealthValue = maxHealth(player);
        Vitals current = vitals.get(player.getUniqueId());
        double raw = current == null ? maxHealthValue : current.currentHealth;
        return ResourcePool.clamp(raw, 0.0, maxHealthValue);
    }

    /**
     * 現在体力を設定し、見た目へ反映する(旧 {@code setCurrentHealth} 相当、f1aa796 660-666行)。
     *
     * @param player 対象プレイヤー
     * @param value  設定したい現在体力(0〜最大体力へクランプされる)
     */
    public void setCurrentHealth(Player player, double value) {
        Objects.requireNonNull(player, "player");
        double maxHealthValue = maxHealth(player);
        double safeCurrentHealth = ResourcePool.clamp(value, 0.0, maxHealthValue);
        vitalsFor(player).currentHealth = safeCurrentHealth;
        display.apply(player, safeCurrentHealth, maxHealthValue);
    }

    /**
     * 体力を回復させる(旧 {@code heal} 相当、f1aa796 668-673行)。
     * {@code amount} が有限かつ正でなければ何もしない。
     *
     * @param player 対象プレイヤー
     * @param amount 回復量
     */
    public void heal(Player player, double amount) {
        Objects.requireNonNull(player, "player");
        if (!Double.isFinite(amount) || amount <= 0.0) {
            return;
        }
        setCurrentHealth(player, currentHealth(player) + amount);
    }

    /**
     * 現在体力を最大体力まで回復させる(旧 {@code resetCurrentHealth} 相当、f1aa796 675-678行)。
     *
     * @param player 対象プレイヤー
     */
    public void resetHealth(Player player) {
        Objects.requireNonNull(player, "player");
        setCurrentHealth(player, maxHealth(player));
    }

    /**
     * 現在体力を0にする(旧 {@code markDead} 相当、f1aa796 680-683行)。
     *
     * <p>死亡演出はBukkit側が処理するため、旧実装と同様に見た目({@link HealthDisplay})への
     * 反映は行わない(内部状態の記録のみ)。</p>
     *
     * @param player 対象プレイヤー
     */
    public void markDead(Player player) {
        Objects.requireNonNull(player, "player");
        vitalsFor(player).currentHealth = 0.0;
    }

    /**
     * Bukkit側の実体力から論理的な現在体力を逆算して同期する
     * (旧 {@code syncCurrentHealthFromBukkit} 相当、f1aa796 689-705行)。
     *
     * <p>ダメージ・回復イベントで実体力(視覚値)が変化した後に呼び、視覚上の比率
     * ({@code 実体力 / 視覚最大体力})を論理的な最大体力へ掛け戻すことで、内部状態を
     * Bukkitの体力変化と一致させる。オフライン・死亡中は何もしない。</p>
     *
     * @param player 対象プレイヤー
     */
    public void syncHealthFromBukkit(Player player) {
        Objects.requireNonNull(player, "player");
        if (!player.isOnline() || player.isDead()) {
            return;
        }

        AttributeInstance maxHealthAttribute = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealthAttribute == null) {
            return;
        }

        double visualMaxHealth = Math.max(StatsDefaults.MIN_HEALTH, maxHealthAttribute.getValue());
        double visualCurrentHealth = ResourcePool.clamp(player.getHealth(), 0.0, visualMaxHealth);
        double maxHealthValue = maxHealth(player);
        double currentHealthValue = maxHealthValue * (visualCurrentHealth / visualMaxHealth);
        vitalsFor(player).currentHealth = ResourcePool.clamp(currentHealthValue, 0.0, maxHealthValue);
    }

    // --- マナ ---

    /**
     * 最大マナを返す(旧 {@code getMaxMana} 相当、f1aa796 573-579行)。
     * 未ロード時は {@link StatsDefaults#MANA}(100)を返す。
     *
     * @param player 対象プレイヤー
     * @return 最大マナ
     */
    public double maxMana(Player player) {
        Objects.requireNonNull(player, "player");
        return stats.calculated(player.getUniqueId())
                .map(CalculatedStats::getMana)
                .map(value -> ResourcePool.clamp(value, StatsDefaults.MIN_MANA, StatsDefaults.MAX_MANA))
                .orElse(StatsDefaults.MANA);
    }

    /**
     * 現在マナを返す(旧 {@code getCurrentMana} 相当、f1aa796 581-585行)。
     * 未登録の場合は最大マナ(満タン)を返す(旧 {@code getOrDefault} 意味論を維持)。
     *
     * @param player 対象プレイヤー
     * @return 現在マナ
     */
    public double currentMana(Player player) {
        Objects.requireNonNull(player, "player");
        double maxManaValue = maxMana(player);
        Vitals current = vitals.get(player.getUniqueId());
        double raw = current == null ? maxManaValue : current.currentMana;
        return ResourcePool.clamp(raw, StatsDefaults.MIN_MANA, maxManaValue);
    }

    /**
     * 現在マナを設定する(旧 {@code setCurrentMana} 相当、f1aa796 587-595行)。
     * {@code value} が有限でなければ何もしない。
     *
     * @param player 対象プレイヤー
     * @param value  設定したい現在マナ(最小マナ〜最大マナへクランプされる)
     */
    public void setCurrentMana(Player player, double value) {
        Objects.requireNonNull(player, "player");
        if (!Double.isFinite(value)) {
            return;
        }
        double maxManaValue = maxMana(player);
        vitalsFor(player).currentMana = ResourcePool.clamp(value, StatsDefaults.MIN_MANA, maxManaValue);
    }

    /**
     * 指定量以上のマナを保持しているかを返す(旧 {@code hasEnoughMana} 相当、f1aa796 597-600行)。
     *
     * @param player 対象プレイヤー
     * @param amount 判定する量
     * @return {@code amount} が有限かつ0以上、かつ現在マナがそれ以上であれば true
     */
    public boolean hasEnoughMana(Player player, double amount) {
        Objects.requireNonNull(player, "player");
        return Double.isFinite(amount) && amount >= 0.0 && currentMana(player) >= amount;
    }

    /**
     * マナを消費する(旧 {@code consumeMana} 相当、f1aa796 602-611行)。
     *
     * @param player 対象プレイヤー
     * @param amount 消費量
     * @return 消費できた場合 true。{@code amount} が不正、または不足していた場合は false
     */
    public boolean consumeMana(Player player, double amount) {
        Objects.requireNonNull(player, "player");
        if (!Double.isFinite(amount) || amount < 0.0) {
            return false;
        }
        if (!hasEnoughMana(player, amount)) {
            return false;
        }
        setCurrentMana(player, currentMana(player) - amount);
        return true;
    }

    /**
     * マナを回復させる(旧 {@code restoreMana} 相当、f1aa796 613-619行)。
     * {@code amount} が有限かつ正でなければ何もしない。
     *
     * @param player 対象プレイヤー
     * @param amount 回復量
     */
    public void restoreMana(Player player, double amount) {
        Objects.requireNonNull(player, "player");
        if (!Double.isFinite(amount) || amount <= 0.0) {
            return;
        }
        setCurrentMana(player, currentMana(player) + amount);
    }

    /**
     * 現在マナ・適用済み最大マナの両方を最大マナへリセットする
     * (旧 {@code resetCurrentMana} 相当、f1aa796 621-625行)。
     *
     * @param player 対象プレイヤー
     */
    public void resetMana(Player player) {
        Objects.requireNonNull(player, "player");
        double maxManaValue = maxMana(player);
        Vitals current = vitalsFor(player);
        current.currentMana = maxManaValue;
        current.appliedMaxMana = maxManaValue;
    }

    /**
     * 現在マナを0にする(旧 {@code clearCurrentMana} 相当、f1aa796 632-635行)。
     * 適用済み最大マナは変更しない(旧実装の挙動を維持)。
     *
     * @param player 対象プレイヤー
     */
    public void clearMana(Player player) {
        Objects.requireNonNull(player, "player");
        vitalsFor(player).currentMana = StatsDefaults.MIN_MANA;
    }

    // --- ライフサイクル ---

    /**
     * 退出したプレイヤーの体力・マナの状態を除去する。
     *
     * <p>旧実装はマナ側のみ {@code ManaListener} が明示的に除去しており、体力側の除去処理が
     * 存在しなかった(退出後も体力の記録がMapに残り続ける漏れ)。本実装は1つの
     * {@link Vitals} エントリに統合したことで、この呼び出し1つで体力・マナ両方を確実に除去する。</p>
     *
     * @param uuid 退出したプレイヤーのUUID
     */
    public void handleQuit(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        vitals.remove(uuid);
    }

    /**
     * 全プレイヤーの体力・マナの状態を消去する(プラグイン無効化時用)。
     */
    public void clearAll() {
        vitals.clear();
    }

    /**
     * 最大体力・最大マナが変化した際に、現在値の比率を保存したままリスケールし、
     * 体力については見た目へも反映する(旧 {@code applyHealth} 707-719行 /
     * {@code applyMana} 757-770行 相当)。
     *
     * <p>比率保存の計算そのものは {@link ResourcePool#rescalePreservingRatio(double, double, double)}
     * に委譲する。マナは適用済み最大値({@link Vitals#appliedMaxMana})を内部に保持しているため、
     * それを「変更前の最大値」としてそのまま使える。体力は適用済み最大値を保持していないため、
     * {@link #previouslyAppliedMaxHealth(Player, double)} でBukkit側の視覚体力属性から復元する。</p>
     *
     * @param player          対象プレイヤー
     * @param calculatedStats 変化後の最終ステータス
     */
    public void onMaxStatsChanged(Player player, CalculatedStats calculatedStats) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(calculatedStats, "calculatedStats");

        Vitals current = vitalsFor(player);

        double newMaxHealth = ResourcePool.clamp(
                calculatedStats.getHealth(), StatsDefaults.MIN_HEALTH, StatsDefaults.MAX_HEALTH);
        double oldMaxHealth = previouslyAppliedMaxHealth(player, newMaxHealth);
        double newCurrentHealth = ResourcePool.rescalePreservingRatio(oldMaxHealth, current.currentHealth, newMaxHealth);
        current.currentHealth = newCurrentHealth;
        display.apply(player, newCurrentHealth, newMaxHealth);

        double newMaxMana = ResourcePool.clamp(
                calculatedStats.getMana(), StatsDefaults.MIN_MANA, StatsDefaults.MAX_MANA);
        double newCurrentMana = ResourcePool.rescalePreservingRatio(current.appliedMaxMana, current.currentMana, newMaxMana);
        current.appliedMaxMana = newMaxMana;
        current.currentMana = newCurrentMana;
    }

    /**
     * マナ自動回復1tick分を、渡されたオンラインプレイヤー全員へ適用する
     * (旧 {@code regenerateManaForOnlinePlayers} 相当、f1aa796 772-788行)。
     *
     * <p>未ロード、または死亡中のプレイヤーはスキップする。回復量の算出は
     * {@link ManaRegenPolicy#regenAmount(double)} に委譲する。</p>
     *
     * @param onlinePlayers オンラインプレイヤーの一覧
     */
    public void regenTick(Iterable<? extends Player> onlinePlayers) {
        Objects.requireNonNull(onlinePlayers, "onlinePlayers");

        for (Player player : onlinePlayers) {
            UUID uuid = player.getUniqueId();
            if (!stats.isLoaded(uuid) || player.isDead()) {
                continue;
            }

            double maxManaValue = maxMana(player);
            double currentManaValue = currentMana(player);
            if (currentManaValue >= maxManaValue) {
                continue;
            }

            restoreMana(player, ManaRegenPolicy.regenAmount(maxManaValue));
        }
    }

    // --- 内部処理 ---

    /**
     * 体力リスケールの基準となる「変更前の最大体力」を求める
     * (旧 {@code getPreviouslyAppliedMaxHealth} 相当、f1aa796 721-735行)。
     *
     * <p>体力はマナと異なり適用済み最大値を内部に保持しないため、Bukkitの
     * {@code GENERIC_MAX_HEALTH} 属性(前回 {@link HealthDisplay#apply} で書き込まれた値)を
     * 手がかりに復元する。新最大体力が視覚上限({@link StatsDefaults#MAX_VISUAL_HEALTH})以下の
     * ときは視覚値と論理値が一致するため属性値をそのまま使える。それを超える場合は視覚値が
     * 圧縮されていて論理的な旧最大値を復元できないため、新最大体力自体を代用する
     * (結果として現在体力の絶対値がそのまま新最大値へクランプされる、旧実装と同じ挙動)。</p>
     *
     * @param player       対象プレイヤー
     * @param newMaxHealth 変更後の最大体力
     * @return 変更前の最大体力とみなす値
     */
    private double previouslyAppliedMaxHealth(Player player, double newMaxHealth) {
        AttributeInstance maxHealthAttribute = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealthAttribute == null) {
            return newMaxHealth;
        }

        double visualMaxHealth = Math.max(StatsDefaults.MIN_HEALTH, maxHealthAttribute.getValue());
        if (newMaxHealth <= StatsDefaults.MAX_VISUAL_HEALTH) {
            return visualMaxHealth;
        }

        return newMaxHealth;
    }

    /**
     * 指定プレイヤーの {@link Vitals} を返す。存在しなければ、現在の最大体力・最大マナを
     * 初期値として生成する(旧 {@code Map#getOrDefault} が「未登録時は最大値」を返していたのと
     * 同じ既定値を、新規生成時のスナップショットとして焼き付ける)。
     *
     * @param player 対象プレイヤー
     * @return 対象プレイヤーの {@link Vitals}
     */
    private Vitals vitalsFor(Player player) {
        return vitals.computeIfAbsent(player.getUniqueId(), uuid -> {
            Vitals created = new Vitals();
            created.currentHealth = maxHealth(player);
            created.currentMana = maxMana(player);
            created.appliedMaxMana = maxMana(player);
            return created;
        });
    }

    /**
     * プレイヤー1人分の体力・マナの可変状態。
     *
     * <p>旧実装が体力用・マナ用・マナの適用済み最大値用に分けていた3つの {@code Map} を、
     * 1つのエントリへ統合するための小さな可変クラス。フィールドはこのクラス内でのみ変更する。</p>
     */
    private static final class Vitals {
        private volatile double currentHealth;
        private volatile double currentMana;
        private volatile double appliedMaxMana;
    }
}
