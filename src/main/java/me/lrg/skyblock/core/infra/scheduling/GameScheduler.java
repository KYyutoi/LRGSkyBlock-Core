package me.lrg.skyblock.core.infra.scheduling;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Objects;
import java.util.logging.Logger;

/**
 * {@link org.bukkit.scheduler.BukkitScheduler} の薄いラッパー。
 *
 * <p>同期実行・非同期実行・繰り返しタスクの登録を一元化する。繰り返しタスクの
 * 開始/停止ログは旧 {@code StatsManager} の各種 start/stop タスク(ActionBar/
 * マナ回復/オートセーブ)の定型文言を踏襲する。
 */
public final class GameScheduler {

    private final Plugin plugin;
    private final Logger logger;

    /**
     * @param plugin タスク登録に使うプラグインインスタンス
     */
    public GameScheduler(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.logger = plugin.getLogger();
    }

    /**
     * メインスレッドで単発実行するタスクを登録する({@code BukkitScheduler#runTask}相当)。
     *
     * @param task 実行するタスク
     */
    public void runSync(Runnable task) {
        Objects.requireNonNull(task, "task");
        Bukkit.getScheduler().runTask(plugin, task);
    }

    /**
     * 非同期スレッドで単発実行するタスクを登録する({@code BukkitScheduler#runTaskAsynchronously}相当)。
     *
     * @param task 実行するタスク
     */
    public void runAsync(Runnable task) {
        Objects.requireNonNull(task, "task");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    /**
     * メインスレッドで繰り返し実行するタスクを登録する。
     *
     * <p>登録時・停止時にそれぞれ {@code "[LRG] <name> task started."} /
     * {@code "[LRG] <name> task stopped."} をINFOログへ出力する(旧挙動維持)。
     *
     * @param name          ログ表示用のタスク名
     * @param intervalTicks 実行間隔(tick)。初回実行までの遅延にも同じ値を使う
     * @param task          実行するタスク
     * @return タスクを停止するための {@link TaskHandle}
     */
    public TaskHandle repeatSync(String name, long intervalTicks, Runnable task) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(task, "task");

        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskTimer(plugin, task, intervalTicks, intervalTicks);
        logger.info("[LRG] " + name + " task started.");

        return new BukkitTaskHandle(name, bukkitTask, logger);
    }

    /**
     * 繰り返しタスクの停止操作を表すハンドル。
     */
    public interface TaskHandle {

        /**
         * タスクを停止する。既に停止済みの場合は何もしない。
         */
        void cancel();

        /**
         * タスクが稼働中かどうかを返す。
         *
         * @return 稼働中なら true
         */
        boolean isActive();
    }

    /**
     * {@link BukkitTask} を包む {@link TaskHandle} 実装。
     */
    private static final class BukkitTaskHandle implements TaskHandle {

        private final String name;
        private final BukkitTask bukkitTask;
        private final Logger logger;
        private volatile boolean active = true;

        private BukkitTaskHandle(String name, BukkitTask bukkitTask, Logger logger) {
            this.name = name;
            this.bukkitTask = bukkitTask;
            this.logger = logger;
        }

        @Override
        public void cancel() {
            if (!active) {
                return;
            }

            bukkitTask.cancel();
            active = false;
            logger.info("[LRG] " + name + " task stopped.");
        }

        @Override
        public boolean isActive() {
            return active && !bukkitTask.isCancelled();
        }
    }
}
