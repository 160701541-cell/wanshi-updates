package com.wanshi.game.render3d

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 植物分叉生长（施工线13，2026-12-19）：递归分叉骨架 + 年龄生命周期。
 *
 * 旧 emitBroadleaf/Willow/Pine 是固定枝数（阔叶恒5枝）+球/锥冠，
 * 同模感根源：每棵树拓扑全同、无年龄（苗与老树只差 scale）、
 * 冬季落叶树仍满冠。本工具改为：
 *  - 确定性递归分叉：子枝数/分叉角/长度比/半径比按树种参数表，
 *    种子哈希逐枝抖动，同 seed 恒定、异 seed 拓扑不同；
 *  - 生长：树高/干径/分叉深度随树龄逻辑斯蒂增长，苗期只有主干
 *    +1层枝，老树深分叉+枯枝，衰老期叶量衰减；
 *  - 向光与风偏：枝向朝太阳方位偏置、常年风侧倾斜（参数注入）；
 *  - 季节叶量：落叶树种冬季叶团保留率 0.12（只剩枝骨架），
 *    春 0.75/夏 1.0/秋 0.85，常绿松冬 0.9；
 *  - 面数守卫：单树枝段 ≤63、叶团 ≤28，超预算先截深层枝，
 *    估算三角 ≤ 枝63×10 + 叶28×70 ≈ 2590 为上限封顶，常规
 *    成年阔叶约 31 枝 + 18 叶团 ≈ 1570 面，村庄树 cap 56 时
 *    调用方须按 stats 复核 120000 门禁（见 README 预算表，
 *    远景树走 depthCap=2 降档约 600 面）。
 * 纯 Kotlin 无 Android 依赖；几何只用 VillageMesh.Mesh 既有
 * cylinderBetween/sphere/cone，不新增 DrawCall（静态层合并）。
 */
object TreeGrowth {

    enum class LifeStage { SEEDLING, JUVENILE, MATURE, SENESCENT }

    /** 树种分叉参数：角度弧度，长度/半径为子枝相对母枝比。 */
    data class SpeciesParams(
        val maxDepth: Int, val childrenMin: Int, val childrenMax: Int,
        val branchAngle: Float, val lengthRatio: Float, val radiusRatio: Float,
        val upwardBias: Float,      // 枝向向上拉回强度 0..1
        val droop: Float,           // 末端下垂（柳大、松小）
        val matureHeightM: Float, val matureTrunkRM: Float,
        val maturityYears: Float, val lifespanYears: Float,
        val evergreen: Boolean
    )

    fun paramsFor(species: VegetationGen.Species): SpeciesParams = when (species) {
        VegetationGen.Species.BROADLEAF -> SpeciesParams(
            maxDepth = 4, childrenMin = 2, childrenMax = 3,
            branchAngle = 0.62f, lengthRatio = 0.74f, radiusRatio = 0.66f,
            upwardBias = 0.34f, droop = 0.05f,
            matureHeightM = 7.5f, matureTrunkRM = 0.30f,
            maturityYears = 35f, lifespanYears = 160f, evergreen = false)
        VegetationGen.Species.PINE -> SpeciesParams(
            maxDepth = 3, childrenMin = 3, childrenMax = 4,
            branchAngle = 1.05f, lengthRatio = 0.62f, radiusRatio = 0.55f,
            upwardBias = 0.18f, droop = -0.08f, // 松枝上扬
            matureHeightM = 9.5f, matureTrunkRM = 0.26f,
            maturityYears = 45f, lifespanYears = 220f, evergreen = true)
        VegetationGen.Species.WILLOW -> SpeciesParams(
            maxDepth = 4, childrenMin = 2, childrenMax = 3,
            branchAngle = 0.55f, lengthRatio = 0.78f, radiusRatio = 0.62f,
            upwardBias = 0.22f, droop = 0.55f,
            matureHeightM = 6.5f, matureTrunkRM = 0.34f,
            maturityYears = 25f, lifespanYears = 70f, evergreen = false)
        VegetationGen.Species.BAMBOO -> SpeciesParams( // 竹走旧 emitBamboo，此处仅占位
            maxDepth = 1, childrenMin = 1, childrenMax = 1,
            branchAngle = 0.2f, lengthRatio = 0.9f, radiusRatio = 0.9f,
            upwardBias = 0.9f, droop = 0.1f,
            matureHeightM = 6f, matureTrunkRM = 0.05f,
            maturityYears = 3f, lifespanYears = 28f, evergreen = true)
    }

    fun lifeStage(species: VegetationGen.Species, ageYears: Float): LifeStage {
        val p = paramsFor(species)
        return when {
            ageYears < p.maturityYears * 0.08f -> LifeStage.SEEDLING
            ageYears < p.maturityYears * 0.55f -> LifeStage.JUVENILE
            ageYears < p.lifespanYears * 0.78f -> LifeStage.MATURE
            else -> LifeStage.SENESCENT
        }
    }

    /** 生长分数 0..1：逻辑斯蒂，成熟年达 ~0.88，之后缓增。 */
    fun growthFraction(species: VegetationGen.Species, ageYears: Float): Float {
        val p = paramsFor(species)
        val x = (ageYears - p.maturityYears * 0.42f) / (p.maturityYears * 0.22f)
        return (1f / (1f + exp(-x))).coerceIn(0.04f, 1f)
    }

    /** 季节叶量保留率：落叶树冬只剩枝骨架+少量残叶。 */
    fun leafRetention(species: VegetationGen.Species,
                      season: VegetationGen.Season): Float {
        val p = paramsFor(species)
        if (p.evergreen) return if (season == VegetationGen.Season.WINTER) 0.9f else 1f
        return when (season) {
            VegetationGen.Season.SPRING -> 0.75f
            VegetationGen.Season.SUMMER -> 1f
            VegetationGen.Season.AUTUMN -> 0.85f
            VegetationGen.Season.WINTER -> 0.12f
        }
    }

    data class Segment(val x0: Float, val y0: Float, val z0: Float,
                       val x1: Float, val y1: Float, val z1: Float,
                       val r0: Float, val r1: Float, val depth: Int,
                       val dead: Boolean)

    data class Skeleton(val segments: List<Segment>,
                        val leafTips: List<FloatArray>, // x,y,z,半径,受光0..1
                        val heightM: Float, val stage: LifeStage)

    private fun hash(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }

    /**
     * 生成分叉骨架（局部坐标，根在原点）。
     * @param depthCap LOD 降档：远景 2、中景 3、近景 = 树种 maxDepth
     * @param sunAzimuth 太阳方位角（向光偏置），windLean 常年风倾斜量(米/米高)
     */
    fun skeleton(seed: Int, species: VegetationGen.Species, ageYears: Float,
                 scale: Float = 1f, depthCap: Int = 4,
                 sunAzimuth: Float = 0.8f, windLean: Float = 0.03f,
                 season: VegetationGen.Season = VegetationGen.Season.SUMMER,
                 feed: PlantFeed.Feed? = null): Skeleton {
        val p = paramsFor(species)
        val g = growthFraction(species, ageYears)
        val stage = lifeStage(species, ageYears)
        val height = p.matureHeightM * (0.18f + 0.82f * g) * scale
        val trunkR = p.matureTrunkRM * (0.25f + 0.75f * g) * scale
        val depthLimit = minOf(p.maxDepth, depthCap,
            when (stage) {
                LifeStage.SEEDLING -> 1
                LifeStage.JUVENILE -> 2
                else -> p.maxDepth
            })
        // feed 非空时叶量由真实物候 leafFall 定 (常绿忽略), 不再四季粗档双算
        val leafKeep = (if (feed != null) PlantFeed.leafKeep(p.evergreen, feed)
            else leafRetention(species, season)) *
            if (stage == LifeStage.SENESCENT) 0.55f else 1f
        val leafRadiusScale = if (feed != null)
            PlantFeed.leafRadiusScale(p.evergreen, feed) else 1f
        val sunAz = feed?.sunAzimuthRad ?: sunAzimuth
        val lean = feed?.windLean ?: windLean
        val segs = ArrayList<Segment>()
        val tips = ArrayList<FloatArray>()
        var counter = 0

        // 迭代栈递归：方向向量 + 长度 + 半径 + 深度
        data class Node(val x: Float, val y: Float, val z: Float,
                        val dx: Float, val dy: Float, val dz: Float,
                        val len: Float, val r: Float, val depth: Int)
        val leanA = hash(seed, 7) * 6.28318f
        val stack = ArrayDeque<Node>()
        stack.add(Node(0f, 0f, 0f,
            sin(leanA) * 0.06f + sin(sunAz) * lean, 1f,
            cos(leanA) * 0.06f + cos(sunAz) * lean,
            height * 0.42f, trunkR, 0))
        while (stack.isNotEmpty() && segs.size < 63) {
            val n = stack.removeLast()
            val dl = sqrt(n.dx * n.dx + n.dy * n.dy + n.dz * n.dz).coerceAtLeast(0.001f)
            val ux = n.dx / dl; val uy = n.dy / dl; val uz = n.dz / dl
            val ex = n.x + ux * n.len; val ey = n.y + uy * n.len; val ez = n.z + uz * n.len
            val myId = counter++
            val dead = stage == LifeStage.SENESCENT && n.depth >= 2 &&
                hash(seed, 500 + myId) < 0.22f
            segs.add(Segment(n.x, n.y, n.z, ex, ey, ez, n.r,
                n.r * p.radiusRatio, n.depth, dead))
            val terminal = n.depth >= depthLimit || n.r < 0.018f * scale
            if (terminal || dead) {
                if (!dead && hash(seed, 900 + myId) < leafKeep) {
                    val lr = (0.55f + hash(seed, 910 + myId) * 0.5f) * scale *
                        (0.5f + 0.5f * g) * leafRadiusScale
                    val lit = (ey / height.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
                    tips.add(floatArrayOf(ex, ey, ez, lr, lit))
                }
                continue
            }
            // 中层枝也挂叶团（冠不只在梢头）
            if (n.depth >= 2 && hash(seed, 920 + myId) < leafKeep * 0.7f) {
                tips.add(floatArrayOf(ex, ey, ez,
                    (0.45f + hash(seed, 930 + myId) * 0.4f) * scale * leafRadiusScale,
                    (ey / height.coerceAtLeast(0.1f)).coerceIn(0f, 1f)))
            }
            val kids = p.childrenMin + (hash(seed, 100 + myId) *
                (p.childrenMax - p.childrenMin + 1)).toInt()
                    .coerceAtMost(p.childrenMax - p.childrenMin)
            for (i in 0 until kids) {
                val az = hash(seed, 200 + myId * 7 + i) * 6.28318f +
                    i * (6.28318f / kids)
                val ang = p.branchAngle * (0.65f + hash(seed, 300 + myId * 7 + i) * 0.7f)
                // 子枝方向：母向旋转 ang（方位 az）→ 向上拉回 → 垂枝下压 → 向光
                var cx = ux * cos(ang) + sin(az) * sin(ang)
                var cy = uy * cos(ang) + cos(az) * 0.0f + sin(ang) * 0.35f
                var cz = uz * cos(ang) + cos(az) * sin(ang)
                cy += p.upwardBias * (1f - n.depth.toFloat() / (depthLimit + 1))
                if (n.depth >= depthLimit - 1) cy -= p.droop
                cx += sin(sunAz) * 0.08f; cz += cos(sunAz) * 0.08f
                val cl = sqrt(cx * cx + cy * cy + cz * cz).coerceAtLeast(0.001f)
                stack.add(Node(ex, ey, ez, cx / cl, cy / cl, cz / cl,
                    n.len * p.lengthRatio * (0.8f + hash(seed, 400 + myId * 7 + i) * 0.45f),
                    n.r * p.radiusRatio, n.depth + 1))
            }
        }
        return Skeleton(segs, tips.take(28), height, stage)
    }

    /** 由 seedKey 派生树龄：村庄混龄（苗/幼/成/老并存），非全同龄。 */
    fun ageForSeed(seedKey: Int, species: VegetationGen.Species): Float {
        val p = paramsFor(species)
        val t = hash(seedKey, 4242)
        // 偏态分布：多数成年、少数苗与老树
        return (2f + t * t * p.lifespanYears * 0.92f)
    }

    /**
     * 发射一棵分叉树进静态层。叶团色按受光在 leafDeep→leafTop 间
     * 分档（顶受光、底深绿），枯枝灰褐。返回估算三角数供预算核。
     */
    fun emit(m: VillageMesh.Mesh, p: VegetationGen.Placement,
             pal: VegetationGen.Palette, season: VegetationGen.Season,
             ageYears: Float = ageForSeed(p.seedKey, p.species),
             depthCap: Int = 3, feed: PlantFeed.Feed? = null): Int {
        // 伪年龄 + 绝对天推进: 同一棵树随游戏年真长大/衰老
        val sk = skeleton(p.seedKey, p.species,
            ageYears + (feed?.ageOffsetYears ?: 0f), p.scale,
            depthCap, season = season, feed = feed)
        var tris = 0
        val deadCol = floatArrayOf(0.42f, 0.38f, 0.34f)
        for (s in sk.segments) {
            val seg = if (s.depth == 0) 7 else 5
            m.cylinderBetween(p.x + s.x0, s.y0, p.z + s.z0,
                p.x + s.x1, s.y1, p.z + s.z1,
                s.r0, s.r1.coerceAtLeast(0.012f),
                if (s.dead) deadCol else pal.trunk, seg)
            tris += seg * 2
        }
        for (t in sk.leafTips) {
            val baseCol = when {
                t[4] > 0.78f -> pal.leafTop
                t[4] > 0.5f -> pal.leafMid
                else -> pal.leafDeep
            }
            // leafStage/雨压暗只调明度, 色相仍归季节色板 (禁野色)
            val sh = if (feed != null) PlantFeed.leafShade(feed) else 1f
            val col = floatArrayOf((baseCol[0] * sh).coerceAtMost(1f),
                (baseCol[1] * sh).coerceAtMost(1f),
                (baseCol[2] * sh).coerceAtMost(1f))
            if (p.species == VegetationGen.Species.PINE) {
                m.cone(p.x + t[0], t[1] - t[3] * 0.4f, p.z + t[2],
                    t[3] * 1.15f, t[3] * 1.1f, col, 6)
                tris += 6 * 3
            } else {
                m.sphere(p.x + t[0], t[1], p.z + t[2], t[3], col, 6, 4,
                    scaleY = if (p.species == VegetationGen.Species.WILLOW) 1.25f else 0.82f)
                tris += 6 * 4 * 2
            }
        }
        return tris
    }
}
