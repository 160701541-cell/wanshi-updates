package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.8 师承与宗门。 */
class SectTest {
    private fun befriendedMaster(state: GameState): PersonState {
        val master = state.people.first { it.id == "npc_cultivator" }
        Relationships.ensure(state)
        Relationships.changePerson(state, master, closenessDelta = 40, trustDelta = 30)
        state.location = master.location // SectGate：拜师须与师父同地
        return master
    }

    @Test fun apprenticeRejectedWhenRelationshipShallow() {
        val state = GameState()
        val outcome = WorldEngine.perform(state, "拜师青衣修士")
        assertFalse(outcome.success)
        assertEquals("", state.masterId)
    }

    @Test fun apprenticeSucceedsWithRelationship() {
        val state = GameState()
        befriendedMaster(state)
        val outcome = WorldEngine.perform(state, "拜师青衣修士")
        assertTrue(outcome.success)
        assertEquals("npc_cultivator", state.masterId)
    }

    @Test fun lessonGainsCultivationOncePerDay() {
        val state = GameState()
        befriendedMaster(state)
        WorldEngine.perform(state, "拜师青衣修士")
        val before = state.cultivation
        val first = WorldEngine.perform(state, "请师父传功")
        assertTrue(first.success)
        assertTrue(state.cultivation > before)
        val second = WorldEngine.perform(state, "请师父传功")
        assertFalse(second.success)
    }

    @Test fun betrayalHasSevereConsequences() {
        val state = GameState()
        val master = befriendedMaster(state)
        WorldEngine.perform(state, "拜师青衣修士")
        state.sectId = "qingyun"
        state.sectContribution = 50
        val outcome = WorldEngine.perform(state, "叛师")
        assertTrue(outcome.success)
        assertEquals("", state.masterId)
        assertEquals("", state.sectId)
        assertEquals(0, state.sectContribution)
        val rel = Relationships.ofPerson(state, master)
        assertTrue(rel.resentment >= 40)
        // Cannot re-apprentice to the betrayed master.
        val again = WorldEngine.perform(state, "拜师青衣修士")
        assertFalse(again.success)
    }

    @Test fun joinQingyunRequiresRealmOrInvitation() {
        val state = GameState()
        state.location = "山中古观" // SectGate：青云宗驻地
        state.cultivation = 60
        val rejected = WorldEngine.perform(state, "加入青云宗")
        assertFalse(rejected.success)
        state.sectInvitation = true
        val joined = WorldEngine.perform(state, "加入青云宗")
        assertTrue(joined.success)
        assertEquals("qingyun", state.sectId)
        assertTrue((state.factionStanding["青云宗"] ?: 0) > 0)
        assertTrue((state.factionStanding["散修联盟"] ?: 0) < 0)
    }

    @Test fun joinSanxiuLowThreshold() {
        val state = GameState()
        state.location = "修仙坊市" // SectGate：散修联盟驻地
        state.cultivation = 10
        val joined = WorldEngine.perform(state, "加入散修联盟")
        assertTrue(joined.success)
        assertEquals("sanxiu", state.sectId)
    }

    @Test fun sectTaskAndExchangeConservation() {
        val state = GameState()
        state.location = "修仙坊市" // 入宗/任务/兑换同驻地办理
        state.cultivation = 10
        WorldEngine.perform(state, "加入散修联盟")
        val task = WorldEngine.perform(state, "做宗门任务")
        assertTrue(task.success)
        assertTrue(state.sectContribution >= 8)
        val again = WorldEngine.perform(state, "做宗门任务")
        assertFalse(again.success)
        state.sectContribution = 10
        val before = state.inventory["聚气散"] ?: 0
        val exchanged = WorldEngine.perform(state, "兑换聚气散")
        assertTrue(exchanged.success)
        assertEquals(0, state.sectContribution)
        assertEquals(before + 1, state.inventory["聚气散"])
        val poor = WorldEngine.perform(state, "兑换聚气散")
        assertFalse(poor.success)
        assertEquals(before + 1, state.inventory["聚气散"])
    }

    @Test fun sectActivityOnlyOnMarketOrFestivalDay() {
        val state = GameState()
        state.location = "修仙坊市"
        state.cultivation = 10
        WorldEngine.perform(state, "加入散修联盟")
        // Find a non-market, non-festival day deterministically.
        var day = 1
        while (Seasons.of(state.year, state.month, day).let {
                it.isMarketDay || it.festival != null
            }) day++
        state.day = day
        val rejected = WorldEngine.perform(state, "参加宗门活动")
        assertFalse(rejected.success)
        var marketDay = 1
        while (!Seasons.of(state.year, state.month, marketDay).isMarketDay) marketDay++
        state.day = marketDay
        val joined = WorldEngine.perform(state, "参加宗门活动")
        assertTrue(joined.success)
        assertTrue(state.sectContribution >= 5)
    }

    @Test fun shelterReducesAlertAndInjury() {
        val state = GameState()
        befriendedMaster(state)
        WorldEngine.perform(state, "拜师青衣修士")
        state.alertLevel = 50
        state.injuryLevel = 2
        val outcome = WorldEngine.perform(state, "求师父庇护")
        assertTrue(outcome.success)
        // 庇护-30，行动一小时警戒再自然衰减5（P3.4）。
        assertEquals(15, state.alertLevel)
        assertEquals(1, state.injuryLevel)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.masterId = "npc_cultivator"
        state.sectId = "qingyun"
        state.sectContribution = 33
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("npc_cultivator", restored.masterId)
        assertEquals("qingyun", restored.sectId)
        assertEquals(33, restored.sectContribution)
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("masterId", "sectId", "sectContribution").forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals("", old.masterId)
        assertEquals("", old.sectId)
        assertEquals(0, old.sectContribution)
    }

    @Test fun sectExchangeItemSaturatesNeverWrapsNegative() {
        // Sect:354贡献兑换整处:聚气散价10,贡献先扣后入库存。
        fun exchange(held: Int?): GameState {
            val s = GameState()
            s.sectId = "qingyun"
            s.sectContribution = 10
            if (held != null) s.inventory["聚气散"] = held
            val out = WorldEngine.perform(s, "兑换聚气散")
            assertTrue(out.message, out.success)
            assertEquals(0, s.sectContribution)
            return s
        }
        assertEquals(1, exchange(null).inventory["聚气散"])
        assertEquals(1, exchange(0).inventory["聚气散"])
        assertEquals(3, exchange(2).inventory["聚气散"])
        // MAX-1恰满/满额旧回绕为负,新饱和MAX,丢弃无账。
        assertEquals(Int.MAX_VALUE,
            exchange(Int.MAX_VALUE - 1).inventory["聚气散"])
        assertEquals(Int.MAX_VALUE,
            exchange(Int.MAX_VALUE).inventory["聚气散"])
        // 负脏值钳0后入账,不再整堆为负。
        assertEquals(1, exchange(-5).inventory["聚气散"])
    }
}
