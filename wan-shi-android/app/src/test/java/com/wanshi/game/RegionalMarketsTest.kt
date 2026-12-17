package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4.4 产业链与区域市场价差: regional coefficients, clamped prices,
 * stock pressure, bounded arbitrage after transport, the
 * ore->steel->sword chain with craft gates, and save round-trip.
 */
class RegionalMarketsTest {

    private fun stateAt(location: String, hour: Int = 10): GameState =
        GameState(background = "柳溪镇普通人家", location = location, hour = hour, silver = 500)

    @Test
    fun coefficientsDifferByRegionAndCategory() {
        assertEquals(100, RegionalMarkets.coefficientPercent("柳溪镇", "家具"))
        assertEquals(75, RegionalMarkets.coefficientPercent("青河县", "木材"))
        assertEquals(80, RegionalMarkets.coefficientPercent("青河县", "粮食"))
        assertEquals(185, RegionalMarkets.coefficientPercent("临江府", "家具"))
        assertEquals(185, RegionalMarkets.coefficientPercent("临江府", "药品"))
        assertEquals(140, RegionalMarkets.coefficientPercent("修仙坊市", "药材"))
        assertEquals("柳溪镇", RegionalMarkets.regionOf("集市"))
        assertEquals("修仙坊市", RegionalMarkets.regionOf("静室"))
    }

    @Test
    fun regionalPriceClampsToHalfAndDoubleBase() {
        val state = stateAt("临江府")
        val desk = ItemCatalog.find("木桌")!!
        // Corrupt/huge town price cannot push the regional price past 2x.
        state.marketPrices["木桌"] = 100000
        assertEquals(desk.basePrice * 2,
            RegionalMarkets.regionalPrice(state, "临江府", desk))
        state.marketPrices["木桌"] = -50
        assertEquals(maxOf(1, desk.basePrice / 2),
            RegionalMarkets.regionalPrice(state, "青河县", desk))
    }

    @Test
    fun prefecturePaysMoreForFurnitureThanTown() {
        val state = stateAt("集市")
        val desk = ItemCatalog.find("木桌")!!
        val town = RegionalMarkets.sellPriceAt(state, "集市", desk)
        val prefecture = RegionalMarkets.sellPriceAt(state, "临江府", desk)
        assertTrue(prefecture > town)
        // County grain is cheaper to buy than town grain.
        val rice = ItemCatalog.find("白米")!!
        assertTrue(
            RegionalMarkets.buyPriceAt(state, "青河县", rice) <=
                RegionalMarkets.buyPriceAt(state, "集市", rice)
        )
    }

    @Test
    fun stockPressureLowersFloodedMarketPrice() {
        val state = stateAt("临江府")
        val desk = ItemCatalog.find("木桌")!!
        val normal = RegionalMarkets.regionalPrice(state, "临江府", desk, stockCount = 3)
        val flooded = RegionalMarkets.regionalPrice(state, "临江府", desk, stockCount = 25)
        assertTrue(flooded < normal)
        assertEquals(-40, RegionalMarkets.stockPressurePercent(25))
        assertEquals(0, RegionalMarkets.stockPressurePercent(9))
    }

    @Test
    fun arbitrageMarginIsBoundedAndTransportEatsIt() {
        val state = stateAt("集市")
        val desk = ItemCatalog.find("木桌")!!
        val margin = RegionalMarkets.unitMargin(state, "集市", "临江府", desk)
        // Sellback ratio + price clamp bound the unit margin well
        // below the item's base price; it is not free money.
        assertTrue(margin in 1 until desk.basePrice)
        // Round-trip cart fare town->county->prefecture is real money:
        // a single desk run does not cover it.
        val fare = RegionalMarkets.roundTripFare("柳溪镇", "青河县") +
            RegionalMarkets.roundTripFare("青河县", "临江府")
        assertTrue(fare > margin)
    }

    @Test
    fun countyAndPrefectureShopsTradeWithRegionalPrices() {
        val county = stateAt("青河县")
        val buy = WorldEngine.perform(county, "买白米2", seed = 3)
        assertTrue(buy.message, buy.success)
        assertEquals(2, county.inventory["白米"])
        val prefecture = stateAt("临江府")
        prefecture.inventory["木桌"] = 1
        val silverBefore = prefecture.silver
        val merchantBefore =
            prefecture.people.first { it.id == "npc_prefecture_merchant" }.wealth
        val sell = WorldEngine.perform(prefecture, "卖木桌1", seed = 3)
        assertTrue(sell.message, sell.success)
        val gained = prefecture.silver - silverBefore
        assertTrue(gained > 0)
        // Conservation: merchant wealth falls by exactly the payout.
        assertEquals(
            merchantBefore - gained,
            prefecture.people.first { it.id == "npc_prefecture_merchant" }.wealth
        )
        // Closed at night.
        val night = stateAt("临江府", hour = 22)
        night.inventory["木桌"] = 1
        assertTrue(!WorldEngine.perform(night, "卖木桌1", seed = 3).success)
        assertEquals(1, night.inventory["木桌"])
    }

    @Test
    fun steelChainNeedsCraftProficiencyAndConservesMaterials() {
        val state = stateAt("作坊")
        state.stamina = 90
        state.inventory["铁矿石"] = 6
        state.inventory["木料"] = 3
        // 生疏 cannot smelt steel; nothing is consumed.
        val refused = WorldEngine.perform(state, "制作钢锭", seed = 3)
        assertTrue(!refused.success)
        assertTrue(refused.message.contains("熟练"))
        assertEquals(6, state.inventory["铁矿石"])
        // 熟练 smelts: exactly the recipe materials become one ingot.
        state.skills[Skills.CRAFT] = 30
        val smelted = WorldEngine.perform(state, "制作钢锭", seed = 3)
        assertTrue(smelted.message, smelted.success)
        assertEquals(0, state.inventory["铁矿石"])
        assertEquals(1, state.inventory["木料"])
        assertEquals(1, state.inventory["钢锭"])
        // 铁剑 needs 精通.
        val swordRefused = WorldEngine.perform(state, "制作铁剑", seed = 3)
        assertTrue(!swordRefused.success)
        state.skills[Skills.CRAFT] = 70
        val sword = WorldEngine.perform(state, "制作铁剑", seed = 3)
        assertTrue(sword.message, sword.success)
        assertEquals(0, state.inventory["钢锭"])
        assertEquals(1, state.inventory["铁剑"])
    }

    @Test
    fun herbAndTimberChainsStillWork() {
        val clinic = stateAt("医馆")
        clinic.stamina = 90
        clinic.inventory["止血草"] = 2
        clinic.inventory["常见草药"] = 1
        assertTrue(WorldEngine.perform(clinic, "制作止血散", seed = 3).success)
        assertEquals(1, clinic.inventory["止血散"])
        val workshop = stateAt("作坊")
        workshop.stamina = 90
        workshop.inventory["木料"] = 5
        assertTrue(WorldEngine.perform(workshop, "制作木桌", seed = 3).success)
        assertEquals(1, workshop.inventory["木桌"])
        assertEquals(0, workshop.inventory["木料"])
    }

    @Test
    fun longHaulSpoilsPerishables() {
        val state = stateAt("柳溪镇", hour = 8)
        state.stamina = 100
        state.inventory["鲜鱼"] = 20
        state.inventory["木桌"] = 2
        val outcome = WorldEngine.perform(state, "去青河县", seed = 3)
        assertTrue(outcome.message, outcome.success)
        assertEquals("青河县", state.location)
        // One in ten perishables lost; furniture untouched.
        assertEquals(18, state.inventory["鲜鱼"])
        assertEquals(2, state.inventory["木桌"])
        assertTrue(outcome.message.contains("损耗"))
    }

    @Test
    fun regionalStockAndMerchantsSurviveSaveRoundTrip() {
        val state = stateAt("临江府")
        state.inventory["木桌"] = 2
        assertTrue(WorldEngine.perform(state, "卖木桌2", seed = 3).success)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(
            state.specialtyMarketStock["临江府::木桌"],
            restored.specialtyMarketStock["临江府::木桌"]
        )
        assertEquals(
            state.people.first { it.id == "npc_prefecture_merchant" }.wealth,
            restored.people.first { it.id == "npc_prefecture_merchant" }.wealth
        )
        assertEquals(state.silver, restored.silver)
    }

    @Test
    fun comparisonLinesCoverRegions() {
        val lines = RegionalMarkets.comparisonLines(stateAt("集市"))
        assertTrue(lines.any { it.contains("木桌") && it.contains("临江府") })
        assertTrue(lines.any { it.contains("修仙坊市") })
    }
}
