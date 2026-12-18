package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPerformanceMovementTest {
    @Test
    fun normalizedAxesUseTheSamePhysicalScaleAsIsoSceneProjection() {
        assertEquals(33f * PathSpeed.M_PER_UNIT.toFloat(), PlayerPerformance.PLAYER_X_METRES, 0.0001f)
        assertEquals(57f * PathSpeed.M_PER_UNIT.toFloat(), PlayerPerformance.PLAYER_Y_METRES, 0.0001f)
        assertEquals(PlayerPerformance.PLAYER_X_METRES, PlayerPerformance.distanceMeters(1f, 0f), 0.0001f)
        assertEquals(PlayerPerformance.PLAYER_Y_METRES, PlayerPerformance.distanceMeters(0f, 1f), 0.0001f)
    }

    @Test
    fun nonTravelActionsDoNotMovePlayerToGlobalPresetCoordinates() {
        val x = 0.43f
        val y = 0.71f
        val commands = listOf("询问沈氏：近况", "修炼", "休息", "采药", "攻击")

        for (command in commands) {
            val plan = PlayerPerformance.plan(command, x, y, seed = 1234)
            assertEquals("x changed for $command", x, plan.toX, 0.0001f)
            assertEquals("y changed for $command", y, plan.toY, 0.0001f)
        }
    }

    @Test
    fun travelAnimationDurationScalesWithWorldDistance() {
        val x = 0.46f
        val y = 0.86f
        val plan = PlayerPerformance.plan("去青河县", x, y, seed = 1234)
        val distanceM = PlayerPerformance.distanceMeters(plan.toX - x, plan.toY - y)

        assertTrue("travel command should have a non-zero destination", distanceM > 1f)
        assertEquals(distanceM / 3.4f, plan.durationSec, 0.001f)
        assertTrue("long movement must not be forced into a 2.6s tween", plan.durationSec > 2.6f)
    }
}
