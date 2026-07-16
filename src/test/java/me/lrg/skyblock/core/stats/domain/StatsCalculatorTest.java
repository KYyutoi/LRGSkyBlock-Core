package me.lrg.skyblock.core.stats.domain;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class StatsCalculatorTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void レイヤーなしはベース値がそのまま出る() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        CalculatedStats c = StatsCalculator.calculate(p, null);
        assertEquals(100.0, c.getHealth());
        assertEquals(30.0, c.getCriticalChance());
    }

    @Test
    void 複数レイヤーのベースステータスは加算される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        StatModifiers equip = new StatModifiers();
        equip.setBase(BaseStatsType.HEALTH, 50);
        StatModifiers skill = new StatModifiers();
        skill.setBase(BaseStatsType.HEALTH, 25);
        CalculatedStats c = StatsCalculator.calculate(p,
                Map.of(StatsLayer.EQUIPMENT, equip, StatsLayer.SKILL, skill));
        assertEquals(175.0, c.getHealth());
    }

    @Test
    void エクストラステータスもレイヤー合算される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setExtra(StatsType.MINING_FORTUNE, 10);
        StatModifiers m = new StatModifiers();
        m.setExtra(StatsType.MINING_FORTUNE, 15);
        CalculatedStats c = StatsCalculator.calculate(p, Map.of(StatsLayer.PET, m));
        assertEquals(25.0, c.getExtraStat(StatsType.MINING_FORTUNE));
    }

    @Test
    void 負の合計は0に切り上げられる() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        StatModifiers m = new StatModifiers();
        m.setBase(BaseStatsType.STRENGTH, -50);
        CalculatedStats c = StatsCalculator.calculate(p, Map.of(StatsLayer.TEMPORARY, m));
        assertEquals(0.0, c.getStrength());
    }

    @Test
    void クリティカル率は0から100にクランプされる() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 90, 0);
        StatModifiers m = new StatModifiers();
        m.setBase(BaseStatsType.CRITICAL_CHANCE, 50);
        CalculatedStats c = StatsCalculator.calculate(p, Map.of(StatsLayer.EQUIPMENT, m));
        assertEquals(100.0, c.getCriticalChance());
    }

    @Test
    void 非有限値は無害化される() {
        StatsProfile p = new StatsProfile(ID, Double.NaN, 100, 0, 0, 100, 30, 0);
        CalculatedStats c = StatsCalculator.calculate(p, null);
        assertEquals(0.0, c.getHealth());
    }
}
