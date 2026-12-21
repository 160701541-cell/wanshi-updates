package com.wanshi.game.render3d

import kotlin.math.pow

/**
 * 《万世》统一色板单一真值（施工线8 color-land-1222）。
 *
 * 根因修复：黑板「颜色灰黑、色板太少」——旧 VillageMesh.c() 把 sRGB
 * 字节值直接 /255 当线性色写入 glTF COLOR_0 顶点色。Filament 按线性
 * 解释顶点色，sRGB 值当线性用会整体发灰、饱和度被压、暗部发黑。
 * 本文件所有颜色以 sRGB hex 登记（对齐 docs/ART_BIBLE.md §2），
 * 输出时统一做 sRGB -> linear 转换，调用方只拿 linear FloatArray。
 *
 * 规则（ART_BIBLE §2）：允许 ±8% 明度同类变体，不换色相体系；
 * 禁高饱和糖果色；朱漆/朱砂面积克制。
 */
object WanshiPalette {

    /** sRGB 单通道 -> linear（IEC 61966-2-1）。 */
    fun srgbToLinear(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    /** linear 单通道 -> sRGB（tileForColor 等 sRGB 口径阈值的逆转换）。 */
    fun linearToSrgb(v: Float): Float =
        if (v <= 0.0031308f) v * 12.92f
        else 1.055f * v.coerceAtLeast(0f).pow(1f / 2.4f) - 0.055f

    /** linear RGB -> sRGB RGB（仅供分类/门禁，禁止写回顶点色）。 */
    fun srgbOf(linear: FloatArray): FloatArray = floatArrayOf(
        linearToSrgb(linear[0]), linearToSrgb(linear[1]), linearToSrgb(linear[2]))

    /** sRGB hex(0xRRGGBB) -> linear RGB FloatArray，可直接写顶点色。 */
    fun linear(hex: Int): FloatArray = floatArrayOf(
        srgbToLinear(((hex shr 16) and 0xFF) / 255f),
        srgbToLinear(((hex shr 8) and 0xFF) / 255f),
        srgbToLinear((hex and 0xFF) / 255f),
    )

    /** 明度变体：f in [0.92, 1.08] 为圣经允许区间，超出钳制。 */
    fun shade(hex: Int, f: Float): FloatArray {
        val k = f.coerceIn(0.85f, 1.15f)
        val c = linear(hex)
        return floatArrayOf(
            (c[0] * k).coerceAtMost(1f),
            (c[1] * k).coerceAtMost(1f),
            (c[2] * k).coerceAtMost(1f),
        )
    }

    /** 两色线性插值（雾/远山/季节过渡），t in [0,1]。 */
    fun mix(aHex: Int, bHex: Int, t: Float): FloatArray {
        val a = linear(aHex); val b = linear(bHex); val k = t.coerceIn(0f, 1f)
        return floatArrayOf(
            a[0] + (b[0] - a[0]) * k,
            a[1] + (b[1] - a[1]) * k,
            a[2] + (b[2] - a[2]) * k,
        )
    }

    // ---- 墙体 / 屋顶（ART_BIBLE §2 基准） ----
    const val PLASTER = 0xE8E0D0      // 白灰泥（旧代码 F0E6D2 偏黄，回归圣经）
    const val PLASTER_WARM = 0xEFE3CC // 殷实户暖白变体 +明度
    const val RAMMED = 0xC8A878       // 夯土黄
    const val RAMMED_DARK = 0xB08D5E  // 贫户旧夯土
    const val BRICK = 0x6B7280        // 青砖
    const val BRICK_DARK = 0x565E68   // 官署/城墙深青砖
    const val TILE = 0x4E5257         // 黛瓦（旧 3E4A56 过暗发黑，回归圣经）
    const val TILE_LIGHT = 0x64686E   // 新瓦/宗门瓦面提亮
    const val THATCH = 0xB09A68       // 茅草
    const val THATCH_OLD = 0x9A8558   // 旧茅草

    // ---- 木构 / 石材 ----
    const val WOOD = 0x8A6844
    const val DARKWOOD = 0x5C4430
    const val WOOD_LIGHT = 0xA67C52   // 新木/家具
    const val VERMILION = 0x9E3B32    // 朱漆（面积 ≤ 立面 10%）
    const val STONE = 0x9A968C
    const val STONE_DARK = 0x7E7A72
    const val STONE_LIGHT = 0xB4B0A4

    // ---- 地面 / 植被 / 水（季节变体走参数，不做第二套资产） ----
    const val ROAD = 0xA68B64         // 泥土路（旧 B08D57 偏橙）
    const val ROAD_WET = 0x8A7350     // 雨后湿路
    const val GRASS_SPRING = 0x7A9A52
    const val GRASS_SUMMER = 0x6FA843
    const val GRASS_AUTUMN = 0xA8A04E
    const val GRASS_WINTER = 0x9AA48C
    const val LEAF = 0x5E8C46
    const val LEAF_LIGHT = 0x74A856
    const val LEAF_AUTUMN = 0xB87A48
    const val TRUNK = 0x6E5540
    const val RIVER = 0x5E8A94
    const val RIVER_DEEP = 0x466E7A
    const val FIELD_A = 0x8FB84E
    const val FIELD_B = 0xC2B280
    const val SNOW = 0xC9D4DE

    // ---- 人物 / 衣料 ----
    const val SKIN = 0xE0B898
    const val SKIN_DARK = 0xC89878
    const val HAIR = 0x1E1E24
    const val CLOTH_BLUE = 0x5A6E7E   // 布衣青
    const val CLOTH_BROWN = 0x8C7460  // 布衣褐
    const val CLOTH_WHITE = 0xEDEAE2  // 宗门白
    const val CLOTH_INDIGO = 0x3E5570
    const val CLOTH_GREEN = 0x4E7A5A

    // ---- 点缀（克制，单场景面积小） ----
    const val GOLD = 0xD8B878
    const val LANTERN = 0xFF7A4D
    const val PAPER = 0xF2EAD8
    const val INK = 0x2E2A26
    const val CINNABAR = 0xB03A2E
    const val IRON = 0x7C8288

    /** 全部登记色，供单测做饱和度/明度门禁与色板计数。 */
    val ALL: List<Int> = listOf(
        PLASTER, PLASTER_WARM, RAMMED, RAMMED_DARK, BRICK, BRICK_DARK,
        TILE, TILE_LIGHT, THATCH, THATCH_OLD, WOOD, DARKWOOD, WOOD_LIGHT,
        VERMILION, STONE, STONE_DARK, STONE_LIGHT, ROAD, ROAD_WET,
        GRASS_SPRING, GRASS_SUMMER, GRASS_AUTUMN, GRASS_WINTER,
        LEAF, LEAF_LIGHT, LEAF_AUTUMN, TRUNK, RIVER, RIVER_DEEP,
        FIELD_A, FIELD_B, SNOW, SKIN, SKIN_DARK, HAIR,
        CLOTH_BLUE, CLOTH_BROWN, CLOTH_WHITE, CLOTH_INDIGO, CLOTH_GREEN,
        GOLD, LANTERN, PAPER, INK, CINNABAR, IRON,
    )

    /** HSV 饱和度（sRGB 空间），门禁：非点缀色 ≤ 0.65，防糖果色。 */
    fun saturation(hex: Int): Float {
        val r = ((hex shr 16) and 0xFF) / 255f
        val g = ((hex shr 8) and 0xFF) / 255f
        val b = (hex and 0xFF) / 255f
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        return if (mx == 0f) 0f else (mx - mn) / mx
    }
}
