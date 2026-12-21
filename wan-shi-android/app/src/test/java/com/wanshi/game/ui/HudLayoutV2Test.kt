package com.wanshi.game.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** HUD V2 固定槽位布局：多尺寸不重叠、按钮不漂移、触控≥44dp、情境显隐正确。 */
class HudLayoutV2Test {
    private val sizes = listOf(780f to 360f, 927f to 421f, 1000f to 460f)
    private val fieldModes = listOf(
        HudLayoutV2.Mode.EXPLORE, HudLayoutV2.Mode.INTERACT,
        HudLayoutV2.Mode.COMBAT, HudLayoutV2.Mode.CULTIVATE, HudLayoutV2.Mode.DIALOGUE
    )

    @Test fun noHudRegionsOverlapAcrossSizesAndModes() {
        for ((w, h) in sizes) for (mode in fieldModes) for (tray in listOf(false, true)) {
            val layout = HudLayoutV2.layout(w, h, mode, trayOpen = tray)
            val violations = layout.clearanceViolations()
            assertTrue(
                "HUD 重叠/过近 ${w}x$h $mode tray=$tray: $violations",
                violations.isEmpty()
            )
        }
    }

    @Test fun primaryButtonNeverDriftsAndActionTableIsFixed() {
        for ((w, h) in sizes) {
            val explore = HudLayoutV2.layout(w, h, HudLayoutV2.Mode.EXPLORE)
            val interact = HudLayoutV2.layout(w, h, HudLayoutV2.Mode.INTERACT)
            val combat = HudLayoutV2.layout(w, h, HudLayoutV2.Mode.COMBAT)
            val cult = HudLayoutV2.layout(w, h, HudLayoutV2.Mode.CULTIVATE)
            val p = explore.primary!!.rect
            assertEquals("探索主键贴右边距", w - HudLayoutV2.SAFE_RIGHT_DP, p.right, 0.01f)
            assertEquals("探索主键贴底边距", h - HudLayoutV2.SAFE_BOTTOM_DP, p.bottom, 0.01f)
            assertEquals(p, interact.primary!!.rect)
            assertEquals(p, combat.primary!!.rect)
            assertEquals(p, cult.primary!!.rect)
            // 副键固定槽位：互动/战斗才有跃；不随主键移动
            assertNull(explore.secondary)
            val s = interact.secondary!!.rect
            assertEquals(s, combat.secondary!!.rect)
            assertEquals("主副间距 12dp", 12f, p.left - s.right, 0.01f)
            assertEquals("副键底对齐且高46dp", 46f, s.height, 0.01f)
            assertEquals(HudLayoutV2.Primary.JUMP, HudLayoutV2.primaryOf(HudLayoutV2.Mode.EXPLORE))
            assertEquals(HudLayoutV2.Primary.INTERACT, HudLayoutV2.primaryOf(HudLayoutV2.Mode.INTERACT))
            assertEquals(HudLayoutV2.Primary.ATTACK, HudLayoutV2.primaryOf(HudLayoutV2.Mode.COMBAT))
            assertEquals(HudLayoutV2.Primary.FINISH_CULTIVATION,
                HudLayoutV2.primaryOf(HudLayoutV2.Mode.CULTIVATE))
        }
    }

    @Test fun traySitsAbovePrimaryWith44dpTargets() {
        for ((w, h) in sizes) {
            val layout = HudLayoutV2.layout(w, h, HudLayoutV2.Mode.EXPLORE, trayOpen = true)
            val slots = layout.buttonSlots()
            for (slot in slots) {
                val minSide = minOf(slot.rect.width, slot.rect.height)
                assertTrue("${slot.id} 触控目标 ${minSide}dp 低于44dp", minSide >= 44f)
            }
            val p = layout.primary!!.rect
            val rest = layout.trayRest!!.rect
            val cult = layout.trayCultivate!!.rect
            val toggle = layout.trayToggle!!.rect
            assertTrue("行止开关在P上方", toggle.bottom <= p.top - 12f + 0.01f)
            assertTrue("托盘在P上方", rest.bottom <= p.top - 8f)
            assertEquals("行止到主键间距12dp", 12f, p.top - toggle.bottom, 0.01f)
            assertEquals("行止与修炼横向隔10dp", 10f, toggle.left - rest.right, 0.01f)
            assertEquals("修炼与休息横向隔10dp", 10f, rest.left - cult.right, 0.01f)
            assertTrue(layout.clearanceViolations().isEmpty())
        }
    }

    @Test fun debugStripNeverOverlapsMinimapOrFps() {
        // 2026-12-21真机回归：小地图已移右上，帧率框回状态胶囊下方top64；
        // 触摸框旧常量176悬在左中压场景，展开时必须紧贴帧率框下方。
        assertEquals(64f, HudLayoutV2.DEBUG_FPS_TOP_DP, 0.01f)
        assertTrue(HudLayoutV2.debugTouchTopDp(true) >=
            HudLayoutV2.DEBUG_FPS_TOP_DP + HudLayoutV2.DEBUG_LINE_H_DP + 4f)
        assertTrue(HudLayoutV2.debugTouchTopDp(true) <= 96f)
        assertEquals(HudLayoutV2.DEBUG_FPS_TOP_DP,
            HudLayoutV2.debugTouchTopDp(false), 0.01f)
        assertTrue(HudLayoutV2.MINIMAP_DP <= 64f)
        assertTrue(HudLayoutV2.PRIMARY_DP >= HudLayoutV2.MIN_TOUCH_DP)
    }

    @Test fun dialogueAndCultivateHideClutter() {
        val dlg = HudLayoutV2.layout(927f, 421f, HudLayoutV2.Mode.DIALOGUE)
        assertNotNull(dlg.dialogue); assertNotNull(dlg.status)
        assertNull(dlg.primary); assertNull(dlg.secondary); assertNull(dlg.trayToggle)
        assertNull(dlg.minimap); assertNull(dlg.joystickZone); assertNull(dlg.menu)
        val cult = HudLayoutV2.layout(927f, 421f, HudLayoutV2.Mode.CULTIVATE)
        assertNotNull(cult.primary); assertNotNull(cult.cultivateProgress)
        assertNull(cult.trayToggle); assertNull(cult.minimap); assertNull(cult.joystickZone)
        assertNull(cult.secondary)
        assertNotNull(HudLayoutV2.layout(927f, 421f, HudLayoutV2.Mode.EXPLORE).joystickZone)
        assertTrue("战斗不显示行止防误触",
            HudLayoutV2.layout(927f, 421f, HudLayoutV2.Mode.COMBAT, trayOpen = true).trayToggle == null)
        assertFalse(HudLayoutV2.layout(927f, 421f, HudLayoutV2.Mode.EXPLORE).clearanceViolations().isNotEmpty())
    }

    @Test fun portraitAndSmallLandscapeNoOverlap() {
        val extra = listOf(393f to 780f, 360f to 640f, 640f to 320f, 844f to 390f)
        for ((w, h) in extra) for (mode in fieldModes) for (tray in listOf(false, true)) {
            val v = HudLayoutV2.layout(w, h, mode, trayOpen = tray).clearanceViolations()
            assertTrue("HUD重叠 ${w}x$h $mode tray=$tray: $v", v.isEmpty())
        }
    }

    @Test fun responsiveFullscreenGuards() {
        // 任务条竖屏不溢出: 12+84+8+宽<=393-12
        assertTrue(12f + 84f + 8f + HudLayoutV2.questMaxWidthDp(393f) <= 393f - 12f + 0.01f)
        assertEquals(360f, HudLayoutV2.questMaxWidthDp(927f), 0.01f)
        // 状态栏竖屏给时辰+菜单留位
        assertTrue(HudLayoutV2.statusMaxWidthDp(393f) <= 393f * 0.52f + 0.01f)
        // 面板底边避开右下簇: top58+高 <= h-124-8
        for (h in listOf(320f, 360f, 421f, 780f)) {
            assertTrue("面板压按钮簇 h=$h",
                HudLayoutV2.PANEL_TOP_DP + HudLayoutV2.panelMaxHeightDp(h) <= h - 124f - 8f + 0.01f)
        }
        // 选中条不压任务条(64..108)/小地图调试框
        assertTrue(HudLayoutV2.targetBarTopDp(927f) >= 108f + 8f)
        assertTrue(HudLayoutV2.targetBarTopDp(393f) >= 194f + 8f)
        // 结果浮签横屏不压摇杆区(左34%)与右簇预留188
        for (w in listOf(780f, 927f, 1000f)) {
            val fw = w * HudLayoutV2.resultWidthFraction(w)
            val left = w / 2f + HudLayoutV2.resultCenterOffsetDp(w) - fw / 2f
            assertTrue("浮签压摇杆 w=$w left=$left", left >= w * 0.34f + 8f - 0.01f)
            assertTrue("浮签压右簇 w=$w", left + fw <= w - 188f - 8f + 0.01f)
        }
        // 窄屏浮签抬过摇杆区180
        assertTrue(HudLayoutV2.resultBottomDp(393f) >= 188f)
        // 菜单热区与弹窗限高
        assertTrue(HudLayoutV2.MENU_ITEM_MIN_H_DP >= 48f)
        assertTrue(HudLayoutV2.dialogBodyMaxHeightDp(320f) <= 180f)
        assertEquals(320f, HudLayoutV2.dialogBodyMaxHeightDp(780f), 0.01f)
    }
}
