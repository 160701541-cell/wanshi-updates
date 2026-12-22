package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 人性因果：性格参数驱动行为，因果账本记恩怨并真切影响玩法。
 * 影响链示例：救重恩义者→登门报恩送银；救白眼狼→恩将仇报卷银；
 * 贪婪掌柜抬价坑人记账；欠恩的商家让利；奸猾伙计月结偷窃；
 * 色欲高忠诚低的配偶背叛；恩仇跨世传给后代。
 */
class HumanNatureTest {

    private fun traits(
        greed: Int = 40, contentment: Int = 50, gratitude: Int = 50,
        grudging: Int = 40, ambition: Int = 40, lust: Int = 40,
        loyalty: Int = 50, honesty: Int = 60
    ) = HumanNature.Traits(
        greed, contentment, gratitude, grudging, ambition, lust, loyalty, honesty
    )

    private fun personAt(state: GameState, id: String): PersonState {
        val person = state.people.first { it.id == id }
        // WorldEngine 以日程为在场真相源；测试同步移到 NPC 当前所在地。
        state.location = ActionRules.scheduledLocation(person, state.hour)
        person.location = state.location
        return person
    }

    /** 把结算日拨回过去并推进日期，触发因果结算。 */
    private fun advanceDays(state: GameState, days: Int): List<String> {
        state.karmaSettleDay = Relationships.absoluteDay(state) - 1
        state.day += days
        while (state.day > 30) { state.day -= 30; state.month++ }
        while (state.month > 12) { state.month -= 12; state.year++ }
        return HumanNature.settleDay(state)
    }

    @Test
    fun traitsDeriveDeterministicallyAndArchetypes() {
        val a = HumanNature.derive("npc_vendor", "商贩")
        val b = HumanNature.derive("npc_vendor", "商贩")
        assertEquals(a, b)
        assertTrue(a.greed in 0..100 && a.honesty in 0..100)
        // 千人千面：不同 NPC 性格不全相同。
        val state = GameState()
        val all = state.people.map { HumanNature.traitsOf(state, it) }
        assertTrue(all.distinct().size >= 10)
        assertEquals("吃着碗里看着锅里", traits(greed = 85, loyalty = 20).archetype())
        assertEquals("见利忘义", traits(greed = 85, loyalty = 60, honesty = 20).archetype())
        assertEquals("知足常乐", traits(greed = 20, contentment = 85).archetype())
        assertEquals("老实本分", traits(greed = 30, honesty = 85, contentment = 40).archetype())
        assertEquals("睚眦必报", traits(grudging = 90).archetype())
    }

    @Test
    fun ledgerRecordsBalanceAndSaveRoundTrip() {
        val state = GameState(silver = 500)
        val farmer = personAt(state, "npc_farmer")
        HumanNature.recordFromPlayer(state, farmer, "救命之恩", 50, "救他于危难")
        assertEquals(50, HumanNature.balanceWith(state, farmer.id))
        HumanNature.recordToPlayer(state, farmer, "报恩", 30, "登门报恩")
        assertEquals(20, HumanNature.balanceWith(state, farmer.id))
        HumanNature.recordFromPlayer(state, farmer, "伤害", -35, "打伤了他")
        assertEquals(-15, HumanNature.balanceWith(state, farmer.id))
        assertTrue(HumanNature.ledgerText(state).contains("救命之恩"))

        HumanNature.setTraits(state, farmer.id, traits(gratitude = 90))
        state.employeeLoyalty = 33
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(-15, HumanNature.balanceWith(restored, farmer.id))
        assertEquals(90, HumanNature.traitsOf(restored, farmer).gratitude)
        assertEquals(33, restored.employeeLoyalty)
        assertEquals(state.karmaLedger.size, restored.karmaLedger.size)
    }

    @Test
    fun rescueGratefulNpcRepaysWithSilver() {
        val state = GameState(silver = 200)
        val farmer = personAt(state, "npc_farmer")
        farmer.wealth = 400
        HumanNature.setTraits(state, farmer.id, traits(gratitude = 90, loyalty = 85, greed = 20))
        val outcome = WorldEngine.perform(state, "救助赵伯", seed = 1)
        assertTrue(outcome.success)
        assertEquals(170, state.silver)
        assertEquals(50, HumanNature.balanceWith(state, farmer.id))
        val lines = advanceDays(state, 4)
        assertTrue(lines.any { it.contains("报恩") })
        assertTrue("报恩送银应入账", state.silver > 170)
        assertTrue(HumanNature.balanceWith(state, farmer.id) < 50)
    }

    @Test
    fun rescueUngratefulGreedyNpcBetrays() {
        val state = GameState(silver = 200)
        val farmer = personAt(state, "npc_farmer")
        HumanNature.setTraits(
            state, farmer.id,
            traits(gratitude = 5, loyalty = 10, greed = 92, honesty = 15)
        )
        val outcome = WorldEngine.perform(state, "救助赵伯", seed = 1)
        assertTrue(outcome.success)
        val afterRescue = state.silver
        val lines = advanceDays(state, 4)
        assertTrue(lines.any { it.contains("恩将仇报") })
        assertTrue("白眼狼卷走银子", state.silver < afterRescue)
        assertTrue(HumanNature.entries(state).any { it.kind == "恩将仇报" })
    }

    @Test
    fun grudgingNpcRetaliatesForgivingNpcLetsGo() {
        val state = GameState(silver = 300)
        val hunter = personAt(state, "npc_hunter")
        HumanNature.setTraits(state, hunter.id, traits(grudging = 92))
        HumanNature.recordFromPlayer(state, hunter, "伤害", -40, "抢了他的猎物")
        val lines = advanceDays(state, 6)
        assertTrue(lines.any { it.contains("报复") })
        assertTrue(state.silver < 300)

        val state2 = GameState(silver = 300)
        val hunter2 = personAt(state2, "npc_hunter")
        HumanNature.setTraits(state2, hunter2.id, traits(grudging = 10))
        HumanNature.recordFromPlayer(state2, hunter2, "伤害", -40, "抢了他的猎物")
        val lines2 = advanceDays(state2, 6)
        assertTrue(lines2.any { it.contains("放下了") })
        assertEquals(300, state2.silver)
    }

    @Test
    fun greedyMerchantRaisesPriceAndCheatingIsRecorded() {
        val state = GameState(location = "集市", hour = 8, silver = 1000)
        val vendor = state.people.first { it.id == "npc_vendor" }
        HumanNature.setTraits(
            state, vendor.id, traits(greed = 95, honesty = 10, gratitude = 20)
        )
        val pct = HumanNature.pricePercent(state, vendor, buying = true)
        assertTrue("贪婪掌柜应抬价 pct=" + pct, pct >= 15)
        val before = state.silver
        val result = WorldEngine.perform(state, "买白米1", seed = 1)
        assertTrue(result.success)
        assertTrue(state.silver < before)
        assertTrue(
            HumanNature.entries(state).any { it.kind == "交易坑骗" }
        )
        // 他坑了你，账本上他欠你一个交代。
        assertTrue(HumanNature.balanceWith(state, vendor.id) > 0)
    }

    @Test
    fun merchantWhoOwesYouGivesDiscount() {
        val state = GameState(location = "集市", hour = 8, silver = 1000)
        val vendor = state.people.first { it.id == "npc_vendor" }
        HumanNature.setTraits(state, vendor.id, traits(greed = 50, honesty = 60))
        val basePct = HumanNature.pricePercent(state, vendor, buying = true)
        HumanNature.recordFromPlayer(state, vendor, "救命之恩", 80, "救过他的命")
        val owedPct = HumanNature.pricePercent(state, vendor, buying = true)
        assertTrue("欠恩商家应让利", owedPct < basePct)
        // 卖出价也应更厚道。
        assertTrue(
            HumanNature.pricePercent(state, vendor, buying = false) >= 0
        )
    }

    @Test
    fun disloyalEmployeesStealLoyalOnesProtect() {
        val state = GameState(silver = 500, businessTier = 2, employees = 3)
        state.employeeLoyalty = 20
        // 拨到月结日。
        state.day = 30
        state.karmaSettleDay = Relationships.absoluteDay(state) - 1
        val lines = HumanNature.settleDay(state)
        assertTrue(lines.any { it.contains("伙计偷窃") })
        assertTrue(state.silver < 500)

        val state2 = GameState(silver = 500, businessTier = 2, employees = 3)
        state2.employeeLoyalty = 85
        state2.businessReputation = 50
        state2.day = 30
        state2.karmaSettleDay = Relationships.absoluteDay(state2) - 1
        val lines2 = HumanNature.settleDay(state2)
        assertTrue(lines2.any { it.contains("忠心耿耿") })
        assertEquals(500, state2.silver)
        assertTrue(state2.businessReputation > 50)
    }

    @Test
    fun spouseBetrayalVsHarmoniousFamily() {
        val state = GameState(silver = 200, spouseName = "柳氏")
        HumanNature.setTraits(
            state, "spouse:柳氏", traits(lust = 90, loyalty = 15, greed = 70)
        )
        state.day = 30
        state.karmaSettleDay = Relationships.absoluteDay(state) - 1
        val lines = HumanNature.settleDay(state)
        assertTrue(lines.any { it.contains("婚姻背叛") })
        assertTrue(HumanNature.entries(state).any { it.kind == "婚姻背叛" })

        val state2 = GameState(silver = 200, spouseName = "柳氏")
        HumanNature.setTraits(
            state2, "spouse:柳氏",
            traits(lust = 30, loyalty = 88, contentment = 80)
        )
        state2.day = 30
        state2.karmaSettleDay = Relationships.absoluteDay(state2) - 1
        val lines2 = HumanNature.settleDay(state2)
        assertTrue(lines2.any { it.contains("家和万事兴") })
        assertTrue(state2.silver > 200)
    }

    @Test
    fun giftEntersLedgerAndCommandsWork() {
        val state = GameState(silver = 100)
        val farmer = personAt(state, "npc_farmer")
        state.inventory["粗粮饼"] = 2
        val gift = WorldEngine.perform(state, "送粗粮饼给赵伯", seed = 1)
        assertTrue(gift.message, gift.success)
        assertTrue(HumanNature.balanceWith(state, farmer.id) > 0)
        val profile = WorldEngine.perform(state, "看人品赵伯", seed = 1)
        assertTrue(profile.message.contains("人品"))
        val ledger = WorldEngine.perform(state, "因果账本", seed = 1)
        assertTrue(ledger.message.contains("赠礼"))
    }

    @Test
    fun karmaCarriesToHeirAcrossLives() {
        val previous = GameState(silver = 800, spouseName = "柳氏")
        previous.children.add("沈小满~14~1~3~木")
        val benefactor = previous.people.first { it.id == "npc_farmer" }
        val enemy = previous.people.first { it.id == "npc_hunter" }
        HumanNature.recordFromPlayer(previous, benefactor, "救命之恩", 60, "救命")
        HumanNature.recordFromPlayer(previous, enemy, "伤害", -60, "结仇")
        val fresh = GameState()
        val text = Succession.settleDeath(previous, fresh)
        assertTrue(text.contains("后代继承"))
        // 账本整体跨世保留。
        assertEquals(60, HumanNature.balanceWith(fresh, benefactor.id))
        assertEquals(-60, HumanNature.balanceWith(fresh, enemy.id))
        // 恩人对后代亲近，仇人对后代记恨。
        val freshBenefactor = fresh.people.first { it.id == benefactor.id }
        val freshEnemy = fresh.people.first { it.id == enemy.id }
        assertTrue(freshBenefactor.affinity > 0)
        assertTrue(freshEnemy.affinity < 0)
        assertTrue(
            Relationships.ofPerson(fresh, freshEnemy).resentment > 0
        )
        assertFalse(fresh.karmaLedger.isEmpty())
    }

    @Test
    fun rescueRecipientWealthNearMaxSaturatesWithoutWrap() {
        // 1563:救助cost=30入受助者旧wealth+=cost未饱和,
        // 脏档wealth近MAX翻负。钳MAX,正常/负值逐两入账。
        fun rescue(wealth: Int): Pair<PersonState, GameState> {
            val s = GameState(silver = 200)
            val p = personAt(s, "npc_farmer")
            p.wealth = wealth
            val o = WorldEngine.perform(s, "救助赵伯", seed = 1)
            assertTrue(o.message, o.success)
            return p to s
        }
        // 近MAX/恰达/满MAX钳MAX不翻负,玩家银照扣30。
        val (p1, s1) = rescue(Int.MAX_VALUE - 1)
        assertEquals(Int.MAX_VALUE, p1.wealth)
        assertEquals(170, s1.silver)
        assertEquals(Int.MAX_VALUE, rescue(Int.MAX_VALUE - 30).first.wealth)
        assertEquals(Int.MAX_VALUE, rescue(Int.MAX_VALUE).first.wealth)
        // 正常400->430,负-50->-20不钳0,零->30。
        assertEquals(430, rescue(400).first.wealth)
        assertEquals(-20, rescue(-50).first.wealth)
        assertEquals(30, rescue(0).first.wealth)
    }
    @Test
    fun betrayalThiefWealthNearMaxSaturatesWithoutWrap() {
        // 1567:恩将仇报stolen=30入卷银者旧wealth+=stolen未
        // 饱和,脏档wealth近MAX翻负。钳MAX,正常/负逐两入账。
        fun betray(wealth: Int): Pair<PersonState, GameState> {
            val s = GameState(silver = 200)
            val p = personAt(s, "npc_farmer")
            p.wealth = wealth
            HumanNature.setTraits(s, p.id, traits(
                gratitude = 5, loyalty = 10, greed = 92, honesty = 15))
            HumanNature.recordFromPlayer(s, p, "救命之恩", 50, "救他")
            val lines = advanceDays(s, 4)
            assertTrue(lines.toString(),
                lines.any { it.contains("恩将仇报") })
            return p to s
        }
        // 近MAX/恰达/满MAX钳MAX不翻负,玩家银照扣30。
        val (p1, s1) = betray(Int.MAX_VALUE - 1)
        assertEquals(Int.MAX_VALUE, p1.wealth)
        assertEquals(170, s1.silver)
        assertEquals(Int.MAX_VALUE, betray(Int.MAX_VALUE - 30).first.wealth)
        assertEquals(Int.MAX_VALUE, betray(Int.MAX_VALUE).first.wealth)
        // 正常400->430,负-50->-20不钳0,零->30。
        assertEquals(430, betray(400).first.wealth)
        assertEquals(-20, betray(-50).first.wealth)
        assertEquals(30, betray(0).first.wealth)
    }
}
