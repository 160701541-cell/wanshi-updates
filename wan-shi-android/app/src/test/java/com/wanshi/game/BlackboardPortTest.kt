package com.wanshi.game

import com.wanshi.game.blackboard.*
import com.wanshi.game.render3d.BlackboardSky
import org.junit.Assert.*
import org.junit.Test

/** 黑板15条5组移植门禁：天空/夜光参数/建筑人物步态/按键动作修炼/物品HUD。 */
class BlackboardPortTest {
    @Test fun skySunEastToWestAndWeatherTable() {
        val morning = BlackboardSky.sunPosition(6.5, 172)
        val noon = BlackboardSky.sunPosition(12.0, 172)
        assertTrue("正午太阳高度应高于清晨", noon.first > morning.first)
        assertEquals(5, BlackboardSky.WEATHER_TABLE.size)
        assertTrue(BlackboardSky.WEATHER_TABLE.getValue(Weather.Kind.FOG).fogVisibilityM < 100f)
        assertTrue(BlackboardSky.WEATHER_TABLE.getValue(Weather.Kind.RAIN).precipCount > 0)
    }
    @Test fun sceneCharParamsPass() {
        assertTrue(SceneCharParams.shopsPass()); assertTrue(SceneCharParams.charsPass())
        assertEquals(1.35f, SceneCharParams.gaitRootSpeedMs(), 0.01f)
    }
    @Test fun stickDeadzoneAndCultivationGate() {
        assertEquals(0f, StickInput.radialDeadzone(BbVec2(0.05f, 0f)).mag, 0.001f)
        assertTrue(StickInput.speedForStick(1f) > StickInput.speedForStick(0.5f))
        assertFalse(CultivationGate.judge(PlaceKind.STREET, 0f, false, 0, 100).allowed)
        assertTrue(CultivationGate.judge(PlaceKind.HOME_ROOM, 0f, false, 0, 100).allowed)
        assertEquals(24, ActionLibrary.DEFS.size)
    }
    @Test fun itemsUsablePriceEqualAndHudClear() {
        assertEquals(36, ItemHudEngine.items.size)
        assertTrue(ItemHudEngine.items.all { it.displayPriceBuy == it.priceBuy && it.displayPriceSell == it.priceSell })
        assertTrue(ItemHudEngine.items.count { it.usable } >= 31)
        assertEquals(9, ItemHudEngine.buy("food_mantou", 3, 100).second)
        assertFalse(ItemHudEngine.use("mat_mutou").first)
        assertTrue(ItemHudEngine.hudCenterClear())
    }
}
