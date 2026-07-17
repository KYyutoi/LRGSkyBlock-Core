package me.lrg.skyblock.core.fortune.domain;

import me.lrg.skyblock.core.common.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FortuneCalculatorTest {

    private static final RandomSource NEVER = () -> 99.999;
    private static final RandomSource ALWAYS = () -> 0.0;

    @Test void フォーチュン0はそのままの個数() {
        assertEquals(3, new FortuneCalculator(NEVER).calculateDropAmount(3, 0));
    }
    @Test void フォーチュン100は2倍保証() {
        assertEquals(2, new FortuneCalculator(NEVER).calculateDropAmount(1, 100));
    }
    @Test void 端数はベース個数ぶんロールされる() {
        // fortune 250: 保証 = base*(1+2)=9, 端数50% が base(3)回全部成功 → 12
        assertEquals(12, new FortuneCalculator(ALWAYS).calculateDropAmount(3, 250));
        assertEquals(9,  new FortuneCalculator(NEVER).calculateDropAmount(3, 250));
    }
    @Test void ベース0以下は常に0() {
        assertEquals(0, new FortuneCalculator(ALWAYS).calculateDropAmount(0, 500));
    }
}
