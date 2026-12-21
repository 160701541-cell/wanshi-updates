package com.wanshi.game.gate

// 步态门 stage（纯函数/状态机，未合入主源）
// 对应队列5 村落可玩闭环-步态 + 黑板「人物一个模子动作像僵尸/NPC漂移、按键漂移移动瞬移」。
// 策划参数：速度档 静止<0.05 / 行走<=2.2 / 奔跑<=5.5 / 疾跑>5.5 m/s（疾跑需体力>0）；
// 相位按位移推进不按时间（phase += dist/strideLen），脚步声/落脚在相位过半周触发——
// 速度与步频步幅恒等 strideLen=speed/cadence，防脚滑与原地踏步漂移；
// 加速度上限 8 m/s^2、减速度 12 m/s^2（防瞬移/按键漂移）；转向角速度上限 540°/s；
// 坡度因子 上坡减速下坡略加速钳 0.6..1.15；dt 钳 0..100ms，NaN/Inf 输入整帧拒绝不污染状态。
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor

enum class GaitBand { IDLE, WALK, RUN, SPRINT }

data class GaitFrame(
    val band: GaitBand, val speedMps: Double, val headingDeg: Double,
    val phase: Double, val cadenceHz: Double, val strideLenM: Double,
    val footsteps: Int, val movedM: Double
)

class Gait {
    var speedMps = 0.0; private set
    var headingDeg = 0.0; private set
    var phase = 0.0; private set          // 0..1 一整步周期（左右各半周）
    var totalFootsteps = 0L; private set

    private fun sane(v: Double) = !v.isNaN() && !v.isInfinite()

    fun bandOf(speed: Double, stamina: Double): GaitBand = when {
        speed < 0.05 -> GaitBand.IDLE
        speed <= 2.2 -> GaitBand.WALK
        speed <= 5.5 -> GaitBand.RUN
        stamina > 0.0 -> GaitBand.SPRINT
        else -> GaitBand.RUN               // 体力空疾跑降档奔跑，不许无体力疾跑
    }

    /** 步频由速度派生（步/秒），步幅=speed/cadence 恒等，动画与位移不脱节。 */
    fun cadenceOf(speed: Double): Double = when {
        speed < 0.05 -> 0.0
        speed <= 2.2 -> 1.6 + 0.35 * speed          // 行走约1.6..2.37
        speed <= 5.5 -> 2.4 + 0.18 * (speed - 2.2)  // 奔跑约2.4..2.99
        else -> 3.0 + 0.10 * (speed - 5.5)          // 疾跑3.0+
    }

    /**
     * @param targetSpeedMps 输入意图速度（摇杆量*上限，调用方算好）
     * @param targetHeadingDeg 意图朝向；静止时不转身（防原地抽搐）
     * @param slopeDeg 坡度，正=上坡
     * @return 本帧步态；非法输入返回当前状态快照且不改状态
     */
    fun step(dtMs: Long, targetSpeedMps: Double, targetHeadingDeg: Double,
             slopeDeg: Double = 0.0, stamina: Double = 100.0): GaitFrame {
        if (!sane(targetSpeedMps) || !sane(targetHeadingDeg) || !sane(slopeDeg) || !sane(stamina))
            return snapshot(0, 0.0)
        val dt = dtMs.coerceIn(0L, 100L) / 1000.0   // 卡帧不瞬移：单帧位移封顶
        if (dt == 0.0) return snapshot(0, 0.0)

        val slopeFactor = (1.0 - slopeDeg * 0.012).coerceIn(0.6, 1.15)
        var want = targetSpeedMps.coerceIn(0.0, 8.0) * slopeFactor
        if (want > 5.5 && stamina <= 0.0) want = 5.5   // 体力空疾跑降档（bandOf已降档，不能拿它判）
        // 加减速限幅：按键不瞬移、松手不漂移
        val dv = want - speedMps
        speedMps += when {
            dv > 0 -> minOf(dv, 8.0 * dt)
            else -> maxOf(dv, -12.0 * dt)
        }
        if (speedMps < 0.05 && want < 0.05) speedMps = 0.0

        // 转向限速且仅移动中转身
        if (speedMps >= 0.05) {
            var diff = (targetHeadingDeg - headingDeg) % 360.0
            if (diff > 180.0) diff -= 360.0
            if (diff < -180.0) diff += 360.0
            val maxTurn = 540.0 * dt
            headingDeg = (headingDeg + diff.coerceIn(-maxTurn, maxTurn) + 360.0) % 360.0
        }

        val moved = speedMps * dt
        val cadence = cadenceOf(speedMps)
        val stride = if (cadence > 0.0) speedMps / cadence else 0.0
        var steps = 0
        if (stride > 0.0 && moved > 0.0) {
            val before = floor(phase * 2.0)               // 半周=一步
            phase += moved / (2.0 * stride)               // 整周期=左右两步，按位移推进，停步冻结
            val after = floor(phase * 2.0)
            steps = (after - before).toInt().coerceAtLeast(0)
            phase %= 1.0
            totalFootsteps += steps
        }
        return snapshot(steps, moved)
    }

    private fun snapshot(steps: Int, moved: Double): GaitFrame {
        val cadence = cadenceOf(speedMps)
        return GaitFrame(
            bandOf(speedMps, 1.0), speedMps, headingDeg, phase, cadence,
            if (cadence > 0.0) speedMps / cadence else 0.0, steps, moved
        )
    }
}
