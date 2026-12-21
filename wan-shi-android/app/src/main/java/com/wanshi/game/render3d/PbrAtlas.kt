package com.wanshi.game.render3d

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * PBR 纹理图集（第一批：替换白模/纯色顶点色）。
 *
 * 为什么不直接套《我的世界》材质包/光影包：Java 版资源包是
 * pack.mcmeta + assets/minecraft/textures/block/ 下的 PNG 的方块贴图，
 * labPBR 再加 _n（法线）/_s（高光）贴图；光影包是 OptiFine/Iris
 * 格式的 GLSL 程序（gbuffers/composite 等），依赖 Minecraft 的
 * 渲染管线与方块 ID。两者都不能直接进 Filament：格式不通，
 * 且原版/多数第三方包的贴图与着色器代码受作者版权保护，
 * 不能整包搬进《万世》再分发（详见 docs/skills/minecraft-pbr-adaptation.md）。
 *
 * 本文件走等价路线：借鉴 labPBR 的通道思想（albedo + normal +
 * roughness/metallic），用原创程序化生成 4x4 图集（256x256，
 * 每格 64px 一种材料），与 materials.json 的 pattern/scale_m/rough
 * 口径对齐；顶点色继续负责色相，图集只提供明暗肌理/法线/粗糙度，
 * 因此现有全部建模调用点不用改色板即可获得纹理。
 * 生成确定性、无外部资产、无许可证风险，纯 Kotlin 可单测。
 */
object PbrAtlas {
    const val GRID = 4
    const val TILE_PX = 64
    const val SIZE = GRID * TILE_PX

    // 图集格（与 materials.json 材料 id 对应）
    const val PLASTER = 0    // plaster_white 白灰泥
    const val BRICK = 1      // brick_blue 青砖
    const val ROOF_TILE = 2  // 青瓦
    const val THATCH = 3     // 茅草
    const val WOOD = 4       // 梁柱木/木板
    const val STONE_SLAB = 5 // stone_slab 青石板
    const val DIRT_ROAD = 6  // 夯土路/土路
    const val GRASS = 7      // 草地
    const val LEAF = 8       // 树冠
    const val RAMMED = 9     // rammed_earth 夯土墙
    const val CLOTH = 10     // 衣料/棚布
    const val WATER = 11     // 河水
    const val SNOW = 12      // 积雪
    const val FIELD = 13     // 田土垄
    const val BARK = 14      // 树干
    const val GENERIC = 15   // 通用颗粒（漆/陶/铁/皮肤等）

    /** 每格纹理在世界中的重复尺寸（米），与 materials.json scale_m 同量级。 */
    private val REPEAT_M = floatArrayOf(
        3.2f, 1.2f, 1.8f, 1.8f, 1.6f, 2.2f, 2.4f, 3.0f,
        1.5f, 2.0f, 0.6f, 4.0f, 3.0f, 3.6f, 1.2f, 2.0f
    )
    /** 每格基础粗糙度（materials.json rough 口径；水面低粗糙出镜面）。 */
    private val ROUGH = floatArrayOf(
        0.92f, 0.88f, 0.80f, 0.95f, 0.75f, 0.85f, 0.95f, 0.95f,
        0.90f, 0.95f, 0.95f, 0.18f, 0.60f, 0.95f, 0.90f, 0.85f
    )
    /** 法线强度：砖/瓦/石强，灰泥/布/水弱。 */
    private val NORMAL_STR = floatArrayOf(
        0.6f, 2.2f, 2.4f, 1.2f, 1.4f, 2.0f, 1.0f, 0.8f,
        1.0f, 1.0f, 0.5f, 0.7f, 0.4f, 1.2f, 1.8f, 0.8f
    )

    fun repeatM(tile: Int): Float = REPEAT_M[tile.coerceIn(0, 15)]

    /**
     * 按顶点色归类材料格。色板是语义色（VillageMesh 色板 +
     * materials.json palette），同族颜色共享肌理；色相仍由顶点色决定，
     * 归类偏差只影响肌理种类，不改颜色。
     */
    fun tileForColor(color: FloatArray): Int {
        // 输入契约（线25）：linear 顶点色（VillageMesh.c 已线性化）。
        // 下方阈值按 sRGB 语义色调校，必须先逆转换，否则 16 登记色
        // 14 色误判材料格（白灰泥->石板、青砖->瓦、雪->石板…）。
        val s = WanshiPalette.srgbOf(color)
        val r = s[0]; val g = s[1]; val b = s[2]
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val lum = (mx + mn) / 2f
        val sat = if (mx <= 0.001f) 0f else (mx - mn) / mx
        // 雪：高亮且偏蓝（白灰泥偏暖 r>b，先于灰泥判定）
        if (mn > 0.72f && b >= r) return SNOW
        if (mn > 0.78f) return PLASTER
        // 水/瓦：蓝占优且有饱和度（青砖是低饱和蓝灰，不能误判成水）
        if (b > r + 0.04f && b >= g - 0.02f) {
            if (lum < 0.42f && sat > 0.18f) return ROOF_TILE
            if (sat > 0.32f) return WATER
        }
        // 绿族：叶（深绿）/草/田（黄绿）
        if (g > r + 0.04f && g > b + 0.02f) {
            val rg = if (g <= 0.001f) 0f else r / g
            return when {
                rg > 0.72f -> FIELD
                rg < 0.58f -> LEAF
                else -> GRASS
            }
        }
        // 朱漆/红布：织纹颗粒
        if (r > g + 0.18f && r > b + 0.18f) return CLOTH
        // 低饱和灰族：青砖（暗）/石板（亮）
        if (sat < 0.22f) return if (lum < 0.50f) BRICK else STONE_SLAB
        // 棕黄族：夯土墙（亮）/田垄（黄绿偏）/木（饱和中暗）/土路（饱和亮）/茅草（低饱和）
        if (lum > 0.60f) return if (g > r * 0.90f) FIELD else RAMMED
        if (sat > 0.40f && lum < 0.40f) return BARK
        if (sat > 0.46f) return when {
            lum < 0.48f -> WOOD
            else -> DIRT_ROAD
        }
        return THATCH
    }

    /** 格内坐标 (u,v in 0..1) -> 图集 UV，留 1px 内缩防相邻格渗色。 */
    fun atlasUv(tile: Int, u: Float, v: Float): Pair<Float, Float> {
        val inset = 1.5f / TILE_PX
        val col = tile % GRID; val row = tile / GRID
        val uu = (col + inset + u.coerceIn(0f, 1f) * (1f - 2f * inset)) / GRID
        val vv = (row + inset + v.coerceIn(0f, 1f) * (1f - 2f * inset)) / GRID
        return uu to vv
    }

    // ---- 确定性可平铺噪声 ----
    private fun hash(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 974634211
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }
    private fun vnoise(x: Float, y: Float, period: Int, seed: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val xf = x - xi; val yf = y - yi
        val sx = xf * xf * (3f - 2f * xf); val sy = yf * yf * (3f - 2f * yf)
        fun h(dx: Int, dy: Int) = hash(
            ((xi + dx) % period + period) % period,
            ((yi + dy) % period + period) % period, seed)
        val a = h(0, 0); val b = h(1, 0); val c = h(0, 1); val d = h(1, 1)
        return a + (b - a) * sx + (c - a) * sy + (a - b - c + d) * sx * sy
    }
    private fun fbm(x: Float, y: Float, seed: Int): Float =
        0.55f * vnoise(x * 4f, y * 4f, 4, seed) +
        0.30f * vnoise(x * 8f, y * 8f, 8, seed + 7) +
        0.15f * vnoise(x * 16f, y * 16f, 16, seed + 13)

    private fun fract(v: Float) = v - floor(v)

    /** 返回 (albedo 明度 0..1, 高度 0..1)。x,y 为格内坐标 0..1。 */
    private fun pattern(tile: Int, x: Float, y: Float): Pair<Float, Float> {
        val n = fbm(x, y, tile * 31 + 3)
        return when (tile) {
            PLASTER -> { // 灰泥: 雨痕竖 streak + 斑驳, 不再是均匀奶白
                val streak = vnoise(x * 36f, y * 3f, 36, 53)
                (0.84f + 0.10f * n + 0.06f * streak) to (n * 0.35f + streak * 0.15f) }
            BRICK -> {
                val row = floor(y * 8f).toInt()
                val fy = fract(y * 8f); val fx = fract(x * 4f + (row % 2) * 0.5f)
                val mortar = fy < 0.14f || fx < 0.07f
                val tone = 0.72f + 0.28f * hash(row, floor(x * 4f + (row % 2) * 0.5f).toInt(), 5)
                if (mortar) 0.52f to 0f else (tone * (0.92f + 0.08f * n)) to 0.85f
            }
            ROOF_TILE -> {
                val cx = fract(x * 10f)
                val arc = sin(cx * 3.14159f)
                val rowLine = if (fract(y * 6f) < 0.10f) 0.72f else 1f
                (0.62f + 0.38f * arc) * rowLine * (0.94f + 0.06f * n) to arc
            }
            THATCH -> {
                val s = vnoise(x * 48f, y * 5f, 48, 11)
                (0.68f + 0.32f * s) to s
            }
            WOOD -> {
                val plank = floor(y * 4f).toInt()
                val seam = fract(y * 4f) < 0.06f
                val grain = 0.5f + 0.5f * sin((y * 90f + n * 9f) * 3.14159f)
                val tone = 0.84f + 0.16f * hash(plank, 0, 9)
                if (seam) 0.50f to 0.1f else (tone * (0.86f + 0.14f * grain)) to (0.4f + 0.3f * grain)
            }
            STONE_SLAB -> {
                val row = floor(y * 3f).toInt()
                val fy = fract(y * 3f); val fx = fract(x * 3f + (row % 2) * 0.5f)
                val seam = fy < 0.07f || fx < 0.05f
                val tone = 0.74f + 0.26f * hash(row, floor(x * 3f).toInt(), 17)
                if (seam) 0.48f to 0f else (tone * (0.90f + 0.10f * n)) to 0.8f
            }
            DIRT_ROAD -> {
                val peb = vnoise(x * 32f, y * 32f, 32, 23)
                val lum = 0.68f + 0.26f * n + if (peb > 0.82f) 0.16f else if (peb < 0.18f) -0.10f else 0f
                lum.coerceAtMost(1f) to n
            }
            GRASS -> {
                val s = vnoise(x * 64f, y * 10f, 64, 29)
                (0.70f + 0.30f * s) to s * 0.7f
            }
            LEAF -> {
                val c = vnoise(x * 12f, y * 12f, 12, 37)
                (0.66f + 0.34f * c) to c
            }
            RAMMED -> {
                val band = 0.5f + 0.5f * sin(y * 7f * 6.28318f)
                val layerLine = if (fract(y * 7f) < 0.08f) 0.78f else 1f // 夯层线
                ((0.78f + 0.14f * band + 0.08f * n) * layerLine) to (0.3f + 0.4f * band)
            }
            CLOTH -> {
                val w = 0.5f + 0.5f * sin(x * 18f * 3.14159f) * sin(y * 18f * 3.14159f)
                (0.92f + 0.08f * w) to w * 0.4f
            }
            WATER -> {
                val w = 0.5f + 0.5f * sin((x * 14f + y * 5f + n * 2.5f) * 6.28318f)
                (0.86f + 0.14f * w) to w
            }
            SNOW -> {
                val sp = hash(floor(x * 128f).toInt(), floor(y * 128f).toInt(), 41)
                (0.95f + if (sp > 0.97f) 0.05f else 0f) to n * 0.3f
            }
            FIELD -> {
                val row = 0.5f + 0.5f * sin(x * 12f * 6.28318f)
                (0.74f + 0.18f * row + 0.08f * n) to row
            }
            BARK -> {
                val f = vnoise(x * 28f, y * 4f, 28, 43)
                val crack = if (f < 0.32f) 0.55f else 1f
                (0.72f + 0.28f * f) * crack to f
            }
            else -> (0.86f + 0.14f * n) to n * 0.5f
        }
    }

    /** 格的轻微色偏（乘在顶点色上，接近白，不改色相）。 */
    private fun tint(tile: Int): FloatArray = when (tile) {
        ROOF_TILE -> floatArrayOf(0.99f, 0.99f, 1.0f)
        WATER, SNOW -> floatArrayOf(0.94f, 0.98f, 1.04f)
        WOOD, BARK, THATCH, DIRT_ROAD -> floatArrayOf(1.04f, 0.99f, 0.92f)
        GRASS, LEAF, FIELD -> floatArrayOf(0.96f, 1.04f, 0.94f)
        else -> floatArrayOf(1f, 1f, 1f)
    }

    private fun heightAt(tile: Int, px: Int, py: Int): Float {
        val x = ((px % TILE_PX) + TILE_PX) % TILE_PX / TILE_PX.toFloat()
        val y = ((py % TILE_PX) + TILE_PX) % TILE_PX / TILE_PX.toFloat()
        return pattern(tile, x, y).second
    }

    // ---- 三张图（懒生成一次，全进程复用字节）----
    val albedoPng: ByteArray by lazy { buildAlbedo() }
    val normalPng: ByteArray by lazy { buildNormal() }
    val metallicRoughnessPng: ByteArray by lazy { buildMetallicRoughness() }

    /** 每格 albedo 明度均值归一（线25）：旧 lum 均值约 0.87，与顶点色
     *  相乘再压暗约 13%（灰黑乘法链一环）；归一后肌理只留相对明暗、
     *  不改整体明度。钳制 [0.35,1.15] 防缝线死黑/高光过曝。 */
    internal fun tileLums(tile: Int): FloatArray {
        val raw = FloatArray(TILE_PX * TILE_PX)
        var sum = 0f
        for (py in 0 until TILE_PX) for (px in 0 until TILE_PX) {
            val v = pattern(tile, px / TILE_PX.toFloat(), py / TILE_PX.toFloat()).first
            raw[py * TILE_PX + px] = v; sum += v
        }
        val mean = (sum / raw.size).coerceAtLeast(0.01f)
        return FloatArray(raw.size) { (raw[it] / mean).coerceIn(0.35f, 1.15f) }
    }

    /** 线性明度乘子 -> baseColorTexture 字节。glTF baseColor 按 sRGB 解码，
     *  旧版直写 lum*255，解码后 0.9->0.787 全图集再压暗约两成（灰黑链一环）；
     *  须先 linearToSrgb 编码，解码才还原乘子。>1 高光钳到 1（图集无 HDR）。 */
    internal fun albedoByte(lum: Float, tint: Float): Int =
        (WanshiPalette.linearToSrgb((lum * tint).coerceIn(0f, 1f)) * 255f)
            .toInt().coerceIn(0, 255)

    private fun buildAlbedo(): ByteArray {
        val rgb = ByteArray(SIZE * SIZE * 3)
        for (tile in 0 until 16) {
            val col = tile % GRID; val row = tile / GRID; val t = tint(tile)
            val lums = tileLums(tile)
            for (py in 0 until TILE_PX) for (px in 0 until TILE_PX) {
                val lum = lums[py * TILE_PX + px]
                val i = ((row * TILE_PX + py) * SIZE + col * TILE_PX + px) * 3
                rgb[i] = albedoByte(lum, t[0]).toByte()
                rgb[i + 1] = albedoByte(lum, t[1]).toByte()
                rgb[i + 2] = albedoByte(lum, t[2]).toByte()
            }
        }
        return encodePng(rgb, SIZE, SIZE)
    }

    private fun buildNormal(): ByteArray {
        val rgb = ByteArray(SIZE * SIZE * 3)
        for (tile in 0 until 16) {
            val col = tile % GRID; val row = tile / GRID; val str = NORMAL_STR[tile]
            for (py in 0 until TILE_PX) for (px in 0 until TILE_PX) {
                val dx = (heightAt(tile, px + 1, py) - heightAt(tile, px - 1, py)) * str
                val dy = (heightAt(tile, px, py + 1) - heightAt(tile, px, py - 1)) * str
                // glTF 法线贴图为 OpenGL 约定（+Y 向上）；PNG 行向下，故 dy 取负
                var nx = -dx; var ny = dy; val nz = 1f
                val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                nx /= len; ny /= len
                val i = ((row * TILE_PX + py) * SIZE + col * TILE_PX + px) * 3
                rgb[i] = ((nx * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                rgb[i + 1] = ((ny * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                rgb[i + 2] = ((nz / len * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
            }
        }
        return encodePng(rgb, SIZE, SIZE)
    }

    private fun buildMetallicRoughness(): ByteArray {
        // glTF: G=roughness, B=metallic（全非金属=0）
        val rgb = ByteArray(SIZE * SIZE * 3)
        for (tile in 0 until 16) {
            val col = tile % GRID; val row = tile / GRID
            for (py in 0 until TILE_PX) for (px in 0 until TILE_PX) {
                val h = pattern(tile, px / TILE_PX.toFloat(), py / TILE_PX.toFloat()).second
                val rough = (ROUGH[tile] + (0.5f - h) * 0.10f).coerceIn(0.05f, 1f)
                val i = ((row * TILE_PX + py) * SIZE + col * TILE_PX + px) * 3
                rgb[i] = 0
                rgb[i + 1] = (rough * 255f).toInt().coerceIn(0, 255).toByte()
                rgb[i + 2] = 0
            }
        }
        return encodePng(rgb, SIZE, SIZE)
    }

    /** 最小 PNG 编码（RGB8, filter=0, zlib deflate），无 Android 依赖。 */
    fun encodePng(rgb: ByteArray, w: Int, h: Int): ByteArray {
        val raw = ByteArrayOutputStream()
        for (y in 0 until h) {
            raw.write(0)
            raw.write(rgb, y * w * 3, w * 3)
        }
        val def = Deflater(Deflater.BEST_COMPRESSION)
        def.setInput(raw.toByteArray()); def.finish()
        val comp = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!def.finished()) {
            val n = def.deflate(buf); if (n > 0) comp.write(buf, 0, n)
        }
        def.end()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
        fun chunk(type: String, data: ByteArray) {
            val len = data.size
            out.write(byteArrayOf((len shr 24).toByte(), (len shr 16).toByte(),
                (len shr 8).toByte(), len.toByte()))
            val typeBytes = type.toByteArray(Charsets.US_ASCII)
            out.write(typeBytes); out.write(data)
            val crc = CRC32(); crc.update(typeBytes); crc.update(data)
            val v = crc.value
            out.write(byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(),
                (v shr 8).toByte(), v.toByte()))
        }
        val ihdr = ByteArray(13)
        ihdr[0] = (w shr 24).toByte(); ihdr[1] = (w shr 16).toByte()
        ihdr[2] = (w shr 8).toByte(); ihdr[3] = w.toByte()
        ihdr[4] = (h shr 24).toByte(); ihdr[5] = (h shr 16).toByte()
        ihdr[6] = (h shr 8).toByte(); ihdr[7] = h.toByte()
        ihdr[8] = 8; ihdr[9] = 2 // 8bit RGB
        chunk("IHDR", ihdr)
        chunk("IDAT", comp.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    /** 细分段数：按重复尺寸切分并封顶，守三角预算。 */
    fun segments(sizeM: Float, tile: Int, cap: Int): Int =
        ceil(abs(sizeM) / repeatM(tile)).toInt().coerceIn(1, cap)
}
