package com.wanshi.game.render3d

/**
 * 昼夜光照参数 (2026-12-18 真机夜幕截图自检修复)。
 *
 * 旧版夜里太阳只剩 12% 且太阳/环境光全是近垂直向下打:
 * 地面勉强发灰, 人物/建筑/树等竖直面几乎吃不到光, 全成黑剪影,
 * 灯笼只是红球不发光。修法: 夜幕给环境光底限 + 冷色月光斜打
 * (竖直面受光) + 街市灯笼暖色点光源, 人物建筑不再全黑。
 * 纯逻辑无 Android 依赖, 可单测守底限。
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
        /** 相机曝光: 夜里开大光圈提 ISO, 灯笼暖光才压得过月夜底光。 */
        val aperture: Float, val iso: Float
    )

    fun params(hour: Int): Params {
        val h = ((hour % 24) + 24) % 24
        val dayF = when (h) {
            in 7..16 -> 1f; 6, 17 -> 0.65f; 5, 18 -> 0.35f; else -> 0.12f
        }
        val warm = h in 5..7 || h in 17..19
        val night = h !in 6..18
        val dusk = h == 5 || h == 18 || h == 19
        return Params(
            // 夜里太阳熄火交给月光, 不留一盏假太阳
            sunIntensity = if (night) 0f else 56000f * dayF,
            sunR = 1f, sunG = if (warm) 0.72f else 0.95f, sunB = if (warm) 0.5f else 0.88f,
            // 月光: 冷蓝斜打, 强度足够让竖直面/人物轮廓分明
            moonIntensity = when { night -> 14000f; dusk -> 6000f; else -> 0f },
            // 环境光底限: 夜里不低于 30000, 且色温偏冷蓝 (月夜天光)
            ambientIntensity = when {
                night -> 32000f; dusk -> 30000f; else -> 24000f + 20000f * dayF
            },
            ambR = if (night) 0.55f else 0.75f,
            ambG = if (night) 0.65f else 0.82f,
            ambB = if (night) 0.95f else 0.95f,
            // 夜空深蓝不死黑, 与远山雾色衔接
            skyR = if (night) 0.16f else 0.35f + 0.3f * dayF + if (warm) 0.18f else 0f,
            skyG = if (night) 0.22f else 0.42f + 0.32f * dayF,
            skyB = if (night) 0.42f else 0.62f + 0.24f * dayF - if (warm) 0.15f else 0f,
            // 灯笼夜里点亮 (黄昏半亮), 白天熄
            lanternIntensity = when { night -> 220000f; dusk || h == 17 -> 110000f; else -> 0f },
            isNight = night,
            aperture = if (night) 5.6f else 16f,
            iso = if (night) 320f else 100f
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
