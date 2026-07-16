package me.lrg.skyblock.core.stats.domain;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * ベースプロファイルとレイヤー補正から最終ステータスを算出する純粋関数。
 *
 * <p>プレイヤーごとのレイヤー管理状態は持たない。呼び出し側が組み立てた
 * レイヤーマップを受け取って合算・サニタイズするだけ。</p>
 */
public final class StatsCalculator {

    private StatsCalculator() {
    }

    /**
     * ベース値へレイヤー補正を合算し、サニタイズした最終ステータスを返す。
     *
     * @param profile ベースプロファイル
     * @param layers  レイヤーごとの補正(null 可 = 補正なし)
     * @return 合算・サニタイズ済みの最終ステータス
     */
    public static CalculatedStats calculate(StatsProfile profile, Map<StatsLayer, StatModifiers> layers) {
        Objects.requireNonNull(profile, "profile");

        UUID uuid = profile.uuid();

        double health = profile.getBase(BaseStatsType.HEALTH);
        double mana = profile.getBase(BaseStatsType.MANA);
        double strength = profile.getBase(BaseStatsType.STRENGTH);
        double defense = profile.getBase(BaseStatsType.DEFENSE);
        double speed = profile.getBase(BaseStatsType.SPEED);
        double criticalChance = profile.getBase(BaseStatsType.CRITICAL_CHANCE);
        double magicFind = profile.getBase(BaseStatsType.MAGIC_FIND);

        EnumMap<StatsType, Double> extraStats = new EnumMap<>(StatsType.class);
        for (StatsType statsType : StatsType.values()) {
            extraStats.put(statsType, profile.getExtra(statsType));
        }

        if (layers != null) {
            for (StatsLayer layer : StatsLayer.values()) {
                StatModifiers modifiers = layers.get(layer);
                if (modifiers == null) {
                    continue;
                }

                health += modifiers.getBase(BaseStatsType.HEALTH);
                mana += modifiers.getBase(BaseStatsType.MANA);
                strength += modifiers.getBase(BaseStatsType.STRENGTH);
                defense += modifiers.getBase(BaseStatsType.DEFENSE);
                speed += modifiers.getBase(BaseStatsType.SPEED);
                criticalChance += modifiers.getBase(BaseStatsType.CRITICAL_CHANCE);
                magicFind += modifiers.getBase(BaseStatsType.MAGIC_FIND);

                for (Map.Entry<StatsType, Double> entry : modifiers.extraSnapshot().entrySet()) {
                    extraStats.merge(entry.getKey(), entry.getValue(), Double::sum);
                }
            }
        }

        return new CalculatedStats(
                uuid,
                sanitizeNonNegative(health),
                sanitizeNonNegative(mana),
                sanitizeNonNegative(strength),
                sanitizeNonNegative(defense),
                sanitizeNonNegative(speed),
                clamp(criticalChance, 0.0, 100.0),
                sanitizeNonNegative(magicFind),
                sanitizeExtraStats(extraStats)
        );
    }

    private static EnumMap<StatsType, Double> sanitizeExtraStats(EnumMap<StatsType, Double> values) {
        EnumMap<StatsType, Double> sanitized = new EnumMap<>(StatsType.class);
        for (StatsType statsType : StatsType.values()) {
            sanitized.put(statsType, sanitizeNonNegative(values.getOrDefault(statsType, statsType.getDefaultValue())));
        }
        return sanitized;
    }

    private static double sanitizeNonNegative(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, value);
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
