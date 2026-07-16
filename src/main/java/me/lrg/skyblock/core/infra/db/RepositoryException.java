package me.lrg.skyblock.core.infra.db;

import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/**
 * Repository層(DBアクセス層)で発生したエラーを表す例外クラス。
 *
 * <p>{@link SQLException} をそのまま上の層へ投げず、Repositoryで起きたエラーとして
 * 扱うために使う。旧実装と異なり、原因となった {@link SQLException} の
 * {@code SQLState} / エラーコードを保持し、呼び出し側で参照できるようにする。
 */
public class RepositoryException extends RuntimeException {

    private final String sqlState;
    private final int errorCode;

    /**
     * @param message メッセージ
     * @param cause   原因となったSQLException
     */
    public RepositoryException(String message, SQLException cause) {
        super(message, Objects.requireNonNull(cause, "cause"));
        this.sqlState = cause.getSQLState();
        this.errorCode = cause.getErrorCode();
    }

    /**
     * 原因となったSQLExceptionのSQLStateを返す。
     *
     * @return SQLState。未設定(null)の場合は空
     */
    public Optional<String> sqlState() {
        return Optional.ofNullable(sqlState);
    }

    /**
     * 原因となったSQLExceptionのベンダー固有エラーコードを返す。
     *
     * @return エラーコード
     */
    public int errorCode() {
        return errorCode;
    }
}
