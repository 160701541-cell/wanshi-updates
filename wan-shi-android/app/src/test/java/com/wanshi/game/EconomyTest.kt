package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.16 市场经济深化。 */
class EconomyTest {
    @Test fun supplyDemandPricingBounded() {
        val scarce = GameState(month = 12)
        scarce.marketStock["白米"] = 1
        scarce.hazardFamine = 80
        val abundant = GameState(month = 5)
        abundant.marketStock["白米"] = 50
        assertTrue(Economy.dynamicPrice(scarce, "白米") >
            Economy.dynamicPrice(abundant, "白米"))
        val base = ItemCatalog.all.first { it.name == "白米" }.basePrice
        assertTrue(Economy.dynamicPrice(scarce, "白米") <= base * 3)
        assertTrue(Economy.dynamicPrice(abundant, "白米") >= base / 2)
    }

    @Test fun eventShockRaisesPriceIndex() {
        val calm = GameState(month = 5, townSecurity = 80)
        val war = GameState(month = 12, townSecurity = 20)
        war.hazardFamine = 90
        war.warUntilDay = Relationships.absoluteDay(war) + 30
        war.marketStock["白米"] = 1
        assertTrue(Economy.priceIndex(war) > Economy.priceIndex(calm))
    }

    @Test fun loanInterestAndRepayConservation() {
        val state = GameState(location = "柳溪镇", silver = 100)
        val borrowed = WorldEngine.perform(state, "钱庄借贷100")
        assertTrue(borrowed.success)
        assertEquals(200, state.silver)
        assertEquals(100, state.loanSilver)
        Economy.settleDay(state)
        assertTrue(state.loanSilver > 100)
        val silverBefore = state.silver
        val loanBefore = state.loanSilver
        assertTrue(WorldEngine.perform(state, "还贷").success)
        assertEquals(0, state.loanSilver)
        assertEquals(silverBefore - loanBefore, state.silver)
    }

    @Test fun loanLimitAndCollateralGate() {
        val state = GameState(location = "柳溪镇", silver = 0)
        assertFalse(WorldEngine.perform(state, "钱庄借贷400").success)
        assertEquals(0, state.loanSilver)
        state.properties.add("田产")
        assertTrue(WorldEngine.perform(state, "钱庄借贷400").success)
        assertFalse(WorldEngine.perform(state, "钱庄借贷200").success)
    }

    @Test fun propertyRentAndGuild() {
        val state = GameState(silver = 500)
        assertTrue(WorldEngine.perform(state, "买田").success)
        assertEquals(350, state.silver)
        assertTrue(WorldEngine.perform(state, "收租").success)
        assertEquals(351, state.silver)
        assertFalse(WorldEngine.perform(state, "收租").success)
        assertTrue(WorldEngine.perform(state, "加入商会").success)
        assertTrue(state.guildMember)
        assertTrue(Economy.merchantPrice(state, "白米", 0) <=
            Economy.dynamicPrice(state, "白米") * 120 / 100)
    }

    @Test fun hireWorkerAndSmuggleRisk() {
        val state = GameState(silver = 100, townSecurity = 0)
        assertTrue(WorldEngine.perform(state, "雇工").success)
        assertEquals(92, state.silver)
        assertTrue((state.inventory["糙米"] ?: 0) >= 3)
        state.inventory["食盐"] = 5
        val silverBefore = state.silver
        val outcome = WorldEngine.perform(state, "走私")
        assertEquals(0, state.inventory["食盐"] ?: 0)
        assertTrue(outcome.success || state.silver < silverBefore ||
            outcome.message.contains("查获"))
    }

    @Test fun bankruptcySeizesProperty() {
        val state = GameState(silver = 0)
        state.properties.add("房产")
        state.loanSilver = Economy.LOAN_LIMIT * 2
        val entries = Economy.settleDay(state)
        assertTrue(entries.any { it.contains("破产清算") })
        assertTrue(state.properties.isEmpty())
        assertEquals(0, state.loanSilver)
    }

    @Test fun tradeRouteProfitAccountsTransport() {
        val state = GameState()
        val near = Economy.tradeRouteProfit(state, "白米", 5, 10, 50)
        val far = Economy.tradeRouteProfit(state, "白米", 5, 10, 1000)
        assertTrue(near > far)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.loanSilver = 123
        state.properties.add("田产")
        state.guildMember = true
        state.priceIndexHistory.addAll(listOf(100, 105))
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(123, restored.loanSilver)
        assertEquals(listOf("田产"), restored.properties)
        assertTrue(restored.guildMember)
        assertEquals(listOf(100, 105), restored.priceIndexHistory)
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("loanSilver", "loanDay", "properties", "rentUntilDay",
            "rentCollectDay", "guildMember", "hireDay", "priceIndexHistory")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals(0, old.loanSilver)
        assertTrue(old.properties.isEmpty())
        assertFalse(old.guildMember)
    }
}
