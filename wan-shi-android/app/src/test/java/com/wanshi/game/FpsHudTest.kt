package com.wanshi.game

import com.wanshi.game.settings.GameSettings
import com.wanshi.game.ui.FpsMeter
import com.wanshi.game.render3d.RenderDrawStats
import com.wanshi.game.ui.formatFpsHud
import com.wanshi.game.ui.fpsHudColor
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 帧率 HUD：实测采样数学 + 默认开（用户铁律）+ 设置持久化往返。 */
class FpsHudTest {

    @Test
    fun meterComputes60FpsFromRealTimestamps() {
        val meter = FpsMeter()
        var snap = meter.snapshot()
        // 61 帧、间隔 16.666ms = 60fps 真时间戳序列
        for (i in 0..60) snap = meter.sample(i * 16_666_667L)
        assertEquals(60f, snap.fps, 0.5f)
        assertEquals(16.7f, snap.frameMs, 0.2f)
        assertEquals(16.7f, snap.worstMs, 0.2f)
    }

    @Test
    fun meterDropsStaleFramesAndReportsJank() {
        val meter = FpsMeter()
        for (i in 0..30) meter.sample(i * 16_666_667L)
        // 卡顿一帧 200ms 后，窗口内最差帧应如实报出、FPS 下降
        val snap = meter.sample(30 * 16_666_667L + 200_000_000L)
        assertEquals(200f, snap.worstMs, 1f)
        assertTrue("卡顿后FPS应低于60: ${snap.fps}", snap.fps < 60f)
        // 2 秒后旧帧全部滑出窗口，只剩新帧序列
        var later = snap
        val base = 30 * 16_666_667L + 200_000_000L + 2_000_000_000L
        for (i in 0..30) later = meter.sample(base + i * 33_333_333L)
        assertEquals(30f, later.fps, 0.5f)
    }

    @Test
    fun hudTextShowsFpsFrameDrawAndBatches() {
        val text = formatFpsHud(
            FpsMeter.Snapshot(fps = 58.4f, frameMs = 17.1f, worstMs = 33f, samples = 59),
            drawMs = 4.26f, batches = 55
        )
        assertEquals("FPS 58 · 17.1ms · 绘 4.3ms · 批 55/50", text)
        assertTrue(formatFpsHud(FpsMeter.Snapshot(), 0f, 0).startsWith("FPS --"))
        // Filament 路径未测 Canvas 绘制耗时时显示 --，不冒充 0.0ms
        val snap = FpsMeter.Snapshot(fps = 118f, frameMs = 8.4f, worstMs = 12f, samples = 119)
        assertTrue(formatFpsHud(snap, 0f, 142, 160).contains("绘 --ms"))
    }

    @Test
    fun filamentBatchesUseTierBudgetNotFixed50() {
        // 满配档 142/160 不该变红(旧口径写死50必红); 超本档预算才红
        val snap = FpsMeter.Snapshot(fps = 118f, frameMs = 8.4f, worstMs = 12f, samples = 119)
        assertTrue(formatFpsHud(snap, 2f, 142, 160).endsWith("批 142/160"))
        assertEquals(Color(0xFF9FE8B0), fpsHudColor(118f, 142, 160))
        assertEquals(Color(0xFFFF8A7A), fpsHudColor(118f, 161, 160))
        assertEquals(Color(0xFFFF8A7A), fpsHudColor(118f, 55)) // Canvas 回退仍守50
    }

    @Test
    fun renderDrawStatsExpiresSoHudFallsBackToCanvas() {
        RenderDrawStats.reset()
        assertNull(RenderDrawStats.fresh(10_000L))
        RenderDrawStats.publish(batches = 142, budget = 160, nowMs = 10_000L)
        assertEquals(142 to 160, RenderDrawStats.fresh(11_999L))
        assertNull("2秒过期须回退Canvas口径", RenderDrawStats.fresh(12_001L))
        RenderDrawStats.reset()
    }

    @Test
    fun fpsHudDefaultsOffAndPersistsOn() {
        assertFalse("帧率HUD默认关不挡画面（用户 2026-12-18 拍板）", GameSettings().showFpsHud)
        assertFalse(GameSettings.decode(emptyMap()).showFpsHud)
        val on = GameSettings(showFpsHud = true)
        assertTrue(GameSettings.decode(on.encode()).showFpsHud)
        assertEquals(on, GameSettings.decode(on.encode()))
    }

    @Test
    fun touchZonesDefaultHiddenNumbersKept() {
        // 帧率/触摸数字默认关不挡画面（用户 2026-12-18 拍板）；测试分区框默认关；设置里可调
        assertFalse("测试分区框默认关", GameSettings().showTouchZones)
        assertFalse(GameSettings.decode(emptyMap()).showTouchZones)
        assertFalse("触摸数字默认关不挡画面", GameSettings().showTouchFeedback)
        assertFalse(GameSettings.decode(emptyMap()).showTouchFeedback)
        val on = GameSettings(showTouchZones = true, showTouchFeedback = true)
        assertEquals(on, GameSettings.decode(on.encode()))
    }
}
