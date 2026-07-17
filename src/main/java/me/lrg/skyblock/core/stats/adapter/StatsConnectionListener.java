package me.lrg.skyblock.core.stats.adapter;

import me.lrg.skyblock.core.stats.application.StatsService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Objects;

/**
 * プレイヤー参加・退出イベントを受け取り、ステータスのロード・保存を
 * {@link StatsService} へ委譲するListener(旧 {@code listener.PlayerListener} の
 * stats半分、f1aa796 相当)。プレイヤーデータ側の半分は
 * {@link me.lrg.skyblock.core.player.adapter.PlayerConnectionListener}(Task 11)が担う。
 *
 * <p>このクラスの役割:
 * <ul>
 *     <li>{@link PlayerJoinEvent} を受け取る</li>
 *     <li>{@link PlayerQuitEvent} を受け取る</li>
 *     <li>実際の処理は {@link StatsService} に渡す</li>
 * </ul>
 */
public final class StatsConnectionListener implements Listener {

    private final StatsService stats;

    /**
     * @param stats ステータスのセッションライフサイクルを司るサービス
     */
    public StatsConnectionListener(StatsService stats) {
        this.stats = Objects.requireNonNull(stats, "stats");
    }

    /**
     * 参加時にステータスのロードを開始する。
     *
     * @param event 参加イベント
     */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        stats.handleJoin(event.getPlayer());
    }

    /**
     * 退出時にステータスを保存・除去する。
     *
     * @param event 退出イベント
     */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        stats.handleQuit(event.getPlayer().getUniqueId());
    }
}
