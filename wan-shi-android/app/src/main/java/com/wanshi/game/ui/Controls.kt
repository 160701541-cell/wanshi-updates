package com.wanshi.game.ui

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 成熟手游操作规范(原神/燕云十六声/逆水寒手游同款布局,2026-12-17用户实机判定整改):
 * 左下浮动虚拟摇杆(落指处为原点,推满疾走)、右下圆形技能按钮弧、
 * 右半屏拖动旋转镜头+俯仰、双指捏合缩放、点NPC大热区互动、
 * 点任务目标自动寻路、摇杆随时打断自动寻路。
 * 纯逻辑在此单测,MainActivity/IsoScene只接线。
 */
object Controls {
    /** 摇杆最大行程(dp):推到边缘=疾走。 */
    const val JOY_RADIUS_DP = 46f
    /** 摇杆死区(归一化):小于此不移动,防手指微抖漂移。 */
    const val JOY_DEADZONE = 0.14f
    /** NPC点选热区半径下限(dp):人物再小也点得中,约一指宽。 */
    const val NPC_TAP_RADIUS_DP = 30f
    /** NPC点选热区半径上限(dp):热区不随画面缩放无限膨胀堵死点地通道。 */
    const val NPC_TAP_MAX_RADIUS_DP = 50f
    /** 拖屏转镜头灵敏度:每px横移转方位角(度)。 */
    const val CAM_YAW_PER_PX = 0.16f
    /** 拖屏俯仰灵敏度:每px竖移改俯角系数。 */
    const val CAM_PITCH_PER_PX = 0.0035f
    const val CAM_PITCH_MIN = 0f
    const val CAM_PITCH_MAX = 1f
    const val CAM_YAW_LIMIT = 180f

    /** 摇杆响应曲线指数:>1 近中心更细腻,推满仍=1。 */
    const val JOY_CURVE = 1.25f
    /** 起步加速度(m/s^2):速度只能渐变,禁止按键瞬间满速=瞬移感。 */
    const val MOVE_ACCEL_MS2 = 7f
    /** 松手/转向减速度(m/s^2):滑停但不拖泥带水。 */
    const val MOVE_DECEL_MS2 = 11f

    /**
     * 摇杆偏移(px,相对落指原点)->归一化方向(长度<=1)。
     * 径向死区重缩放:刚出死区幅度从0连续起步(旧版直接跳到0.14,
     * 再叠离散步态档,按键即窜出=瞬移感根因之一);响应曲线压低
     * 小推力灵敏度。方向不变,只改幅度。
     */
    fun joystickVector(dxPx: Float, dyPx: Float, radiusPx: Float): Pair<Float, Float> {
        if (radiusPx <= 0f) return 0f to 0f
        val nx = dxPx / radiusPx
        val ny = dyPx / radiusPx
        val len = sqrt(nx * nx + ny * ny)
        if (len < JOY_DEADZONE) return 0f to 0f
        val scaled = ((len - JOY_DEADZONE) / (1f - JOY_DEADZONE))
            .coerceIn(0f, 1f).pow(JOY_CURVE)
        return (nx / len * scaled) to (ny / len * scaled)
    }

    /**
     * 速度平滑:当前速度朝目标速度移动,单帧变化量封顶 accel*dt
     * (减速/反向用 decel)。真实时间 dt 驱动,帧率无关;
     * 任何按键/寻路/走位都经此,位置只能连续积分,禁止直赋坐标。
     */
    fun smoothVelocity(
        curX: Float, curZ: Float, targetX: Float, targetZ: Float, dtSec: Float
    ): Pair<Float, Float> {
        if (dtSec <= 0f) return curX to curZ
        val dx = targetX - curX; val dz = targetZ - curZ
        val dist = sqrt(dx * dx + dz * dz)
        if (dist < 1e-4f) return targetX to targetZ
        val targetMag = sqrt(targetX * targetX + targetZ * targetZ)
        val curMag = sqrt(curX * curX + curZ * curZ)
        val rate = if (targetMag < curMag) MOVE_DECEL_MS2 else MOVE_ACCEL_MS2
        val maxDelta = rate * dtSec
        if (dist <= maxDelta) return targetX to targetZ
        return (curX + dx / dist * maxDelta) to (curZ + dz / dist * maxDelta)
    }

    /** 拖屏增量->新方位角(360°自由环绕,不再±75°死角)。
     *  2026-12-17真机判定:右拖视角右转(camX=sin(az)下右拖减小az,取负);
     *  同日晚判定上下左右视角死角,方位角改为回绕而非钳制,能绕角色整圈。 */
    fun cameraYaw(currentDeg: Float, dragXPx: Float): Float {
        var deg = (currentDeg - dragXPx * CAM_YAW_PER_PX) % 360f
        if (deg > 180f) deg -= 360f
        if (deg < -180f) deg += 360f
        return deg
    }

    /** 拖屏增量->新俯角系数: 上滑(dragY<0)压低镜头抬头看头顶天空,下滑抬高镜头俯视地面。
     *  2026-12-18真机判定视角不能往头顶看划不了: 下限0=仰角-55°,灵敏度0.0035全程约286px一划到位。 */
    fun cameraPitch(current: Float, dragYPx: Float): Float =
        (current + dragYPx * CAM_PITCH_PER_PX).coerceIn(CAM_PITCH_MIN, CAM_PITCH_MAX)

    /**
     * NPC热区半径(px):随缩放, 钳在30..50dp。camera-fix-1047: camera-third 把 Iso s
     * 放大28%(109->140px)后旧公式半径涨到约84dp, 空地点击大面积被最近NPC拦截、
     * 点地寻路通道堵死(CI TouchPartitionQaTest 第8步红); 人物屏高约87dp,
     * 50dp半径已覆盖整个人物, 再大只是抢地面点击。
     */
    fun npcTapRadiusPx(isoScalePx: Float, density: Float): Float =
        (isoScalePx * 1.2f).coerceIn(
            NPC_TAP_RADIUS_DP * density, NPC_TAP_MAX_RADIUS_DP * density)
}
