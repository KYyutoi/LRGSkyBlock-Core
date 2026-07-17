package me.lrg.skyblock.core.player.adapter;

import me.lrg.skyblock.core.player.application.PlayerSessionService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Objects;

/**
 * プレイヤー参加・退出イベントを受け取るListener(旧 {@code listener/PlayerListener} 相当)。
 *
 * <p>このクラスの役割:
 * <ul>
 *     <li>{@link PlayerJoinEvent} を受け取る</li>
 *     <li>{@link PlayerQuitEvent} を受け取る</li>
 *     <li>実際の処理は {@link PlayerSessionService} に渡す</li>
 * </ul>
 *
 * <p>注意: statsのロード/保存には触れない(配線は別タスクの責務)。</p>
 */
public final class PlayerConnectionListener implements Listener {

    private final PlayerSessionService sessions;

    /**
     * @param sessions プレイヤーセッションサービス
     */
    public PlayerConnectionListener(PlayerSessionService sessions) {
        this.sessions = Objects.requireNonNull(sessions, "sessions");
    }

    /**
     * 参加時にセッションのロードを開始する。
     *
     * @param event 参加イベント
     */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        sessions.handleJoin(event.getPlayer());
    }

    /**
     * 退出時にセッションを保存・除去する。
     *
     * @param event 退出イベント
     */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        sessions.handleQuit(event.getPlayer().getUniqueId());
    }
}
