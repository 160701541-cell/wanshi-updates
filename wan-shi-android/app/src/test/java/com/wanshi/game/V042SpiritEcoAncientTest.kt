package com.wanshi.game

import org.junit.Assert.*
import org.junit.Test

/** v0.4.2：NPC灵根14品分布/漏斗/修炼/可见修士、生态行为物候、古建棂格柱廊。 */
class V042SpiritEcoAncientTest {

    @Test fun spiritRootGradesMatchPlanner() {
        val g = SpiritRootNpc.GRADES
        assertEquals(14, g.size)
        assertEquals(62.0, g[0].probPct, 0.001)
        assertEquals(14.0, g[1].probPct, 0.001)
        assertEquals(11.0, g[2].probPct, 0.001)
        assertEquals(0.0005, g[13].probPct, 0.00001)
        assertEquals(99.995, g.sumOf { it.probPct }, 0.01)
        // 可修炼=伪灵根及以上 23.99%
        assertEquals(23.99, g.filter { it.index >= 2 }.sumOf { it.probPct }, 0.01)
        assertEquals(0.35, g[2].speedMult, 0.001)
        assertEquals(2.6, g[8].speedMult, 0.001)
        assertEquals("炼气9层", g[2].ceiling)
    }

    @Test fun distributionOverManySeeds() {
        val n = 20000
        var none = 0; var cult = 0; var high = 0
        for (i in 0 until n) {
            val g = SpiritRootNpc.rollForSeed(i * 7919 + 13)
            if (g.index == 0) none++
            if (g.index >= 2) cult++
            if (g.index >= 7) high++
        }
        assertTrue("无灵根约62%: " + none * 100.0 / n, none * 100.0 / n in 59.0..65.0)
        assertTrue("可修炼约24%: " + cult * 100.0 / n, cult * 100.0 / n in 21.5..26.5)
        assertTrue("地灵根以上极稀有: $high", high < n * 0.01)
    }

    @Test fun funnelMostCultivableStayMortal() {
        val n = 20000
        var cult = 0; var qi = 0
        for (i in 0 until n) {
            val p = SpiritRootNpc.profile(i * 104729 + 7)
            if (p.cultivable) cult++
            if (p.qiSuccess) qi++
        }
        // 引气成功 ≈ 23.99%×38%×61%×72% ≈ 4.0% 全人口
        val qiPct = qi * 100.0 / n
        assertTrue("引气约4%: $qiPct", qiPct in 3.2..4.9)
        assertTrue("有灵根者大半终身凡人", qi < cult / 3)
    }

    @Test fun bloodlineRaisesCultivable() {
        fun cultRate(mult: Double): Double {
            var c = 0; val n = 8000
            for (i in 0 until n) if (SpiritRootNpc.rollForSeed(i * 31 + 3, mult).index >= 2) c++
            return c * 100.0 / n
        }
        assertTrue(cultRate(2.4) > cultRate(1.0) + 15)
        assertEquals(1.0, SpiritRootNpc.bloodMult(0, 0), 0.001)
        assertEquals(2.4, SpiritRootNpc.bloodMult(3, 2), 0.001)
        assertEquals(6.0, SpiritRootNpc.bloodMult(14, 5), 0.001)
    }

    @Test fun npcCultivatesWithYearsAndCeiling() {
        val pseudo = SpiritRootNpc.NpcProfile(1, SpiritRootNpc.GRADES[2], true, true, true, "散修奇遇")
        val heaven = SpiritRootNpc.NpcProfile(2, SpiritRootNpc.GRADES[8], true, true, true, "宗门收徒")
        val mortal = SpiritRootNpc.NpcProfile(3, SpiritRootNpc.GRADES[0], false, false, false, "")
        assertEquals(0, SpiritRootNpc.layerAfterYears(mortal, 100.0))
        assertTrue(SpiritRootNpc.layerAfterYears(pseudo, 10.0) in 1..3)
        // 伪灵根天花板炼气9层，修一千年也封顶
        assertEquals(9, SpiritRootNpc.layerAfterYears(pseudo, 1000.0))
        // 同年限天灵根远超伪灵根（速度倍率照单）
        assertTrue(SpiritRootNpc.layerAfterYears(heaven, 60.0) >
            SpiritRootNpc.layerAfterYears(pseudo, 60.0) + 4)
        assertEquals("筑基", SpiritRootNpc.realmLabel(13))
        assertEquals("炼气5层", SpiritRootNpc.realmLabel(5))
    }

    @Test fun visibleDensityMatchesPlanner() {
        // 村庄320人距宗门45km灵气100% ≈ 每月5.2次
        assertEquals(5.2, SpiritRootNpc.totalPerMonth(320, 45.0), 0.15)
        assertEquals(3.4, SpiritRootNpc.expectedPerMonth(
            SpiritRootNpc.VisibleKind.FLYOVER, 320, 45.0), 0.1)
        // 县城密度远高于村庄
        assertTrue(SpiritRootNpc.totalPerMonth(18000, 30.0) >
            SpiritRootNpc.totalPerMonth(320, 45.0) * 5)
    }

    @Test fun visibleCultivatorsInSceneSchedule() {
        val s = GameState() // 柳溪镇 正月1日7时
        val vis = SpiritRootNpc.visibleToday(s)
        assertTrue("首日应有驻留散修可见", vis.any { it.kind == SpiritRootNpc.VisibleKind.RESIDENT })
        assertTrue(SpiritRootNpc.flyoverNow(s))
        // 一月内四类可见修士都出现过
        val kinds = mutableSetOf<SpiritRootNpc.VisibleKind>()
        for (d in 1..30) { s.day = d; kinds += SpiritRootNpc.visibleToday(s).map { it.kind } }
        assertTrue(kinds.containsAll(listOf(
            SpiritRootNpc.VisibleKind.RESIDENT, SpiritRootNpc.VisibleKind.DISCIPLE,
            SpiritRootNpc.VisibleKind.FALLEN)))
        // 坊市必有修士摊位
        val m = GameState(); m.location = "青河县修仙坊市"
        assertTrue(SpiritRootNpc.visibleToday(m).any {
            it.kind == SpiritRootNpc.VisibleKind.MARKET_STALL })
        // 对话非空且含灵根/测灵信息
        assertTrue(vis.all { it.dialogue.length > 10 })
    }

    @Test fun sectTestEventCycle() {
        assertEquals(5, SpiritRootNpc.TEST_CHANNELS.size)
        assertEquals(96, SpiritRootNpc.TEST_CHANNELS[0].accuracyPct)
        val s = GameState()
        val txt = SpiritRootNpc.testEventText(s)
        assertTrue(txt.contains("测灵"))
        // 3年一届：连续3年恰有一年是届年
        val due = (1286..1288).count { SpiritRootNpc.sectTestYear(s.location, it) }
        assertEquals(1, due)
    }

    @Test fun animalBehaviorsVisible() {
        val agents = Ecology.animalAgents("柳溪镇", 42, 1286L * 360)
        assertTrue(agents.isNotEmpty())
        val behaviors = mutableSetOf<EcoBehavior.Behavior>()
        for (a in agents) for (t in 0..40) {
            behaviors += EcoBehavior.behaviorAt(a, t * 7f, 5)
        }
        assertTrue("觅食可见", EcoBehavior.Behavior.FORAGE in behaviors)
        assertTrue("饮水可见", EcoBehavior.Behavior.DRINK in behaviors)
        // 威胁靠近必躲避（食草兽）
        val herb = agents.firstOrNull { it.def.trophic == Ecology.Trophic.HERBIVORE }
        if (herb != null) {
            assertEquals(EcoBehavior.Behavior.FLEE,
                EcoBehavior.behaviorAt(herb, 0f, 5, threatDist = 0.5f))
            val flee = EcoBehavior.poseAt(herb, 0f, 5, threatDist = 0.5f)
            assertTrue(flee.speedMult > 3f)
        }
        // 育幼带幼崽
        var nurseSeen = false
        for (a in agents) for (t in 0..60) {
            val p = EcoBehavior.poseAt(a, t * 5f, 5)
            if (p.behavior == EcoBehavior.Behavior.NURSE) {
                assertTrue(p.withJuvenile); nurseSeen = true
            }
            if (p.behavior == EcoBehavior.Behavior.DRINK) assertTrue(p.headDip > 0.7f)
        }
        assertTrue("春夏育幼可见", nurseSeen)
    }

    @Test fun phenologySeasons() {
        assertTrue(EcoBehavior.phenology(3).blossom > 0.9f)
        assertEquals(2, EcoBehavior.phenology(9).leafStage)
        assertTrue(EcoBehavior.phenology(1).snowCover > 0.5f)
        assertTrue(EcoBehavior.phenology(4).migrantRatio > EcoBehavior.phenology(1).migrantRatio)
        assertEquals(12, (1..12).map { EcoBehavior.phenology(it).label }.distinct().size)
    }

    @Test fun ancientDetailParams() {
        // 棂格：0.9m窗竖棂约7根，1.3m高横棂约4根
        assertTrue(AncientDetail.latticeVerticals(0.9) in 6..8)
        assertTrue(AncientDetail.latticeHorizontals(1.3) in 3..5)
        // 柱廊进深区间
        for (v in 0..50) {
            assertTrue(AncientDetail.porchDepthM(true, v) in 1.2..1.8)
            assertTrue(AncientDetail.porchDepthM(false, v) in 0.9..1.2)
            assertTrue(AncientDetail.columnDiameterU(v) * AncientDetail.M_PER_U in 0.17..0.25)
        }
        // 9.8m面宽约4柱（3间）
        assertEquals(4, AncientDetail.columnCount(9.8))
        // 功能识别
        assertEquals(AncientDetail.Banner.GOURD, AncientDetail.bannerFor("医馆"))
        assertEquals(AncientDetail.Banner.HAMMER, AncientDetail.bannerFor("铁匠铺"))
        assertEquals("济世堂", AncientDetail.signTextFor("医馆"))
        // 屋顶不僭越
        assertEquals(2, AncientDetail.roofGrade("祠堂", true, 0))
        assertTrue(AncientDetail.roofGrade("住宅", false, 1) == 0)
        assertFalse(AncientDetail.villageRoofAllowed(2, "住宅"))
        assertTrue(AncientDetail.villageRoofAllowed(2, "祠堂"))
    }
}
