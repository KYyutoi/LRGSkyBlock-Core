package me.lrg.skyblock.core.stats.domain;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class StatsProfileTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void 生成直後はクリーン() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        assertFalse(p.isDirty());
    }

    @Test
    void setBase同値ではdirtyにならない() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setBase(BaseStatsType.HEALTH, 100);
        assertFalse(p.isDirty());
    }

    @Test
    void setBase異値でdirtyになり値も反映される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setBase(BaseStatsType.HEALTH, 150);
        assertTrue(p.isDirty());
        assertEquals(150.0, p.getBase(BaseStatsType.HEALTH));
    }

    @Test
    void markCleanでdirtyが解除される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setBase(BaseStatsType.STRENGTH, 10);
        assertTrue(p.isDirty());
        p.markClean();
        assertFalse(p.isDirty());
    }

    @Test
    void markDirtyで明示的にdirtyにできる() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.markDirty();
        assertTrue(p.isDirty());
    }

    @Test
    void 未設定のエクストラはデフォルト値を返す() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        assertEquals(StatsType.CRIT_DAMAGE.getDefaultValue(), p.getExtra(StatsType.CRIT_DAMAGE));
        assertEquals(50.0, p.getExtra(StatsType.CRIT_DAMAGE));
        assertEquals(0.0, p.getExtra(StatsType.MINING_FORTUNE));
    }

    @Test
    void setExtra同値ではdirtyにならない() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setExtra(StatsType.CRIT_DAMAGE, StatsType.CRIT_DAMAGE.getDefaultValue());
        assertFalse(p.isDirty());
    }

    @Test
    void setExtra異値でdirtyになり値も反映される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setExtra(StatsType.MINING_FORTUNE, 25);
        assertTrue(p.isDirty());
        assertEquals(25.0, p.getExtra(StatsType.MINING_FORTUNE));
    }
}
