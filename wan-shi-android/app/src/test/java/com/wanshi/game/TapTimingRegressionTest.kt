package com.wanshi.game

import com.wanshi.game.ui.TapTiming
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归: 短点判定必须同源单调时钟。
 * 旧实现把 PointerInputChange.uptimeMillis 与 System.currentTimeMillis() 相减,
 * 两者纪元不同, 差值恒为万亿级, 短点永远被当成超时, NPC 点不中。
 */
class TapTimingRegressionTest {

    @Test
    fun `短点在窗口内判定为点选`() {
        assertTrue(TapTiming.isShortTap(1_000L, 1_300L))
    }

    @Test
    fun `恰好等于上限不算短点`() {
        assertFalse(TapTiming.isShortTap(1_000L, 1_000L + TapTiming.SHORT_TAP_MS))
    }

    @Test
    fun `刚低于上限仍算短点`() {
        assertTrue(TapTiming.isShortTap(1_000L, 1_000L + TapTiming.SHORT_TAP_MS - 1L))
    }

    @Test
    fun `负经过时间不算短点`() {
        assertFalse(TapTiming.isShortTap(2_000L, 1_000L))
    }

    @Test
    fun `自定义窗口生效`() {
        assertTrue(TapTiming.isShortTap(0L, 250L, maxMs = 300L))
        assertFalse(TapTiming.isShortTap(0L, 350L, maxMs = 300L))
    }

    @Test
    fun `模拟旧混用时钟的坏输入必然失败`() {
        // 旧代码等价于拿墙钟减 uptime: 即使实际只按了 30 毫秒, 差值也是万亿级。
        val downUptime = 5_000L
        val wallClockNow = 1_767_000_000_000L
        val elapsedAsOldCode = wallClockNow - downUptime
        assertFalse(elapsedAsOldCode in 0 until TapTiming.SHORT_TAP_MS)
        // 修复后用同源时钟, 同一次点击能正确识别为短点。
        assertTrue(TapTiming.isShortTap(downUptime, downUptime + 30L))
    }
}
