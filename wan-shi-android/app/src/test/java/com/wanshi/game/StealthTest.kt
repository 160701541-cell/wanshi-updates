package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3.4 stealth: exposure rules, alert, warehouse/temple integration. */
class StealthTest {

    private fun warehouseState(hour: Int): GameState {
        val state = GameState(location = "临江府", hour = hour, stamina = 90)
        state.mainQuestStage = 9
        state.inventory["玄市货单残页"] = 1
        return state
    }

    @Test
    fun exposureDependsOnTimeRouteNoiseAndCover() {
        val night = GameState(location = "临江府", hour = 23)
        val day = GameState(location = "临江府", hour = 10)
        assertTrue(
            Stealth.exposure(night, Stealth.Route.BACK_ALLEY) <
                Stealth.exposure(day, Stealth.Route.BACK_ALLEY)
        )
        assertTrue(
            Stealth.exposure(day, Stealth.Route.BACK_ALLEY) <
                Stealth.exposure(day, Stealth.Route.FRONT_GATE)
        )
        assertTrue(
            Stealth.exposure(day, Stealth.Route.FRONT_GATE) <
                Stealth.exposure(day, Stealth.Route.PRYING)
        )
        // Forest/temple cover conceals; a market exposes.
        val temple = GameState(location = "山中古观", hour = 10)
        val market = GameState(location = "集市", hour = 10)
        assertTrue(
            Stealth.exposure(temple, Stealth.Route.BACK_ALLEY) <
                Stealth.exposure(market, Stealth.Route.BACK_ALLEY)
        )
        // Existing alert raises exposure at that place only.
        day.alertLevel = 60
        day.alertLocation = "临江府"
        assertEquals(30, Stealth.exposure(day, Stealth.Route.BACK_ALLEY) -
            Stealth.exposure(GameState(location = "临江府", hour = 10), Stealth.Route.BACK_ALLEY))
        day.location = "柳溪镇"
        assertEquals(0, Stealth.alertAt(day, "柳溪镇"))
    }

    @Test
    fun resultThresholdsAreDeterministic() {
        assertEquals(Stealth.Result.CLEAN, Stealth.resultFor(0))
        assertEquals(Stealth.Result.CLEAN, Stealth.resultFor(49))
        assertEquals(Stealth.Result.SPOTTED, Stealth.resultFor(50))
        assertEquals(Stealth.Result.SPOTTED, Stealth.resultFor(74))
        assertEquals(Stealth.Result.CAUGHT, Stealth.resultFor(75))
        assertEquals(Stealth.Route.ROOF, Stealth.routeOf("屋顶潜入货仓"))
        assertEquals(Stealth.Route.BACK_ALLEY, Stealth.routeOf("潜入货仓走后巷"))
        assertEquals(Stealth.Route.PRYING, Stealth.routeOf("撬锁潜入货仓"))
    }

    @Test
    fun cleanNightInfiltrationGrantsExtraClueNoAlert() {
        val state = warehouseState(hour = 23)
        val outcome = WorldEngine.perform(state, "潜入货仓走后巷", seed = 3)
        assertTrue(outcome.message, outcome.success)
        assertEquals(MainQuestEngine.FINAL_STAGE, state.mainQuestStage)
        assertEquals(1, state.inventory["商行账本"])
        assertTrue(state.questClues.any { it.id == "inv_warehouse_names" })
        assertEquals(0, state.alertLevel)
    }

    @Test
    fun spottedInfiltrationStillSucceedsButRaisesAlert() {
        val state = warehouseState(hour = 10)
        val outcome = WorldEngine.perform(state, "屋顶潜入货仓", seed = 3)
        assertTrue(outcome.message, outcome.success)
        assertEquals(MainQuestEngine.FINAL_STAGE, state.mainQuestStage)
        assertEquals(1, state.inventory["商行账本"])
        assertTrue(state.questClues.none { it.id == "inv_warehouse_names" })
        assertTrue("alert=" + state.alertLevel, state.alertLevel in 15..25)
        assertEquals("临江府", state.alertLocation)
    }

    @Test
    fun caughtInfiltrationExpelsButNeverBlocksQuest() {
        val state = warehouseState(hour = 10)
        val healthBefore = state.health
        val caught = WorldEngine.perform(state, "撬锁潜入货仓", seed = 3)
        assertFalse(caught.message, caught.success)
        assertEquals(9, state.mainQuestStage)
        assertTrue("alert=" + state.alertLevel, state.alertLevel >= 35)
        assertTrue(state.questFailure.contains("戒心"))
        assertTrue(state.health < healthBefore)
        assertTrue(state.inventory["商行账本"] == null)
        // Negotiation remains open: failure is not a dead end.
        val negotiated = WorldEngine.perform(state, "出示货单交涉", seed = 4)
        assertTrue(negotiated.message, negotiated.success)
        assertEquals(MainQuestEngine.FINAL_STAGE, state.mainQuestStage)
    }

    @Test
    fun lockdownRefusesStealthOnlyNegotiationStaysOpen() {
        val state = warehouseState(hour = 23)
        state.alertLevel = 85
        state.alertLocation = "临江府"
        val refused = WorldEngine.perform(state, "潜入货仓走后巷", seed = 3)
        assertFalse(refused.success)
        assertEquals(0, refused.minutesSpent)
        assertEquals(9, state.mainQuestStage)
        val negotiated = WorldEngine.perform(state, "出示货单交涉", seed = 4)
        assertTrue(negotiated.message, negotiated.success)
        assertEquals(MainQuestEngine.FINAL_STAGE, state.mainQuestStage)
    }

    @Test
    fun templeInfiltrationUsesSameRules() {
        val night = GameState(location = "山中古观", hour = 23, stamina = 90)
        night.mainQuestStage = 5
        val clean = WorldEngine.perform(night, "潜入古观", seed = 3)
        assertTrue(clean.message, clean.success)
        assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, night.mainQuestStage)
        assertEquals(1, night.inventory["古观账册"])

        val day = GameState(location = "山中古观", hour = 10, stamina = 90)
        day.mainQuestStage = 5
        val caught = WorldEngine.perform(day, "撬锁潜入古观", seed = 3)
        assertFalse(caught.message, caught.success)
        assertEquals(5, day.mainQuestStage)
        // Talking still works after being caught.
        val talked = WorldEngine.perform(day, "敲门求见", seed = 4)
        assertTrue(talked.message, talked.success)
        assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, day.mainQuestStage)
    }

    @Test
    fun alertDecaysWithWorldTimeSplitInvariantly() {
        val single = GameState(location = "临江府", hour = 10)
        single.alertLevel = 60
        single.alertLocation = "临江府"
        WorldEngine.advanceMinutes(single, 240)
        assertEquals(40, single.alertLevel)

        val split = GameState(location = "临江府", hour = 10)
        split.alertLevel = 60
        split.alertLocation = "临江府"
        WorldEngine.advanceMinutes(split, 120)
        WorldEngine.advanceMinutes(split, 120)
        assertEquals(single.alertLevel, split.alertLevel)

        // Long rest clears alert and its location.
        WorldEngine.advanceMinutes(single, 60 * 24)
        assertEquals(0, single.alertLevel)
        assertEquals("", single.alertLocation)
    }

    @Test
    fun alertSurvivesSaveRoundTripAndOldSave() {
        val state = warehouseState(hour = 10)
        state.alertLevel = 45
        state.alertLocation = "临江府"
        val encoded = SaveCodec.encode(state)
        val restored = SaveCodec.decode(encoded).state
        assertEquals(45, restored.alertLevel)
        assertEquals("临江府", restored.alertLocation)
        // Old save without alert fields: no alert owed.
        val legacy = encoded - "alertLevel" - "alertLocation"
        val migrated = SaveCodec.decode(legacy).state
        assertEquals(0, migrated.alertLevel)
        assertEquals("", migrated.alertLocation)
        // Corrupt alert clamps instead of locking stealth forever.
        val corrupt = encoded + ("alertLevel" to "9999")
        assertEquals(100, SaveCodec.decode(corrupt).state.alertLevel)
        val garbage = encoded + ("alertLevel" to "garbage")
        assertEquals(0, SaveCodec.decode(garbage).state.alertLevel)
    }

    @Test
    fun genericStealthMoveReportsExposureAndAlert() {
        val state = GameState(location = "山林", hour = 23, stamina = 90)
        val outcome = WorldEngine.perform(state, "潜行移动", seed = 3)
        assertTrue(outcome.message, outcome.success)
        assertTrue(outcome.message, outcome.message.contains("暴露度"))
        assertTrue(outcome.message, outcome.message.contains("警戒"))
        assertEquals(0, state.alertLevel)
    }

    @Test
    fun staminaGateRefusesStealthWithoutCost() {
        val state = warehouseState(hour = 23)
        state.stamina = 5
        val refused = WorldEngine.perform(state, "屋顶潜入货仓", seed = 3)
        assertFalse(refused.success)
        assertEquals(30, refused.minutesSpent) // QA-02 体力不足强制喘息
        assertEquals(9, state.mainQuestStage)
        assertEquals(0, state.alertLevel)
    }

    @Test
    fun bulkyLoadOverflowOrNegativeNeverBypassesExposure() {
        // 脏档两件各15亿:旧Int sum回绕为负,bulky恒0;负件数
        // 抵正件亦绕。负重>12恒+5暴露,正常12件不加。
        val base = GameState(location = "临江府", hour = 10)
        base.inventory.clear()
        val light = GameState(location = "临江府", hour = 10)
        light.inventory.clear(); light.inventory["粗布衣衫"] = 12
        assertEquals(Stealth.exposure(base, Stealth.Route.BACK_ALLEY),
            Stealth.exposure(light, Stealth.Route.BACK_ALLEY))
        val heavy = GameState(location = "临江府", hour = 10)
        heavy.inventory.clear()
        heavy.inventory["铜镜"] = 1_500_000_000
        heavy.inventory["铁剑"] = 1_500_000_000
        assertEquals(5, Stealth.exposure(heavy, Stealth.Route.BACK_ALLEY) -
            Stealth.exposure(base, Stealth.Route.BACK_ALLEY))
        val offset = GameState(location = "临江府", hour = 10)
        offset.inventory.clear()
        offset.inventory["铜镜"] = 20; offset.inventory["脏件"] = -10
        assertEquals(5, Stealth.exposure(offset, Stealth.Route.BACK_ALLEY) -
            Stealth.exposure(base, Stealth.Route.BACK_ALLEY))
    }
}
