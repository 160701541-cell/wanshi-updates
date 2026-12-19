package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 步6 econ 独立测（land-1511/econ6-rebase）：自 preland-1443/econ
 * EconConservationTest 抽 c1/c5/c6/c11 四测，剥离步6时点不存在的
 * 依赖——c8 AncientVillage（步14）、c9 Money.lowStone 牌价
 * （econ 整包件、步6不落）、c10 打工日上限（econ C10、步6不落）
 * 均不入本文件，否则整文件编译红、C6 无新测证据整步停。
 * c6 另加目录 tradable 直断言：tradeRejection 在无店/店主不在时
 * 也返回非空，只断非空会假绿（拒绝原因可能不是 tradable）。
 */
class EconStep6Test {

    @Test fun c1RefineProportionalToExchange() {
        for (grade in Money.spiritStoneGrades) {
            assertEquals(15L * Money.spiritStoneValueInLow.getValue(grade),
                Cultivation.CONSUMABLES.getValue(grade).toLong())
        }
    }

    @Test fun c5CrossPriceAtLeastEquivalentAndSilverBarterRejected() {
        // HEAD 商会 markup 最低 4（成交=表价）；断言取更严的表价*2/4 >= 当量
        for ((name, tablePrice, _) in Resources.CROSS_GOODS) {
            val eq = Money.spiritStoneValueInLow[name] ?: continue
            assertTrue("$name 跨界价低于当量", tablePrice.toLong() * 2 / 4 >= eq)
        }
        // 玄铁是银价材料，不可抵价：100 玄铁换上品必失败且不扣
        val s = GameState(location = "修仙坊市")
        s.realmBreakthroughs = 3
        s.inventory["玄铁"] = 100
        for (seed in 1..30) {
            assertTrue(!Resources.command(s, "跨界购买上品灵石", seed).success)
        }
        assertEquals(100, s.inventory["玄铁"] ?: 0)
        assertEquals(0, s.inventory["上品灵石"] ?: 0)
    }

    @Test fun c6NonTradableStonesCannotSell() {
        for (grade in listOf("上品灵石", "极品灵石")) {
            // 目录层直断言，防 tradeRejection 因无店/歇业假绿
            assertFalse("$grade 必须 tradable=false",
                ItemCatalog.find(grade)?.tradable ?: true)
            val s = GameState(location = "修仙坊市", hour = 10, silver = 0)
            s.inventory[grade] = 1
            assertNotNull(ActionRules.tradeRejection(s, false, grade, 1))
            assertNotNull(ActionRules.tradeRejection(s, true, grade, 1))
            assertEquals(0, s.silver)
            assertEquals(1, s.inventory[grade] ?: 0)
        }
        // 对照：下/中品可交易，门禁不是全关
        for (grade in listOf("下品灵石", "中品灵石")) {
            assertTrue("$grade 必须 tradable=true",
                ItemCatalog.find(grade)?.tradable ?: false)
        }
    }

    @Test fun c11MidStoneSplitSellNoArbitrage() {
        // 买中品 1000万，拆 100 下品按 60% 回收 = 600万，倍率 0.6
        val buy = Money.spiritStoneSilverPrice("中品灵石")
        val sellBack = Money.spiritStoneValueInLow.getValue("中品灵石") *
            Money.SILVER_PER_LOW_SPIRIT_STONE * 60 / 100
        assertTrue(sellBack < buy)
        assertEquals(buy * 60 / 100, sellBack)
    }

    @Test fun c6BlackMarketCannotFenceNonTradable() {
        // 黑市销赃取首件库存：只有上品灵石时不得被卖掉。
        // 种子无关断言：黑吃黑分支只扣银、销赃分支须无可销拒绝，
        // 两路都不得动上品灵石库存。
        for (seed in 1..30) {
            val s = GameState(silver = 1000)
            s.inventory.clear()
            s.inventory["上品灵石"] = 1
            Consequences.blackMarket(s, "黑市销赃", seed)
            assertEquals("seed=$seed 上品灵石被黑市卖掉",
                1, s.inventory["上品灵石"] ?: 0)
        }
    }
}
