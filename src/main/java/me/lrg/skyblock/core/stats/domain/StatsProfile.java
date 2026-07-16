package me.lrg.skyblock.core.stats.domain;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * プレイヤーのベースステータス保持体(旧 StatsData の enum 駆動版)。
 *
 * <p>7種のベースステータスと全 {@link StatsType} のエクストラステータスを保持する。
 * 値が実際に変化したときだけ({@code Double.compare != 0})dirty フラグを立てる。</p>
 */
public final class StatsProfile {

    private final UUID uuid;

    private final EnumMap<BaseStatsType, Double> baseStats = new EnumMap<>(BaseStatsType.class);
    private final EnumMap<StatsType, Double> extraStats = new EnumMap<>(StatsType.class);
    private volatile boolean dirty;

    public StatsProfile(
            UUID uuid,
            double health,
            double mana,
            double strength,
            double defense,
            double speed,
            double criticalChance,
            double magicFind
    ) {
        this.uuid = Objects.requireNonNull(uuid, "uuid");

        baseStats.put(BaseStatsType.HEALTH, health);
        baseStats.put(BaseStatsType.MANA, mana);
        baseStats.put(BaseStatsType.STRENGTH, strength);
        baseStats.put(BaseStatsType.DEFENSE, defense);
        baseStats.put(BaseStatsType.SPEED, speed);
        baseStats.put(BaseStatsType.CRITICAL_CHANCE, criticalChance);
        baseStats.put(BaseStatsType.MAGIC_FIND, magicFind);

        for (StatsType statsType : StatsType.values()) {
            extraStats.put(statsType, statsType.getDefaultValue());
        }

        this.dirty = false;
    }

    public UUID uuid() {
        return uuid;
    }

    public double getBase(BaseStatsType type) {
        Objects.requireNonNull(type, "type");
        return baseStats.getOrDefault(type, 0.0);
    }

    /** ベースステータスを設定する。値が変わった時だけ dirty にする。 */
    public void setBase(BaseStatsType type, double value) {
        Objects.requireNonNull(type, "type");
        double currentValue = getBase(type);
        if (Double.compare(currentValue, value) != 0) {
            baseStats.put(type, value);
            markDirty();
        }
    }

    /** エクストラステータスを取得する。未設定は {@code type.getDefaultValue()}。 */
    public double getExtra(StatsType type) {
        Objects.requireNonNull(type, "type");
        return extraStats.getOrDefault(type, type.getDefaultValue());
    }

    /** エクストラステータスを設定する。値が変わった時だけ dirty にする。 */
    public void setExtra(StatsType type, double value) {
        Objects.requireNonNull(type, "type");
        double currentValue = getExtra(type);
        if (Double.compare(currentValue, value) != 0) {
            extraStats.put(type, value);
            markDirty();
        }
    }

    public Map<StatsType, Double> extraSnapshot() {
        return Map.copyOf(extraStats);
    }

    public boolean isDirty() {
        return dirty;
    }

    public void markDirty() {
        this.dirty = true;
    }

    public void markClean() {
        this.dirty = false;
    }
}
