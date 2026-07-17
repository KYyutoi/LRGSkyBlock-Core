package me.lrg.skyblock.core.player.adapter;

import me.lrg.skyblock.core.infra.db.Database;
import me.lrg.skyblock.core.player.domain.PlayerProfile;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * {@code player_data} テーブルを扱う Repository(アダプタ層)。
 *
 * <p>旧 {@code repository/PlayerRepository} の SQL文・カラム名を逐語的に引き継ぎつつ、
 * try-with-resources と {@link java.sql.SQLException} から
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
 * uuid 文脈を伴うログや読み込み失敗時のプレイヤー通知は呼び出し側({@code PlayerSessionService})が担う。</p>
 */
public final class PlayerRepository {

    private static final String EXISTS_BY_UUID_SQL = """
            SELECT 1
            FROM player_data
            WHERE uuid = ?
            LIMIT 1
            """;

    private static final String LOAD_PLAYER_SQL = """
            SELECT uuid, name, coins
            FROM player_data
            WHERE uuid = ?
            LIMIT 1
            """;

    private static final String CREATE_PLAYER_SQL = """
            INSERT INTO player_data (uuid, name, coins)
            VALUES (?, ?, ?)
            """;

    private static final String SAVE_PLAYER_SQL = """
            UPDATE player_data
            SET name = ?, coins = ?
            WHERE uuid = ?
            """;

    private final Database database;
    private final Logger logger;

    /**
     * @param database DB接続(withConnection/inTransaction 経由でのみ使用)
     * @param logger   ログ出力先(DB操作失敗ログは {@link Database} 側で行うため現状は保持のみ)
     */
    public PlayerRepository(Database database, Logger logger) {
        this.database = Objects.requireNonNull(database, "database");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * 指定したUUIDのプレイヤーデータがDBに存在するか確認する。
     *
     * @param uuid プレイヤーUUID
     * @return 存在するならtrue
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

    /**
     * DBからプレイヤーデータを読み込む。
     *
     * <p>nullは返さず、存在しない場合は {@link Optional#empty()} を返す。</p>
     *
     * @param uuid プレイヤーUUID
     * @return プレイヤーデータ
     */
    public Optional<PlayerProfile> load(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");

        return database.<Optional<PlayerProfile>>withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(LOAD_PLAYER_SQL)) {
                statement.setString(1, uuid.toString());

                try (ResultSet resultSet = statement.executeQuery()) {
                    if (!resultSet.next()) {
                        return Optional.empty();
                    }

                    String name = resultSet.getString("name");
                    long coins = resultSet.getLong("coins");

                    return Optional.of(new PlayerProfile(uuid, name, coins));
                }
            }
        });
    }

    /**
     * 新規プレイヤーデータをDBに作成する。
     *
     * @param profile 作成するプレイヤーデータ
     */
    public void create(PlayerProfile profile) {
        Objects.requireNonNull(profile, "profile");

        database.inTransaction(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(CREATE_PLAYER_SQL)) {
                statement.setString(1, profile.uuid().toString());
                statement.setString(2, profile.name());
                statement.setLong(3, profile.coins());

                statement.executeUpdate();
            }
        });
    }

    /**
     * プレイヤーデータをDBに保存する。
     *
     * @param profile 保存するプレイヤーデータ
     */
    public void save(PlayerProfile profile) {
        Objects.requireNonNull(profile, "profile");

        database.inTransaction(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(SAVE_PLAYER_SQL)) {
                statement.setString(1, profile.name());
                statement.setLong(2, profile.coins());
                statement.setString(3, profile.uuid().toString());

                statement.executeUpdate();
            }
        });
    }
}
