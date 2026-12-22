package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.24 丹药炼制与法宝谱系。 */
class AlchemyTest {
    @Test fun recipesAndArtifactTiersMatchOriginal() {
        assertEquals(
            listOf("凡铁", "符文", "法器", "灵器", "本命法宝"),
            Alchemy.ARTIFACT_TIERS
        )
        val items = ItemCatalog.all.map { it.name }.toSet()
        assertTrue(Alchemy.RECIPES.all { r ->
            r.product in items && r.materials.keys.all { it in items }
        })
        assertTrue(Alchemy.ARTIFACT_ITEMS.all { it in items })
        assertTrue(Alchemy.REFINE_COST.values.all { cost ->
            cost.keys.all { it in items }
        })
    }

    @Test fun refinePillRequiresDaoAndMaterials() {
        val state = GameState()
        state.inventory["低阶灵草"] = 4
        // 未学丹道拒绝且不扣料。
        assertFalse(WorldEngine.perform(state, "炼丹聚气散").success)
        assertEquals(4, state.inventory["低阶灵草"])
        state.sideDoors["dandao"] = 35
        state.inventory["低阶灵草"] = 1
        // 材料不足拒绝不扣。
        assertFalse(WorldEngine.perform(state, "炼丹聚气散").success)
        assertEquals(1, state.inventory["低阶灵草"])
    }

    @Test fun refinePillConservesMaterialsAndDailyGate() {
        val state = GameState()
        state.sideDoors["dandao"] = 200
        state.furnaceTier = 3
        state.herbalism = 50
        state.inventory["低阶灵草"] = 2
        val outcome = WorldEngine.perform(state, "炼丹聚气散")
        assertTrue(outcome.success)
        // 材料守恒扣除（成败皆耗），同日不可再开炉。
        assertEquals(0, state.inventory["低阶灵草"])
        state.inventory["低阶灵草"] = 2
        assertFalse(WorldEngine.perform(state, "炼丹聚气散").success)
        assertEquals(2, state.inventory["低阶灵草"])
    }

    @Test fun successRateRisesWithDaoAndFurnace() {
        val recipe = Alchemy.RECIPES.first { it.product == "养元丹" }
        val novice = GameState()
        val master = GameState()
        master.sideDoors["dandao"] = 200
        master.furnaceTier = 3
        master.herbalism = 50
        assertTrue(
            Alchemy.successRate(master, recipe) >
                Alchemy.successRate(novice, recipe)
        )
        assertTrue(Alchemy.successRate(master, recipe) <= 95)
        assertTrue(Alchemy.successRate(novice, recipe) >= 15)
    }

    @Test fun buyFurnaceGateAndConservation() {
        val state = GameState()
        state.silver = 500
        // 不在坊市/药谷拒绝不扣银。
        assertFalse(WorldEngine.perform(state, "买丹炉").success)
        assertEquals(500, state.silver)
        state.location = "修仙坊市"
        assertTrue(WorldEngine.perform(state, "买丹炉").success)
        assertEquals(1, state.furnaceTier)
        assertEquals(420, state.silver)
    }

    @Test fun pillToxicityAccumulatesDiscountsAndDecays() {
        val state = GameState()
        assertEquals(100, Alchemy.onConsumePill(state, "下品灵石"))
        assertEquals(0, state.pillToxicity)
        Alchemy.onConsumePill(state, "养元丹")
        assertEquals(14, state.pillToxicity)
        state.pillToxicity = 60
        assertEquals(65, Alchemy.onConsumePill(state, "聚气散"))
        Alchemy.settleDay(state)
        assertEquals(64, state.pillToxicity)
        // 服丹入口真实积毒。
        val eater = GameState()
        eater.inventory["聚气散"] = 1
        assertTrue(WorldEngine.perform(eater, "服用聚气散").success)
        assertEquals(6, eater.pillToxicity)
    }

    @Test fun lowTierNurtureCarriesAcrossRefine() {
        // 低阶温养灵性升阶保留,供灵器升本命30门槛消费,不再清零丢弃。
        val state = GameState(stamina = 90)
        state.artifactTier = 1
        state.artifactNurture = 17
        state.sideDoors["lianqi"] = 10
        state.inventory["符文剑"] = 1
        state.inventory["钢锭"] = 1
        state.inventory["妖兽骨"] = 1
        assertTrue(WorldEngine.perform(state, "祭炼法宝").success)
        assertEquals(2, state.artifactTier)
        assertEquals(17, state.artifactNurture)
    }

    @Test fun artifactRefineChainConserves() {
        val state = GameState()
        assertFalse(WorldEngine.perform(state, "祭炼法宝").success)
        state.inventory["铁剑"] = 1
        assertTrue(WorldEngine.perform(state, "祭炼法宝").success)
        assertEquals(0, state.artifactTier)
        // 材料不足升阶拒绝，本体不损。
        assertFalse(WorldEngine.perform(state, "祭炼法宝").success)
        assertEquals(1, state.inventory["铁剑"])
        state.inventory["朱砂"] = 2
        state.inventory["下品灵石"] = 1
        assertTrue(WorldEngine.perform(state, "祭炼法宝").success)
        assertEquals(1, state.artifactTier)
        assertEquals(0, state.inventory["铁剑"])
        assertEquals(1, state.inventory["符文剑"])
        assertEquals(0, state.inventory["朱砂"])
    }

    @Test fun nurtureBeyondGateRefusedNotCharged() {
        // 灵器温养已达30门槛:余量升阶清零无消费,拒绝不耗体力不记日。
        val state = GameState(stamina = 90)
        state.artifactTier = 3
        state.artifactNurture = 30
        assertFalse(WorldEngine.perform(state, "温养法宝").success)
        assertEquals(30, state.artifactNurture)
        assertEquals(90, state.stamina)
        // 未达门槛照常温养积灵性。
        state.artifactNurture = 29
        assertTrue(WorldEngine.perform(state, "温养法宝").success)
        assertTrue(state.artifactNurture > 29)
    }

    @Test fun nurtureAndNatalGate() {
        val state = GameState()
        state.inventory["铁剑"] = 1
        WorldEngine.perform(state, "祭炼法宝")
        assertTrue(WorldEngine.perform(state, "温养法宝").success)
        assertTrue(state.artifactNurture > 0)
        // 同日不可重复温养。
        val before = state.artifactNurture
        assertFalse(WorldEngine.perform(state, "温养法宝").success)
        assertEquals(before, state.artifactNurture)
        // 灵器升本命需结丹+温养30。
        state.artifactTier = 3
        state.inventory["青锋灵剑"] = 1
        state.inventory["上品灵石"] = 1
        state.artifactNurture = 40
        assertFalse(WorldEngine.perform(state, "祭炼法宝").success)
        state.realmBreakthroughs = 3
        state.cultivation = 500
        assertTrue(WorldEngine.perform(state, "祭炼法宝").success)
        assertEquals(4, state.artifactTier)
        assertEquals(0, state.inventory["上品灵石"])
    }

    @Test fun nurtureMaxTierRefusedNotCharged() {
        // 本命满阶:温养灵性无消费端,拒绝且不记日不增灵性。
        val state = GameState(stamina = 90)
        state.artifactTier = 4
        assertFalse(WorldEngine.perform(state, "温养法宝").success)
        assertEquals(0, state.artifactNurture)
        assertEquals(90, state.stamina)
        // 灵器未满阶:照常温养积灵性(升本命门槛消费)。
        state.artifactTier = 3
        assertTrue(WorldEngine.perform(state, "温养法宝").success)
        assertTrue(state.artifactNurture > 0)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.furnaceTier = 2
        state.pillToxicity = 33
        state.artifactTier = 2
        state.artifactNurture = 17
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(2, restored.furnaceTier)
        assertEquals(33, restored.pillToxicity)
        assertEquals(2, restored.artifactTier)
        assertEquals(17, restored.artifactNurture)
        val old = SaveCodec.decode(mapOf("name" to "旧档")).state
        assertEquals(0, old.furnaceTier)
        assertEquals(0, old.pillToxicity)
        assertEquals(-1, old.artifactTier)
    }

    @Test fun nurtureSaturatesAtMaxNotWrap() {
        // 脏档灵性MAX温养饱和不回绕为负,30门槛口径不被反判。
        val state = GameState(stamina = 90)
        state.artifactTier = 0
        state.artifactNurture = Int.MAX_VALUE
        assertTrue(WorldEngine.perform(state, "温养法宝").success)
        assertEquals(Int.MAX_VALUE, state.artifactNurture)
    }
}
