package com.wanshi.game.gate

// Skill feedback gate: one cast = atomic cost + timed hit frame + named reject reasons.
// UI must show feedback for every outcome; no silent no-op, no damage before hit frame.
import kotlin.math.*

data class FeedbackSkillDef(val id: String, val cooldownMs: Long, val staminaCost: Double,
    val rangeM: Double, val castMs: Long, val hitAtMs: Long, val facingHalfDeg: Double = 60.0)
data class Actor(val id: Long, val alive: Boolean, val stamina: Double,
    val x: Double, val z: Double, val facingDeg: Double)
enum class CastVerdict { STARTED, REJECTED }
data class CastResult(val verdict: CastVerdict, val reason: String, val events: List<String>,
    val staminaAfter: Double, val readyAtMs: Long)
data class PendingHit(val skillId: String, val hitAtMs: Long, val targetId: Long)

class SkillFeedbackGate {
    private val readyAt = mutableMapOf<String, Long>()
    private var pending: PendingHit? = null
    private var bufferedAtMs: Long = -1; private var bufferedSkill: String? = null
    companion object { const val BUFFER_MS = 150L }

    fun tryCast(nowMs: Long, skill: FeedbackSkillDef, caster: Actor, target: Actor?): CastResult {
        fun reject(r: String) = CastResult(CastVerdict.REJECTED, r, listOf("reject:$r"), caster.stamina, readyAt[skill.id] ?: 0)
        if (!nowMs.isFiniteMs() || skill.cooldownMs < 0 || skill.castMs < 0 || skill.hitAtMs !in 0..skill.castMs
            || !skill.staminaCost.isFinite() || skill.staminaCost < 0 || !skill.rangeM.isFinite() || skill.rangeM <= 0
            || !caster.stamina.isFinite() || !caster.x.isFinite() || !caster.z.isFinite() || !caster.facingDeg.isFinite())
            return reject("invalid-input")
        if (!caster.alive) return reject("caster-dead")
        if (pending != null) return reject("already-casting")
        val ready = readyAt[skill.id] ?: 0L
        if (nowMs < ready) { // buffer only near-ready presses, else named cooldown feedback
            if (ready - nowMs <= BUFFER_MS) { bufferedAtMs = nowMs; bufferedSkill = skill.id
                return CastResult(CastVerdict.REJECTED, "buffered", listOf("buffered:${skill.id}"), caster.stamina, ready) }
            return reject("cooldown:${ready - nowMs}ms")
        }
        if (caster.stamina < skill.staminaCost) return reject("not-enough-stamina")
        if (target != null) {
            if (!target.alive) return reject("target-dead")
            if (!target.x.isFinite() || !target.z.isFinite()) return reject("invalid-input")
            val dx = target.x - caster.x; val dz = target.z - caster.z
            val dist = hypot(dx, dz)
            if (dist > skill.rangeM) return reject("out-of-range")
            if (dist > 1e-9) {
                val ang = Math.toDegrees(atan2(dx, dz)) // 0=north(+z), clockwise
                var diff = abs(((ang - caster.facingDeg) % 360 + 540) % 360 - 180)
                if (diff > skill.facingHalfDeg) return reject("not-facing")
            }
        }
        // atomic: cost + cooldown + pending hit together, feedback starts immediately
        readyAt[skill.id] = nowMs + skill.cooldownMs
        pending = PendingHit(skill.id, nowMs + skill.hitAtMs, target?.id ?: -1)
        bufferedSkill = null
        return CastResult(CastVerdict.STARTED, "ok",
            listOf("cast-start:${skill.id}", "stamina-spent:${skill.staminaCost}", "cooldown-start:${skill.cooldownMs}"),
            caster.stamina - skill.staminaCost, readyAt[skill.id]!!)
    }
    /** Returns hit event only at/after hit frame; interrupt cancels with no hit and no refund (cost already shown). */
    fun tick(nowMs: Long, interrupted: Boolean = false): List<String> {
        val p = pending ?: return emptyList()
        if (interrupted) { pending = null; return listOf("cast-interrupted:${p.skillId}") }
        if (nowMs < p.hitAtMs) return emptyList()
        pending = null
        return listOf("hit:${p.skillId}:${p.targetId}")
    }
    fun bufferedReady(nowMs: Long, skillId: String): Boolean =
        bufferedSkill == skillId && nowMs - bufferedAtMs in 0..BUFFER_MS && nowMs >= (readyAt[skillId] ?: 0)
    fun cooldownRemaining(nowMs: Long, skillId: String): Long = max(0L, (readyAt[skillId] ?: 0) - nowMs)
    private fun Long.isFiniteMs() = this >= 0
}
