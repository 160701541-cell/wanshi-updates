package com.wanshi.game.render3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * D5 植被生产工具（2026-12-18）：一花一草一木分层生成，先工具后批量，禁止手搓。
 *
 * 分层：草簇 / 花丛 / 芦苇（风吹层）+ 灌木 / 树木（静态层）。
 * 密度：按地貌分区（路边/河岸/田埂/院落/林地/空地）× 湿度（距河距离）
 *      × 坡度惩罚 × 季节系数，抖动网格 + 种子哈希接受，确定性可复现；
 *      道路/建筑/广场用排除矩形保证不压房不挡路不堵村口。
 * 风吹：草/花/芦苇按相位分 4 桶独立 GLB 层，控制器逐帧平移摆动
 *      （[windOffset]，幅度 ≤4cm 根部滑移不可见、叶尖可见）；树/灌木静态
 *      合并进基础层。DrawCall：静态 +0、风吹层 +≤4，守满配预算 160。
 * 季节：春花盛/夏深绿/秋 ochre 金黄/冬覆雪无花，色只用 palette.json
 *      已登记语义色（leaf/flower/ground/trunk/snow 等），不引入野色。
 * 几何：草叶单三角（材质双面）、花头低段球、树冠层叠球+分叉枝，
 *      单件面数有预算（草簇5面/花16面/芦苇~20面/灌木~150面/树~500面），
 *      全村三角仍守 VillageMesh 120000 门禁。
 * 纯 Kotlin 无 Android 依赖，可 kotlinc 直测；预览脚本
 * tools/pipeline/vegetation_preview.py 按同一散布规格出多样本图。
 */
object VegetationGen {

    enum class Season { SPRING, SUMMER, AUTUMN, WINTER }
    enum class Kind { GRASS, FLOWER, REED, SHRUB, TREE, FERN }
    enum class Species { BROADLEAF, PINE, WILLOW, BAMBOO }
    enum class ZoneKind { ROADSIDE, RIVERBANK, FIELD_EDGE, YARD, FOREST, OPEN }

    /** 地貌分区：中心+半宽半深（米），density 为该区整体密度倍率。 */
    data class Zone(val kind: ZoneKind, val cx: Float, val cz: Float,
                    val halfW: Float, val halfD: Float, val density: Float = 1f)

    /** 排除矩形：道路/建筑/广场/桥面，植被不落入。 */
    data class Exclusion(val cx: Float, val cz: Float, val halfW: Float, val halfD: Float) {
        fun contains(x: Float, z: Float) = abs(x - cx) <= halfW && abs(z - cz) <= halfD
    }

    data class Placement(val kind: Kind, val x: Float, val z: Float, val scale: Float,
                         val phase: Float, val species: Species, val seedKey: Int)

    data class Stats(val grass: Int, val flowers: Int, val reeds: Int, val shrubs: Int,
                     val trees: Int, val staticTriangles: Int, val windTriangles: Int,
                     val ferns: Int = 0) {
        val totalTriangles get() = staticTriangles + windTriangles
    }

    /** 季节色板：全部引用 palette.json 已登记语义色。 */
    class Palette(
        val leafDeep: FloatArray, val leafMid: FloatArray, val leafTop: FloatArray,
        val bushDeep: FloatArray, val bushMid: FloatArray,
        val grassA: FloatArray, val grassB: FloatArray, val reed: FloatArray,
        val trunk: FloatArray, val snow: FloatArray,
        val flowers: List<FloatArray>, val flowerRate: Float, val grassRate: Float
    )

    // 线25：与 VillageMesh 同口径 sRGB 登记 -> linear 顶点色，禁 sRGB 直写
    private fun c(hex: Int): FloatArray = WanshiPalette.linear(hex)
    private fun mix(a: FloatArray, b: FloatArray, t: Float) =
        floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
    private fun shade(a: FloatArray, f: Float) =
        floatArrayOf((a[0] * f).coerceAtMost(1f), (a[1] * f).coerceAtMost(1f), (a[2] * f).coerceAtMost(1f))

    fun paletteFor(season: Season, snowCover: Boolean): Palette {
        val snow = c(0xE9EDF0) // snow
        val base = when (season) {
            Season.SPRING -> Palette(
                c(0x3E6B34), c(0x4E9A3E), c(0x7FAE56),          // leaf.deep/vivid/top
                c(0x35602E), c(0x55853E),                        // leaf.bush.deep/mid
                c(0x8FB84E), c(0x6FA843), c(0x7A9A52),           // field.crop/grass.vivid/ground.grass
                c(0x6E5540), snow,
                listOf(c(0xE87A9A), c(0xE85A4A), c(0xF2C14E)),   // flower.pink/red/yellow
                flowerRate = 1f, grassRate = 1f)
            Season.SUMMER -> Palette(
                c(0x3E6B34), c(0x5E8C46), c(0x7FAE56),          // leaf.deep/mid/top
                c(0x35602E), c(0x55853E),
                c(0x6FA843), c(0x7A9A52), c(0x55853E),
                c(0x6E5540), snow,
                listOf(c(0xE85A4A), c(0xF2C14E), c(0xE87A9A)),
                flowerRate = 0.7f, grassRate = 1f)
            Season.AUTUMN -> Palette(
                c(0x8A6A3A), c(0xC98A4A), c(0xD8B878),          // accent.ochre/goods.orange/accent.gold
                c(0x8A5A3A), c(0xB09A68),                        // cloth.brown/roof.thatch
                c(0xC2B280), c(0x9AB05E), c(0xB09A68),           // field.b/field.a/thatch
                c(0x6E5540), snow,
                listOf(c(0xF2C14E), c(0xE85A4A)),
                flowerRate = 0.35f, grassRate = 0.85f)
            Season.WINTER -> Palette(
                mix(c(0x3E6B34), snow, 0.38f), mix(c(0x5E8C46), snow, 0.42f),
                mix(c(0x7FAE56), snow, 0.5f),
                mix(c(0x35602E), snow, 0.4f), mix(c(0x55853E), snow, 0.42f),
                mix(c(0x7A9A52), snow, 0.55f), mix(c(0x6FA843), snow, 0.6f),
                c(0xB09A68),
                c(0x6E5540), snow,
                emptyList(), flowerRate = 0f, grassRate = 0.45f)
        }
        if (!snowCover || season == Season.WINTER) return base
        // 非冬季节降雪：叶/草覆雪、无花，其余季节色保留
        return Palette(
            mix(base.leafDeep, snow, 0.35f), mix(base.leafMid, snow, 0.4f),
            mix(base.leafTop, snow, 0.48f), mix(base.bushDeep, snow, 0.38f),
            mix(base.bushMid, snow, 0.4f), mix(base.grassA, snow, 0.5f),
            mix(base.grassB, snow, 0.55f), base.reed, base.trunk, snow,
            emptyList(), flowerRate = 0f, grassRate = base.grassRate * 0.6f)
    }

    /** 湿度场：距河越近越湿（0..1），河岸芦苇/柳/竹与花草密度由此驱动。 */
    fun moistureAt(z: Float, riverZ: Float): Float =
        exp(-abs(z - riverZ) / 18f).coerceIn(0f, 1f)

    /**
     * 单点接受概率：分区基底 × 湿度修正 × 坡度惩罚 × 季节系数。
     * slope 为坡度比（高差/水平距），>0.5 陡坡基本不长草木。
     */
    fun densityAt(kind: Kind, zone: ZoneKind, moisture: Float, slope: Float,
                  season: Season): Float {
        val base = when (kind) {
            Kind.GRASS -> when (zone) {
                ZoneKind.RIVERBANK -> 0.85f; ZoneKind.YARD -> 0.7f
                ZoneKind.ROADSIDE -> 0.55f; ZoneKind.FIELD_EDGE -> 0.65f
                ZoneKind.FOREST -> 0.5f; ZoneKind.OPEN -> 0.6f
            }
            Kind.FLOWER -> when (zone) {
                ZoneKind.ROADSIDE -> 0.5f; ZoneKind.YARD -> 0.55f
                ZoneKind.RIVERBANK -> 0.45f; ZoneKind.FIELD_EDGE -> 0.4f
                ZoneKind.OPEN -> 0.35f; ZoneKind.FOREST -> 0.15f
            }
            Kind.REED -> if (zone == ZoneKind.RIVERBANK) 0.9f else 0f
            Kind.SHRUB -> when (zone) {
                ZoneKind.FOREST -> 0.55f; ZoneKind.RIVERBANK -> 0.4f
                ZoneKind.ROADSIDE -> 0.3f; ZoneKind.YARD -> 0.35f
                ZoneKind.OPEN -> 0.3f; ZoneKind.FIELD_EDGE -> 0.2f
            }
            Kind.TREE -> when (zone) {
                ZoneKind.FOREST -> 0.6f; ZoneKind.RIVERBANK -> 0.35f
                ZoneKind.OPEN -> 0.25f; ZoneKind.FIELD_EDGE -> 0.18f
                ZoneKind.YARD -> 0.12f; ZoneKind.ROADSIDE -> 0f
            }
            // 蕨喜阴湿：林下/院角/河岸，路边田埂阳光地基本不长（遮荫因子在 scatter 再修正）
            Kind.FERN -> when (zone) {
                ZoneKind.FOREST -> 0.6f; ZoneKind.RIVERBANK -> 0.45f
                ZoneKind.YARD -> 0.35f; ZoneKind.OPEN -> 0.18f
                ZoneKind.FIELD_EDGE -> 0.1f; ZoneKind.ROADSIDE -> 0.05f
            }
        }
        if (base <= 0f) return 0f
        val moist = when (kind) {
            Kind.REED -> 0.25f + 0.75f * moisture
            Kind.FLOWER, Kind.GRASS, Kind.FERN -> 0.55f + 0.45f * moisture
            else -> 0.7f + 0.3f * moisture
        }
        val slopeFactor = (1f - slope * 1.6f).coerceIn(0.05f, 1f)
        val seasonal = when (kind) {
            Kind.FLOWER -> paletteFor(season, false).flowerRate
            Kind.GRASS -> paletteFor(season, false).grassRate
            Kind.REED -> if (season == Season.WINTER) 0.7f else 1f
            Kind.FERN -> if (season == Season.WINTER) 0.35f else 1f
            else -> 1f
        }
        return (base * moist * slopeFactor * seasonal).coerceIn(0f, 1f)
    }

    private fun hash(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }

    private data class LayerCfg(val kind: Kind, val spacing: Float, val cap: Int,
                                val scaleMin: Float, val scaleMax: Float)
    private val LAYERS = listOf(
        LayerCfg(Kind.TREE, 13f, 56, 0.85f, 1.45f),
        LayerCfg(Kind.SHRUB, 9f, 64, 0.8f, 1.4f),
        LayerCfg(Kind.REED, 2.6f, 180, 0.85f, 1.3f),
        LayerCfg(Kind.FLOWER, 3.6f, 420, 0.85f, 1.25f),
        LayerCfg(Kind.GRASS, 2.4f, 1600, 0.8f, 1.35f),
        LayerCfg(Kind.FERN, 3.2f, 300, 0.8f, 1.4f)
    )

    /**
     * 确定性散布：每层抖动网格遍历各分区，哈希接受率=densityAt×分区倍率×
     * densityScale；排除矩形内不落；树/灌木互斥最小距（树7m/灌木3.5m）；
     * 超 cap 按哈希优先级截断。同一 seed+参数结果恒定。
     */
    fun scatter(seed: Int, zones: List<Zone>, exclusions: List<Exclusion>,
                season: Season, riverZ: Float, densityScale: Float = 1f,
                slopeAt: (Float, Float) -> Float = { _, _ -> 0f },
                ecology: SceneLogic.Ecology = SceneLogic.Ecology()): List<Placement> {
        val out = ArrayList<Placement>()
        val woody = ArrayList<Placement>() // 已落树/灌木，互斥检查
        // 场景逻辑三因子（v14）：树层先落→冠幅遮荫场，后续层按
        // 遮荫+湿度(河+渠)+踩踏(路网)修正密度与草高，见 SceneLogic。
        val canopies = ArrayList<SceneLogic.Canopy>()
        for ((li, cfg) in LAYERS.withIndex()) {
            val candidates = ArrayList<Pair<Float, Placement>>()
            for ((zi, zone) in zones.withIndex()) {
                // 网格钳制：旧含端点网格+抖动使 16-17% 落点飘出分区
                // （含河面树灌）。改分区内等距居中网格：格数按间距取整、
                // 步长均分全宽/全深（薄区一格居中），抖动后钳回分区内，
                // 区外落点恒为 0 且不在任一侧留间距宽的裸带。
                val cellsX = ((zone.halfW * 2) / cfg.spacing).toInt()
                    .coerceAtLeast(1)
                val cellsZ = ((zone.halfD * 2) / cfg.spacing).toInt()
                    .coerceAtLeast(1)
                val stepX = zone.halfW * 2 / cellsX
                val stepZ = zone.halfD * 2 / cellsZ
                for (gx in 0 until cellsX) for (gz in 0 until cellsZ) {
                    val key = li * 1000003 + zi * 10007 + gx * 131 + gz
                    val jx = (hash(seed, key * 3 + 1) - 0.5f) * cfg.spacing * 0.9f
                    val jz = (hash(seed, key * 3 + 2) - 0.5f) * cfg.spacing * 0.9f
                    val x = (zone.cx - zone.halfW + (gx + 0.5f) * stepX + jx)
                        .coerceIn(zone.cx - zone.halfW, zone.cx + zone.halfW)
                    val z = (zone.cz - zone.halfD + (gz + 0.5f) * stepZ + jz)
                        .coerceIn(zone.cz - zone.halfD, zone.cz + zone.halfD)
                    if (exclusions.any { it.contains(x, z) }) continue
                    val moisture = maxOf(moistureAt(z, riverZ),
                        SceneLogic.canalMoistureAt(x, z, ecology) * 0.92f)
                    val shade = SceneLogic.shadeAt(x, z, canopies)
                    val trample = SceneLogic.tramplingAt(x, z, ecology)
                    val ecoFactor = if (ecology.isEmpty && canopies.isEmpty()) 1f
                    else when (cfg.kind) {
                        Kind.GRASS -> SceneLogic.grassFactor(shade, moisture, trample)
                        Kind.FLOWER -> SceneLogic.flowerFactor(shade, trample)
                        Kind.FERN -> SceneLogic.fernFactor(shade, moisture, trample)
                        Kind.SHRUB -> SceneLogic.shrubFactor(
                            SceneLogic.distToBoundary(x, z, ecology), trample)
                        Kind.REED -> if (ecology.canals.isEmpty()) 1f else
                            SceneLogic.reedFactor(
                                SceneLogic.distToCanal(x, z, ecology), moisture)
                        Kind.TREE -> 1f - trample * 0.9f
                    }
                    val p = densityAt(cfg.kind, zone.kind, moisture,
                        slopeAt(x, z), season) * zone.density * densityScale * ecoFactor
                    if (p <= 0f || hash(seed, key * 3 + 3) >= p) continue
                    val species = when {
                        cfg.kind != Kind.TREE -> Species.BROADLEAF
                        zone.kind == ZoneKind.RIVERBANK && moisture > 0.55f ->
                            if (hash(seed, key + 77) < 0.55f) Species.WILLOW else Species.BAMBOO
                        zone.kind == ZoneKind.FOREST && hash(seed, key + 78) < 0.35f ->
                            Species.PINE
                        hash(seed, key + 79) < 0.12f -> Species.BAMBOO
                        else -> Species.BROADLEAF
                    }
                    var scale = cfg.scaleMin +
                        hash(seed, key + 55) * (cfg.scaleMax - cfg.scaleMin)
                    // 草高由三因子决定：路边矮、渠边高、荫下徒长
                    if (cfg.kind == Kind.GRASS && !ecology.isEmpty)
                        scale *= SceneLogic.grassHeightScale(shade, moisture, trample)
                    candidates.add(hash(seed, key + 99) to Placement(
                        cfg.kind, x, z, scale, hash(seed, key + 66) * 6.28318f,
                        species, key))
                }
            }
            candidates.sortBy { it.first }
            var placed = 0
            for ((_, pl) in candidates) {
                if (placed >= cfg.cap) break
                if (pl.kind == Kind.TREE || pl.kind == Kind.SHRUB) {
                    val minD = if (pl.kind == Kind.TREE) 7f else 3.5f
                    if (woody.any { val dx = it.x - pl.x; val dz = it.z - pl.z
                            dx * dx + dz * dz < minD * minD }) continue
                    woody.add(pl)
                    if (pl.kind == Kind.TREE) canopies.add(SceneLogic.Canopy(
                        pl.x, pl.z, SceneLogic.canopyRadius(pl.scale)))
                }
                out.add(pl); placed++
            }
        }
        return out
    }

    /**
     * 图纸绿植位展开：一个图纸点（树/竹/灌木）+ 周边草簇花丛环，
     * 让规划图纸 52 个绿植位在画面里是一丛而不是一根孤杆。
     */
    fun clusterAround(seed: Int, cx: Float, cz: Float, kind: Kind, species: Species,
                      season: Season, scale: Float = 1f): List<Placement> {
        val out = ArrayList<Placement>()
        out.add(Placement(kind, cx, cz, scale, hash(seed, 1) * 6.28318f, species, seed))
        val flowerP = paletteFor(season, false).flowerRate
        for (i in 0 until 8) {
            val a = i * 0.785f + hash(seed, 10 + i) * 0.6f
            val r = 1.1f + hash(seed, 20 + i) * 1.3f
            out.add(Placement(Kind.GRASS, cx + sin(a) * r, cz + cos(a) * r,
                0.85f + hash(seed, 30 + i) * 0.5f, hash(seed, 40 + i) * 6.28318f,
                Species.BROADLEAF, seed * 31 + i))
        }
        for (i in 0 until 3) {
            if (hash(seed, 50 + i) >= flowerP) continue
            val a = hash(seed, 60 + i) * 6.28318f
            val r = 0.9f + hash(seed, 70 + i) * 1.1f
            out.add(Placement(Kind.FLOWER, cx + sin(a) * r, cz + cos(a) * r,
                0.9f + hash(seed, 80 + i) * 0.35f, hash(seed, 90 + i) * 6.28318f,
                Species.BROADLEAF, seed * 37 + i))
        }
        return out
    }

    /** 风吹桶逐帧平移（米）：4 桶相位错开，幅度 ≤4cm。 */
    fun windOffset(bucket: Int, tSec: Float): Pair<Float, Float> {
        val ph = bucket * 1.5708f
        return (0.035f * sin(tSec * 1.7f + ph)) to (0.02f * sin(tSec * 1.3f + ph * 1.34f))
    }

    fun stats(placements: List<Placement>, staticTriangles: Int, windTriangles: Int) = Stats(
        placements.count { it.kind == Kind.GRASS },
        placements.count { it.kind == Kind.FLOWER },
        placements.count { it.kind == Kind.REED },
        placements.count { it.kind == Kind.SHRUB },
        placements.count { it.kind == Kind.TREE },
        staticTriangles, windTriangles,
        placements.count { it.kind == Kind.FERN })

    // ---- 几何发射：静态层（树/灌木）进基础 Mesh，风吹层（草/花/芦苇）分 4 桶 ----

    fun emitStatic(m: VillageMesh.Mesh, placements: List<Placement>, pal: Palette,
                   season: Season = Season.SUMMER, feed: PlantFeed.Feed? = null) {
        for (p in placements) when (p.kind) {
            Kind.TREE -> emitTree(m, p, pal, season, feed)
            Kind.SHRUB -> emitShrub(m, p.x, p.z, p.seedKey, p.scale, pal,
                blossom = feed?.blossom ?: 1f)
            else -> Unit
        }
        // 落叶只在树冠下（v14 逻辑）：冠缘+下风侧落叶盘，秋冬更厚
        val canopies = placements.filter { it.kind == Kind.TREE }.map {
            SceneLogic.Canopy(it.x, it.z, SceneLogic.canopyRadius(it.scale)) }
        val litterCol = when (season) {
            Season.AUTUMN -> c(0xC98A4A); Season.WINTER -> c(0x8A6A3A)
            else -> shade(pal.grassB, 0.72f)
        }
        for (l in SceneLogic.litterUnder(canopies, 20261220)) {
            m.cylinder(l.x, 0.01f, l.z, 0.34f * l.scale, 0.42f * l.scale, 0.035f,
                shade(litterCol, 0.85f + (l.scale - 0.7f) * 0.2f), 6)
        }
    }

    /** 返回非空风吹桶 Mesh 列表（≤4），调用方逐桶 toGlb 独立成层。 */
    fun emitWindLayers(placements: List<Placement>, pal: Palette): List<VillageMesh.Mesh> {
        val buckets = Array(4) { VillageMesh.Mesh() }
        var i = 0
        for (p in placements) {
            if (p.kind == Kind.TREE || p.kind == Kind.SHRUB) continue
            val m = buckets[i % 4]; i++
            when (p.kind) {
                Kind.GRASS -> emitGrassTuft(m, p, pal)
                Kind.FLOWER -> emitFlower(m, p, pal)
                Kind.REED -> emitReed(m, p, pal)
                Kind.FERN -> emitFern(m, p, pal)
                else -> Unit
            }
        }
        return buckets.filter { it.triangles > 0 }
    }

    private fun emitGrassTuft(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        for (i in 0 until 4) {
            val a = p.phase + i * 1.571f
            val h = (0.32f + hash(p.seedKey, i) * 0.24f) * p.scale
            val col = mix(pal.grassA, pal.grassB, hash(p.seedKey, 10 + i))
            m.blade(p.x + sin(a) * 0.09f, p.z + cos(a) * 0.09f, h, 0.055f, a,
                sin(a) * h * 0.22f + h * 0.1f, cos(a) * h * 0.22f, shade(col, 0.9f + hash(p.seedKey, 20 + i) * 0.2f))
        }
    }

    private fun emitFlower(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        for (i in 0 until 3) {
            val a = p.phase + i * 2.094f
            val h = 0.3f * p.scale
            m.blade(p.x + sin(a) * 0.07f, p.z + cos(a) * 0.07f, h, 0.05f, a,
                sin(a) * h * 0.2f, cos(a) * h * 0.2f, pal.grassB)
        }
        val stemH = (0.42f + hash(p.seedKey, 3) * 0.18f) * p.scale
        m.blade(p.x, p.z, stemH, 0.035f, p.phase, stemH * 0.12f, 0f, pal.bushMid)
        if (pal.flowers.isNotEmpty()) {
            val col = pal.flowers[(hash(p.seedKey, 4) * pal.flowers.size).toInt()
                .coerceIn(0, pal.flowers.size - 1)]
            m.sphere(p.x + stemH * 0.12f, stemH + 0.05f, p.z, 0.08f * p.scale, col, 5, 3)
        }
    }

    private fun emitReed(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        for (i in 0 until 4) {
            val a = p.phase + i * 1.57f
            val h = (1.05f + hash(p.seedKey, i) * 0.55f) * p.scale
            m.blade(p.x + sin(a) * 0.12f, p.z + cos(a) * 0.12f, h, 0.06f, a,
                sin(a) * h * 0.16f + h * 0.08f, cos(a) * h * 0.16f,
                shade(pal.reed, 0.9f + hash(p.seedKey, 10 + i) * 0.2f))
        }
        // 香蒲穗：褐色小圆柱立于叶丛中
        m.cylinder(p.x + 0.08f, 0.95f * p.scale, p.z, 0.035f, 0.04f,
            0.3f * p.scale, c(0x8A5A3A), 5) // cloth.brown
    }

    /** 蕨：中心向外放射下垂羽叶（喜阴湿，落点由遮荫因子决定）。 */
    private fun emitFern(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        for (i in 0 until 7) {
            val a = p.phase + i * 0.897f
            val h = (0.34f + hash(p.seedKey, i) * 0.2f) * p.scale
            val col = mix(pal.bushDeep, pal.leafMid, hash(p.seedKey, 10 + i))
            m.blade(p.x, p.z, h, 0.09f * p.scale, a,
                sin(a) * h * 0.85f, cos(a) * h * 0.85f,
                shade(col, 0.88f + hash(p.seedKey, 20 + i) * 0.24f))
        }
    }

    /** 灌木：深/中/顶三层叶团错落（~150 面），春季缀花点。 */
    fun emitShrub(m: VillageMesh.Mesh, cx: Float, cz: Float, seedKey: Int,
                  scale: Float, pal: Palette, blossom: Float = 1f) {
        m.sphere(cx, 0.42f * scale, cz, 0.72f * scale, pal.bushDeep, 5, 4, scaleY = 0.82f)
        for (i in 0 until 3) {
            val a = i * 2.094f + hash(seedKey, i) * 0.8f
            m.sphere(cx + sin(a) * 0.5f * scale, (0.52f + hash(seedKey, 10 + i) * 0.24f) * scale,
                cz + cos(a) * 0.5f * scale, (0.44f + hash(seedKey, 20 + i) * 0.16f) * scale,
                if (i % 2 == 0) pal.bushMid else shade(pal.bushMid, 0.9f), 5, 4, scaleY = 0.85f)
        }
        m.sphere(cx + 0.1f * scale, 0.84f * scale, cz - 0.06f * scale,
            0.48f * scale, pal.leafTop, 5, 4, scaleY = 0.85f)
        if (pal.flowers.isNotEmpty() && pal.flowerRate > 0.6f && blossom > 0.25f) {
            for (i in 0 until 4) {
                val a = hash(seedKey, 30 + i) * 6.28318f
                m.sphere(cx + sin(a) * 0.55f * scale, (0.75f + hash(seedKey, 40 + i) * 0.25f) * scale,
                    cz + cos(a) * 0.55f * scale, 0.07f * scale,
                    pal.flowers[i % pal.flowers.size], 5, 3)
            }
        }
    }

    private fun emitTree(m: VillageMesh.Mesh, p: Placement, pal: Palette,
                         season: Season, feed: PlantFeed.Feed? = null) {
        // 线9接线: TreeGrowth 已落仓零调用，旧同模在此退役（竹除外）。
        // 大树 depthCap=3 枝繁，小树=2 守 120000 面数门禁。
        if (p.species == Species.BAMBOO) emitBamboo(m, p, pal)
        else TreeGrowth.emit(m, p, pal, season,
            depthCap = if (p.scale >= 1.2f) 3 else 2, feed = feed)
        // 根盘草色圆盘：树根不直接插进纯色地面
        m.cylinder(p.x, 0f, p.z, 0.55f * p.scale, 0.68f * p.scale, 0.14f,
            shade(pal.grassB, 0.78f), 7)
    }

    private fun emitBroadleaf(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        val s = p.scale; val seed = p.seedKey
        val h = (2.9f + hash(seed, 1) * 1.6f) * s
        val leanX = (hash(seed, 2) - 0.5f) * 0.35f * s
        val leanZ = (hash(seed, 3) - 0.5f) * 0.35f * s
        m.cylinder(p.x, 0f, p.z, 0.19f * s, 0.33f * s, h * 0.5f, pal.trunk, 7)
        m.cylinderBetween(p.x, h * 0.45f, p.z, p.x + leanX, h * 0.95f, p.z + leanZ,
            0.16f * s, 0.07f * s, shade(pal.trunk, 1.05f), 6)
        val topX = p.x + leanX; val topZ = p.z + leanZ
        for (i in 0 until 5) {
            val a = i * 1.256f + hash(seed, 10 + i) * 0.7f
            val reach = (0.9f + hash(seed, 20 + i) * 0.7f) * s
            val by = h * (0.68f + hash(seed, 30 + i) * 0.16f)
            m.cylinderBetween(topX, by, topZ,
                topX + sin(a) * reach, by + h * 0.32f, topZ + cos(a) * reach,
                0.085f * s, 0.03f * s, shade(pal.trunk, 0.94f), 5)
        }
        // 层叠树冠：深层打底/中层环绕/顶层受光，秋色逐团混 ochre 由色板承担
        val cy = h + 1.0f * s
        m.sphere(topX, cy - 0.4f * s, topZ, 1.4f * s, pal.leafDeep, 7, 5, scaleY = 0.72f)
        for (i in 0 until 4) {
            val a = i * 1.57f + hash(seed, 40 + i) * 0.6f
            val rr = (0.9f + hash(seed, 50 + i) * 0.35f) * s
            m.sphere(topX + sin(a) * rr, cy - 0.05f * s + hash(seed, 60 + i) * 0.3f * s,
                topZ + cos(a) * rr, (0.8f + hash(seed, 70 + i) * 0.3f) * s,
                if (i % 2 == 0) pal.leafMid else shade(pal.leafMid, 0.9f), 7, 5, scaleY = 0.78f)
        }
        m.sphere(topX + 0.3f * s, cy + 0.62f * s, topZ - 0.18f * s,
            0.85f * s, pal.leafTop, 7, 5, scaleY = 0.82f)
        if (pal.flowers.isNotEmpty() && pal.flowerRate >= 1f && hash(seed, 88) < 0.3f) {
            // 春季花树：冠面缀粉花点
            for (i in 0 until 5) {
                val a = hash(seed, 90 + i) * 6.28318f
                m.sphere(topX + sin(a) * 1.15f * s, cy + (hash(seed, 95 + i) - 0.3f) * 0.9f * s,
                    topZ + cos(a) * 1.15f * s, 0.11f * s, c(0xE87A9A), 5, 3)
            }
        }
    }

    private fun emitPine(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        val s = p.scale; val seed = p.seedKey
        val h = (4.2f + hash(seed, 1) * 1.6f) * s
        m.cylinder(p.x, 0f, p.z, 0.13f * s, 0.26f * s, h * 0.55f, pal.trunk, 7)
        // 四层塔形针叶：下宽上窄，冬季色板已覆雪
        for (i in 0 until 4) {
            val t = i / 3f
            val r = (1.55f - t * 0.95f) * s
            val y = h * (0.38f + t * 0.42f)
            m.cone(p.x, y, p.z, r, h * 0.3f,
                if (i % 2 == 0) pal.leafDeep else pal.leafMid, 7)
        }
        m.cone(p.x, h * 0.92f, p.z, 0.42f * s, h * 0.22f, pal.leafTop, 7)
    }

    private fun emitWillow(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        val s = p.scale; val seed = p.seedKey
        val h = (2.6f + hash(seed, 1) * 1.1f) * s
        val leanX = (hash(seed, 2) - 0.5f) * 0.6f * s
        m.cylinderBetween(p.x, 0f, p.z, p.x + leanX, h, p.z,
            0.3f * s, 0.14f * s, pal.trunk, 7)
        val topX = p.x + leanX
        m.sphere(topX, h + 0.55f * s, p.z, 1.35f * s, pal.leafMid, 7, 5, scaleY = 0.62f)
        m.sphere(topX, h + 0.95f * s, p.z, 0.95f * s, pal.leafTop, 7, 5, scaleY = 0.6f)
        // 垂枝：冠缘细枝下垂近水面
        for (i in 0 until 8) {
            val a = i * 0.785f + hash(seed, 10 + i) * 0.4f
            val ex = topX + sin(a) * 1.25f * s; val ez = p.z + cos(a) * 1.25f * s
            m.cylinderBetween(ex, h + 0.5f * s, ez,
                ex + sin(a) * 0.25f * s, h * 0.42f, ez + cos(a) * 0.25f * s,
                0.045f * s, 0.015f * s, shade(pal.leafTop, 0.92f), 4)
        }
    }

    private fun emitBamboo(m: VillageMesh.Mesh, p: Placement, pal: Palette) {
        val s = p.scale; val seed = p.seedKey
        val culm = mix(pal.leafMid, c(0x3E7A5A), 0.45f) // accent.teal 竹青
        for (i in 0 until 7) {
            val a = i * 0.897f + hash(seed, i) * 0.5f
            val r = (0.18f + hash(seed, 10 + i) * 0.4f) * s
            val x = p.x + sin(a) * r; val z = p.z + cos(a) * r
            val h = (3.8f + hash(seed, 20 + i) * 1.9f) * s
            m.cylinderBetween(x, 0f, z, x + sin(a) * 0.3f * s, h, z + cos(a) * 0.3f * s,
                0.05f * s, 0.032f * s, shade(culm, 0.9f + hash(seed, 30 + i) * 0.2f), 5)
        }
        for (i in 0 until 3) {
            val a = i * 2.094f + hash(seed, 40 + i)
            m.sphere(p.x + sin(a) * 0.55f * s, (4.3f + hash(seed, 50 + i) * 0.9f) * s,
                p.z + cos(a) * 0.55f * s, 0.72f * s,
                if (i % 2 == 0) pal.leafMid else pal.leafTop, 6, 4, scaleY = 0.7f)
        }
    }
}
