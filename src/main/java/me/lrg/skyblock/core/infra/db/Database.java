package me.lrg.skyblock.core.infra.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import me.lrg.skyblock.core.infra.config.PluginSettings;
import org.bukkit.Bukkit;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * MySQL接続(HikariCPプール)を管理するクラス。
 *
 * <p>このクラスの役割:
 * <ul>
 *     <li>{@link PluginSettings.DatabaseSettings} を基にHikariCPを初期化する</li>
 *     <li>{@link #withConnection(SQLFunction)} / {@link #inTransaction(SQLConsumer)} で
 *         Connectionのtry-with-resources・{@link SQLException}から{@link RepositoryException}への
 *         ラップ・トランザクション管理(autoCommit退避/commit/rollback/復元)を一元化する</li>
 *     <li>プラグイン停止時に接続プールを閉じる</li>
 * </ul>
 *
 * <p>Repository層はこのクラスを通じてのみDBへアクセスし、SQLExceptionを直接扱わない。
 */
public final class Database implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final Logger logger;

    private volatile boolean mainThreadAccessAllowed;

    /**
     * @param settings データベース接続設定(パスワードのフォールバックは存在しない)
     * @param logger   ログ出力先
     */
    public Database(PluginSettings.DatabaseSettings settings, Logger logger) {
        Objects.requireNonNull(settings, "settings");
        this.logger = Objects.requireNonNull(logger, "logger");

        String jdbcUrl = "jdbc:mysql://" + settings.host() + ":" + settings.port() + "/" + settings.database()
                + "?useSSL=false"
                + "&allowPublicKeyRetrieval=true"
                + "&serverTimezone=Asia/Tokyo"
                + "&characterEncoding=utf8";

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(settings.username());
        config.setPassword(settings.password());
        config.setMaximumPoolSize(10);
        config.setMinimumIdle(2);
        config.setPoolName("LRGSkyBlock-HikariPool");

        this.dataSource = new HikariDataSource(config);

        logger.info("MySQL接続プールを初期化しました。database=" + settings.database());
    }

    /**
     * Connectionを1つ借用し、{@code fn} の結果を返す。
     *
     * <p>try-with-resourcesでConnectionを確実にクローズし、{@link SQLException} は
     * {@link RepositoryException} にラップして再送出する。メインスレッドからの呼び出しは
     * {@link #setMainThreadAccessAllowed(boolean) メインスレッドアクセス許可} 中を除きWARNINGログを出す。
     *
     * @param fn   Connectionを使う処理
     * @param <T>  戻り値の型
     * @return {@code fn} の戻り値
     * @throws RepositoryException DB操作に失敗した場合
     */
    public <T> T withConnection(SQLFunction<T> fn) {
        Objects.requireNonNull(fn, "fn");
        warnIfCalledOnPrimaryThread();

        try (Connection connection = dataSource.getConnection()) {
            return fn.apply(connection);
        } catch (SQLException exception) {
            logger.log(Level.SEVERE, "データベース操作に失敗しました。", exception);
            throw new RepositoryException("Database operation failed.", exception);
        }
    }

    /**
     * Connectionを1つ借用し、{@code fn} をトランザクション内で実行する。
     *
     * <p>autoCommitの退避→無効化→({@code fn}実行→commit、失敗時はrollback)→
     * autoCommit復元、を一元的に行う。{@link SQLException} は {@link RepositoryException} に
     * ラップして再送出する。メインスレッドからの呼び出しは
     * {@link #setMainThreadAccessAllowed(boolean) メインスレッドアクセス許可} 中を除きWARNINGログを出す。
     *
     * @param fn Connectionを使う処理
     * @throws RepositoryException DB操作に失敗した場合
     */
    public void inTransaction(SQLConsumer fn) {
        Objects.requireNonNull(fn, "fn");
        warnIfCalledOnPrimaryThread();

        try (Connection connection = dataSource.getConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);

            try {
                fn.accept(connection);
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        } catch (SQLException exception) {
            logger.log(Level.SEVERE, "データベーストランザクションに失敗しました。", exception);
            throw new RepositoryException("Database transaction failed.", exception);
        }
    }

    /**
     * メインスレッドからの同期DB操作を許可するモードを設定する。
     *
     * <p>起動時のスキーマ・マイグレーション({@code onEnable})と、シャットダウン時の同期保存
     * ({@code onDisable})だけが、正当にメインスレッドからDBを呼び出す局面である。これらの区間を
     * {@code true} で囲むことで、その間の{@link #warnIfCalledOnPrimaryThread() メインスレッド呼び出し警告}
     * を抑制する。マイグレーション側は区間終了時に {@code false} へ戻し、シャットダウン側は
     * {@code true} のまま接続クローズへ進む。
     *
     * @param mainThreadAccessAllowed メインスレッドからの同期DB操作を許可するなら {@code true}
     */
    public void setMainThreadAccessAllowed(boolean mainThreadAccessAllowed) {
        this.mainThreadAccessAllowed = mainThreadAccessAllowed;
    }

    /**
     * 接続プールを閉じる。
     */
    @Override
    public void close() {
        if (dataSource.isClosed()) {
            return;
        }

        dataSource.close();
        logger.info("MySQL接続プールを終了しました。");
    }

    /**
     * メインスレッドから呼ばれていて、かつメインスレッドアクセスが許可されていない場合にWARNINGログを出す。
     */
    private void warnIfCalledOnPrimaryThread() {
        if (mainThreadAccessAllowed) {
            return;
        }

        if (isPrimaryThreadSafely()) {
            logger.warning("メインスレッドからDB操作が呼び出されました。非同期化を検討してください。");
        }
    }

    /**
     * {@link Bukkit#isPrimaryThread()} を、テスト環境等でBukkitが初期化されていない
     * 場合でも例外を投げないよう保護して呼び出す。
     *
     * @return メインスレッドから呼ばれている場合true(Bukkit未初期化時はfalse)
     */
    private static boolean isPrimaryThreadSafely() {
        try {
            return Bukkit.isPrimaryThread();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /**
     * {@link Connection} を受け取り値を返す処理。
     *
     * @param <T> 戻り値の型
     */
    @FunctionalInterface
    public interface SQLFunction<T> {
        T apply(Connection c) throws SQLException;
    }

    /**
     * {@link Connection} を受け取る処理。
     */
    @FunctionalInterface
    public interface SQLConsumer {
        void accept(Connection c) throws SQLException;
    }
}
