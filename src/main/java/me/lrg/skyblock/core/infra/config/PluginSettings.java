package me.lrg.skyblock.core.infra.config;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * プラグイン設定を型付けして保持するクラス。
 *
 * <p>{@link #load(FileConfiguration)} で config.yml の内容を読み込み、
 * 起動時に全項目を検証する。検証に失敗した場合は問題を全て集めた上で
 * {@link SettingsValidationException} を一括してスローする。
 */
public final class PluginSettings {

    /** database.host の既定値。 */
    private static final String DEFAULT_HOST = "localhost";
    /** database.port の既定値。 */
    private static final int DEFAULT_PORT = 3306;
    /** database.name の既定値。 */
    private static final String DEFAULT_DATABASE_NAME = "lrgskyblock";
    /** database.username の既定値。 */
    private static final String DEFAULT_USERNAME = "root";
    /** player.default-coins の既定値。 */
    private static final long DEFAULT_COINS = 0L;
    /** action-bar.update-interval-ticks の既定値。 */
    private static final long DEFAULT_ACTION_BAR_INTERVAL_TICKS = 20L;
    /** アクションバー更新間隔の最小値(旧挙動維持のためのクランプ下限)。 */
    private static final long MIN_ACTION_BAR_INTERVAL_TICKS = 5L;
    /** ポート番号の下限。 */
    private static final int MIN_PORT = 1;
    /** ポート番号の上限。 */
    private static final int MAX_PORT = 65535;

    private final DatabaseSettings database;
    private final long defaultCoins;
    private final long actionBarIntervalTicks;

    /**
     * 検証済みの値からインスタンスを生成する。
     *
     * @param database               データベース接続設定
     * @param defaultCoins           プレイヤーの初期コイン数
     * @param actionBarIntervalTicks アクションバー更新間隔(tick)
     */
    private PluginSettings(DatabaseSettings database, long defaultCoins, long actionBarIntervalTicks) {
        this.database = database;
        this.defaultCoins = defaultCoins;
        this.actionBarIntervalTicks = actionBarIntervalTicks;
    }

    /**
     * config.yml の内容から設定を読み込み、起動時検証を行う。
     *
     * <p>検証は全項目を実施してから問題をまとめて例外にする(1件目で
     * 即座に失敗させない)。アクションバー更新間隔のみは検証エラーとせず、
     * 5未満の場合は5にクランプする(旧挙動維持)。
     *
     * @param config 読み込み対象の設定
     * @return 検証済みの設定
     * @throws SettingsValidationException 検証に失敗した場合(全ての問題を含む)
     */
    public static PluginSettings load(FileConfiguration config) {
        Objects.requireNonNull(config, "config");

        List<String> problems = new ArrayList<>();

        String host = config.getString("database.host", DEFAULT_HOST);
        int port = config.getInt("database.port", DEFAULT_PORT);
        String name = config.getString("database.name", DEFAULT_DATABASE_NAME);
        String username = config.getString("database.username", DEFAULT_USERNAME);
        String password = config.getString("database.password", "");
        long defaultCoins = config.getLong("player.default-coins", DEFAULT_COINS);
        long actionBarIntervalTicks =
                config.getLong("action-bar.update-interval-ticks", DEFAULT_ACTION_BAR_INTERVAL_TICKS);

        if (isBlank(host)) {
            problems.add("database.host を設定してください。");
        }
        if (port < MIN_PORT || port > MAX_PORT) {
            problems.add("database.port は " + MIN_PORT + "〜" + MAX_PORT
                    + " の範囲で設定してください(現在: " + port + ")。");
        }
        if (isBlank(name)) {
            problems.add("database.name を設定してください。");
        }
        if (isBlank(username)) {
            problems.add("database.username を設定してください。");
        }
        if (isBlank(password)) {
            problems.add("config.yml の database.password を設定してください。");
        }
        if (defaultCoins < 0) {
            problems.add("player.default-coins は 0 以上で設定してください(現在: " + defaultCoins + ")。");
        }

        if (!problems.isEmpty()) {
            throw new SettingsValidationException(problems);
        }

        long clampedIntervalTicks = Math.max(actionBarIntervalTicks, MIN_ACTION_BAR_INTERVAL_TICKS);

        return new PluginSettings(
                new DatabaseSettings(host, port, name, username, password),
                defaultCoins,
                clampedIntervalTicks
        );
    }

    /**
     * 文字列が null または空白のみかどうかを判定する。
     *
     * @param value 判定対象の文字列
     * @return null または空白のみの場合 true
     */
    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * データベース接続設定を返す。
     *
     * @return データベース接続設定
     */
    public DatabaseSettings database() {
        return database;
    }

    /**
     * プレイヤーの初期コイン数を返す。
     *
     * @return 初期コイン数(0以上)
     */
    public long defaultCoins() {
        return defaultCoins;
    }

    /**
     * アクションバー更新間隔(tick)を返す。5未満は5にクランプ済み(旧挙動維持)。
     *
     * @return アクションバー更新間隔(tick、5以上)
     */
    public long actionBarIntervalTicks() {
        return actionBarIntervalTicks;
    }

    /**
     * データベース接続設定。
     *
     * @param host     接続先ホスト名
     * @param port     接続先ポート番号(1〜65535)
     * @param database データベース名
     * @param username 接続ユーザー名
     * @param password 接続パスワード
     */
    public record DatabaseSettings(String host, int port, String database, String username, String password) {
    }
}
