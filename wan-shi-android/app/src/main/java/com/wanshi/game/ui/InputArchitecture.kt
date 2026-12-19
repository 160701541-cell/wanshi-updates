package com.wanshi.game.ui

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * GPT 操作 UI 审查整改(2026-12-17): 输入架构独立成层, 不再把判断塞进页面。
 * MainActivity 只做接线: 触摸事件 -> InputController 分区/分类 ->
 * CameraController(镜头) / PlayerController(移动·跳跃) / ContextActions(动作),
 * HUD 尺寸与显隐只读 HUDLayout。纯逻辑全部单测(InputArchitectureTest)。
 * 依据: Apple 游戏触控指南(高频>=44pt、左移动右镜头、动态显隐)、
 * Android 游戏输入文档(触摸滑动与摇杆不混用)、燕云/逆水寒沉浸 HUD。
 */

/** HUD 布局规格: 唯一尺寸来源, 禁止页面里再写 38x30 之类小芯片。 */
object HUDLayout {
    /** 高频触控目标下限(dp), Apple 指南 44pt 基准。 */
    const val MIN_TOUCH_DP = 44f
    /** 右上竖排(菜单/暂停/倍速/视角/反馈)宽度: 44 键 + 两侧呼吸。 */
    const val RIGHT_RAIL_WIDTH_DP = 52f
    /** 左下摇杆触摸区: 宽占比与高(dp)。旧 42% 太大侵占镜头区, 收至 34%。 */
    const val JOYSTICK_ZONE_WIDTH_FRACTION = 0.34f
    const val JOYSTICK_ZONE_HEIGHT_DP = 180f
    /** 右下动作弧占地(dp): 攻击72+互动56+修炼52+跃44 环绕。 */
    const val ACTION_ARC_DP = 184f
    /** 顶部状态条高(dp)。 */
    const val TOP_BAR_DP = 52f
    /** 左上舆图边长(dp)。 */
    const val MINIMAP_DP = 64f
    /** 自定义按键缩放范围: 下限 1.0 保 44dp 不被缩没。 */
    const val BUTTON_SCALE_MIN = 1.0f
    const val BUTTON_SCALE_MAX = 1.3f
    /** HUD 不透明度范围(沉浸调节)。 */
    const val OPACITY_MIN = 0.35f
    const val OPACITY_MAX = 1.0f

    fun clampButtonScale(s: Float): Float = s.coerceIn(BUTTON_SCALE_MIN, BUTTON_SCALE_MAX)
    fun clampOpacity(o: Float): Float = o.coerceIn(OPACITY_MIN, OPACITY_MAX)
    /** 缩放后的实际触控尺寸, 永不低于 44dp。 */
    fun touchDp(baseDp: Float, scale: Float): Float =
        maxOf(MIN_TOUCH_DP, baseDp * clampButtonScale(scale))

    enum class Context { EXPLORE, INTERACT, COMBAT }

    /** 上下文显隐: 探索沉浸(只留必要), 选中目标亮互动/攻击, 战斗亮动作弧。 */
    data class Visibility(
        val topBar: Boolean, val minimap: Boolean, val rightRail: Boolean,
        val actionArc: Boolean, val questTracker: Boolean, val resultLine: Boolean
    )

    fun visibility(ctx: Context, immersive: Boolean): Visibility = when {
        immersive && ctx == Context.EXPLORE ->
            Visibility(true, true, true, true, false, false)
        ctx == Context.COMBAT -> Visibility(true, false, true, true, false, true)
        else -> Visibility(true, true, true, true, true, true)
    }
}

/** 输入分区与手势分类: 一指一归属, 多指并行(移动+镜头+动作互不抢)。 */
object InputController {
    enum class Zone { JOYSTICK, CAMERA, ACTION_ARC, RIGHT_RAIL, TOP_BAR, MINIMAP, SCENE_TAP }
    enum class Gesture { TAP, DRAG_CAMERA, PINCH, JOYSTICK_MOVE, LONG_PRESS, CANCELED }

    /**
     * 落点分区(dp 坐标, 屏宽高 dp)。右半屏除动作弧/竖排外全是镜头区,
     * 连续宽阔不被切碎; 左下摇杆区外左半屏点选/点地。
     */
    fun zoneAt(xDp: Float, yDp: Float, wDp: Float, hDp: Float): Zone = when {
        yDp < HUDLayout.TOP_BAR_DP -> Zone.TOP_BAR
        xDp > wDp - HUDLayout.RIGHT_RAIL_WIDTH_DP - 8f && yDp < 330f -> Zone.RIGHT_RAIL
        xDp > wDp - HUDLayout.ACTION_ARC_DP - 10f &&
            yDp > hDp - HUDLayout.ACTION_ARC_DP - 10f -> Zone.ACTION_ARC
        xDp < wDp * HUDLayout.JOYSTICK_ZONE_WIDTH_FRACTION &&
            yDp > hDp - HUDLayout.JOYSTICK_ZONE_HEIGHT_DP -> Zone.JOYSTICK
        xDp < HUDLayout.MINIMAP_DP + 16f && yDp < HUDLayout.TOP_BAR_DP + HUDLayout.MINIMAP_DP + 16f ->
            Zone.MINIMAP
        xDp >= wDp * 0.5f -> Zone.CAMERA
        else -> Zone.SCENE_TAP
    }

    /** 镜头区是否连续宽阔: 右半屏中段任一点都应是 CAMERA。 */
    fun cameraZoneIsContinuous(wDp: Float, hDp: Float): Boolean =
        listOf(0.55f, 0.65f, 0.75f).all { fx ->
            listOf(0.3f, 0.45f, 0.55f).all { fy ->
                zoneAt(wDp * fx, hDp * fy, wDp, hDp) == Zone.CAMERA
            }
        }

    fun classify(
        zone: Zone, maxPointers: Int, maxDisplacementDp: Float,
        touchSlopDp: Float, durationMs: Long, canceled: Boolean
    ): Gesture = when {
        canceled -> Gesture.CANCELED
        zone == Zone.JOYSTICK && maxDisplacementDp > touchSlopDp -> Gesture.JOYSTICK_MOVE
        maxPointers >= 2 -> Gesture.PINCH
        maxDisplacementDp > touchSlopDp -> Gesture.DRAG_CAMERA
        durationMs > TouchZones.TAP_MAX_MS -> Gesture.LONG_PRESS
        else -> Gesture.TAP
    }
}

/** 镜头控制器: 状态+变换唯一入口, 页面不再直接改 cam* 变量拼逻辑。 */
data class CameraState(
    val zoom: Float = 1f, val azimuthDeg: Float = 0f, val pitch: Float = 0.38f
)

object CameraController {
    const val ZOOM_MIN = 0.13f
    const val ZOOM_MAX = 2.8f

    /** 拖屏转镜头+双指捏合/旋转: 直接触摸拖动, 不用虚拟摇杆转镜头。 */
    fun applyDragPinch(
        s: CameraState, zoomChange: Float, dragXPx: Float, dragYPx: Float, rotationDeg: Float
    ): CameraState = CameraState(
        zoom = (s.zoom * zoomChange).coerceIn(ZOOM_MIN, ZOOM_MAX),
        azimuthDeg = Controls.cameraYaw(s.azimuthDeg, dragXPx + rotationDeg * 4f),
        pitch = Controls.cameraPitch(s.pitch, dragYPx)
    )

    fun preset(name: String): CameraState = when (name) {
        "俯瞰" -> CameraState(zoom = 0.16f, azimuthDeg = 0f, pitch = 0.85f) // 约57m看大地图全貌(camera-fix-1047距离映射解耦)
        "近景" -> CameraState(zoom = 1.9f, azimuthDeg = 0f, pitch = 0.30f) // 约5m第三人称近景
        "仰望" -> CameraState(zoom = 1f, azimuthDeg = 0f, pitch = 0f) // 仰角-65°看头顶天空
        else -> CameraState() // 街景/正南: 跟随玩家默认机位
    }

    fun rotate(s: CameraState, deltaDeg: Float): CameraState =
        s.copy(azimuthDeg = Controls.cameraYaw(s.azimuthDeg, -deltaDeg / Controls.CAM_YAW_PER_PX))

    fun pitchBy(s: CameraState, delta: Float): CameraState =
        s.copy(pitch = (s.pitch + delta).coerceIn(Controls.CAM_PITCH_MIN, Controls.CAM_PITCH_MAX))
}

/** 玩家控制器: 移动方向变换、跳跃物理、动作冷却。跃是真运动不是文案。 */
object PlayerController {
    const val GRAVITY_MS2 = 9.8f
    const val JUMP_VELOCITY_MS = 4.2f // 起跳初速: 最高约 0.9m, 凡人轻跃
    const val JUMP_COOLDOWN_MS = 450L
    const val ATTACK_COOLDOWN_MS = 700L
    const val INTERACT_COOLDOWN_MS = 500L
    const val ACTION_COOLDOWN_MS = 900L // 修炼/休息防狂点刷

    data class JumpState(val altM: Float = 0f, val vyMs: Float = 0f, val grounded: Boolean = true)

    fun startJump(s: JumpState, flying: Boolean): JumpState =
        if (s.grounded && !flying) JumpState(0f, JUMP_VELOCITY_MS, grounded = false) else s

    /** 一帧积分: 上升-滞空-落地, 落地 alt 精确归零。 */
    fun stepJump(s: JumpState, dtSec: Float): JumpState {
        if (s.grounded) return s
        val vy = s.vyMs - GRAVITY_MS2 * dtSec
        val alt = s.altM + vy * dtSec
        return if (alt <= 0f && vy < 0f) JumpState(0f, 0f, grounded = true)
        else JumpState(alt.coerceAtLeast(0f), vy, grounded = false)
    }

    /**
     * 屏幕摇杆方向 -> 世界方向(相机相对,真第三人称口径),返回世界 X/Z 单位向量。
     * 摇杆上=离开相机向前(画面深处),右=画面右;镜头转到哪,上就朝哪。
     * 旧等距逆变换与真3D镜头无关,真机表现为方向别扭/像没动,已退场。
     * 方位角口径与 ThirdPersonCamera 一致: 前方=(-sin az,-cos az), 右=(cos az,-sin az)。
     */
    fun worldMoveDir(joyDx: Float, joyDy: Float, azimuthDeg: Float = 0f): Pair<Float, Float> {
        val az = Math.toRadians(azimuthDeg.toDouble())
        val fwdX = -sin(az).toFloat(); val fwdZ = -cos(az).toFloat()
        val rightX = cos(az).toFloat(); val rightZ = -sin(az).toFloat()
        var vx = rightX * joyDx + fwdX * (-joyDy)
        var vz = rightZ * joyDx + fwdZ * (-joyDy)
        val len = sqrt(vx * vx + vz * vz).coerceAtLeast(0.001f)
        vx /= len; vz /= len
        return vx to vz
    }

    fun cooldownReady(lastMs: Long, nowMs: Long, cooldownMs: Long): Boolean =
        nowMs - lastMs >= cooldownMs

    /** 冷却进度 0..1(1=可用), 供按钮转圈/变暗反馈。 */
    fun cooldownProgress(lastMs: Long, nowMs: Long, cooldownMs: Long): Float =
        if (cooldownMs <= 0L) 1f
        else ((nowMs - lastMs).toFloat() / cooldownMs).coerceIn(0f, 1f)
}

/** 上下文动作系统: 按钮只呈现当前真可用的动作, 目标必须是选中者不随便抓人。 */
object ContextActions {
    enum class Id { ATTACK, INTERACT, CULTIVATE, JUMP }
    data class Action(
        val id: Id, val label: String, val enabled: Boolean,
        val targetName: String? = null, val disabledReason: String = "",
        val cooldownProgress: Float = 1f
    )

    fun contextOf(selectedTarget: String?, inCombat: Boolean): HUDLayout.Context = when {
        inCombat -> HUDLayout.Context.COMBAT
        selectedTarget != null -> HUDLayout.Context.INTERACT
        else -> HUDLayout.Context.EXPLORE
    }

    fun actions(
        selectedTarget: String?, flying: Boolean, grounded: Boolean,
        attackReady: Boolean = true, interactReady: Boolean = true
    ): List<Action> = listOf(
        Action(
            Id.ATTACK, "攻击",
            enabled = selectedTarget != null && attackReady,
            targetName = selectedTarget,
            disabledReason = when {
                selectedTarget == null -> "先点选一个人"
                !attackReady -> "招式未复"
                else -> ""
            },
            cooldownProgress = if (attackReady) 1f else 0.5f
        ),
        Action(
            Id.INTERACT, "互动",
            enabled = interactReady,
            targetName = selectedTarget,
            disabledReason = if (interactReady) "" else "稍候",
            cooldownProgress = if (interactReady) 1f else 0.5f
        ),
        Action(Id.CULTIVATE, "修炼", enabled = !flying,
            disabledReason = if (flying) "御器中不能修炼" else ""),
        Action(
            Id.JUMP, "跃",
            enabled = grounded && !flying,
            disabledReason = when {
                flying -> "已在空中"
                !grounded -> "还在半空，落地再跃"
                else -> ""
            }
        )
    )
}

/**
 * UI/UX 重构(2026-12-18 GPT审查): 情境化操作体系。
 * 旧版攻击/互动/修炼/休息/跃五大圆钮常驻右下, 像功能测试面板。
 * 新版按情境动态呈现: 探索只留跃+行止展开(修炼/休息按需),
 * 选中目标才出互动, 进入攻击距离才出攻击(战斗), 体力低休息升为主键,
 * 对话/修炼中收起动作弧。纯逻辑单测 HudModesTest。
 */
object HudModes {
    enum class Mode { EXPLORE, INTERACT, COMBAT, CULTIVATE, LIFE, DIALOGUE }

    data class Plan(
        val mode: Mode,
        val showAttack: Boolean, val showInteract: Boolean, val showJump: Boolean,
        val showCultivate: Boolean, val showRest: Boolean, val showTrayToggle: Boolean,
        val hint: String
    )

    fun plan(
        selectedTarget: String?, distM: Float?,
        attackRangeM: Float, interactRangeM: Float,
        stamina: Int, dialogueOpen: Boolean = false, cultivating: Boolean = false,
        trayExpanded: Boolean = false
    ): Plan = when {
        dialogueOpen -> Plan(Mode.DIALOGUE, false, false, false, false, false, false, "对话中")
        cultivating -> Plan(Mode.CULTIVATE, false, false, false, true, false, false, "修炼中·点修炼收功")
        selectedTarget != null && distM != null && distM <= attackRangeM ->
            Plan(Mode.COMBAT, true, true, true, false, false, false, "可攻击·也可交谈")
        selectedTarget != null -> Plan(Mode.INTERACT, false, true, true, false, false, false,
            if (distM != null && distM <= interactRangeM) "可交谈" else "走近交谈")
        stamina <= 30 -> Plan(Mode.LIFE, false, false, true, trayExpanded, true, true, "体力低·宜休息")
        else -> Plan(Mode.EXPLORE, false, false, true, trayExpanded, trayExpanded, true, "探索")
    }
}
