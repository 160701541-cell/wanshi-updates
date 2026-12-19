package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA 引擎细分测试矩阵：每系统边界 / 极端 / 守恒 / 存档往返。
 * 覆盖：货币、寿元境界、存档损坏、时钟、体力气血、交易守恒、
 * NPC 关系边界、危害阈值、物品目录完整性。
 */
class QaMatrixTest {

    // ---- 货币 ----
    @Test
    fun moneyConversionBoundaries() {
        assertEquals(1000L, Money.silverToWen(1))
        assertEquals(1L, Money.wenToSilver(1000))
        assertEquals(0L, Money.wenToSilver(999))
        assertEquals(1L, Money.silverToGold(100))
        assertEquals(0L, Money.silverToGold(99))
        // 极端值不溢出崩溃
        Money.formatSilver(0)
        Money.formatSilver(Int.MAX_VALUE)
        Money.formatWen(Long.MAX_VALUE / 2)
        assertTrue(Money.lowSpiritStoneSilverPrice(100) > 0)
        assertTrue(Money.lowSpiritStoneSilverPrice(1) > 0)
        assertTrue(Money.lowSpiritStoneSilverPrice(100000) > 0)
    }

    @Test
    fun spiritStoneExchangeConservation() {
        // 100下品=1中品（×100 阶梯），守恒
        val up = Money.exchangeSpiritStone("下品灵石", 100, upward = true)
        assertNotNull(up)
        val down = Money.exchangeSpiritStone("中品灵石", 1, upward = false)
        assertNotNull(down)
        // 不足兑换量必须拒绝或守恒，不得凭空生成
        val bad = Money.exchangeSpiritStone("下品灵石", 1, upward = true)
        if (bad != null) {
            assertTrue("exchange must conserve: $bad", bad.first <= 1)
        }
        // 负数/零不得生成灵石
        val neg = Money.exchangeSpiritStone("下品灵石", -1000, upward = true)
        assertTrue("negative exchange: $neg", neg == null || neg.first <= 0)
        assertEquals(100L, Money.spiritStoneTotalInLow(mapOf("中品灵石" to 1)))
        assertEquals(0L, Money.spiritStoneTotalInLow(emptyMap()))
    }

    // ---- 寿元/境界 ----
    @Test
    fun lifespanRealmBoundaries() {
        assertNotNull(Lifespan.realmOf(0))
        assertNotNull(Lifespan.realmOf(-100))
        assertNotNull(Lifespan.realmOf(Int.MAX_VALUE))
        val state = GameState()
        assertTrue(Lifespan.lifespanYears(state) in 50..100000)
        // 气血归零必死
        state.health = 0
        assertNotNull(Lifespan.checkDeath(state))
        assertTrue(state.dead)
    }

    // ---- 存档损坏/极端 ----
    @Test
    fun saveDecodeCorruptedInputsNeverCrash() {
        val corrupted = listOf(
            emptyMap(),
            mapOf("silver" to "abc"),
            mapOf("silver" to "-999999", "health" to "-50", "age" to "-1"),
            mapOf("silver" to "2147483647", "health" to "2147483647"),
            mapOf("inventory" to "garbage;;;", "journal" to "x".repeat(100000)),
            mapOf("schemaVersion" to "999"),
            mapOf("schemaVersion" to "abc", "name" to ""),
            mapOf("month" to "13", "day" to "99", "hour" to "99", "minute" to "99")
        )
        corrupted.forEachIndexed { i, raw ->
            val result = SaveCodec.decode(raw)
            assertNotNull("corrupted[$i]", result.state)
            // 解码后状态必须可继续游玩一步不崩
            WorldEngine.perform(result.state, "休息", seed = i)
        }
    }

    @Test
    fun saveRoundTripAfterFuzz() {
        val state = GameState()
        QaHarness.fuzz(seed = 555, steps = 2000, state = state)
        val vs = QaHarness.saveRoundTripViolations(state)
        assertTrue("roundTrip: $vs", vs.isEmpty())
    }

    // ---- 体力气血闭环边界 ----
    @Test
    fun vitalityBoundaries() {
        // 体力0进游戏必须晕倒结算
        val s1 = GameState()
        s1.stamina = 0
        val entry = WorldEngine.entrySettlement(s1)
        assertNotNull("stamina0 entry must settle", entry)
        assertTrue("after faint stamina>0 or dead", s1.stamina > 0 || s1.dead)
        // 气血1+饥饿极端：行动不得停在不死不活
        val s2 = GameState()
        s2.health = 1
        s2.hunger = 100
        s2.stamina = 0
        repeat(50) { i ->
            WorldEngine.perform(s2, "砍柴", seed = i)
            if (s2.dead) return@repeat
        }
        assertTrue("must die or recover: health=${s2.health} dead=${s2.dead}",
            s2.dead || s2.health > 1 || s2.stamina > 0)
    }

    // ---- 交易守恒 ----
    @Test
    fun tradeConservationNoNegativeSilver() {
        val state = GameState()
        state.silver = 5
        state.location = "集市"
        repeat(100) { i ->
            WorldEngine.perform(state, "买白米1", seed = 20000 + i)
            assertTrue("silver negative: ${state.silver}", state.silver >= 0)
            if (state.dead) return@repeat
        }
    }

    @Test
    fun sellWhatYouDontHaveRejected() {
        val state = GameState()
        state.inventory.clear()
        state.location = "集市"
        val silverBefore = state.silver
        WorldEngine.perform(state, "卖鲜鱼10", seed = 1)
        assertTrue(
            "selling nonexistent must not gain silver: $silverBefore->${state.silver}",
            state.silver <= silverBefore
        )
    }

    // ---- NPC 关系边界 ----
    @Test
    fun affinityStaysBoundedUnderSpam() {
        val state = GameState()
        repeat(300) { i ->
            WorldEngine.perform(state, "送礼给周掌柜", seed = 30000 + i)
            if (state.dead) return@repeat
        }
        state.people.forEach { p ->
            assertTrue("${p.name} affinity=${p.affinity}", p.affinity in -1000..1000)
        }
        val vs = QaHarness.violations(state)
        assertTrue("$vs", vs.isEmpty())
    }

    // ---- 物品目录完整性 ----
    @Test
    fun itemCatalogIntegrity() {
        assertTrue(ItemCatalog.all.isNotEmpty())
        val names = ItemCatalog.all.map { it.name }
        assertEquals("duplicate item names", names.size, names.toSet().size)
        ItemCatalog.all.forEach { item ->
            assertTrue("${item.name} price=${item.basePrice}", item.basePrice > 0)
            assertTrue("${item.name} name blank", item.name.isNotBlank())
        }
    }

    // ---- 时钟推进 ----
    @Test
    fun timeAlwaysAdvancesOnActions() {
        val state = GameState()
        val start = state.year * 372L + state.month * 31L + state.day
        repeat(200) { i ->
            WorldEngine.perform(state, "读书", seed = 40000 + i)
            if (state.dead) return@repeat
        }
        val end = state.year * 372L + state.month * 31L + state.day
        assertTrue("time must advance: $start->$end", end > start || state.dead)
        assertFalse(state.month !in 1..12)
        assertFalse(state.day !in 1..31)
    }
}
