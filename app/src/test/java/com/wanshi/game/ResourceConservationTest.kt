package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 资源全类守恒：灵石/矿石/灵草/木材/粮食/水源，NPC 与玩家同规则。 */
class ResourceConservationTest {

    private fun setMine(state: GameState, id: String, reserve: Int, controller: String) {
        Resources.ensure(state)
        state.mineStates.replaceAll {
            if (it.startsWith("$id|")) "$id|$reserve|$controller|1" else it
        }
    }

    private fun mine(state: GameState, id: String) =
        Resources.mines(state).first { it.def.id == id }

    private fun nextDay(state: GameState) {
        state.day++
        if (state.day > 30) { state.day = 1; state.month++ }
        if (state.month > 12) { state.month = 1; state.year++ }
    }

    @Test fun playerMineDailyOutputCreditedAndConserved() {
        val state = GameState(location = "山林")
        setMine(state, "iron_liuxi", 900, "玩家势力") // yieldPerDay=3
        Resources.settleDay(state) // 首日初始化
        nextDay(state); Resources.settleDay(state)
        assertEquals(897, mine(state, "iron_liuxi").reserve)
        assertEquals(3, state.inventory["铁矿石"] ?: 0)
    }

    @Test fun npcMineDailyOutputGoesToMarketAndFullMarketLeavesReserve() {
        val state = GameState(location = "山林")
        setMine(state, "iron_liuxi", 900, "青河县衙")
        state.marketStock["铁矿石"] = 0
        Resources.settleDay(state)
        nextDay(state); Resources.settleDay(state)
        assertEquals(897, mine(state, "iron_liuxi").reserve)
        assertEquals(3, state.marketStock["铁矿石"] ?: 0)
        // 库存满：产出留在储量，不烧掉
        state.marketStock["铁矿石"] = Resources.MARKET_STOCK_CAP
        nextDay(state); Resources.settleDay(state)
        assertEquals(897, mine(state, "iron_liuxi").reserve)
        assertEquals(Resources.MARKET_STOCK_CAP, state.marketStock["铁矿石"] ?: 0)
    }

    @Test fun multiDaySettleCatchesUpOnceNoDoubleCredit() {
        val state = GameState(location = "山林")
        setMine(state, "iron_liuxi", 900, "玩家势力")
        Resources.settleDay(state)
        repeat(5) { nextDay(state) }
        Resources.settleDay(state) // 一次补结 5 日
        assertEquals(15, state.inventory["铁矿石"] ?: 0)
        assertEquals(885, mine(state, "iron_liuxi").reserve)
        Resources.settleDay(state) // 同日重复调用不双倍入账
        assertEquals(15, state.inventory["铁矿石"] ?: 0)
    }

    @Test fun manualMiningTaxGoesToMarketConserved() {
        val state = GameState(location = "山林", stamina = 100)
        setMine(state, "iron_liuxi", 900, "青河县衙")
        state.marketStock["铁矿石"] = 0
        val out = Resources.command(state, "开采矿脉", 7)
        assertTrue(out.message, out.success)
        val gained = (state.inventory["铁矿石"] ?: 0) + (state.marketStock["铁矿石"] ?: 0)
        assertEquals(900 - mine(state, "iron_liuxi").reserve, gained)
        assertTrue("矿税应入市", (state.marketStock["铁矿石"] ?: 0) >= 1)
    }

    @Test fun spiritStoneBonusFollowsMoneyRateNeverMints() {
        // preland-1443：Money 实查中品=1000下品（非×100），折算动态读
        // Money；储量260<折算成本时中品不产出，禁止采100换中品套利。
        assertEquals(
            Money.spiritStoneValueInLow.getValue("中品灵石").toInt(),
            Resources.MID_SPIRIT_STONE_RESERVE_COST)
        for (seed in 1..200) {
            val state = GameState(location = "修仙坊市", stamina = 100)
            setMine(state, "spirit_fair", 260, "玩家势力")
            val out = Resources.command(state, "开采矿脉", seed)
            assertTrue(out.message, out.success)
            val low = state.inventory["下品灵石"] ?: 0
            val mid = state.inventory["中品灵石"] ?: 0
            // 守恒：储量减少 = 下品 + 中品×Money折算
            assertEquals(260 - mine(state, "spirit_fair").reserve,
                low + mid * Resources.MID_SPIRIT_STONE_RESERVE_COST)
            if (260 < Resources.MID_SPIRIT_STONE_RESERVE_COST) {
                assertEquals("储量不足折算成本不得产中品", 0, mid)
            }
        }
    }

    @Test fun negativeReserveFromCorruptSaveClamped() {
        val state = GameState()
        setMine(state, "iron_liuxi", -50, "青河县衙")
        assertEquals(0, mine(state, "iron_liuxi").reserve)
        assertTrue(mine(state, "iron_liuxi").exhausted)
    }

    @Test fun npcHarvestsMaturePlantSameGuardianRule() {
        val state = GameState(location = "山林")
        Resources.ensure(state)
        // 守护兽在场：NPC 不得采（与玩家同规则）
        state.plantStates.replaceAll {
            if (it.startsWith("lingzhi|")) "lingzhi|100|1|0" else it
        }
        state.marketStock["灵芝"] = 0
        Resources.settleDay(state)
        repeat(10) { nextDay(state); Resources.settleDay(state) }
        assertEquals(0, state.marketStock["灵芝"] ?: 0)
        // 守护兽已除：采药人终会采走入市，植株留根
        state.plantStates.replaceAll {
            if (it.startsWith("lingzhi|")) "lingzhi|100|0|0" else it
        }
        var harvested = false
        repeat(90) {
            nextDay(state); Resources.settleDay(state)
            if ((state.marketStock["灵芝"] ?: 0) > 0) harvested = true
        }
        assertTrue("NPC 应采走成熟灵芝入市", harvested)
    }

    @Test fun crossWorldBarterOverpayRefundedAsChange() {
        val state = GameState(location = "修仙坊市")
        state.realmBreakthroughs = 3
        state.inventory["下品灵石"] = 0
        state.inventory["玄铁"] = 7 // 7×450=3150，上品价 3000，找零 150
        var bought = false
        for (seed in 1..30) {
            val out = Resources.command(state, "跨界购买上品灵石", seed)
            if (out.success) { bought = true; break }
        }
        assertTrue(bought)
        assertEquals(1, state.inventory["上品灵石"] ?: 0)
        assertEquals(0, state.inventory["玄铁"] ?: 0)
        assertEquals(150, state.inventory["下品灵石"] ?: 0)
    }

    @Test fun npcDailySupplyDrawsSiteStockAndRespectsMarketCap() {
        val state = GameState(month = 9, day = 1, location = "柳溪镇")
        // 产能点全枯竭：NPC 日产不得凭空入市（粮食/木材/灵草/水源）
        listOf("grain" to "镇外田地", "herb" to "镇外田地", "wood" to "山林",
            "fish" to "溪边", "hunt" to "山林", "water" to "溪边").forEach { (k, loc) ->
            state.siteStock[SiteCapacity.key(k, loc)] = 0
        }
        state.siteStockDay = Seasons.absoluteDay(state.year, state.month, state.day)
        val before = listOf("白米", "木料", "常见草药", "清水")
            .associateWith { state.marketStock[it] ?: 0 }
        WorldEngine.advanceMinutes(state, 24 * 60)
        before.forEach { (item, amount) ->
            assertTrue("$item 枯竭源头不应增产",
                (state.marketStock[item] ?: 0) <= amount)
        }
        // 集市满仓不超上限
        val full = GameState(month = 9, day = 1, location = "柳溪镇")
        full.marketStock["白米"] = Resources.MARKET_STOCK_CAP
        WorldEngine.advanceMinutes(full, 24 * 60)
        assertTrue((full.marketStock["白米"] ?: 0) <= Resources.MARKET_STOCK_CAP)
    }

    @Test fun playerWaterDrawSamePoolAsNpc() {
        val state = GameState(location = "溪边", stamina = 100)
        state.siteStock[SiteCapacity.key("water", "溪边")] = 2
        state.siteStockDay = Seasons.absoluteDay(state.year, state.month, state.day)
        val out = WorldEngine.perform(state, "打水", 1)
        assertTrue(out.message, out.success)
        assertEquals(2, state.inventory["清水"] ?: 0)
        assertEquals(0, SiteCapacity.stock(state, "water", "溪边"))
        state.stamina = 100
        val dry = WorldEngine.perform(state, "打水", 2)
        assertTrue(!dry.success)
        assertEquals(2, state.inventory["清水"] ?: 0)
    }

    @Test fun mineSiteDoesNotRegenerateOre() {
        val state = GameState(month = 3, day = 1, location = "山林")
        SiteCapacity.harvest(state, "mine", "山林", 16)
        state.day = 28
        assertEquals(0, SiteCapacity.stock(state, "mine", "山林"))
        // 粮田/水源可再生且不超上限
        SiteCapacity.harvest(state, "water", "溪边", 24)
        state.month = 4
        val water = SiteCapacity.stock(state, "water", "溪边")
        assertTrue(water in 1..SiteCapacity.maxOf("water"))
    }
}
