package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 施工线14 经济市场交易：批量价/摆摊/收购订单/价格冲击。 */
class MarketTradeTest {
    @Test fun bulkDiscountTiersAndCap() {
        val state = GameState()
        assertEquals(0, MarketTrade.bulkDiscountPercent(state, 9))
        assertEquals(3, MarketTrade.bulkDiscountPercent(state, 10))
        assertEquals(10, MarketTrade.bulkDiscountPercent(state, 60))
        state.guildMember = true
        assertEquals(12, MarketTrade.bulkDiscountPercent(state, 99))
        val def = ItemCatalog.find("白米")!!
        val unit = MarketTrade.bulkUnitPrice(state, def, 99)
        assertTrue(unit >= def.basePrice / 2)
        assertTrue(unit <= def.basePrice * 2)
    }

    @Test fun stallSellConservesSilverAndGoods() {
        val state = GameState(location = "集市", hour = 10, silver = 100)
        state.inventory["白米"] = 20
        state.marketStock["白米"] = 5
        val out = MarketTrade.stallSell(state, "白米", 20)
        assertTrue(out.success)
        val sold = 20 - (state.inventory["白米"] ?: 0)
        assertTrue(sold in 1..12)
        assertEquals(5 + sold, state.marketStock["白米"])
        assertTrue(state.silver > 100)
    }

    @Test fun stallRejectsNightAndNoGoodsWithoutMutation() {
        val night = GameState(location = "集市", hour = 22, silver = 50)
        night.inventory["白米"] = 5
        assertFalse(MarketTrade.stallSell(night, "白米", 5).success)
        assertEquals(50, night.silver)
        assertEquals(5, night.inventory["白米"])
        val empty = GameState(location = "集市", hour = 10, silver = 50)
        assertFalse(MarketTrade.stallSell(empty, "白米", 5).success)
        assertEquals(50, empty.silver)
    }

    @Test fun orderFulfillConservesAndRejectsShort() {
        val state = GameState(location = "集市", hour = 10, silver = 0)
        val order = MarketTrade.dailyOrder(state)!!
        assertFalse(MarketTrade.fulfillOrder(state).success)
        assertEquals(0, state.silver)
        state.inventory[order.item] = order.quantity
        val stockBefore = state.marketStock[order.item] ?: 0
        assertTrue(MarketTrade.fulfillOrder(state).success)
        assertEquals(order.unitPrice * order.quantity, state.silver)
        assertEquals(0, state.inventory[order.item])
        assertEquals(stockBefore + order.quantity, state.marketStock[order.item])
    }

    @Test fun priceImpactBounded() {
        val state = GameState()
        val def = ItemCatalog.find("白米")!!
        repeat(50) { MarketTrade.applyPriceImpact(state, def, 99, buying = true) }
        assertTrue((state.marketPrices["白米"] ?: 0) <= def.basePrice * 2)
        repeat(100) { MarketTrade.applyPriceImpact(state, def, 99, buying = false) }
        assertTrue((state.marketPrices["白米"] ?: 0) >= def.basePrice / 2)
    }
}
