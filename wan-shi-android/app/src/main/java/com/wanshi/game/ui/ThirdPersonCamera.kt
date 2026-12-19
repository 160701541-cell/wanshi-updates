package com.wanshi.game.ui

import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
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
    const val DEFAULT_DISTANCE_M = 7.5f   // camera-third: 9.5->7.5m 玩家占画面高约16%->约21%
    const val MIN_DISTANCE_M = 4.5f   // 推最近: 看清人物/互动
    const val MAX_DISTANCE_M = 72f    // 拉最远: 大地图全貌俯瞰 (村落150m跨度)
    /** 注视点高度: 玩家胸口略上, 不是头顶也不是脚下。 */
    const val LOOK_HEIGHT_M = 1.45f
    /** 注视点沿镜头前方前移 m: 玩家落到画面中下部, 前方路/NPC 进画面。 */
    const val LOOK_AHEAD_M = 2.6f         // camera-third: 2.1->2.6m 注视点更靠前, 玩家落下方中间
    /** 镜头最低高度 m: 防钻地。仰望时镜头须降到头顶以下,旧2.3m把仰角锁死。 */
    const val MIN_CAM_HEIGHT_M = 0.45 // Double: 0.45f转Double是0.44999…会跌破0.45下限
    /** 仰望极限(度,负=抬头): -65°时镜头钳在0.45m、注视点抬高,实测视线朝上62.3°,
     *  FOV58上沿91.3°越过天顶看头顶天空;旧-55°上沿只有83.5°够不到天顶(红测实证)。 */
    const val MAX_LOOK_UP_DEG = -65f
    /** 俯视极限(度): 近乎正上方俯瞰。 */
    const val MAX_LOOK_DOWN_DEG = 68f

    data class Rig(
        val camX: Double, val camY: Double, val camZ: Double,
        val lookX: Double, val lookY: Double, val lookZ: Double,
        val distanceM: Float, val pitchDeg: Float
    )

    // camera-fix-1047: 距离映射与默认距离解耦——旧 DEFAULT/zoom 在默认9.5->7.5m后
    // 把捏合最远72m带偏成57.69m、俯瞰预设59m带偏成46.9m(CI pinchOutSeesWholeBigMap 红),
    // 大地图全貌是独立规格不随默认机位缩放。分段幂律锚点: zoom0.13->72m / 1->7.5m / 2.8->4.5m,
    // 俯瞰预设0.16->约57.2m、近景预设1.9->约5.5m, 单调连续。
    private val FAR_EXPONENT = ln((MAX_DISTANCE_M / DEFAULT_DISTANCE_M).toDouble()) / ln(1.0 / 0.13)
    private val NEAR_EXPONENT = ln((DEFAULT_DISTANCE_M / MIN_DISTANCE_M).toDouble()) / ln(2.8)

    /** zoom(捏合系数,1=默认) -> 跟随距离 m。zoom 越大越近。 */
    fun distanceM(zoom: Float): Float {
        val z = zoom.coerceIn(0.13f, 2.8f).toDouble()
        val d = if (z <= 1.0) DEFAULT_DISTANCE_M * (1.0 / z).pow(FAR_EXPONENT)
        else DEFAULT_DISTANCE_M / z.pow(NEAR_EXPONENT)
        return d.toFloat().coerceIn(MIN_DISTANCE_M, MAX_DISTANCE_M)
    }

    /**
     * 俯角系数(0..1) -> 俯角(度),分段线性: 0=-65°仰望天顶, 0.15=-20°抬头,
     * 0.25=2°平视略俯, 0.38=16°默认(camera-third), 0.85=55°俯瞰, 1=68°近正俯视。
     * 2026-12-18真机判定"视角不能往头顶看": 旧6..48°镜头永远在头顶上方往下看,
     * 上滑到头也看不见天空。负俯角=镜头降到注视点下方、视线朝上。
     */
    fun pitchDeg(pitch: Float): Float {
        val p = pitch.coerceIn(0f, 1f)
        val pts = arrayOf(
            0f to MAX_LOOK_UP_DEG, 0.15f to -20f, 0.25f to 2f,
            0.38f to 16f, 0.85f to 55f, 1f to MAX_LOOK_DOWN_DEG
            // camera-third: 默认俯角22->16deg看街道立面而非屋顶; 仰望端-65deg不变
        )
        for (i in 0 until pts.size - 1) {
            val (x0, y0) = pts[i]; val (x1, y1) = pts[i + 1]
            if (p <= x1) return y0 + (y1 - y0) * (p - x0) / (x1 - x0)
        }
        return MAX_LOOK_DOWN_DEG
    }

    /**
     * 玩家世界坐标 + 方位角/俯角/缩放 -> 相机位与注视点。
     * 方位角口径不变: camX=sin(az), 右拖减小 az 视角右转 (左右反已修, 不回退)。
     * 玩家水平居中 (注视点只沿前方移, 不横移), 垂直落在中下部。
     */
    fun rig(playerX: Float, playerZ: Float, playerAltM: Float,
            azimuthDeg: Float, pitch: Float, zoom: Float): Rig {
        val baseDist = distanceM(zoom)
        val pDeg = pitchDeg(pitch)
        val az = Math.toRadians(azimuthDeg.toDouble())
        val pi = Math.toRadians(pDeg.toDouble())
        // 仰望量 0..1: 俯角为负时注视点抬到头顶上方、镜头拉近降到身后低处,
        // 视线真朝上看天顶;不拉近的话9.5m距离下镜头会钻到地下被钳平、仰角失效。
        val up = if (pDeg < 0f) (-pDeg / -MAX_LOOK_UP_DEG).coerceIn(0f, 1f) else 0f
        val dist = baseDist * (1f - 0.45f * up)
        val lookAhead = LOOK_AHEAD_M * (1f - 0.8f * up)
        // 镜头前方(水平): 从相机指向玩家再向前
        val fwdX = -sin(az); val fwdZ = -cos(az)
        val lookX = playerX + fwdX * lookAhead
        val lookZ = playerZ + fwdZ * lookAhead
        val lookY = playerAltM + LOOK_HEIGHT_M + 3.2f * up
        val camX = lookX - fwdX * dist * cos(pi)
        val camZ = lookZ - fwdZ * dist * cos(pi)
        // 地面碰撞: 镜头不低于地面0.45m;仰望时靠注视点抬高保住真实仰角,不钳平视线
        val camY = maxOf(lookY + dist * sin(pi),
            playerAltM + MIN_CAM_HEIGHT_M)
        return Rig(camX, camY, camZ, lookX, lookY.toDouble(), lookZ, dist, pDeg)
    }

    /** 玩家身高占画面高比例(估算): 默认机位须落在 0.12..0.30, 旧俯瞰约 0.05。 */
    fun playerScreenFraction(zoom: Float, playerHeightM: Float = 1.7f): Float {
        val halfH = distanceM(zoom) * kotlin.math.tan(Math.toRadians(FOV_DEG / 2))
        return (playerHeightM / (2 * halfH)).toFloat()
    }
}
