package me.lrg.skyblock.core.resource.adapter;

import me.lrg.skyblock.core.resource.application.ResourceService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;

import java.util.Objects;

/**
 * 体力・マナに関わるBukkitイベントを受け取るListener(旧 {@code HealthListener} +
 * {@code ManaListener} を統合移植)。
 *
 * <p>旧実装は体力用・マナ用の2つのListenerに分かれており、{@code PlayerRespawnEvent} では
 * それぞれが個別に次tickへ処理を遅延させ、それぞれが {@code applyStatsToPlayer} を呼ぶという
 * 重複した足場を持っていた。本実装ではこれを1本化し、次tick遅延・オンライン確認・
 * ステータス再適用を1回ずつで済ませる。また旧実装では退出時クリーンアップがマナ側のみで
 * 体力側に対応する処理が存在しなかったが、本実装は {@link ResourceService#handleQuit(java.util.UUID)}
 * 1つで両方を除去する(旧バグの統一修正)。</p>
 */
public final class VitalsListener implements Listener {

    private final Plugin plugin;
    private final ResourceService resources;
    private final StatsRefreshHook refresh;

    /**
     * @param plugin    次tickへの処理遅延に使うプラグインインスタンス
     * @param resources 体力・マナ管理サービス
     * @param refresh   ステータス再適用(属性・見た目更新)をbootstrapへ委譲するためのフック
     */
    public VitalsListener(Plugin plugin, ResourceService resources, StatsRefreshHook refresh) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.refresh = Objects.requireNonNull(refresh, "refresh");
    }

    /**
     * bootstrapが保持するステータス再適用処理(旧 {@code applyStatsToPlayer} 相当)を
     * このListenerへ渡すための最小インターフェース。
     */
    public interface StatsRefreshHook {

        /**
         * 指定プレイヤーへステータスを再適用する。
         *
         * @param player 対象プレイヤー
         */
        void refresh(Player player);
    }

    /**
     * ダメージ適用後、次tickでBukkit側の実体力から論理的な現在体力を同期する
     * (旧 {@code HealthListener#onDamage} 相当)。
     *
     * @param event ダメージイベント
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        syncHealthNextTick(player);
    }

    /**
     * 回復適用後、次tickでBukkit側の実体力から論理的な現在体力を同期する
     * (旧 {@code HealthListener#onRegainHealth} 相当)。
     *
     * @param event 回復イベント
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRegainHealth(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        syncHealthNextTick(player);
    }

    /**
     * 死亡時に現在体力を0にし、現在マナを0にする
     * (旧 {@code HealthListener#onDeath} + {@code ManaListener#onDeath} 相当)。
     *
     * @param event 死亡イベント
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        resources.markDead(player);
        resources.clearMana(player);
    }

    /**
     * リスポーン後、次tickで体力・マナを最大値へリセットしステータスを再適用する
     * (旧 {@code HealthListener#onRespawn} + {@code ManaListener#onRespawn} を1本化)。
     *
     * <p>旧実装は体力側・マナ側それぞれが個別に次tickへ遅延させ、それぞれが
     * {@code applyStatsToPlayer} を呼んでいた(2重呼び出し)。本実装は1回の次tick遅延で
     * 両方をリセットし、再適用も1回だけ行う。</p>
     *
     * @param event リスポーンイベント
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();

        // リスポーン位置確定などイベント適用後の最終状態を読むため、次tickへ遅延する(旧実装の意図を維持)。
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }

            resources.resetHealth(player);
            resources.resetMana(player);
            refresh.refresh(player);
        });
    }

    /**
     * 退出時に体力・マナ両方の状態を除去する
     * (旧 {@code ManaListener#onQuit} 相当。体力側の除去漏れを統一修正)。
     *
     * @param event 退出イベント
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        resources.handleQuit(event.getPlayer().getUniqueId());
    }

    /**
     * 次tickで {@link ResourceService#syncHealthFromBukkit(Player)} を呼ぶ。
     *
     * <p>ダメージ・回復イベントは他プラグインのハンドラによって最終的な体力値が
     * さらに変わり得るため、当イベント適用後の最終値を読むよう次tickへ遅延する
     * (旧 {@code HealthListener} の意図を維持)。
     *
     * @param player 対象プレイヤー
     */
    private void syncHealthNextTick(Player player) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            resources.syncHealthFromBukkit(player);
        });
    }
}
