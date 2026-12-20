package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.1 seasons, farm phases, festivals and market days. */
class SeasonsTest {

    @Test
    fun seasonAndPhaseDeriveFromMonth() {
        assertEquals(Seasons.Season.SPRING, Seasons.of(1286, 3, 1).season)
        assertEquals("春耕", Seasons.of(1286, 4, 1).phase)
        assertEquals("夏耘", Seasons.of(1286, 7, 1).phase)
        assertEquals("秋收", Seasons.of(1286, 9, 1).phase)
        assertEquals("冬藏", Seasons.of(1286, 12, 1).phase)
        assertEquals(Seasons.Season.WINTER, Seasons.of(1286, 1, 1).season)
        assertEquals(Seasons.Season.WINTER, Seasons.of(1286, 2, 1).season)
    }

    @Test
    fun festivalsOnFixedDatesOnly() {
        assertEquals("元日", Seasons.festivalOf(1, 1))
        assertEquals("春社祭", Seasons.festivalOf(3, 15))
        assertEquals("中秋", Seasons.festivalOf(8, 15))
        assertEquals("秋社祭", Seasons.festivalOf(10, 15))
        assertEquals("除夕", Seasons.festivalOf(12, 30))
        assertNull(Seasons.festivalOf(8, 16))
        assertNull(Seasons.festivalOf(6, 15))
    }

    @Test
    fun marketDayEveryFiveDaysAcrossYearBoundary() {
        assertTrue(Seasons.of(1286, 1, 5).isMarketDay)
        assertFalse(Seasons.of(1286, 1, 6).isMarketDay)
        assertEquals(4, Seasons.of(1286, 1, 6).daysToMarket)
        assertEquals(0, Seasons.of(1286, 1, 10).daysToMarket)
        // Day 360 of a year is a market day; next year's day 5 again.
        assertTrue(Seasons.isMarketDay(360))
        assertTrue(Seasons.isMarketDay(365))
        assertEquals(Seasons.absoluteDay(1287, 1, 5), 365L)
        assertTrue(Seasons.of(1287, 1, 5).isMarketDay)
    }

    @Test
    fun absoluteDayMatchesRelationshipClock() {
        val state = GameState(year = 1288, month = 9, day = 17)
        assertEquals(Relationships.absoluteDay(state), Seasons.absoluteDay(1288, 9, 17))
        assertEquals(9, Seasons.monthOfAbsoluteDay(Relationships.absoluteDay(state)))
        assertEquals(1, Seasons.monthOfAbsoluteDay(1))
        assertEquals(12, Seasons.monthOfAbsoluteDay(360))
        assertEquals(1, Seasons.monthOfAbsoluteDay(361))
    }

    @Test
    fun gatherBonusOnlyInSeason() {
        assertEquals(1, Seasons.gatherBonus(Seasons.Season.SPRING, "herb"))
        assertEquals(0, Seasons.gatherBonus(Seasons.Season.WINTER, "herb"))
        assertEquals(1, Seasons.gatherBonus(Seasons.Season.AUTUMN, "hunt"))
        assertEquals(0, Seasons.gatherBonus(Seasons.Season.SPRING, "hunt"))
        assertEquals(1, Seasons.gatherBonus(Seasons.Season.WINTER, "wood"))
        assertEquals(0, Seasons.gatherBonus(Seasons.Season.SPRING, "unknown"))
    }

    @Test
    fun springHerbGatheringYieldsSeasonalBonus() {
        val spring = GameState(month = 3, day = 2, location = "山林", stamina = 90)
        WorldEngine.perform(spring, "采药", seed = 42)
        assertTrue((spring.inventory["常见草药"] ?: 0) >= 2)
        val winter = GameState(month = 12, day = 2, location = "山林", stamina = 90)
        WorldEngine.perform(winter, "采药", seed = 42)
        // P4.5 weather may widen the gap further (snow hinders herbs).
        assertTrue(
            (winter.inventory["常见草药"] ?: 0) <= (spring.inventory["常见草药"] ?: 0) - 1
        )
    }

    @Test
    fun farmIncomeDeltaBySeason() {
        assertEquals(2, Seasons.farmIncomeDelta(Seasons.Season.AUTUMN))
        assertEquals(1, Seasons.farmIncomeDelta(Seasons.Season.SPRING))
        assertEquals(0, Seasons.farmIncomeDelta(Seasons.Season.SUMMER))
        assertEquals(-1, Seasons.farmIncomeDelta(Seasons.Season.WINTER))
    }

    @Test
    fun pricePercentMarketFestivalAndClamp() {
        // 1286-01-05: market day in winter -> -10 +5.
        assertEquals(95, Seasons.priceTargetPercent(Seasons.of(1286, 1, 5)))
        // 1286-08-15: Mid-Autumn, not a market day (abs day 225 is one;
        // use festival arithmetic directly via a non-market festival).
        assertEquals("中秋", Seasons.of(1286, 8, 15).festival)
        // Ordinary summer day: no adjustment.
        assertEquals(100, Seasons.priceTargetPercent(Seasons.of(1286, 6, 2)))
        // Daily economy keeps prices inside [base/2, base*2] even from
        // a corrupted stored price.
        val state = GameState(month = 1, day = 4, hour = 23)
        val rice = ItemCatalog.find("白米")!!
        state.marketPrices["白米"] = rice.basePrice * 100
        WorldEngine.advanceMinutes(state, 120)
        val price = state.marketPrices["白米"]!!
        assertTrue(price <= rice.basePrice * 2)
        assertTrue(price >= maxOf(1, rice.basePrice / 2))
    }

    @Test
    fun festivalMorningLiftsNpcMoodOnce() {
        val state = GameState(month = 8, day = 15, hour = 7)
        val before = state.people.map { it.mood }
        WorldEngine.advanceMinutes(state, 60)
        // 节日+2 叠加当日天气心情修正（P4.5）。
        val delta = 2 + Weather.moodDelta(Weather.of(state))
        assertEquals(before.map { (it + delta).coerceIn(0, 100) }, state.people.map { it.mood })
        // Next hour is not another festival settlement.
        WorldEngine.advanceMinutes(state, 60)
        assertEquals(before.map { (it + delta).coerceIn(0, 100) }, state.people.map { it.mood })
    }

    @Test
    fun solarTermsCoverYearInTraditionalOrder() {
        assertEquals(24, Seasons.solarTerms.size)
        assertEquals(24, Seasons.solarTerms.map { it.first }.distinct().size)
        // 立春与春季起点（3 月）对齐，四立落在季首月 1 日。
        assertEquals("立春", Seasons.of(1286, 3, 1).solarTerm)
        assertEquals("立夏", Seasons.of(1286, 6, 1).solarTerm)
        assertEquals("立秋", Seasons.of(1286, 9, 1).solarTerm)
        assertEquals("立冬", Seasons.of(1286, 12, 1).solarTerm)
        // 每节 15 天：3 月 15 日仍立春，16 日转雨水。
        assertEquals("立春", Seasons.of(1286, 3, 15).solarTerm)
        assertEquals("雨水", Seasons.of(1286, 3, 16).solarTerm)
        // 年界回绕：1 月大雪/冬至，2 月小寒/大寒，次年 3 月又立春。
        assertEquals("大雪", Seasons.of(1286, 1, 1).solarTerm)
        assertEquals("冬至", Seasons.of(1286, 1, 16).solarTerm)
        assertEquals("大寒", Seasons.of(1286, 2, 16).solarTerm)
        assertEquals("立春", Seasons.of(1287, 3, 1).solarTerm)
        // 全年每节恰出现 15 天，农事非空。
        val counts = (1..12).flatMap { m -> (1..30).map { d -> Seasons.of(1286, m, d) } }
            .groupingBy { it.solarTerm }.eachCount()
        assertTrue(counts.values.all { it == Seasons.DAYS_PER_SOLAR_TERM })
        assertTrue(Seasons.solarTerms.all { it.second.isNotEmpty() })
    }

    @Test
    fun farmerRoutineLabelConsumesSolarTerm() {
        val mangzhong = Seasons.of(1286, 7, 1) // 芒种（6 月小满后）
        assertEquals("芒种", mangzhong.solarTerm)
        assertEquals(
            "芒种·抢收抢种",
            Crowd.routineLabel(Crowd.Role.FARMER, Crowd.Routine.WORK, mangzhong)
        )
        assertEquals(
            "芒种·抢收抢种",
            Crowd.routineLabel(Crowd.Role.WOMAN, Crowd.Routine.WORK, mangzhong)
        )
        // 非农户 / 非劳作不被节气改写。
        assertEquals(
            "摆摊",
            Crowd.routineLabel(Crowd.Role.VENDOR, Crowd.Routine.MARKET, mangzhong)
        )
        assertEquals(
            "睡觉",
            Crowd.routineLabel(Crowd.Role.FARMER, Crowd.Routine.SLEEP, mangzhong)
        )
        assertTrue(Seasons.summary(GameState(month = 7, day = 1)).contains("芒种"))
    }

    @Test
    fun summaryMentionsSeasonPhaseAndMarket() {
        val market = GameState(month = 9, day = 5)
        val text = Seasons.summary(market)
        assertTrue(text.contains("秋"))
        assertTrue(text.contains("秋收"))
        assertTrue(text.contains("今日开集"))
        val ordinary = GameState(month = 6, day = 2)
        assertTrue(Seasons.summary(ordinary).contains("距集市日"))
    }
}
