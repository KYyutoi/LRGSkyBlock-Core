package me.lrg.skyblock.core.combat.domain;

import me.lrg.skyblock.core.combat.domain.DamageCalculator.AttackResult;
import me.lrg.skyblock.core.common.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DamageCalculatorTest {

    private static final RandomSource NEVER_CRIT = () -> 99.999;
    private static final RandomSource ALWAYS_CRIT = () -> 0.0;

    @Test
    void ストレングス補正が乗る() {
        AttackResult r = new DamageCalculator(NEVER_CRIT).calculateAttack(10, 50, 0, 0);
        assertEquals(15.0, r.damage());
        assertFalse(r.critical());
    }

    @Test
    void クリティカルでクリダメ補正が乗る() {
        AttackResult r = new DamageCalculator(ALWAYS_CRIT).calculateAttack(10, 0, 100, 50);
        assertEquals(15.0, r.damage());
        assertTrue(r.critical());
    }

    @Test
    void クリティカル率0では発動しない() {
        AttackResult r = new DamageCalculator(ALWAYS_CRIT).calculateAttack(10, 0, 0, 50);
        assertFalse(r.critical());
    }

    @Test
    void 負のストレングスは0扱い() {
        AttackResult r = new DamageCalculator(NEVER_CRIT).calculateAttack(10, -30, 0, 0);
        assertEquals(10.0, r.damage());
    }

    @Test
    void 防御は逓減式で軽減する() {
        assertEquals(50.0, DamageCalculator.applyDefense(100, 100)); // 100 * 100/200
        assertEquals(100.0, DamageCalculator.applyDefense(100, 0));
    }
}
