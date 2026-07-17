package me.lrg.skyblock.core.fortune.domain;

import me.lrg.skyblock.core.stats.domain.StatsType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FortuneRuleSetTest {
    @Test void 最大フォーチュン0以下は無制限() {
        assertEquals(99999.0, new FortuneRuleSet(java.util.Map.of(), 0).clampFortune(99999));
    }
    @Test void 最大フォーチュンでクランプされる() {
        assertEquals(500.0, new FortuneRuleSet(java.util.Map.of(), 500).clampFortune(700));
    }
    @Test void ドロップ許可は明示リストまたは自身() {
        FortuneRule explicit = new FortuneRule(org.bukkit.Material.DIAMOND_ORE, FortuneCategory.ORE,
                java.util.Optional.empty(), 1, java.util.Set.of(org.bukkit.Material.DIAMOND),
                false, true, true);
        assertTrue(explicit.acceptsDrop(org.bukkit.Material.DIAMOND));
        assertFalse(explicit.acceptsDrop(org.bukkit.Material.STONE));
        FortuneRule self = new FortuneRule(org.bukkit.Material.CACTUS, FortuneCategory.FARMING,
                java.util.Optional.of(StatsType.CACTUS_FORTUNE), 1, java.util.Set.of(),
                true, false, true);
        assertTrue(self.acceptsDrop(org.bukkit.Material.CACTUS));
    }
}
