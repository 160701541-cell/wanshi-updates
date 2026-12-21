package com.wanshi.game.gate

import kotlin.math.*

// 天空/天气/夜光门 stage（纯逻辑，未合入主源）
// 治黑板类：无可见太阳/月亮/星星、夜晚无光源灰黑、天气突变无征兆、时辰极值跳变。
// 参数照单：日出06:00日落18:00（季节偏移±45min）、太阳仰角正弦曲线、
// 星可见需太阳仰角<-6°、夜环境光下限0.07永不全黑、天气只许相邻档过渡+最短停留10游戏分、
// 暴雨/雷暴靠隐患积攒（>=50征兆、>=80爆发）不随机突发。
enum class SkyCondition(val intensity: Int, val cloud: Double, val precipMmH: Double, val visibilityM: Double) {
    CLEAR(0, 0.05, 0.0, 20000.0), CLOUDY(1, 0.45, 0.0, 15000.0),
    OVERCAST(2, 0.85, 0.0, 10000.0), FOG(2, 0.70, 0.0, 300.0),
    RAIN(3, 0.90, 4.0, 4000.0), SNOW(3, 0.90, 2.0, 2500.0),
    HEAVY_RAIN(4, 1.0, 18.0, 1200.0), THUNDER(5, 1.0, 25.0, 800.0)
}
data class SkyState(
    val minute: Double, val sunElevationDeg: Double, val sunVisible: Boolean,
    val moonElevationDeg: Double, val moonVisible: Boolean, val moonIllumination: Double,
    val starVisibility: Double, val ambientLight: Double, val skySaturation: Double,
    val weather: SkyCondition, val warning: Boolean
)
object SkyWeatherGate {
    const val NIGHT_AMBIENT_MIN = 0.07
    const val MIN_DWELL_MIN = 10.0
    fun wrapMinute(m: Double): Double? =
        if (!m.isFinite()) null else ((m % 1440.0) + 1440.0) % 1440.0
    // seasonShiftMin: 夏 -45(早日出晚日落) 冬 +45，钳制防极值
    fun sunElevation(minute: Double, seasonShiftMin: Double = 0.0): Double? {
        val m = wrapMinute(minute) ?: return null
        if (!seasonShiftMin.isFinite()) return null
        val shift = seasonShiftMin.coerceIn(-45.0, 45.0)
        val sunrise = 360.0 + shift; val dayLen = 720.0 - 2.0 * shift
        val frac = (m - sunrise) / dayLen // 0日出 0.5正午 1日落，夜为负/>1
        return sin(frac * PI) * 65.0 // 最高65°，夜为负
    }
    fun evaluate(minute: Double, weather: SkyCondition, moonPhase: Double = 0.5,
                 seasonShiftMin: Double = 0.0, hazard: Double = 0.0): SkyState? {
        val m = wrapMinute(minute) ?: return null
        if (!moonPhase.isFinite() || !hazard.isFinite()) return null
        val sunEl = sunElevation(m, seasonShiftMin) ?: return null
        val phase = ((moonPhase % 1.0) + 1.0) % 1.0
        val illum = (1.0 - cos(phase * 2.0 * PI)) / 2.0 // 0朔 0.5上弦? phase0.5=望1.0
        // 月亮与太阳大致反相：太阳落山后升起（简化：仰角=-太阳仰角*0.8+相位偏移）
        val moonEl = -sunEl * 0.8 + (phase - 0.5) * 20.0
        val darkness = when {
            sunEl >= 0.0 -> 0.0
            sunEl <= -12.0 -> 1.0
            else -> -sunEl / 12.0
        }
        val star = if (sunEl >= -6.0) 0.0
            else darkness * (1.0 - weather.cloud) * (1.0 - 0.5 * illum)
        val dayLight = (sunEl / 65.0).coerceIn(0.0, 1.0)
        val moonLight = if (moonEl > 0) 0.10 * illum * (moonEl / 52.0).coerceIn(0.0, 1.0) else 0.0
        val cloudDim = 1.0 - 0.55 * weather.cloud
        val ambient = max(NIGHT_AMBIENT_MIN, (0.12 + 0.88 * dayLight) * cloudDim + moonLight)
            .coerceIn(NIGHT_AMBIENT_MIN, 1.0)
        // 色彩饱和：黎明/黄昏高、正午中、夜低但不为0（防灰黑一片）
        val twilight = exp(-((abs(sunEl)) / 8.0).pow(2))
        val saturation = (0.35 + 0.45 * twilight + 0.20 * dayLight).coerceIn(0.30, 1.0) *
            (1.0 - 0.4 * weather.cloud)
        return SkyState(m, sunEl, sunEl > -2.0, moonEl, moonEl > -2.0, illum,
            star.coerceIn(0.0, 1.0), ambient, saturation.coerceIn(0.15, 1.0),
            weather, hazard.coerceIn(0.0, 100.0) >= 50.0)
    }
    // 天气过渡：只许强度相邻±1（雾/雪同档互转许）、停留不足10分拒、极端天气须隐患>=80
    fun canTransition(from: SkyCondition, to: SkyCondition, dwellMin: Double, hazard: Double): String {
        if (!dwellMin.isFinite() || !hazard.isFinite()) return "REJECT_NAN"
        if (from == to) return "SAME"
        if (dwellMin < MIN_DWELL_MIN) return "REJECT_DWELL"
        if (abs(from.intensity - to.intensity) > 1) return "REJECT_JUMP"
        if ((to == SkyCondition.HEAVY_RAIN || to == SkyCondition.THUNDER) && hazard < 80.0)
            return "REJECT_NO_HAZARD"
        return "OK"
    }
    // 隐患积攒：湿度/气压降驱动，晴天消散；返回钳制0..100
    fun nextHazard(hazard: Double, humidity: Double, pressureDropHpa: Double, dtGameMin: Double): Double? {
        if (!listOf(hazard, humidity, pressureDropHpa, dtGameMin).all { it.isFinite() }) return null
        val dt = dtGameMin.coerceIn(0.0, 60.0)
        val drive = (humidity.coerceIn(0.0, 1.0) - 0.6) * 2.0 + pressureDropHpa.coerceIn(-5.0, 5.0) * 0.4
        return (hazard + drive * dt).coerceIn(0.0, 100.0)
    }
}
