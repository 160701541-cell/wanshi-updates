package com.wanshi.game

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

import com.wanshi.game.render3d.GaitPose

/**
 * 村落可玩闭环: 寻路行走 + 步态相位 (施工线12, 2026-12-19)。
 *
 * 根因 (黑板 #8 人物僵尸漂移 / #9 按键漂移瞬移 未销):
 *  1. Filament 主场景 Village3DScene 的 NPC 用 Crowd.posAt 直线往返,
 *     从不走 PathSpeed A* —— 穿墙穿屋、速度与地表无关; 只有旧 IsoScene
 *     接了寻路。同一 NPC 两套位置真值, 点选/距离/渲染对不上。
 *  2. 步态相位 = tSec × 步频: 速度一变相位跳变 = 滑步; 端点 smoothstep
 *     减速时脚还在满速摆。相位必须由走过的距离积分 (距离/步长)。
 *  3. 玩家行动走位 walkTarget 直线奔向目标穿建筑, 速度恒定不看地表;
 *     点地寻路追当前点 (无前瞻) 转弯摆动, 卡住无检测无重寻路。
 *
 * 本文件纯逻辑无 Android 依赖, 玩家/NPC 共用同一套 (规则对称):
 *  - Coord: 归一化 <-> iso 坐标单一真值 (此前 MainActivity/IsoScene 各写一份)。
 *  - NpcWalker: NPC 沿 A* 路径往返 + 端点驻足 + 缓入缓出 + 真瞬时速度/朝向。
 *  - RouteFollower: 玩家点地/行动走位沿路径跟随, 前瞻点+到点减速+卡住重寻路。
 *  - GaitPhase: 距离积分步态相位, 静止<->行走幅度交叉淡化, 不滑步不跳相。
 */
object VillageWalk {

    // ---------- 坐标单一真值 ----------
    // 归一化 (playerX/playerY, Crowd x/laneY) <-> iso 单位 (PathSpeed 网格)。
    // 锚: wx = 1.4 + nx*33, wy = 3.8 + (ny-0.58)*57 (与既有三处硬编码一致)。
    fun isoX(nx: Double): Double = 1.4 + nx * 33.0
    fun isoY(ny: Double): Double = 3.8 + (ny - 0.58) * 57.0
    fun normX(ix: Double): Float = ((ix - 1.4) / 33.0).toFloat()
    fun normY(iy: Double): Float = (0.58 + (iy - 3.8) / 57.0).toFloat()

    /** 归一化坐标两点间真实距离 (米): 世界 150m x 126m (VillageMesh)。 */
    fun distM(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = (bx - ax) * 150f; val dz = (by - ay) * 126f
        return hypot(dx.toDouble(), dz.toDouble()).toFloat()
    }

    // ---------- 步态相位: 距离积分, 不滑步 ----------
    /**
     * 每角色一份 (渲染层按 seed 缓存)。advance 用真实速度积分:
     * 相位增量 = 距离 / 步长 × π (一步半个摆动周期), 脚落点与地面
     * 移动严格同步, 加减速/停步都不滑。blend 0=站立呼吸 1=满幅行走,
     * 起停 0.25s 交叉淡化, 不再站/走硬切。
     */
    class GaitPhase {
        var phaseRad: Float = 0f; private set
        var blend: Float = 0f; private set
        var distM: Float = 0f; private set

        fun advance(speedMs: Float, dtSec: Float,
                    heightScale: Float = 1f, seed: Int = 0): Float {
            // 根因修复: 旧版 dt 钳到 0.05s 直接丢弃多余时长, 低帧率/
            // 大 dt 时相位只积一半距离 = 脚滑 (10fps 时恰少一倍)。
            // 改子步积分: 总时长封顶 0.5s (切后台回来不瞬间转圈),
            // 切成 <=0.05s 子步逐段积满, 与分帧粒度无关。
            if (!speedMs.isFinite() || !dtSec.isFinite()) return phaseRad
            var remain = dtSec.coerceIn(0f, 0.5f)
            val v = abs(speedMs)
            val target = if (v >= GaitPose.STOP_SPEED_MS) 1f else 0f
            while (remain > 0f) {
                val dt = minOf(remain, 0.05f)
                // blend 先更新: stride 与 swingPhase 的 amp 须用同一 blend
                // 同出 gaitSolve(v,hs,seed,blend), 否则起停段对不上账滑步
                val k = (dt / 0.25f).coerceIn(0f, 1f)
                blend += (target - blend) * k
                if (v > 0.02f) {
                    // 步长随身高单源解, 旧 (0.55+0.16v) 不含 hs 致孩童滑移
                    // +0.36m/步 (dispatch-2345 量化), 现构造上滑移=0
                    val stride = GaitPose.gaitSolve(v, heightScale, seed, blend).strideM
                    if (stride > 0f) phaseRad += (v * dt / stride) * PI.toFloat()
                    distM += v * dt
                    if (phaseRad > 1e4f) phaseRad %= (2f * PI.toFloat())
                }
                remain -= dt
            }
            return phaseRad
        }
    }

    // ---------- NPC 沿 A* 路径行走 ----------
    data class Sample(
        val x: Float, val y: Float,        // 归一化坐标
        val headingRad: Float,             // 世界朝向 atan2(dx,dz) 口径
        val speedMs: Float,                // 真瞬时速度 (驻足/端点=0)
        val walking: Boolean,
        val distAlongM: Float              // 本程已走距离 (步态相位积分用)
    )

    /**
     * 一名行走 NPC 的路径行者: 起点 (x0,laneY) <-> 终点 (x1,laneY) 走 A*,
     * 到端点驻足 dwellSec (商贩停摊/路人歇脚, 由 seed 确定 2.5..6s),
     * 行走段 smoothstep 缓入缓出但峰值速度封顶 gait 速度 ×1.35,
     * 瞬时速度 = 弧长导数, 与步态/动作状态同源。无路 (route=null)
     * 时退回 Crowd.posAt 直线 (调用方判 null), 不穿墙硬走。
     */
    class NpcWalker(
        val route: PathSpeed.Route,
        val gait: PathSpeed.Gait = PathSpeed.Gait.WALK,
        val dwellSec: Float = 4f,
        val phase01: Float = 0f
    ) {
        /** 单程时长: 路径预计用时 (地表已计入), 封顶防短程龟速。 */
        val legSec: Double = max(route.seconds, route.lengthM / (gait.ms * 1.35))
        val periodSec: Double = (legSec + dwellSec) * 2.0

        fun sample(tSec: Float): Sample {
            val period = periodSec
            var tt = (tSec.toDouble() + phase01 * period) % period
            if (tt < 0) tt += period
            val legSpan = legSec + dwellSec
            val outbound = tt < legSpan
            val lt = if (outbound) tt else tt - legSpan
            // 驻足段: 停在端点, 速度 0, 朝向保持来向 (转身由渲染层平滑)
            if (lt >= legSec) {
                val endDist = if (outbound) route.lengthM else 0.0
                val p = PathSpeed.pointAt(route, endDist)
                return Sample(normX(p.x), normY(p.y),
                    headingAt(endDist, outbound), 0f, false,
                    if (outbound) route.lengthM.toFloat() else 0f)
            }
            val u = lt / legSec                       // 0..1 本程进度
            val eased = u * u * (3.0 - 2.0 * u)       // smoothstep
            val dEased = 6.0 * u * (1.0 - u)          // 导数, 端点 0 中段 1.5
            val along = if (outbound) eased * route.lengthM
                        else (1.0 - eased) * route.lengthM
            val speed = (dEased * route.lengthM / legSec).toFloat()
            val p = PathSpeed.pointAt(route, along)
            return Sample(normX(p.x), normY(p.y),
                headingAt(along, outbound), speed, speed >= 0.15f,
                (if (outbound) eased else 1.0 - eased).toFloat() * route.lengthM.toFloat())
        }

        /** 路径切线朝向 (世界坐标: iso 差分换算米制再 atan2)。 */
        private fun headingAt(alongM: Double, outbound: Boolean): Float {
            val e = 0.6
            val a = PathSpeed.pointAt(route, max(0.0, alongM - e))
            val b = PathSpeed.pointAt(route, min(route.lengthM, alongM + e))
            var dx = (normX(b.x) - normX(a.x)) * 150f
            var dz = (normY(b.y) - normY(a.y)) * 126f
            if (!outbound) { dx = -dx; dz = -dz }
            if (abs(dx) < 1e-4f && abs(dz) < 1e-4f) return if (outbound) 1.5708f else -1.5708f
            return atan2(dx.toDouble(), dz.toDouble()).toFloat()
        }
    }

    /**
     * 为行走 NPC 建路径行者 (带缓存键: seed+l1Seed+winter, 冬季地表变
     * 必须重算 —— 旧 IsoScene 缓存键漏 winter 是 bug)。无路返回 null。
     */
    fun npcWalker(seed: Int, l1Seed: Int, winter: Boolean,
                  x0: Float, x1: Float, laneY: Float,
                  phase: Float): NpcWalker? {
        val route = PathSpeed.route(l1Seed,
            isoX(x0.toDouble()), isoY(laneY.toDouble()),
            isoX(x1.toDouble()), isoY(laneY.toDouble()), winter) ?: return null
        if (route.lengthM < 1.0) return null
        val dwell = 2.5f + SceneDynamics.hash01(seed * 41 + 7) * 3.5f
        return NpcWalker(route, PathSpeed.Gait.WALK, dwell,
            phase01 = (phase % 6.2832f) / 6.2832f)
    }

    // ---------- 玩家路径跟随 (点地寻路 + 行动走位共用) ----------
    enum class FollowState { MOVING, ARRIVED, STUCK }

    /**
     * 沿 A* 路径跟随: 前瞻点 (lookahead 1.2m) 防转弯摆动; 目标速度 =
     * 步态×地表, 余程 <3m 线性减速到 0.35m/s 到点不 overshoot;
     * 卡住检测: 目标速度 >0.5 而实际位移 <0.05m/s 持续 2.5s -> STUCK,
     * 调用方以当前点重寻路 (最多 2 次后放弃并提示), 不再原地蹭墙。
     */
    class RouteFollower(val route: PathSpeed.Route) {
        var distM: Float = 0f; private set
        private var stuckSec: Float = 0f
        var repathCount: Int = 0; private set

        val remainingM: Float get() = max(0f, route.lengthM.toFloat() - distM)

        /** 前瞻目标点 (归一化), 移动循环朝它给目标速度。 */
        fun lookaheadNorm(): Pair<Float, Float> {
            val p = PathSpeed.pointAt(route,
                min(route.lengthM, distM.toDouble() + LOOKAHEAD_M))
            return normX(p.x) to normY(p.y)
        }

        fun targetSpeedMs(terrain: PathSpeed.Terrain,
                          gait: PathSpeed.Gait = PathSpeed.Gait.HURRY): Float {
            val base = PathSpeed.speedMs(gait, terrain).toFloat()
            val remain = remainingM
            return if (remain >= 3f) base
                   else max(0.35f, base * remain / 3f)
        }

        /**
         * 每帧推进。actualSpeedMs=速度积分器真实速度, posErrM=玩家与
         * 路径当前点距离 (偏离过大说明被推离/穿模, 不计入进度)。
         */
        fun advance(actualSpeedMs: Float, dtSec: Float, posErrM: Float): FollowState {
            val dt = dtSec.coerceIn(0f, 0.05f)
            if (posErrM < 2.5f) distM += actualSpeedMs * dt
            if (remainingM <= ARRIVE_M && posErrM < 1.2f) return FollowState.ARRIVED
            stuckSec = if (actualSpeedMs < 0.05f && remainingM > ARRIVE_M)
                stuckSec + dt else 0f
            if (stuckSec >= STUCK_SEC) {
                stuckSec = 0f
                return if (repathCount < MAX_REPATH) {
                    repathCount++; FollowState.STUCK
                } else FollowState.ARRIVED // 重寻路耗尽: 停下, 不无限蹭墙
            }
            return FollowState.MOVING
        }

        companion object {
            const val LOOKAHEAD_M = 1.2
            const val ARRIVE_M = 0.35f
            const val STUCK_SEC = 2.5f
            const val MAX_REPATH = 2
        }
    }

    /**
     * 行动走位/点地统一规划: 归一化起终点 -> A* 路径跟随器。
     * 终点在建筑内/水里时 PathSpeed.nearestFree 自动吸附到最近可达格
     * (门口), 玩家走到门口做动作, 不再直线穿墙到屋内坐标。
     */
    fun planWalk(seed: Int, winter: Boolean,
                 fromX: Float, fromY: Float,
                 toX: Float, toY: Float): RouteFollower? {
        val route = PathSpeed.route(seed,
            isoX(fromX.toDouble()), isoY(fromY.toDouble()),
            isoX(toX.toDouble()), isoY(toY.toDouble()), winter) ?: return null
        return RouteFollower(route)
    }


    // ---------- 碰撞滑动 (线28: 玩家手动/跟随共用, 规则对称) ----------
    data class SlideResult(val x: Float, val y: Float, val hitX: Boolean, val hitY: Boolean)

    /**
     * 轴分离碰撞滑动: 先 X 后 Y, 撞墙只停该轴、另一轴继续 = 贴墙滑,
     * 不再摇杆穿墙/涉深水 (此前积分只钳 -3..4 大盒, isBlocked 仅飞行落点调用)。
     * blocked 以 iso 坐标判 (PathSpeed.isBlocked 口径); 半径 0.3m 四向采样
     * 防肩膀蹭进墙角; 子步 <=0.25m 防冲刺 4.6m/s x dt钳0.05=0.23m 穿薄墙。
     * 当前点已在障碍内 (出生/室内/被推入) 时放行该轴, 保证能走出来不锁死。
     */
    fun slideMove(blocked: (Double, Double) -> Boolean,
                  fromX: Float, fromY: Float,
                  dxM: Float, dyM: Float): SlideResult {
        val rU = 0.3 / PathSpeed.M_PER_UNIT // 半径 iso 单位
        fun freeAt(nx: Float, ny: Float): Boolean {
            val ix = isoX(nx.toDouble()); val iy = isoY(ny.toDouble())
            return !blocked(ix, iy) && !blocked(ix + rU, iy) && !blocked(ix - rU, iy) &&
                !blocked(ix, iy + rU) && !blocked(ix, iy - rU)
        }
        var x = fromX; var y = fromY; var hitX = false; var hitY = false
        val steps = max(1, (max(abs(dxM), abs(dyM)) / 0.25f).toInt() + 1)
        repeat(steps) {
            val sx = dxM / steps / 150f; val sy = dyM / steps / 126f
            if (sx != 0f) {
                if (freeAt(x + sx, y) || !freeAt(x, y)) x += sx else hitX = true
            }
            if (sy != 0f) {
                if (freeAt(x, y + sy) || !freeAt(x, y)) y += sy else hitY = true
            }
        }
        return SlideResult(x.coerceIn(-3f, 4f), y.coerceIn(-1f, 2.5f), hitX, hitY)
    }

    /** 驻足/交谈微动作相位 (呼吸), 与步态相位分离防串扰。 */
    fun idleBreath(tSec: Float, seed: Int): Float =
        sin(tSec * 1.6f + seed) * 0.03f
}
