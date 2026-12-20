package com.wanshi.game

import com.wanshi.game.ui.IconGlyphs
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SceneDynamicsCrowdTest {

    @Test fun lightContinuousNoJump() {
        var prev = SceneDynamics.lightAt(0f)
        var h = 0.25f
        while (h < 24f) {
            val cur = SceneDynamics.lightAt(h)
            assertTrue("alpha jump at $h", abs(cur.tintAlpha - prev.tintAlpha) < 0.12f)
            assertTrue(abs(cur.lantern - prev.lantern) < 0.35f)
            prev = cur; h += 0.25f
        }
    }

    @Test fun nightLanternsAndStarsDaySun() {
        val night = SceneDynamics.lightAt(23f)
        val noon = SceneDynamics.lightAt(12.5f)
        val dusk = SceneDynamics.lightAt(17.8f)
        assertTrue(night.lantern > 0.8f && night.stars > 0.8f)
        assertTrue(noon.sunGlow > 0.9f && noon.lantern < 0.1f)
        assertTrue(dusk.sunWarmth > noon.sunWarmth)
        assertTrue(SceneDynamics.lightAt(7f).sunX < SceneDynamics.lightAt(17f).sunX)
    }

    @Test fun fractionalHourAdvancesAndWraps() {
        val a = SceneDynamics.fractionalHour(23, 50, 0f)
        val b = SceneDynamics.fractionalHour(23, 50, 10f)
        assertTrue(a > 23.8f && b < 2f)
        assertTrue(SceneDynamics.fractionalHour(9, 0, 30f) > 9f)
    }

    @Test fun weatherParticles() {
        assertEquals(SceneDynamics.ParticleKind.RAIN,
            SceneDynamics.particleSpec(Weather.Kind.RAIN, Seasons.Season.SUMMER, 12f).kind)
        assertEquals(SceneDynamics.ParticleKind.SNOW,
            SceneDynamics.particleSpec(Weather.Kind.SNOW, Seasons.Season.WINTER, 12f).kind)
        assertEquals(SceneDynamics.ParticleKind.FOG,
            SceneDynamics.particleSpec(Weather.Kind.FOG, Seasons.Season.AUTUMN, 12f).kind)
        assertEquals(SceneDynamics.ParticleKind.PETAL,
            SceneDynamics.particleSpec(Weather.Kind.SUNNY, Seasons.Season.SPRING, 12f).kind)
        assertEquals(SceneDynamics.ParticleKind.FIREFLY,
            SceneDynamics.particleSpec(Weather.Kind.SUNNY, Seasons.Season.SUMMER, 21f).kind)
        val (x1, y1) = SceneDynamics.particlePos(7, 3f, 1.6f)
        val (x2, y2) = SceneDynamics.particlePos(7, 3f, 1.6f)
        assertEquals(x1, x2, 0f); assertEquals(y1, y2, 0f)
        assertTrue(x1 in 0f..1f && y1 in 0f..1f)
    }

    @Test fun gradeGlowMonotonicAndPrismatic() {
        var prev = -1f
        for (g in 0..7) {
            val peak = (0..20).maxOf { SceneDynamics.glowPulse(g, it * 0.17f) }
            assertTrue("grade $g peak $peak <= $prev", peak > prev || g == 0)
            prev = peak
        }
        assertEquals(0f, SceneDynamics.glowPulse(0, 1f), 0f)
        assertNotEquals(SceneDynamics.glowColorAt(6, 0f), SceneDynamics.glowColorAt(6, 2f))
    }

    @Test fun crowdCountByProsperityAndTier() {
        val city = Crowd.prosperity("临江府", 10, false)
        val mountain = Crowd.prosperity("山林", 10, false)
        val night = Crowd.prosperity("临江府", 2, false)
        assertTrue(city > mountain && city > night)
        assertTrue(Crowd.countFor(city, 3) > Crowd.countFor(mountain, 3))
        assertEquals(0, Crowd.countFor(city, 0))
        assertTrue(Crowd.countFor(100, 1) <= 14 && Crowd.countFor(100, 3) <= 42)
    }

    @Test fun crowdDeterministicLifecycleVisible() {
        val state = GameState(location = "临江府", hour = 10)
        val a = Crowd.agents(state, 3)
        val b = Crowd.agents(state, 3)
        assertEquals(a.map { it.seed to it.name }, b.map { it.seed to it.name })
        assertTrue("crowd size ${a.size}", a.size >= 20)
        assertTrue(a.any { it.stage == Crowd.LifeStage.OLD })
        assertTrue(a.any { it.stage == Crowd.LifeStage.CHILD })
        assertTrue(a.any { it.action == Crowd.CrowdAction.WALK })
        assertTrue(a.any { it.action == Crowd.CrowdAction.LABOR })
        assertTrue(a.distinctBy { it.role }.size >= 4)
    }

    @Test fun crowdMovementAndPose() {
        val state = GameState(location = "集市", hour = 10)
        val walker = Crowd.agents(state, 3).first { it.action == Crowd.CrowdAction.WALK }
        val p0 = Crowd.posAt(walker, 0f)
        val p1 = Crowd.posAt(walker, 5f)
        assertTrue(abs(p0.x - p1.x) > 0.01f || p0.facing != p1.facing)
        assertTrue(p0.x in 0f..1f && p0.y in 0.5f..1f)
        val poseA = Crowd.pose(walker, 0.2f)
        val poseB = Crowd.pose(walker, 0.45f)
        assertTrue(abs(poseA.legSwingL - poseB.legSwingL) > 0.1f)
        val labor = walker.copy(action = Crowd.CrowdAction.LABOR)
        assertTrue(Crowd.pose(labor, 0.3f).torsoLean > Crowd.pose(walker, 0.3f).torsoLean)
    }

    @Test fun crowdFindableRegistry() {
        val state = GameState(location = "青河县", hour = 10)
        val all = Crowd.registry(state, 3)
        assertTrue(all.isNotEmpty())
        val old = Crowd.find(state, "老年", 3)
        assertTrue(old.isNotEmpty() && old.all { it.stage == Crowd.LifeStage.OLD })
        val byName = Crowd.find(state, all.first().name, 3)
        assertTrue(byName.any { it.seed == all.first().seed })
    }

    @Test fun dayEventsCoverLifecycle() {
        val events = (1L..120L).map { Crowd.dayEvent("柳溪镇", it) }.toSet()
        assertTrue(events.contains(Crowd.DayEvent.WEDDING))
        assertTrue(events.contains(Crowd.DayEvent.FUNERAL))
        assertTrue(events.contains(Crowd.DayEvent.BIRTH))
    }

    @Test fun playerPerformanceClassifyAndMove() {
        assertEquals(PlayerPerformance.Kind.TRAVEL, PlayerPerformance.classify("去集市"))
        assertEquals(PlayerPerformance.Kind.TALK, PlayerPerformance.classify("询问周掌柜：近况"))
        assertEquals(PlayerPerformance.Kind.COMBAT, PlayerPerformance.classify("迎战"))
        // actions-wire: 新姿态 9-16 文本生产者 (采药不再落劳作5)
        assertEquals(PlayerPerformance.Kind.GATHER, PlayerPerformance.classify("采药"))
        assertEquals(PlayerPerformance.Kind.CHOP, PlayerPerformance.classify("砍柴"))
        assertEquals(PlayerPerformance.Kind.CHOP, PlayerPerformance.classify("挖矿"))
        assertEquals(PlayerPerformance.Kind.CAST, PlayerPerformance.classify("火球术"))
        assertEquals(PlayerPerformance.Kind.BLOCK, PlayerPerformance.classify("格挡"))
        assertEquals(PlayerPerformance.Kind.DODGE, PlayerPerformance.classify("侧闪"))
        assertEquals(PlayerPerformance.Kind.BOW, PlayerPerformance.classify("作揖"))
        assertEquals(PlayerPerformance.Kind.EAT, PlayerPerformance.classify("吃饭"))
        assertEquals(PlayerPerformance.Kind.READ, PlayerPerformance.classify("读书"))
        assertEquals(PlayerPerformance.Kind.EAT, PlayerPerformance.classify("去吃饭"))
        assertEquals(PlayerPerformance.Kind.REST, PlayerPerformance.classify("休息"))
        assertEquals(PlayerPerformance.Kind.CULTIVATE, PlayerPerformance.classify("修炼"))
        val perf = PlayerPerformance.plan("询问周掌柜：近况", 0.2f, 0.86f, 42)
        val start = PlayerPerformance.frameAt(perf, 0f)
        val mid = PlayerPerformance.frameAt(perf, perf.durationSec / 2)
        val end = PlayerPerformance.frameAt(perf, perf.durationSec + 1f)
        assertTrue(start.moving && mid.x > start.x)
        assertFalse(end.moving)
        assertEquals(Crowd.CrowdAction.TALK, end.action)
        assertEquals(perf.toX, end.x, 0.001f)
    }

    @Test fun iconGlyphCoversAllCategories() {
        val categories = ItemCatalog.categories
        assertTrue("categories=${categories.size}", categories.size >= 50)
        for (cat in categories) {
            assertTrue(cat, IconGlyphs.glyphFor(cat).isNotBlank())
        }
        assertEquals("pill", IconGlyphs.glyphFor("丹药"))
        assertEquals("sword", IconGlyphs.glyphFor("兵器"))
        assertEquals("crystal", IconGlyphs.glyphFor("灵石"))
    }
}

class WorldGenTest {
    @org.junit.Test fun sameSeedSameWorldDifferentSeedDifferent() {
        val a = WorldGen.buildings("柳溪镇", 12345, 62, 6)
        val b = WorldGen.buildings("柳溪镇", 12345, 62, 6)
        val c = WorldGen.buildings("柳溪镇", 99999, 62, 6)
        org.junit.Assert.assertEquals(a, b)
        org.junit.Assert.assertNotEquals(a.map { it.wallMaterial to it.floors },
            c.map { it.wallMaterial to it.floors })
        org.junit.Assert.assertEquals(WorldGen.genes(7, Crowd.LifeStage.ADULT),
            WorldGen.genes(7, Crowd.LifeStage.ADULT))
        org.junit.Assert.assertNotEquals(WorldGen.genes(7, Crowd.LifeStage.ADULT),
            WorldGen.genes(8, Crowd.LifeStage.ADULT))
        org.junit.Assert.assertEquals(WorldGen.trees("山林", 5, 5), WorldGen.trees("山林", 5, 5))
        org.junit.Assert.assertNotEquals(WorldGen.ridge(1, 0), WorldGen.ridge(2, 0))
    }

    @org.junit.Test fun prosperityDrivesWealthAndFloors() {
        val rich = WorldGen.buildings("临江府", 777, 95, 7)
        val poor = WorldGen.buildings("山村", 777, 20, 7)
        org.junit.Assert.assertTrue(rich.map { it.wealth }.average() >
            poor.map { it.wealth }.average())
        org.junit.Assert.assertTrue(rich.maxOf { it.floors } >= poor.maxOf { it.floors })
        org.junit.Assert.assertTrue(WorldGen.veins("山林", 42).isNotEmpty())
    }
}

class NamedNpcInSceneTest {
    @org.junit.Test fun namedNpcsWalkInSceneNotPaperRow() {
        // 作息气泡落地后命名NPC按时辰×职业行动(Crowd.routineOf)，
        // 不再全员 WALK/TALK：开局7时周掌柜摆摊(LABOR)、许秀才读书
        // (TALK)、青衣修士打坐或赶路。旧断言与作息表冲突是期望过期
        // (CI#131)，不是NPC变纸片人——改按作息口径验真行动。
        val state = GameState()
        org.junit.Assert.assertEquals(7, state.hour)
        val named = Crowd.namedAgents(state)
        org.junit.Assert.assertTrue("同地点命名NPC应进场景", named.isNotEmpty())
        org.junit.Assert.assertTrue(named.all { it.eventTag == "命名" })
        org.junit.Assert.assertTrue("作息标签应非空(气泡同源)",
            named.all { it.routine.isNotEmpty() })
        val byName = named.associateBy { it.name }
        org.junit.Assert.assertEquals("7时商贩应摆摊劳作",
            Crowd.CrowdAction.LABOR, byName.getValue("周掌柜").action)
        org.junit.Assert.assertEquals("摆摊", byName.getValue("周掌柜").routine)
        org.junit.Assert.assertEquals("7时读书人应读书交谈态",
            Crowd.CrowdAction.TALK, byName.getValue("许秀才").action)
        org.junit.Assert.assertTrue("7时修士应打坐或赶路",
            byName.getValue("青衣修士").action in
                setOf(Crowd.CrowdAction.REST, Crowd.CrowdAction.WALK))
        // 不是底部纸片人一排：落点横向散开、纵深分行
        org.junit.Assert.assertTrue("命名NPC落点应散开",
            named.map { it.x0 }.distinct().size == named.size)
        org.junit.Assert.assertTrue("命名NPC应分行站位",
            named.map { it.laneY }.distinct().size >= 2)
        // 行走者真移动、静止者原地(posAt 口径)，防假走路
        for (a in named) {
            val p0 = Crowd.posAt(a, 0f); val p1 = Crowd.posAt(a, 20f)
            if (a.action == Crowd.CrowdAction.WALK) {
                org.junit.Assert.assertTrue("${a.name}行走应位移",
                    kotlin.math.abs(p1.x - p0.x) > 0.01f || p0.moving || p1.moving)
            } else {
                org.junit.Assert.assertEquals("${a.name}静止作息不应漂移",
                    p0.x, p1.x, 0f)
            }
        }
        // 夜里23时作息：非官差/修士/江湖应睡觉(REST)，不许夜里摆摊劳作
        val night = GameState().apply { hour = 23 }
        val nightNamed = Crowd.namedAgents(night)
        org.junit.Assert.assertTrue("夜里命名NPC不应劳作/交谈",
            nightNamed.none {
                it.action == Crowd.CrowdAction.LABOR ||
                    it.action == Crowd.CrowdAction.TALK })
        org.junit.Assert.assertTrue("夜里多数应睡觉歇息",
            nightNamed.count { it.action == Crowd.CrowdAction.REST } >=
                nightNamed.size - 1)
        // 人群列表包含命名NPC（渲染层骨骼小人+名牌避让），且名字与 state.people 对应
        val all = Crowd.agents(state, 3)
        val presentNames = state.people.filter { it.location == state.location }
            .map { it.name }.toSet()
        org.junit.Assert.assertTrue(all.filter { it.eventTag == "命名" }
            .all { it.name in presentNames })
        org.junit.Assert.assertEquals(named.map { it.name },
            all.filter { it.eventTag == "命名" }.map { it.name })
    }
}
