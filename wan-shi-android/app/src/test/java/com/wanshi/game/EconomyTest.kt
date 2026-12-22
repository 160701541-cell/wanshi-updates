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
        // 手动收租只查询不发银（旧版必FAIL：手动+1 与日结双收）。
        assertTrue(WorldEngine.perform(state, "收租").success)
        assertEquals(350, state.silver)
        Economy.settleDay(state)
        assertEquals(351, state.silver)
        assertTrue(WorldEngine.perform(state, "收租").success)
        assertEquals(351, state.silver)
        assertTrue(WorldEngine.perform(state, "加入商会").success)
        assertTrue(state.guildMember)
        assertTrue(Economy.merchantPrice(state, "白米", 0) <=
            Economy.dynamicPrice(state, "白米") * 120 / 100)
    }

    @Test fun loanSplitCannotBypassCollateralCap() {
        // 旧版必FAIL：无抵押 250+250 拆单达 500。
        val state = GameState(location = "柳溪镇", silver = 0)
        assertTrue(Economy.command(state, "钱庄借贷250").success)
        assertFalse(Economy.command(state, "钱庄借贷250").success)
        assertEquals(250, state.loanSilver)
    }

    @Test fun loanInterestRoundsUpToStatedRate() {
        // 旧版必FAIL：500 按日息0.3% 下取整息1，向上取整应为2。
        val state = GameState(location = "柳溪镇", silver = 0)
        state.loanSilver = 500
        Economy.settleDay(state)
        assertEquals(502, state.loanSilver)
        val small = GameState(location = "柳溪镇", silver = 0)
        small.loanSilver = 100
        Economy.settleDay(small)
        assertEquals(101, small.loanSilver)
    }

    @Test fun rentPaidOncePerDayNotTwice() {
        // 旧版必FAIL：房+田手动3+自动3=6/日；修后只自动3/日。
        val state = GameState(silver = 0)
        state.properties.add("房产"); state.properties.add("田产")
        Economy.settleDay(state)
        assertEquals(3, state.silver)
        assertTrue(Economy.command(state, "收租").success)
        assertEquals(3, state.silver)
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

    @Test fun hireWorkerProduceSaturatesAtMaxNotWrap() {
        // 脏档糙米MAX雇工成功后仍MAX不回绕为负,付工价不反消失。
        val saturated = GameState(silver = 100)
        saturated.inventory["糙米"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(saturated, "雇工").success)
        assertEquals(Int.MAX_VALUE, saturated.inventory["糙米"])
        assertEquals(92, saturated.silver)
        // 非田/镇地点产木料同写点饱和,正常值照增。
        val wood = GameState(silver = 100, location = "山林")
        wood.inventory["木料"] = Int.MAX_VALUE - 1
        assertTrue(WorldEngine.perform(wood, "雇工").success)
        assertEquals(Int.MAX_VALUE, wood.inventory["木料"])
        val normal = GameState(silver = 100)
        normal.inventory["糙米"] = 5
        assertTrue(WorldEngine.perform(normal, "雇工").success)
        assertEquals(8, normal.inventory["糙米"])
        assertEquals(92, normal.silver)
    }
}
