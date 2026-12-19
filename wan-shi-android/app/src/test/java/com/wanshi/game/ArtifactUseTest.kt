package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 施工线23 功法法器联动：秘籍研习/御剑御器门槛/法器护身。 */
class ArtifactUseTest {
    @Test fun manualsAndArtifactsExistInCatalog() {
        val items = ItemCatalog.all.map { it.name }.toSet()
        assertTrue(ArtifactUse.MANUALS.keys.all { it in items })
        assertTrue(ArtifactUse.SIDE_MANUALS.keys.all { it in items })
        assertTrue(ArtifactUse.FLYING_SWORDS.all { it in items })
        assertTrue(ArtifactUse.GUARD_ARTIFACTS.keys.all { it in items })
        assertTrue(ArtifactUse.MANUALS.values.all { Techniques.defOf(it) != null })
    }

    @Test fun studyConsumesManualAndLearnsTechnique() {
        val state = GameState()
        state.inventory["基础吐纳诀"] = 1
        val outcome = WorldEngine.perform(state, "研习基础吐纳诀")
        assertTrue(outcome.success)
        assertEquals(0, state.inventory["基础吐纳诀"])
        assertTrue("yin_qi" in state.techniques)
        assertEquals("yin_qi", state.activeTechnique)
        // 已习得再研习：拒绝且不耗书。
        state.inventory["基础吐纳诀"] = 1
        assertFalse(WorldEngine.perform(state, "研习基础吐纳诀").success)
        assertEquals(1, state.inventory["基础吐纳诀"])
    }

    @Test fun studyRejectionsDoNotConsume() {
        val state = GameState()
        // 无书拒绝。
        assertFalse(WorldEngine.perform(state, "研习基础剑诀").success)
        // 古修残卷->归元诀：境界/前置未满足拒绝不耗。
        state.inventory["古修残卷"] = 1
        assertFalse(WorldEngine.perform(state, "研习古修残卷").success)
        assertEquals(1, state.inventory["古修残卷"])
        // 旁门秘籍入门，重复研习不耗。
        state.inventory["基础炼丹术"] = 2
        assertTrue(WorldEngine.perform(state, "研习基础炼丹术").success)
        assertEquals(5, state.sideDoors["dandao"])
        assertFalse(WorldEngine.perform(state, "研习基础炼丹术").success)
        assertEquals(1, state.inventory["基础炼丹术"])
    }

    @Test fun flightGatesByRealmAndSword() {
        val state = GameState()
        // 凡人不可飞。
        assertEquals(ArtifactUse.FlightMode.NONE, ArtifactUse.flightMode(state))
        assertFalse(WorldEngine.perform(state, "御剑").success)
        assertFalse(WorldEngine.perform(state, "御器").success)
        // 炼气可御器、不可御剑（即使有飞剑）。
        state.realmBreakthroughs = 1
        state.inventory["下品飞剑"] = 1
        assertEquals(ArtifactUse.FlightMode.CRANE, ArtifactUse.flightMode(state))
        assertFalse(WorldEngine.perform(state, "御剑").success)
        assertTrue(WorldEngine.perform(state, "御器").success)
        // 筑基+飞剑可御剑，速度读 TimeFlight 表。
        state.realmBreakthroughs = 2
        state.stamina = 85
        assertEquals(ArtifactUse.FlightMode.SWORD, ArtifactUse.flightMode(state))
        assertEquals(TimeFlight.cruiseMs(2), ArtifactUse.cruiseMs(state), 0.001)
        assertTrue(WorldEngine.perform(state, "御剑").success)
        // 筑基无剑退回御器。
        state.inventory["下品飞剑"] = 0
        assertEquals(ArtifactUse.FlightMode.CRANE, ArtifactUse.flightMode(state))
        assertFalse(WorldEngine.perform(state, "御剑").success)
    }

    @Test fun guardArtifactsRaiseDefenceWithCap() {
        val state = GameState()
        val base = Combat.playerDefence(state)
        state.inventory["灵甲"] = 1
        assertEquals(base + 8, Combat.playerDefence(state))
        state.inventory["魂幡"] = 1
        // 8+3 封顶 10。
        assertEquals(base + ArtifactUse.GUARD_CAP, Combat.playerDefence(state))
    }

    @Test fun storageBagUsableOnlyWhenOwned() {
        val state = GameState()
        assertFalse(WorldEngine.perform(state, "储物袋").success)
        state.inventory["储物袋"] = 1
        assertTrue(WorldEngine.perform(state, "储物袋").success)
    }
}
