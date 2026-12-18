package com.wanshi.game.ui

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
    /** 拖屏转镜头灵敏度:每px横移转方位角(度)。 */
    const val CAM_YAW_PER_PX = 0.16f
    /** 拖屏俯仰灵敏度:每px竖移改俯角系数。 */
    const val CAM_PITCH_PER_PX = 0.0035f
    const val CAM_PITCH_MIN = 0f
    const val CAM_PITCH_MAX = 1f
    const val CAM_YAW_LIMIT = 180f

    /** 摇杆偏移(px,相对落指原点)->归一化方向(-1..1,长度<=1,死区内归零)。 */
    fun joystickVector(dxPx: Float, dyPx: Float, radiusPx: Float): Pair<Float, Float> {
        if (radiusPx <= 0f) return 0f to 0f
        var nx = dxPx / radiusPx
        var ny = dyPx / radiusPx
        val len = sqrt(nx * nx + ny * ny)
        if (len < JOY_DEADZONE) return 0f to 0f
        if (len > 1f) { nx /= len; ny /= len }
        return nx to ny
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

    /** NPC热区半径(px):随缩放但不小于一指宽。 */
    fun npcTapRadiusPx(isoScalePx: Float, density: Float): Float =
        maxOf(isoScalePx * 1.2f, NPC_TAP_RADIUS_DP * density)
}
