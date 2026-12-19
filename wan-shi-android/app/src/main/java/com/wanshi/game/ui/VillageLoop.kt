package com.wanshi.game.ui

import kotlin.math.sqrt

/**
 * P0 村落可玩闭环纯逻辑: 选中距离门控 / 攻击命中 / 修炼反馈 / 位置镜头存档。
 * MainActivity 只接线; 数值与判定在此单测, 不再散落在页面里凭感觉。
 */
object VillageLoop {
    /** 互动(搭话)距离: 隔街喊话不算互动, 须走近。 */
    const val INTERACT_RANGE_M = 4.0f
    /** 攻击距离: 拳脚/短兵够得着才命中, 远了只提示走近。 */
    const val ATTACK_RANGE_M = 3.0f

    fun distanceM(ax: Float, az: Float, bx: Float, bz: Float): Float {
        val dx = ax - bx; val dz = az - bz
        return sqrt(dx * dx + dz * dz)
    }

    enum class RangeVerdict { IN_RANGE, TOO_FAR, NO_TARGET }

    fun interactVerdict(distM: Float?): RangeVerdict = when {
        distM == null -> RangeVerdict.NO_TARGET
        distM <= INTERACT_RANGE_M -> RangeVerdict.IN_RANGE
        else -> RangeVerdict.TOO_FAR
    }

    fun attackVerdict(distM: Float?): RangeVerdict = when {
        distM == null -> RangeVerdict.NO_TARGET
        distM <= ATTACK_RANGE_M -> RangeVerdict.IN_RANGE
        else -> RangeVerdict.TOO_FAR
    }

    /** 距离文案: 选中条与按钮禁用原因共用, 玩家一眼知道还差多远。 */
    fun rangeText(distM: Float?, rangeM: Float): String = when {
        distM == null -> "未选中"
        distM <= rangeM -> "%.1fm · 可及".format(distM)
        else -> "%.1fm · 还差%.1fm".format(distM, distM - rangeM)
    }

    data class HitResult(val damage: Int, val targetHpAfter: Int, val defeated: Boolean, val text: String)

    /**
     * 原地攻击结算: 伤害随修为涨, 目标气血扣减有下限反馈;
     * 不跳战斗页、不凭空胜利——打没打中、掉了多少血当场说清。
     */
    fun strike(targetName: String, targetHp: Int, cultivation: Int, seed: Int): HitResult {
        val base = 6 + cultivation / 40
        val variance = ((seed * 1103515245 + 12345) ushr 16) % 5 - 2
        val damage = (base + variance).coerceAtLeast(1)
        val after = (targetHp - damage).coerceAtLeast(0)
        val defeated = after <= 0
        val text = if (defeated)
            "你一拳打中${targetName}，他踉跄倒地认输（-${damage}气血）。"
        else
            "你打中${targetName}，他闷哼退开（-${damage}气血，余${after}）。"
        return HitResult(damage, after, defeated, text)
    }

    /** 修炼反馈: 前后修为/体力对照, 不再只弹一句"修炼了"。 */
    fun cultivateText(before: Int, after: Int, staminaAfter: Int): String =
        if (after > before) "打坐吐纳，修为 $before → $after（+${after - before}），体力余$staminaAfter。"
        else "心绪不宁，这次打坐没什么进境（修为$after，体力余$staminaAfter）。"

    /** 位置/镜头/选中存档快照: 重进游戏回到离开的地方, 不是每次回出生点。 */
    data class Snapshot(
        val playerX: Float, val playerY: Float,
        val camZoom: Float, val camAzimuth: Float, val camPitch: Float,
        val selectedTarget: String?
    ) {
        fun encode(): Map<String, String> = mapOf(
            "loopPlayerX" to playerX.toString(),
            "loopPlayerY" to playerY.toString(),
            "loopCamZoom" to camZoom.toString(),
            "loopCamAzimuth" to camAzimuth.toString(),
            "loopCamPitch" to camPitch.toString(),
            "loopSelected" to (selectedTarget ?: "")
        )
    }

    fun decode(fields: Map<String, String?>): Snapshot? {
        val px = fields["loopPlayerX"]?.toFloatOrNull() ?: return null
        val py = fields["loopPlayerY"]?.toFloatOrNull() ?: return null
        return Snapshot(
            playerX = px.coerceIn(-3f, 4f),
            playerY = py.coerceIn(-1f, 2.5f),
            // camera-third-0956: 重进世界回默认第三人称, 俯瞰档(zoom0.16/pitch0.85)不跨重进保留;
            // 捏合/预设仍可在局内拉到72m全貌, 只是开局不许是高空俯视(#240根因A)。
            camZoom = (fields["loopCamZoom"]?.toFloatOrNull() ?: 1f)
                .coerceIn(0.55f, CameraController.ZOOM_MAX),
            // 镜头已360环绕: 方位回绕到-180..180, 不再钳制±75(重进跳变根因)
            camAzimuth = ((fields["loopCamAzimuth"]?.toFloatOrNull() ?: 0f) + 180f)
                .mod(360f) - 180f,
            camPitch = (fields["loopCamPitch"]?.toFloatOrNull() ?: 0.38f)
                .coerceIn(Controls.CAM_PITCH_MIN, 0.60f),
            selectedTarget = fields["loopSelected"]?.takeIf { it.isNotEmpty() }
        )
    }
}
