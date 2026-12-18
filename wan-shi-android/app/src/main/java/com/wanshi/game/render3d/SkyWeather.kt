package com.wanshi.game.render3d

import kotlin.math.cos
import kotlin.math.sin

/**
 * 天空/日月/天气纯逻辑 (2026-12-18 真机追问: 太阳呢天空呢天气呢)。
 * 旧版只有单色 Skybox 死灰一片, 无太阳月亮星星云, 天气只影响数值
 * 不进画面。本模块算太阳/月亮位置 (与方向光同源, 影子方向对齐)、
 * 天幕渐变色、天气对光照的修正; 网格生成在 VillageMesh.buildSky。
 * weather: 0晴 1阴 2雨 3雪 4雾 (Weather.Kind ordinal)。
 */
object SkyWeather {

    /** 太阳方位: x东+ z南+ y上, 单位向量 (指向太阳)。6时东方升起, 18时西方落下。 */
    fun sunDir(hourFloat: Float): FloatArray {
        val t = (hourFloat - 6f) / 12f // 0日出 0.5正午 1日落
        val ang = t * 3.14159f
        val elev = sin(ang).coerceAtLeast(-0.35f)
        return floatArrayOf(cos(ang), elev, 0.38f).also { normalize(it) }
    }

    /** 月亮方位: 与太阳大致相对, 夜里升起。 */
    fun moonDir(hourFloat: Float): FloatArray {
        val s = sunDir(hourFloat)
        return floatArrayOf(-s[0] * 0.8f, (-s[1]).coerceAtLeast(0.18f), -0.3f).also { normalize(it) }
    }

    private fun normalize(v: FloatArray) {
        val l = kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(0.001f)
        v[0] /= l; v[1] /= l; v[2] /= l
    }

    data class SkyColors(
        val zenith: FloatArray, val horizon: FloatArray,
        val sunVisible: Boolean, val moonVisible: Boolean, val starsVisible: Boolean,
        val cloudCover: Float, // 0无云 1满云
        val sunDim: Float       // 天气对太阳强度的乘数
    )

    fun sky(hourFloat: Float, weather: Int): SkyColors {
        val h = ((hourFloat % 24f) + 24f) % 24f
        val dusk = h in 5f..7f || h in 16.5f..19.5f
        // 天幕色连续渐变（光照线）：旧版 day/dusk/night 三档整档切换，
        // 16:30/19:30/05:00/07:00 天空一帧跳色 = "天突然黑"的一半根因。
        // 改关键帧 smoothstep 插值，锚点色与旧三档完全一致，只消除跳变。
        val zenNight = floatArrayOf(0.03f, 0.06f, 0.16f)
        val zenDusk = floatArrayOf(0.30f, 0.36f, 0.62f)
        val zenDay = floatArrayOf(0.22f, 0.45f, 0.78f)
        val horNight = floatArrayOf(0.13f, 0.18f, 0.32f)
        val horDusk = floatArrayOf(0.98f, 0.58f, 0.34f)
        val horDay = floatArrayOf(0.72f, 0.82f, 0.92f)
        fun keyed(night: FloatArray, duskC: FloatArray, dayC: FloatArray): FloatArray {
            // 锚点: 4.5夜 6黎明 8白天 16白天 18黄昏 20夜（与 GI 关键帧同节奏）
            val keys = listOf(0f to night, 4.5f to night, 6f to duskC, 8f to dayC,
                16f to dayC, 18f to duskC, 20f to night, 24f to night)
            val i = keys.indexOfLast { it.first <= h }.coerceIn(0, keys.size - 2)
            val (h0, c0) = keys[i]; val (h1, c1) = keys[i + 1]
            val x = ((h - h0) / (h1 - h0)).coerceIn(0f, 1f)
            return mix(c0, c1, x * x * (3f - 2f * x))
        }
        var zen = keyed(zenNight, zenDusk, zenDay)
        var hor = keyed(horNight, horDusk, horDay)
        val cloud = when (weather) { 1 -> 0.75f; 2 -> 0.95f; 3 -> 0.85f; 4 -> 0.6f; else -> 0.3f }
        val dim = when (weather) { 1 -> 0.55f; 2 -> 0.35f; 3 -> 0.5f; 4 -> 0.45f; else -> 1f }
        if (weather >= 1) { // 阴雨雪雾: 天空压灰
            val greyDay = floatArrayOf(0.55f, 0.58f, 0.62f)
            val greyNight = floatArrayOf(0.08f, 0.10f, 0.16f)
            val grey = keyed(greyNight, greyDay, greyDay)
            zen = mix(zen, grey, 0.65f); hor = mix(hor, grey, 0.55f)
        }
        val night = h !in 6f..18.5f
        return SkyColors(
            zenith = zen, horizon = hor,
            sunVisible = h in 5.5f..18.8f && weather != 2,
            moonVisible = night || dusk,
            starsVisible = night && weather == 0,
            cloudCover = cloud, sunDim = dim
        )
    }

    private fun mix(a: FloatArray, b: FloatArray, t: Float) =
        floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)

    /** 降水粒子下落速度 m/s 与横向漂移; 0=无降水。 */
    fun precipSpeed(weather: Int): Float = when (weather) { 2 -> 17f; 3 -> 2.2f; else -> 0f }
}
