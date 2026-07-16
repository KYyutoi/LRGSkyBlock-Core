package me.lrg.skyblock.core.stats.domain;

import java.util.UUID;

/**
 * ステータスのデフォルト値・境界値の一元管理。
 *
 * <p>旧 StatsManager に散在していた定数群をここへ集約する。</p>
 */
public final class StatsDefaults {

    public static final double HEALTH = 100.0, MANA = 100.0, STRENGTH = 0.0, DEFENSE = 0.0,
                               SPEED = 100.0, CRITICAL_CHANCE = 30.0, MAGIC_FIND = 0.0;
    public static final double MIN_HEALTH = 1.0, MAX_HEALTH = 10000.0, MAX_VISUAL_HEALTH = 40.0;
    public static final double MIN_MANA = 0.0, MAX_MANA = 1000000.0;
    public static final double MANA_REGEN_PERCENT_PER_TICK = 0.02;
    public static final double SPEED_TO_MOVEMENT_SPEED_RATE = 0.001;
    public static final double MIN_MOVEMENT_SPEED = 0.0, MAX_MOVEMENT_SPEED = 1.0;

    private StatsDefaults() {
    }

    /**
     * デフォルト値で初期化した新規プロファイルを生成する。
     *
     * @param uuid プレイヤー UUID
     * @return デフォルト値のプロファイル
     */
    public static StatsProfile newDefaultProfile(UUID uuid) {
        return new StatsProfile(uuid, HEALTH, MANA, STRENGTH, DEFENSE, SPEED, CRITICAL_CHANCE, MAGIC_FIND);
    }
}
