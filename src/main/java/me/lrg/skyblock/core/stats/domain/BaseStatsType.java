package me.lrg.skyblock.core.stats.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * ベースとなる7種のステータス種別。
 *
 * <p>体力・マナといった主要ステータスを表し、レイヤー補正や計算の対象となる。</p>
 */
public enum BaseStatsType {

    HEALTH,
    MANA,
    STRENGTH,
    DEFENSE,
    SPEED,
    CRITICAL_CHANCE,
    MAGIC_FIND;

    /** 小文字スネークキー("critical_chance" 等)。コマンド入力・DBカラム対応に使う。 */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * キー文字列から対応する種別を解決する。
     *
     * @param raw 小文字スネークキー(大文字小文字は無視、null 可)
     * @return 一致する種別。存在しなければ空
     */
    public static Optional<BaseStatsType> fromKey(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(type -> type.key().equalsIgnoreCase(raw))
                .findFirst();
    }
}
