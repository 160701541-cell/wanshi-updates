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

    @Test
    fun questItemSaturatesAtMaxNotWrap() {
        // 脏档玄市货单残页MAX,周掌柜交货单后仍MAX不回绕为负,
        // 否则stage8凭据门(<1)永久卡死主线。
        val saturated = vol2State("集市")
        saturated.mainQuestStage = 7
        saturated.people.first { it.id == "npc_vendor" }.apply {
            location = "集市"; affinity = 20
        }
        saturated.inventory["玄市货单残页"] = Int.MAX_VALUE
        val outcome = WorldEngine.perform(saturated, "询问周掌柜：玄色印记", seed = 7)
        assertTrue(outcome.message, outcome.success)
        assertEquals(8, saturated.mainQuestStage)
        assertEquals(Int.MAX_VALUE, saturated.inventory["玄市货单残页"])
        // 正常值照增:货单残页5交后6。
        val normal = vol2State("集市")
        normal.mainQuestStage = 7
        normal.people.first { it.id == "npc_vendor" }.apply {
            location = "集市"; affinity = 20
        }
        normal.inventory["玄市货单残页"] = 5
        assertTrue(WorldEngine.perform(normal, "询问周掌柜：玄色印记", seed = 7).success)
        assertEquals(6, normal.inventory["玄市货单残页"])
        // 溪边烧焦符纸残片MAX同写点族:检查后仍MAX,阶段照推进。
        val creek = GameState(location = "溪边", hour = 10)
        creek.mainQuestStage = 2
        creek.inventory["烧焦符纸残片"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(creek, "检查溪边", seed = 4).success)
        assertEquals(3, creek.mainQuestStage)
        assertEquals(Int.MAX_VALUE, creek.inventory["烧焦符纸残片"])
    }

    @Test
    fun templeNegotiationSilverSaturatesAtMaxNotWrap() {
        // 脏档银两MAX交涉古观收二十两封口费仍MAX不回绕为负,
        // 正常照增,负脏值按原口径照增不钳0,阶段照推进。
        fun negotiate(silver: Int): GameState {
            val state = GameState(location = "山中古观", hour = 10, silver = silver)
            state.mainQuestStage = 5
            val outcome = WorldEngine.perform(state, "交涉古观", seed = 7)
            assertTrue(outcome.message, outcome.success)
            assertTrue(outcome.message.contains("二十两封口费"))
            assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, state.mainQuestStage)
            return state
        }
        assertEquals(Int.MAX_VALUE, negotiate(Int.MAX_VALUE).silver)
        assertEquals(Int.MAX_VALUE, negotiate(Int.MAX_VALUE - 19).silver)
        assertEquals(50, negotiate(30).silver)
        assertEquals(15, negotiate(-5).silver)
    }

    @Test
    fun herbalistRewardSilverSaturatesAtMaxNotWrap() {
        // 脏档银两MAX向林婶复命收十五两谢礼仍MAX不回绕为负,
        // 正常照增,负脏值按原口径照增不钳0,阶段照推进至7。
        fun report(silver: Int): GameState {
            val state = GameState(location = "镇外田地", hour = 10, silver = silver)
            state.mainQuestStage = MainQuestEngine.VOL1_FINAL_STAGE
            state.people.first { it.id == "npc_herbalist" }.location = "镇外田地"
            val outcome = WorldEngine.perform(state, "向林婶复命", seed = 7)
            assertTrue(outcome.message, outcome.success)
            assertTrue(state.journal.any { it.contains("十五两谢礼") })
            assertEquals(7, state.mainQuestStage)
            return state
        }
        assertEquals(Int.MAX_VALUE, report(Int.MAX_VALUE).silver)
        assertEquals(Int.MAX_VALUE, report(Int.MAX_VALUE - 14).silver)
        assertEquals(45, report(30).silver)
        assertEquals(10, report(-5).silver)
    }

    @Test
    fun tradingHouseHushSilverSaturatesAtMaxNotWrap() {
        // 脏档银两MAX出示货单交涉收三十两封口费仍MAX不回绕为负,
        // 正常照增,负脏值按原口径照增不钳0,阶段照推进至FINAL_STAGE。
        fun negotiate(silver: Int): GameState {
            val state = GameState(location = "临江府", hour = 10, silver = silver)
            state.mainQuestStage = 9
            val outcome = WorldEngine.perform(state, "出示货单交涉", seed = 8)
            assertTrue(outcome.message, outcome.success)
            assertTrue(outcome.message.contains("三十两封口费"))
            assertEquals(MainQuestEngine.FINAL_STAGE, state.mainQuestStage)
            assertEquals(1, state.inventory["商行账本"])
            return state
        }
        assertEquals(Int.MAX_VALUE, negotiate(Int.MAX_VALUE).silver)
        assertEquals(Int.MAX_VALUE, negotiate(Int.MAX_VALUE - 29).silver)
        assertEquals(60, negotiate(30).silver)
        assertEquals(25, negotiate(-5).silver)
    }
}
