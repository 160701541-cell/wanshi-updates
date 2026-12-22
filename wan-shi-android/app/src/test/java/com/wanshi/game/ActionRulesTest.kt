package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0.4: asset conservation and location/time/presence gates. */
class ActionRulesTest {

    private fun snapshot(state: GameState): List<Any?> = listOf(
        state.silver, state.stamina, state.location, state.hour, state.minute,
        HashMap(state.inventory), HashMap(state.marketStock),
        HashMap(state.specialtyMarketStock),
        state.people.map { it.wealth }
    )

    @Test
    fun buyWithInsufficientSilverChangesNothing() {
        val state = GameState(location = "集市", hour = 8, silver = 1)
        val before = snapshot(state)
        val result = WorldEngine.perform(state, "买白米1", seed = 1)
        assertFalse(result.success)
        assertEquals(0, result.minutesSpent)
        assertTrue(result.message.contains("需要"))
        assertEquals(before, snapshot(state))
    }

    @Test
    fun buyBeyondStockChangesNothing() {
        val state = GameState(location = "集市", hour = 8, silver = 10000)
        state.marketStock["白米"] = 2
        val before = snapshot(state)
        val result = WorldEngine.perform(state, "买白米3", seed = 2)
        assertFalse(result.success)
        assertTrue(result.message.contains("库存不足"))
        assertEquals(before, snapshot(state))
    }

    @Test
    fun tradeAtWrongLocationAndAfterHoursIsRejected() {
        val wrongPlace = GameState(location = "柳溪镇", hour = 8, silver = 100)
        val beforePlace = snapshot(wrongPlace)
        val placeResult = WorldEngine.perform(wrongPlace, "买白米1", seed = 3)
        assertFalse(placeResult.success)
        assertEquals(beforePlace, snapshot(wrongPlace))

        val afterHours = GameState(location = "集市", hour = 18, silver = 100)
        val beforeHours = snapshot(afterHours)
        val hoursResult = WorldEngine.perform(afterHours, "买白米1", seed = 4)
        assertFalse(hoursResult.success)
        assertTrue(hoursResult.message.contains("歇业"))
        assertEquals(beforeHours, snapshot(afterHours))
    }

    @Test
    fun merchantAbsentFromShopRejectsTrade() {
        // The scholar only keeps the bookshop in the morning; by
        // afternoon the shop gate rejects instead of teleporting him in.
        val state = GameState(location = "书斋", hour = 14, silver = 100)
        val before = snapshot(state)
        val result = WorldEngine.perform(state, "买宣纸1", seed = 5)
        assertFalse(result.success)
        assertEquals(before, snapshot(state))

        // Morning trade with the same merchant present succeeds.
        val morning = GameState(location = "书斋", hour = 9, silver = 100)
        assertTrue(WorldEngine.perform(morning, "买宣纸1", seed = 6).success)
        assertEquals(1, morning.inventory["宣纸"])
    }

    @Test
    fun quietRoomTradesOnlyAtDawn() {
        val dawn = GameState(location = "静室", hour = 6, silver = 500)
        val result = WorldEngine.perform(dawn, "买普通符纸1", seed = 7)
        assertTrue(result.success)
        assertEquals(1, dawn.inventory["普通符纸"])

        val noon = GameState(location = "静室", hour = 12, silver = 500)
        val before = snapshot(noon)
        assertFalse(WorldEngine.perform(noon, "买普通符纸1", seed = 8).success)
        assertEquals(before, snapshot(noon))
    }

    @Test
    fun duplicateBuySubmissionCannotSpendSameSilverTwice() {
        val price = ItemCatalog.find("白米")!!.basePrice
        val state = GameState(location = "集市", hour = 8, silver = price)
        val stockBefore = state.marketStock["白米"] ?: 0
        assertTrue(WorldEngine.perform(state, "买白米1", seed = 9).success)
        val afterFirst = snapshot(state)
        val second = WorldEngine.perform(state, "买白米1", seed = 9)
        assertFalse(second.success)
        assertEquals(afterFirst, snapshot(state))
        assertEquals(0, state.silver)
        assertEquals(1, state.inventory["白米"])
        assertEquals(stockBefore - 1, state.marketStock["白米"])
    }

    @Test
    fun sellConservesSilverGoodsAndMerchantWealth() {
        val state = GameState(location = "集市", hour = 8, silver = 10)
        state.inventory["鲜鱼"] = 3
        val merchant = state.people.first { it.id == "npc_vendor" }
        val wealthBefore = merchant.wealth
        val stockBefore = state.marketStock["鲜鱼"] ?: 0
        val result = WorldEngine.perform(state, "卖鲜鱼2", seed = 10)
        assertTrue(result.success)
        val gained = state.silver - 10
        assertTrue(gained > 0)
        assertEquals(wealthBefore - gained, merchant.wealth)
        assertEquals(1, state.inventory["鲜鱼"])
        assertEquals(stockBefore + 2, state.marketStock["鲜鱼"])
    }

    @Test
    fun sellBeyondOwnedOrMerchantCashChangesNothing() {
        val state = GameState(location = "集市", hour = 8, silver = 10)
        state.inventory["鲜鱼"] = 1
        val before = snapshot(state)
        assertFalse(WorldEngine.perform(state, "卖鲜鱼2", seed = 11).success)
        assertEquals(before, snapshot(state))

        val rich = GameState(location = "集市", hour = 8, silver = 0)
        rich.inventory["鲜鱼"] = 99
        rich.people.first { it.id == "npc_vendor" }.wealth = 1
        val beforeRich = snapshot(rich)
        val result = WorldEngine.perform(rich, "卖鲜鱼99", seed = 12)
        assertFalse(result.success)
        assertTrue(result.message.contains("现钱不足"))
        assertEquals(beforeRich, snapshot(rich))
    }

    @Test
    fun shopOnlyBuysBackItsOwnCategories() {
        // A spirit stone cannot be dumped on the town market vendor.
        val state = GameState(location = "集市", hour = 8, silver = 0)
        state.inventory["下品灵石"] = 1
        val before = snapshot(state)
        val result = WorldEngine.perform(state, "卖下品灵石1", seed = 13)
        assertFalse(result.success)
        assertTrue(result.message.contains("不收"))
        assertEquals(before, snapshot(state))

        // Gathered herbs sell at the clinic, their proper shop.
        val clinic = GameState(location = "医馆", hour = 9, silver = 0)
        clinic.inventory["常见草药"] = 2
        assertTrue(WorldEngine.perform(clinic, "卖常见草药2", seed = 14).success)
        assertTrue(clinic.silver > 0)
        assertEquals(0, clinic.inventory["常见草药"])
    }

    @Test
    fun corruptedPriceCannotMintSilver() {
        val state = GameState(location = "集市", hour = 8, silver = 100)
        state.marketPrices["白米"] = -50
        val result = WorldEngine.perform(state, "买白米1", seed = 15)
        assertTrue(result.success)
        assertTrue(state.silver < 100)
        assertEquals(1, state.inventory["白米"])

        val seller = GameState(location = "集市", hour = 8, silver = 0)
        seller.marketPrices["鲜鱼"] = 100000
        seller.inventory["鲜鱼"] = 1
        val merchant = seller.people.first { it.id == "npc_vendor" }
        val wealthBefore = merchant.wealth
        assertTrue(WorldEngine.perform(seller, "卖鲜鱼1", seed = 16).success)
        // Clamped to at most twice the base price before the 3/5 sell rate.
        assertTrue(seller.silver <= ItemCatalog.find("鲜鱼")!!.basePrice * 2)
        assertEquals(wealthBefore - seller.silver, merchant.wealth)
    }

    @Test
    fun craftingConservesMaterialsAndRejectsCleanly() {
        val state = GameState(location = "作坊", hour = 10)
        state.inventory["止血草"] = 2
        state.inventory["常见草药"] = 1
        // Wrong workshop for medicine: nothing consumed.
        val before = snapshot(state)
        val wrong = WorldEngine.perform(state, "制作止血散", seed = 17)
        assertFalse(wrong.success)
        assertEquals(0, wrong.minutesSpent)
        assertEquals(before, snapshot(state))

        state.location = "医馆"
        assertTrue(WorldEngine.perform(state, "制作止血散", seed = 18).success)
        assertEquals(0, state.inventory["止血草"])
        assertEquals(0, state.inventory["常见草药"])
        assertEquals(1, state.inventory["止血散"])
        // Duplicate submission has no materials left to spend.
        val afterCraft = snapshot(state)
        assertFalse(WorldEngine.perform(state, "制作止血散", seed = 18).success)
        assertEquals(afterCraft, snapshot(state))
    }

    @Test
    fun craftingAndGatheringRequireStamina() {
        val tired = GameState(location = "作坊", hour = 10, stamina = 5)
        tired.inventory["木料"] = 3
        val before = snapshot(tired)
        val craft = WorldEngine.perform(tired, "制作木凳", seed = 19)
        assertFalse(craft.success)
        assertEquals(30, craft.minutesSpent) // QA-02 体力不足强制喘息
        assertEquals(before[0], tired.silver)

        val miner = GameState(location = "柳溪镇", hour = 10, stamina = 90)
        val mine = WorldEngine.perform(miner, "采矿", seed = 20)
        assertFalse(mine.success)
        assertEquals(0, mine.minutesSpent)
        assertEquals(90, miner.stamina)
        assertEquals(10, miner.hour)

        val exhausted = GameState(location = "山林", hour = 10, stamina = 10)
        val hunt = WorldEngine.perform(exhausted, "狩猎", seed = 21)
        assertFalse(hunt.success)
        assertEquals(30, hunt.minutesSpent)
        assertEquals(15, exhausted.stamina)
    }

    @Test
    fun travelRequiresStaminaForTheJourney() {
        val tired = GameState(location = "柳溪镇", hour = 8, stamina = 3)
        val result = WorldEngine.perform(tired, "去青河县", seed = 22)
        assertFalse(result.success)
        assertEquals(30, result.minutesSpent)
        assertEquals("柳溪镇", tired.location)
        assertEquals(8, tired.stamina)

        val rested = GameState(location = "柳溪镇", hour = 8, stamina = 85)
        assertTrue(WorldEngine.perform(rested, "去青河县", seed = 23).success)
        assertEquals("青河县", rested.location)
        assertEquals(85 - ActionRules.travelStaminaCost(180), rested.stamina)
    }

    @Test
    fun failedActionsSpendNoTimeOrStamina() {
        val state = GameState(location = "柳溪镇", hour = 8, stamina = 50)
        state.inventory.clear()
        val eat = WorldEngine.perform(state, "吃饭", seed = 24)
        assertFalse(eat.success)
        assertEquals(0, eat.minutesSpent)
        val unknown = WorldEngine.perform(state, "原地转圈", seed = 25)
        assertFalse(unknown.success)
        assertEquals(0, unknown.minutesSpent)
        assertEquals(8, state.hour)
        assertEquals(50, state.stamina)
    }

    @Test
    fun gatheringSaturatesAtMaxNotWrap() {
        // 脏档清水MAX打水仍MAX不回绕为负,否则产能池已扣、体力
        // 时间已耗且文本汲得与行囊矛盾;正常值照增,其余五写点
        // (草药/鲜鱼/木料/兽肉/兽皮)共用同一饱和式。
        val saturated = GameState(location = "溪边", hour = 10, stamina = 90)
        saturated.inventory["清水"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(saturated, "打水", seed = 26).success)
        assertEquals(Int.MAX_VALUE, saturated.inventory["清水"])
        val nearMax = GameState(location = "溪边", hour = 10, stamina = 90)
        nearMax.inventory["清水"] = Int.MAX_VALUE - 1
        WorldEngine.perform(nearMax, "打水", seed = 27)
        assertEquals(Int.MAX_VALUE, nearMax.inventory["清水"])
        val normal = GameState(location = "溪边", hour = 10, stamina = 90)
        normal.inventory["清水"] = 5
        WorldEngine.perform(normal, "打水", seed = 28)
        assertEquals(7, normal.inventory["清水"])
    }
}
