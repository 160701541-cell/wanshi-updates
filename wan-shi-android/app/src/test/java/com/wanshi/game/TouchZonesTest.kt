package com.wanshi.game

import com.wanshi.game.ui.TouchZones
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 紧急整改C(触摸误触)收口单测: 摇杆/面板/按钮/点地分区判定。
 * 横屏基准 915x412dp, density=2(xhdpi) => 1830x824px, 与自动玩家验收同规格。
 */
class TouchZonesTest {

    private val w = 1830f
    private val h = 824f
    private val dp = 2f

    private fun zone(xDp: Float, yDp: Float) =
        TouchZones.inHudExclusionZone(xDp * dp, yDp * dp, w, h, dp)

    @Test fun hudZonesCoverAllHudAreas() {
        assertTrue("顶部状态栏", zone(457f, 20f))
        assertTrue("左下摇杆中心", zone(46f, 412f - 50f))
        assertTrue("左下摇杆外缘", zone(85f, 412f - 85f))
        assertTrue("右下互动键", zone(915f - 71f, 412f - 60f))
        assertTrue("右下修炼/攻击行", zone(915f - 40f, 412f - 30f))
        assertTrue("右侧竖排小条", zone(915f - 26f, 150f))
        assertTrue("左上舆图", zone(37f, 85f))
    }

    @Test fun openGroundIsNotHudZone() {
        assertFalse("画面中央空地", zone(457f, 206f))
        assertFalse("左中空地", zone(150f, 180f))
        assertFalse("画面右中空地", zone(650f, 305f))
        assertTrue("左下浮动摇杆区", zone(200f, 412f - 50f))
        assertFalse("技能弧左侧空地", zone(915f - 260f, 412f - 50f))
        assertFalse("舆图下方空地", zone(37f, 150f))
    }

    private fun tap(
        hudTouched: Boolean = false, dragging: Boolean = false,
        maxPointers: Int = 1, maxDisplacementPx: Float = 4f,
        touchSlopPx: Float = 16f, durationMs: Long = 120L,
        upCanceled: Boolean = false, upConsumed: Boolean = false,
        downInHudZone: Boolean = false, upInHudZone: Boolean = false,
        upInBounds: Boolean = true
    ) = TouchZones.isSceneTap(
        hudTouched, dragging, maxPointers, maxDisplacementPx, touchSlopPx,
        durationMs, upCanceled, upConsumed, downInHudZone, upInHudZone, upInBounds)

    @Test fun cleanSingleTapOnGroundCounts() {
        assertTrue(tap())
        assertTrue("位移恰为 slop 仍算 tap", tap(maxDisplacementPx = 16f))
        assertTrue("时长恰为 500ms 仍算 tap", tap(durationMs = 500L))
    }

    @Test fun hudTouchNeverBecomesGroundTap() {
        assertFalse("HUD 屏障已消费(点按钮/摇杆/面板)", tap(hudTouched = true))
        assertFalse("抬手事件被消费", tap(upConsumed = true))
        assertFalse("落点在 HUD 区微滑出区外松手", tap(downInHudZone = true))
        assertFalse("抬手点滑进 HUD 区", tap(upInHudZone = true))
    }

    @Test fun dragPinchAndLongPressNeverTap() {
        assertFalse("拖动相机后松手", tap(dragging = true))
        assertFalse("位移超 slop", tap(maxDisplacementPx = 17f))
        assertFalse("双指捏合后松手", tap(maxPointers = 2))
        assertFalse("三指", tap(maxPointers = 3))
        assertFalse("长按 501ms", tap(durationMs = 501L))
        assertFalse("时长为负(时钟异常)", tap(durationMs = -1L))
    }

    @Test fun systemCancelAndOutOfBoundsNeverTap() {
        assertFalse("ACTION_CANCEL(来电/手势导航打断)", tap(upCanceled = true))
        assertFalse("抬手点在画布外", tap(upInBounds = false))
    }
}
