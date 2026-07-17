package me.lrg.skyblock.core.economy.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoinMathTest {
    @Test void 加算できる() { assertEquals(150, CoinMath.add(100, 50).getAsLong()); }
    @Test void 負の加算は拒否() { assertTrue(CoinMath.add(100, -1).isEmpty()); }
    @Test void オーバーフローは拒否() { assertTrue(CoinMath.add(Long.MAX_VALUE, 1).isEmpty()); }
    @Test void 減算できる() { assertEquals(50, CoinMath.subtract(100, 50).getAsLong()); }
    @Test void 残高不足は拒否() { assertTrue(CoinMath.subtract(100, 101).isEmpty()); }
    @Test void 負の減算は拒否() { assertTrue(CoinMath.subtract(100, -1).isEmpty()); }
}
