package me.lrg.skyblock.core.stats.domain;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * 1レイヤー分のステータス補正(旧 StatsModifierData)。
 *
 * <p>スレッド安全性のため各操作は {@code synchronized}。値が 0 のエントリは保持せず
 * プルーニングして空判定を軽くする。</p>
 */
public final class StatModifiers {

    private final EnumMap<BaseStatsType, Double> baseStats = new EnumMap<>(BaseStatsType.class);
    private final EnumMap<StatsType, Double> extraStats = new EnumMap<>(StatsType.class);

    public synchronized double getBase(BaseStatsType type) {
        Objects.requireNonNull(type, "type");
        return baseStats.getOrDefault(type, 0.0);
    }

    public synchronized void setBase(BaseStatsType type, double value) {
        Objects.requireNonNull(type, "type");

        if (Double.compare(value, 0.0) == 0) {
            baseStats.remove(type);
            return;
        }

        baseStats.put(type, value);
    }

    public synchronized double getExtra(StatsType type) {
        Objects.requireNonNull(type, "type");
        return extraStats.getOrDefault(type, 0.0);
    }

    public synchronized void setExtra(StatsType type, double value) {
        Objects.requireNonNull(type, "type");

        if (Double.compare(value, 0.0) == 0) {
            extraStats.remove(type);
            return;
        }

        extraStats.put(type, value);
    }

    public synchronized boolean isEmpty() {
        return baseStats.isEmpty() && extraStats.isEmpty();
    }

    public synchronized Map<BaseStatsType, Double> baseSnapshot() {
        return Map.copyOf(baseStats);
    }

    public synchronized Map<StatsType, Double> extraSnapshot() {
        return Map.copyOf(extraStats);
    }

    /**
     * 元と独立したコピーを生成する。
     *
     * @param source コピー元
     * @return 元の値を引き継いだ独立したインスタンス
     */
    public static StatModifiers copyOf(StatModifiers source) {
        Objects.requireNonNull(source, "source");
        StatModifiers copy = new StatModifiers();
        source.baseSnapshot().forEach(copy::setBase);
        source.extraSnapshot().forEach(copy::setExtra);
        return copy;
    }
}
