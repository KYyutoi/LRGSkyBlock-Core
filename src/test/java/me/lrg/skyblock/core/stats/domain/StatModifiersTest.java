package me.lrg.skyblock.core.stats.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StatModifiersTest {

    @Test
    void 新規モディファイアは空() {
        StatModifiers m = new StatModifiers();
        assertTrue(m.isEmpty());
        assertTrue(m.baseSnapshot().isEmpty());
        assertTrue(m.extraSnapshot().isEmpty());
    }

    @Test
    void ベースをゼロにセットするとエントリが削除される() {
        StatModifiers m = new StatModifiers();
        m.setBase(BaseStatsType.HEALTH, 50);
        assertFalse(m.isEmpty());
        assertEquals(50.0, m.getBase(BaseStatsType.HEALTH));

        m.setBase(BaseStatsType.HEALTH, 0);
        assertTrue(m.isEmpty());
        assertTrue(m.baseSnapshot().isEmpty());
        assertEquals(0.0, m.getBase(BaseStatsType.HEALTH));
    }

    @Test
    void エクストラをゼロにセットするとエントリが削除される() {
        StatModifiers m = new StatModifiers();
        m.setExtra(StatsType.MINING_FORTUNE, 10);
        assertFalse(m.isEmpty());
        assertEquals(10.0, m.getExtra(StatsType.MINING_FORTUNE));

        m.setExtra(StatsType.MINING_FORTUNE, 0);
        assertTrue(m.isEmpty());
        assertTrue(m.extraSnapshot().isEmpty());
        assertEquals(0.0, m.getExtra(StatsType.MINING_FORTUNE));
    }

    @Test
    void copyOfは独立したコピーを作る() {
        StatModifiers src = new StatModifiers();
        src.setBase(BaseStatsType.STRENGTH, 20);
        src.setExtra(StatsType.MINING_FORTUNE, 5);

        StatModifiers copy = StatModifiers.copyOf(src);
        assertEquals(20.0, copy.getBase(BaseStatsType.STRENGTH));
        assertEquals(5.0, copy.getExtra(StatsType.MINING_FORTUNE));

        // 元を変更してもコピーには影響しない
        src.setBase(BaseStatsType.STRENGTH, 99);
        assertEquals(20.0, copy.getBase(BaseStatsType.STRENGTH));

        // コピーを変更しても元には影響しない
        copy.setExtra(StatsType.MINING_FORTUNE, 100);
        assertEquals(5.0, src.getExtra(StatsType.MINING_FORTUNE));
    }
}
