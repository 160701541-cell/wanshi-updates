package com.wanshi.game

import com.wanshi.game.ui.InputController
import com.wanshi.game.ui.TouchLatencyTracker
import com.wanshi.game.ui.formatTouchFeedback
import com.wanshi.game.ui.touchZoneLabel
import com.wanshi.game.ui.touchZoneRects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 屏幕反馈检测纯逻辑：触→帧延迟统计、分区矩形与 zoneAt 同口径、面板格式化。 */
class TouchFeedbackTest {

    @Test
    fun latencyFromTouchToNextFrame() {
        val tracker = TouchLatencyTracker()
        tracker.recordTouch(1_000L) // uptime ms
        val latency = tracker.onFrame(1_023_000_000L) // frame nanos = 1023ms
        assertEquals(23f, latency, 0.01f)
        val stats = tracker.stats()
        assertEquals(1, stats.samples)
        assertEquals(23f, stats.lastMs, 0.01f)
        assertEquals(23f, stats.avgMs, 0.01f)
        // 无待测触摸时帧回调不产生样本
        assertEquals(-1f, tracker.onFrame(1_040_000_000L), 0.01f)
        assertEquals(1, tracker.stats().samples)
    }

    @Test
    fun latencyStatsAvgP95Max() {
        val tracker = TouchLatencyTracker()
        // 10 个样本：10,20,...,100ms
        for (i in 1..10) {
            val touchMs = i * 1_000L
            tracker.recordTouch(touchMs)
            tracker.onFrame((touchMs + i * 10L) * 1_000_000L)
        }
        val stats = tracker.stats()
        assertEquals(10, stats.samples)
        assertEquals(100f, stats.lastMs, 0.01f)
        assertEquals(55f, stats.avgMs, 0.01f)
        assertEquals(100f, stats.maxMs, 0.01f)
        assertTrue(stats.p95Ms >= 90f)
    }

    @Test
    fun latencyRejectsClockAnomaly() {
        val tracker = TouchLatencyTracker()
        tracker.recordTouch(2_000L)
        // 帧时间早于触摸时间（时钟异常）不入样本
        assertEquals(-1f, tracker.onFrame(1_900_000_000L), 0.01f)
        assertEquals(0, tracker.stats().samples)
    }

    @Test
    fun zoneRectsCoverAllZonesAndMatchZoneAt() {
        val w = 800f; val h = 360f // 横屏 dp
        val rects = touchZoneRects(w, h)
        assertEquals(InputController.Zone.values().size, rects.size)
        // 每区矩形中心（避开重叠优先级区）落点分区应与标签一致或为更高优先级区
        val joystick = rects.first { it.zone == InputController.Zone.JOYSTICK }
        assertEquals(
            InputController.Zone.JOYSTICK,
            InputController.zoneAt(60f, h - 60f, w, h)
        )
        assertTrue(joystick.rightDp <= w * 0.34f + 0.01f)
        assertEquals(
            InputController.Zone.CAMERA,
            InputController.zoneAt(w * 0.65f, h * 0.45f, w, h)
        )
        assertEquals(
            InputController.Zone.ACTION_ARC,
            InputController.zoneAt(w - 60f, h - 60f, w, h)
        )
        assertEquals("摇杆", touchZoneLabel(InputController.Zone.JOYSTICK))
        assertEquals("镜头", touchZoneLabel(InputController.Zone.CAMERA))
        assertEquals("动作弧", touchZoneLabel(InputController.Zone.ACTION_ARC))
    }

    @Test
    fun formatPanelText() {
        val empty = formatTouchFeedback(TouchLatencyTracker.Stats(), 0, emptyList())
        assertTrue(empty.contains("--ms"))
        assertTrue(empty.contains("无触点"))
        val tracker = TouchLatencyTracker()
        tracker.recordTouch(1_000L)
        tracker.onFrame(1_023_000_000L)
        val text = formatTouchFeedback(tracker.stats(), 2, listOf("摇杆", "镜头", "摇杆"))
        assertTrue(text.contains("23ms"))
        assertTrue(text.contains("点2"))
        assertTrue(text.contains("摇杆/镜头"))
    }
}
