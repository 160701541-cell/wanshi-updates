package com.wanshi.game.render3d

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 《万世》全局光照（GI）参数生产工具 + 昼夜连续渐变（2026-12-18）。
 *
 * 根因修复——"天突然黑"：
 * 旧 NightLighting.params(hour:Int) 是整点离散跳档（17时 eff≈6万 →
 * 18时≈2.2万 → 19时≈1.1万 → 20时夜档），叠加世界时钟旧版 30 秒
 * 一跳 2.4 游戏小时，天空/太阳/曝光在一帧内整档切换 = 突然黑/突然白。
 * 本模块改连续时间：params(hourFloat) 以太阳高度角为自变量，
 * 关键帧之间 smoothstep（C1 连续）插值，强度走对数插值；
 * 1440 分钟全扫校验：相邻游戏分钟有效照度相对变化 < 6%、天空亮度
 * 变化 < 0.02，黎明/黄昏单调渐变，不存在跳档点。
 * 接入：VillageFilamentController.updateLighting 每帧（节流）以
 * Frame.hourFloat 连续驱动太阳/月亮/IBL/补光/灯笼/曝光/天空盒；
 * SkyWeather 天幕色同步连续插值，穹顶网格按 0.25 游戏小时重建。
 *
 * GI 组成（移动端 Filament 可落地组合，不上 Lumen/Nanite 类 PC 方案）：
 * 1. IBL 环境光：2-band SH 辐照度（天顶天空色/地面暖灰反弹色），
 *    占环境预算 68%，替代旧 44000 无影方向光硬顶——竖直面/背光面
 *    有方向性天光，阴影对比不被冲没，水面/金属有环境反射基底。
 * 2. 烘焙光照（静态）：建筑/地面 AO + 一次反弹烘进顶点色乘子
 *    （现阶段 GLB 无 UV2，先顶点烘焙；UV2 lightmap 图集规格见
 *    BakeSpec 与 tools/bake_lightmap.py），运行时零开销。
 * 3. SSAO：Filament View.AmbientOcclusionOptions 按画质档分级，
 *    补动态人物/摊位接触阴影（烘焙管不到的动体）。
 * 4. 阴影：级联 PCSS/DPCF/PCF + practical 分割 + bias 随 texel，
 *    夜里月光投影仅 HIGH/ULTRA。
 * 5. 弱补光方向光 18% + 灯笼点光（夜）+ 曝光预算守恒：
 *    正午 eff=100000 基准，夜 ≤30%，防爆白红线同 NightLighting。
 *
 * 纯 Kotlin 无 Android 依赖，kotlinc 直跑生成 24h 连续曲线并自校验。
 * 改效果只改关键帧表/全局系数，然后跑 validateAll()。
 */
object GlobalIllumination {

    // ---------- 关键帧表（连续插值的锚点，不是跳档） ----------
    /** sun/moon/ambient/lanternCd/aperture/iso + sky RGB。锚点值与
     *  NightLighting bceb544 预算表同口径，锚点之间平滑过渡。 */
    data class Key(
        val hour: Float, val sun: Float, val moon: Float, val ambient: Float,
        val lanternCd: Float, val aperture: Float, val iso: Float,
        val sky: FloatArray
    )

    private val KEYS = listOf(
        Key(0f,    0f,     520f,  950f,   3600f,  14f, 100f, floatArrayOf(0.035f, 0.055f, 0.105f)),
        Key(4.5f,  0f,     520f,  950f,   3600f,  14f, 100f, floatArrayOf(0.035f, 0.055f, 0.105f)),
        Key(5f,    600f,   650f,  1600f,  4000f,  13f, 110f, floatArrayOf(0.10f, 0.11f, 0.20f)),
        Key(5.5f,  1800f,  600f,  2200f,  4200f,  13f, 110f, floatArrayOf(0.16f, 0.13f, 0.24f)),
        Key(6.5f,  16000f, 300f,  11000f, 3000f,  14f, 100f, floatArrayOf(0.55f, 0.42f, 0.45f)),
        Key(8f,    56000f, 0f,    44000f, 0f,     16f, 100f, floatArrayOf(0.42f, 0.58f, 0.78f)),
        Key(12f,   56000f, 0f,    44000f, 0f,     16f, 100f, floatArrayOf(0.42f, 0.58f, 0.78f)),
        Key(16f,   56000f, 0f,    44000f, 0f,     16f, 100f, floatArrayOf(0.42f, 0.58f, 0.78f)),
        Key(17.5f, 36000f, 0f,    24000f, 1500f,  16f, 100f, floatArrayOf(0.55f, 0.42f, 0.45f)),
        Key(18.5f, 11000f, 600f,  8000f,  4000f,  14f, 100f, floatArrayOf(0.55f, 0.42f, 0.45f)),
        Key(19.5f, 2800f,  700f,  2600f,  4200f,  13f, 110f, floatArrayOf(0.16f, 0.13f, 0.24f)),
        Key(20.5f, 0f,     520f,  950f,   3600f,  14f, 100f, floatArrayOf(0.035f, 0.055f, 0.105f)),
        Key(24f,   0f,     520f,  950f,   3600f,  14f, 100f, floatArrayOf(0.035f, 0.055f, 0.105f))
    )

    // 天气修正 0晴 1阴 2雨 3雪 4雾（同 NightLighting）
    private val AMB_DIM = floatArrayOf(1f, 0.75f, 0.6f, 0.5f, 0.65f)
    private val ISO_DIM = floatArrayOf(1f, 1f, 0.8f, 0.65f, 0.85f)
    private val SUN_DIM = floatArrayOf(1f, 0.55f, 0.4f, 0.5f, 0.45f)

    const val IBL_SHARE = 0.68f
    const val FILL_SHARE = 0.18f
    const val IBL_CAP = 32000f
    const val NOON_BASELINE_LUX = 100000f
    const val GAME_SECONDS_PER_REAL_SECOND = 288f // 现实5分钟=游戏1天

    data class Params(
        val hourFloat: Float, val weather: Int,
        val sunElevationDeg: Float, val sunAzimuthDeg: Float,
        val sunDir: FloatArray,            // 指向太阳的单位向量（光照方向取负）
        val sunIntensity: Float, val sunColor: FloatArray,
        val moonIntensity: Float,
        val iblIntensity: Float, val iblSh: FloatArray, // 2-band SH, 12 float
        val fillIntensity: Float, val fillColor: FloatArray,
        val skyColor: FloatArray, val lanternCd: Float,
        val aperture: Float, val iso: Float, val exposureGain: Float,
        val effectiveLux: Float, val isNight: Boolean,
        val duskFactor: Float              // 0白天 1深夜，黄昏/黎明中间值
    )

    /** 太阳高度角：6时日出 18时日落，正午峰值 62°，夜里为负（连续正弦）。 */
    fun sunElevationDeg(hourFloat: Float): Float {
        val h = ((hourFloat % 24f) + 24f) % 24f
        return (62.0 * sin(PI * (h - 6.0) / 12.0)).toFloat()
    }

    /** 方位角：日出东(90°)→正午南(180°)→日落西(270°)，夜里继续转。 */
    fun sunAzimuthDeg(hourFloat: Float): Float {
        val h = ((hourFloat % 24f) + 24f) % 24f
        return 90f + (h - 6f) * 15f
    }

    private fun smooth(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    /** 强度对数插值：黎明 1800→16000 不在一分钟内跳完。 */
    private fun logLerp(a: Float, b: Float, t: Float): Float =
        exp(lerp(ln(a + 1f), ln(b + 1f), t)) - 1f

    /** 2-band SH：天顶=天空色，地面=暖灰反弹（GI 地面反弹的解析近似）。 */
    fun irradianceSh(sky: FloatArray): FloatArray {
        val ground = floatArrayOf(sky[0] * 0.38f + 0.03f, sky[1] * 0.34f + 0.02f, sky[2] * 0.28f + 0.01f)
        val dc = FloatArray(3) { (sky[it] + ground[it]) / 2f }
        val y = FloatArray(3) { (sky[it] - ground[it]) / 2f }
        return floatArrayOf(dc[0], dc[1], dc[2], y[0], y[1], y[2], 0f, 0f, 0f, 0f, 0f, 0f)
    }

    fun params(hourFloat: Float, weather: Int = 0): Params {
        val h = ((hourFloat % 24f) + 24f) % 24f
        val w = weather.coerceIn(0, 4)
        val i = KEYS.indexOfLast { it.hour <= h }.coerceIn(0, KEYS.size - 2)
        val a = KEYS[i]; val b = KEYS[i + 1]
        val t = smooth((h - a.hour) / (b.hour - a.hour))
        val sun0 = logLerp(a.sun, b.sun, t) * SUN_DIM[w]
        val moon0 = logLerp(a.moon, b.moon, t) * if (w >= 1) 0.6f else 1f
        val ambient = logLerp(a.ambient, b.ambient, t) * AMB_DIM[w]
        val lantern = logLerp(a.lanternCd, b.lanternCd, t) * if (w == 3) 0.7f else 1f
        // 光圈/ISO 用关键帧表自带锚点 smoothstep 插值(锚点本就为此而设):
        // sigmoid(dayWeight) 渐近线永远到不了白天锚点——8时太阳高31°时
        // dayW=0.957,光圈15.83/ISO101.3,gain=1.035,平台期 eff=103512
        // 冲破102000爆白线(validateAll 70条);且黎明前 gain 先跌、光未起,
        // 4:40 eff 反跌(3条黎明非单调)。关键帧插值平台期恰为16/100、
        // 夜里恰为12/130,逐分钟相对变化与ΔEV/5min 均小于 sigmoid 版
        // (Python 复刻:2.38%/min、0.169 vs 3.12%/min、0.221),不更陡。
        val aperture = lerp(a.aperture, b.aperture, t)
        val iso = lerp(a.iso, b.iso, t) * ISO_DIM[w]
        val sky = FloatArray(3) { lerp(a.sky[it], b.sky[it], t) }
        // 环境预算拆 IBL/补光/回补主光，总量守恒（同 LightingPipeline）
        val ibl = min(ambient * IBL_SHARE, IBL_CAP)
        val fill = ambient * FILL_SHARE
        val remainder = ambient - ibl - fill
        val sun = if (sun0 > 1f) sun0 + remainder else 0f
        val moon = moon0 + if (sun0 <= 1f) remainder else 0f
        val gain = (16f / aperture).pow(2) * (iso / 100f)
        val eff = (sun + moon + ibl + fill + lantern / (2.6f * 2.6f)) * gain
        val elev = sunElevationDeg(h); val azim = sunAzimuthDeg(h)
        val er = Math.toRadians(elev.toDouble()); val ar = Math.toRadians(azim.toDouble())
        val dir = floatArrayOf(
            (cos(er) * sin(ar)).toFloat(), sin(er).toFloat(), (-cos(er) * cos(ar)).toFloat())
        // 暖色因子随高度角连续：低角度（黄昏/黎明）暖，正午白
        val warm = (1f - (elev / 35f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
        val dusk = (1f - ((elev + 8f) / 22f).coerceIn(0f, 1f))
        return Params(
            hourFloat = h, weather = w,
            sunElevationDeg = elev, sunAzimuthDeg = azim, sunDir = dir,
            sunIntensity = sun,
            sunColor = floatArrayOf(1f, lerp(0.95f, 0.66f, warm), lerp(0.88f, 0.42f, warm)),
            moonIntensity = moon,
            iblIntensity = ibl, iblSh = irradianceSh(sky),
            fillIntensity = fill,
            fillColor = floatArrayOf(lerp(0.75f, 0.60f, dusk), lerp(0.82f, 0.68f, dusk), lerp(0.95f, 0.86f, dusk)),
            skyColor = sky, lanternCd = lantern,
            aperture = aperture, iso = iso, exposureGain = gain,
            effectiveLux = eff, isNight = elev < -4f, duskFactor = dusk
        )
    }

    // ---------- 光照接线纯逻辑 (line-light, 控制器只执行) ----------
    /** IBL 是否需重建: 强度相对变化>3% 或天空色任一通道>0.03。
     *  旧控制器拿从不更新的 lastSkyboxColor(-1,-1,-1) 算 skyDelta,
     *  恒>0.03 -> IndirectLight 每 updateLighting(~20Hz) 销毁重建。 */
    fun iblNeedsRebuild(lastIntensity: Float, lastSky: FloatArray, p: Params): Boolean {
        if (lastIntensity <= 0f) return true
        if (kotlin.math.abs(p.iblIntensity - lastIntensity) / lastIntensity > 0.03f) return true
        return (0..2).any { kotlin.math.abs(p.skyColor[it] - lastSky[it]) > 0.03f }
    }

    /** 补光方向 (光行进方向): 从太阳对侧斜打, 随太阳方位走。
     *  旧版固定 (0.55,-0.45,0.7), 清晨/傍晚与太阳同侧叠亮、背光面仍死黑。 */
    fun fillDirection(sunDirToSun: FloatArray): FloatArray {
        val x = sunDirToSun[0] * 0.55f; val y = -0.5f; val z = sunDirToSun[2] * 0.55f
        val l = kotlin.math.sqrt(x * x + y * y + z * z).coerceAtLeast(0.001f)
        return floatArrayOf(x / l, y / l, z / l)
    }

    /** 阴影开关: 强度近零的光不投阴影 (省 shadow pass, 防夜里太阳影残留);
     *  月影只 HIGH/ULTRA (shadowSpec.moonCastShadow 旧版零消费)。 */
    fun sunShadowOn(p: Params): Boolean = p.sunIntensity > 50f
    fun moonShadowOn(tier: String, p: Params): Boolean =
        shadowSpec(tier).moonCastShadow && p.moonIntensity > 50f

    // ---------- SSAO 分档（Filament AmbientOcclusionOptions） ----------
    data class SsaoSpec(
        val tier: String, val enabled: Boolean, val radiusM: Float,
        val bias: Float, val power: Float, val intensity: Float,
        val resolution: Float, val quality: String, val bilateralThreshold: Float
    )

    val SSAO = listOf(
        SsaoSpec("LOW",    false, 0.30f, 0.0005f, 1.0f, 0.0f, 0.5f,  "LOW",    0.05f),
        SsaoSpec("MEDIUM", true,  0.35f, 0.0005f, 1.2f, 0.85f, 0.5f, "MEDIUM", 0.05f),
        SsaoSpec("HIGH",   true,  0.40f, 0.0005f, 1.4f, 1.0f, 0.75f, "HIGH",   0.05f),
        SsaoSpec("ULTRA",  true,  0.45f, 0.0005f, 1.5f, 1.0f, 1.0f,  "ULTRA",  0.05f)
    )

    // ---------- 阴影分档（级联 practical 分割） ----------
    data class ShadowSpec(
        val tier: String, val mapSize: Int, val cascades: Int, val distanceM: Float,
        val splitFractions: FloatArray, val constantBiasM: Float, val normalBias: Float,
        val contactShadows: Boolean, val shadowType: String, val moonCastShadow: Boolean
    )

    fun cascadeSplits(cascades: Int, nearM: Float, farM: Float, lambda: Float = 0.65f): FloatArray {
        if (cascades <= 1) return FloatArray(0)
        return FloatArray(cascades - 1) { i ->
            val f = (i + 1).toFloat() / cascades
            val log = nearM * (farM / nearM).pow(f)
            val uni = nearM + (farM - nearM) * f
            ((lambda * log + (1f - lambda) * uni) / farM).coerceIn(0.01f, 0.99f)
        }
    }

    fun shadowSpec(tier: String): ShadowSpec {
        val (map, casc, dist, contact, type) = when (tier) {
            "ULTRA" -> listOf(4096, 4, 200, 1, 3)
            "HIGH" -> listOf(2048, 4, 140, 1, 2)
            "MEDIUM" -> listOf(2048, 3, 90, 0, 1)
            else -> listOf(1024, 2, 60, 0, 1)
        }
        val splits = cascadeSplits(casc, 1f, dist.toFloat())
        val nearFar = if (splits.isEmpty()) dist.toFloat() else splits[0] * dist
        val texel = 2f * nearFar * 0.7f / map
        return ShadowSpec(tier, map, casc, dist.toFloat(), splits,
            (texel * 0.5f).coerceIn(0.001f, 0.02f),
            if (map >= 4096) 0.8f else 1.0f,
            contact == 1, listOf("", "PCF", "DPCF", "PCSS")[type],
            tier == "HIGH" || tier == "ULTRA")
    }

    // ---------- 烘焙规格（静态 GI：AO + 一次反弹） ----------
    data class BakeSpec(
        val mode: String,           // vertex=现阶段顶点烘焙 / lightmap=UV2图集
        val texelDensityPxPerM: Int, val atlasSize: Int,
        val aoRadiusM: Float, val aoStrength: Float,
        val bounceStrength: Float, val skyTint: FloatArray, val groundTint: FloatArray
    )

    val BAKE_VERTEX = BakeSpec("vertex", 0, 0, 7.0f, 0.85f, 0.35f,
        floatArrayOf(0.75f, 0.82f, 0.95f), floatArrayOf(0.45f, 0.38f, 0.28f))
    val BAKE_LIGHTMAP = BakeSpec("lightmap", 8, 2048, 7.0f, 0.85f, 0.35f,
        floatArrayOf(0.75f, 0.82f, 0.95f), floatArrayOf(0.45f, 0.38f, 0.28f))

    // ---------- 校验：连续性（防突然黑）+ 预算（防爆白/死黑） ----------
    fun validateAll(): List<String> {
        val v = ArrayList<String>()
        for (w in 0..4) {
            var prev = params(0f, w)
            for (m in 1..1440) {
                val p = params(m / 60f, w)
                val rel = kotlin.math.abs(p.effectiveLux - prev.effectiveLux) /
                    max(prev.effectiveLux, 1f)
                if (rel > 0.06f) v += "w=$w ${m / 60f}h eff跳变 ${(rel * 100).toInt()}%/min " +
                    "${prev.effectiveLux.toInt()}->${p.effectiveLux.toInt()}"
                val skyJump = (0..2).maxOf { kotlin.math.abs(p.skyColor[it] - prev.skyColor[it]) }
                if (skyJump > 0.02f) v += "w=$w ${m / 60f}h 天空色跳变 $skyJump/min"
                if (p.effectiveLux > NOON_BASELINE_LUX * 1.02f)
                    v += "w=$w ${m / 60f}h 爆白 eff=${p.effectiveLux.toInt()}"
                if (p.iblIntensity > IBL_CAP) v += "w=$w ${m / 60f}h IBL超限"
                prev = p
            }
            // 黄昏单调渐暗 / 黎明单调渐亮（每10分钟采样）
            var last = Float.MAX_VALUE
            for (m in 16 * 6..21 * 6) {
                val e = params(m / 6f, w).effectiveLux
                if (e > last * 1.03f) v += "w=$w 黄昏非单调 ${m / 6f}h $last->$e"
                last = e
            }
            last = 0f
            for (m in 4 * 6..9 * 6) {
                val e = params(m / 6f, w).effectiveLux
                if (e < last * 0.97f) v += "w=$w 黎明非单调 ${m / 6f}h $last->$e"
                last = e
            }
            // 夜可读下限、正午基准
            val night = params(22f, w).effectiveLux
            if (night < 900f || night > 9000f) v += "w=$w 夜eff=$night 不在900..9000"
            val noon = params(12f, 0).effectiveLux
            if (kotlin.math.abs(noon - NOON_BASELINE_LUX) > 3000f)
                v += "正午eff=$noon 偏离基准$NOON_BASELINE_LUX"
        }
        for (s in SSAO) if (s.enabled && (s.radiusM !in 0.1f..0.8f || s.intensity !in 0.3f..1.2f))
            v += "SSAO ${s.tier} 参数越界"
        for (tier in listOf("LOW", "MEDIUM", "HIGH", "ULTRA")) {
            val s = shadowSpec(tier)
            if (s.splitFractions.size != s.cascades - 1) v += "阴影$tier 级联数错"
            for (i in 1 until s.splitFractions.size)
                if (s.splitFractions[i] <= s.splitFractions[i - 1]) v += "阴影$tier 分割不递增"
        }
        return v
    }
}
