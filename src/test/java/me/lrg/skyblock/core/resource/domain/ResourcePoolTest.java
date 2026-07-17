package me.lrg.skyblock.core.resource.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourcePoolTest {

    @Test
    void 最大値変更時に現在値比率が保存される() {
        // 100/200 (50%) → newMax 400 → 200
        assertEquals(200.0, ResourcePool.rescalePreservingRatio(200, 100, 400));
    }

    @Test
    void 旧最大値が0以下なら比率は1として扱う() {
        assertEquals(300.0, ResourcePool.rescalePreservingRatio(0, 50, 300));
    }

    @Test
    void 現在値が旧最大値超過でも比率は1にクランプ() {
        assertEquals(100.0, ResourcePool.rescalePreservingRatio(50, 80, 100));
    }

    @Test
    void クランプの境界() {
        assertEquals(1.0, ResourcePool.clamp(-5, 1, 10));
        assertEquals(10.0, ResourcePool.clamp(15, 1, 10));
        assertEquals(5.0, ResourcePool.clamp(5, 1, 10));
    }
}
