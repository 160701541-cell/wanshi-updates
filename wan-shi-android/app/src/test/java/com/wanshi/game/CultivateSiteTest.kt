package com.wanshi.game

import com.wanshi.game.blackboard.CultivateSession
import com.wanshi.game.blackboard.CultivateSite
import com.wanshi.game.blackboard.PlaceKind
import org.junit.Assert.*
import org.junit.Test

/** 修炼地点/动作施工门禁（cultivate-land-1222）：17 处真实地点全覆盖。 */
class CultivateSiteTest {
    @Test fun allDestinationsClassified() {
        // 与 Travel.destinations 同表，新增地点漏登记在此红
        val expect = mapOf(
            "柳溪镇" to PlaceKind.STREET, "青河县" to PlaceKind.STREET,
            "临江府" to PlaceKind.STREET, "集市" to PlaceKind.MARKET,
            "修仙坊市" to PlaceKind.MARKET, "镇外田地" to PlaceKind.FIELD,
            "溪边" to PlaceKind.FOREST, "山林" to PlaceKind.FOREST,
            "南疆药谷" to PlaceKind.FOREST, "山中古观" to PlaceKind.TEMPLE,
            "静室" to PlaceKind.HOME_ROOM, "住处" to PlaceKind.HOME_ROOM,
            "书斋" to PlaceKind.HOME_ROOM, "医馆" to PlaceKind.INN_ROOM,
            "作坊" to PlaceKind.WORKSHOP, "北境边塞" to PlaceKind.ROAD,
            "东海渔港" to PlaceKind.MARKET
        )
        assertEquals(expect.keys, Travel.destinations.toSet())
        expect.forEach { (loc, kind) ->
            assertEquals(loc, kind, CultivateSite.placeKindFor(loc))
        }
    }

    @Test fun homeCultivateAllowedStreetDenied() {
        // 旧 bug：住处落 STREET 被拒；大街/市集/官道仍拒
        assertTrue(CultivateSite.verdictFor("住处", 0f, false, 0, 100).allowed)
        assertTrue(CultivateSite.verdictFor("静室", 0f, false, 0, 100).allowed)
        assertTrue(CultivateSite.verdictFor("溪边", 0f, false, 0, 100).allowed)
        assertFalse(CultivateSite.verdictFor("柳溪镇", 0f, false, 0, 100).allowed)
        assertFalse(CultivateSite.verdictFor("集市", 0f, false, 0, 100).allowed)
        assertFalse(CultivateSite.verdictFor("作坊", 0f, false, 0, 100).allowed)
        assertFalse(CultivateSite.verdictFor("北境边塞", 0f, false, 0, 100).allowed)
        // 边界：行走/战斗/人群/体力/NaN 速度全拒
        assertFalse(CultivateSite.verdictFor("静室", 1f, false, 0, 100).allowed)
        assertFalse(CultivateSite.verdictFor("静室", 0f, true, 0, 100).allowed)
        assertFalse(CultivateSite.verdictFor("静室", 0f, false, 9, 100).allowed)
        assertFalse(CultivateSite.verdictFor("静室", 0f, false, 0, 0).allowed)
        assertFalse(CultivateSite.verdictFor("静室", Float.NaN, false, 0, 100).allowed)
    }

    @Test fun siteBonusAlignsOldEngine() {
        assertEquals(2, CultivateSite.siteBonusFor("静室"))
        assertEquals(1, CultivateSite.siteBonusFor("山林"))
        assertEquals(1, CultivateSite.siteBonusFor("溪边"))
        assertEquals(-1, CultivateSite.siteBonusFor("集市"))
        assertEquals(0, CultivateSite.siteBonusFor("镇外田地"))
    }

    @Test fun rejectedSessionNeverPosesCultivate() {
        val denied = CultivateSession(CultivateSite.verdictFor("集市", 0f, false, 0, 100))
        assertEquals(CultivateSession.POSE_STAND, denied.poseAction)
        denied.tick(10f)
        assertEquals(0f, denied.qiGained, 0f)
        assertFalse(CultivateSite.shouldConsumeCooldown(
            CultivateSite.verdictFor("集市", 0f, false, 0, 100)))
    }

    @Test fun sessionPhasesAndInterruptKeepsQi() {
        val s = CultivateSession(CultivateSite.verdictFor("静室", 0f, false, 0, 100))
        assertEquals(CultivateSession.POSE_CULTIVATE, s.poseAction)
        s.tick(3f); assertEquals(CultivateSession.Phase.BREATHING, s.phase)
        s.tick(10f); assertTrue(s.qiGained > 0f)
        val kept = s.qiGained
        s.tick(0.1f, speedMs = 1f) // 移动打断
        assertEquals(CultivateSession.Phase.INTERRUPTED, s.phase)
        assertEquals(kept, s.qiGained, 0f)
        assertEquals(CultivateSession.POSE_STAND, s.poseAction)
        // 非有限 dt 不推进不 NaN
        val s2 = CultivateSession(CultivateSite.verdictFor("山林", 0f, false, 0, 100))
        s2.tick(Float.NaN); s2.tick(-1f)
        assertEquals(0f, s2.phaseElapsedS, 0f)
        // 收功过渡坐姿再站立
        s2.tick(3f); s2.close()
        assertEquals(CultivateSession.POSE_SIT, s2.poseAction)
        s2.tick(1.5f); assertEquals(CultivateSession.Phase.DONE, s2.phase)
    }

    @Test fun cultivateInPlace() {
        assertEquals(0.3f to 0.7f, CultivateSite.perfTarget(0.3f, 0.7f))
    }
}
