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
        // 真机九图根因回归：触摸框旧 top142 压小地图底148 与帧率框154。
        val minimapBottom = HudLayoutV2.MINIMAP_TOP_DP + HudLayoutV2.MINIMAP_DP
        assertTrue(HudLayoutV2.DEBUG_FPS_TOP_DP >= minimapBottom + 6f)
        assertTrue(HudLayoutV2.debugTouchTopDp(true) >=
            HudLayoutV2.DEBUG_FPS_TOP_DP + HudLayoutV2.DEBUG_LINE_H_DP + 4f)
        assertEquals(HudLayoutV2.DEBUG_FPS_TOP_DP,
            HudLayoutV2.debugTouchTopDp(false), 0.01f)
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
}