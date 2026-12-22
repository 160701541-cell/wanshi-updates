package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.19 五门派与旁门 14 门。 */
class FiveSectsTest {
    @Test fun fiveSectsAndSideDoorsMatchOriginal() {
        assertEquals(
            listOf("剑宗", "丹谷", "御兽门", "符阁", "体宗"),
            FiveSects.SECTS.map { it.name }
        )
        assertEquals(
            listOf("制符", "御兽", "灵植", "丹道", "炼器", "阵法",
                "傀儡", "炼虫", "医修", "卜算", "商修", "剑修",
                "音修", "鬼修"),
            FiveSects.SIDE_DOORS.map { it.name }
        )
        // 材料/成品都在物品表中（守恒来源真实）。
        val items = ItemCatalog.all.map { it.name }.toSet()
        assertTrue(FiveSects.SIDE_DOORS.all {
            it.material in items && it.product in items
        })
        assertTrue(FiveSects.SECTS.all { it.exchangeItem in items })
    }

    @Test fun joinGateAndSpecialtyTransmission() {
        val weak = GameState()
        weak.location = "临江府" // SectGate：剑宗驻地，隔离境界门槛断言
        assertFalse(WorldEngine.perform(weak, "加入剑宗").success)
        assertEquals("", weak.fiveSectId)
        val state = GameState(cultivation = 60)
        state.location = "临江府"
        state.realmBreakthroughs = 1
        assertTrue(WorldEngine.perform(state, "加入剑宗").success)
        assertEquals("jianzong", state.fiveSectId)
        assertTrue((state.sideDoors["jianxiu"] ?: 0) > 0)
        // 已入一派不可改投（先到符阁驻地，排除地点门禁干扰）。
        state.location = "修仙坊市"
        assertFalse(WorldEngine.perform(state, "加入符阁").success)
    }

    @Test fun sectTaskAndExchangeConservation() {
        val state = GameState(cultivation = 60, stamina = 90)
        state.location = "修仙坊市" // SectGate：符阁驻地，入派/任务/兑换同地
        state.realmBreakthroughs = 1
        WorldEngine.perform(state, "加入符阁")
        assertTrue(WorldEngine.perform(state, "门派任务").success)
        assertTrue(state.fiveSectContribution > 0)
        assertFalse(WorldEngine.perform(state, "门派任务").success)
        state.fiveSectContribution = 40
        assertTrue(WorldEngine.perform(state, "门派兑换").success)
        assertEquals(0, state.fiveSectContribution)
        assertEquals(1, state.inventory["中阶护身符"])
        assertFalse(WorldEngine.perform(state, "门派兑换").success)
    }

    @Test fun learnSideDoorCostsSilver() {
        val poor = GameState(silver = 10)
        assertFalse(WorldEngine.perform(poor, "学旁门制符").success)
        val state = GameState(silver = 100)
        assertTrue(WorldEngine.perform(state, "学旁门制符").success)
        assertEquals(60, state.silver)
        assertTrue((state.sideDoors["zhifu"] ?: 0) > 0)
    }

    @Test fun practiceConsumesMaterialConservation() {
        val state = GameState(silver = 100, stamina = 90)
        WorldEngine.perform(state, "学旁门制符")
        // 无材料拒绝不扣。
        assertFalse(WorldEngine.perform(state, "习练制符").success)
        state.inventory["普通符纸"] = 1
        val outcome = WorldEngine.perform(state, "习练制符")
        assertTrue(outcome.success)
        assertEquals(0, state.inventory["普通符纸"])
        // 成则成品+1，败则无成品，材料必耗（失败代价）。
        assertTrue((state.inventory["低阶符箓"] ?: 0) <= 1)
        assertTrue((state.sideDoors["zhifu"] ?: 0) > 5)
    }

    @Test fun martialSectTaskNotHijacked() {
        val state = GameState()
        state.martialSectId = "gaibang"
        // 未入五门派时「门派任务」归武林门派。
        assertFalse(FiveSects.isFiveSectCommand(state, "门派任务"))
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.fiveSectId = "dangu"
        state.fiveSectContribution = 33
        state.sideDoors["dandao"] = 65
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("dangu", restored.fiveSectId)
        assertEquals(33, restored.fiveSectContribution)
        assertEquals(65, restored.sideDoors["dandao"])
        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertEquals("", old.fiveSectId)
        assertTrue(old.sideDoors.isEmpty())
    }

    @Test fun sideDoorProficiencySaturatesAtMaxNotWrap() {
        // 脏档熟练MAX三处增量饱和不回绕为负,已学不反判未学。
        val practice = GameState(stamina = 90)
        practice.sideDoors["zhifu"] = Int.MAX_VALUE
        practice.inventory["普通符纸"] = 1
        assertTrue(WorldEngine.perform(practice, "习练制符").success)
        assertEquals(Int.MAX_VALUE, practice.sideDoors["zhifu"])
        val pill = GameState(stamina = 90)
        pill.sideDoors["dandao"] = Int.MAX_VALUE
        pill.inventory["低阶灵草"] = 2
        assertTrue(WorldEngine.perform(pill, "炼丹聚气散").success)
        assertEquals(Int.MAX_VALUE, pill.sideDoors["dandao"])
        val refine = GameState(stamina = 90)
        refine.artifactTier = 0
        refine.sideDoors["lianqi"] = Int.MAX_VALUE
        refine.inventory["铁剑"] = 1
        refine.inventory["朱砂"] = 2
        refine.inventory["下品灵石"] = 1
        assertTrue(WorldEngine.perform(refine, "祭炼法宝").success)
        assertEquals(Int.MAX_VALUE, refine.sideDoors["lianqi"])
    }

    @Test fun sideDoorProductCountSaturatesAtMaxNotWrap() {
        // 脏档产物MAX四处增量饱和不回绕为负,成功产物不反消失。
        val practice = GameState(stamina = 90)
        practice.sideDoors["zhifu"] = 270
        practice.inventory["普通符纸"] = 1
        practice.inventory["低阶符箓"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(practice, "习练制符").success)
        assertEquals(Int.MAX_VALUE, practice.inventory["低阶符箓"])
        val exchange = GameState(stamina = 90)
        exchange.fiveSectId = "dangu"
        exchange.fiveSectContribution = 25
        exchange.inventory["养气丹"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(exchange, "门派兑换").success)
        assertEquals(Int.MAX_VALUE, exchange.inventory["养气丹"])
        val pill = GameState(stamina = 90)
        pill.sideDoors["dandao"] = 270
        pill.inventory["低阶灵草"] = 2
        pill.inventory["聚气散"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(pill, "炼丹聚气散").success)
        assertEquals(Int.MAX_VALUE, pill.inventory["聚气散"])
        val refine = GameState(stamina = 90)
        refine.artifactTier = 0
        refine.inventory["铁剑"] = 1
        refine.inventory["朱砂"] = 2
        refine.inventory["下品灵石"] = 1
        refine.inventory["符文剑"] = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(refine, "祭炼法宝").success)
        assertEquals(Int.MAX_VALUE, refine.inventory["符文剑"])
    }
}
