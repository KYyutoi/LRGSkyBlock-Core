package me.lrg.skyblock.core.stats.adapter;

import me.lrg.skyblock.core.infra.db.Database;
import me.lrg.skyblock.core.stats.domain.BaseStatsType;
import me.lrg.skyblock.core.stats.domain.StatsProfile;
import me.lrg.skyblock.core.stats.domain.StatsType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * {@code player_stats} / {@code player_extra_stats} テーブルを扱う Repository(アダプタ層)。
 *
 * <p>旧 {@code repository/StatsRepository} の SQL文・カラム名を逐語的に引き継ぎつつ、
 * try-with-resources と {@link SQLException} から
 * {@link me.lrg.skyblock.core.infra.db.RepositoryException RepositoryException} への
 * ラップ・トランザクション管理を {@link Database#withConnection(Database.SQLFunction)} /
 * {@link Database#inTransaction(Database.SQLConsumer)} へ委譲する。</p>
 *
 * <p>方針:
 * <ul>
 *     <li>SQL はこのクラスにのみ書く</li>
 *     <li>ゲームロジックは書かない</li>
 *     <li>Bukkit API は使わない</li>
 * </ul>
 *
 * <p>DB操作失敗時の {@code SEVERE} ログは {@link Database} 側で一元化されている(汎用文言)。
 * uuid 文脈を伴うログや読み込み失敗時のプレイヤー通知は呼び出し側({@code StatsService})が担う。</p>
 */
public final class StatsRepository {

    private static final String EXISTS_BY_UUID_SQL = """
            SELECT 1
            FROM player_stats
            WHERE uuid = ?
            LIMIT 1
            """;

    private static final String LOAD_STATS_SQL = """
            SELECT uuid, health, mana, strength, defense, speed, critical_chance, magic_find
            FROM player_stats
            WHERE uuid = ?
            LIMIT 1
            """;

    private static final String CREATE_STATS_SQL = """
            INSERT INTO player_stats (
                uuid,
                health,
                mana,
                strength,
                defense,
                speed,
                critical_chance,
                magic_find
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SAVE_STATS_SQL = """
            UPDATE player_stats
            SET health = ?,
                mana = ?,
                strength = ?,
                defense = ?,
                speed = ?,
                critical_chance = ?,
                magic_find = ?
            WHERE uuid = ?
            """;

    private static final String LOAD_EXTRA_STATS_SQL = """
            SELECT stat_key, value
            FROM player_extra_stats
            WHERE uuid = ?
            """;

    private static final String DELETE_EXTRA_STATS_SQL = """
            DELETE FROM player_extra_stats
            WHERE uuid = ?
            """;

    private static final String INSERT_EXTRA_STATS_SQL = """
            INSERT INTO player_extra_stats (uuid, stat_key, value)
            VALUES (?, ?, ?)
            """;

    private final Database database;
    private final Logger logger;

    /**
     * @param database DB接続(withConnection/inTransaction 経由でのみ使用)
     * @param logger   ログ出力先(DB操作失敗ログは {@link Database} 側で行うため現状は保持のみ)
     */
    public StatsRepository(Database database, Logger logger) {
        this.database = Objects.requireNonNull(database, "database");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * ベースステータスとエクストラステータスをまとめて読み込む。
     *
     * @param uuid プレイヤー UUID
     * @return 存在すればプロファイル、行が無ければ空
     */
    public Optional<StatsProfile> load(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        return database.<Optional<StatsProfile>>withConnection(connection -> {
            StatsProfile profile = loadBaseStats(connection, uuid);
            if (profile == null) {
                return Optional.empty();
            }

            loadExtraStats(connection, profile);
            return Optional.of(profile);
        });
    }

    /**
     * 新規プロファイルをベース・エクストラともに1トランザクションで作成する。
     *
     * @param profile 作成するプロファイル
     */
    public void create(StatsProfile profile) {
        Objects.requireNonNull(profile, "profile");

        database.inTransaction(connection -> {
            createBaseStats(connection, profile);
            saveExtraStats(connection, profile);
        });
    }

    /**
     * 既存プロファイルをベース更新・エクストラ全入れ替えで1トランザクションで保存する。
     *
     * @param profile 保存するプロファイル
     */
    public void save(StatsProfile profile) {
        Objects.requireNonNull(profile, "profile");

        database.inTransaction(connection -> {
            saveBaseStats(connection, profile);
            deleteExtraStats(connection, profile.uuid());
            saveExtraStats(connection, profile);
        });
    }

    /**
     * {@code player_stats} に該当 uuid の行が存在するかを返す。
     *
     * @param uuid プレイヤー UUID
     * @return 存在すれば true
     */
    public boolean exists(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        return database.<Boolean>withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(EXISTS_BY_UUID_SQL)) {
                statement.setString(1, uuid.toString());

                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next();
                }
            }
        });
    }

    private StatsProfile loadBaseStats(Connection connection, UUID uuid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(LOAD_STATS_SQL)) {
            statement.setString(1, uuid.toString());

            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return null;
                }

                return new StatsProfile(
                        uuid,
                        resultSet.getDouble("health"),
                        resultSet.getDouble("mana"),
                        resultSet.getDouble("strength"),
                        resultSet.getDouble("defense"),
                        resultSet.getDouble("speed"),
                        resultSet.getDouble("critical_chance"),
                        resultSet.getDouble("magic_find")
                );
            }
        }
    }

    private void loadExtraStats(Connection connection, StatsProfile profile) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(LOAD_EXTRA_STATS_SQL)) {
            statement.setString(1, profile.uuid().toString());

            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String statKey = resultSet.getString("stat_key");
                    double value = resultSet.getDouble("value");

                    StatsType.fromKey(statKey)
                            .ifPresent(statsType -> profile.setExtra(statsType, value));
                }
            }
        }
    }

    private void createBaseStats(Connection connection, StatsProfile profile) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(CREATE_STATS_SQL)) {
            statement.setString(1, profile.uuid().toString());
            statement.setDouble(2, profile.getBase(BaseStatsType.HEALTH));
            statement.setDouble(3, profile.getBase(BaseStatsType.MANA));
            statement.setDouble(4, profile.getBase(BaseStatsType.STRENGTH));
            statement.setDouble(5, profile.getBase(BaseStatsType.DEFENSE));
            statement.setDouble(6, profile.getBase(BaseStatsType.SPEED));
            statement.setDouble(7, profile.getBase(BaseStatsType.CRITICAL_CHANCE));
            statement.setDouble(8, profile.getBase(BaseStatsType.MAGIC_FIND));

            statement.executeUpdate();
        }
    }

    private void saveBaseStats(Connection connection, StatsProfile profile) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SAVE_STATS_SQL)) {
            statement.setDouble(1, profile.getBase(BaseStatsType.HEALTH));
            statement.setDouble(2, profile.getBase(BaseStatsType.MANA));
            statement.setDouble(3, profile.getBase(BaseStatsType.STRENGTH));
            statement.setDouble(4, profile.getBase(BaseStatsType.DEFENSE));
            statement.setDouble(5, profile.getBase(BaseStatsType.SPEED));
            statement.setDouble(6, profile.getBase(BaseStatsType.CRITICAL_CHANCE));
            statement.setDouble(7, profile.getBase(BaseStatsType.MAGIC_FIND));
            statement.setString(8, profile.uuid().toString());

            statement.executeUpdate();
        }
    }

    private void deleteExtraStats(Connection connection, UUID uuid) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(DELETE_EXTRA_STATS_SQL)) {
            statement.setString(1, uuid.toString());
            statement.executeUpdate();
        }
    }

    private void saveExtraStats(Connection connection, StatsProfile profile) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_EXTRA_STATS_SQL)) {
            for (Map.Entry<StatsType, Double> entry : profile.extraSnapshot().entrySet()) {
                statement.setString(1, profile.uuid().toString());
                statement.setString(2, entry.getKey().getKey());
                statement.setDouble(3, entry.getValue());
                statement.addBatch();
            }

            statement.executeBatch();
        }
    }
}
