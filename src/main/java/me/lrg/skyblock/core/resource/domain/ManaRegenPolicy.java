package me.lrg.skyblock.core.resource.domain;

import me.lrg.skyblock.core.stats.domain.StatsDefaults;

/**
 * マナの自動回復量を算出する純粋関数。
 *
 * <p>旧 StatsManager#regenerateManaForOnlinePlayers に含まれていた
 * 回復量計算式を切り出したもの。</p>
 */
public final class ManaRegenPolicy {

    private ManaRegenPolicy() {
    }

    /**
     * 最大マナに対する1ティックあたりの回復量を算出する。
     *
     * <p>最大マナの {@link StatsDefaults#MANA_REGEN_PERCENT_PER_TICK} 割合を基本としつつ、
     * 最低でも 1.0 は回復する。</p>
     *
     * @param maxMana 最大マナ
     * @return 回復量
     */
    public static double regenAmount(double maxMana) {
        return Math.max(1.0, maxMana * StatsDefaults.MANA_REGEN_PERCENT_PER_TICK);
    }
}
