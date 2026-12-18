package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerMovementIntegratorTest {
    @Test
    fun directionalStepIsBoundedByRealTimeAndPhysicalSpeed() {
        val start = PlayerMovementIntegrator.Position(0.4f, 0.7f)
        val next = PlayerMovementIntegrator.directionalStep(
            start.x, start.y, 1f, 0f, speedMetersPerSecond = 4f, deltaSeconds = 0.5f
        )
        val moved = PlayerPerformance.distanceMeters(next.x - start.x, next.y - start.y)
        assertEquals(4f * PlayerMovementIntegrator.MAX_STEP_SECONDS, moved, 0.0001f)
    }

    @Test
    fun diagonalDirectionUsesPhysicalMetresAcrossUnequalNormalizedAxes() {
        val start = PlayerMovementIntegrator.Position(0.4f, 0.7f)
        val next = PlayerMovementIntegrator.directionalStep(
            start.x, start.y, 0.6f, 0.8f, speedMetersPerSecond = 3.4f, deltaSeconds = 0.016f
        )
        val moved = PlayerPerformance.distanceMeters(next.x - start.x, next.y - start.y)
        assertEquals(3.4f * 0.016f, moved, 0.0001f)
    }

    @Test
    fun targetStepNeverOvershootsAndNeverExceedsBoundedSpeed() {
        val start = PlayerMovementIntegrator.Position(0.4f, 0.7f)
        val target = PlayerMovementIntegrator.Position(0.9f, 1.1f)
        val step = PlayerMovementIntegrator.stepToward(
            start.x, start.y, target.x, target.y,
            speedMetersPerSecond = 3.4f, deltaSeconds = 0.5f
        )
        assertTrue(step.movedMeters <= 3.4f * PlayerMovementIntegrator.MAX_STEP_SECONDS + 0.0001f)
        assertTrue(step.movedMeters < step.distanceBeforeMeters)
        assertTrue(step.position.x in start.x..target.x)
        assertTrue(step.position.y in start.y..target.y)
    }

    @Test
    fun targetInsideArrivalRadiusDoesNotSnapOrMove() {
        val start = PlayerMovementIntegrator.Position(0.4f, 0.7f)
        val target = PlayerMovementIntegrator.Position(
            start.x + 0.1f / PlayerPerformance.PLAYER_X_METRES, start.y
        )
        val step = PlayerMovementIntegrator.stepToward(
            start.x, start.y, target.x, target.y, 3.4f, 0.016f
        )
        assertTrue(step.arrived)
        assertEquals(start.x, step.position.x, 0f)
        assertEquals(start.y, step.position.y, 0f)
        assertEquals(0f, step.movedMeters, 0f)
    }
}
