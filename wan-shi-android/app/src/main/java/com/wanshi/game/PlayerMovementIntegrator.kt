package com.wanshi.game

import kotlin.math.hypot
import kotlin.math.min

/**
 * Pure, bounded movement integration shared by the visible player controller.
 * Coordinates are normalized scene axes; all distance and speed calculations are metres.
 */
object PlayerMovementIntegrator {
    const val MAX_STEP_SECONDS = 0.05f

    data class Position(val x: Float, val y: Float)

    data class Step(
        val position: Position,
        val distanceBeforeMeters: Float,
        val movedMeters: Float,
        val arrived: Boolean
    )

    fun directionalStep(
        x: Float,
        y: Float,
        directionX: Float,
        directionY: Float,
        speedMetersPerSecond: Float,
        deltaSeconds: Float
    ): Position {
        val dt = deltaSeconds.coerceIn(0f, MAX_STEP_SECONDS)
        val distance = speedMetersPerSecond.coerceAtLeast(0f) * dt
        return Position(
            x + directionX * distance / PlayerPerformance.PLAYER_X_METRES,
            y + directionY * distance / PlayerPerformance.PLAYER_Y_METRES
        )
    }

    fun stepToward(
        x: Float,
        y: Float,
        targetX: Float,
        targetY: Float,
        speedMetersPerSecond: Float,
        deltaSeconds: Float,
        arrivalRadiusMeters: Float = 0.35f
    ): Step {
        val dxMeters = (targetX - x) * PlayerPerformance.PLAYER_X_METRES
        val dyMeters = (targetY - y) * PlayerPerformance.PLAYER_Y_METRES
        val distance = hypot(dxMeters, dyMeters)
        if (distance <= arrivalRadiusMeters.coerceAtLeast(0f)) {
            return Step(Position(x, y), distance, 0f, true)
        }
        val dt = deltaSeconds.coerceIn(0f, MAX_STEP_SECONDS)
        val moved = min(distance, speedMetersPerSecond.coerceAtLeast(0f) * dt)
        val ratio = if (distance > 0f) moved / distance else 0f
        return Step(
            Position(
                x + dxMeters * ratio / PlayerPerformance.PLAYER_X_METRES,
                y + dyMeters * ratio / PlayerPerformance.PLAYER_Y_METRES
            ),
            distance,
            moved,
            false
        )
    }
}
