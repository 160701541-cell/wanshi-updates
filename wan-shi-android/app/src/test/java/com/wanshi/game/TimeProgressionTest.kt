package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeProgressionTest {

    private fun clock(year: Int = 1286, month: Int = 1, day: Int = 1, hour: Int = 7, minute: Int = 0) =
        TimeProgression.Clock(year, month, day, hour, minute)

    @Test
    fun crossingHourEntersEachHourOnceInOrder() {
        val plan = TimeProgression.plan(clock(hour = 7, minute = 45), 90)
        assertEquals(clock(hour = 9, minute = 15), plan.end)
        assertEquals(
            listOf(8, 9),
            plan.boundaries.filterIsInstance<TimeProgression.Boundary.HourEntered>().map { it.at.hour }
        )
        assertEquals(0, plan.daysStarted)
    }

    @Test
    fun landingExactlyOnHourBoundarySettlesItOnceAndZeroAdvanceSettlesNothing() {
        val plan = TimeProgression.plan(clock(hour = 7, minute = 30), 30)
        assertEquals(clock(hour = 8, minute = 0), plan.end)
        assertEquals(1, plan.hoursEntered)

        val again = TimeProgression.plan(plan.end, 0)
        assertEquals(plan.end, again.end)
        assertTrue(again.boundaries.isEmpty())

        val negative = TimeProgression.plan(plan.end, -60)
        assertEquals(plan.end, negative.end)
        assertTrue(negative.boundaries.isEmpty())
    }

    @Test
    fun crossingMidnightStartsNewDayAfterHourZero() {
        val plan = TimeProgression.plan(clock(day = 5, hour = 23, minute = 30), 60)
        assertEquals(clock(day = 6, hour = 0, minute = 30), plan.end)
        assertEquals(1, plan.daysStarted)
        val dayStarted = plan.boundaries.filterIsInstance<TimeProgression.Boundary.DayStarted>().single()
        assertEquals(false, dayStarted.crossedMonth)
        assertEquals(false, dayStarted.crossedYear)
        // Hour 0 is entered before the day settlement boundary.
        assertTrue(plan.boundaries[0] is TimeProgression.Boundary.HourEntered)
        assertTrue(plan.boundaries[1] is TimeProgression.Boundary.DayStarted)
    }

    @Test
    fun crossingMonthAndYearRollsCalendar() {
        val monthPlan = TimeProgression.plan(clock(month = 3, day = 30, hour = 23, minute = 0), 120)
        assertEquals(clock(month = 4, day = 1, hour = 1, minute = 0), monthPlan.end)
        val monthBoundary = monthPlan.boundaries
            .filterIsInstance<TimeProgression.Boundary.DayStarted>().single()
        assertTrue(monthBoundary.crossedMonth)
        assertEquals(false, monthBoundary.crossedYear)

        val yearPlan = TimeProgression.plan(clock(month = 12, day = 30, hour = 22, minute = 0), 180)
        assertEquals(clock(year = 1287, month = 1, day = 1, hour = 1, minute = 0), yearPlan.end)
        val yearBoundary = yearPlan.boundaries
            .filterIsInstance<TimeProgression.Boundary.DayStarted>().single()
        assertTrue(yearBoundary.crossedMonth)
        assertTrue(yearBoundary.crossedYear)
    }

    @Test
    fun splitAdvancesCrossSameBoundariesAsOneAdvance() {
        val start = clock(day = 30, hour = 20, minute = 15)
        val whole = TimeProgression.plan(start, 600)
        var cursor = start
        val splitBoundaries = mutableListOf<TimeProgression.Boundary>()
        listOf(45, 120, 30, 405).forEach { chunk ->
            val part = TimeProgression.plan(cursor, chunk)
            splitBoundaries += part.boundaries
            cursor = part.end
        }
        assertEquals(whole.end, cursor)
        assertEquals(whole.boundaries, splitBoundaries)
    }

    @Test
    fun multiDayAdvanceStartsEachDayExactlyOnce() {
        val state = GameState(day = 1, hour = 12, minute = 0)
        val journalBefore = state.journal.count { it.startsWith("集市日常盘货") }
        WorldEngine.advanceMinutes(state, 3 * 24 * 60)
        assertEquals(4, state.day)
        assertEquals(12, state.hour)
        assertEquals(0, state.minute)
        // One market clearing per day entered, never two for the same day.
        assertEquals(journalBefore + 3, state.journal.count { it.startsWith("集市日常盘货") })
        // A zero advance afterwards re-settles nothing.
        val stockAfter = state.marketStock.toMap()
        WorldEngine.advanceMinutes(state, 0)
        assertEquals(stockAfter, state.marketStock)
        assertEquals(journalBefore + 3, state.journal.count { it.startsWith("集市日常盘货") })
    }

    @Test
    fun npcHourlyIncomeDependsOnHoursEnteredNotCallSplitting() {
        fun vendorWealthAfter(chunks: List<Int>): Int {
            val state = GameState(hour = 7, minute = 0)
            val vendor = state.people.first { it.id == "npc_vendor" }
            val before = vendor.wealth
            chunks.forEach { WorldEngine.advanceMinutes(state, it) }
            return vendor.wealth - before
        }
        // 07:00 -> 10:00 enters hours 8, 9, 10: three working hours.
        val whole = vendorWealthAfter(listOf(180))
        assertTrue(whole > 0)
        assertEquals(whole, vendorWealthAfter(listOf(60, 60, 60)))
        assertEquals(whole, vendorWealthAfter(listOf(30, 90, 15, 45)))
    }

    @Test
    fun actionMinutesAndClockAdvanceAgree() {
        val state = GameState(location = "柳溪镇", hour = 7, minute = 50)
        val outcome = WorldEngine.perform(state, "去集市", seed = 1)
        assertTrue(outcome.success)
        assertEquals(10, outcome.minutesSpent)
        assertEquals(8, state.hour)
        assertEquals(0, state.minute)
        assertEquals("集市", state.location)
    }

    @Test
    fun sleepCrossingMidnightSettlesOneDayAndRestoresStamina() {
        val state = GameState(location = "住处", day = 5, hour = 21, minute = 0, stamina = 40, hunger = 20)
        val outcome = WorldEngine.perform(state, "睡觉", seed = 1)
        assertTrue(outcome.success)
        assertEquals(420, outcome.minutesSpent)
        assertEquals(6, state.day)
        assertEquals(4, state.hour)
        // One daily settlement: hunger +4, stamina -3 then sleep +55.
        assertEquals(24, state.hunger)
        assertEquals(92, state.stamina)
        assertEquals(1, state.journal.count { it.startsWith("集市日常盘货") })
    }

    @Test
    fun yearRolloverAgesPlayerOnceAndJournalsNewMonth() {
        val state = GameState(month = 12, day = 30, hour = 23, minute = 30, age = 16)
        WorldEngine.advanceMinutes(state, 60)
        assertEquals(1287, state.year)
        assertEquals(1, state.month)
        assertEquals(1, state.day)
        assertEquals(17, state.age)
        assertEquals(1, state.journal.count { it == "进入1287年1月。" })
        WorldEngine.advanceMinutes(state, 0)
        assertEquals(17, state.age)
        assertEquals(1, state.journal.count { it == "进入1287年1月。" })
    }

    @Test
    fun timeGatedFamilyLetterFiresInActionCrossingDaySeven() {
        val state = GameState(location = "柳溪镇", day = 6, hour = 23, minute = 50)
        state.family.filter { it.alive }.forEach {
            it.affinity = RelationshipEvents.FAMILY_DISTANT_AFFINITY
            it.visits = 0
        }
        // Resting 60 minutes crosses into day 7; the letter must arrive
        // with this action, not wait for a later successful one.
        val outcome = WorldEngine.perform(state, "休息", seed = 1)
        assertEquals(7, state.day)
        assertTrue(outcome.message.contains("短笺"))
        val firedCount = state.relationshipEvents.count { it.startsWith("family_distant_") }
        assertTrue(firedCount > 0)
        // Checking again never re-fires or re-grants.
        WorldEngine.perform(state, "休息", seed = 2)
        assertEquals(firedCount, state.relationshipEvents.count { it.startsWith("family_distant_") })
    }

    @Test
    fun starvationCostsHealthOncePerDayNotPerCall() {
        val state = GameState(day = 5, hour = 20, minute = 0, hunger = 95, health = 50)
        // Several small advances within the same day: no health loss yet.
        repeat(3) { WorldEngine.advanceMinutes(state, 30) }
        assertEquals(50, state.health)
        // Crossing midnight settles exactly one starvation day.
        WorldEngine.advanceMinutes(state, 180)
        assertEquals(6, state.day)
        assertEquals(48, state.health)
        WorldEngine.advanceMinutes(state, 0)
        assertEquals(48, state.health)
    }
}
