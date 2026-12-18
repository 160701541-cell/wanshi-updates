package com.wanshi.game.render3d

/**
 * 昼夜光照参数 (2026-12-18 真机曝光爆白修复)。
 *
 * 上一版为治"夜里全黑剪影"矫枉过正, 三重叠加爆白:
 * 环境光夜里 32000 (白天 44000 的 73%) + 月光 14000 + 灯笼 220000cd
 * (灯下 2.6m 地面照度 220000/2.6^2 ≈ 32500 lux), 再叠夜里曝光
 * f/5.6+ISO320 相对白天 f/16+ISO100 放大 (16/5.6)^2*3.2 ≈ 26 倍,
 * 夜里地面有效照度 ≈ 白天 20 倍 -> 白茫茫; 19 时被划进夜档
 * (night = h !in 6..18) 全套夜参数压上黄昏 -> 19 时全白;
 * 雪天只压太阳 (sunDim 0.5) 不压环境光/曝光, 雪地反照 ~0.8 -> 过曝。
 *
 * 修法: 按"有效照度 = (太阳+月光+环境+灯笼地面照度) * 曝光增益"
 * 做预算表, 白天正午 = 100000 为基准, 夜里压到 ~19% (可读的月夜,
 * 不是白天), 19 时单列黄昏档 (~22%), 灯笼降到 12000cd
 * (灯下地面 ~1775 lux 暖光池, 近灯高光不整片 clipping),
 * 夜曝光增益封顶 ~3.2 倍; 雪/雨/阴/雾同步压环境光与 ISO。
 * 纯逻辑无 Android 依赖, 单测守预算上限防再爆白。
 */
object NightLighting {

    data class Params(
        val sunIntensity: Float, val sunR: Float, val sunG: Float, val sunB: Float,
        val moonIntensity: Float,
        val ambientIntensity: Float, val ambR: Float, val ambG: Float, val ambB: Float,
        val skyR: Float, val skyG: Float, val skyB: Float,
        /** 灯笼点光源强度 (candela, Filament 物理单位); 白天 0。 */
        val lanternIntensity: Float,
        val isNight: Boolean,
        /** 相机曝光: 夜里只放大约 3.2 倍, 靠光强预算分昼夜, 不靠曝光硬拉。 */
        val aperture: Float, val iso: Float
    )

    /** 相对白天 f/16+ISO100 的曝光增益。 */
    fun exposureGain(p: Params): Float {
        val a = 16f / p.aperture
        return a * a * (p.iso / 100f)
    }

    /** 地面有效照度预算 (lux 口径): 灯笼按灯下 [lanternDistM] 米折算。 */
    fun effectiveLux(p: Params, lanternDistM: Float = 2.6f): Float =
        (p.sunIntensity + p.moonIntensity + p.ambientIntensity +
            p.lanternIntensity / (lanternDistM * lanternDistM)) * exposureGain(p)

    /**
     * @param weather 0晴 1阴 2雨 3雪 4雾 (Weather.Kind ordinal)。
     * 太阳的天气压暗由 SkyWeather.sunDim 在控制器叠加, 这里不重复压太阳,
     * 只压环境光/月光/灯笼与 ISO, 补上旧版"只压太阳"的缺口。
     */
    fun params(hour: Int, weather: Int = 0): Params {
        val h = ((hour % 24) + 24) % 24
        val night = h >= 20 || h <= 4
        val warm = h in 5..7 || h in 17..19
        // 时段预算表: sun / moon / ambient / lantern(cd) / aperture / iso
        val t = when (h) {
            in 8..16 -> floatArrayOf(56000f, 0f, 44000f, 0f, 16f, 100f)
            7 -> floatArrayOf(42000f, 0f, 32000f, 0f, 16f, 100f)
            17 -> floatArrayOf(36000f, 0f, 24000f, 1500f, 16f, 100f)
            6 -> floatArrayOf(16000f, 300f, 11000f, 3000f, 14f, 100f)
            18 -> floatArrayOf(11000f, 600f, 8000f, 4000f, 14f, 100f)
            5 -> floatArrayOf(1800f, 900f, 3400f, 7000f, 12f, 125f)
            19 -> floatArrayOf(2800f, 1200f, 4600f, 8000f, 12f, 125f)
            else -> floatArrayOf(0f, 1700f, 2600f, 12000f, 11f, 150f) // 20..4 夜
        }
        // 天气修正: 阴雨雪雾压环境光与曝光, 雪地高反照额外压 ISO 与灯笼
        val ambDim = when (weather) { 1 -> 0.75f; 2 -> 0.6f; 3 -> 0.5f; 4 -> 0.65f; else -> 1f }
        val isoDim = when (weather) { 2 -> 0.8f; 3 -> 0.65f; 4 -> 0.85f; else -> 1f }
        val moonDim = if (weather >= 1) 0.6f else 1f
        val lanternDim = if (weather == 3) 0.7f else 1f
        return Params(
            sunIntensity = t[0],
            sunR = 1f, sunG = if (warm) 0.72f else 0.95f, sunB = if (warm) 0.5f else 0.88f,
            moonIntensity = t[1] * moonDim,
            ambientIntensity = t[2] * ambDim,
            ambR = if (night) 0.55f else 0.75f,
            ambG = if (night) 0.65f else 0.82f,
            ambB = if (night) 0.95f else 0.95f,
            // 夜空压暗 (旧 0.16/0.22/0.42 本身就是一片灰蓝白), 黄昏留暖意
            skyR = when { night -> 0.05f; h == 19 || h == 5 -> 0.20f; warm -> 0.55f; else -> 0.42f },
            skyG = when { night -> 0.08f; h == 19 || h == 5 -> 0.17f; warm -> 0.42f; else -> 0.58f },
            skyB = when { night -> 0.18f; h == 19 || h == 5 -> 0.32f; warm -> 0.45f; else -> 0.78f },
            lanternIntensity = t[3] * lanternDim,
            isNight = night,
            aperture = t[4], iso = t[5] * isoDim
        )
    }

    /** 主街灯笼杆位置 (与 VillageMesh 灯笼杆同坐标), 控制器据此放点光源。 */
    val streetLanterns: List<FloatArray> =
        (-4..4).filter { it != 0 }.map { floatArrayOf(it * 17f, 3.02f, -5.98f) }

    /** 集市摊位灯笼位置 (摊位排 z=±9, 灯笼挂棚角高约 2.3m)。 */
    /** 一条街店面灯笼 (南北两排店前, 与 shopfront 同坐标)。 */
    val shopLanterns: List<FloatArray> =
        (0..3).flatMap { i -> listOf(
            floatArrayOf(-64f + i * 15f, 2.6f, -8.2f),
            floatArrayOf(-56f + i * 15f, 2.6f, 8.2f)) }

    val marketLanterns: List<FloatArray> = listOf(
        floatArrayOf(33f, 2.3f, -7.6f), floatArrayOf(54f, 2.3f, -7.6f),
        floatArrayOf(38f, 2.3f, 7.6f), floatArrayOf(59f, 2.3f, 7.6f)
    )
}
