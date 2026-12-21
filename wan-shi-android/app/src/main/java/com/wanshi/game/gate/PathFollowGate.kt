package com.wanshi.game.gate

// PathFollowGate stage (pure, not merged): village pathfinding + follow gate.
// Queue5 village loop / blackboard NPC drift & teleport. Grid A* (4-dir, no corner cut),
// waypoint follower with arrival radius, stuck detection, repath cooldown,
// follow hysteresis band, dt/NaN guards. No teleport ever: unreachable = Reject.
import kotlin.math.*

data class Cell(val x: Int, val y: Int)

sealed class PathResult {
    data class Ok(val cells: List<Cell>, val cost: Double) : PathResult()
    data class Reject(val why: String) : PathResult()
}

object GridPath {
    const val MAX_CELLS = 4096 // 64x64 village slice cap; larger must chunk, not OOM

    fun find(w: Int, h: Int, blocked: Set<Cell>, start: Cell, goal: Cell): PathResult {
        if (w <= 0 || h <= 0 || w * h > MAX_CELLS) return PathResult.Reject("grid size")
        fun inside(c: Cell) = c.x in 0 until w && c.y in 0 until h
        if (!inside(start) || !inside(goal)) return PathResult.Reject("out of bounds")
        if (start in blocked) return PathResult.Reject("start blocked")
        if (goal in blocked) return PathResult.Reject("goal blocked")
        if (start == goal) return PathResult.Ok(listOf(start), 0.0)
        val g = HashMap<Cell, Double>(); val came = HashMap<Cell, Cell>()
        val open = java.util.PriorityQueue<Pair<Double, Cell>>(compareBy { it.first })
        fun heur(c: Cell) = (abs(c.x - goal.x) + abs(c.y - goal.y)).toDouble()
        g[start] = 0.0; open.add(heur(start) to start)
        val dirs = listOf(Cell(1,0), Cell(-1,0), Cell(0,1), Cell(0,-1))
        while (open.isNotEmpty()) {
            val (_, cur) = open.poll()
            if (cur == goal) {
                val path = mutableListOf(cur); var c = cur
                while (came.containsKey(c)) { c = came[c]!!; path.add(c) }
                path.reverse(); return PathResult.Ok(path, g[goal]!!)
            }
            for (d in dirs) {
                val n = Cell(cur.x + d.x, cur.y + d.y)
                if (!inside(n) || n in blocked) continue
                val ng = (g[cur] ?: Double.MAX_VALUE) + 1.0
                if (ng < (g[n] ?: Double.MAX_VALUE)) {
                    g[n] = ng; came[n] = cur; open.add(ng + heur(n) to n)
                }
            }
        }
        return PathResult.Reject("unreachable")
    }
}

enum class FollowState { IDLE, MOVING, ARRIVED, STUCK, LOST }

class PathFollower(
    var x: Double, var y: Double,
    val speed: Double = 2.2,          // walk m/s, matches Gait walk cap
    val arriveR: Double = 0.35,
    val stuckWindowSec: Double = 1.5,
    val stuckMinMove: Double = 0.15,
    val repathCooldownSec: Double = 2.0
) {
    var state = FollowState.IDLE; private set
    private var waypoints: List<Pair<Double, Double>> = emptyList()
    private var idx = 0
    private var stuckT = 0.0; private var anchorX = x; private var anchorY = y
    private var sinceRepath = Double.MAX_VALUE
    var repathCount = 0; private set

    fun setPath(pts: List<Pair<Double, Double>>): Boolean {
        if (pts.isEmpty() || pts.any { !it.first.isFinite() || !it.second.isFinite() }) return false
        if (state == FollowState.STUCK && sinceRepath < repathCooldownSec) return false
        if (state == FollowState.STUCK) repathCount++
        waypoints = pts; idx = 0; state = FollowState.MOVING
        stuckT = 0.0; anchorX = x; anchorY = y; sinceRepath = 0.0
        return true
    }

    fun clear() { waypoints = emptyList(); idx = 0; state = FollowState.IDLE }

    /** Advance dt seconds. Returns distance moved this tick. dt clamped 0..0.1 (frame hitch != teleport). */
    fun tick(dtRaw: Double): Double {
        if (!dtRaw.isFinite() || dtRaw <= 0.0) return 0.0
        val dt = dtRaw.coerceAtMost(0.1)
        sinceRepath += dt
        if (state != FollowState.MOVING) return 0.0
        var budget = speed.coerceIn(0.0, 8.0) * dt; var moved = 0.0
        while (budget > 0.0 && idx < waypoints.size) {
            val (tx, ty) = waypoints[idx]
            val dx = tx - x; val dy = ty - y; val dist = hypot(dx, dy)
            if (dist <= arriveR) { idx++; continue }
            val step = min(budget, dist)
            x += dx / dist * step; y += dy / dist * step
            moved += step; budget -= step
            if (step >= dist - 1e-9) idx++
        }
        if (idx >= waypoints.size) { state = FollowState.ARRIVED; return moved }
        // stuck: tried to move but net displacement over window too small (wall push)
        stuckT += dt
        if (stuckT >= stuckWindowSec) {
            if (hypot(x - anchorX, y - anchorY) < stuckMinMove) { state = FollowState.STUCK; sinceRepath = 0.0 }
            stuckT = 0.0; anchorX = x; anchorY = y
        }
        return moved
    }
}

/** Follow-a-target band with hysteresis: start >3m, stop <2m, give up >40m (LOST, no teleport catch-up). */
class FollowBand(val startDist: Double = 3.0, val stopDist: Double = 2.0, val leash: Double = 40.0) {
    var following = false; private set
    var lost = false; private set
    fun update(dist: Double): Boolean {
        if (!dist.isFinite() || dist < 0.0) return following
        if (dist > leash) { following = false; lost = true; return false }
        lost = false
        if (!following && dist > startDist) following = true
        else if (following && dist < stopDist) following = false
        return following
    }
}
