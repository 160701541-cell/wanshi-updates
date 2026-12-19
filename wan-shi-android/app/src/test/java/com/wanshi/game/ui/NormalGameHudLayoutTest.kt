package com.wanshi.game.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 正常游戏 HUD 布局门禁：右上地图菜单/左下摇杆/右下动作/中央留世界/情境显隐。 */
class NormalGameHudLayoutTest {
    private val sizes = listOf(
        780f to 360f, 927f to 421f, 1000f to 460f, // 横屏主力
        393f to 873f, 360f to 640f // 竖屏兼容
    )

    @Test fun allModesAllSizesPassGate() {
        for ((w, h) in sizes) for (mode in HudLayoutV2.Mode.values()) {
            val v = NormalGameHudLayout.violations(w, h, mode)
            assertTrue("违规 ${w}x$h $mode: $v", v.isEmpty())
        }
    }

    @Test fun minimapAndMenuAreTopRight() {
        val p = NormalGameHudLayout.placement(927f, 421f, HudLayoutV2.Mode.EXPLORE)
        val map = p.getValue(NormalGameHudLayout.Element.MINIMAP)
        val menu = p.getValue(NormalGameHudLayout.Element.MENU)
        assertTrue(map.left > 927f * 0.6f)
        assertTrue(menu.left > map.right)
        assertTrue(map.top < 421f * 0.1f && menu.top < 421f * 0.1f)
    }

    @Test fun joystickBottomLeftActionsBottomRight() {
        val p = NormalGameHudLayout.placement(927f, 421f, HudLayoutV2.Mode.COMBAT)
        val joy = p.getValue(NormalGameHudLayout.Element.JOYSTICK)
        val primary = p.getValue(NormalGameHudLayout.Element.PRIMARY)
        assertTrue(joy.left < 927f * 0.1f && joy.bottom > 421f * 0.9f)
        assertTrue(primary.right > 927f * 0.9f && primary.bottom > 421f * 0.9f)
    }

    @Test fun centerStaysForWorld() {
        for (mode in listOf(HudLayoutV2.Mode.EXPLORE, HudLayoutV2.Mode.COMBAT)) {
            val center = NormalGameHudLayout.centerSafeRect(927f, 421f)
            val p = NormalGameHudLayout.placement(927f, 421f, mode)
            for ((e, r) in p) {
                if (e == NormalGameHudLayout.Element.TARGET_BAR ||
                    e == NormalGameHudLayout.Element.JOYSTICK
                ) continue
                assertFalse("$e 侵入中央", r.overlaps(center))
            }
        }
    }

    @Test fun contextualVisibility() {
        val dialogue = NormalGameHudLayout.visible(HudLayoutV2.Mode.DIALOGUE)
        assertFalse(NormalGameHudLayout.Element.JOYSTICK in dialogue)
        assertFalse(NormalGameHudLayout.Element.PRIMARY in dialogue)
        assertFalse(NormalGameHudLayout.Element.MINIMAP in dialogue)
        val combat = NormalGameHudLayout.visible(HudLayoutV2.Mode.COMBAT)
        assertFalse(NormalGameHudLayout.Element.TRAY in combat)
        assertFalse(NormalGameHudLayout.Element.QUEST in combat)
        val cultivate = NormalGameHudLayout.visible(HudLayoutV2.Mode.CULTIVATE)
        assertEquals(
            setOf(
                NormalGameHudLayout.Element.STATUS,
                NormalGameHudLayout.Element.PRIMARY,
                NormalGameHudLayout.Element.CULTIVATE_PROGRESS
            ), cultivate
        )
    }

    @Test fun gateCatchesCenterIntrusionAndSmallTouch() {
        val bad = mapOf(
            NormalGameHudLayout.Element.MENU to
                HudLayoutV2.RectDp(400f, 150f, 430f, 180f)
        )
        val v = NormalGameHudLayout.violations(927f, 421f, HudLayoutV2.Mode.EXPLORE, bad)
        assertTrue(v.any { it.contains("中央") })
        assertTrue(v.any { it.contains("44") })
    }
}
