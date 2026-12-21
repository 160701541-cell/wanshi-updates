package com.wanshi.game.gate

// NPC寻路门（纯逻辑 stage，未合入主源）
// 治整类：NPC漂移/瞬移、穿墙穿水穿陡坡、斜切墙角、卡住原地抖、
// 目标不可达假装到达、多人重叠同点、dt异常一帧飞出村。
// 玩家NPC同规则：同一路网同一代价同一速度钳制。
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object PathfindingGate {
    // 地表代价（每格米）：路1 草2 泥4；墙/水/陡坡(>38°)不可走
    enum class Cell(val cost: Double) { ROAD(1.0), GRASS(2.0), MUD(4.0), BLOCKED(Double.POSITIVE_INFINITY) }
    const val MAX_SLOPE_DEG = 38.0
    const val ARRIVE_RADIUS_M = 0.6
    const val MAX_DT_S = 0.25            // 一帧最多推进0.25秒，防切后台回来瞬移
    const val STUCK_WINDOW_S = 2.0
    const val STUCK_MIN_MOVE_M = 0.15
    const val MAX_REPLANS = 3
    const val SEPARATION_M = 0.7         // 人与人最小间距（肩宽量级）

    data class Pt(val x: Double, val z: Double)
    data class Grid(val w: Int, val h: Int, val cellM: Double, val cells: List<Cell>) {
        fun at(cx: Int, cz: Int): Cell? =
            if (cx in 0 until w && cz in 0 until h) cells[cz * w + cx] else null
        fun center(cx: Int, cz: Int) = Pt((cx + 0.5) * cellM, (cz + 0.5) * cellM)
        fun cellOf(p: Pt) = Pair((p.x / cellM).toInt(), (p.z / cellM).toInt())
    }
    enum class Reject { BAD_INPUT, START_BLOCKED, GOAL_BLOCKED, UNREACHABLE }
    sealed interface Plan {
        data class Ok(val waypoints: List<Pt>, val costM: Double) : Plan
        data class No(val why: Reject) : Plan
    }

    fun cellFor(slopeDeg: Double, water: Boolean, wall: Boolean, surface: Cell): Cell =
        if (wall || water || slopeDeg.isNaN() || slopeDeg > MAX_SLOPE_DEG) Cell.BLOCKED else surface

    // A*：8方向，斜走须两正交邻格都可走（禁切墙角），斜距√2
    fun plan(g: Grid, start: Pt, goal: Pt): Plan {
        if (g.w <= 0 || g.h <= 0 || g.cellM <= 0 || g.cells.size != g.w * g.h ||
            listOf(start.x, start.z, goal.x, goal.z).any { it.isNaN() || it.isInfinite() })
            return Plan.No(Reject.BAD_INPUT)
        val (sx, sz) = g.cellOf(start); val (gx, gz) = g.cellOf(goal)
        val sc = g.at(sx, sz) ?: return Plan.No(Reject.BAD_INPUT)
        val gc = g.at(gx, gz) ?: return Plan.No(Reject.BAD_INPUT)
        if (sc == Cell.BLOCKED) return Plan.No(Reject.START_BLOCKED)
        if (gc == Cell.BLOCKED) return Plan.No(Reject.GOAL_BLOCKED)
        if (sx == gx && sz == gz) return Plan.Ok(listOf(goal), 0.0)
        val idx = { x: Int, z: Int -> z * g.w + x }
        val gScore = DoubleArray(g.w * g.h) { Double.POSITIVE_INFINITY }
        val came = IntArray(g.w * g.h) { -1 }
        val closed = BooleanArray(g.w * g.h)
        val heur = { x: Int, z: Int -> hypot((x - gx).toDouble(), (z - gz).toDouble()) * g.cellM }
        // 小网格用简单优先队列（ArrayDeque+线性取最小足够村落量级，合入时换堆）
        val open = mutableListOf(idx(sx, sz)); gScore[idx(sx, sz)] = 0.0
        val dirs = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
        while (open.isNotEmpty()) {
            var bi = 0; var bf = Double.POSITIVE_INFINITY
            for (i in open.indices) {
                val n = open[i]; val f = gScore[n] + heur(n % g.w, n / g.w)
                if (f < bf) { bf = f; bi = i }
            }
            val cur = open.removeAt(bi)
            if (closed[cur]) continue; closed[cur] = true
            val cx = cur % g.w; val cz = cur / g.w
            if (cx == gx && cz == gz) {
                val path = mutableListOf<Pt>(); var n = cur
                while (n != -1) { path += g.center(n % g.w, n / g.w); n = came[n] }
                path.reverse(); path[path.lastIndex] = goal
                return Plan.Ok(path.drop(1).ifEmpty { listOf(goal) }, gScore[cur])
            }
            for ((dx, dz) in dirs) {
                val nx = cx + dx; val nz = cz + dz
                val nc = g.at(nx, nz) ?: continue
                if (nc == Cell.BLOCKED) continue
                if (dx != 0 && dz != 0) { // 禁切角
                    val a = g.at(cx + dx, cz); val b = g.at(cx, cz + dz)
                    if (a == null || b == null || a == Cell.BLOCKED || b == Cell.BLOCKED) continue
                }
                val step = (if (dx != 0 && dz != 0) sqrt(2.0) else 1.0) * g.cellM * nc.cost
                val ni = idx(nx, nz); val ng = gScore[cur] + step
                if (ng < gScore[ni] - 1e-9) { gScore[ni] = ng; came[ni] = cur; open += ni }
            }
        }
        return Plan.No(Reject.UNREACHABLE)
    }

    data class Walker(val pos: Pt, val speedMps: Double, val wpIndex: Int = 0,
                      val stuckTimeS: Double = 0.0, val anchor: Pt = pos, val replans: Int = 0)
    enum class MoveState { MOVING, ARRIVED, STUCK_REPLAN, STUCK_GIVEUP, HOLD }
    data class Move(val walker: Walker, val state: MoveState, val movedM: Double)

    // 单步推进：位移钳 speed*min(dt,0.25)，禁瞬移；NaN/负dt整帧保持
    fun step(w: Walker, waypoints: List<Pt>, dtS: Double): Move {
        if (dtS.isNaN() || dtS.isInfinite() || dtS < 0 || w.speedMps <= 0 ||
            w.pos.x.isNaN() || w.pos.z.isNaN() || waypoints.isEmpty())
            return Move(w, MoveState.HOLD, 0.0)
        var idx = w.wpIndex
        while (idx < waypoints.size &&
               hypot(waypoints[idx].x - w.pos.x, waypoints[idx].z - w.pos.z) <= ARRIVE_RADIUS_M) idx++
        if (idx >= waypoints.size) return Move(w.copy(wpIndex = idx), MoveState.ARRIVED, 0.0)
        val target = waypoints[idx]
        val dx = target.x - w.pos.x; val dz = target.z - w.pos.z
        val dist = hypot(dx, dz)
        val budget = min(w.speedMps * min(dtS, MAX_DT_S), dist)
        val np = Pt(w.pos.x + dx / dist * budget, w.pos.z + dz / dist * budget)
        // 卡住检测：窗口内净位移太小→重规划，超次数放弃具名（不原地抖一辈子）
        val st = w.stuckTimeS + min(dtS, MAX_DT_S)
        val net = hypot(np.x - w.anchor.x, np.z - w.anchor.z)
        if (st >= STUCK_WINDOW_S && net < STUCK_MIN_MOVE_M) {
            return if (w.replans < MAX_REPLANS)
                Move(w.copy(pos = np, wpIndex = idx, stuckTimeS = 0.0, anchor = np, replans = w.replans + 1),
                     MoveState.STUCK_REPLAN, budget)
            else Move(w.copy(pos = np, wpIndex = idx), MoveState.STUCK_GIVEUP, budget)
        }
        val reset = st >= STUCK_WINDOW_S
        return Move(w.copy(pos = np, wpIndex = idx,
                           stuckTimeS = if (reset) 0.0 else st,
                           anchor = if (reset) np else w.anchor),
                    MoveState.MOVING, budget)
    }

    // 分离：两人过近沿连线各退一半，完全重叠按id序定方向（确定性，不随机抖）
    fun separate(a: Pt, b: Pt): Pair<Pt, Pt> {
        val dx = b.x - a.x; val dz = b.z - a.z; val d = hypot(dx, dz)
        if (d >= SEPARATION_M) return a to b
        if (d < 1e-9) {
            val half = SEPARATION_M / 2
            return Pt(a.x - half, a.z) to Pt(b.x + half, b.z)
        }
        val push = (SEPARATION_M - d) / 2; val ux = dx / d; val uz = dz / d
        return Pt(a.x - ux * push, a.z - uz * push) to Pt(b.x + ux * push, b.z + uz * push)
    }

    // 路径合法性复查：每段采样点不得落入不可走格（验收/回归用）
    fun pathClear(g: Grid, from: Pt, waypoints: List<Pt>): Boolean {
        var prev = from
        for (wp in waypoints) {
            val d = hypot(wp.x - prev.x, wp.z - prev.z)
            val n = max(1, (d / (g.cellM / 2)).toInt())
            for (i in 0..n) {
                val p = Pt(prev.x + (wp.x - prev.x) * i / n, prev.z + (wp.z - prev.z) * i / n)
                val (cx, cz) = g.cellOf(p)
                if (g.at(cx, cz) == Cell.BLOCKED) return false
            }
            prev = wp
        }
        return true
    }
    fun dist(a: Pt, b: Pt) = hypot(a.x - b.x, a.z - b.z)
    fun approx(a: Double, b: Double) = abs(a - b) < 1e-6
}
