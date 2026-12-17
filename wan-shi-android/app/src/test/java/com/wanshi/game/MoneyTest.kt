package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    @Test fun secularRates() {
        assertEquals(1000L, Money.WEN_PER_GUAN)
        assertEquals(1000L, Money.WEN_PER_SILVER) // 1贯 = 1两银
        assertEquals(100L, Money.SILVER_PER_GOLD)
        assertEquals(100_000L, Money.WEN_PER_GOLD)
        assertEquals(30_000L, Money.silverToWen(30))
        assertEquals(30L, Money.wenToSilver(30_500))
    }

    @Test fun formatAutoCarry() {
        assertEquals("30银", Money.formatSilver(30))
        assertEquals("1金", Money.formatSilver(100))
        assertEquals("2金50银", Money.formatSilver(250))
        assertEquals("1金23银456文", Money.formatWen(123_456))
        assertEquals("0文", Money.formatWen(0))
        assertEquals("2贯500文", Money.formatGuan(2_500))
        assertEquals("1贯", Money.formatGuan(1_000))
    }

    @Test fun spiritStoneRates() {
        assertEquals(1_000L, Money.spiritStoneValueInLow["中品灵石"])
        assertEquals(1_000_000L, Money.spiritStoneValueInLow["上品灵石"])
        assertEquals(10_000_000_000L, Money.spiritStoneValueInLow["极品灵石"])
        // 目录银价与汇率一致：下品100银，中品1000倍；上/极品不以银直接交易
        assertEquals(100_000L, Money.SILVER_PER_LOW_SPIRIT_STONE)
        assertEquals(1000L, Money.GOLD_PER_LOW_SPIRIT_STONE)
        assertEquals(100_000, ItemCatalog.find("下品灵石")!!.basePrice)
        assertEquals(100_000_000, ItemCatalog.find("中品灵石")!!.basePrice)
        assertTrue(!ItemCatalog.find("上品灵石")!!.tradable)
        assertTrue(!ItemCatalog.find("极品灵石")!!.tradable)
    }

    @Test fun spiritStoneFormatAndExchange() {
        assertEquals("1中品灵石 500下品灵石",
            Money.formatSpiritStones(mapOf("下品灵石" to 1500)))
        assertEquals("无灵石", Money.formatSpiritStones(emptyMap()))
        val up = Money.exchangeSpiritStone("下品灵石", 2500, upward = true)!!
        assertEquals(Triple(2000, "中品灵石", 2), up)
        val down = Money.exchangeSpiritStone("上品灵石", 1, upward = false)!!
        assertEquals(Triple(1, "中品灵石", 1000), down)
        val top = Money.exchangeSpiritStone("上品灵石", 10_000, upward = true)!!
        assertEquals(Triple(10_000, "极品灵石", 1), top)
        assertNull(Money.exchangeSpiritStone("下品灵石", 999, upward = true))
        assertNull(Money.exchangeSpiritStone("极品灵石", 1, upward = true))
        assertNull(Money.exchangeSpiritStone("下品灵石", 1, upward = false))
    }

    @Test fun spiritStoneEfficacyTiers() {
        assertTrue(Money.spiritStonePurity.getValue("极品灵石") > Money.spiritStonePurity.getValue("下品灵石"))
        assertTrue(Money.canUseFor(mapOf("下品灵石" to 99999), "日常修炼"))
        assertTrue(!Money.canUseFor(mapOf("下品灵石" to 99999), "突破辅助")) // 低阶不可替代
        assertTrue(Money.canUseFor(mapOf("中品灵石" to 1), "突破辅助"))
        assertTrue(!Money.canUseFor(mapOf("中品灵石" to 9999), "大阵阵眼"))
        assertTrue(Money.canUseFor(mapOf("极品灵石" to 1), "渡劫保命"))
    }

    @Test fun oldSaveSilverCompatible() {
        val state = GameState()
        state.silver = 250
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(250, restored.silver)
        assertEquals("2金50银", Money.formatSilver(restored.silver))
    }
}
