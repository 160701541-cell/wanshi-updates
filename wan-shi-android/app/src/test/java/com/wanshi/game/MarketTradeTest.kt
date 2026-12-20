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

    // economy-0044 双边记账：摆摊买家付 gross、税入店主，全账守恒。
    @Test fun stallSellBilateralConservation() {
        val state = GameState(location = "集市", hour = 10, silver = 100)
        state.inventory["白米"] = 20
        state.marketStock["白米"] = 5
        val moneyBefore = state.silver + state.people.sumOf { it.wealth }
        val goodsBefore = (state.inventory["白米"] ?: 0) + (state.marketStock["白米"] ?: 0)
        assertTrue(MarketTrade.stallSell(state, "白米", 20).success)
        assertEquals(moneyBefore, state.silver + state.people.sumOf { it.wealth })
        assertEquals(goodsBefore,
            (state.inventory["白米"] ?: 0) + (state.marketStock["白米"] ?: 0))
    }

    @Test fun stallRejectsBrokeBuyerWithoutMutation() {
        val state = GameState(location = "集市", hour = 10, silver = 50)
        state.inventory["白米"] = 5
        state.people.forEach { if (it.occupation.contains("商贩")) it.wealth = 0 }
        assertFalse(MarketTrade.stallSell(state, "白米", 5).success)
        assertEquals(50, state.silver)
        assertEquals(5, state.inventory["白米"])
    }

    @Test fun orderPayerConservationAndBrokePoolRejects() {
        val state = GameState(location = "集市", hour = 10, silver = 0)
        val order = MarketTrade.dailyOrder(state)!!
        state.inventory[order.item] = order.quantity
        val moneyBefore = state.silver + state.people.sumOf { it.wealth }
        assertTrue(MarketTrade.fulfillOrder(state).success)
        assertEquals(moneyBefore, state.silver + state.people.sumOf { it.wealth })
        // 全商贩池现钱归零：拒单不扣货不发银。
        val broke = GameState(location = "集市", hour = 10, silver = 0)
        val order2 = MarketTrade.dailyOrder(broke)!!
        broke.inventory[order2.item] = order2.quantity
        broke.people.forEach { if (it.occupation.contains("商贩")) it.wealth = 0 }
        assertFalse(MarketTrade.fulfillOrder(broke).success)
        assertEquals(0, broke.silver)
        assertEquals(order2.quantity, broke.inventory[order2.item])
    }

    // economy-0044：主买卖接价格冲击，买抬卖压且钳制 [base/2, base*2]。
    @Test fun settleTradePriceImpactBounded() {
        val state = GameState(location = "集市", hour = 10, silver = 100000)
        state.marketStock["木桌"] = 99
        val def = ItemCatalog.find("木桌")!!
        val before = state.marketPrices["木桌"] ?: def.basePrice
        assertTrue(ActionRules.settleTrade(state, true, "木桌", 50).success)
        val afterBuy = state.marketPrices["木桌"] ?: def.basePrice
        assertTrue(afterBuy > before)
        assertTrue(afterBuy <= def.basePrice * 2)
        assertTrue(ActionRules.settleTrade(state, false, "木桌", 50).success)
        val afterSell = state.marketPrices["木桌"] ?: def.basePrice
        assertTrue(afterSell < afterBuy)
        assertTrue(afterSell >= def.basePrice / 2)
    }
}
