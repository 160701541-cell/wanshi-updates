package com.wanshi.game

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

import com.wanshi.game.render3d.GaitPose

/**
 * v0.4.1 自动优化寻路 + 地表速度（策划空间 getspeedmodel 照单施工）。
 * 策划锚点：常步 1.17m/s = 4.2km/h；地表系数/步态数值全部取策划表，
 * 玩家与 NPC 同一套规则（对称性）。寻路 = 代价网格 A*，代价 = 用时
 * （距离米 / (步态速度 × 地表系数)），所以自然优先走主街、避田野林地水体。
 */
object PathSpeed {
    /** 1 iso 单位 = 2.615m（人高 0.65u = 1.7m，v0.4.0 真实尺度锚）。 */
    const val M_PER_UNIT = 2.615
    const val WALK_BASE_MS = 1.17 // 策划 walkBase

    /** 地表（策划 terrains 表，coef 原值）。 */
    enum class Terrain(val label: String, val coef: Double, val staminaMult: Double) {
        OFFICIAL_ROAD("石板官道", 1.15, 0.85),
        MAIN_STREET("石板主街", 1.10, 0.90),
        GRAVEL("碎石路", 1.05, 0.95),
        RAMMED("夯土路", 1.00, 1.00),
        LANE("土巷", 0.92, 1.05),
        GRASS("草地", 0.85, 1.12),
        FIELD("田野田埂", 0.78, 1.20),
        FOREST("林地", 0.62, 1.35),
        SNOW("积雪", 0.60, 1.50),
        MUD("泥泞", 0.55, 1.60),
        SHALLOW("浅滩涉水", 0.45, 1.70),
        SLOPE10("山地坡度10°", 0.80, 1.40),
        SLOPE20("山地坡度20°", 0.58, 1.90),
        SLOPE30("山地坡度30°+", 0.35, 2.60),
        INDOOR("室内地板", 0.95, 0.95)
    }

    /** 步态（策划 gaits 表）。 */
    enum class Gait(val label: String, val ms: Double, val staminaPerSec: Double) {
        SLOW("慢走", 0.75, 0.0),
        WALK("常步", 1.17, 0.15),
        HURRY("疾走", 1.75, 0.7),
        JOG("慢跑", 2.6, 1.6),
        RUN("奔跑", 3.4, 2.8),
        SPRINT("冲刺", 4.6, 5.5)
    }

    /** 实际速度 = 步态 × 地表系数（策划 staminaRules 地表叠加）。 */
    fun speedMs(gait: Gait, terrain: Terrain): Double = gait.ms * terrain.coef

    /** 摇杆推力 0..1 → 步态（推满奔跑，冲刺留给双击/技能，后续批）。 */
    fun gaitForStick(magnitude: Double): Gait = when {
        magnitude < 0.25 -> Gait.SLOW
        magnitude < 0.55 -> Gait.WALK
        magnitude < 0.78 -> Gait.HURRY
        magnitude < 0.92 -> Gait.JOG
        else -> Gait.RUN
    }

    /**
     * 摇杆推力->连续速度(m/s):步态锚点间线性插值,禁止离散跳档
     * (旧版推力跨0.25/0.55/0.78速度瞬间跳0.75->1.17->1.75->2.6,
     * 按键窜动=瞬移感)。推力0=0,推满=奔跑档,地表系数照乘。
     */
    fun speedForStick(magnitude: Double, terrain: Terrain): Double {
        val m = magnitude.coerceIn(0.0, 1.0)
        val anchors = listOf(
            0.0 to 0.0, 0.25 to Gait.SLOW.ms, 0.55 to Gait.WALK.ms,
            0.78 to Gait.HURRY.ms, 0.92 to Gait.JOG.ms, 1.0 to Gait.RUN.ms
        )
        for (i in 1 until anchors.size) {
            val (x1, y1) = anchors[i]
            if (m <= x1) {
                val (x0, y0) = anchors[i - 1]
                val t = if (x1 > x0) (m - x0) / (x1 - x0) else 0.0
                return (y0 + (y1 - y0) * t) * terrain.coef
            }
        }
        return Gait.RUN.ms * terrain.coef
    }

    /** 步频（步/秒）单源委托 GaitPose.gaitSolve: 步长随身高, 与相位积分/
     *  髋摆幅同一解, 禁再自写 (0.55+0.16v) 公式 (孩童滑移根因)。 */
    fun stepFreqHz(speedMs: Double, heightScale: Double = 1.0, seed: Int = 0): Double {
        if (speedMs <= 0.01) return 0.0
        return GaitPose.gaitSolve(
            speedMs.toFloat(), heightScale.toFloat(), seed).freqHz.toDouble()
    }

    /** 扬尘粒子/秒（策划 visualRules：地面>2m/s，(速度-2)×9 封顶160）。 */
    fun dustPerSec(speedMs: Double): Int =
        if (speedMs <= 2.0) 0 else min(160.0, (speedMs - 2.0) * 9.0).toInt()

    data class Pt(val x: Double, val y: Double)
    data class Route(
        val points: List<Pt>,          // iso 单位坐标（含起点终点，已平滑）
        val lengthM: Double,
        val streetShare: Double,       // 路程中主街/官道占比 0..1
        val seconds: Double            // 按常步+地表系数的预计用时
    )

    // ---- 代价网格（L1 村，iso 单位，格 0.5u ≈ 1.31m）----
    private const val CELL = 0.5
    private const val MIN = -34.0
    private const val MAX = 50.0
    private val N = ceil((MAX - MIN) / CELL).toInt() // 168

    private class Grid(val terrain: Array<Terrain?>, val street: BooleanArray)
    private val gridCache = HashMap<Int, Grid>()

    private fun distToSegment(px: Double, py: Double, ax: Double, ay: Double,
                              bx: Double, by: Double): Double {
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else
            (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + dx * t), py - (ay + dy * t))
    }

    /** 地表分类：建筑障碍 / 主街 / 支巷 / 田条 / 河道 / 林地坡度 / 草地。 */
    private fun gridFor(seed: Int, winter: Boolean): Grid {
        val key = seed * 2 + if (winter) 1 else 0
        gridCache[key]?.let { return it }
        val assembly = SettlementGen.L1.assembly(seed)
        val (sa, sb) = SettlementGen.L1.streetIso(seed)
        val fields = SettlementGen.L1.farmlandStrips()
        // 支巷：入口 → 主街投影点
        val lanes = assembly.map { p ->
            val dx = sb.first - sa.first; val dy = sb.second - sa.second
            val len2 = dx * dx + dy * dy
            val t = (((p.entranceX - sa.first) * dx + (p.entranceY - sa.second) * dy) / len2)
                .coerceIn(0.0, 1.0)
            doubleArrayOf(p.entranceX, p.entranceY, sa.first + dx * t, sa.second + dy * t)
        }
        val terrain = arrayOfNulls<Terrain>(N * N)
        val street = BooleanArray(N * N)
        for (gy in 0 until N) for (gx in 0 until N) {
            val x = MIN + (gx + 0.5) * CELL
            val y = MIN + (gy + 0.5) * CELL
            val idx = gy * N + gx
            // 建筑障碍（宅体收缩 0.15u，门口留出入空间）
            var blocked = false
            for (p in assembly) {
                if (x > p.x + 0.15 && x < p.x + p.dx - 0.15 &&
                    y > p.y + 0.15 && y < p.y + p.dy - 0.15) { blocked = true; break }
            }
            if (blocked) continue
            val dStreet = distToSegment(x, y, sa.first, sa.second, sb.first, sb.second)
            var t: Terrain = when {
                dStreet < 0.95 -> Terrain.MAIN_STREET
                lanes.any { distToSegment(x, y, it[0], it[1], it[2], it[3]) < 0.42 } -> Terrain.LANE
                fields.any { x in it.x..(it.x + it.dx) && y in it.y..(it.y + it.dy) } -> Terrain.FIELD
                abs((x - y) - 5.0) < 0.62 && abs(y - 10.5) > 0.8 -> continue // 河道不可通（桥 y≈10.5 除外）
                abs((x - y) - 5.0) < 1.15 -> Terrain.SHALLOW
                else -> {
                    // 林地/坡度：远离村心 + 确定性噪声斑块
                    val dc = hypot(x - 8.0, y - 8.0)
                    val noise = SceneDynamics.hash01((x * 3).toInt() * 131 + (y * 3).toInt() * 17)
                    when {
                        dc > 36.0 && noise < 0.55 -> Terrain.SLOPE20
                        dc > 30.0 && noise < 0.5 -> Terrain.FOREST
                        dc > 26.0 && noise < 0.35 -> Terrain.SLOPE10
                        else -> Terrain.GRASS
                    }
                }
            }
            if (winter) t = when (t) {
                Terrain.MAIN_STREET -> t // 压实雪路仍快（策划：官道雨天不泥，主街同理）
                Terrain.LANE, Terrain.RAMMED -> Terrain.SNOW
                else -> if (t.coef > Terrain.SNOW.coef) Terrain.SNOW else t
            }
            terrain[idx] = t
            street[idx] = t == Terrain.MAIN_STREET || t == Terrain.OFFICIAL_ROAD
        }
        val g = Grid(terrain, street)
        if (gridCache.size > 4) gridCache.clear()
        gridCache[key] = g
        return g
    }

    /** 落点/站位是否被建筑/深水阻挡（飞行落地判定）。 */
    fun isBlocked(seed: Int, x: Double, y: Double, winter: Boolean = false): Boolean {
        val g = gridFor(seed, winter)
        val gx = floor((x - MIN) / CELL).toInt().coerceIn(0, N - 1)
        val gy = floor((y - MIN) / CELL).toInt().coerceIn(0, N - 1)
        return g.terrain[gy * N + gx] == null
    }

    fun terrainAt(seed: Int, x: Double, y: Double, winter: Boolean = false): Terrain {
        val g = gridFor(seed, winter)
        val gx = floor((x - MIN) / CELL).toInt().coerceIn(0, N - 1)
        val gy = floor((y - MIN) / CELL).toInt().coerceIn(0, N - 1)
        return g.terrain[gy * N + gx] ?: Terrain.GRASS
    }

    private fun nearestFree(g: Grid, x: Double, y: Double): Int {
        var gx = floor((x - MIN) / CELL).toInt().coerceIn(0, N - 1)
        var gy = floor((y - MIN) / CELL).toInt().coerceIn(0, N - 1)
        if (g.terrain[gy * N + gx] != null) return gy * N + gx
        for (r in 1..24) {
            for (dy in -r..r) for (dx in -r..r) {
                val nx = gx + dx; val ny = gy + dy
                if (nx in 0 until N && ny in 0 until N && g.terrain[ny * N + nx] != null)
                    return ny * N + nx
            }
        }
        return gy * N + gx
    }

    /**
     * A* 寻路（iso 单位坐标）。代价=用时秒，启发=直线距离/最高速。
     * 返回平滑后路径；无路返回 null。
     */
    fun route(seed: Int, fromX: Double, fromY: Double, toX: Double, toY: Double,
              winter: Boolean = false, gait: Gait = Gait.WALK): Route? {
        val g = gridFor(seed, winter)
        val start = nearestFree(g, fromX, fromY)
        val goal = nearestFree(g, toX, toY)
        val gx = goal % N; val gy = goal / N
        val gScore = DoubleArray(N * N) { Double.POSITIVE_INFINITY }
        val came = IntArray(N * N) { -1 }
        val closed = BooleanArray(N * N)
        // 简单二叉堆（f 值 + idx 打包进 Long 的优先队列用 java.util）
        val open = java.util.PriorityQueue<Long>()
        fun pack(f: Double, idx: Int): Long =
            ((f * 1000).toLong().coerceIn(0, (1L shl 40) - 1) shl 24) or idx.toLong()
        gScore[start] = 0.0
        open.add(pack(0.0, start))
        val maxSpeed = gait.ms * Terrain.OFFICIAL_ROAD.coef
        var found = false
        while (open.isNotEmpty()) {
            val cur = (open.poll() and 0xFFFFFF).toInt()
            if (closed[cur]) continue
            closed[cur] = true
            if (cur == goal) { found = true; break }
            val cx = cur % N; val cy = cur / N
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = cx + dx; val ny = cy + dy
                if (nx !in 0 until N || ny !in 0 until N) continue
                val nIdx = ny * N + nx
                val terr = g.terrain[nIdx] ?: continue
                if (dx != 0 && dy != 0) { // 防斜穿墙角
                    if (g.terrain[cy * N + nx] == null || g.terrain[ny * N + cx] == null) continue
                }
                val stepM = CELL * M_PER_UNIT * if (dx != 0 && dy != 0) sqrt(2.0) else 1.0
                val cost = stepM / (gait.ms * terr.coef)
                val ng = gScore[cur] + cost
                if (ng < gScore[nIdx]) {
                    gScore[nIdx] = ng; came[nIdx] = cur
                    val hM = hypot((gx - nx) * CELL, (gy - ny) * CELL) * M_PER_UNIT
                    open.add(pack(ng + hM / maxSpeed, nIdx))
                }
            }
        }
        if (!found) return null
        // 回溯
        val cells = ArrayList<Int>()
        var c = goal
        while (c != -1) { cells.add(c); if (c == start) break; c = came[c] }
        cells.reverse()
        val raw = cells.map { Pt(MIN + (it % N + 0.5) * CELL, MIN + (it / N + 0.5) * CELL) }
        // 路径平滑：视线可达且不穿障碍则抄近道（采样判格）
        fun losClear(a: Pt, b: Pt): Boolean {
            val steps = max(2, (hypot(b.x - a.x, b.y - a.y) / (CELL * 0.5)).toInt())
            for (i in 1 until steps) {
                val t = i.toDouble() / steps
                val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
                val cx = floor((x - MIN) / CELL).toInt(); val cy = floor((y - MIN) / CELL).toInt()
                if (cx !in 0 until N || cy !in 0 until N) return false
                if (g.terrain[cy * N + cx] == null) return false
            }
            return true
        }
        val smooth = ArrayList<Pt>()
        smooth.add(Pt(fromX, fromY))
        var i = 0
        val pts = listOf(Pt(fromX, fromY)) + raw + Pt(toX, toY)
        while (i < pts.size - 1) {
            var j = pts.size - 1
            while (j > i + 1 && !losClear(pts[i], pts[j])) j--
            smooth.add(pts[j]); i = j
        }
        // 统计：长度 / 主街占比 / 用时（沿平滑路径采样地表）
        var lenM = 0.0; var streetM = 0.0; var secs = 0.0
        for (k in 0 until smooth.size - 1) {
            val a = smooth[k]; val b = smooth[k + 1]
            val segM = hypot(b.x - a.x, b.y - a.y) * M_PER_UNIT
            lenM += segM
            val steps = max(1, (segM / 1.3).toInt())
            for (s2 in 0 until steps) {
                val t = (s2 + 0.5) / steps
                val terr = terrainAt(seed, a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, winter)
                if (terr == Terrain.MAIN_STREET || terr == Terrain.OFFICIAL_ROAD)
                    streetM += segM / steps
                secs += (segM / steps) / (gait.ms * terr.coef)
            }
        }
        return Route(smooth, lenM, if (lenM > 0) streetM / lenM else 0.0, secs)
    }

    /** 沿路径按弧长取点（NPC/玩家自动行走共用），返回点+朝向。 */
    fun pointAt(route: Route, distM: Double): Pt {
        var remain = distM
        for (k in 0 until route.points.size - 1) {
            val a = route.points[k]; val b = route.points[k + 1]
            val segM = hypot(b.x - a.x, b.y - a.y) * M_PER_UNIT
            if (remain <= segM) {
                val t = if (segM == 0.0) 0.0 else remain / segM
                return Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
            }
            remain -= segM
        }
        return route.points.last()
    }
}
