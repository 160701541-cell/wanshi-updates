package com.wanshi.game.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * 镜头平滑 (线27): 帧率无关指数平滑 + 拉近快/恢复慢。
 *
 * 旧实现固定 0.65/帧 lerp 绝对机位, 三个毛病:
 * 1. 帧率相关: 30Hz 与 120Hz(一加 Ace 5 Pro 高刷)拖尾差数倍, 手感随帧率漂;
 * 2. 平滑绝对机位吃跑动平移: 向前跑时注视点已前移、机位还滞后, 跟随距离被压缩;
 * 3. 防穿墙拉近与出墙恢复同速: 拉近慢会穿墙一瞬, 恢复快会弹跳。
 *
 * 本对象平滑「相机相对注视点的偏移」: 玩家平移时偏移不变、机位精确跟随零滞后;
 * 转向/捏合/遮挡拉近才走平滑。alpha = 1-exp(-rate*dt) 与帧率无关
 * (gamedev-camera skill 口径, 禁固定 lerp 系数)。
 */
object CameraSmoothing {
    /** 防穿墙/捏合拉近速率(/s): 快, 不给穿墙留窗口。 */
    const val PULL_IN_RATE = 20.0
    /** 出墙恢复/拉远速率(/s): 慢, 防弹跳与晕动。 */
    const val RECOVER_RATE = 8.0
    /** 偏移突变超此值(m, 曼哈顿)视为传送/预设大跳, 硬切不横扫全图。 */
    const val SNAP_OFFSET_M = 14.0
    /** dt 上限(s): 卡帧/切后台回来不一步跳到位。 */
    const val MAX_DT_SEC = 0.1

    data class State(val ox: Double, val oy: Double, val oz: Double)

    fun stateOf(rig: ThirdPersonCamera.Rig): State =
        State(rig.camX - rig.lookX, rig.camY - rig.lookY, rig.camZ - rig.lookZ)

    fun alpha(rate: Double, dtSec: Float): Double =
        1.0 - exp(-rate * dtSec.toDouble().coerceIn(0.0, MAX_DT_SEC))

    /**
     * 一帧平滑: 返回新状态与平滑后 rig(注视点不动, 只动机位)。
     * 调用方平滑后须再过 Occlusion.resolveCamera 复检侧切穿墙, 并以复检结果 stateOf 回写。
     */
    fun step(prev: State?, rig: ThirdPersonCamera.Rig, dtSec: Float): Pair<State, ThirdPersonCamera.Rig> {
        val target = stateOf(rig)
        if (prev == null) return target to rig
        val jump = abs(target.ox - prev.ox) + abs(target.oy - prev.oy) + abs(target.oz - prev.oz)
        if (jump > SNAP_OFFSET_M) return target to rig
        val prevLen = sqrt(prev.ox * prev.ox + prev.oy * prev.oy + prev.oz * prev.oz)
        val targetLen = sqrt(target.ox * target.ox + target.oy * target.oy + target.oz * target.oz)
        val a = alpha(if (targetLen < prevLen) PULL_IN_RATE else RECOVER_RATE, dtSec)
        val s = State(
            prev.ox + (target.ox - prev.ox) * a,
            prev.oy + (target.oy - prev.oy) * a,
            prev.oz + (target.oz - prev.oz) * a)
        return s to rig.copy(
            camX = rig.lookX + s.ox, camY = rig.lookY + s.oy, camZ = rig.lookZ + s.oz)
    }
}
