package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldEconomyTest {
    @Test
    fun itemCatalogueHasUniqueNamesAndUsableMetadata() {
        assertEquals(ItemCatalog.all.size, ItemCatalog.all.map { it.name }.toSet().size)
        assertTrue(ItemCatalog.all.size >= 160)
        assertTrue(ItemCatalog.all.all { it.basePrice > 0 && it.weight >= 0.0 && it.category.isNotBlank() })
        val ordinaryStock = ItemCatalog.initialMarketStock()
        assertTrue(ordinaryStock.containsKey("白米"))
        assertFalse(ordinaryStock.containsKey("下品灵石"))
        assertFalse(ordinaryStock.containsKey("止血散"))
        assertTrue(ItemCatalog.initialSpecialtyStock().containsKey("医馆::止血散"))
    }

    @Test
    fun playerCanBuyGoodsAtMarketAndAssetsReconcile() {
        val state = GameState(location = "集市", hour = 8, silver = 30)
        val beforeSilver = state.silver
        val beforeStock = state.marketStock["白米"] ?: 0
        val result = WorldEngine.perform(state, "买白米1", seed = 1234)

        assertTrue(result.success)
        assertEquals(1, state.inventory["白米"])
        assertEquals(beforeSilver - (state.marketPrices["白米"] ?: 5), state.silver)
        assertEquals(beforeStock - 1, state.marketStock["白米"])
    }

    @Test
    fun craftingConsumesMaterialsAndCreatesProduct() {
        val state = GameState(location = "作坊", hour = 10)
        state.inventory["木料"] = 3
        val result = WorldEngine.perform(state, "制作木凳", seed = 99)

        assertTrue(result.success)
        assertEquals(0, state.inventory["木料"])
        assertEquals(1, state.inventory["木凳"])
    }

    @Test
    fun immortalMarketTradesCultivationResources() {
        val state = GameState(location = "修仙坊市", hour = 10, silver = 200000)
        val before = state.specialtyMarketStock["修仙坊市::下品灵石"] ?: 0
        val result = WorldEngine.perform(state, "买下品灵石1", seed = 81)

        assertTrue(result.success)
        assertEquals(1, state.inventory["下品灵石"])
        assertEquals(before - 1, state.specialtyMarketStock["修仙坊市::下品灵石"])
    }

    @Test
    fun firstMainStoryArcCanBeCompletedThroughWorldActions() {
        val state = GameState(location = "柳溪镇", hour = 7)

        WorldEngine.perform(state, "去镇外田地", seed = 1)
        assertTrue(WorldEngine.perform(state, "询问林婶", seed = 2).success)
        assertEquals(2, state.mainQuestStage)

        WorldEngine.perform(state, "去溪边", seed = 3)
        assertTrue(WorldEngine.perform(state, "检查溪边", seed = 4).success)
        assertEquals(3, state.mainQuestStage)
        assertEquals(1, state.inventory["烧焦符纸残片"])

        WorldEngine.perform(state, "去山林", seed = 5)
        assertTrue(WorldEngine.perform(state, "追踪脚印", seed = 6).success)
        assertEquals(4, state.mainQuestStage)

        assertTrue(WorldEngine.perform(state, "去修仙坊市", seed = 7).success)
        assertTrue(WorldEngine.perform(state, "询问玄市执事", seed = 8).success)
        assertEquals(5, state.mainQuestStage)

        assertTrue(WorldEngine.perform(state, "去山中古观", seed = 9).success)
        val ending = WorldEngine.perform(state, "潜入古观", seed = 10)
        assertTrue(ending.success)
        assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, state.mainQuestStage)
        assertEquals("潜入", state.mainQuestChoice)
        assertEquals(1, state.inventory["古观账册"])
        assertTrue(ending.message.contains("第一卷主线完成"))
    }

    @Test
    fun mainQuestRequiresTheCorrectLocationAndOffersDistinctEndings() {
        val state = GameState(location = "柳溪镇", hour = 7)
        val wrongPlace = WorldEngine.perform(state, "询问林婶", seed = 11)
        assertFalse(wrongPlace.success)
        assertEquals(1, state.mainQuestStage)

        state.location = "镇外田地"
        assertTrue(WorldEngine.perform(state, "询问林婶", seed = 12).success)
        state.mainQuestStage = 5
        state.location = "山中古观"
        val healthBefore = state.health
        val ending = WorldEngine.perform(state, "强闯古观", seed = 13)
        assertTrue(ending.success)
        assertEquals("强闯", state.mainQuestChoice)
        assertEquals(healthBefore - 12, state.health)
        assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, state.mainQuestStage)
    }

    @Test
    fun mainQuestRequiresNamedNpcsToBePresent() {
        // WorldEngine 以日程为在场唯一真相：错开林婶下工时辰测不在场。
        val state = GameState(location = "镇外田地", hour = 19)
        val absentRequest = WorldEngine.perform(state, "询问林婶", seed = 21)
        assertFalse(absentRequest.success)
        assertEquals(1, state.mainQuestStage)

        state.hour = 9
        assertTrue(WorldEngine.perform(state, "询问林婶", seed = 22).success)
        assertEquals(2, state.mainQuestStage)

        state.mainQuestStage = 4
        state.location = "修仙坊市"
        val keeperIndex = state.people.indexOfFirst { it.id == "npc_fair_keeper" }
        val keeper = state.people[keeperIndex]
        // 玄市执事日程常驻坊市；用一份临时农户作息的替身让他离开坊市，测不在场门控。
        state.people[keeperIndex] = keeper.copy(occupation = "农户")
        val absentKeeper = WorldEngine.perform(state, "询问玄市执事", seed = 23)
        assertFalse(absentKeeper.success)
        assertEquals(4, state.mainQuestStage)

        state.people[keeperIndex] = keeper
        assertTrue(WorldEngine.perform(state, "询问玄市执事", seed = 24).success)
        assertEquals(5, state.mainQuestStage)
    }

    @Test
    fun namedNpcConversationUsesTheSelectedTopicAndRequiresPresence() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = state.people.first { it.id == "npc_vendor" }

        val topicReply = WorldEngine.perform(state, "询问周掌柜：打听消息", seed = 17)
        assertTrue(topicReply.success)
        assertTrue(topicReply.message.contains("传闻"))
        assertTrue(vendor.lastMemory.contains("与周掌柜交谈"))

        state.location = "柳溪镇"
        val absentReply = WorldEngine.perform(state, "询问周掌柜：谈谈生意", seed = 18)
        assertFalse(absentReply.success)
        assertTrue(absentReply.message.contains("现在在集市"))
    }

    @Test
    fun fishingRequiresAValidWaterLocation() {
        val state = GameState(location = "柳溪镇")
        val result = WorldEngine.perform(state, "钓鱼", seed = 7)

        assertFalse(result.success)
        assertEquals(0, result.minutesSpent)
        assertEquals(0, state.inventory["鲜鱼"] ?: 0)
    }

    @Test
    fun specialistMedicineShopHasItsOwnStock() {
        val state = GameState(location = "医馆", hour = 10, silver = 100)
        val before = state.specialtyMarketStock["医馆::止血散"] ?: 0
        val result = WorldEngine.perform(state, "买止血散1", seed = 5)

        assertTrue(result.success)
        assertEquals(1, state.inventory["止血散"])
        assertEquals(before - 1, state.specialtyMarketStock["医馆::止血散"])
    }
}
