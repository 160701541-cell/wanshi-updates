package com.wanshi.game.render3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** 步态纯逻辑: 摆臂摆腿/朝向平滑/矩阵合成, 无Android依赖可单测。
 *  2026-12-17真机判定NPC漂移玩家木头人: 旧版整块静态网格+仅上下bob+朝向左右两档。 */
object GaitPose {
    data class Swing(val legL: Float, val legR: Float, val armL: Float, val armR: Float,
                     val bob: Float, val lean: Float,
                     val sway: Float = 0f, val twist: Float = 0f)

    /** phase弧度; speedMs决定步频与幅度, 静止呼吸微摆不僵死。 */
    fun swing(tSec: Float, speedMs: Float, seed: Int): Swing {
        if (speedMs < 0.15f) {
            val br = sin(tSec * 1.6f + seed) * 0.03f
            return Swing(0f, 0f, br, -br, sin(tSec * 1.6f + seed) * 0.006f, 0.01f,
                sway = sin(tSec * 0.8f + seed) * 0.012f)
        }
        val freq = 3.2f + speedMs * 1.9f // 步频随速度, 脚不滑步漂移
        val ph = tSec * freq + seed * 1.7f
        val amp = (0.35f + speedMs * 0.16f).coerceAtMost(0.62f)
        val s = sin(ph)
        // 僵尸感修复: 左右侧摆(重心转移)+腰胯扭转+双倍频起伏, 不再直挺滑行
        return Swing(
            legL = s * amp, legR = -s * amp,
            armL = -s * amp * 0.85f, armR = s * amp * 0.85f,
            bob = abs(cos(ph)) * 0.055f, lean = 0.06f + speedMs * 0.02f,
            sway = cos(ph) * 0.055f, twist = s * 0.09f
        )
    }

    /** 朝向最短弧平滑, 转身不瞬跳。 */
    fun lerpHeading(cur: Float, target: Float, k: Float): Float {
        var d = (target - cur) % (2f * PI.toFloat())
        if (d > PI) d -= 2f * PI.toFloat()
        if (d < -PI) d += 2f * PI.toFloat()
        return cur + d * k.coerceIn(0f, 1f)
    }

    /** 列主序4x4乘法 a*b。 */
    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(16)
        for (col in 0..3) for (row in 0..3) {
            var sum = 0f
            for (k in 0..3) sum += a[k * 4 + row] * b[col * 4 + k]
            o[col * 4 + row] = sum
        }
        return o
    }

    /** 根矩阵带俯仰 (躺/倒地)。 */
    fun rootMatPitch(x: Float, y: Float, z: Float, headingRad: Float, pitch: Float): FloatArray {
        val base = rootMat(x, y, z, headingRad)
        if (pitch == 0f) return base
        val co = cos(pitch); val si = sin(pitch)
        val local = floatArrayOf(1f, 0f, 0f, 0f, 0f, co, si, 0f, 0f, -si, co, 0f, 0f, 0f, 0f, 1f)
        return mul(base, local)
    }

    fun rootMat(x: Float, y: Float, z: Float, headingRad: Float): FloatArray {
        val co = cos(headingRad); val si = sin(headingRad)
        return floatArrayOf(co, 0f, -si, 0f, 0f, 1f, 0f, 0f,
            si, 0f, co, 0f, x, y, z, 1f)
    }

    /** 部件矩阵: 根 * 平移枢轴 * 绕X摆动(前后摆)。 */
    fun partMat(root: FloatArray, px: Float, py: Float, pz: Float, swingX: Float): FloatArray {
        val co = cos(swingX); val si = sin(swingX)
        val local = floatArrayOf(1f, 0f, 0f, 0f, 0f, co, si, 0f,
            0f, -si, co, 0f, px, py, pz, 1f)
        return mul(root, local)
    }

    // ---- 动作库 (真机清单): 0行走 1攻击挥砍 2打坐修炼 3躺卧休息 4交谈 5劳作
    //      6受伤倒地 7坐姿歇息 8站立呼吸。NPC 行为->动作映射见 NpcAnimState,
    //      禁止再在构建 Actor 时不传 action 默认 0 (僵尸漂移根因)。
    const val ACTION_WALK = 0
    const val ACTION_ATTACK = 1
    const val ACTION_CULTIVATE = 2
    const val ACTION_LIE = 3
    const val ACTION_TALK = 4
    const val ACTION_LABOR = 5
    const val ACTION_HURT = 6
    const val ACTION_SIT = 7
    const val ACTION_STAND = 8

    data class ActionPose(val armL: Float, val armR: Float, val legL: Float, val legR: Float,
                          val rootY: Float, val lean: Float, val rootPitch: Float,
                          val twist: Float = 0f)

    /** 状态过渡时长(秒): 坐下/起身/倒地/停步都走混合, 不瞬跳姿态。 */
    const val TRANSITION_SEC = 0.38f

    fun smoothStep(k: Float): Float {
        val t = k.coerceIn(0f, 1f); return t * t * (3f - 2f * t)
    }

    /** 两姿态按 smoothstep 混合; k=0 全 from, k=1 全 to。 */
    fun blendPose(from: ActionPose, to: ActionPose, k: Float): ActionPose {
        val t = smoothStep(k)
        fun m(a: Float, b: Float) = a + (b - a) * t
        return ActionPose(m(from.armL, to.armL), m(from.armR, to.armR),
            m(from.legL, to.legL), m(from.legR, to.legR),
            m(from.rootY, to.rootY), m(from.lean, to.lean),
            m(from.rootPitch, to.rootPitch), m(from.twist, to.twist))
    }

    /** 步态转成可混合姿态 (行走/站立与动作库同口径过渡)。 */
    fun swingPose(sw: Swing): ActionPose =
        ActionPose(sw.armL, sw.armR, sw.legL, sw.legR, sw.bob, sw.lean, 0f, sw.twist)

    /** 朝向差最短弧 (弧度, -PI..PI)。 */
    fun headingDelta(cur: Float, target: Float): Float {
        var d = (target - cur) % (2f * PI.toFloat())
        if (d > PI) d -= 2f * PI.toFloat()
        if (d < -PI) d += 2f * PI.toFloat()
        return d
    }

    /** 转身平滑系数按真实 dt 算, 30/60/120Hz 同速转身 (旧版固定 0.25/帧随帧率变)。 */
    fun turnK(dtSec: Float): Float =
        if (dtSec <= 0f) 0f else 1f - kotlin.math.exp(-dtSec * 5.5f)

    fun actionPose(action: Int, tSec: Float, seed: Int): ActionPose? {
        val ph = tSec * 2.2f + seed
        return when (action) {
            1 -> { // 挥砍: 右臂高举劈下循环
                val k = (tSec * 1.6f + seed * 0.13f) % 1f
                val swing = if (k < 0.35f) -2.4f + k / 0.35f * 0.5f
                            else -1.9f + (k - 0.35f) / 0.65f * 3.1f
                ActionPose(0.5f, swing, 0.45f, -0.35f, 0f, 0.28f, 0f)
            }
            2 -> ActionPose( // 打坐: 双腿盘起(大摆角)+双手垂膝+呼吸起伏
                -0.85f, -0.85f, 1.45f, 1.45f,
                -0.52f + sin(ph * 0.7f) * 0.012f, 0.06f, 0f)
            3 -> ActionPose( // 躺坐休息: 身体后仰半躺
                0.25f, 0.25f, 0.15f, 0.3f, -0.42f, -0.5f, -0.55f)
            4 -> ActionPose( // 交谈手势: 双手轮流比划
                -0.7f + sin(ph) * 0.35f, -0.7f + cos(ph) * 0.35f,
                0f, 0f, sin(ph * 2f) * 0.008f, 0.05f, 0f)
            5 -> ActionPose( // 劳作: 弯腰双臂下锄循环
                -0.9f + sin(ph * 1.4f) * 0.55f, -0.9f + sin(ph * 1.4f) * 0.55f,
                0.18f, -0.12f, -0.06f, 0.55f + sin(ph * 1.4f) * 0.14f, 0f)
            6 -> ActionPose( // 受伤倒地: 躺平微颤
                0.9f, -0.6f, 0.12f, -0.08f, -0.78f, 0f, -1.45f)
            7 -> ActionPose( // 坐姿歇息: 双腿前屈坐下, 上身直立微晃 (区别于3躺卧后仰)
                0.32f + sin(ph * 0.6f) * 0.04f, 0.32f - sin(ph * 0.6f) * 0.04f,
                1.25f, 1.18f, -0.40f + sin(ph * 0.6f) * 0.006f, 0.10f, 0f)
            8 -> { // 站立呼吸: 重心微移+双臂微摆, 停步转身/驻足不僵死
                val br = sin(tSec * 1.6f + seed)
                ActionPose(br * 0.05f, -br * 0.05f, 0.03f, -0.03f,
                    br * 0.008f, 0.02f, 0f, sin(tSec * 0.8f + seed) * 0.02f)
            }
            else -> null
        }
    }
}
