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
}
