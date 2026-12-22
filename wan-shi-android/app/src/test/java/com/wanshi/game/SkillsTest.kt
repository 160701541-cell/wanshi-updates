package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4.3 职业成长与家庭经济: proficiency accumulates with daily
 * diminishing returns, levels drive real yields/prices, family
 * proficiency grows deterministically and pays, and old saves derive
 * safe defaults instead of mastery.
 */
class SkillsTest {

    @Test
    fun levelsFollowThresholds() {
        assertEquals(0, Skills.level(0))
        assertEquals(0, Skills.level(9))
        assertEquals(1, Skills.level(10))
        assertEquals(2, Skills.level(30))
        assertEquals(3, Skills.level(70))
        assertEquals(4, Skills.level(150))
        assertEquals("熟练", Skills.levelLabel(30))
    }

    @Test
    fun dailyGainDiminishesAndCaps() {
        val state = GameState(background = "柳溪镇普通人家")
        state.skills[Skills.GATHER] = 0
        // First 6 points at full rate.
        assertEquals(3, Skills.gain(state, Skills.GATHER, 3).gained)
        assertEquals(3, Skills.gain(state, Skills.GATHER, 3).gained)
        // Then half rate (rounded up to at least 1).
        assertEquals(2, Skills.gain(state, Skills.GATHER, 3).gained)
        assertEquals(2, Skills.gain(state, Skills.GATHER, 3).gained)
        assertEquals(2, Skills.gain(state, Skills.GATHER, 3).gained)
        // Daily cap of 12 reached: no more today.
        assertEquals(12, Skills.points(state, Skills.GATHER))
        assertEquals(0, Skills.gain(state, Skills.GATHER, 3).gained)
        // Next day the allowance resets.
        state.day += 1
        assertEquals(3, Skills.gain(state, Skills.GATHER, 3).gained)
    }

    @Test
    fun levelUpIsReportedOnce() {
        val state = GameState(background = "柳溪镇普通人家")
        state.skills[Skills.STUDY] = 8
        val result = Skills.gain(state, Skills.STUDY, 2)
        assertTrue(result.leveledUp)
        assertEquals(1, result.newLevel)
        assertTrue(!Skills.gain(state, Skills.STUDY, 1).leveledUp)
    }

    @Test
    fun originAndAttributesSeedOldSaveDefaults() {
        val merchant = GameState(background = "行商之家", literacy = 10)
        assertEquals(15, Skills.points(merchant, Skills.TRADE))
        val scholar = GameState(background = "读书人家", literacy = 40, herbalism = 10)
        // literacy 40 -> 20 derived + 15 origin, capped at 25: no mastery.
        assertEquals(25, Skills.points(scholar, Skills.STUDY))
        assertEquals(1, Skills.levelOf(scholar, Skills.STUDY))
        assertEquals(5, Skills.points(scholar, Skills.GATHER))
    }

    @Test
    fun gatherBonusNeedsProficiency() {
        val state = GameState(background = "柳溪镇普通人家", location = "山林", stamina = 90)
        state.skills[Skills.GATHER] = 29
        assertEquals(0, Skills.gatherBonus(state))
        state.skills[Skills.GATHER] = 30
        assertEquals(1, Skills.gatherBonus(state))
        state.skills[Skills.GATHER] = 70
        assertEquals(2, Skills.gatherBonus(state))
        // Engine: a 熟练 gatherer brings home at least the bonus extra.
        state.skills[Skills.GATHER] = 30
        val before = state.inventory["木料"] ?: 0
        val outcome = WorldEngine.perform(state, "砍柴", seed = 5)
        assertTrue(outcome.success)
        assertTrue((state.inventory["木料"] ?: 0) - before >= 3)
        assertTrue(outcome.message.contains("采集熟练度"))
    }

    @Test
    fun rejectedActionGrantsNoProficiency() {
        val state = GameState(background = "柳溪镇普通人家", location = "柳溪镇", stamina = 90)
        state.skills[Skills.GATHER] = 0
        val outcome = WorldEngine.perform(state, "采药", seed = 5)
        assertTrue(!outcome.success)
        assertEquals(0, Skills.points(state, Skills.GATHER))
    }

    @Test
    fun bargainingMovesPricesWithinBounds() {
        val state = GameState(background = "柳溪镇普通人家")
        state.skills[Skills.TRADE] = 0
        assertEquals(100, Skills.buyUnitPrice(state, 100))
        assertEquals(60, Skills.sellUnitPrice(state, 100))
        state.skills[Skills.TRADE] = 150 // 大师
        assertEquals(96, Skills.buyUnitPrice(state, 100))
        assertEquals(68, Skills.sellUnitPrice(state, 100))
        // Never below 1, never above the market price on a buy.
        assertEquals(1, Skills.buyUnitPrice(state, 1))
        assertTrue(Skills.sellUnitPrice(state, 5) >= 1)
    }

    @Test
    fun craftGetsFasterWithProficiency() {
        val state = GameState(background = "柳溪镇普通人家")
        state.skills[Skills.CRAFT] = 0
        assertEquals(120, Skills.craftMinutes(state, 120))
        state.skills[Skills.CRAFT] = 70 // 精通
        assertEquals(102, Skills.craftMinutes(state, 120))
    }

    @Test
    fun familyProficiencyDefaultsFromAgeAndTrade() {
        val state = GameState(background = "行商之家")
        val father = state.family.first { it.relation == "父亲" }
        val brother = state.family.first { it.relation == "兄长" }
        // 行商 father, 44: (44-14)*3=90 capped + 20 trade = 110 -> 精通.
        assertEquals(110, father.proficiency)
        assertEquals(3, Skills.level(father.proficiency))
        assertTrue(father.proficiency > brother.proficiency)
        assertEquals(2, Skills.familyIncomeBonus(father))
    }

    @Test
    fun familyProficiencyGrowsDeterministicallyAndPays() {
        val a = GameState(background = "农户人家", hour = 7)
        val b = GameState(background = "农户人家", hour = 7)
        WorldEngine.advanceMinutes(a, 30 * 1440)
        WorldEngine.advanceMinutes(b, 30 * 1440)
        assertEquals(
            a.family.map { it.proficiency },
            b.family.map { it.proficiency }
        )
        // A month of daily work visibly grows the father's proficiency.
        val father = a.family.first { it.relation == "父亲" }
        assertTrue(father.proficiency > Skills.familyDefaultProficiency(father))
        // Split advances agree with one advance (once-per-day settle).
        val c = GameState(background = "农户人家", hour = 7)
        repeat(30) { WorldEngine.advanceMinutes(c, 1440) }
        assertEquals(
            a.family.map { it.proficiency },
            c.family.map { it.proficiency }
        )
    }

    @Test
    fun skillsSurviveSaveRoundTrip() {
        val state = GameState(background = "猎户之家", location = "山林", stamina = 90)
        WorldEngine.perform(state, "砍柴", seed = 7)
        state.family.first().proficiency = 123
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(state.skills, restored.skills)
        assertEquals(state.skillGainDay, restored.skillGainDay)
        assertEquals(state.skillGainToday, restored.skillGainToday)
        assertEquals(123, restored.family.first().proficiency)
        // Idempotent: encoding the restored state decodes to the same skills.
        val again = SaveCodec.decode(SaveCodec.encode(restored)).state
        assertEquals(restored.skills, again.skills)
    }

    @Test
    fun oldSaveWithoutSkillsDerivesFromRestoredAttributes() {
        val encoded = SaveCodec.encode(
            GameState(background = "读书人家", literacy = 40, herbalism = 20)
        ).toMutableMap()
        encoded.remove("skills")
        encoded.remove("skillGainDay")
        encoded.remove("skillGainToday")
        val restored = SaveCodec.decode(encoded).state
        assertEquals(25, Skills.points(restored, Skills.STUDY))
        assertEquals(10, Skills.points(restored, Skills.GATHER))
        // Corrupt skills block falls back the same way, with a warning.
        encoded["skills"] = "v2:broken"
        val result = SaveCodec.decode(encoded)
        assertEquals(25, Skills.points(result.state, Skills.STUDY))
        assertTrue(result.warnings.any { it.contains("skills") })
    }

    @Test
    fun dirtyDailyGainOverCapDoesNotDeductPoints() {
        // 脏档skillGainToday=MAX/13(>日限12):effective须为0,
        // 熟练度50不被负effective反扣;already=11正常补满至12。
        fun gainWith(already: Int, base: Int): Pair<Int, Int> {
            val state = GameState(background = "柳溪镇普通人家")
            state.skills[Skills.GATHER] = 50
            state.skillGainDay[Skills.GATHER] = Relationships.absoluteDay(state)
            state.skillGainToday[Skills.GATHER] = already
            val gained = Skills.gain(state, Skills.GATHER, base).gained
            return gained to Skills.points(state, Skills.GATHER)
        }
        assertEquals(0 to 50, gainWith(Int.MAX_VALUE, 2))
        assertEquals(0 to 50, gainWith(13, 2))
        assertEquals(0 to 50, gainWith(12, 2))
        assertEquals(1 to 51, gainWith(11, 3))
        assertEquals(2 to 52, gainWith(0, 2))
    }
}
