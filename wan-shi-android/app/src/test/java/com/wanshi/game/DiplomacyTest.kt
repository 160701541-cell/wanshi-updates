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

    // line-faction F6 原包形态（+2）：HEAD adjust 已含传导参数，
    // 隔离断言须 propagate=false，否则 +100 传导第三方污染基线；
    // 基线数值手算核：court-north=-35、qingyun-sanxiu=-30 皆敌对
    // -> +10；各 +100 -> 65/70 同盟 -> -12（钳制下限）；
    // court-shaolin 基线 20+60=80 同盟，少林 power 60/5=12；
    // court-north +60 -> 25 > -25 -> 援军 0。
    @Test fun tradePercentMovesPrices() {
        val state = GameState()
        Diplomacy.ensure(state)
        // 基线互市/坊市两对皆敌对：商路受阻 +10。
        assertEquals(10, Diplomacy.tradePercent(state))
        val blocked = Economy.dynamicPrice(state, "木料")
        Diplomacy.adjust(state, "court", "north", 100, propagate = false)
        Diplomacy.adjust(state, "qingyun", "sanxiu", 100, propagate = false)
        assertEquals(-12, Diplomacy.tradePercent(state))
        assertTrue(Economy.dynamicPrice(state, "木料") < blocked)
        assertTrue(Economy.summary(state).contains("商路通畅"))
    }

    @Test fun alliedReinforcementNeedsAlliance() {
        val state = GameState()
        Diplomacy.ensure(state)
        // 基线朝廷无同盟：无援军，War 部队不含盟军。
        assertEquals(0, Diplomacy.courtReinforcement(state))
        assertTrue(War.playerUnits(state).none { it.name == "盟军驰援" })
        Diplomacy.adjust(state, "court", "shaolin", 60, propagate = false)
        assertEquals(12, Diplomacy.courtReinforcement(state))
        assertTrue(War.playerUnits(state).any {
            it.name == "盟军驰援" && it.count == 12
        })
        // 边境和平时盟友不发兵。
        Diplomacy.adjust(state, "court", "north", 60, propagate = false)
        assertEquals(0, Diplomacy.courtReinforcement(state))
    }

    @Test fun tradeJianghuReputationNearMaxSaturatesWithoutWrap() {
        // 1631:通商江湖声望+1脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 1 to Int.MAX_VALUE,
            20 to 21, 10 to 11)) {
            val state = GameState()
            state.jianghuReputation = before
            assertTrue(WorldEngine.perform(state, "通商少林寺与武当派").success)
            assertEquals(after, state.jianghuReputation)
        }
        // 负值仅内存脏态:有门派身份过资格门,-50+1=-49不钳0下限。
        val neg = GameState()
        neg.martialSectId = "gaibang"; neg.jianghuReputation = -50
        assertTrue(WorldEngine.perform(neg, "通商少林寺与武当派").success)
        assertEquals(-49, neg.jianghuReputation)
    }

    @Test fun mediateJianghuReputationNearMaxSaturatesWithoutWrap() {
        // 1635:斡旋江湖声望+2脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 1 to Int.MAX_VALUE,
            Int.MAX_VALUE - 2 to Int.MAX_VALUE,
            20 to 22, 10 to 12)) {
            val state = GameState()
            state.jianghuReputation = before
            assertTrue(WorldEngine.perform(state, "斡旋少林寺与武当派").success)
            assertEquals(after, state.jianghuReputation)
        }
        // 负值仅内存脏态:有门派身份过资格门,-50+2=-48不钳0下限。
        val neg = GameState()
        neg.martialSectId = "gaibang"; neg.jianghuReputation = -50
        assertTrue(WorldEngine.perform(neg, "斡旋少林寺与武当派").success)
        assertEquals(-48, neg.jianghuReputation)
    }
}
