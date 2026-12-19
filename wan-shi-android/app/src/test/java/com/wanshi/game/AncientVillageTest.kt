package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 常平仓/租佃/水利守恒与隐患阈值边界（1351 三审计施工）。 */
class AncientVillageTest {

    private fun state(month: Int = 6): GameState =
        GameState(background = "农户", location = "青河村", month = month)

    @Test
    fun reliefDeductsGranaryStock() {
        val s = state(); s.hazardFamine = 80
        val before = s.marketStock["白米"] ?: 0
        val day = AncientVillage.settleGranaryDay(s, 200, 500)
        assertEquals(500L, day.jinMoved)
        assertEquals(4876L, AncientVillage.load(s).granaryStockJin)
        assertEquals(before + 50, s.marketStock["白米"])
    }

    @Test
    fun emptyGranaryReliefAndNoMagicPriceCap() {
        val s = state()
        AncientVillage.store(s, AncientVillage.State(granaryStockJin = 0))
        s.hazardFamine = 80
        val day = AncientVillage.settleGranaryDay(s, 300, 500)
        assertEquals(0L, day.jinMoved)
        assertTrue(day.note.contains("无粮可放"))
        assertFalse(AncientVillage.canSuppressPrice(s))
        s.factionStanding["官府"] = 10
        s.marketStock["白米"] = 10
        // 110 供需 + 40 隐患 = 150，仓空不得魔法压到 140。
        assertEquals(150, Economy.supplyDemandPercent(s, "白米"))
        AncientVillage.store(s, AncientVillage.State())
        assertEquals(140, Economy.supplyDemandPercent(s, "白米"))
    }

    @Test
    fun sellHighBuyLowConservesSilverAndMarket() {
        val s = state()
        // preland-1443：按10斤整份结算余斤留仓（403->400、268->260），
        // 籴粜须跨日（同日防重结键拦截，见 settlementKeysPreventDoubleCounting）。
        val sell = AncientVillage.settleGranaryDay(s, 150, 500)
        assertEquals(400L, sell.jinMoved)
        assertEquals(9L, sell.silverDelta)
        assertEquals(4976L, AncientVillage.load(s).granaryStockJin)
        s.day += 1
        s.marketStock["白米"] = 1000
        val buy = AncientVillage.settleGranaryDay(s, 80, 500)
        assertEquals(260L, buy.jinMoved)
        assertEquals(-4L, buy.silverDelta)
        assertEquals(5236L, AncientVillage.load(s).granaryStockJin)
        assertEquals(974, s.marketStock["白米"])
    }

    @Test
    fun summerSpoilageDeductsStock() {
        val s = state(month = 7)
        assertEquals(43L, AncientVillage.monthlySpoilage(s))
        assertEquals(5333L, AncientVillage.load(s).granaryStockJin)
    }

    @Test
    fun shareRentFollowsMuAndHarvest() {
        val s = state()
        val r = AncientVillage.settleTenancySeason(
            s, mu = 10, grade = 1, AncientVillage.RentMode.SHARE,
            harvestPermille = 1000, tenantSilver = 100)
        assertEquals(2000L, r.harvestJin)
        assertEquals(1000L, r.landlordJin)
        assertEquals(1000L, r.tenantJin)
        assertEquals(20L, r.dueSilver)
        assertEquals(20L, r.paidSilver)
        assertEquals(0L, r.arrearsSilver)
    }

    @Test
    fun fixedRentDisasterHalvedAndZeroHarvestWaived() {
        val s = state()
        val disaster = AncientVillage.settleTenancySeason(
            s, 10, 1, AncientVillage.RentMode.FIXED, 400, 0)
        assertEquals(800L, disaster.harvestJin)
        assertEquals(400L, disaster.landlordJin)
        assertEquals(8L, disaster.arrearsSilver)
        s.month += 3 // 跨季再结（同季防重结）
        val zero = AncientVillage.settleTenancySeason(
            s, 10, 1, AncientVillage.RentMode.FIXED, 0, 0)
        assertEquals(0L, zero.landlordJin)
        assertTrue(zero.reliefFlag)
    }

    @Test
    fun arrearsStagesAreThresholdNotRandom() {
        val s = state()
        AncientVillage.store(
            s, AncientVillage.State(tenantArrearsSilver = 60))
        val r = AncientVillage.settleTenancySeason(
            s, 10, 1, AncientVillage.RentMode.FIXED, 1000, 0)
        assertEquals(76L, r.arrearsSilver)
        assertEquals("逼租扣押", r.stage)
        AncientVillage.store(
            s, AncientVillage.State(tenantArrearsSilver = 120))
        val capped = AncientVillage.settleTenancySeason(
            s, 10, 1, AncientVillage.RentMode.FIXED, 1000, 0)
        assertEquals(128L, capped.arrearsSilver) // 封顶 2 年租
        assertEquals("退佃诉讼", capped.stage)
    }

    @Test
    fun waterAllocationConservesInflow() {
        val s = state() // 默认淤塞 200‰
        val a = AncientVillage.allocateWater(s, 1000, listOf(30, 10), 2000)
        assertEquals(listOf(600L, 200L), a.received)
        assertEquals(200L, a.loss)
        assertEquals(1000L, a.received.sum() + a.loss)
        assertTrue(a.shortage)
        val dry = AncientVillage.allocateWater(s, 0, listOf(30, 10), 2000)
        assertEquals(listOf(0L, 0L), dry.received)
        assertEquals(0L, dry.loss)
    }

    @Test
    fun irrigationYieldCappedAndFloodCuts() {
        assertEquals(1500, AncientVillage.yieldMultiplierPermille(900, 0))
        assertEquals(650, AncientVillage.yieldMultiplierPermille(100, 0))
        assertEquals(100, AncientVillage.yieldMultiplierPermille(100, 10))
        assertTrue(AncientVillage.yieldMultiplierPermille(2000, 0) <= 1600)
    }

    @Test
    fun maintenanceAndPondNeverNegative() {
        val s = state()
        AncientVillage.store(
            s, AncientVillage.State(canalSiltPermille = 450))
        val note = AncientVillage.settleMaintenance(s, 100, 0)
        assertTrue(note.contains("须清淤"))
        assertEquals(550, AncientVillage.load(s).canalSiltPermille)
        s.year += 1 // 跨年再结（同年防重结）
        AncientVillage.settleMaintenance(s, 100, 50)
        assertEquals(50, AncientVillage.load(s).canalSiltPermille)
        assertEquals(10000L, AncientVillage.drawPond(s, 15000))
        assertEquals(0L, AncientVillage.drawPond(s, 100))
    }

    @Test
    fun saveRoundTripAndLegacyDefault() {
        val s = state()
        AncientVillage.store(s, AncientVillage.State(
            granaryStockJin = 1234, tenantArrearsSilver = 33,
            canalSiltPermille = 321))
        val restored = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(1234L, AncientVillage.load(restored).granaryStockJin)
        assertEquals(33L, AncientVillage.load(restored).tenantArrearsSilver)
        assertEquals(321, AncientVillage.load(restored).canalSiltPermille)
        // 老档无字段/损坏串：默认底仓，不崩、不负、不超容。
        assertEquals(5376L, AncientVillage.decode("").granaryStockJin)
        assertEquals(5376L, AncientVillage.decode("坏,档").granaryStockJin)
        val clamped = AncientVillage.decode("999999,-5,13440,0,9999,99999,20000")
        assertEquals(13440L, clamped.granaryStockJin)
        assertEquals(0L, clamped.granarySilver)
        assertEquals(1000, clamped.canalSiltPermille)
        assertEquals(20000L, clamped.pondStorage)
    }

    @Test
    fun settlementKeysPreventDoubleCounting() {
        // 常平仓同日双调：第二次零变动（防 perform/settleNewDay 双记）。
        val s = state(); s.hazardFamine = 80
        val first = AncientVillage.settleGranaryDay(s, 200, 500)
        assertEquals(500L, first.jinMoved)
        val stockAfter = AncientVillage.load(s).granaryStockJin
        val marketAfter = s.marketStock["白米"]
        val second = AncientVillage.settleGranaryDay(s, 200, 500)
        assertEquals(0L, second.jinMoved)
        assertEquals(0L, second.silverDelta)
        assertEquals(stockAfter, AncientVillage.load(s).granaryStockJin)
        assertEquals(marketAfter, s.marketStock["白米"])
        // 月仓耗同月双调只扣一次。
        val s2 = state(month = 7)
        assertEquals(43L, AncientVillage.monthlySpoilage(s2))
        assertEquals(0L, AncientVillage.monthlySpoilage(s2))
        assertEquals(5333L, AncientVillage.load(s2).granaryStockJin)
        // 租佃同季双调：欠租不翻倍。
        val s3 = state()
        val r1 = AncientVillage.settleTenancySeason(
            s3, 10, 1, AncientVillage.RentMode.FIXED, 1000, 0)
        assertEquals(16L, r1.arrearsSilver)
        val r2 = AncientVillage.settleTenancySeason(
            s3, 10, 1, AncientVillage.RentMode.FIXED, 1000, 0)
        assertEquals(0L, r2.dueSilver)
        assertEquals(16L, r2.arrearsSilver)
        // 水利维护同年双调：淤塞不连涨。
        val s4 = state()
        AncientVillage.store(s4, AncientVillage.State(canalSiltPermille = 450))
        AncientVillage.settleMaintenance(s4, 100, 0)
        assertEquals(550, AncientVillage.load(s4).canalSiltPermille)
        AncientVillage.settleMaintenance(s4, 100, 0)
        assertEquals(550, AncientVillage.load(s4).canalSiltPermille)
        // 老档7字段串：防重结键默认-1，仓粮照常解码。
        val legacy = AncientVillage.decode("5376,134,13440,0,200,10000,20000")
        assertEquals(5376L, legacy.granaryStockJin)
        assertEquals(-1L, legacy.granaryDay)
    }

    @Test
    fun fixedRentNeverExceedsHarvest() {
        // 10亩中田年景100‰：收200斤，定额减半400斤须钳到200，欠租4两非8两。
        val s = state()
        val r = AncientVillage.settleTenancySeason(
            s, 10, 1, AncientVillage.RentMode.FIXED, 100, 0)
        assertEquals(200L, r.harvestJin)
        assertEquals(200L, r.landlordJin)
        assertEquals(0L, r.tenantJin)
        assertEquals(4L, r.dueSilver)
        assertEquals(4L, r.arrearsSilver)
    }
}
