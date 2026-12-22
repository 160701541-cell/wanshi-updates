package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfessionsTest {

    @Test fun tableCoversAllNamedAndPoolOccupations() {
        val named = GameState().people.map { it.occupation }.toSet()
        val pool = PopulationPool.ARCHETYPES.map { it.occupation }.toSet()
        (named + pool).forEach { occ ->
            assertTrue("职业表缺 $occ", Professions.defOf(occ) != null)
        }
        assertEquals(Professions.TABLE.size, Professions.TABLE.map { it.name }.distinct().size)
    }

    @Test fun hourlyIncomePreservesLegacyAndFillsGaps() {
        // 旧硬编码逐值保留
        listOf("农户", "渔户", "药农", "猎户").forEach { assertEquals(1, Professions.hourlyIncome(it)) }
        listOf("商贩", "医者", "县城商贩").forEach { assertEquals(2, Professions.hourlyIncome(it)) }
        assertEquals(3, Professions.hourlyIncome("工匠"))
        assertEquals(3, Professions.hourlyIncome("府城商贩"))
        assertEquals(4, Professions.hourlyIncome("修士商贩"))
        listOf("读书人", "修士", "采药人", "船老大", "边军守卒").forEach {
            assertEquals(0, Professions.hourlyIncome(it))
        }
        // 旧表外四职业补齐（原 else=0）
        assertEquals(3, Professions.hourlyIncome("边塞商贩"))
        assertEquals(3, Professions.hourlyIncome("渔港商贩"))
        assertEquals(2, Professions.hourlyIncome("药谷医者"))
        assertEquals(0, Professions.hourlyIncome("化形妖修"))
        // 未知职业不凭空发钱
        assertEquals(0, Professions.hourlyIncome("不存在的职业"))
    }

    @Test fun regionAndRoleNoLongerGuess() {
        assertEquals("柳溪镇", Professions.regionOf("农户"))
        assertEquals("临江府", Professions.regionOf("皇帝"))
        assertEquals("山林", Professions.regionOf("隐士"))
        assertEquals("柳溪镇", Professions.regionOf("不存在的职业"))
        // 旧 contains 兜底的误判：猎户/渔户/工匠/边军落书生、医者落老者
        assertEquals(Crowd.Role.JIANGHU, Professions.roleOf("猎户"))
        assertEquals(Crowd.Role.FARMER, Professions.roleOf("渔户"))
        assertEquals(Crowd.Role.FARMER, Professions.roleOf("工匠"))
        assertEquals(Crowd.Role.OFFICIAL, Professions.roleOf("边军守卒"))
        assertEquals(Crowd.Role.SCHOLAR, Professions.roleOf("医者"))
        assertEquals(Crowd.Role.CULTIVATOR, Professions.roleOf("化形妖修"))
        assertEquals(Crowd.Role.MONK, Professions.roleOf("游方僧人"))
    }

    @Test fun activityPreservesLegacyCoreText() {
        assertEquals("去田间查看农活", Professions.activityOf("农户", 6, false))
        assertEquals("在田间劳作", Professions.activityOf("农户", 9, false))
        assertEquals("集市日摊前人来人往", Professions.activityOf("商贩", 9, true))
        assertEquals("在集市经营摊铺", Professions.activityOf("商贩", 9, false))
        assertEquals("招呼客人与盘点", Professions.activityOf("商贩", 15, true))
        // 表外职业不再泛称
        assertEquals("戍守烽火台、巡查边墙", Professions.activityOf("边军守卒", 9, false))
        assertEquals("处理私事", Professions.activityOf("农户", 4, false))
    }

    @Test fun dayLaborPaysTableWageWithGates() {
        val s = GameState(location = "镇外田地", silver = 10, stamina = 85)
        val out = WorldEngine.perform(s, "打工农活", seed = 1)
        assertTrue(out.message, out.success)
        assertEquals(14, s.silver) // 农户时薪1×4时辰
        assertEquals(240, out.minutesSpent)

        // 地点不对拒绝且不发钱
        val wrong = GameState(location = "柳溪镇", silver = 10)
        val rejected = WorldEngine.perform(wrong, "打工农活", seed = 1)
        assertFalse(rejected.success)
        assertEquals(10, wrong.silver)
        assertTrue(rejected.message.contains("镇外田地"))

        // 作坊门槛：制作未入门拒绝
        val novice = GameState(location = "作坊", silver = 10)
        assertFalse(WorldEngine.perform(novice, "打工作坊", seed = 1).success)
        assertEquals(10, novice.silver)

        // 体力不足拒绝
        val tired = GameState(location = "溪边", silver = 10, stamina = 5)
        assertFalse(WorldEngine.perform(tired, "打工渔活", seed = 1).success)
        assertEquals(10, tired.silver)
    }

    @Test fun jobQueryShowsTitleAndPosts() {
        val s = GameState(reputation = 60, literacy = 30)
        val out = WorldEngine.perform(s, "职业", seed = 1)
        assertTrue(out.success)
        assertTrue(out.message.contains("当前职位"))
        assertTrue(out.message.contains("里正"))
        assertTrue(Professions.eligibleVillagePosts(s).any { it.name == "里正" })
        assertFalse(Professions.eligibleVillagePosts(s).any { it.name == "村长" }) // 功名未达
    }

    @Test fun dayLaborWagePaidByEmployerNotMinted() {
        val s = GameState(location = "镇外田地", silver = 10, stamina = 85)
        val totalBefore = s.silver + s.people.sumOf { it.wealth }
        val out = WorldEngine.perform(s, "打工农活", seed = 1)
        assertTrue(out.message, out.success)
        assertEquals(14, s.silver)
        // 打工推进4时辰的NPC时薪亦为池内转移，全账
        // （玩家银+ΣNPC财富）恒定，无凭空铸币。
        assertEquals(totalBefore, s.silver + s.people.sumOf { it.wealth })
        // 直调 command（无时间推进）：雇主精确扣4两。
        val direct = GameState(location = "镇外田地", silver = 10, stamina = 85)
        val directEmployer = direct.people.first { it.occupation == "农户" }
        val directBefore = directEmployer.wealth
        assertTrue(Professions.command(direct, "打工农活").success)
        assertEquals(14, direct.silver)
        assertEquals(directBefore - 4, directEmployer.wealth)
        // 雇主银钱不足：拒工、不发钱、不扣体力（直调 command 避时间推进）。
        val poor = GameState(location = "镇外田地", silver = 10, stamina = 85)
        poor.people.filter { it.occupation == "农户" }
            .forEach { it.wealth = 3 }
        val refused = Professions.command(poor, "打工农活")
        assertFalse(refused.success)
        assertEquals(10, poor.silver)
        assertEquals(85, poor.stamina)
        assertEquals(3, poor.people.first { it.occupation == "农户" }.wealth)
    }

    @Test fun npcHourlyIncomeTransfersFromMerchantPool() {
        val s = GameState()
        val farmer = s.people.first { it.occupation == "农户" }
        val totalBefore = s.people.sumOf { it.wealth }
        val farmerBefore = farmer.wealth
        val paid = Professions.settleHourlyIncome(s, farmer)
        assertEquals(1, paid)
        assertEquals(farmerBefore + 1, farmer.wealth)
        assertEquals(totalBefore, s.people.sumOf { it.wealth })
        // 商贩池枯竭：不付、不铸币、财富不为负。
        s.people.filter { it.occupation.contains("商贩") }
            .forEach { it.wealth = 0 }
        val totalDry = s.people.sumOf { it.wealth }
        assertEquals(0, Professions.settleHourlyIncome(s, farmer))
        assertEquals(totalDry, s.people.sumOf { it.wealth })
        assertTrue(s.people.all { it.wealth >= 0 })
    }

    // ---- 统一俸禄单账守恒（job-patch-0022 草案，未跑 Gradle）----

    private fun totalSilver(s: GameState): Int =
        s.silver + s.villageFund + s.sectFund + s.courtTreasury +
            s.people.sumOf { it.wealth }

    @Test fun settlePayConservesAcrossThreePools() {
        Professions.PayPool.values().forEach { pool ->
            val s = GameState(silver = 10)
            val before = totalSilver(s)
            val r = Professions.settlePay(s, pool, 14)
            assertEquals(14, r.paid); assertEquals(0, r.arrears)
            assertEquals(24, s.silver)
            assertEquals(before, totalSilver(s)) // Δsilver+Δpool=0，不铸币
        }
    }

    @Test fun emptyPoolArrearsThenBackPayFirst() {
        val s = GameState(silver = 0)
        s.villageFund = 2 // 更夫日俸3，池只剩2
        val r1 = Professions.settlePay(s, Professions.PayPool.VILLAGE, 3)
        assertEquals(2, r1.paid); assertEquals(1, r1.arrears)
        assertEquals(0, s.villageFund) // 池不为负
        assertEquals(1, s.payArrears["VILLAGE"]) // 欠薪有状态
        s.villageFund = 10 // 回流到账（测试直填模拟回流转移）
        val r2 = Professions.settlePay(s, Professions.PayPool.VILLAGE, 3)
        assertEquals(4, r2.paid) // 本期3+旧欠1，先补欠
        assertEquals(0, r2.arrears)
        assertTrue(s.payArrears.isEmpty())
        // 池全空：零付全欠，不铸币
        val dry = GameState(silver = 5); dry.sectFund = 0
        val r3 = Professions.settlePay(dry, Professions.PayPool.SECT, 12)
        assertEquals(0, r3.paid); assertEquals(12, r3.arrears)
        assertEquals(5, dry.silver)
    }

    @Test fun appointGateOccupiedResignAndDailyPay() {
        val low = GameState(reputation = 29, literacy = 0, silver = 0)
        assertFalse(Professions.command(low, "任职更夫").success)
        assertEquals("", low.villagePost)
        val s = GameState(reputation = 30, literacy = 0, silver = 0)
        assertTrue(Professions.command(s, "任职更夫").success)
        assertEquals("更夫", s.villagePost)
        assertFalse(Professions.command(s, "任职保长").success) // 已有现职
        val before = totalSilver(s)
        Professions.settleDailyPostPay(s)
        assertEquals(3, s.silver) // 更夫3两/日，村公账转移
        assertEquals(before, totalSilver(s)) // 含回流摊提，全账守恒
        assertTrue(Professions.command(s, "辞职").success)
        val silverAfterResign = s.silver
        Professions.settleDailyPostPay(s)
        assertEquals(silverAfterResign, s.silver) // 辞职停发
        // 占位拒绝：一职一人
        val occ = GameState(reputation = 60, literacy = 30, silver = 0)
        occ.people[0] = occ.people[0].copy(occupation = "里正")
        assertFalse(Professions.command(occ, "任职里正").success)
    }

    @Test fun courtSalaryAndFiefTaxPaidFromTreasury() {
        val s = GameState(silver = 0)
        s.courtRank = 2; s.fief = "临江府"
        val before = totalSilver(s)
        assertTrue(Court.command(s, "上朝", seed = 1).success)
        assertEquals(40, s.silver) // rank2×20，国库转移非铸币
        assertEquals(before, totalSilver(s))
        assertTrue(Court.command(s, "治理封地", seed = 1).success)
        assertEquals(before, totalSilver(s))
        // 国库见底：少付+欠俸状态，银两不凭空多
        val dry = GameState(silver = 0); dry.courtRank = 1
        dry.courtTreasury = 5
        Court.command(dry, "上朝", seed = 1)
        assertEquals(5, dry.silver)
        assertEquals(15, dry.payArrears["COURT"])
    }

    @Test fun payTierSyncsWithPostIncome() {
        // 日俸档→衣/住层单调：更夫3→0，典史14→1，长老60→3
        assertEquals(0, Professions.tierOfDailySilver(3))
        assertEquals(1, Professions.tierOfDailySilver(14))
        assertEquals(2, Professions.tierOfDailySilver(25))
        assertEquals(3, Professions.tierOfDailySilver(60))
        val s = GameState(); s.villagePost = "典史"
        assertEquals(14, Professions.playerDailySilver(s))
        assertEquals(1, Professions.playerPayTier(s))
    }

    @Test fun saveRoundTripKeepsPoolsPostArrears() {
        val s = GameState()
        s.villageFund = 123; s.sectFund = 456; s.courtTreasury = 789
        s.villagePost = "更夫"; s.payArrears["VILLAGE"] = 7
        val restored = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(123, restored.villageFund)
        assertEquals(456, restored.sectFund)
        assertEquals(789, restored.courtTreasury)
        assertEquals("更夫", restored.villagePost)
        assertEquals(7, restored.payArrears["VILLAGE"])
    }

    @Test fun hourlyIncomeRecipientWealthNearMaxSaturatesWithoutWrap() {
        // 1571:农户时薪paid=1入受薪者旧wealth+=paid未饱和,
        // 脏档wealth近MAX翻负。钳MAX,正常/负逐两入账。
        fun settle(wealth: Int): Triple<PersonState, GameState, Int> {
            val s = GameState()
            val farmer = s.people.first { it.occupation == "农户" }
            farmer.wealth = wealth
            s.people.filter { it.occupation.contains("商贩") }
                .forEach { it.wealth = 100 }
            val paid = Professions.settleHourlyIncome(s, farmer)
            return Triple(farmer, s, paid)
        }
        // 恰达MAX/满MAX钳MAX不翻负,付款商贩照扣1两。
        val (p1, s1, paid1) = settle(Int.MAX_VALUE - 1)
        assertEquals(1, paid1)
        assertEquals(Int.MAX_VALUE, p1.wealth)
        assertEquals(s1.people.count { it.occupation.contains("商贩") } * 100 - 1,
            s1.people.filter { it.occupation.contains("商贩") }
                .sumOf { it.wealth })
        assertEquals(Int.MAX_VALUE, settle(Int.MAX_VALUE).first.wealth)
        // 正常400->401,负-50->-49不钳0,零->1。
        assertEquals(401, settle(400).first.wealth)
        assertEquals(-49, settle(-50).first.wealth)
        assertEquals(1, settle(0).first.wealth)
    }

    @Test fun dayLaborWageSaturatesAtMaxNotWrap() {
        // 脏档silver=MAX/MAX-3:农活工钱4入账饱和MAX不回绕为负,
        // 雇主照扣4;正常10->14、恰满MAX-4->MAX逐值不变。
        fun work(silver: Int): Triple<Boolean, Int, Int> {
            val s = GameState(location = "镇外田地", silver = silver, stamina = 85)
            val employer = s.people.filter { it.occupation == "农户" }
                .maxByOrNull { it.wealth }!!
            val before = employer.wealth
            val ok = Professions.command(s, "打工农活").success
            return Triple(ok, s.silver, before - employer.wealth)
        }
        assertEquals(Triple(true, Int.MAX_VALUE, 4), work(Int.MAX_VALUE))
        assertEquals(Triple(true, Int.MAX_VALUE, 4), work(Int.MAX_VALUE - 3))
        assertEquals(Triple(true, Int.MAX_VALUE, 4), work(Int.MAX_VALUE - 4))
        assertEquals(Triple(true, 14, 4), work(10))
        assertEquals(Triple(true, 4, 4), work(0))
    }
}
