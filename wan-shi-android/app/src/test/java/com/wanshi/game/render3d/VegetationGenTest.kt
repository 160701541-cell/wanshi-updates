package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D5 植被生成器：分层散布/密度场/季节变色/风吹分桶/三角与 DrawCall 预算。 */
class VegetationGenTest {

    @Test
    fun paletteColorsAreLinear() {
        // 线25：植被顶点色须与建筑同为 linear，sRGB 直写会发白且与地面脱节
        val pal = VegetationGen.paletteFor(VegetationGen.Season.SUMMER, false)
        val expect = WanshiPalette.linear(0x5E8C46) // leaf.mid
        for (i in 0..2) assertEquals(expect[i], pal.leafMid[i], 1e-6f)
    }

    private val zones = listOf(
        VegetationGen.Zone(VegetationGen.ZoneKind.FOREST, 0f, -71f, 105f, 14f, density = 1.25f),
        VegetationGen.Zone(VegetationGen.ZoneKind.RIVERBANK, 0f, 43.5f, 105f, 3.0f),
        VegetationGen.Zone(VegetationGen.ZoneKind.ROADSIDE, 0f, -8.8f, 95f, 1.7f),
        VegetationGen.Zone(VegetationGen.ZoneKind.YARD, 0f, 17.5f, 82f, 3.5f)
    )
    private val exclusions = listOf(VegetationGen.Exclusion(0f, 0f, 5.5f, 66f))

    @Test
    fun scatterIsDeterministicAndLayered() {
        val a = VegetationGen.scatter(12345, zones, exclusions,
            VegetationGen.Season.SPRING, riverZ = 54f)
        val b = VegetationGen.scatter(12345, zones, exclusions,
            VegetationGen.Season.SPRING, riverZ = 54f)
        assertEquals(a, b)
        val kinds = a.map { it.kind }.toSet()
        assertTrue("六层须齐全(含蕨): $kinds", kinds.size == 6)
        assertTrue("草簇应为最密层", a.count { it.kind == VegetationGen.Kind.GRASS } >
            a.count { it.kind == VegetationGen.Kind.TREE } * 5)
        // 排除矩形（南北大道）内不得落植被
        assertTrue(a.none { exclusions[0].contains(it.x, it.z) })
        // 芦苇只在河岸带
        assertTrue(a.filter { it.kind == VegetationGen.Kind.REED }
            .all { kotlin.math.abs(it.z - 43.5f) <= 4.5f })
    }

    @Test
    fun scatterNeverLandsOutsideZonesOrInRiver() {
        // 旧版必FAIL：网格含端点+抖动，区外落点16-17%、河面树灌7-8棵。
        for (seed in listOf(1, 42, 2026, 12345)) {
            for (season in VegetationGen.Season.values()) {
                val veg = VegetationGen.scatter(seed, zones, exclusions,
                    season, riverZ = 54f)
                val outside = veg.filter { p ->
                    zones.none { z ->
                        p.x >= z.cx - z.halfW - 0.001f &&
                            p.x <= z.cx + z.halfW + 0.001f &&
                            p.z >= z.cz - z.halfD - 0.001f &&
                            p.z <= z.cz + z.halfD + 0.001f
                    }
                }
                assertTrue("seed=$seed $season 区外落点 ${outside.size} 应为0",
                    outside.isEmpty())
                assertTrue("seed=$seed $season 河面(z47.5..60.5)树灌应为0",
                    veg.none {
                        (it.kind == VegetationGen.Kind.TREE ||
                            it.kind == VegetationGen.Kind.SHRUB) &&
                            it.z in 47.5f..60.5f
                    })
            }
        }
    }

    @Test
    fun densityRespondsToMoistureSlopeAndSeason() {
        val wet = VegetationGen.densityAt(VegetationGen.Kind.REED,
            VegetationGen.ZoneKind.RIVERBANK, moisture = 1f, slope = 0f,
            VegetationGen.Season.SUMMER)
        val dry = VegetationGen.densityAt(VegetationGen.Kind.REED,
            VegetationGen.ZoneKind.RIVERBANK, moisture = 0f, slope = 0f,
            VegetationGen.Season.SUMMER)
        assertTrue("近水芦苇密度应高于远水: $wet vs $dry", wet > dry * 2)
        val flat = VegetationGen.densityAt(VegetationGen.Kind.GRASS,
            VegetationGen.ZoneKind.OPEN, moisture = 0.5f, slope = 0f,
            VegetationGen.Season.SUMMER)
        val steep = VegetationGen.densityAt(VegetationGen.Kind.GRASS,
            VegetationGen.ZoneKind.OPEN, moisture = 0.5f, slope = 0.6f,
            VegetationGen.Season.SUMMER)
        assertTrue("陡坡草密度应显著降低: $flat vs $steep", steep < flat * 0.3f)
        assertEquals(0f, VegetationGen.densityAt(VegetationGen.Kind.FLOWER,
            VegetationGen.ZoneKind.YARD, 0.5f, 0f, VegetationGen.Season.WINTER), 0.001f)
        assertTrue(VegetationGen.moistureAt(54f, 54f) > VegetationGen.moistureAt(20f, 54f))
    }

    @Test
    fun seasonsChangePaletteAndFlowerCounts() {
        val spring = VegetationGen.scatter(777, zones, exclusions,
            VegetationGen.Season.SPRING, riverZ = 54f)
        val winter = VegetationGen.scatter(777, zones, exclusions,
            VegetationGen.Season.WINTER, riverZ = 54f)
        assertTrue(spring.count { it.kind == VegetationGen.Kind.FLOWER } > 0)
        assertEquals(0, winter.count { it.kind == VegetationGen.Kind.FLOWER })
        // 树/灌木位置冬夏一致（只变色不变位）
        assertEquals(
            spring.filter { it.kind == VegetationGen.Kind.TREE }.map { it.x to it.z },
            winter.filter { it.kind == VegetationGen.Kind.TREE }.map { it.x to it.z })
        val autumnPal = VegetationGen.paletteFor(VegetationGen.Season.AUTUMN, false)
        val summerPal = VegetationGen.paletteFor(VegetationGen.Season.SUMMER, false)
        assertTrue("秋叶应偏红黄（R 通道高于夏）",
            autumnPal.leafMid[0] > summerPal.leafMid[0] + 0.2f)
        assertTrue(VegetationGen.paletteFor(VegetationGen.Season.WINTER, true)
            .flowers.isEmpty())
    }

    @Test
    fun windLayersBucketedAndSwayBounded() {
        val veg = VegetationGen.scatter(12345, zones, exclusions,
            VegetationGen.Season.SUMMER, riverZ = 54f)
        val layers = VegetationGen.emitWindLayers(veg,
            VegetationGen.paletteFor(VegetationGen.Season.SUMMER, false))
        assertTrue("风吹层桶数 ${layers.size} 应在 1..4（DrawCall 增量守 160）",
            layers.size in 1..4)
        assertTrue(layers.all { it.triangles > 0 })
        // 摆动幅度有界且相位错开（同刻不同桶位移不同）
        for (t in listOf(0f, 0.9f, 3.7f)) {
            val offsets = (0..3).map { VegetationGen.windOffset(it, t) }
            assertTrue(offsets.all { kotlin.math.abs(it.first) <= 0.036f &&
                kotlin.math.abs(it.second) <= 0.021f })
            assertTrue(offsets.distinct().size > 1)
        }
        assertTrue("风吹应随时间变化",
            VegetationGen.windOffset(0, 0f) != VegetationGen.windOffset(0, 0.9f))
    }

    @Test
    fun villageIntegrationWithinTriangleAndDrawBudget() {
        for (season in VegetationGen.Season.values()) {
            val parts = VillageMesh.buildVillageParts(12345, season,
                season == VegetationGen.Season.WINTER)
            val l = parts.layout
            assertTrue("$season 三角 ${l.triangles} 超 120000 门禁",
                l.triangles in 5000..120000)
            assertTrue("$season 树 ${l.trees}", l.trees >= 20)
            assertTrue("$season 草簇 ${l.vegGrass}", l.vegGrass >= 300)
            assertTrue("$season 灌木 ${l.vegShrubs}", l.vegShrubs >= 20)
            assertTrue("$season 芦苇 ${l.vegReeds}", l.vegReeds >= 30)
            if (season == VegetationGen.Season.SPRING)
                assertTrue("春花 ${l.vegFlowers}", l.vegFlowers >= 80)
            if (season == VegetationGen.Season.WINTER)
                assertEquals(0, l.vegFlowers)
            assertTrue("$season 风吹层 ${parts.vegetationLayers.size} 应 ≤4",
                parts.vegetationLayers.size in 1..4)
            assertTrue(parts.vegetationLayers.all {
                String(it.copyOfRange(0, 4)) == "glTF" })
            // DrawCall 估算：基础1+建筑+风吹层≤4，NPC 满配另计仍守 160
            assertTrue(1 + parts.buildings.size + parts.vegetationLayers.size <= 40)
        }
    }

    @Test
    fun treeGrowthWiringWinterBareAndSeedVaries() {
        // 线9: emitTree 须真走 TreeGrowth——冬季落叶树叶团大减（三角
        // 明显少于夏季），旧层叠球冠满冠必 FAIL；异 seed 拓扑不同
        // 三角数不同，旧恒5枝同模近恒定必 FAIL。
        fun tris(seedKey: Int, season: VegetationGen.Season): Int {
            val m = VillageMesh.Mesh()
            VegetationGen.emitStatic(m, listOf(VegetationGen.Placement(
                VegetationGen.Kind.TREE, 0f, 0f, 1.3f, 0f,
                VegetationGen.Species.BROADLEAF, seedKey)),
                VegetationGen.paletteFor(season, false), season)
            return m.triangles
        }
        val summer = tris(777, VegetationGen.Season.SUMMER)
        val winter = tris(777, VegetationGen.Season.WINTER)
        assertTrue("冬$winter 应 < 夏$summer", winter < summer)
        val others = (1..8).map { tris(it * 131, VegetationGen.Season.SUMMER) }
        assertTrue("异seed三角应多值: $others", others.distinct().size >= 4)
    }

    @Test
    fun clusterExpandsPlanVegetationPoint() {
        val cluster = VegetationGen.clusterAround(42, 10f, 20f,
            VegetationGen.Kind.TREE, VegetationGen.Species.WILLOW,
            VegetationGen.Season.SPRING, scale = 1.1f)
        assertEquals(1, cluster.count { it.kind == VegetationGen.Kind.TREE })
        assertEquals(8, cluster.count { it.kind == VegetationGen.Kind.GRASS })
        assertTrue(cluster.count { it.kind == VegetationGen.Kind.FLOWER } in 1..3)
        val winter = VegetationGen.clusterAround(42, 10f, 20f,
            VegetationGen.Kind.SHRUB, VegetationGen.Species.BROADLEAF,
            VegetationGen.Season.WINTER)
        assertEquals(0, winter.count { it.kind == VegetationGen.Kind.FLOWER })
    }
}
