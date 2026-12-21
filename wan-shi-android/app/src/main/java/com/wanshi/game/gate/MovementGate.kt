package com.wanshi.game.gate

// Movement/gait gate: joystick -> velocity with deadzone, accel, dt-clamp (no teleport
// on frame hitch), turn-rate limit, stride-locked gait phase + alternating footsteps,
// wall slide, sprint stamina with exhaustion lockout. No drift after release.
import kotlin.math.*

data class MoveState(val x: Double, val z: Double, val vx: Double, val vz: Double,
    val facingDeg: Double, val gaitPhase: Double, val stamina: Double, val exhausted: Boolean)
data class MoveResult(val state: MoveState, val events: List<String>, val speed: Double, val gait: String)

class MovementGate {
    companion object {
        const val DEADZONE = 0.15; const val WALK_MS = 1.6; const val SPRINT_MS = 4.2
        const val ACCEL = 10.0; const val DECEL = 14.0; const val MAX_DT_MS = 50L
        const val TURN_DEG_S = 540.0; const val WALK_STRIDE_M = 0.75; const val RUN_STRIDE_M = 1.4
        const val SPRINT_DRAIN_S = 12.0; const val REGEN_S = 8.0; const val RECOVER_AT = 20.0
    }
    private var stepParity = 0 // 0=left 1=right, flips each stride

    /** joyX/joyZ in [-1,1] (camera-relative already applied by caller); wallNormal null = free. */
    fun step(s: MoveState, dtMs: Long, joyX: Double, joyZ: Double, sprint: Boolean,
             wallNx: Double? = null, wallNz: Double? = null): MoveResult {
        if (!listOf(s.x, s.z, s.vx, s.vz, s.facingDeg, s.stamina, joyX, joyZ).all { it.isFinite() }
            || dtMs < 0 || (wallNx != null && (!wallNx.isFinite() || wallNz == null || !wallNz.isFinite())))
            return MoveResult(s, listOf("reject:invalid-input"), hypot(s.vx, s.vz), gaitOf(hypot(s.vx, s.vz)))
        val dt = min(dtMs, MAX_DT_MS) / 1000.0 // hitch clamp: long frame never teleports
        val mag = hypot(joyX, joyZ)
        val events = mutableListOf<String>()
        var stamina = s.stamina.coerceIn(0.0, 100.0); var exhausted = s.exhausted
        if (exhausted && stamina >= RECOVER_AT) { exhausted = false; events += "stamina-recovered" }
        val wantSprint = sprint && mag > DEADZONE && !exhausted && stamina > 0
        if (sprint && mag > DEADZONE && (exhausted || stamina <= 0)) events += "reject:sprint-exhausted"
        // radial deadzone rescale: 0.15..1 -> 0..1, direction preserved, magnitude capped at 1
        val eff = if (mag <= DEADZONE) 0.0 else min(1.0, (mag - DEADZONE) / (1 - DEADZONE))
        val cap = if (wantSprint) SPRINT_MS else WALK_MS
        var tvx = 0.0; var tvz = 0.0
        if (eff > 0) { tvx = joyX / mag * eff * cap; tvz = joyZ / mag * eff * cap }
        // accelerate toward target velocity, faster decel when released (no ice drift)
        val rate = if (eff > 0) ACCEL else DECEL
        var vx = approach(s.vx, tvx, rate * dt); var vz = approach(s.vz, tvz, rate * dt)
        // wall slide: remove into-wall component, keep tangential (no stick, no penetrate)
        if (wallNx != null && wallNz != null) {
            val n = hypot(wallNx, wallNz)
            if (n > 1e-9) { val nx = wallNx / n; val nz = wallNz / n
                val into = vx * nx + vz * nz
                if (into < 0) { vx -= into * nx; vz -= into * nz; events += "wall-slide" } }
        }
        val speed = hypot(vx, vz)
        val nx2 = s.x + vx * dt; val nz2 = s.z + vz * dt
        // facing turns toward movement at capped rate (no instant snap / zombie spin)
        var facing = s.facingDeg
        if (speed > 0.05) {
            val target = Math.toDegrees(atan2(vx, vz))
            var diff = ((target - facing) % 360 + 540) % 360 - 180
            facing += diff.coerceIn(-TURN_DEG_S * dt, TURN_DEG_S * dt)
            facing = ((facing % 360) + 360) % 360
        }
        // gait phase locked to distance travelled / stride; footstep each half-cycle crossing
        val stride = if (speed > WALK_MS + 0.2) RUN_STRIDE_M else WALK_STRIDE_M
        val dist = speed * dt
        var phase = s.gaitPhase + if (stride > 0) dist / stride else 0.0
        if (speed > 0.05 && floor(phase * 2) > floor(s.gaitPhase * 2)) {
            events += if (stepParity == 0) "footstep:left" else "footstep:right"; stepParity = 1 - stepParity
        }
        if (speed <= 0.05) phase = floor(phase) // settle to neutral stance, no frozen mid-stride
        if (wantSprint && speed > WALK_MS) { stamina -= SPRINT_DRAIN_S * dt
            if (stamina <= 0) { stamina = 0.0; exhausted = true; events += "stamina-exhausted" } }
        else stamina = min(100.0, stamina + REGEN_S * dt)
        val gait = gaitOf(speed)
        if (gait != gaitOf(hypot(s.vx, s.vz))) events += "gait:$gait"
        return MoveResult(MoveState(nx2, nz2, vx, vz, facing, phase, stamina, exhausted), events, speed, gait)
    }
    private fun approach(cur: Double, target: Double, maxDelta: Double) =
        cur + (target - cur).coerceIn(-maxDelta, maxDelta)
    private fun gaitOf(speed: Double) = when { speed <= 0.05 -> "idle"; speed <= WALK_MS + 0.2 -> "walk"; else -> "run" }
}
