package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.15 势力外交矩阵与使者行动。 */
class DiplomacyTest {
    @Test fun matrixBaselinesAndStatus() {
        val state = GameState()
        Diplomacy.ensure(state)
        assertEquals(-35, Diplomacy.score(state, "court", "north"))
        assertEquals("敌对", Diplomacy.status(state, "court", "north"))
        assertEquals("宣战", Diplomacy.status(state, "court", "xuelian"))
        assertEquals("友好", Diplomacy.status(state, "shaolin", "wudang"))
        assertEquals("中立", Diplomacy.status(state, "gaibang", "wudang"))
        // 眼界解锁：凡人只知一镇，有身份后方知天下格局。
        assertTrue(Diplomacy.summary(state).contains("只知柳溪镇"))
        state.jianghuReputation = 30
        assertTrue(Diplomacy.summary(state).contains("大晟朝廷"))
    }

    @Test fun statusThresholds() {
        assertEquals("同盟", Diplomacy.statusOf(60))
        assertEquals("友好", Diplomacy.statusOf(25))
        assertEquals("中立", Diplomacy.statusOf(0))
        assertEquals("敌对", Diplomacy.statusOf(-25))
        assertEquals("宣战", Diplomacy.statusOf(-60))
        assertEquals("附属", Diplomacy.statusOf(0, "附属"))
    }

    @Test fun dailyEvolutionRegressesToBaseline() {
        val state = GameState()
        Diplomacy.ensure(state)
        Diplomacy.adjust(state, "shaolin", "wudang", 40)
        val before = Diplomacy.score(state, "shaolin", "wudang")
        Diplomacy.settleDay(state)
        assertTrue(Diplomacy.score(state, "shaolin", "wudang") < before)
    }

    @Test fun grievanceDrivesWarHazard() {
        val state = GameState()
        Diplomacy.ensure(state)
        Diplomacy.adjust(state, "court", "north", -30)
        val hazardBefore = state.hazardWar
        Diplomacy.settleDay(state)
        assertTrue(state.hazardWar > hazardBefore)
        val sectState = GameState()
        Diplomacy.ensure(sectState)
        Diplomacy.adjust(sectState, "qingyun", "sanxiu", -30)
        Diplomacy.settleDay(sectState)
        assertTrue(sectState.hazardSectWar > 0)
    }

    @Test fun envoyMediationCappedAndDaily() {
        val state = GameState()
        state.jianghuReputation = 20
        val before = Diplomacy.score(state, "court", "north")
        val outcome = WorldEngine.perform(state, "斡旋大晟朝廷与北境部族")
        assertTrue(outcome.success)
        assertEquals(before + 5, Diplomacy.score(state, "court", "north"))
        // 每日一次。
        assertFalse(WorldEngine.perform(state, "斡旋大晟朝廷与北境部族").success)
    }

    @Test fun envoyNeedsCredential() {
        val state = GameState()
        val outcome = WorldEngine.perform(state, "调停青云宗与散修联盟")
        assertFalse(outcome.success)
        assertTrue(outcome.message.contains("人微言轻"))
    }

    @Test fun takingSidesTransmitsToStanding() {
        val state = GameState()
        state.martialSectId = "gaibang"
        val outcome = WorldEngine.perform(state, "站队青云宗与散修联盟")
        assertTrue(outcome.success)
        assertTrue((state.factionStanding["青云宗"] ?: 0) > 0)
        assertTrue((state.factionStanding["散修联盟"] ?: 0) < 0)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        Diplomacy.ensure(state)
        Diplomacy.adjust(state, "court", "north", -10)
        state.diplomacyStatus["gaibang|shaolin"] = "附属"
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(-45, Diplomacy.score(restored, "court", "north"))
        assertEquals("附属", Diplomacy.status(restored, "gaibang", "shaolin"))
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("diplomacyScores", "diplomacyStatus", "envoyDay")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals(-35, Diplomacy.score(old, "court", "north"))
    }

    @Test fun sidingRespectsInputOrderAndSingleFaction() {
        // 输入顺序决定站谁：旧实现按势力表序会误站青云宗。
        val state = GameState()
        state.jianghuReputation = 20
        assertTrue(WorldEngine.perform(state, "站队散修联盟与青云宗").success)
        assertTrue((state.factionStanding["散修联盟"] ?: 0) > 0)
        assertTrue((state.factionStanding["青云宗"] ?: 0) < 0)
        // 单势力站队：对头取头号仇敌（青云宗-妖族/散修同为-30，妖族实力强）。
        val single = GameState()
        single.jianghuReputation = 20
        assertEquals("yaizu", Diplomacy.rivalOf(single, "qingyun")?.id)
        assertTrue(WorldEngine.perform(single, "站队青云宗").success)
        assertTrue((single.factionStanding["青云宗"] ?: 0) > 0)
        assertTrue((single.factionStanding["妖族"] ?: 0) < 0)
    }

    @Test fun adjustPropagatesToThirdParties() {
        val state = GameState()
        Diplomacy.ensure(state)
        // 朝廷-少林交好+25：朝廷仇敌北境对少林趋冷（传导五分之一）。
        Diplomacy.adjust(state, "court", "shaolin", 25)
        assertEquals(45, Diplomacy.score(state, "court", "shaolin"))
        assertEquals(-5, Diplomacy.score(state, "shaolin", "north"))
        // 小变动不传导防噪声。
        val small = GameState()
        Diplomacy.adjust(small, "court", "shaolin", 4)
        assertEquals(0, Diplomacy.score(small, "shaolin", "north"))
    }

    @Test fun vassalTreatyFormsAndDissolves() {
        val state = GameState()
        Diplomacy.ensure(state)
        // 朝廷90 vs 丐帮45 实力悬殊，关系极亲则纳附。
        Diplomacy.adjust(state, "court", "gaibang", 70, propagate = false)
        val formed = Diplomacy.settleDay(state)
        assertEquals("附属", Diplomacy.status(state, "court", "gaibang"))
        assertTrue(formed.any { it.contains("纳附") })
        // 关系跌破40解附。
        Diplomacy.adjust(state, "court", "gaibang", -55, propagate = false)
        val dissolved = Diplomacy.settleDay(state)
        assertFalse(Diplomacy.status(state, "court", "gaibang") == "附属")
        assertTrue(dissolved.any { it.contains("解附") })
    }

    @Test fun tributeCostsSilverAndGateDoesNotConsumeDay() {
        val state = GameState()
        state.jianghuReputation = 20
        state.silver = 10
        assertFalse(
            WorldEngine.perform(state, "纳贡大晟朝廷与北境部族").success)
        assertEquals(-1L, state.envoyDay)
        state.silver = 30
        assertTrue(
            WorldEngine.perform(state, "纳贡大晟朝廷与北境部族").success)
        assertEquals(10, state.silver)
        assertEquals(-30, Diplomacy.score(state, "court", "north"))
    }

    @Test fun allianceGateAndTrade() {
        val state = GameState()
        state.jianghuReputation = 20
        // 少林-武当35未至结盟门槛50，失败不消耗当日次数。
        assertFalse(WorldEngine.perform(state, "结盟少林寺与武当派").success)
        assertTrue(WorldEngine.perform(state, "通商少林寺与武当派").success)
        assertEquals(40, Diplomacy.score(state, "shaolin", "wudang"))
    }

    @Test fun summaryShowsPlayerStanding() {
        val state = GameState()
        state.jianghuReputation = 30
        state.factionStanding["青云宗"] = 8
        assertTrue(Diplomacy.summary(state).contains("对你态度"))
        assertTrue(Diplomacy.summary(state).contains("青云宗+8"))
    }
}
