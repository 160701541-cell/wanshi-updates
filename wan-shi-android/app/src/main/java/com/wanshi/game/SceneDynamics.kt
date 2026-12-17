package com.wanshi.game

import kotlin.math.PI
import kotlin.math.sin

/**
 * 场景动态层纯逻辑（美术圣经 ART_BIBLE.md §动态）：
 * 昼夜光影连续渐变、天气粒子规格、季节色调、品阶辉光、
 * 灯火/水面/呼吸的确定性动画函数。无 Compose 依赖，可单测；
 * UI 层只按这里的参数绘制，保证同一时刻同一画面、可复现验收。
 */
object SceneDynamics {

    /** 一帧光影参数。颜色均为 ARGB Long，alpha 0..1。 */
    data class LightFrame(
        val tintArgb: Long,
        val tintAlpha: Float,
        /** 日/月光晕强度 0..1 与横向位置 0..1（东升西落）。 */
        val sunGlow: Float,
        val sunX: Float,
        val sunWarmth: Float,
        /** 灯火强度：入夜渐亮，白昼熄灭。 */
        val lantern: Float,
        /** 星光强度：深夜最亮。 */
        val stars: Float,
        val label: String
    )

    // 昼夜关键帧：小时 -> (色罩, alpha, 日光, 暖度, 灯火, 星光, 标签)
    private data class Key(
        val hour: Float, val tint: Long, val alpha: Float,
        val sun: Float, val warmth: Float, val lantern: Float,
        val stars: Float, val label: String
    )

    private val KEYS = listOf(
        Key(0f, 0xFF0A1428, 0.52f, 0.05f, 0.0f, 1.0f, 1.0f, "深夜"),
        Key(4.5f, 0xFF0A1428, 0.50f, 0.05f, 0.0f, 1.0f, 0.9f, "夜深"),
        Key(6f, 0xFF3A3A5A, 0.34f, 0.25f, 0.4f, 0.7f, 0.25f, "黎明"),
        Key(7.5f, 0xFFF0B878, 0.16f, 0.75f, 0.9f, 0.15f, 0.0f, "清晨"),
        Key(10f, 0xFFFFE8C0, 0.05f, 1.0f, 0.35f, 0.0f, 0.0f, "上午"),
        Key(13f, 0xFFFFFFFF, 0.02f, 1.0f, 0.15f, 0.0f, 0.0f, "午间"),
        Key(16f, 0xFFF0D098, 0.08f, 0.9f, 0.45f, 0.0f, 0.0f, "午后"),
        Key(17.8f, 0xFFE07840, 0.22f, 0.65f, 1.0f, 0.35f, 0.0f, "暮色"),
        Key(19.2f, 0xFF2A2A4A, 0.40f, 0.15f, 0.6f, 0.9f, 0.4f, "入夜"),
        Key(21f, 0xFF0A1428, 0.50f, 0.05f, 0.0f, 1.0f, 1.0f, "夜幕"),
        Key(24f, 0xFF0A1428, 0.52f, 0.05f, 0.0f, 1.0f, 1.0f, "深夜")
    )

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** ARGB 逐通道插值。 */
    fun lerpArgb(a: Long, b: Long, t: Float): Long {
        fun ch(shift: Int): Long {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * t).toLong().coerceIn(0, 255) shl shift
        }
        return ch(24) or ch(16) or ch(8) or ch(0)
    }

    /**
     * 连续游戏时刻：存档时分 + 真实流逝秒数按世界时钟速率推进
     * （现实 5 分钟 = 游戏 1 天 => 1 现实秒 = 0.08 游戏小时），
     * 光影因此在眼前缓缓流动，而不是整点跳变。
     */
    fun fractionalHour(hour: Int, minute: Int, elapsedSec: Float, speed: Float = 1f): Float {
        val base = hour + minute / 60f
        val advanced = base + elapsedSec * (24f / 300f) * speed.coerceIn(0.1f, 4f)
        return ((advanced % 24f) + 24f) % 24f
    }

    /** 给定连续时刻的光影帧（关键帧间平滑插值，无跳变）。 */
    fun lightAt(fracHour: Float): LightFrame {
        val h = ((fracHour % 24f) + 24f) % 24f
        val i = KEYS.indexOfLast { it.hour <= h }.coerceIn(0, KEYS.size - 2)
        val a = KEYS[i]; val b = KEYS[i + 1]
        val t = if (b.hour > a.hour) (h - a.hour) / (b.hour - a.hour) else 0f
        // 日月横向位置：6 时东（0.12）-> 18 时西（0.88），夜里月亮反向缓行。
        val sunX = if (h in 6f..18f) lerp(0.12f, 0.88f, (h - 6f) / 12f)
            else lerp(0.85f, 0.15f, (((h + 6f) % 24f) / 12f).coerceIn(0f, 1f))
        return LightFrame(
            tintArgb = lerpArgb(a.tint, b.tint, t),
            tintAlpha = lerp(a.alpha, b.alpha, t),
            sunGlow = lerp(a.sun, b.sun, t),
            sunX = sunX,
            sunWarmth = lerp(a.warmth, b.warmth, t),
            lantern = lerp(a.lantern, b.lantern, t),
            stars = lerp(a.stars, b.stars, t),
            label = if (t < 0.5f) a.label else b.label
        )
    }

    /** 季节色罩（与昼夜叠加，低 alpha 不抢光影）。 */
    fun seasonTint(season: Seasons.Season): Pair<Long, Float> = when (season) {
        Seasons.Season.SPRING -> 0xFF7AB87AL to 0.07f
        Seasons.Season.SUMMER -> 0xFFF0D98AL to 0.05f
        Seasons.Season.AUTUMN -> 0xFFC98A4AL to 0.10f
        Seasons.Season.WINTER -> 0xFFA8C4DC to 0.10f
    }

    enum class ParticleKind { NONE, RAIN, SNOW, FOG, PETAL, LEAF, FIREFLY }

    data class ParticleSpec(
        val kind: ParticleKind, val count: Int,
        val speed: Float, val size: Float, val alpha: Float
    )

    /** 天气+季节+昼夜决定粒子：雨雪雾优先，晴天春飘花瓣、秋落叶、夏夜萤火。 */
    fun particleSpec(weather: Weather.Kind, season: Seasons.Season, fracHour: Float): ParticleSpec =
        when (weather) {
            Weather.Kind.RAIN -> ParticleSpec(ParticleKind.RAIN, 90, 1.6f, 1.4f, 0.55f)
            Weather.Kind.SNOW -> ParticleSpec(ParticleKind.SNOW, 70, 0.35f, 2.6f, 0.9f)
            Weather.Kind.FOG -> ParticleSpec(ParticleKind.FOG, 7, 0.05f, 90f, 0.16f)
            Weather.Kind.CLOUDY -> ParticleSpec(ParticleKind.FOG, 3, 0.04f, 110f, 0.08f)
            Weather.Kind.SUNNY -> when {
                season == Seasons.Season.SPRING ->
                    ParticleSpec(ParticleKind.PETAL, 26, 0.22f, 3.2f, 0.8f)
                season == Seasons.Season.AUTUMN ->
                    ParticleSpec(ParticleKind.LEAF, 22, 0.3f, 3.6f, 0.85f)
                season == Seasons.Season.SUMMER && (fracHour >= 19f || fracHour < 5f) ->
                    ParticleSpec(ParticleKind.FIREFLY, 30, 0.12f, 2.2f, 0.95f)
                else -> ParticleSpec(ParticleKind.NONE, 0, 0f, 0f, 0f)
            }
        }

    /** 确定性伪随机 0..1（种子恒定，帧间稳定不闪烁）。 */
    fun hash01(seed: Int): Float {
        var x = seed * 2654435761L
        x = x xor (x shr 13); x *= 1274126177L; x = x xor (x shr 16)
        return ((x and 0xFFFFFF).toFloat() / 0x1000000)
    }

    /**
     * 粒子位置（归一化坐标）：种子定起点，时间推进下落+横漂，
     * 纵向循环。同一 (seed,t) 恒定位置，可逐帧复现验收。
     */
    fun particlePos(seed: Int, tSec: Float, speed: Float): Pair<Float, Float> {
        val x0 = hash01(seed * 3 + 1)
        val y0 = hash01(seed * 3 + 2)
        val drift = (hash01(seed * 3 + 3) - 0.5f) * 0.08f
        val y = frac(y0 + tSec * speed * 0.14f)
        val x = frac(x0 + drift * tSec * 0.2f + sin((tSec * 0.9f + seed).toDouble()).toFloat() * 0.012f)
        return x to y
    }

    fun frac(v: Float): Float = v - kotlin.math.floor(v)

    /** 灯火摇曳 0.75..1.15（多频正弦叠加，非随机跳变）。 */
    fun lanternFlicker(seed: Int, tSec: Float): Float =
        0.95f + 0.12f * sin((tSec * 7.3f + seed * 1.7f).toDouble()).toFloat() +
            0.06f * sin((tSec * 13.1f + seed * 0.9f).toDouble()).toFloat()

    /** 水面波光横移相位 0..1。 */
    fun waterPhase(tSec: Float): Float = frac(tSec * 0.07f)

    /** NPC 呼吸浮动（dp 量级）：每人相位不同，幅度 ±1.6。 */
    fun breathOffset(index: Int, tSec: Float): Float =
        sin((tSec * 1.9f + index * 1.31f).toDouble()).toFloat() * 1.6f

    /** 云雾横漂位置 0..1（慢速循环）。 */
    fun mistX(seed: Int, tSec: Float): Float = frac(hash01(seed) + tSec * 0.008f * (0.6f + hash01(seed + 9)))

    /**
     * 品阶辉光：凡品无光，品阶越高辉光越强、脉动越快；
     * 棱彩流光、太初金辉（颜色随时间在色环上走，见 glowColorAt）。
     */
    data class GradeGlow(val colorArgb: Long, val intensity: Float, val periodSec: Float)

    fun gradeGlow(gradeIndex: Int): GradeGlow = when (gradeIndex.coerceIn(0, 7)) {
        0 -> GradeGlow(0xFF9AA79D, 0f, 0f)
        1 -> GradeGlow(0xFFB8C4B0, 0.18f, 3.2f)
        2 -> GradeGlow(0xFF7AB87A, 0.3f, 2.8f)
        3 -> GradeGlow(0xFF6AA8D8, 0.45f, 2.4f)
        4 -> GradeGlow(0xFFB07AD8, 0.6f, 2.0f)
        5 -> GradeGlow(0xFFE07840, 0.78f, 1.7f)
        6 -> GradeGlow(0xFFC9A8FF, 0.95f, 1.4f)
        else -> GradeGlow(0xFFFFD76A, 1.0f, 1.1f)
    }

    /** 辉光脉动 0..1（正弦呼吸，非闪烁）。 */
    fun glowPulse(gradeIndex: Int, tSec: Float): Float {
        val g = gradeGlow(gradeIndex)
        if (g.intensity <= 0f || g.periodSec <= 0f) return 0f
        val s = 0.5f + 0.5f * sin((tSec * 2.0 * PI / g.periodSec).toDouble()).toFloat()
        return g.intensity * (0.45f + 0.55f * s)
    }

    /** 棱彩流光色（色环旋转）；其余品阶恒定色。 */
    fun glowColorAt(gradeIndex: Int, tSec: Float): Long {
        if (gradeIndex != 6) return gradeGlow(gradeIndex).colorArgb
        val hue = frac(tSec * 0.12f)
        return hsvToArgb(hue, 0.55f, 1.0f)
    }

    fun hsvToArgb(h: Float, s: Float, v: Float): Long {
        val i = (h * 6).toInt() % 6
        val f = h * 6 - (h * 6).toInt()
        val p = v * (1 - s); val q = v * (1 - f * s); val u = v * (1 - (1 - f) * s)
        val (r, g, b) = when (i) {
            0 -> Triple(v, u, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, u)
            3 -> Triple(p, q, v); 4 -> Triple(u, p, v); else -> Triple(v, p, q)
        }
        fun c(x: Float) = (x * 255).toInt().coerceIn(0, 255).toLong()
        return (0xFFL shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
}
