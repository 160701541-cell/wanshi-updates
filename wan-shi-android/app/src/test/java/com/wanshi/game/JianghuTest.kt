package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.14 世俗江湖：门派宗教与极端事件隐患机制。 */
class JianghuTest {
    @Test fun joinMartialSectGateAndCultRefused() {
        val state = GameState()
        // 华山派需二流，当前不入流被拒。
        assertFalse(WorldEngine.perform(state, "加入华山派").success)
        assertEquals("", state.martialSectId)
        // 邪教不可加入。
        assertFalse(WorldEngine.perform(state, "加入血莲教").success)
        // 丐帮无门槛。
        val joined = WorldEngine.perform(state, "加入丐帮")
        assertTrue(joined.success)
        assertEquals("gaibang", state.martialSectId)
        // 不可另投他派。
        state.martialBreakthroughs = 1
        assertFalse(WorldEngine.perform(state, "加入少林寺").success)
    }

    @Test fun sectTaskReputationAndCultSuppression() {
        val state = GameState()
        state.martialSectId = "gaibang"
        state.hazardCult = 40
        val outcome = WorldEngine.perform(state, "门派任务")
        assertTrue(outcome.success)
        assertEquals(5, state.jianghuReputation)
        assertEquals(38, state.hazardCult)
        // 每日一次。
        assertFalse(WorldEngine.perform(state, "门派任务").success)
    }

    @Test fun omensVisibleOnlyWhenHazardHigh() {
        val calm = GameState()
        assertTrue(Jianghu.omenText(calm).contains("未见大灾征兆"))
        val tense = GameState()
        tense.hazardFamine = 60
        tense.hazardWar = 55
        val text = Jianghu.omenText(tense)
        assertTrue(text.contains("粮价飞涨"))
        assertTrue(text.contains("边境摩擦"))
        assertTrue(text.contains("尚可干预"))
    }

    @Test fun unstoppablePointJudgement() {
        val state = GameState()
        state.hazardCult = 79
        assertFalse(Jianghu.isUnstoppable(state, "cult"))
        state.hazardCult = 80
        assertTrue(Jianghu.isUnstoppable(state, "cult"))
        assertTrue(Jianghu.omenText(state).contains("难以阻止"))
        // 不可阻止后举报只能小降。
        val before = state.hazardCult
        WorldEngine.perform(state, "举报血莲教")
        assertEquals(before - 5, state.hazardCult)
    }

    @Test fun reportCultBeforeUnstoppableCutsHazard() {
        val state = GameState()
        state.hazardCult = 60
        val outcome = WorldEngine.perform(state, "举报血莲教")
        assertTrue(outcome.success)
        assertEquals(35, state.hazardCult)
        assertTrue((state.factionStanding["官府"] ?: 0) > 0)
    }

    @Test fun hazardAccumulatesDeterministicallyAndDecays() {
        val state = GameState(month = 12, townSecurity = 20)
        state.marketPrices["白米"] = 10
        var maxFamine = 0
        repeat(60) {
            state.day = it % 28 + 1
            Jianghu.settleDay(state)
            maxFamine = maxOf(maxFamine, state.hazardFamine)
        }
        assertTrue(maxFamine > 0)
        // 平静日子隐患消退。
        val calm = GameState(month = 5, townSecurity = 80)
        calm.hazardFamine = 10; calm.hazardCult = 10; calm.hazardWar = 10
        Jianghu.settleDay(calm)
        assertEquals(9, calm.hazardFamine)
        assertEquals(9, calm.hazardCult)
        assertEquals(9, calm.hazardWar)
    }

    @Test fun thresholdOutbreakChangesWorldAndCooldown() {
        val state = GameState(silver = 1000, townSecurity = 60)
        state.hazardFamine = 100
        val entries = Jianghu.settleDay(state)
        assertTrue(entries.any { it.contains("饥荒") })
        assertEquals(0, state.hazardFamine)
        assertTrue(state.townSecurity < 60)
        assertTrue((state.marketPrices["白米"] ?: 0) > 5)
        // 冷却期内不再积攒/爆发。
        state.hazardCult = 100
        val during = Jianghu.settleDay(state)
        assertTrue(during.isEmpty())
        assertEquals(100, state.hazardCult)
    }

    @Test fun warOutbreakEnlistFleeHoard() {
        val state = GameState(silver = 500)
        state.hazardWar = 100
        val entries = Jianghu.settleDay(state)
        assertTrue(entries.any { it.contains("国家大战") })
        assertTrue(state.warUntilDay > Relationships.absoluteDay(state))
        assertTrue(state.taxDebt > 0)
        val repBefore = state.jianghuReputation
        assertTrue(WorldEngine.perform(state, "参军").success)
        assertTrue(state.jianghuReputation > repBefore)
        assertTrue(WorldEngine.perform(state, "避祸").success)
        // 发国难财有因果：银钱涨、官府态度跌、NPC 怨恨涨。
        state.inventory["白米"] = 20
        val silverBefore = state.silver
        assertTrue(WorldEngine.perform(state, "囤粮").success)
        assertTrue(state.silver > silverBefore)
        assertTrue((state.factionStanding["官府"] ?: 0) < 10)
    }

    @Test fun sectWarAndCoupOutbreaks() {
        val sectWar = GameState()
        sectWar.hazardSectWar = 100
        val e1 = Jianghu.settleDay(sectWar)
        assertTrue(e1.any { it.contains("宗门大战") })
        assertTrue((sectWar.factionStanding["青云宗"] ?: 0) < 0)
        val coup = GameState()
        coup.hazardCoup = 100
        val e2 = Jianghu.settleDay(coup)
        assertTrue(e2.any { it.contains("政变") })
        assertTrue(coup.taxDebt > 0)
    }

    @Test fun mitigationReducesLoss() {
        val unprepared = GameState(silver = 1000, townSecurity = 60)
        unprepared.hazardFamine = 100
        Jianghu.settleDay(unprepared)
        val prepared = GameState(silver = 1000, townSecurity = 60)
        prepared.hazardFamine = 100
        prepared.disasterMitigation = 80
        Jianghu.settleDay(prepared)
        assertTrue(prepared.townSecurity > unprepared.townSecurity)
        assertTrue(prepared.silver > unprepared.silver)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.martialSectId = "wudang"
        state.jianghuReputation = 25
        state.hazardWar = 66; state.hazardCoup = 12
        state.lastDisasterDay = 12345
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("wudang", restored.martialSectId)
        assertEquals(25, restored.jianghuReputation)
        assertEquals(66, restored.hazardWar)
        assertEquals(12, restored.hazardCoup)
        assertEquals(12345L, restored.lastDisasterDay)
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("martialSectId", "jianghuReputation", "hazardFamine",
            "hazardCult", "hazardForest", "hazardWar", "hazardSectWar",
            "hazardCoup", "disasterMitigation", "lastDisasterDay",
            "warUntilDay", "martialSectTaskDay").forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals("", old.martialSectId)
        assertEquals(0, old.hazardWar)
        assertEquals(-1L, old.lastDisasterDay)
    }

    @Test fun sectTaskJianghuReputationNearMaxSaturatesWithoutWrap() {
        // 1639:门派任务江湖声望+5脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 4 to Int.MAX_VALUE,
            Int.MAX_VALUE - 5 to Int.MAX_VALUE,
            20 to 25, 0 to 5)) {
            val state = GameState()
            state.martialSectId = "gaibang"
            state.jianghuReputation = before
            assertTrue(WorldEngine.perform(state, "门派任务").success)
            assertEquals(after, state.jianghuReputation)
        }
        // 负值仅内存脏态:有门派身份过门,-50+5=-45不钳0下限。
        val neg = GameState()
        neg.martialSectId = "gaibang"; neg.jianghuReputation = -50
        assertTrue(WorldEngine.perform(neg, "门派任务").success)
        assertEquals(-45, neg.jianghuReputation)
    }

    @Test fun reportCultJianghuReputationNearMaxSaturatesWithoutWrap() {
        // 1643:举报血莲教江湖声望+3脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 2 to Int.MAX_VALUE,
            Int.MAX_VALUE - 3 to Int.MAX_VALUE,
            20 to 23, 0 to 3)) {
            val state = GameState()
            state.hazardCult = 60
            state.jianghuReputation = before
            assertTrue(WorldEngine.perform(state, "举报血莲教").success)
            assertEquals(after, state.jianghuReputation)
            assertEquals(35, state.hazardCult)
        }
        // 负值仅内存脏态:隐患过门,-50+3=-47不钳0下限。
        val neg = GameState()
        neg.hazardCult = 60; neg.jianghuReputation = -50
        assertTrue(WorldEngine.perform(neg, "举报血莲教").success)
        assertEquals(-47, neg.jianghuReputation)
    }

    @Test fun evacuateJianghuReputationNearMaxSaturatesWithoutWrap() {
        // 1647:疏散乡民江湖声望+4脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 3 to Int.MAX_VALUE,
            Int.MAX_VALUE - 4 to Int.MAX_VALUE,
            20 to 24, 0 to 4)) {
            val state = GameState()
            state.hazardCult = 60
            state.jianghuReputation = before
            assertTrue(WorldEngine.perform(state, "疏散乡民").success)
            assertEquals(after, state.jianghuReputation)
            assertEquals(30, state.disasterMitigation)
        }
        // 负值仅内存脏态:隐患过门,-50+4=-46不钳0下限。
        val neg = GameState()
        neg.hazardCult = 60; neg.jianghuReputation = -50
        assertTrue(WorldEngine.perform(neg, "疏散乡民").success)
        assertEquals(-46, neg.jianghuReputation)
    }

    @Test fun enlistJianghuReputationNearMaxSaturatesWithoutWrap() {
        // 1651:参军江湖声望+10脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 9 to Int.MAX_VALUE,
            Int.MAX_VALUE - 10 to Int.MAX_VALUE,
            20 to 30, 0 to 10)) {
            val state = GameState()
            state.warUntilDay = Relationships.absoluteDay(state) + 180
            state.jianghuReputation = before
            val martialBefore = state.martialPower
            assertTrue(WorldEngine.perform(state, "参军").success)
            assertEquals(after, state.jianghuReputation)
            assertEquals(martialBefore + 20, state.martialPower)
        }
        // 负值仅内存脏态:大战期过门,-50+10=-40不钳0下限。
        val neg = GameState()
        neg.warUntilDay = Relationships.absoluteDay(neg) + 180
        neg.jianghuReputation = -50
        assertTrue(WorldEngine.perform(neg, "参军").success)
        assertEquals(-40, neg.jianghuReputation)
    }

    @Test fun enlistMartialPowerNearMaxSaturatesWithoutWrap() {
        // 1659:参军内力+20脏档近MAX饱和不翻负,正常值逐点不变。
        for ((before, after) in listOf(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Int.MAX_VALUE - 19 to Int.MAX_VALUE,
            Int.MAX_VALUE - 20 to Int.MAX_VALUE,
            20 to 40, 0 to 20)) {
            val state = GameState()
            state.warUntilDay = Relationships.absoluteDay(state) + 180
            state.martialPower = before
            assertTrue(WorldEngine.perform(state, "参军").success)
            assertEquals(after, state.martialPower)
            assertEquals(10, state.jianghuReputation)
        }
        // 负值仅内存脏态:大战期过门,-50+20=-30不钳0下限。
        val neg = GameState()
        neg.warUntilDay = Relationships.absoluteDay(neg) + 180
        neg.martialPower = -50
        assertTrue(WorldEngine.perform(neg, "参军").success)
        assertEquals(-30, neg.martialPower)
    }
}
