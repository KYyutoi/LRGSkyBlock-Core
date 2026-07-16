package me.lrg.skyblock.core.infra.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * DBスキーマをバージョン付きステップのリストで管理し、未適用分のみを順に適用するクラス。
 *
 * <p>旧 {@code StatsSchemaMigrator}(schema_versions / player_stats / player_extra_stats の
 * 作成・カラム補完・データ正規化)をv1として取り込み、v2で {@code player_data} テーブルの
 * {@code CREATE TABLE IF NOT EXISTS} を追加する。旧実装では {@code player_data} が
 * どこからも自動作成されないバグがあったため、v2の追加はその修正を兼ねる。
 *
 * <p>適用済みバージョンは {@code schema_versions} テーブルの {@code schema_name = 'stats'} 行の
 * 最大 version 値で判定する。既にversion=1が記録済みの既存DBではv1は再適用されずスキップされ、
 * v2のみが適用される。
 */
public final class SchemaMigrator {

    /** schema_versions.schema_name に記録するスキーマ名(旧実装から踏襲)。 */
    private static final String SCHEMA_NAME = "stats";

    private static final String CREATE_SCHEMA_VERSION_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS schema_versions (
                schema_name VARCHAR(64) NOT NULL PRIMARY KEY,
                version INT NOT NULL,
                updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;

    private static final String CREATE_PLAYER_EXTRA_STATS_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS player_extra_stats (
                uuid VARCHAR(36) NOT NULL,
                stat_key VARCHAR(64) NOT NULL,
                value DOUBLE NOT NULL DEFAULT 0,
                PRIMARY KEY (uuid, stat_key)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;

    /**
     * player_data テーブル定義(v2)。カラムは旧 PlayerRepository のSQL
     * (uuid / name / coins のみを読み書きする)から逆算した最小構成。
     */
    private static final String CREATE_PLAYER_DATA_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS player_data (
                uuid VARCHAR(36) PRIMARY KEY,
                name VARCHAR(16) NOT NULL,
                coins BIGINT NOT NULL DEFAULT 0
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """;

    private static final String COLUMN_EXISTS_SQL = """
            SELECT COUNT(*)
            FROM information_schema.columns
            WHERE table_schema = DATABASE()
              AND table_name = ?
              AND column_name = ?
            """;

    private static final String SELECT_MAX_SCHEMA_VERSION_SQL = """
            SELECT MAX(version)
            FROM schema_versions
            WHERE schema_name = ?
            """;

    private static final String UPDATE_SCHEMA_VERSION_SQL = """
            INSERT INTO schema_versions (schema_name, version)
            VALUES (?, ?)
            ON DUPLICATE KEY UPDATE version = VALUES(version)
            """;

    /**
     * player_stats のカラム定義(カラム名→型定義)。CREATE文・ALTER文の両方をこの単一の
     * Mapから生成する(旧実装ではCREATE文とALTER文それぞれに同じ定義が別々に
     * ハードコードされており、二重管理になっていた)。
     */
    private static final Map<String, String> PLAYER_STATS_COLUMNS = buildPlayerStatsColumns();

    private static final String CREATE_PLAYER_STATS_TABLE_SQL = buildCreatePlayerStatsTableSql(PLAYER_STATS_COLUMNS);

    private final Database database;
    private final Logger logger;
    private final List<Migration> migrations;

    /**
     * @param database DB接続
     * @param logger   ログ出力先
     */
    public SchemaMigrator(Database database, Logger logger) {
        this.database = Objects.requireNonNull(database, "database");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.migrations = List.of(
                new Migration(
                        1,
                        "schema_versions/player_stats/player_extra_stats の作成、カラム補完、データ正規化",
                        this::applyV1
                ),
                new Migration(
                        2,
                        "player_data テーブルの作成(自動作成バグ修正)",
                        this::applyV2
                )
        );
    }

    /**
     * 未適用バージョンのマイグレーションを、バージョンの昇順で順に適用する。
     *
     * <p>適用済みバージョンは {@code schema_versions} テーブルの最大 version 値で判定するため、
     * schema_versions テーブル自体は判定前に(未作成なら空の状態で)作成しておく。
     *
     * @throws RepositoryException マイグレーションに失敗した場合
     */
    public void migrate() {
        database.inTransaction(this::ensureSchemaVersionsTable);

        int currentVersion = database.<Integer>withConnection(this::readCurrentVersion);

        for (Migration migration : migrations) {
            if (migration.version() <= currentVersion) {
                continue;
            }

            applyMigration(migration);
        }
    }

    private void applyMigration(Migration migration) {
        database.inTransaction(connection -> {
            migration.step().accept(connection);
            updateSchemaVersion(connection, migration.version());
        });

        logger.info("DBスキーマをv" + migration.version() + "へ更新しました。(" + migration.description() + ")");
    }

    private void ensureSchemaVersionsTable(Connection connection) throws SQLException {
        executeStatement(connection, CREATE_SCHEMA_VERSION_TABLE_SQL);
    }

    private int readCurrentVersion(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SELECT_MAX_SCHEMA_VERSION_SQL)) {
            statement.setString(1, SCHEMA_NAME);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return 0;
                }

                int version = resultSet.getInt(1);
                return resultSet.wasNull() ? 0 : version;
            }
        }
    }

    /**
     * v1: 旧 StatsSchemaMigrator と同一内容。schema_versions / player_stats / player_extra_stats の
     * 作成、player_stats の不足カラム補完、player_stats / player_extra_stats のデータ正規化を行う。
     */
    private void applyV1(Connection connection) throws SQLException {
        executeStatement(connection, CREATE_SCHEMA_VERSION_TABLE_SQL);
        executeStatement(connection, CREATE_PLAYER_STATS_TABLE_SQL);
        executeStatement(connection, CREATE_PLAYER_EXTRA_STATS_TABLE_SQL);

        addMissingPlayerStatsColumns(connection);
        normalizePlayerStats(connection);
        normalizeExtraStats(connection);
    }

    /**
     * v2: player_data の CREATE TABLE IF NOT EXISTS(旧実装で player_data が
     * 自動作成されなかったバグの修正)。
     */
    private void applyV2(Connection connection) throws SQLException {
        executeStatement(connection, CREATE_PLAYER_DATA_TABLE_SQL);
    }

    private void addMissingPlayerStatsColumns(Connection connection) throws SQLException {
        for (Map.Entry<String, String> entry : PLAYER_STATS_COLUMNS.entrySet()) {
            addColumnIfMissing(connection, "player_stats", entry.getKey(), entry.getValue());
        }
    }

    private void addColumnIfMissing(
            Connection connection,
            String tableName,
            String columnName,
            String definition
    ) throws SQLException {
        if (columnExists(connection, tableName, columnName)) {
            return;
        }

        String sql = "ALTER TABLE `" + tableName + "` ADD COLUMN `" + columnName + "` " + definition;
        executeStatement(connection, sql);
        logger.info(tableName + "." + columnName + " を追加しました。");
    }

    private boolean columnExists(Connection connection, String tableName, String columnName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(COLUMN_EXISTS_SQL)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);

            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() && resultSet.getInt(1) > 0;
            }
        }
    }

    private void normalizePlayerStats(Connection connection) throws SQLException {
        executeStatement(connection, "UPDATE player_stats SET health = 100 WHERE health IS NULL OR health < 1");
        executeStatement(connection, "UPDATE player_stats SET mana = 100 WHERE mana IS NULL OR mana < 0");
        executeStatement(connection, "UPDATE player_stats SET strength = 0 WHERE strength IS NULL OR strength < 0");
        executeStatement(connection, "UPDATE player_stats SET defense = 0 WHERE defense IS NULL OR defense < 0");
        executeStatement(connection, "UPDATE player_stats SET speed = 100 WHERE speed IS NULL OR speed < 0");
        executeStatement(connection, "UPDATE player_stats SET critical_chance = 30 WHERE critical_chance IS NULL");
        executeStatement(connection, "UPDATE player_stats SET critical_chance = 0 WHERE critical_chance < 0");
        executeStatement(connection, "UPDATE player_stats SET critical_chance = 100 WHERE critical_chance > 100");
        executeStatement(connection, "UPDATE player_stats SET magic_find = 0 WHERE magic_find IS NULL OR magic_find < 0");
    }

    private void normalizeExtraStats(Connection connection) throws SQLException {
        executeStatement(connection, "UPDATE player_extra_stats SET value = 0 WHERE value IS NULL OR value < 0");
        executeStatement(connection, "DELETE FROM player_extra_stats WHERE stat_key = 'intelligence'");
    }

    private void updateSchemaVersion(Connection connection, int version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(UPDATE_SCHEMA_VERSION_SQL)) {
            statement.setString(1, SCHEMA_NAME);
            statement.setInt(2, version);
            statement.executeUpdate();
        }
    }

    private void executeStatement(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private static Map<String, String> buildPlayerStatsColumns() {
        Map<String, String> columns = new LinkedHashMap<>();
        columns.put("health", "DOUBLE NOT NULL DEFAULT 100");
        columns.put("mana", "DOUBLE NOT NULL DEFAULT 100");
        columns.put("strength", "DOUBLE NOT NULL DEFAULT 0");
        columns.put("defense", "DOUBLE NOT NULL DEFAULT 0");
        columns.put("speed", "DOUBLE NOT NULL DEFAULT 100");
        columns.put("critical_chance", "DOUBLE NOT NULL DEFAULT 30");
        columns.put("magic_find", "DOUBLE NOT NULL DEFAULT 0");
        return Collections.unmodifiableMap(columns);
    }

    private static String buildCreatePlayerStatsTableSql(Map<String, String> columns) {
        StringBuilder sql = new StringBuilder();
        sql.append("CREATE TABLE IF NOT EXISTS player_stats (\n");
        sql.append("    uuid VARCHAR(36) NOT NULL PRIMARY KEY,\n");

        int index = 0;
        for (Map.Entry<String, String> entry : columns.entrySet()) {
            sql.append("    ").append(entry.getKey()).append(' ').append(entry.getValue());
            index++;
            sql.append(index < columns.size() ? ",\n" : "\n");
        }

        sql.append(") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci\n");
        return sql.toString();
    }

    /**
     * 1件のスキーマ変更ステップ。
     *
     * @param version     バージョン番号(1始まり、昇順)
     * @param description ログ出力用の説明
     * @param step        実際にDDL/DMLを実行する処理
     */
    private record Migration(int version, String description, Database.SQLConsumer step) {
    }
}
