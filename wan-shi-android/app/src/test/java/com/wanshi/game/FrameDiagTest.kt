package com.wanshi.game

import com.wanshi.game.render3d.FrameDiag
import com.wanshi.game.settings.GameSettings
import com.wanshi.game.settings.SettingsSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** diag-land-1063 纯逻辑门禁: 重建原因/夹逼判定/开关来源/关时零发布。 */
class FrameDiagTest {

    @Test fun rebuildReasonSegments() {
        assertEquals("firstLoad", FrameDiag.rebuildReason(null, "plan/1/spring/false"))
        assertEquals("source", FrameDiag.rebuildReason("plan/1/spring/false", "fallback/1/spring/false"))
        assertEquals("seed", FrameDiag.rebuildReason("plan/1/spring/false", "plan/2/spring/false"))
        assertEquals("season", FrameDiag.rebuildReason("plan/1/spring/false", "plan/1/winter/false"))
        assertEquals("winter", FrameDiag.rebuildReason("plan/1/winter/false", "plan/1/winter/true"))
        assertEquals("controllerRecreate",
            FrameDiag.rebuildReason("plan/1/spring/false", "plan/1/spring/false"))
    }

    @Test fun bracketClamp() {
        assertTrue(FrameDiag.bracketOk(100, 100, 0))
        assertTrue(FrameDiag.bracketOk(100, 160, 2000))
        assertFalse(FrameDiag.bracketOk(100, 99, 0))
        assertFalse(FrameDiag.bracketOk(100, 161, 0))
        assertFalse(FrameDiag.bracketOk(100, 120, 2001))
    }

    @Test fun settingsSources() {
        GameSettings.decode(mapOf("showTouchZones" to "true"))
        assertEquals("persisted", SettingsSources.zones)
        assertEquals("default", SettingsSources.fpsHud)
        GameSettings.decode(mapOf("showTouchZones" to "not-a-bool"))
        assertEquals("default", SettingsSources.zones)
    }

    @Test fun disabledPublishIsNoOp() {
        // 未 init (或 release/无 prefs) enabled=false: publish 不递增 frameSeq 不落盘。
        assertFalse(FrameDiag.enabled)
        val before = FrameDiag.frameSeq
        FrameDiag.publish("renderPath=Iso batches=1")
        assertEquals(before, FrameDiag.frameSeq)
    }
}
