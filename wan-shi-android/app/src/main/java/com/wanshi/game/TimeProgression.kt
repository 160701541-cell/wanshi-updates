package com.wanshi.game

/**
 * Pure clock arithmetic for P0.3 time-progression consistency.
 *
 * The world calendar is fixed: 30 days per month, 12 months per year.
 * [plan] turns "advance N minutes from this clock" into the ordered list
 * of boundaries crossed, so WorldEngine settles each hour/day exactly
 * once, in a deterministic order, regardless of how an action's minutes
 * are split across calls. Splitting one advance into several smaller
 * advances crosses the same boundaries and lands on the same clock.
 */
object TimeProgression {
    const val MINUTES_PER_HOUR = 60
    const val HOURS_PER_DAY = 24
    const val DAYS_PER_MONTH = 30
    const val MONTHS_PER_YEAR = 12
    const val MINUTES_PER_DAY = MINUTES_PER_HOUR * HOURS_PER_DAY

    data class Clock(
        val year: Int, val month: Int, val day: Int,
        val hour: Int, val minute: Int
    ) {
        /** Minutes since year 0 on the fixed calendar; monotonic. */
        fun absoluteMinutes(): Long {
            val days = (year.toLong() * MONTHS_PER_YEAR + (month - 1)) * DAYS_PER_MONTH + (day - 1)
            return days * MINUTES_PER_DAY + hour * MINUTES_PER_HOUR + minute
        }
    }

    /** A settlement boundary crossed while advancing, in crossing order. */
    sealed class Boundary {
        abstract val at: Clock

        /** The clock entered a new hour (NPC schedule/income settlement). */
        data class HourEntered(override val at: Clock) : Boundary()

        /**
         * The clock crossed midnight into a new day (daily settlement:
         * hunger/stamina, NPC fatigue, market economy). Always preceded
         * by the [HourEntered] for hour 0 of the same moment.
         */
        data class DayStarted(
            override val at: Clock,
            val crossedMonth: Boolean,
            val crossedYear: Boolean
        ) : Boundary()
    }

    data class Plan(
        val start: Clock,
        val end: Clock,
        val minutes: Int,
        val boundaries: List<Boundary>
    ) {
        val hoursEntered: Int get() = boundaries.count { it is Boundary.HourEntered }
        val daysStarted: Int get() = boundaries.count { it is Boundary.DayStarted }
    }

    fun clockOf(state: GameState): Clock =
        Clock(state.year, state.month, state.day, state.hour, state.minute)

    /**
     * Plan advancing [minutes] from [start]. Non-positive minutes cross
     * nothing and end where they started, so re-applying a zero-cost
     * action can never re-settle an hour or a day.
     */
    fun plan(start: Clock, minutes: Int): Plan {
        if (minutes <= 0) return Plan(start, start, 0, emptyList())
        val boundaries = mutableListOf<Boundary>()
        var clock = start
        var remaining = minutes
        while (remaining > 0) {
            val toNextHour = MINUTES_PER_HOUR - clock.minute
            if (remaining < toNextHour) {
                clock = clock.copy(minute = clock.minute + remaining)
                remaining = 0
            } else {
                remaining -= toNextHour
                clock = nextHour(clock)
                boundaries += Boundary.HourEntered(clock)
                if (clock.hour == 0) {
                    boundaries += Boundary.DayStarted(
                        at = clock,
                        crossedMonth = clock.day == 1,
                        crossedYear = clock.day == 1 && clock.month == 1
                    )
                }
            }
        }
        return Plan(start, clock, minutes, boundaries)
    }

    private fun nextHour(clock: Clock): Clock {
        if (clock.hour < HOURS_PER_DAY - 1) return clock.copy(hour = clock.hour + 1, minute = 0)
        // Midnight: roll day/month/year on the fixed calendar.
        var year = clock.year
        var month = clock.month
        var day = clock.day + 1
        if (day > DAYS_PER_MONTH) {
            day = 1
            month++
            if (month > MONTHS_PER_YEAR) {
                month = 1
                year++
            }
        }
        return Clock(year, month, day, hour = 0, minute = 0)
    }

    /**
     * Whole [blockMinutes] blocks of absolute time crossed between two
     * clocks. Used for slow drifts (e.g. NPC fatigue recovery) so the
     * total depends only on elapsed time, not on how advances were split.
     */
    fun blocksCrossed(start: Clock, end: Clock, blockMinutes: Int): Int {
        if (blockMinutes <= 0) return 0
        val crossed = end.absoluteMinutes() / blockMinutes - start.absoluteMinutes() / blockMinutes
        return crossed.coerceAtLeast(0).toInt()
    }
}
