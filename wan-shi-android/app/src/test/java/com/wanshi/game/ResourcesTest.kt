package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourcesTest {

    @Test fun hundredProvincesAndAboutHundredCountriesAtStart() {
        val state = GameState()
        Resources.ensure(state)
        assertEquals(100, Resources.PROVINCES.size)
        val alive = Resources.countries(state).count { it.alive }
        assertTrue("开局约100国，实际$alive", alive in 95..105)
        assertTrue(Resources.PROVINCES.any { it.geography == "沙漠" })
        assertTrue(Resources.PROVINCES.any { it.geography == "极寒雪原" })
        assertTrue(Resources.PROVINCES.any { it.geography == "海岛" })
        assertTrue(Resources.PROVINCES.sumOf { it.unclaimed } > 1000)
    }

    @Test fun mineProspectMineAndContest() {
        val state = GameState(location = "山林")
        state.stamina = 100
        var found = false
        for (seed in 1..20) {
            val out = Resources.command(state, "勘探矿脉", seed)
            if (Resources.mines(state).any { it.discovered && it.def.location == "山林" }) {
                found = true; break
            }
        }
        assertTrue(found)
        val before = state.inventory["铁矿石"] ?: 0
        val reserveBefore = Resources.mines(state)
            .first { it.discovered && it.def.location == "山林" }.reserve
        val out = Resources.command(state, "开采矿脉", 7)
        assertTrue(out.message, out.success)
        assertTrue((state.inventory["铁矿石"] ?: 0) > before ||
            (state.inventory["玄铁"] ?: 0) > 0)
        assertTrue(Resources.mines(state)
            .first { it.discovered && it.def.location == "山林" }.reserve < reserveBefore)
        state.cultivation = 5000; state.realmBreakthroughs = 5
        state.guardCount = 20
        val contest = Resources.command(state, "争夺矿脉", 9)
        assertTrue(contest.message, contest.success)
        assertTrue(Resources.mines(state).any { it.controller == "玩家势力" })
    }

    @Test fun spiritPlantGrowthGuardianAndHarvest() {
        val state = GameState(location = "山林")
        state.cultivation = 3000; state.realmBreakthroughs = 4
        Resources.ensure(state)
        // 催熟灵芝
        state.plantStates.replaceAll {
            if (it.startsWith("lingzhi|")) "lingzhi|100|1|0" else it
        }
        val out = Resources.command(state, "采摘灵芝", 3)
        assertTrue(out.message, out.success)
        assertTrue((state.inventory["灵芝"] ?: 0) >= 1)
        assertTrue((state.inventory["妖丹"] ?: 0) >= 1)
        val plant = Resources.plants(state).first { it.def.id == "lingzhi" }
        assertTrue(plant.growth < 100)
        // 培育加速
        state.silver = 500
        val growthBefore = plant.growth
        val cult = Resources.command(state, "培育灵植", 3)
        assertTrue(cult.message, cult.success)
        assertTrue(Resources.plants(state).first { it.def.location == "山林" }
            .growth >= growthBefore)
    }

    @Test fun bossHuntDropsAndRespawnThreat() {
        val state = GameState(location = "山林")
        state.cultivation = 3000; state.realmBreakthroughs = 4
        val out = Resources.command(state, "讨伐黑风熊王", 5)
        assertTrue(out.message, out.success)
        assertTrue((state.inventory["妖丹"] ?: 0) >= 1)
        val boss = Resources.bosses(state).first { it.def.id == "bear_king" }
        assertTrue(!boss.alive)
        assertTrue(boss.respawnDay > Relationships.absoluteDay(state))
        // 世界Boss单人被拦
        state.location = "临江府"
        val world = Resources.command(state, "讨伐九天雷蛟", 5)
        assertTrue(!world.success)
        assertTrue(Resources.bosses(state).any { it.def.kind == "秘境Boss" })
    }

    @Test fun crossWorldTradeGateAndBarter() {
        val state = GameState(location = "修仙坊市")
        val list = Resources.command(state, "跨界贸易", 1)
        assertTrue(list.message.contains("大世界"))
        // 境界不足被拒
        val denied = Resources.command(state, "跨界购买上品灵石", 1)
        assertTrue(!denied.success)
        // 达标但无灵石
        state.realmBreakthroughs = 3; state.cultivation = 3000
        val poor = Resources.command(state, "跨界购买上品灵石", 1)
        assertTrue(!poor.success)
        // 灵石+以物易物成交（多试种子避开传送波动）
        state.inventory["下品灵石"] = 100000
        var bought = false
        for (seed in 1..30) {
            val out = Resources.command(state, "跨界购买上品灵石", seed)
            if (out.success) { bought = true; break }
        }
        assertTrue(bought)
        assertTrue((state.inventory["上品灵石"] ?: 0) >= 1)
    }

    @Test fun dailySettleEvolvesCountriesAndPlants() {
        val state = GameState()
        Resources.ensure(state)
        Resources.settleDay(state) // 首日初始化
        val growthBefore = Resources.plants(state).sumOf { it.growth }
        repeat(30) {
            state.day++
            if (state.day > 30) { state.day = 1; state.month++ }
            Resources.settleDay(state)
        }
        assertTrue(Resources.plants(state).sumOf { it.growth } >= growthBefore)
        assertTrue(Resources.countries(state).count { it.alive } >= 60)
    }

    @Test fun saveRoundTripPreservesResources() {
        val state = GameState(location = "山林")
        Resources.ensure(state)
        state.mineStates.replaceAll {
            if (it.startsWith("iron_liuxi|")) "iron_liuxi|123|玩家势力|1" else it
        }
        val encoded = SaveCodec.encode(state)
        val decoded = SaveCodec.decode(encoded).state
        val mine = Resources.mines(decoded).first { it.def.id == "iron_liuxi" }
        assertEquals(123, mine.reserve)
        assertEquals("玩家势力", mine.controller)
        assertTrue(mine.discovered)
        assertEquals(100, Resources.countries(decoded).size)
        // 旧档无字段：默认生成
        val legacy = SaveCodec.decode(mapOf("name" to "旧人", "silver" to "10")).state
        Resources.ensure(legacy)
        assertEquals(100, Resources.countries(legacy).count { it.alive })
    }

    @Test fun worldOverviewShowsHundredProvinces() {
        val state = GameState()
        val out = Resources.command(state, "百州", 1)
        assertTrue(out.message.contains("百州"))
        assertTrue(out.message.contains("无主"))
        val viaEngine = WorldEngine.perform(state, "国家图鉴", 1)
        assertTrue(viaEngine.message.contains("国家图鉴"))
    }

    @Test fun mineExtractionConservesReserveTaxAndNet() {
        // 验收例：储量900采100、矿税50% -> 扣100，税50净50，余800。
        val ex = Resources.extractMine(900, 100, 500)
        assertEquals(100, ex.gross); assertEquals(50, ex.tax)
        assertEquals(50, ex.net); assertEquals(800, ex.reserveAfter)
        val over = Resources.extractMine(30, 100, 500)
        assertEquals(30, over.gross); assertEquals(0, over.reserveAfter)
        assertEquals(over.gross, over.tax + over.net)
        assertEquals(1, Resources.extractMine(10, 1, 500).net)
        assertEquals(0, Resources.extractMine(10, 0, 500).gross)
        assertEquals(0, Resources.extractMine(10, -5, 500).gross)
        assertEquals(0, Resources.extractMine(0, 100, 0).gross)
    }

    @Test fun mineExtractionSequentialClaimantsCannotOverdraw() {
        var reserve = 10; var total = 0
        repeat(3) {
            val ex = Resources.extractMine(reserve, 8, 0)
            reserve = ex.reserveAfter; total += ex.gross
        }
        assertEquals(10, total); assertEquals(0, reserve)
    }

    @Test fun mineSaveCorruptionFailsClosedAndClamps() {
        val state = GameState(location = "山林")
        Resources.ensure(state)
        fun setMine(v: String) = state.mineStates.replaceAll {
            if (it.startsWith("iron_liuxi|")) v else it
        }
        setMine("iron_liuxi|99999|青河县衙|1")
        assertEquals(900, Resources.mines(state)
            .first { it.def.id == "iron_liuxi" }.reserve)
        setMine("iron_liuxi|abc|青河县衙|1")
        assertEquals(0, Resources.mines(state)
            .first { it.def.id == "iron_liuxi" }.reserve)
        setMine("iron_liuxi|-5|青河县衙|1")
        assertEquals(0, Resources.mines(state)
            .first { it.def.id == "iron_liuxi" }.reserve)
    }

    @Test fun exhaustedMineYieldsNothingAndSpiritMineRegenerates() {
        val state = GameState(location = "山林")
        state.stamina = 100
        Resources.ensure(state)
        state.mineStates.replaceAll {
            if (it.startsWith("iron_liuxi|")) "iron_liuxi|0|青河县衙|1" else it
        }
        val before = state.inventory["铁矿石"] ?: 0
        val out = Resources.command(state, "开采矿脉", 7)
        assertTrue(out.message, !out.success)
        assertEquals(before, state.inventory["铁矿石"] ?: 0)
        // 灵脉再生：首日初始化，枯竭灵石矿在第30天周期边界+1（再生日
        // 不开采）。resource 底座逐日补结，故跳到边界日而非跨月后。
        val s2 = GameState()
        Resources.ensure(s2)
        Resources.settleDay(s2)
        s2.mineStates.replaceAll {
            if (it.startsWith("spirit_fair|")) "spirit_fair|0|青云宗|1" else it
        }
        s2.day = 30
        Resources.settleDay(s2)
        assertEquals(1, Resources.mines(s2)
            .first { it.def.id == "spirit_fair" }.reserve)
        // 同日重调不双结：再生不重复+1。
        Resources.settleDay(s2)
        assertEquals(1, Resources.mines(s2)
            .first { it.def.id == "spirit_fair" }.reserve)
        assertTrue(Resources.mines(s2)
            .first { it.def.id == "iron_liuxi" }.reserve <= 900)
    }

    @Test fun playerMineDailyYieldEntersInventory() {
        val state = GameState()
        Resources.ensure(state)
        Resources.settleDay(state)
        state.mineStates.replaceAll {
            if (it.startsWith("iron_liuxi|")) "iron_liuxi|100|玩家势力|1" else it
        }
        state.day = 2
        Resources.settleDay(state)
        assertEquals(97, Resources.mines(state)
            .first { it.def.id == "iron_liuxi" }.reserve)
        assertEquals(3, state.inventory["铁矿石"] ?: 0)
    }

    @Test fun smeltChainConservesMaterialsAndRefusesShortage() {
        val state = GameState(location = "作坊")
        state.stamina = 90
        state.skills[Skills.CRAFT] = 70
        state.inventory["铜矿石"] = 2; state.inventory["木炭"] = 1
        val ok = ActionRules.settleCraft(state, "铜锭")
        assertTrue(ok.message, ok.success)
        assertEquals(0, state.inventory["铜矿石"])
        assertEquals(0, state.inventory["木炭"])
        assertEquals(1, state.inventory["铜锭"])
        state.inventory["银矿石"] = 1; state.inventory["木炭"] = 2
        val refused = ActionRules.settleCraft(state, "银锭")
        assertTrue(!refused.success)
        assertEquals(1, state.inventory["银矿石"])
        assertEquals(2, state.inventory["木炭"])
    }

    @Test fun mineEntranceAnchorsCoverAllMinesAndAreSeparated() {
        val anchors = Resources.MINE_ENTRANCE_ANCHORS
        assertEquals(Resources.MINES.size, anchors.size)
        assertEquals(Resources.MINES.map { it.id }.toSet(),
            anchors.map { it.mineId }.toSet())
        anchors.forEach {
            assertTrue(it.portalWidthM in 1.8..3.0)
            assertTrue(it.portalHeightM in 2.2..3.2)
            assertTrue(it.tunnelDepthM > 0 && it.interactRadiusM > 0)
        }
        anchors.groupBy { it.location }.values.forEach { group ->
            for (i in group.indices) for (j in i + 1 until group.size) {
                val dx = group[i].xM - group[j].xM
                val dy = group[i].northM - group[j].northM
                assertTrue(kotlin.math.hypot(dx, dy) >= 20.0)
            }
        }
        val state = GameState()
        Resources.ensure(state)
        val anchor = anchors.first { it.mineId == "iron_liuxi" }
        assertEquals("未勘探", Resources.mineAnchorState(state, anchor))
        state.mineStates.replaceAll {
            if (it.startsWith("iron_liuxi|")) "iron_liuxi|0|青河县衙|1" else it
        }
        assertEquals("枯竭废洞", Resources.mineAnchorState(state, anchor))
    }

    @Test fun minePlacementGateRejectsRiverRoadSteepAndSettlement() {
        // 边界全过：聚落80m/河10m/路10m/坡15度与45度
        assertTrue(Resources.minePlacementViolations(80.0, 10.0, 10.0, 15.0).isEmpty())
        assertTrue(Resources.minePlacementViolations(300.0, 50.0, 50.0, 45.0).isEmpty())
        // 逐项越界各报一条
        assertEquals(1, Resources.minePlacementViolations(79.9, 10.0, 10.0, 30.0).size)
        assertEquals(1, Resources.minePlacementViolations(80.0, 9.9, 10.0, 30.0).size)
        assertEquals(1, Resources.minePlacementViolations(80.0, 10.0, 0.0, 30.0).size)
        assertEquals(1, Resources.minePlacementViolations(80.0, 10.0, 10.0, 14.9).size)
        assertEquals(1, Resources.minePlacementViolations(80.0, 10.0, 10.0, 45.1).size)
        // NaN/负数 fail-closed，不许蒙混过关
        assertEquals(4, Resources.minePlacementViolations(
            Double.NaN, -1.0, Double.NaN, Double.NaN).size)
    }

    @Test fun mineScaleMatchesGradeForAllMines() {
        Resources.MINES.forEach { def ->
            assertTrue(def.id + Resources.mineScaleViolations(def),
                Resources.mineScaleViolations(def).isEmpty())
        }
        // 灵品日产5份=冲锚、凡品寿命10日=假矿、未知品阶，均须拦
        val spiritFlood = Resources.MineDef(
            "x", "x", "山林", "下品灵石", "灵品", 260, "无主", 5, 1)
        assertTrue(Resources.mineScaleViolations(spiritFlood).isNotEmpty())
        val fakeIron = Resources.MineDef(
            "y", "y", "山林", "铁矿石", "凡品", 30, "无主", 3, 1)
        assertTrue(Resources.mineScaleViolations(fakeIron).isNotEmpty())
        val unknown = Resources.MineDef(
            "z", "z", "山林", "铁矿石", "神品", 900, "无主", 3, 1)
        assertTrue(Resources.mineScaleViolations(unknown).isNotEmpty())
    }
}
