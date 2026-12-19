package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WS-CRASH-61040E66 回归：真机 8 分钟 6 次 detach 后 native abort。
 * 守卫必须在同形态下熔断 Vulkan，正常切页不误熔断，窗口外自动恢复。
 */
class SwapChainGuardTest {

    @Test
    fun crashShapeTripsCircuitBreaker() {
        val g = SwapChainGuard()
        val t0 = 1_000_000L
        // 真机面包屑间隔近似：0s/171s/283s/375s/390s/402s
        val offsets = listOf(0L, 171_000L, 283_000L, 375_000L, 390_000L, 402_000L)
        var inWindow = 0
        for (off in offsets) inWindow = g.onDetach(t0 + off)
        assertEquals(6, inWindow)
        assertEquals(6, g.totalDetaches)
        assertTrue(g.shouldForceOpenGl(t0 + 402_000L))
    }

    @Test
    fun normalPageSwitchDoesNotTrip() {
        val g = SwapChainGuard()
        val t0 = 1_000_000L
        g.onDetach(t0)
        g.onDetach(t0 + 60_000L)
        g.onDetach(t0 + 120_000L)
        assertFalse(g.shouldForceOpenGl(t0 + 120_000L))
    }

    @Test
    fun breakerRecoversAfterWindow() {
        val g = SwapChainGuard()
        val t0 = 1_000_000L
        repeat(4) { g.onDetach(t0 + it * 1_000L) }
        assertTrue(g.shouldForceOpenGl(t0 + 3_000L))
        val after = t0 + SwapChainGuard.WINDOW_MS + 10_000L
        assertEquals(0, g.detachesInWindow(after))
        assertFalse(g.shouldForceOpenGl(after))
        // 总数保留进诊断，不随窗口清零
        assertEquals(4, g.totalDetaches)
    }

    @Test
    fun clockSkewAndExtremesDoNotCrash() {
        val g = SwapChainGuard()
        g.onDetach(Long.MAX_VALUE / 2)
        g.onDetach(0L)
        g.onDetach(-1L)
        assertEquals(3, g.totalDetaches)
        // 极值查询不抛异常
        g.detachesInWindow(Long.MAX_VALUE / 2)
        g.shouldForceOpenGl(0L)
    }
}
