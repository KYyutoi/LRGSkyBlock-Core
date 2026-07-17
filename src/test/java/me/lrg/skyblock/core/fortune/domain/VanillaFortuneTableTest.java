package me.lrg.skyblock.core.fortune.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VanillaFortuneTableTest {
    @Test void 換算テーブル() {
        assertEquals(0.0,  VanillaFortuneTable.miningFortuneFor(0));
        assertEquals(10.0, VanillaFortuneTable.miningFortuneFor(1));
        assertEquals(20.0, VanillaFortuneTable.miningFortuneFor(2));
        assertEquals(30.0, VanillaFortuneTable.miningFortuneFor(3));
        assertEquals(45.0, VanillaFortuneTable.miningFortuneFor(4));
        assertEquals(60.0, VanillaFortuneTable.miningFortuneFor(5));
        assertEquals(75.0, VanillaFortuneTable.miningFortuneFor(6));
    }
}
