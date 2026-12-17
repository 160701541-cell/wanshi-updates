package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainQuestVol2Test {
    private fun vol2State(location: String): GameState {
        val state = GameState(location = location, hour = 10, silver = 30)
        state.mainQuestStage = MainQuestEngine.VOL1_FINAL_STAGE
        state.mainQuestChoice = "潜入"
        return state
    }

    @Test
    fun reportingBackToHerbalistOpensVolumeTwo() {
        val state = vol2State("柳溪镇")
        val wrongPlace = WorldEngine.perform(state, "向林婶复命", seed = 7)
        assertFalse(wrongPlace.success)
        assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, state.mainQuestStage)

        state.location = "镇外田地"
        state.people.first { it.id == "npc_herbalist" }.location = "镇外田地"
        val outcome = WorldEngine.perform(state, "向林婶复命", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertTrue(outcome.message.contains("玄色印记"))
        assertEquals(7, state.mainQuestStage)
        assertEquals(45, state.silver)
        val herbalist = state.people.first { it.id == "npc_herbalist" }
        assertTrue(herbalist.affinity >= 5)
        assertTrue(herbalist.memories.any { it.note.contains("林砚") })
        assertTrue(MainQuestEngine.title(state.mainQuestStage).contains("第二卷"))
    }

    @Test
    fun vendorOnlyTalksWhenHeTrustsYou() {
        val state = vol2State("集市")
        state.mainQuestStage = 7
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"

        val guarded = WorldEngine.perform(state, "询问周掌柜：玄色印记", seed = 7)
        assertFalse(guarded.success)
        assertTrue(guarded.message, guarded.message.contains("信任"))
        assertEquals(7, state.mainQuestStage)

        // Familiarity through ordinary conversation unlocks the clue.
        WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 8)
        WorldEngine.perform(state, "询问周掌柜：打听消息", seed = 9)
        val outcome = WorldEngine.perform(state, "询问周掌柜：玄色印记", seed = 10)
        assertTrue(outcome.message, outcome.success)
        assertTrue(outcome.message.contains("临江府"))
        assertEquals(8, state.mainQuestStage)
        assertEquals(1, state.inventory["玄市货单残页"])
        assertTrue(state.journal.any { it.contains("临江府") })
    }

    @Test
    fun volumeTwoClueRequiresTheMarket() {
        val state = vol2State("柳溪镇")
        state.mainQuestStage = 7
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.affinity = 20
        val outcome = WorldEngine.perform(state, "询问周掌柜：玄色印记", seed = 7)
        assertFalse(outcome.success)
        assertTrue(outcome.message, outcome.message.contains("集市"))
        assertEquals(7, state.mainQuestStage)
    }

    @Test
    fun linjiangTradingHouseAndWarehouseChoices() {
        val state = vol2State("临江府")
        state.mainQuestStage = 8
        val noProof = WorldEngine.perform(state, "调查商行", seed = 7)
        assertFalse(noProof.success)
        assertTrue(noProof.message, noProof.message.contains("货单残页"))
        assertEquals(8, state.mainQuestStage)

        state.inventory["玄市货单残页"] = 1
        val investigated = WorldEngine.perform(state, "调查商行", seed = 7)
        assertTrue(investigated.message, investigated.success)
        assertEquals(9, state.mainQuestStage)

        val silverBefore = state.silver
        val outcome = WorldEngine.perform(state, "出示货单交涉", seed = 8)
        assertTrue(outcome.message, outcome.success)
        assertEquals(MainQuestEngine.FINAL_STAGE, state.mainQuestStage)
        assertEquals(silverBefore + 30, state.silver)
        assertEquals(1, state.inventory["商行账本"])
        assertEquals("出示货单交涉", state.mainQuestChoice)
    }
}
