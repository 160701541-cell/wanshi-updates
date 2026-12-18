package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P5.1 双轨制世界时钟与闭关快进。 */
class WorldClockTest {
    private val t0 = 1_700_000_000_000L
    private val dayMs = WorldClock.REAL_MS_PER_GAME_DAY

    @Test fun fiveRealMinutesAdvanceOneGameDay() {
        val state = GameState()
        WorldClock.sync(state, t0)
        val result = WorldClock.sync(state, t0 + dayMs)
        assertEquals(1L, result.advancedDays)
        assertEquals(2, state.day)
    }

    @Test fun splitSyncMatchesSingleSync() {
        val a = GameState(); WorldClock.sync(a, t0)
        WorldClock.sync(a, t0 + 10 * dayMs)
        val b = GameState(); WorldClock.sync(b, t0)
        for (i in 1..10) WorldClock.sync(b, t0 + i * dayMs)
        assertEquals(a.dateText(), b.dateText())
        assertEquals(a.age, b.age)
    }

    @Test fun offlineSyncCappedAtNinetyDays() {
        val state = GameState()
        WorldClock.sync(state, t0)
        val result = WorldClock.sync(state, t0 + 365 * dayMs)
        assertEquals(WorldClock.MAX_SYNC_DAYS, result.advancedDays)
        assertTrue(result.discardedDays > 0)
        assertTrue(result.message.contains("离线结算上限"))
        // Discarded time is not settled later.
        val again = WorldClock.sync(state, t0 + 365 * dayMs)
        assertEquals(0L, again.advancedDays)
    }

    @Test fun clockRollbackNeverRewindsGameDate() {
        val state = GameState()
        WorldClock.sync(state, t0)
        WorldClock.sync(state, t0 + 5 * dayMs)
        val dateBefore = state.dateText()
        val result = WorldClock.sync(state, t0)
        assertTrue(result.rolledBack)
        assertEquals(dateBefore, state.dateText())
    }

    @Test fun actionAheadOfWorldClockIsNotDoubleCounted() {
        val state = GameState()
        WorldClock.sync(state, t0)
        // Personal track: an action advances two game days directly.
        WorldEngine.advanceMinutes(state, 2 * 1440)
        val dateAfterAction = state.dateText()
        // World clock has only moved one day: no rewind, no double day.
        val result = WorldClock.sync(state, t0 + dayMs)
        assertEquals(0L, result.advancedDays)
        assertEquals(dateAfterAction, state.dateText())
        // From the re-anchor, real flow continues normally.
        val next = WorldClock.sync(state, t0 + 2 * dayMs)
        assertEquals(1L, next.advancedDays)
    }

    @Test fun oldSaveAnchorMigratesFromRestoredDate() {
        val state = GameState(year = 1290, month = 6, day = 15)
        assertEquals(0L, state.clockAnchorRealMs)
        WorldClock.sync(state, t0)
        assertEquals(t0, state.clockAnchorRealMs)
        assertEquals(15, state.day)
        WorldClock.sync(state, t0 + dayMs)
        assertEquals(16, state.day)
    }

    @Test fun anchorSurvivesSaveRoundTrip() {
        val state = GameState()
        WorldClock.sync(state, t0)
        WorldClock.sync(state, t0 + 3 * dayMs)
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(state.clockAnchorRealMs, restored.clockAnchorRealMs)
        assertEquals(state.clockAnchorGameMinutes, restored.clockAnchorGameMinutes)
        assertEquals(state.dateText(), restored.dateText())
    }

    @Test fun retreatAdvancesYearsAgeAndCultivation() {
        val state = GameState(location = "静室")
        val outcome = WorldEngine.perform(state, "闭关三年")
        assertTrue(outcome.success)
        assertEquals(0, outcome.minutesSpent)
        assertEquals(19, state.age)
        assertTrue(state.cultivation > 0)
        assertTrue(outcome.message.contains("闭关3年"))
    }

    @Test fun retreatAuraAndSkillRaiseGain() {
        val town = GameState(location = "集市")
        val quiet = GameState(location = "静室")
        assertTrue(
            Retreat.cultivationPerYear(quiet) > Retreat.cultivationPerYear(town)
        )
    }

    @Test fun retreatRejectionConsumesNothing() {
        val state = GameState(age = 84)
        val silverBefore = state.silver
        val outcome = WorldEngine.perform(state, "闭关十年")
        assertFalse(outcome.success)
        assertEquals(84, state.age)
        assertEquals(silverBefore, state.silver)
        assertEquals(0, state.cultivation)
    }

    @Test fun retreatRejectsInvalidYearsAndSevereIllness() {
        val state = GameState()
        assertFalse(WorldEngine.perform(state, "闭关二年").success)
        state.playerIllness = 2
        assertFalse(WorldEngine.perform(state, "闭关一年").success)
        assertEquals(16, state.age)
    }

    @Test fun retreatParsesChineseAndDigitYears() {
        assertEquals(3, Retreat.parseYears("闭关三年"))
        assertEquals(5, Retreat.parseYears("闭关5年"))
        assertEquals(10, Retreat.parseYears("闭关十年"))
        assertEquals(null, Retreat.parseYears("读书"))
    }

    @Test fun gameModeDefaultsSingleAndRoundTrips() {
        val single = GameState()
        assertEquals("single", single.gameMode)
        assertFalse(WorldClock.isOnline(single))
        val online = GameState(gameMode = "online")
        val restored = SaveCodec.decode(SaveCodec.encode(online)).state
        assertEquals("online", restored.gameMode)
        assertTrue(WorldClock.isOnline(restored))
    }

    @Test fun oldSaveWithoutModeDefaultsToSingle() {
        val encoded = SaveCodec.encode(GameState(gameMode = "online"))
            .toMutableMap()
        encoded.remove("gameMode")
        val restored = SaveCodec.decode(encoded).state
        assertEquals("single", restored.gameMode)
    }

    @Test fun onlineModeShowsLocalFallbackNotFakeConnection() {
        val online = GameState(gameMode = "online")
        assertTrue(WorldClock.connectionLabel(online).contains("未连接"))
        assertTrue(WorldClock.connectionLabel(online).contains("本地回退"))
        assertTrue(WorldClock.summary(online).contains("联机模式"))
        val single = GameState()
        assertTrue(WorldClock.summary(single).contains("单机模式"))
    }

    @Test fun marketCountdownInRealMinutes() {
        val state = GameState()
        val info = Seasons.of(state)
        assertEquals(info.daysToMarket * 5, WorldClock.realMinutesToMarket(state))
        assertTrue(WorldClock.summary(state).contains("现实5分钟=游戏1日"))
    }

    @Test fun fixedTimeFlowSingleRate() {
        // 流速统一固定:现实5分钟=游戏1天,1秒=288游戏秒,无倍速档
        assertEquals(300_000L, WorldClock.REAL_MS_PER_GAME_DAY)
        assertEquals(288L, WorldClock.GAME_SECONDS_PER_REAL_SECOND)
        assertEquals(listOf(1), TimeFlight.TIME_SCALES)
        assertTrue(WorldClock.SYNC_INTERVAL_MS <= 1000L)
    }
}
