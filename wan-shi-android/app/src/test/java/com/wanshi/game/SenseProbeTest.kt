package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 神识探查：境界默认看不见，探查判定矩阵与上次所知标记。 */
class SenseProbeTest {

    // 境界下标：0凡人 1炼气 2筑基 3结丹 4元婴 5化神

    @Test fun sameRealmSeenThroughExactly() {
        val r = SenseProbe.probe(2, 2, targetLayer = 5, distanceM = 10, targetAgility = 10)
        assertEquals(SenseProbe.Tier.EXACT, r.tier)
        assertEquals(2, r.knownRealmIndex)
        assertEquals(5, r.knownLayer)
    }

    @Test fun lowerRealmSeenThroughExactly() {
        val r = SenseProbe.probe(3, 1, targetLayer = 7, distanceM = 10, targetAgility = 10)
        assertEquals(SenseProbe.Tier.EXACT, r.tier)
        assertEquals(7, r.knownLayer)
    }

    @Test fun oneRealmHigherIsVagueLowerBoundOnly() {
        val r = SenseProbe.probe(2, 3, targetLayer = 9, distanceM = 10, targetAgility = 10)
        assertEquals(SenseProbe.Tier.VAGUE, r.tier)
        assertEquals(3, r.knownRealmIndex) // 只知至少结丹
        assertEquals(-1, r.knownLayer)     // 层数不泄露
    }

    @Test fun twoRealmsHigherIsUnfathomable() {
        val r = SenseProbe.probe(1, 4, distanceM = 10, targetAgility = 10)
        assertEquals(SenseProbe.Tier.UNFATHOMABLE, r.tier)
        assertEquals(3, r.knownRealmIndex) // 下限只到探查者+2，不直露元婴
    }

    @Test fun mortalHasNoSense() {
        assertEquals(SenseProbe.Tier.UNKNOWN,
            SenseProbe.probe(0, 1, distanceM = 5, targetAgility = 10).tier)
        assertEquals(SenseProbe.Tier.EXACT,
            SenseProbe.probe(0, 0, distanceM = 5, targetAgility = 10).tier)
    }

    @Test fun outOfProberRangeCannotProbe() {
        // 炼气神识 30 米，31 米外探不到且不惊动对方
        val r = SenseProbe.probe(1, 1, distanceM = 31, targetAgility = 30,
            rollDetect = 0.0, rollHint = 0.0)
        assertEquals(SenseProbe.Tier.OUT_OF_RANGE, r.tier)
        assertEquals(SenseProbe.Detection.NONE, r.detection)
    }

    @Test fun insideTargetRangeAlwaysDetected() {
        // 筑基探结丹：距离 100 米在结丹神识(400)内，必被发现并锁定
        val r = SenseProbe.probe(2, 3, distanceM = 100, targetAgility = 0,
            rollDetect = 0.99, rollHint = 0.99)
        assertEquals(SenseProbe.Detection.DETECTED_IDENTITY, r.detection)
        assertEquals(100, r.detectPct)
        // 同境界探查距离必然落在对方范围内，同样必被发现
        val same = SenseProbe.probe(2, 2, distanceM = 120, targetAgility = 0,
            rollDetect = 0.99, rollHint = 0.99)
        assertEquals(SenseProbe.Detection.DETECTED_IDENTITY, same.detection)
    }

    @Test fun outsideTargetRangeAlmostUnnoticed() {
        // 元婴(1200米) 在结丹神识(400米)外 800 米处探查：差1境 8%
        val near = SenseProbe.probe(4, 3, distanceM = 800, targetAgility = 10,
            rollDetect = 0.50, rollHint = 0.50)
        assertEquals(8, near.detectPct)
        assertEquals(SenseProbe.Detection.NONE, near.detection)
        // 化神探炼气：差4境 1%，几乎无感
        val far = SenseProbe.probe(5, 1, distanceM = 1000, targetAgility = 10,
            rollDetect = 0.50, rollHint = 0.50)
        assertEquals(1, far.detectPct)
        assertEquals(SenseProbe.Detection.NONE, far.detection)
        // roll 落入概率内仍会被锁定
        val caught = SenseProbe.probe(4, 3, distanceM = 800, targetAgility = 10,
            rollDetect = 0.05, rollHint = 0.50)
        assertEquals(SenseProbe.Detection.DETECTED_IDENTITY, caught.detection)
    }

    @Test fun highAgilityGetsDirectionlessHintOnly() {
        // 身法 24 -> 提示概率 30%；未被锁定时只有无方向微弱提示
        val r = SenseProbe.probe(5, 1, distanceM = 1000, targetAgility = 24,
            rollDetect = 0.99, rollHint = 0.10)
        assertEquals(30, r.hintPct)
        assertEquals(SenseProbe.Detection.VAGUE_HINT, r.detection)
        // 身法 14 以下无提示
        assertEquals(0, SenseProbe.hintPct(14))
        assertEquals(0, SenseProbe.hintPct(8))
    }

    @Test fun mortalTargetNeverSenseDetects() {
        val r = SenseProbe.probe(2, 0, distanceM = 1, targetAgility = 30,
            rollDetect = 0.99, rollHint = 0.99)
        assertEquals(SenseProbe.Tier.EXACT, r.tier)
        assertEquals(SenseProbe.Detection.NONE, r.detection)
    }

    @Test fun featureGivesLowerBoundOnly() {
        val state = GameState()
        val text = SenseProbe.observeFeature(state, "npc_x", "某人",
            SenseProbe.Feature.SWORD_FLIGHT)
        assertTrue(text.contains("至少在此"))
        val mark = SenseProbe.markOf(state, "npc_x")!!
        assertEquals(2, mark.realmIndex) // 御剑=至少筑基
        assertTrue(mark.lowerBound)
        assertTrue(SenseProbe.knownText(state, "npc_x").contains("至少筑基"))
    }

    @Test fun weakInferenceDoesNotOverwriteExactMark() {
        val state = GameState()
        val now = Relationships.absoluteDay(state)
        SenseProbe.recordMark(state, "npc_x",
            SenseProbe.Mark(3, 4, now, "神识探查", lowerBound = false))
        SenseProbe.recordMark(state, "npc_x",
            SenseProbe.Mark(2, -1, now, "御剑飞行所见", lowerBound = true))
        assertEquals(3, SenseProbe.markOf(state, "npc_x")!!.realmIndex)
        assertFalse(SenseProbe.markOf(state, "npc_x")!!.lowerBound)
    }

    @Test fun staleMarkShownAsOldNewsAndPeerBecomesSenior() {
        val state = GameState()
        state.realmBreakthroughs = 2 // 玩家筑基
        val now = Relationships.absoluteDay(state)
        // 一年多前所知对方也是筑基（旧同辈），如今标记过期
        SenseProbe.recordMark(state, "npc_old",
            SenseProbe.Mark(2, 3, now - 400, "神识探查", lowerBound = false))
        assertTrue(SenseProbe.knownText(state, "npc_old").contains("旧闻"))
        assertTrue(SenseProbe.knownText(state, "npc_old").contains("如今未必"))
        assertEquals("前辈", SenseProbe.addressForm(state, "npc_old"))
        // 新鲜同境界标记仍是道友
        SenseProbe.recordMark(state, "npc_peer",
            SenseProbe.Mark(2, 3, now, "神识探查", lowerBound = false))
        assertEquals("道友", SenseProbe.addressForm(state, "npc_peer"))
        // 看不穿者称前辈、全然未知称阁下
        assertEquals("前辈", SenseProbe.addressForm(state, "npc_peer",
            SenseProbe.Tier.UNFATHOMABLE))
        assertEquals("阁下", SenseProbe.addressForm(state, "npc_none"))
        assertTrue(SenseProbe.knownText(state, "npc_none").contains("境界未明"))
    }

    @Test fun detectedProbesAccumulateResentmentAndHostility() {
        val state = GameState()
        state.realmBreakthroughs = 1 // 炼气探筑基，同地 15 米在对方神识内
        val person = state.people.first { it.id == "npc_cultivator" }
        person.location = state.location
        val before = Relationships.ofPerson(state, person).resentment
        var hostile = false
        repeat(3) {
            val outcome = SenseProbe.probeAndSettle(
                state, person.id, person.name, targetRealm = 2, targetLayer = -1,
                distanceM = 15, targetAgility = 10, person = person)
            assertEquals(SenseProbe.Detection.DETECTED_IDENTITY,
                outcome.result.detection)
            hostile = outcome.hostile
        }
        assertTrue(hostile) // 90 天内第三次被发现触发敌意
        assertEquals(3, SenseProbe.strikesOf(state, person.id))
        assertTrue(Relationships.ofPerson(state, person).resentment > before)
        // 标记只记下限，不直露确切层数
        val mark = SenseProbe.markOf(state, person.id)!!
        assertTrue(mark.lowerBound)
        assertEquals(2, mark.realmIndex)
    }

    @Test fun strikesDecayAfterNinetyDays() {
        val state = GameState()
        state.realmBreakthroughs = 1
        SenseProbe.probeAndSettle(state, "npc_y", "某人", 2, -1, 15, 10)
        assertEquals(1, SenseProbe.strikesOf(state, "npc_y"))
        state.day += 1; state.month += 3 // 约 91 天后
        assertEquals(0, SenseProbe.strikesOf(state, "npc_y"))
    }

    @Test fun summaryAndCrowdTagDoNotExposeRealmOrGrade() {
        val state = GameState()
        val summary = SpiritRootNpc.summary(state)
        for (grade in SpiritRootNpc.GRADES) {
            assertFalse("summary 直露灵根: " + grade.name, summary.contains(grade.name))
        }
        for (layer in 1..12) {
            assertFalse("summary 直露境界层数", summary.contains("炼气" + layer + "层"))
        }
        val tags = Crowd.agents(state).map { it.eventTag }
        assertTrue(tags.none { it.contains("灵根") || it.contains("炼气") })
    }

    @Test fun probeCommandSettlesAndMarks() {
        val state = GameState()
        state.realmBreakthroughs = 2 // 筑基
        // perform 会先按日程同步 NPC 地点，故不指定姓名、探同地第一人
        val outcome = WorldEngine.perform(state, "神识探查")
        assertTrue(outcome.success)
        assertTrue(state.knownRealms.isNotEmpty())
    }

    @Test fun marksSurviveSaveRoundTripAndOldSaveDefaultsEmpty() {
        val state = GameState()
        SenseProbe.recordMark(state, "npc_z",
            SenseProbe.Mark(2, 5, Relationships.absoluteDay(state),
                "神识探查", lowerBound = false))
        state.probeStrikes["npc_z"] = "2|" + Relationships.absoluteDay(state)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(2, SenseProbe.markOf(restored, "npc_z")!!.realmIndex)
        assertEquals(5, SenseProbe.markOf(restored, "npc_z")!!.layer)
        assertEquals(2, SenseProbe.strikesOf(restored, "npc_z"))
        // 旧档无字段：境界未明，不报错不推导
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        encoded.remove("knownRealms"); encoded.remove("probeStrikes")
        val old = SaveCodec.decode(encoded).state
        assertTrue(old.knownRealms.isEmpty())
        assertTrue(SenseProbe.knownText(old, "npc_z").contains("境界未明"))
    }

    @Test fun tenRealmRangeTableAndDistanceBoundaries() {
        // 十境范围表（米，草案数值待策划照单）：唯一范围定义
        assertEquals(listOf(0, 30, 120, 400, 1200, 4000, 12000,
            40000, 120000, 400000), SenseProbe.SENSE_RANGE_M)
        assertEquals(15, SenseProbe.FALLBACK_DISTANCE_M)
        // 距离=对方范围必被发现；=对方范围+1 且在自己范围内走概率
        val atEdge = SenseProbe.probe(3, 2, distanceM = 120,
            targetAgility = 0, rollDetect = 0.99, rollHint = 0.99)
        assertEquals(SenseProbe.Detection.DETECTED_IDENTITY, atEdge.detection)
        val justOutside = SenseProbe.probe(3, 2, distanceM = 121,
            targetAgility = 0, rollDetect = 0.99, rollHint = 0.99)
        assertEquals(8, justOutside.detectPct)
        assertEquals(SenseProbe.Detection.NONE, justOutside.detection)
        // 距离=自己范围可探；+1 超范围无结果（只标记上次所知，
        // 超范围不写新标记由 probeAndSettle 的 OUT_OF_RANGE 分支保证）
        assertTrue(SenseProbe.probe(2, 2, distanceM = 120,
            targetAgility = 0).tier != SenseProbe.Tier.OUT_OF_RANGE)
        assertEquals(SenseProbe.Tier.OUT_OF_RANGE,
            SenseProbe.probe(2, 2, distanceM = 121, targetAgility = 0).tier)
    }

    @Test fun layerCodeConversion() {
        assertEquals(0, SenseProbe.realmIndexOfLayerCode(0))
        assertEquals(1, SenseProbe.realmIndexOfLayerCode(12))
        assertEquals(2, SenseProbe.realmIndexOfLayerCode(13))
        assertEquals(9, SenseProbe.realmIndexOfLayerCode(20))
        assertEquals(7, SenseProbe.layerOfLayerCode(7))
        assertEquals(-1, SenseProbe.layerOfLayerCode(13))
    }
}
