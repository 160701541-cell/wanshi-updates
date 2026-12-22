package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.25 秘境。 */
class SecretRealmsTest {
    @Test fun realmsMatchOriginal() {
        assertEquals(
            listOf("废弃洞府", "灵药谷", "古战场", "妖兽巢", "地火窟", "破碎小界"),
            SecretRealms.REALMS.map { it.name }
        )
        val items = ItemCatalog.all.map { it.name }.toSet()
        assertTrue(SecretRealms.REALMS.all { r ->
            r.loot.all { it in items } && r.layers in 3..5 &&
                r.openDays < r.periodDays
        })
    }

    @Test fun openCycleAndOmenDeterministic() {
        val state = GameState()
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        // 默认日期废弃洞府开启中，周期判定确定性。
        assertTrue(SecretRealms.isOpen(state, dongfu))
        assertEquals(0, SecretRealms.daysUntilOpen(state, dongfu))
        val closed = GameState()
        closed.day = 20
        assertFalse(SecretRealms.isOpen(closed, dongfu))
        assertTrue(SecretRealms.daysUntilOpen(closed, dongfu) > 0)
        // 封闭期强闯拒绝。
        closed.location = "山林"
        assertFalse(
            WorldEngine.perform(closed, "进入秘境废弃洞府").success)
    }

    @Test fun exploreGatesLocationAndRealm() {
        val state = GameState()
        // 入口不在柳溪镇。
        assertFalse(
            WorldEngine.perform(state, "进入秘境废弃洞府").success)
        // 破碎小界需结丹且当下未必开启，门槛拒绝不耗体力。
        val stamina = state.stamina
        state.location = "临江府"
        assertFalse(
            WorldEngine.perform(state, "进入秘境破碎小界").success)
        assertEquals(stamina, state.stamina)
    }

    @Test fun exploreLayersLootAndHazard() {
        val state = GameState()
        state.location = "山林"
        val hazardBefore = state.hazardForest
        val outcome = WorldEngine.perform(state, "探索秘境废弃洞府")
        assertTrue(outcome.success)
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        assertEquals(1, SecretRealms.layerOf(state, dongfu))
        // 产出入行囊可入市，深入推高隐患。
        assertTrue((state.inventory["下品灵石"] ?: 0) >= 1)
        assertTrue(state.hazardForest > hazardBefore)
        // 同日不可重复深入。
        assertFalse(
            WorldEngine.perform(state, "探索秘境废弃洞府").success)
        assertEquals(1, SecretRealms.layerOf(state, dongfu))
    }

    @Test fun cycleResetClearsProgress() {
        val state = GameState()
        state.location = "山林"
        WorldEngine.perform(state, "探索秘境废弃洞府")
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        assertEquals(1, SecretRealms.layerOf(state, dongfu))
        // 推进到下周期，层数自动重置。
        state.month += 3
        assertEquals(0, SecretRealms.layerOf(state, dongfu))
    }

    @Test fun factionContestAndContribution() {
        val state = GameState()
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        assertTrue(SecretRealms.leadingFaction(state, dongfu).isNotBlank())
        state.location = "山林"
        WorldEngine.perform(state, "探索秘境废弃洞府")
        // 贡献已记录进进度编码。
        assertTrue(state.secretRealms.any {
            it.startsWith("dongfu~") && it.endsWith("~10")
        })
    }

    @Test fun settleDayOpeningInjectsMarketStock() {
        val state = GameState()
        // 找一个废弃洞府开启首日：dayInCycle==0。
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        var guard = 0
        while (SecretRealms.dayInCycle(state, dongfu) != 0 && guard < 400) {
            state.day += 1
            if (state.day > 30) { state.day = 1; state.month += 1 }
            if (state.month > 12) { state.month = 1; state.year += 1 }
            guard++
        }
        assertEquals(0, SecretRealms.dayInCycle(state, dongfu))
        val key = "修仙坊市::下品灵石"
        val before = state.specialtyMarketStock[key] ?: 0
        val entries = SecretRealms.settleDay(state)
        assertTrue(entries.any { it.contains("废弃洞府") })
        assertTrue((state.specialtyMarketStock[key] ?: 0) > before)
    }

    @Test fun settleDayMarketStockSaturatesNeverWrapsNegative() {
        // 1643:开启首日入市+3,脏档坊市库存满额旧回绕为负,新饱和MAX。
        fun opening(held: Int?): GameState {
            val s = GameState()
            val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
            var guard = 0
            while (SecretRealms.dayInCycle(s, dongfu) != 0 &&
                guard < 400) {
                s.day += 1
                if (s.day > 30) { s.day = 1; s.month += 1 }
                if (s.month > 12) { s.month = 1; s.year += 1 }
                guard++
            }
            assertEquals(0, SecretRealms.dayInCycle(s, dongfu))
            if (held != null) {
                s.specialtyMarketStock["修仙坊市::下品灵石"] = held
            }
            SecretRealms.settleDay(s)
            return s
        }
        assertEquals(5,
            opening(2).specialtyMarketStock["修仙坊市::下品灵石"])
        assertEquals(Int.MAX_VALUE,
            opening(Int.MAX_VALUE - 3)
                .specialtyMarketStock["修仙坊市::下品灵石"])
        assertEquals(Int.MAX_VALUE,
            opening(Int.MAX_VALUE)
                .specialtyMarketStock["修仙坊市::下品灵石"])
        // 负脏值钳0后+3。
        assertEquals(3,
            opening(-5).specialtyMarketStock["修仙坊市::下品灵石"])
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.location = "山林"
        WorldEngine.perform(state, "探索秘境废弃洞府")
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        assertEquals(1, SecretRealms.layerOf(restored, dongfu))
        val old = SaveCodec.decode(mapOf("name" to "旧档")).state
        assertTrue(old.secretRealms.isEmpty())
        assertEquals(-1L, old.secretRealmDay)
    }

    @Test fun lootSaturatesAtMaxNotWrap() {
        // 脏档下品灵石MAX探索废弃洞府一层仍MAX不回绕为负,
        // 否则层数与当日名额已耗不可重领;正常值照增。
        val saturated = GameState()
        saturated.location = "山林"
        saturated.inventory["下品灵石"] = Int.MAX_VALUE
        assertTrue(SecretRealms.explore(
            saturated, SecretRealms.REALMS.first { it.id == "dongfu" }
        ).success)
        assertEquals(Int.MAX_VALUE, saturated.inventory["下品灵石"])
        val normal = GameState()
        normal.location = "山林"
        normal.inventory["下品灵石"] = 5
        SecretRealms.explore(
            normal, SecretRealms.REALMS.first { it.id == "dongfu" })
        assertEquals(6, normal.inventory["下品灵石"])
        // 深处机缘第二写点:已探二层再探三层,低阶灵草与
        // 深处下品灵石双MAX均饱和。
        val deep = GameState()
        deep.location = "山林"
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        deep.secretRealms.add(
            "dongfu~" + SecretRealms.cycleOf(deep, dongfu) + "~2~20")
        deep.inventory["低阶灵草"] = Int.MAX_VALUE
        deep.inventory["下品灵石"] = Int.MAX_VALUE
        assertTrue(SecretRealms.explore(deep, dongfu).success)
        assertEquals(Int.MAX_VALUE, deep.inventory["低阶灵草"])
        assertEquals(Int.MAX_VALUE, deep.inventory["下品灵石"])
    }

    @Test fun contributionSaturatesAtMaxNotWrap() {
        // 脏档贡献MAX探索仍MAX不回绕清零,MAX-9饱和、
        // MAX-10恰满、正常0->10;争夺分Long不回绕,本方占先。
        fun explored(contribution: Int): GameState {
            val state = GameState()
            state.location = "山林"
            val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
            state.secretRealms.add("dongfu~" +
                SecretRealms.cycleOf(state, dongfu) + "~0~" + contribution)
            assertTrue(SecretRealms.explore(state, dongfu).success)
            assertEquals(1, SecretRealms.layerOf(state, dongfu))
            return state
        }
        assertTrue(explored(Int.MAX_VALUE).secretRealms.single()
            .endsWith("~" + Int.MAX_VALUE))
        assertTrue(explored(Int.MAX_VALUE - 9).secretRealms.single()
            .endsWith("~" + Int.MAX_VALUE))
        assertTrue(explored(Int.MAX_VALUE - 10).secretRealms.single()
            .endsWith("~" + Int.MAX_VALUE))
        assertTrue(explored(0).secretRealms.single().endsWith("~10"))
        val mine = explored(Int.MAX_VALUE)
        mine.sectId = "qingyun"
        val dongfu = SecretRealms.REALMS.first { it.id == "dongfu" }
        assertEquals("青云宗", SecretRealms.leadingFaction(mine, dongfu))
    }
}
