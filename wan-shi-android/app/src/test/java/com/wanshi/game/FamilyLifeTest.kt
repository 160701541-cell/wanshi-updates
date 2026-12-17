package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.5 family life progression: daily settlement is deterministic,
 * happens once per absolute day, is capped for multi-day advances,
 * and notable events reach the journal without repeating.
 */
class FamilyLifeTest {

    private fun farmerState(): GameState =
        GameState(background = "农户人家", hour = 23)

    private fun snapshot(state: GameState): List<Triple<Int, Int, Int>> =
        state.family.map { Triple(it.wealth, it.health, it.fatigue) }

    @Test
    fun daySettlementHappensOncePerAbsoluteDay() {
        val state = farmerState()
        WorldEngine.advanceMinutes(state, 120)
        assertEquals(2, state.day)
        val after = snapshot(state)
        assertTrue(state.family.all { it.lastSettledDay == 2L })
        // Re-settling the same day (or an earlier one) changes nothing.
        assertTrue(FamilyLife.settleDay(state, 2L).isEmpty())
        assertTrue(FamilyLife.settleDay(state, 1L).isEmpty())
        assertEquals(after, snapshot(state))
    }

    @Test
    fun settlementIsDeterministicForSameDays() {
        val a = GameState(background = "农户人家", hour = 7)
        val b = GameState(background = "农户人家", hour = 7)
        WorldEngine.advanceMinutes(a, 10 * 1440)
        WorldEngine.advanceMinutes(b, 10 * 1440)
        assertEquals(snapshot(a), snapshot(b))
        // Split advances land on the same family state as one advance.
        val c = GameState(background = "农户人家", hour = 7)
        repeat(10) { WorldEngine.advanceMinutes(c, 1440) }
        assertEquals(snapshot(a), snapshot(c))
    }

    @Test
    fun multiDayAdvanceCapsFamilySettlement() {
        val capped = GameState(background = "农户人家", hour = 7)
        WorldEngine.advanceMinutes(capped, 60 * 1440)
        val thirty = GameState(background = "农户人家", hour = 7)
        WorldEngine.advanceMinutes(thirty, FamilyLife.MAX_SETTLE_DAYS * 1440)
        // Beyond the cap days are skipped, not settled: family state
        // matches exactly 30 settled days, but the marker has moved on
        // so skipped days are never settled later.
        assertEquals(snapshot(thirty), snapshot(capped))
        assertEquals(61L, capped.family.first().lastSettledDay)
        assertEquals(31L, thirty.family.first().lastSettledDay)
    }

    @Test
    fun workIncomeAndFatigueUpdateSummary() {
        val state = farmerState()
        val father = state.family.first { it.relation == "父亲" }
        father.wealth = 30
        father.fatigue = 20
        WorldEngine.advanceMinutes(state, 120)
        // Farmer load 18 - rest 14 = +4 fatigue; income covers living
        // costs at worst, so wealth does not drop below the start.
        assertEquals(24, father.fatigue)
        assertTrue(father.wealth >= 30)
        assertTrue(FamilyEntities.summary(father, 10).contains("精神尚好"))
    }

    @Test
    fun deceasedMembersAreNotSettled() {
        val state = GameState(background = "落魄修士旁支", hour = 23)
        val father = state.family.first { it.relation == "父亲" }
        assertTrue(!father.alive)
        WorldEngine.advanceMinutes(state, 3 * 1440)
        assertEquals(0, father.wealth)
        assertEquals(0, father.health)
        assertEquals(0, father.fatigue)
    }

    @Test
    fun yesterdayCareImprovesHealthAndFatigue() {
        fun twin(cared: Boolean): FamilyMember {
            val state = GameState(hour = 23)
            val mother = state.family.first { it.relation == "母亲" }
            mother.health = 50
            mother.fatigue = 50
            if (cared) mother.lastCareDay = Relationships.absoluteDay(state)
            WorldEngine.advanceMinutes(state, 120)
            return mother
        }
        val cared = twin(true)
        val plain = twin(false)
        assertEquals(plain.health + 2, cared.health)
        assertEquals(plain.fatigue - 10, cared.fatigue)
    }

    @Test
    fun notableHealthEventReachesJournalOnce() {
        val state = GameState(hour = 23)
        val mother = state.family.first { it.relation == "母亲" }
        mother.health = 41
        mother.fatigue = 90
        WorldEngine.advanceMinutes(state, 120)
        assertTrue(mother.health < 40)
        val entries = state.journal.filter {
            it.contains("母亲") && it.contains("身体不适")
        }
        assertEquals(1, entries.size)
        assertTrue(FamilyLife.settleDay(state, Relationships.absoluteDay(state)).isEmpty())
        assertEquals(
            1, state.journal.count { it.contains("母亲") && it.contains("身体不适") }
        )
    }

    @Test
    fun weeklyLetterMentionsFamilyDebt() {
        val state = GameState(day = 6, hour = 23)
        val mother = state.family.first { it.relation == "母亲" }
        mother.debt = 20
        mother.wealth = 5
        WorldEngine.advanceMinutes(state, 120)
        assertEquals(7, state.day)
        val letter = state.journal.firstOrNull { it.contains("家书") }
        assertTrue(letter ?: "no letter", letter != null && letter.contains("欠"))
        assertTrue(Relationships.ofFamily(state, mother).resentment >= 1)
    }

    @Test
    fun fatigueAndSettledDaySurviveSaveRoundTrip() {
        val state = farmerState()
        WorldEngine.advanceMinutes(state, 120)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(snapshot(state), snapshot(restored))
        assertEquals(
            state.family.map { it.lastSettledDay },
            restored.family.map { it.lastSettledDay }
        )
        // Older family encodings without the P1.5 fields derive fatigue
        // and start unsettled instead of crashing.
        val encoded = LifeBackgrounds.encodeFamily(state.family)
        val segments = encoded.split("\u001E")
        val legacy = (listOf(segments.first()) + segments.drop(1).map { record ->
            record.split("\u001F").take(18).joinToString("\u001F")
        }).joinToString("\u001E")
        val decoded = LifeBackgrounds.decodeFamily(legacy)
        assertEquals(state.family.size, decoded.size)
        assertTrue(decoded.all { it.fatigue in 0..100 && it.lastSettledDay == -1L })
    }
}
