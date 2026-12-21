package com.wanshi.game.gate

// NPC pick/interact gate: tap -> pick nearest valid NPC in cone, range tiers,
// named rejection (dead/busy/sleeping/cultivating/too-far/occluded/UI-zone),
// anti double-tap, sticky hysteresis, long-press inspect vs tap talk.
// Fixes blackboard class: tap selects wrong/drifting NPC, no feedback, UI tap leaks to world.
import kotlin.math.*

data class NpcCand(val id: String, val distM: Double, val angleDeg: Double,
    val occluded: Boolean, val alive: Boolean, val busy: Boolean,
    val sleeping: Boolean, val cultivating: Boolean, val familiar: Boolean)
data class PickResult(val selectedId: String?, val action: String, val events: List<String>)

class NpcPickGate {
    companion object {
        const val CONE_DEG = 12.0        // tap ray cone half-angle
        const val TALK_M = 2.5           // talk range
        const val GREET_M = 6.0          // greet/wave range
        const val PICK_M = 15.0          // max selectable
        const val DEBOUNCE_MS = 300L     // same-target re-tap guard
        const val LONG_PRESS_MS = 450L   // >= inspect, < talk
        const val STICKY_BONUS = 0.8     // current target score multiplier (hysteresis)
    }
    private var selected: String? = null
    private var lastTapMs: Long = -10_000
    private var lastTapId: String? = null

    /** uiZone: tap landed on joystick/buttons/minimap -> never pick world.
     *  pointerCount>1: second finger never re-picks. pressMs: hold duration. */
    fun tap(nowMs: Long, pressMs: Long, uiZone: Boolean, pointerCount: Int,
            cands: List<NpcCand>): PickResult {
        if (uiZone) return PickResult(selected, "none", listOf("reject:ui-zone"))
        if (pointerCount > 1) return PickResult(selected, "none", listOf("reject:multi-touch"))
        if (pressMs < 0 || cands.any { !it.distM.isFinite() || !it.angleDeg.isFinite() || it.distM < 0 })
            return PickResult(selected, "none", listOf("reject:invalid-input"))
        // in-cone, in-range, visible; score = dist * (1+angle/cone), sticky bonus
        val pool = cands.filter { abs(it.angleDeg) <= CONE_DEG && it.distM <= PICK_M && !it.occluded }
        if (pool.isEmpty()) {
            val was = selected; selected = null
            return PickResult(null, "clear",
                listOf(if (was != null) "deselect:$was" else "tap-empty"))
        }
        val best = pool.minByOrNull {
            it.distM * (1.0 + abs(it.angleDeg) / CONE_DEG) *
                if (it.id == selected) STICKY_BONUS else 1.0
        }!!
        // debounce: rapid re-tap same NPC = no duplicate dialog open
        if (best.id == lastTapId && nowMs - lastTapMs < DEBOUNCE_MS)
            return PickResult(selected, "none", listOf("reject:debounce:${best.id}"))
        lastTapMs = nowMs; lastTapId = best.id
        // state gates, named feedback, selection still shows who was tapped
        val reject = when {
            !best.alive -> "reject:dead"
            best.sleeping -> "reject:sleeping"       // wake is separate confirm action
            best.cultivating -> "reject:cultivating" // disturb penalty path, not silent
            best.busy -> "reject:busy"
            else -> null
        }
        selected = best.id
        if (reject != null) return PickResult(best.id, "none", listOf("select:${best.id}", reject))
        val longPress = pressMs >= LONG_PRESS_MS
        val action = when {
            longPress -> "inspect"                    // any range in pick radius
            best.distM <= TALK_M -> "talk"
            best.distM <= GREET_M -> if (best.familiar) "greet" else "approach-hint"
            else -> "approach-hint"                   // too far: hint, never teleport-talk
        }
        val ev = mutableListOf("select:${best.id}", "action:$action")
        if (action == "approach-hint") ev += "hint:walk-closer:${best.distM.toInt()}m"
        return PickResult(best.id, action, ev)
    }
    fun current() = selected
}
