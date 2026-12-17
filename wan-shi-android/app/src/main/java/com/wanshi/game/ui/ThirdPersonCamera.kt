package com.wanshi.game.ui

import kotlin.math.cos
import kotlin.math.sin

/**
 * 真第三人称跟随镜头 (2026-12-17 用户真机判定: "第三视角不知道干啥, 建筑距离永远太近")。
 *
 * 旧机位是 40m 距离 / 39° 俯角 / FOV45 的高空俯瞰: 玩家 1.7m 只占画面高约 5%,
 * 屋顶铺满屏, 根本不是第三人称。成熟手游 (原神/燕云/逆水寒) 默认机位口径:
 * 距离约 6-10m、镜头高约 3-5m、俯角 15-30°、垂直 FOV 55-60°,
 * 玩家居中偏下、占画面高 15-25%, 前方街道/NPC/目标看得见。
 *
 * 本对象是唯一口径: Filament 控制器摆相机、Village3DScene 射线点选都从这里取数,
 * 两边永远一致。双指捏合拉远到全貌俯瞰 (约 72m), 推近到近景 (约 4.5m)。
 */
object ThirdPersonCamera {
    /** 垂直 FOV(度): 45 太窄建筑压屏, 58 是手游第三人称常用值。 */
    const val FOV_DEG = 58.0
    /** 默认(zoom=1)跟随距离 m。 */
    const val DEFAULT_DISTANCE_M = 9.5f
    const val MIN_DISTANCE_M = 4.5f   // 推最近: 看清人物/互动
    const val MAX_DISTANCE_M = 72f    // 拉最远: 大地图全貌俯瞰 (村落150m跨度)
    /** 注视点高度: 玩家胸口略上, 不是头顶也不是脚下。 */
    const val LOOK_HEIGHT_M = 1.45f
    /** 注视点沿镜头前方前移 m: 玩家落到画面中下部, 前方路/NPC 进画面。 */
    const val LOOK_AHEAD_M = 2.1f
    /** 镜头最低高度 m: 防钻地/贴墙根。 */
    const val MIN_CAM_HEIGHT_M = 2.3f

    data class Rig(
        val camX: Double, val camY: Double, val camZ: Double,
        val lookX: Double, val lookY: Double, val lookZ: Double,
        val distanceM: Float, val pitchDeg: Float
    )

    /** zoom(捏合系数,1=默认) -> 跟随距离 m。zoom 越大越近。 */
    fun distanceM(zoom: Float): Float =
        (DEFAULT_DISTANCE_M / zoom.coerceIn(0.13f, 2.8f))
            .coerceIn(MIN_DISTANCE_M, MAX_DISTANCE_M)

    /** 俯角系数(0..1) -> 俯角(度): 6..48, 默认 0.38 约 22°。
     *  2026-12-17真机判定上下死角: 旧12..38拖到头也抬不起/压不下, 放宽两端。 */
    fun pitchDeg(pitch: Float): Float = 6f + pitch.coerceIn(0f, 1f) * 42f

    /**
     * 玩家世界坐标 + 方位角/俯角/缩放 -> 相机位与注视点。
     * 方位角口径不变: camX=sin(az), 右拖减小 az 视角右转 (左右反已修, 不回退)。
     * 玩家水平居中 (注视点只沿前方移, 不横移), 垂直落在中下部。
     */
    fun rig(playerX: Float, playerZ: Float, playerAltM: Float,
            azimuthDeg: Float, pitch: Float, zoom: Float): Rig {
        val dist = distanceM(zoom)
        val pDeg = pitchDeg(pitch)
        val az = Math.toRadians(azimuthDeg.toDouble())
        val pi = Math.toRadians(pDeg.toDouble())
        // 镜头前方(水平): 从相机指向玩家再向前
        val fwdX = -sin(az); val fwdZ = -cos(az)
        val lookX = playerX + fwdX * LOOK_AHEAD_M
        val lookZ = playerZ + fwdZ * LOOK_AHEAD_M
        val lookY = playerAltM + LOOK_HEIGHT_M
        val camX = lookX - fwdX * dist * cos(pi)
        val camZ = lookZ - fwdZ * dist * cos(pi)
        val camY = maxOf(lookY + dist * sin(pi), MIN_CAM_HEIGHT_M.toDouble())
        return Rig(camX, camY, camZ, lookX, lookY.toDouble(), lookZ, dist, pDeg)
    }

    /** 玩家身高占画面高比例(估算): 默认机位须落在 0.12..0.30, 旧俯瞰约 0.05。 */
    fun playerScreenFraction(zoom: Float, playerHeightM: Float = 1.7f): Float {
        val halfH = distanceM(zoom) * kotlin.math.tan(Math.toRadians(FOV_DEG / 2))
        return (playerHeightM / (2 * halfH)).toFloat()
    }
}
