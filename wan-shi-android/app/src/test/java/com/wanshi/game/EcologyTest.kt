package com.wanshi.game

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class EcologyTest {

    private val seed = WorldGen.worldSeed("沈知远1")

    @Test fun deterministicSameSeedSameWorld() {
        val a = Ecology.plants("山林", seed, 0)
        val b = Ecology.plants("山林", seed, 0)
        assertEquals(a.size, b.size)
        assertEquals(a.map { it.seed to it.height }, b.map { it.seed to it.height })
        val other = Ecology.plants("山林", seed + 99991, 0)
        assertNotEquals(a.map { it.x to it.y }, other.map { it.x to it.y })
    }

    @Test fun vegetationEmergesFromEnvironmentNotPlacement() {
        // 山林林木远多于集市；河道里不长树
        val forest = Ecology.plants("山林", seed, 0)
        val market = Ecology.plants("集市", seed, 0)
        assertTrue("forest=${forest.size} market=${market.size}", forest.size > market.size)
        assertTrue(forest.all { Ecology.waterDist(it.x, it.y) > 0.35f })
        // 柳近水、松偏干冷：物种分布由生态位决定
        val willows = forest.filter { it.def.kind == Ecology.PlantKind.WILLOW }
        val pines = forest.filter { it.def.kind == Ecology.PlantKind.PINE }
        if (willows.isNotEmpty() && pines.isNotEmpty()) {
            assertTrue(willows.map { Ecology.waterDist(it.x, it.y) }.average() <
                pines.map { Ecology.waterDist(it.x, it.y) }.average() + 1.5)
        }
        // 北境苦寒：竹（喜暖湿）绝迹或极少，松占优
        val north = Ecology.plants("北境边塞", seed, 0)
        assertTrue(north.count { it.def.kind == Ecology.PlantKind.BAMBOO } <=
            north.count { it.def.kind == Ecology.PlantKind.PINE })
    }

    @Test fun treesGrowAgeDieAndRegenerate() {
        // 同一株跨年长高；长时段后世代更替（种子集合变化）、有枯立木与幼苗
        val now = Ecology.plants("山林", seed, 0)
        val later = Ecology.plants("山林", seed, 360L * 6)
        val bySeed = later.associateBy { it.seed }
        val grown = now.filter { it.stage == Ecology.Stage.GROWING }
            .mapNotNull { p -> bySeed[p.seed]?.let { p to it } }
        assertTrue(grown.isNotEmpty())
        assertTrue(grown.all { (a, b) -> b.height >= a.height && b.ageYears > a.ageYears })
        val far = Ecology.plants("山林", seed, 360L * 120)
        assertNotEquals(now.map { it.seed }.toSet(), far.map { it.seed }.toSet())
        var sawDead = false; var sawSprout = false
        for (y in 0..60 step 4) {
            val ps = Ecology.plants("山林", seed, 360L * y)
            if (ps.any { it.stage == Ecology.Stage.DEAD }) sawDead = true
            if (ps.any { it.stage == Ecology.Stage.SPROUT }) sawSprout = true
            assertTrue(ps.all { it.ageYears <= it.lifespanYears + 3.01f })
            assertTrue(ps.all { it.height in 0f..3.2f })
        }
        assertTrue("枯立木应出现", sawDead)
        assertTrue("幼苗应出现", sawSprout)
    }

    @Test fun clearingSuppressesForestNearSettlement() {
        val settle = Ecology.settlement("柳溪镇", seed, 0, 60)
        val withClearing = Ecology.plants("柳溪镇", seed, 0, settle.plots)
        val without = Ecology.plants("柳溪镇", seed, 0)
        assertTrue(withClearing.size <= without.size)
        assertTrue(withClearing.none { p ->
            settle.plots.any {
                p.x in (it.x - 0.2f)..(it.x + it.dx + 0.2f) &&
                    p.y in (it.y - 0.2f)..(it.y + it.dy + 0.2f)
            }
        })
    }

    @Test fun animalFoodChainAndMigration() {
        val pops = Ecology.animalPops("山林", seed, 0)
        assertEquals(Ecology.ANIMALS.size, pops.size)
        assertTrue(pops.all { it.count >= 0f && it.count.isFinite() })
        val rabbit = pops.first { it.def.id == "rabbit" }
        val wolf = pops.first { it.def.id == "wolf" }
        assertTrue("猎物应多于捕食者", rabbit.count > wolf.count)
        // 候鸟季节迁徙：在场比例随月份变化
        val spring = Ecology.animalPops("溪边", seed, 30L * 3).first { it.def.id == "crane" }
        val winter = Ecology.animalPops("溪边", seed, 30L * 11).first { it.def.id == "crane" }
        assertTrue("spring=${spring.presentRatio} winter=${winter.presentRatio}",
            spring.presentRatio > winter.presentRatio)
        // 种群跨年有涨落（非恒定刷怪），且不爆炸不全灭
        val counts = (0..20 step 2).map { y ->
            Ecology.animalPops("山林", seed, 360L * y).sumOf { it.count.toDouble() }
        }
        assertTrue(counts.max() > counts.min())
        assertTrue(counts.all { it in 1.0..3000.0 })
        // 确定性
        assertEquals(pops.map { it.count },
            Ecology.animalPops("山林", seed, 0).map { it.count })
    }

    @Test fun animalAgentsHaveAgeAndGrowth() {
        val agents = Ecology.animalAgents("山林", seed, 0)
        assertTrue(agents.isNotEmpty())
        assertTrue(agents.all { it.ageYears in 0f..it.def.lifespanYears })
        assertTrue(agents.all { it.scale in 0.25f..1f })
        // 幼崽体型小于壮年
        val young = agents.filter { it.ageYears < it.def.lifespanYears * 0.15f }
        val adult = agents.filter { it.ageYears > it.def.lifespanYears * 0.4f }
        if (young.isNotEmpty() && adult.isNotEmpty()) {
            assertTrue(young.map { it.scale }.average() < adult.map { it.scale }.average())
        }
        // 水生只在水边
        assertTrue(agents.filter { it.def.trophic == Ecology.Trophic.AQUATIC }
            .all { Ecology.waterDist(it.x, it.y) < 0.55f })
    }

    @Test fun settlementEmergesFromLand() {
        val town = Ecology.settlement("柳溪镇", seed, 0, 60)
        val wild = Ecology.settlement("山林", seed, 0, 25)
        assertTrue(town.plots.isNotEmpty())
        assertTrue("town pop=${town.population} wild=${wild.population}",
            town.population > wild.population)
        assertTrue(town.capacity >= wild.capacity)
        // 首块宅基适宜度最高（从最适宜处立足），且不在河道里
        val suits = town.plots.map { it.suitability }
        assertEquals(suits.max(), suits.first())
        assertTrue(town.plots.all { Ecology.waterDist(it.x, it.y) > 0.9f })
        // 聚落随时间生长：早年人口少于今
        val early = Ecology.settlement("柳溪镇", seed, town.foundedDay + 360L * 5, 60)
        assertTrue(early.population < town.population)
        assertTrue(early.plots.size <= town.plots.size)
        // 确定性 + 不同种子不同布局
        assertEquals(town.plots.map { it.x to it.y },
            Ecology.settlement("柳溪镇", seed, 0, 60).plots.map { it.x to it.y })
        assertNotEquals(town.plots.map { it.x to it.y },
            Ecology.settlement("柳溪镇", seed + 55555, 0, 60).plots.map { it.x to it.y })
    }

    @Test fun summaryAndCommand() {
        val state = GameState()
        state.location = "柳溪镇"
        val text = Ecology.summary(state)
        assertTrue(text.contains("生态"))
        assertTrue(text.contains("人"))
        assertTrue(Ecology.isEcologyCommand("查看生态"))
        assertFalse(Ecology.isEcologyCommand("修炼"))
    }

    @Test fun fieldIsContinuous() {
        var prev = Ecology.fieldAt("柳溪镇", seed, 2f, 2f)
        var x = 2.25f
        while (x < 16f) {
            val cur = Ecology.fieldAt("柳溪镇", seed, x, 2f)
            assertTrue(abs(cur.elevation - prev.elevation) < 0.25f)
            assertTrue(abs(cur.moisture - prev.moisture) < 0.3f)
            prev = cur; x += 0.25f
        }
    }
}
