package com.wanshi.game.gate

import kotlin.math.abs
import kotlin.math.max

/** 步态门：治僵尸步/滑步漂移/按键瞬移/站桩。纯逻辑 stage，未合入主源。 */
object GaitGate {
    enum class Gait { IDLE, WALK, RUN, SPRINT, AIR }
    enum class Decision { OK, DOWNGRADE, REJECT }

    data class Input(
        val groundSpeed: Double,      // m/s 实际位移速度
        val strideLength: Double,     // m/步 动画步幅
        val cadence: Double,          // 步/s 动画步频
        val idleSwayHz: Double,       // 待机呼吸/微摆频率
        val dtMs: Double,
        val frameDisplacement: Double,// 本帧实际位移 m
        val turnRateDegPerSec: Double,
        val slopeDeg: Double,         // 正=上坡
        val stamina01: Double,
        val airborne: Boolean = false,
        val prevGait: Gait = Gait.IDLE,
        val maxSpeed: Double = 7.5    // 凡人上限，境界加成由调用方传入
    )

    data class Result(
        val decision: Decision,
        val gait: Gait?,
        val reason: String,
        val footSlideRatio: Double,
        val playbackRate: Double,     // 动画播放倍率修正，1.0=无需修正
        val leanDeg: Double           // 转弯侧倾
    )

    private fun reject(reason: String, slide: Double = 0.0) =
        Result(Decision.REJECT, null, reason, slide, 1.0, 0.0)

    fun check(i: Input): Result {
        val nums = listOf(i.groundSpeed, i.strideLength, i.cadence, i.idleSwayHz, i.dtMs,
            i.frameDisplacement, i.turnRateDegPerSec, i.slopeDeg, i.stamina01, i.maxSpeed)
        if (nums.any { it.isNaN() || it.isInfinite() }) return reject("NaN/Inf输入")
        if (i.dtMs <= 0.0 || i.dtMs > 100.0) return reject("dt越界:${i.dtMs}ms须(0,100]")
        if (i.groundSpeed < 0.0 || i.frameDisplacement < 0.0) return reject("负速度/位移")
        if (i.stamina01 < 0.0 || i.stamina01 > 1.0) return reject("体力越界")
        if (i.maxSpeed <= 0.0) return reject("maxSpeed非法")
        if (abs(i.slopeDeg) > 50.0 && !i.airborne) return reject("坡度>50°不可步行须滑落/攀爬")
        // 瞬移检测：本帧位移不得超过速度×dt 的1.5倍+5cm容差
        val maxDisp = i.groundSpeed * i.dtMs / 1000.0 * 1.5 + 0.05
        if (i.frameDisplacement > maxDisp) return reject("瞬移:位移${i.frameDisplacement}m>上限${maxDisp}m")
        if (i.airborne) return Result(Decision.OK, Gait.AIR, "空中不查滑步", 0.0, 1.0, 0.0)
        if (i.groundSpeed > i.maxSpeed) return reject("超速:${i.groundSpeed}>上限${i.maxSpeed}")

        // 步态判定带迟滞 ±0.15 防边界抖动
        fun up(t: Double) = t + if (i.prevGait.ordinal < 2) 0.15 else 0.0
        var gait = when {
            i.groundSpeed < 0.05 -> Gait.IDLE
            i.groundSpeed < up(2.2) -> Gait.WALK
            i.groundSpeed < up(4.5) -> Gait.RUN
            else -> Gait.SPRINT
        }
        var decision = Decision.OK
        var reason = "步态正常"
        val animGait = gait // 降档是目标步态，当前动画形制按降档前查，过渡帧不误杀
        if (gait == Gait.SPRINT && i.stamina01 <= 0.05) {
            gait = Gait.RUN; decision = Decision.DOWNGRADE; reason = "体力耗尽冲刺降跑"
        }
        if (i.slopeDeg > 35.0 && (gait == Gait.RUN || gait == Gait.SPRINT)) {
            gait = Gait.WALK; decision = Decision.DOWNGRADE; reason = "陡坡>35°降步行"
        }
        // 转弯：移动中转向过快=瞬转僵尸
        if (gait != Gait.IDLE && abs(i.turnRateDegPerSec) > 180.0)
            return reject("移动中瞬转:${i.turnRateDegPerSec}°/s>180")
        val lean = if (gait == Gait.IDLE) 0.0
            else (i.turnRateDegPerSec / 180.0 * 12.0).coerceIn(-12.0, 12.0)

        if (gait == Gait.IDLE) {
            if (i.cadence > 0.1) return reject("原地踏步:静止但步频${i.cadence}")
            if (i.idleSwayHz < 0.15 || i.idleSwayHz > 0.4)
                return reject("站桩:待机微摆${i.idleSwayHz}Hz须0.15-0.4")
            return Result(decision, gait, reason, 0.0, 1.0, 0.0)
        }
        // 步幅/步频形制区间
        val (strideRange, cadRange) = when (animGait) {
            Gait.WALK -> (0.5..1.0) to (1.4..2.4)
            Gait.RUN -> (0.9..1.7) to (2.2..3.2)
            else -> (1.5..2.5) to (2.8..3.8)
        }
        if (i.strideLength !in strideRange) return reject("$animGait 步幅${i.strideLength}m越界$strideRange")
        if (i.cadence !in cadRange) return reject("$animGait 步频${i.cadence}越界$cadRange")
        // 滑步：动画地面速度=步幅×步频，须与实际速度差≤8%
        val animSpeed = i.strideLength * i.cadence
        val slide = abs(animSpeed - i.groundSpeed) / max(i.groundSpeed, 0.1)
        if (slide > 0.08) return reject("滑步漂移:动画${animSpeed}m/s≠实际${i.groundSpeed}m/s", slide)
        val playback = (i.groundSpeed / animSpeed).coerceIn(0.85, 1.15)
        return Result(decision, gait, reason, slide, playback, lean)
    }
}
