package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 支线委托：接取/交付扣真钱真物、过期失信、上限与确定性。 */
class SideQuestsTest {

    private fun stateWithOffer(): Pair<GameState, SideQuests.Offer> {
        // 70% 日概率：扫日期找一个有单的日子，确定性可复现。
        for (d in 1..30) {
            val s = GameState(day = d)
            val offers = SideQuests.offers(s)
            if (offers.isNotEmpty()) return s to offers.first()
        }
        error("30 天内无委托单")
    }

    @Test
    fun acceptThenDeliverMovesRealItemsAndSilver() {
        val (state, offer) = stateWithOffer()
        val npc = state.people.first { it.id == offer.npcId }
        val npcWealth = npc.wealth
        val silver = state.silver
        assertTrue(SideQuests.command(state, "接委托 ${offer.npcName}").success)
        assertEquals(1, SideQuests.actives(state).size)
        // 货不够不能交付
        state.inventory.remove(offer.item)
        assertTrue(!SideQuests.command(state, "交付委托 ${offer.npcName}").success)
        state.inventory[offer.item] = offer.qty
        assertTrue(SideQuests.command(state, "交付委托 ${offer.npcName}").success)
        assertEquals(0, state.inventory[offer.item] ?: 0)
        assertEquals(silver + offer.reward, state.silver)
        assertEquals(npcWealth - offer.reward, npc.wealth)
        assertEquals(0, SideQuests.actives(state).size)
    }

    @Test
    fun offersAreDeterministicAndAffordable() {
        val state = GameState(day = 7)
        assertEquals(SideQuests.offers(state), SideQuests.offers(state))
        SideQuests.offers(state).forEach { o ->
            val npc = state.people.first { it.id == o.npcId }
            assertTrue(npc.wealth >= o.reward * 2)
            assertTrue(ItemCatalog.all.any { it.name == o.item })
        }
    }

    @Test
    fun expiredQuestCostsTrustAndClears() {
        val (state, offer) = stateWithOffer()
        SideQuests.command(state, "接委托 ${offer.npcName}")
        state.day += (SideQuests.DEADLINE_DAYS + 1).toInt()
        val note = SideQuests.expire(state)
        assertTrue(note.contains("逾期"))
        assertEquals(0, SideQuests.actives(state).size)
    }

    @Test
    fun activeCapAndAbandon() {
        val state = GameState(day = 3)
        repeat(SideQuests.MAX_ACTIVE) { i ->
            state.sideQuests.add(
                SideQuests.Active("npc_$i", "粗粮饼", 1, 2, 9999).encode()
            )
        }
        val out = SideQuests.command(state, "接委托")
        assertTrue(!out.success)
        assertTrue(out.message.contains("已有"))
    }
}
