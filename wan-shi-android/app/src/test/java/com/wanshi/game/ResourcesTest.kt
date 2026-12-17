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
}
