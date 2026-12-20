package com.wanshi.game.render3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 步态纯逻辑: 摆臂摆腿/朝向平滑/矩阵合成, 无Android依赖可单测。
 *  2026-12-17真机判定NPC漂移玩家木头人: 旧版整块静态网格+仅上下bob+朝向左右两档。 */
object GaitPose {
    data class Swing(val legL: Float, val legR: Float, val armL: Float, val armR: Float,
                     val bob: Float, val lean: Float,
                     val sway: Float = 0f, val twist: Float = 0f)

    /** 个体步态档案: 同模僵尸根因是全员共用一套步频/幅度/摆臂, seed 只错相位。
     *  由 seed 确定性派生每人步频/步幅/摆臂/起伏/侧摆/扭转/驼背/呼吸, 同一人恒定,
     *  不同人可辨。范围按常人步态: 步频±12%, 步幅±20%, 摆臂 0.45~1.05 倍腿幅
     *  (含几乎不摆臂的拘谨者与大摆臂者), 驼背前倾 0~0.10rad (老者/负重感)。 */
    data class GaitProfile(val freqMul: Float, val ampMul: Float, val armMul: Float,
                           val bobMul: Float, val swayMul: Float, val twistMul: Float,
                           val hunch: Float, val breathHz: Float, val tempoMul: Float)

    private fun hash01(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    fun profile(seed: Int): GaitProfile = GaitProfile(
        freqMul = 0.88f + hash01(seed, 1) * 0.24f,
        ampMul = 0.80f + hash01(seed, 2) * 0.40f,
        armMul = 0.45f + hash01(seed, 3) * 0.60f,
        bobMul = 0.6f + hash01(seed, 4) * 0.9f,
        swayMul = 0.5f + hash01(seed, 5) * 1.1f,
        twistMul = 0.4f + hash01(seed, 6) * 1.2f,
        hunch = hash01(seed, 7) * 0.10f,
        breathHz = 1.3f + hash01(seed, 8) * 0.7f,
        tempoMul = 0.8f + hash01(seed, 9) * 0.45f
    )

    /** 停步阈值单一真值 (m/s): 低于此播动作姿态, 高于此强制步态。
     *  旧三口径 (VillageWalk 0.15 / 控制器 0.4 / 玩家 0.05) 致边滑边交谈。 */
    const val STOP_SPEED_MS = 0.15f
    /** 走/跑分界 (m/s, 草案): 以上允许腾空相 flight, 以下提步频缩步长。 */
    const val RUN_SPEED_MS = 2.2f

    /** gaitSolve 同源输出: 步长/髋摆幅/步频/腾空行程, 禁再各处自写公式。 */
    data class GaitSolution(val strideM: Float, val ampRad: Float,
                            val freqHz: Float, val flightM: Float)

    /**
     * 步长随身高、脚不滑移的单源解 (actions-patch-0033, 参数草案待录屏调):
     * 腿长 L=0.64*hs (m, 同控制器髋枢轴高); 目标步频
     * f=clamp(1.55*sqrt(v/1.17)/sqrt(hs),0.9,3.2)*freqMul (步/s, 个体差异
     * 只进 f, ampMul 废除——旧版 ampMul 只改摆幅不改步长=每人滑法不同);
     * stride=v/f; amp 由 stride 反解 asin((stride-flight)/(2L)), 构造上
     * 滑移 stride-(2L*sin(amp)+flight)=0。走态 stride 超 2L*sin(0.80) 时
     * 提 f 缩 stride (孩童小步快频, 不腾空不滑); 跑态超出记 flight
     * (上限 0.50m/步, 再超提 f)。blend 同步缩放 stride 与 flight 后反解
     * amp, 不再 amp*blend (起停段旧滑移根因)。调用方须以同一
     * (v,hs,seed,blend) 取 stride 积相位、取 amp 摆腿, 两者才对账。
     * 上游仍须按 maxWalkSpeedMs/maxRunSpeedMs 钳速度: 超速时本函数以
     * 超常步频保不滑 (婴童 hs=0.32 走速上限约 0.94m/s), 不许真给该速度。
     */
    fun gaitSolve(speedMs: Float, heightScale: Float, seed: Int,
                  blend: Float = 1f): GaitSolution {
        val v = abs(speedMs)
        val hs = heightScale.coerceIn(0.2f, 1.4f)
        if (!v.isFinite() || v < 0.02f) return GaitSolution(0f, 0f, 0f, 0f)
        val legM = 0.64f * hs
        var freq = (1.55f * sqrt(v / 1.17f) / sqrt(hs) * profile(seed).freqMul)
            .coerceIn(0.9f, 3.2f)
        var stride = v / freq
        val ampMax = if (v < RUN_SPEED_MS) 0.80f else 0.95f
        val maxGeom = 2f * legM * sin(ampMax)
        var flight = 0f
        if (stride > maxGeom) {
            if (v < RUN_SPEED_MS) { stride = maxGeom; freq = v / stride }
            else {
                flight = (stride - maxGeom).coerceAtMost(0.50f)
                if (stride > maxGeom + 0.50f) { stride = maxGeom + 0.50f; freq = v / stride }
            }
        }
        val k = 0.35f + 0.65f * blend.coerceIn(0f, 1f)
        val strideEff = stride * k
        val flightEff = flight * k
        val amp = asin(((strideEff - flightEff) / (2f * legM)).coerceIn(0f, 1f))
        return GaitSolution(strideEff, amp, if (strideEff > 0f) v / strideEff else 0f, flightEff)
    }

    /** 该身高走态速度上限 (m/s): 步频上限 3.2 步/s × 最大几何步长。 */
    fun maxWalkSpeedMs(heightScale: Float): Float =
        3.2f * 2f * 0.64f * heightScale.coerceIn(0.2f, 1.4f) * sin(0.80f)

    /** 该身高跑态速度上限 (m/s): 步频上限 × (最大几何步长+腾空上限)。 */
    fun maxRunSpeedMs(heightScale: Float): Float =
        3.2f * (2f * 0.64f * heightScale.coerceIn(0.2f, 1.4f) * sin(0.95f) + 0.50f)

    /** phase弧度; speedMs决定步频与幅度, 静止呼吸微摆不僵死。个体差异见 profile。 */
    fun swing(tSec: Float, speedMs: Float, seed: Int): Swing {
        val p = profile(seed)
        if (speedMs < 0.15f) {
            val br = sin(tSec * p.breathHz + seed) * 0.03f
            return Swing(0f, 0f, br * p.armMul, -br * p.armMul,
                sin(tSec * p.breathHz + seed) * 0.006f * p.bobMul, 0.01f + p.hunch,
                sway = sin(tSec * p.breathHz * 0.5f + seed) * 0.012f * p.swayMul,
                twist = sin(tSec * p.breathHz * 0.5f + seed * 2.1f) * 0.015f * p.twistMul)
        }
        val freq = (3.2f + speedMs * 1.9f) * p.freqMul // 步频随速度与个体, 脚不滑步
        val ph = tSec * freq + seed * 1.7f
        // amp 改 gaitSolve 反解 (hs 未知按 1, 仅旧时间相位路径; 主路径 swingPhase 传真 hs)
        val amp = gaitSolve(speedMs, 1f, seed).ampRad
        val s = sin(ph)
        // 僵尸感修复: 左右侧摆(重心转移)+腰胯扭转+双倍频起伏, 幅度因人而异
        return Swing(
            legL = s * amp, legR = -s * amp,
            armL = -s * amp * p.armMul, armR = s * amp * p.armMul,
            bob = abs(cos(ph)) * 0.055f * p.bobMul,
            lean = 0.06f + speedMs * 0.02f + p.hunch,
            sway = cos(ph) * 0.055f * p.swayMul, twist = s * 0.09f * p.twistMul
        )
    }

    /**
     * 距离积分相位版摆动 (施工线12): phaseRad 由 VillageWalk.GaitPhase
     * 按走过距离/步长积分, blend=站走交叉淡化 0..1。速度变化不跳相、
     * 停步脚落地面不滑, 替代 swing(tSec,...) 的时间相位 (滑步根源)。
     */
    fun swingPhase(phaseRad: Float, blend: Float, speedMs: Float, seed: Int,
                   heightScale: Float = 1f): Swing {
        // 个体档案与 swing() 共用 profile(seed): 接线后不得退回全员同幅同摆
        // (同模僵尸根因); amp/stride 同出 gaitSolve(v,hs,seed,blend),
        // 与 GaitPhase.advance 同参数取 stride 积相位, 脚-地面零滑移。
        val p = profile(seed)
        val b = blend.coerceIn(0f, 1f)
        val sol = gaitSolve(speedMs, heightScale, seed, b)
        val amp = sol.ampRad
        // 腾空抛物峰值 0.06~0.12m (草案), 与 flight 同源, 跑态才有
        val flightBob = if (sol.flightM > 0f)
            (0.06f + sol.flightM * 0.12f).coerceAtMost(0.12f) * abs(sin(phaseRad)) else 0f
        val s = sin(phaseRad); val c = cos(phaseRad)
        val br = sin(phaseRad * 0.5f + seed) * 0.03f * p.armMul * (1f - b)
        return Swing(
            legL = s * amp, legR = -s * amp,
            armL = -s * amp * 0.85f * p.armMul + br,
            armR = s * amp * 0.85f * p.armMul - br,
            bob = abs(c) * 0.055f * p.bobMul * b + 0.006f * p.bobMul * (1f - b) + flightBob,
            lean = 0.01f + p.hunch +
                (if (speedMs >= RUN_SPEED_MS) 0.12f + speedMs * 0.03f
                 else 0.05f + speedMs * 0.02f) * b,
            sway = c * 0.055f * p.swayMul * b, twist = s * 0.09f * p.twistMul * b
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
    // 情境分开 (0033 草案, 单关节近似, 膝/肘/踝拆节 P0-P2 后精修):
    // 采集/砍挖不再共用劳作5, 施法/格挡/闪避不再共用攻击1,
    // 吃喝/读书不再挤交谈4, 修炼2/采集9/战斗1/11/12/13 各走各的入口。
    const val ACTION_GATHER = 9    // 采集采摘
    const val ACTION_CHOP = 10     // 砍伐挖矿
    const val ACTION_CAST = 11     // 施法
    const val ACTION_BLOCK = 12    // 格挡
    const val ACTION_DODGE = 13    // 闪避 (位移由调用方同源给, 本姿态不自带)
    const val ACTION_BOW = 14      // 作揖鞠躬
    const val ACTION_EAT = 15      // 吃喝
    const val ACTION_READ = 16     // 读书
    const val ACTION_JUMP = 17     // 跳跃落地 (高度由物理 altM, 本姿态只收腿)
    const val ACTION_HIT = 18      // 受击后仰 (与倒地6分开)
    const val ACTION_DEAD = 19     // 死亡倒下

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
        // 动作节奏因人而异 (tempoMul 0.8~1.25), 交谈/劳作/呼吸不再全员同拍
        val ph = tSec * 2.2f * profile(seed).tempoMul + seed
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
            9 -> { // 采集: 弯腰双臂前伸摘取, 1.6s/次末停顿 (草案)
                val k = (tSec / 1.6f + seed * 0.11f) % 1f
                val reach = if (k < 0.8f) sin(k / 0.8f * PI.toFloat()) else 0f
                ActionPose(-0.5f - reach * 0.6f, -0.5f - reach * 0.6f,
                    0.3f, 0.3f, -0.08f, 0.7f + reach * 0.15f, 0f)
            }
            10 -> { // 砍伐挖矿: 双臂同相高举劈下, 1.1s/次劈下占0.25s (草案)
                val k = (tSec / 1.1f + seed * 0.11f) % 1f
                val arm = if (k < 0.77f) -0.6f - (k / 0.77f) * 1.6f
                          else -2.2f + (k - 0.77f) / 0.23f * 1.6f
                ActionPose(arm, arm, 0.18f, -0.12f, 0f,
                    0.35f + (arm + 2.2f) / 1.6f * 0.3f, 0f)
            }
            11 -> ActionPose( // 施法: 弓步右臂平举左臂收腰, 起手后维持微呼吸
                0.4f, -1.57f + sin(ph * 0.7f) * 0.05f,
                0.3f, -0.3f, -0.05f, 0.15f, 0f)
            12 -> ActionPose( // 格挡: 双臂交叉胸前 (单关节近似) 下沉维持
                -0.9f, -0.9f, 0.2f, 0.2f, -0.04f, 0.2f, 0f)
            13 -> ActionPose( // 闪避: 侧倾收腿, 侧移0.6m/0.35s由调用方给
                0.6f, -0.6f, 0.6f, 0.2f, -0.06f, 0.1f, 0f, twist = 0.35f)
            14 -> { // 作揖: 双臂前合下拜-停-起, 1.8s (草案)
                val k = (tSec / 1.8f + seed * 0.11f) % 1f
                val bow = when { k < 0.39f -> k / 0.39f; k < 0.61f -> 1f
                                 else -> 1f - (k - 0.61f) / 0.39f }
                ActionPose(-0.8f * bow, -0.8f * bow, 0f, 0f, 0f, 0.5f * bow, 0f)
            }
            15 -> { // 吃喝: 坐姿右臂送口, 2.2s/口 (草案; 座高对位另批)
                val k = (tSec / 2.2f + seed * 0.11f) % 1f
                val lift = sin(k * PI.toFloat())
                ActionPose(0.32f, -0.6f - lift * 1.3f,
                    1.25f, 1.18f, -0.40f, 0.12f, 0f)
            }
            16 -> ActionPose( // 读书: 双手持卷静持, 翻页微动每8s (草案)
                -0.9f + sin(tSec * 0.785f + seed) * 0.06f,
                -0.9f - sin(tSec * 0.785f + seed) * 0.06f,
                1.25f, 1.18f, -0.40f, 0.3f, 0f)
            17 -> ActionPose( // 跳跃: 空中收腿双臂外张, 高度随物理 altM
                0.7f, 0.7f, 0.9f, 0.5f, 0f, 0.15f, 0f)
            18 -> ActionPose( // 受击后仰: 后仰双臂外张 (击退位移调用方给)
                0.6f, 0.6f, 0.2f, -0.2f, 0f, -0.35f, 0f)
            19 -> ActionPose( // 死亡: 倒下静止 (倒下0.8s过渡由 TRANSITION 混合)
                0.9f, -0.6f, 0.15f, 0.05f, -0.78f, 0f, -1.5f)
            else -> null
        }
    }
}
