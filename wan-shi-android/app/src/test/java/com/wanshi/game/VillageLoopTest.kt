package com.wanshi.game

import com.wanshi.game.ui.VillageLoop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0 村落可玩闭环验收: 距离门控/攻击命中/修炼反馈/存档快照。 */
class VillageLoopTest {
    @Test fun interactAndAttackRequireProximity() {
        assertEquals(VillageLoop.RangeVerdict.NO_TARGET, VillageLoop.interactVerdict(null))
        assertEquals(VillageLoop.RangeVerdict.TOO_FAR, VillageLoop.interactVerdict(12f))
        assertEquals(VillageLoop.RangeVerdict.IN_RANGE, VillageLoop.interactVerdict(3.5f))
        assertEquals(VillageLoop.RangeVerdict.TOO_FAR, VillageLoop.attackVerdict(3.5f))
        assertEquals(VillageLoop.RangeVerdict.IN_RANGE, VillageLoop.attackVerdict(2.5f))
    }

    @Test fun distanceAndRangeText() {
        assertEquals(5f, VillageLoop.distanceM(0f, 0f, 3f, 4f), 0.001f)
        assertTrue(VillageLoop.rangeText(12f, VillageLoop.INTERACT_RANGE_M).contains("还差"))
        assertTrue(VillageLoop.rangeText(2f, VillageLoop.INTERACT_RANGE_M).contains("可及"))
    }

    @Test fun strikeDealsRealDamageAndCanDefeat() {
        val hit = VillageLoop.strike("周掌柜", 90, 0, 7)
        assertTrue(hit.damage >= 1)
        assertEquals(90 - hit.damage, hit.targetHpAfter)
        assertTrue(!hit.defeated)
        val fin = VillageLoop.strike("周掌柜", 3, 400, 7)
        assertTrue(fin.defeated)
        assertEquals(0, fin.targetHpAfter)
    }

    @Test fun cultivateTextShowsBeforeAfter() {
        assertTrue(VillageLoop.cultivateText(10, 16, 70).contains("10 → 16"))
        assertTrue(VillageLoop.cultivateText(10, 10, 70).contains("没什么进境"))
    }

    @Test fun snapshotRoundTripAndClamp() {
        val snap = VillageLoop.Snapshot(0.6f, 0.9f, 1.4f, -30f, 0.5f, "周掌柜")
        assertEquals(snap, VillageLoop.decode(snap.encode()))
        assertNull(VillageLoop.decode(emptyMap()))
        val wild = VillageLoop.decode(mapOf(
            "loopPlayerX" to "99", "loopPlayerY" to "-99",
            "loopCamZoom" to "99", "loopCamAzimuth" to "999", "loopCamPitch" to "9"))
        assertTrue(wild!!.playerX <= 4f && wild.camZoom <= 2.8f && wild.camAzimuth <= 180f)
        // 360环绕方位存档不钳制±75: 170°重进仍170°, 999°回绕-81°
        val wrap = VillageLoop.Snapshot(0.5f, 0.8f, 1f, 170f, 0.4f, null)
        assertEquals(170f, VillageLoop.decode(wrap.encode())!!.camAzimuth, 0.001f)
        assertEquals(-81f, wild.camAzimuth, 0.001f)
    }
}
