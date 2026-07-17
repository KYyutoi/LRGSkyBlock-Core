package me.lrg.skyblock.core.resource.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ManaRegenPolicyTest {

    @Test
    void 最大マナの2パーセントが回復量() {
        assertEquals(20.0, ManaRegenPolicy.regenAmount(1000));
    }

    @Test
    void 最低でも1回復する() {
        assertEquals(1.0, ManaRegenPolicy.regenAmount(10));
    }
}
