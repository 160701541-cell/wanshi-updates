package com.wanshi.game.blackboard // 纯 Kotlin，零 Android 依赖，可 JVM 单测

import kotlin.math.*

/** 非法输入上报口：不崩、不静默吞。主线把 snapshot() 接进一键复制 bug 码。 */
object InputDiagnostics {
    var invalidCount: Int = 0; private set
    var lastReason: String = ""; private set
    fun report(reason: String) { invalidCount++; lastReason = reason }
    fun snapshot(): String = "inputInvalid=$invalidCount last=$lastReason"
    fun resetForTest() { invalidCount = 0; lastReason = "" }
}

/**
 * 黑板组4 施工样本（隔离，未接入主线）：
 * ① 按键漂移/移动瞬移 ② 动作太少 ③ 修炼无动作+大街修炼。
 * 现有代码对照（wanshi-input-time/stage MainActivity.kt）：
 *  - 摇杆仅 `joyMag > 0.01f` 阈值，无径向死区重标 → 轻触即窜、斜向更快；
 *  - performCultivate() 无地点判断、无动作状态，只 runAction("修炼") 发文字；
 *  - 右下只有 跃/攻击/互动/修炼/休息，动作库不存在。
 * 本文件给可直接移植的纯逻辑；渲染层只需读 state 播动画/粒子。
 */

// ---------- ① 输入：径向死区 + 连续速度 + 加减速积分 ----------
data class BbVec2(val x: Float, val y: Float) {
    val mag get() = hypot(x, y)
    /** 任一分量非有限即视为非法向量。 */
    val isFiniteVec get() = x.isFinite() && y.isFinite()
    operator fun plus(o: BbVec2) = BbVec2(x + o.x, y + o.y)
    operator fun times(s: Float) = BbVec2(x * s, y * s)
    /** 旧版：NaN 模长比较全 false → 产 NaN。现：非有限/近零一律零向量。 */
    fun normalized(): BbVec2 {
        if (!isFiniteVec) return BbVec2(0f, 0f)
        val m = mag
        return if (!m.isFinite() || m < 1e-6f) BbVec2(0f, 0f) else BbVec2(x / m, y / m)
    }
}

object StickInput {
    const val DEADZONE = 0.14f          // 径向死区（对模长，不逐轴，防斜向吸附坐标轴）
    const val CURVE = 1.35f             // 响应曲线>1：中心细腻、推满仍到 1
    const val RADIUS_DP = 46f
    const val FOLLOW_RATIO = 1.35f      // 手指超出 1.35R 时原点跟随超出量，帽不脱指也不无限漂

    /**
     * 原始偏移(px)/半径 → 归一化向量。死区内=0，死区边缘从 0 连续起步，斜向模长封顶 1。
     * 入口守卫：raw 非有限 → 零向量+上报（不污染位置/朝向）；
     * dead/curve 非法不再 require 崩溃，钳制到合法域+上报（非法设置报错返回可用值，不崩）。
     */
    fun radialDeadzone(raw: BbVec2, dead: Float = DEADZONE, curve: Float = CURVE): BbVec2 {
        if (!raw.isFiniteVec) {
            InputDiagnostics.report("radialDeadzone raw non-finite (${raw.x},${raw.y})")
            return BbVec2(0f, 0f)
        }
        val safeDead = when {
            !dead.isFinite() -> { InputDiagnostics.report("dead non-finite, use $DEADZONE"); DEADZONE }
            dead !in 0f..<1f -> { InputDiagnostics.report("dead=$dead clamped"); dead.coerceIn(0f, 0.9f) }
            else -> dead
        }
        val safeCurve = when {
            !curve.isFinite() || curve <= 0f -> {
                InputDiagnostics.report("curve=$curve invalid, use $CURVE"); CURVE
            }
            else -> curve.coerceIn(0.1f, 4f)
        }
        val m = raw.mag
        if (!m.isFinite() || m <= safeDead) return BbVec2(0f, 0f)
        val scaled = ((m - safeDead) / (1f - safeDead)).coerceAtMost(1f)
        return raw.normalized() * scaled.pow(safeCurve)
    }

    /** 浮动摇杆原点：落指为原点但钳在左下区内；拖出 FOLLOW_RATIO*R 时原点只跟超出部分。 */
    fun clampOrigin(origin: BbVec2, finger: BbVec2, zoneW: Float, zoneH: Float,
                    radius: Float = RADIUS_DP): BbVec2 {
        // 非有限入参 → 回到区内左下安全原点并上报，底盘不飞出屏幕
        if (!origin.isFiniteVec || !finger.isFiniteVec ||
            !zoneW.isFinite() || !zoneH.isFinite() || !radius.isFinite() || radius <= 0f) {
            InputDiagnostics.report("clampOrigin non-finite input")
            val r = if (radius.isFinite() && radius > 0f) radius else RADIUS_DP
            return BbVec2(r, r)
        }
        var o = BbVec2(origin.x.coerceIn(radius, max(radius, zoneW - radius)),
                     origin.y.coerceIn(radius, max(radius, zoneH - radius)))
        val d = BbVec2(finger.x - o.x, finger.y - o.y)
        val limit = radius * FOLLOW_RATIO
        if (d.mag > limit) o += d.normalized() * (d.mag - limit)
        return BbVec2(o.x.coerceIn(radius, max(radius, zoneW - radius)),
                    o.y.coerceIn(radius, max(radius, zoneH - radius)))
    }

    // 步态锚点沿用策划 PathSpeed（慢走.75/常步1.17/疾走1.75/慢跑2.6/奔跑3.4），段内 smoothstep
    private val ANCHORS = listOf(0f to 0f, .25f to .75f, .55f to 1.17f,
                                 .78f to 1.75f, .92f to 2.6f, 1f to 3.4f)
    fun speedForStick(mag: Float, terrainCoef: Float = 1f): Float {
        // NaN.coerceIn 仍是 NaN（比较全 false），必须先 isFinite 守卫
        if (!mag.isFinite()) { InputDiagnostics.report("speedForStick mag non-finite"); return 0f }
        val safeTerrain = if (terrainCoef.isFinite()) terrainCoef.coerceIn(0f, 3f) else {
            InputDiagnostics.report("terrainCoef non-finite"); 1f
        }
        val m = mag.coerceIn(0f, 1f)
        for (i in 1 until ANCHORS.size) {
            val (x1, y1) = ANCHORS[i]
            if (m <= x1) {
                val (x0, y0) = ANCHORS[i - 1]
                var t = if (x1 > x0) (m - x0) / (x1 - x0) else 0f
                t = t * t * (3 - 2 * t)
                return (y0 + (y1 - y0) * t) * safeTerrain
            }
        }
        return 3.4f * safeTerrain
    }

    /** 镜头相对方向：摇杆上=镜头前方。camAzimuth 弧度。 */
    fun worldDir(stick: BbVec2, camAzimuth: Float): BbVec2 {
        // 方位角非有限时方向不可知 → 零向量（宁可不动，不可乱窜/污染朝向）
        if (!stick.isFiniteVec || !camAzimuth.isFinite()) {
            InputDiagnostics.report("worldDir non-finite input"); return BbVec2(0f, 0f)
        }
        val s = sin(camAzimuth); val c = cos(camAzimuth)
        return BbVec2(stick.x * c - stick.y * s, stick.x * s + stick.y * c)
    }
}

/** 速度积分器：只接受目标速度，实际速度限加速度逼近；dt 钳制+子步，帧卡顿不瞬移。 */
class VelocityController(
    var pos: BbVec2 = BbVec2(0f, 0f), var vel: BbVec2 = BbVec2(0f, 0f),
    var facingDeg: Float = 0f
) {
    companion object {
        const val ACCEL = 9f        // m/s² 起步
        const val DECEL = 13f       // m/s² 松手停步（快于起步但非瞬停）
        const val TURN_DEG_S = 540f // 朝向转速上限，防 180° 瞬翻
        const val MAX_DT = 0.05f    // 单帧 dt 钳制：卡 500ms 也只走 50ms 的路
        const val SUBSTEP = 1f / 120f
    }
    val speed get() = vel.mag

    /** 返回本帧位移(m)。不变量：|位移| <= 3.4*terrainCoef*MAX_DT + eps。 */
    fun step(targetVel: BbVec2, rawDt: Float): BbVec2 {
        // dt 非有限/为负 → 本帧不动（旧版 NaN.coerceIn=NaN，while 假、朝向段产 NaN）
        if (!rawDt.isFinite() || rawDt <= 0f) {
            if (!rawDt.isFinite()) InputDiagnostics.report("VelocityController dt non-finite")
            return BbVec2(0f, 0f)
        }
        // 状态已被旧污染（坏存档/旧 bug）→ 先消毒再积分，防 NaN 永久传播
        if (!pos.isFiniteVec || !vel.isFiniteVec || !facingDeg.isFinite()) {
            InputDiagnostics.report("VelocityController state sanitized")
            if (!pos.isFiniteVec) pos = BbVec2(0f, 0f)
            if (!vel.isFiniteVec) vel = BbVec2(0f, 0f)
            if (!facingDeg.isFinite()) facingDeg = 0f
        }
        // 目标速度非有限 → 按零目标减速停步，而非把 NaN 写进 vel/pos
        val safeTarget = if (targetVel.isFiniteVec) targetVel else {
            InputDiagnostics.report("VelocityController targetVel non-finite"); BbVec2(0f, 0f)
        }
        var dt = rawDt.coerceIn(0f, MAX_DT)
        val start = pos
        while (dt > 1e-6f) {
            val h = min(dt, SUBSTEP); dt -= h
            val dv = BbVec2(safeTarget.x - vel.x, safeTarget.y - vel.y)
            val rate = if (safeTarget.mag > vel.mag) ACCEL else DECEL
            vel += if (dv.mag <= rate * h) dv else dv.normalized() * (rate * h)
            pos += vel * h
        }
        if (speed > 0.2f) { // 朝向限速转向
            val want = Math.toDegrees(atan2(vel.x.toDouble(), vel.y.toDouble())).toFloat()
            var diff = (want - facingDeg + 540f) % 360f - 180f
            facingDeg += diff.coerceIn(-TURN_DEG_S * rawDt.coerceIn(0f, MAX_DT),
                                        TURN_DEG_S * rawDt.coerceIn(0f, MAX_DT))
        }
        return BbVec2(pos.x - start.x, pos.y - start.y)
    }
}

// ---------- ② 动作库：参数表 + 状态机（渲染层按 id 播骨骼动画） ----------
enum class ActionId { IDLE, WALK, RUN, SPRINT, JUMP, LAND, DODGE, ATTACK1, ATTACK2, ATTACK3,
    BLOCK, INTERACT, TALK, GATHER, CHOP, MINE, FISH, COOK, SIT, SLEEP, CULTIVATE, BOW, WAVE, CARRY }

data class ActionDef(val id: ActionId, val label: String, val durationS: Float, // 0=循环
    val blendInS: Float, val blendOutS: Float, val rootMotionMs: Float,
    val canMove: Boolean, val cancelAfterS: Float, val staminaPerS: Float, val priority: Int)

object ActionLibrary {
    // duration/blend/rootMotion 为施工参数：动画资产须按此帧数制作，QA 逐项对照
    val DEFS: Map<ActionId, ActionDef> = listOf(
        ActionDef(ActionId.IDLE,     "待机",   0f,   .18f, .15f, 0f,    true,  0f,   0f,   0),
        ActionDef(ActionId.WALK,     "行走",   0f,   .15f, .18f, 1.17f, true,  0f,   .15f, 1),
        ActionDef(ActionId.RUN,      "奔跑",   0f,   .15f, .20f, 3.4f,  true,  0f,   2.8f, 1),
        ActionDef(ActionId.SPRINT,   "冲刺",   0f,   .12f, .22f, 4.6f,  true,  0f,   5.5f, 2),
        ActionDef(ActionId.JUMP,     "跳跃",   .62f, .06f, .10f, 0f,    true,  .45f, 0f,   5),
        ActionDef(ActionId.LAND,     "落地",   .28f, .05f, .12f, 0f,    false, .16f, 0f,   4),
        ActionDef(ActionId.DODGE,    "闪避",   .42f, .05f, .12f, 5.2f,  false, .30f, 0f,   8),
        ActionDef(ActionId.ATTACK1,  "劈砍一", .55f, .06f, .12f, .6f,   false, .38f, 0f,   6),
        ActionDef(ActionId.ATTACK2,  "横扫二", .58f, .06f, .12f, .7f,   false, .40f, 0f,   6),
        ActionDef(ActionId.ATTACK3,  "重劈三", .78f, .07f, .16f, .9f,   false, .60f, 0f,   6),
        ActionDef(ActionId.BLOCK,    "格挡",   0f,   .08f, .10f, 0f,    false, 0f,   .5f,  7),
        ActionDef(ActionId.INTERACT, "互动",   .80f, .12f, .15f, 0f,    false, .50f, 0f,   3),
        ActionDef(ActionId.TALK,     "交谈",   0f,   .20f, .20f, 0f,    false, 0f,   0f,   3),
        ActionDef(ActionId.GATHER,   "采集",   1.60f,.15f, .20f, 0f,    false, 1.0f, .3f,  3),
        ActionDef(ActionId.CHOP,     "伐木",   1.10f,.10f, .15f, 0f,    false, .70f, .8f,  3),
        ActionDef(ActionId.MINE,     "采矿",   1.20f,.10f, .15f, 0f,    false, .80f, .9f,  3),
        ActionDef(ActionId.FISH,     "垂钓",   0f,   .25f, .25f, 0f,    false, 0f,   0f,   3),
        ActionDef(ActionId.COOK,     "烹饪",   0f,   .20f, .20f, 0f,    false, 0f,   .2f,  3),
        ActionDef(ActionId.SIT,      "坐下",   0f,   .35f, .35f, 0f,    false, 0f,   0f,   2),
        ActionDef(ActionId.SLEEP,    "睡觉",   0f,   .60f, .60f, 0f,    false, 0f,   0f,   2),
        ActionDef(ActionId.CULTIVATE,"打坐引气",0f,  .80f, .80f, 0f,    false, 0f,   0f,   2),
        ActionDef(ActionId.BOW,      "行礼",   1.20f,.15f, .20f, 0f,    false, .80f, 0f,   3),
        ActionDef(ActionId.WAVE,     "招手",   1.00f,.12f, .15f, 0f,    true,  .60f, 0f,   2),
        ActionDef(ActionId.CARRY,    "搬运",   0f,   .20f, .20f, .9f,   true,  0f,   .6f,  1),
    ).associateBy { it.id }

    /** 步频=速度/步长，动画播放速率须跟速度走，防滑步（沿用 PathSpeed 口径）。 */
    fun stepFreqHz(speedMs: Float) =
        if (!speedMs.isFinite() || speedMs <= 0.01f) 0f
        else speedMs / (0.55f + speedMs * 0.16f).coerceIn(0.6f, 1.15f)
}

/**
 * 动作状态机：优先级+取消窗口+0.15s 输入缓冲。修炼只被闪避/受击/主动起身打断。
 * 旧版 bug：tick() 每帧 request(id) 重试，失败时 request 把 buffered
 * 重置为 BUFFER_S → 每帧续命、永不过期（攻击前摇按闪避，10s 后仍误触发，
 * 探查实测 600 帧后 buffered 仍在）。修复三件套：
 *  1) request 增加 fromBuffer：缓冲重试失败时保留剩余时间，绝不重置计时；
 *     只有玩家新按下（fromBuffer=false）才刷新 0.15s 窗口（新意图，单槽不堆积）。
 *  2) tick 先扣减、到期（left<=0）先清除且本帧不再重试触发，杜绝过期误触发。
 *  3) 新增 clear() 入口：死亡/暂停/切场景/复活/读档时调用，清旧缓冲防误触发。
 */
class ActionStateMachine {
    var current: ActionDef = ActionLibrary.DEFS.getValue(ActionId.IDLE); private set
    var elapsedS: Float = 0f; private set
    private var buffered: Pair<ActionId, Float>? = null // id to 剩余缓冲秒
    companion object { const val BUFFER_S = 0.15f }

    /** QA/HUD/bug 码只读暴露：当前缓冲动作与剩余秒（无缓冲为 null/0）。 */
    val bufferedId: ActionId? get() = buffered?.first
    val bufferedLeftS: Float get() = buffered?.second ?: 0f

    /**
     * @param fromBuffer true= tick 内部对已缓冲动作的重试：失败时保留剩余时间，
     *   不得把计时重置为 BUFFER_S（核心）。外部按键一律传默认 false。
     */
    fun request(id: ActionId, force: Boolean = false, fromBuffer: Boolean = false): Boolean {
        val next = ActionLibrary.DEFS.getValue(id)
        val cancellable = current.durationS == 0f || elapsedS >= current.cancelAfterS
        if (force || (cancellable && next.priority >= current.priority) ||
            next.priority > current.priority + 3) { // 高优先(闪避/格挡)可抢断
            current = next; elapsedS = 0f; buffered = null; return true
        }
        if (!fromBuffer) buffered = id to BUFFER_S // 新按下：刷新窗口（单槽覆盖，不堆积）
        // fromBuffer 且失败：buffered 原样保留，剩余时间由 tick 继续扣减直至到期清除
        return false
    }

    fun tick(dt: Float) {
        // dt 非有限/为负：本帧不推进（旧版 elapsedS 变 NaN 后状态机永久卡死）
        if (!dt.isFinite() || dt <= 0f) {
            if (!dt.isFinite()) InputDiagnostics.report("ActionStateMachine dt non-finite")
            return
        }
        elapsedS += dt
        buffered?.let { (id, left) ->
            val remain = left - dt
            if (remain <= 0f) {
                buffered = null // 到期清除，本帧不再重试，过期按键不误触发
            } else {
                buffered = id to remain
                if (request(id, fromBuffer = true)) return // 重试不续命
            }
        }
        if (current.durationS > 0f && elapsedS >= current.durationS)
            request(ActionId.IDLE, force = true)
    }

    /**
     * 清除待触发缓冲。调用点清单（主线接线时逐处落，见补丁说明）：
     * 死亡、暂停菜单打开、切场景/传送、复活/轮回、读档、切后台回来、打开全屏 UI。
     * @param resetToIdle true 时同时强制回 IDLE（死亡/复活/读档用）；暂停只清缓冲传 false。
     */
    fun clear(resetToIdle: Boolean = false) {
        buffered = null
        if (resetToIdle) {
            current = ActionLibrary.DEFS.getValue(ActionId.IDLE); elapsedS = 0f
        }
    }

    val isCultivating get() = current.id == ActionId.CULTIVATE
}

// ---------- ③ 修炼地点门禁 + 打坐引气会话 ----------
enum class PlaceKind(val label: String, val qiDensity: Float, val noise: Float, val safe: Boolean) {
    STREET("大街", .5f, .95f, false), MARKET("市集", .5f, 1f, false),
    ROAD("官道", .6f, .7f, false),     FIELD("田间", .8f, .45f, true),
    HOME_ROOM("家中静室", 1f, .1f, true), INN_ROOM("客栈客房", .9f, .25f, true),
    TEMPLE("道观佛寺", 1.2f, .15f, true), FOREST("山林空地", 1.3f, .1f, true),
    MOUNTAIN("山巅", 1.5f, .05f, true),   CAVE("洞府", 1.6f, .02f, true),
    SECT_HALL("宗门静室", 1.8f, .05f, true),
    WORKSHOP("作坊", .6f, .8f, false)
}

data class CultivateVerdict(val allowed: Boolean, val reason: String,
    val suggestion: String, val qiRatePerMin: Float)

object CultivationGate {
    const val BASE_QI_PER_MIN = 10f
    const val MAX_CROWD = 3          // 周围 8m 内人数上限，人多气杂
    const val MAX_NOISE = 0.5f

    fun judge(place: PlaceKind, speedMs: Float, inCombat: Boolean,
              crowdWithin8m: Int, stamina: Int): CultivateVerdict {
        fun deny(r: String, s: String) = CultivateVerdict(false, r, s, 0f)
        // 速度非有限按"状态异常"拒绝入定，不让 NaN 比较绕过行走门禁
        if (!speedMs.isFinite()) { InputDiagnostics.report("CultivationGate speed non-finite")
            return deny("气息紊乱，无法入定。", "稍后再试。") }
        if (inCombat) return deny("正与人交手，无法入定。", "先脱离战斗。")
        if (speedMs > 0.05f) return deny("行走中无法打坐。", "先停下脚步。")
        if (stamina <= 0) return deny("体力耗尽，气血不稳。", "先休息进食。")
        if (place.noise > MAX_NOISE || !place.safe)
            return deny("此处是${place.label}，人来人往、气机驳杂，强行入定只会走火入魔。",
                        "去家中静室、道观，或出村到山林空地再打坐。")
        if (crowdWithin8m > MAX_CROWD)
            return deny("周围人太多，气机被搅乱。", "找个僻静角落。")
        val rate = BASE_QI_PER_MIN * place.qiDensity * (1f - place.noise * 0.5f)
        return CultivateVerdict(true,
            "在${place.label}盘膝坐下，五心朝天，呼吸渐缓。", "", rate)
    }
}

/** 打坐会话：入定3s→引气循环(吸4s/屏2s/呼4s，粒子随呼吸)→收功1.5s。移动/受击中断，已得修为保留。 */
class CultivationSession(val verdict: CultivateVerdict) {
    enum class Phase { SETTLING, BREATHING, CLOSING, DONE, INTERRUPTED }
    var phase = Phase.SETTLING; private set
    var phaseElapsedS = 0f; private set
    var qiGained = 0f; private set
    /** 呼吸相位 0..1（渲染层：胸腔起伏/引气粒子半径/光晕强度同源驱动）。 */
    val breath01: Float get() {
        if (phase != Phase.BREATHING) return 0f
        val t = phaseElapsedS % 10f
        return when { t < 4f -> t / 4f; t < 6f -> 1f; else -> 1f - (t - 6f) / 4f }
    }
    fun tick(dt: Float) {
        if (!dt.isFinite() || dt <= 0f) return // 非有限 dt 不推进、不产 NaN 修为
        phaseElapsedS += dt
        when (phase) {
            Phase.SETTLING -> if (phaseElapsedS >= 3f - 1e-6f) { phase = Phase.BREATHING; phaseElapsedS = 0f }
            Phase.BREATHING -> qiGained += verdict.qiRatePerMin / 60f * dt
            Phase.CLOSING -> if (phaseElapsedS >= 1.5f - 1e-6f) phase = Phase.DONE
            else -> {}
        }
    }
    fun close() { if (phase == Phase.BREATHING || phase == Phase.SETTLING) { phase = Phase.CLOSING; phaseElapsedS = 0f } }
    fun interrupt() { phase = Phase.INTERRUPTED } // qiGained 保留，不清零惩罚玩家
}
