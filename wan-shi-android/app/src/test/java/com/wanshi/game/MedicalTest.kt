package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 伤病医疗深化：分级/症状/路径/费用疗程/后遗症/照料/地区水平/死因。 */
class MedicalTest {

    @Test
    fun legacyFieldsReconcileIntoConditions() {
        val state = GameState()
        state.playerIllness = 2
        state.injuryLevel = 3
        val list = Medical.conditions(state)
        assertEquals(2, list.size)
        assertTrue(list.any { it.kind == Medical.Kind.COLD && it.severity == 2 })
        assertTrue(list.any { it.kind == Medical.Kind.HEAVY_WOUND })
        assertTrue(Medical.symptom(state).contains("卧床"))
        // 旧系统降级同步实体
        state.injuryLevel = 1
        assertEquals(1, Medical.conditions(state)
            .first { it.kind.injury }.severity)
    }

    @Test
    fun afflictGradesAndSymptomsVisible() {
        val state = GameState()
        Medical.afflict(state, Medical.Kind.FRACTURE, 2, "坠马")
        assertEquals(2, state.injuryLevel)
        assertTrue(Medical.summary(state).contains("骨折"))
        assertTrue(Medical.symptom(state).contains("佝偻"))
        Medical.afflict(state, Medical.Kind.POISON, 3, "误食毒菇")
        assertEquals(2, state.playerIllness) // 旧字段封顶2
        assertTrue(Medical.symptom(state).contains("卧床"))
    }

    @Test
    fun clinicCourseCostAndRegionalLevel() {
        val poor = GameState(location = "山林", silver = 500)
        Medical.afflict(poor, Medical.Kind.FRACTURE, 2)
        assertEquals(1, Medical.medicalLevel(poor))
        assertFalse(WorldEngine.perform(poor, "看病", seed = 1).success)
        val valley = GameState(location = "南疆药谷", silver = 500)
        Medical.afflict(valley, Medical.Kind.FRACTURE, 2)
        assertTrue(Medical.medicalLevel(valley) >= 5)
        val before = valley.silver
        assertTrue(WorldEngine.perform(valley, "看病", seed = 1).success)
        assertTrue(valley.silver < before)
        assertTrue(Medical.conditions(valley).first().courseLeft > 0)
    }

    @Test
    fun acupunctureZeroEffectRefusedNotCharged() {
        // 病程下限+疗程已满:再针零效果,拒绝不收银。
        val state = GameState(location = "医馆", silver = 200, stamina = 90)
        state.injuryLevel = 1
        state.medicalConditions.add(
            Medical.Condition(Medical.Kind.LIGHT_WOUND, 1, 1, 2).encode())
        assertFalse(WorldEngine.perform(state, "针灸", seed = 1).success)
        assertEquals(200, state.silver)
        // 病程未至下限:照常针灸扣费缩病程。
        state.medicalConditions.clear()
        state.medicalConditions.add(
            Medical.Condition(Medical.Kind.LIGHT_WOUND, 1, 5, 2).encode())
        assertTrue(WorldEngine.perform(state, "针灸", seed = 1).success)
        assertEquals(185, state.silver)
        assertEquals(3, Medical.conditions(state).first().daysLeft)
    }

    @Test
    fun medicineAcupunctureSelfHealAndFamilyCare() {
        val state = GameState(location = "医馆", silver = 200, stamina = 90)
        Medical.afflict(state, Medical.Kind.POISON, 2)
        state.inventory["解毒丹"] = 1
        assertTrue(WorldEngine.perform(state, "解毒", seed = 1).success)
        assertTrue(Medical.conditions(state).none { it.kind == Medical.Kind.POISON })

        Medical.afflict(state, Medical.Kind.INTERNAL, 2)
        assertTrue(WorldEngine.perform(state, "针灸", seed = 1).success)
        assertTrue(WorldEngine.perform(state, "调息疗伤", seed = 1).success)
        assertTrue(WorldEngine.perform(state, "请家人照料", seed = 1).success)
        assertFalse(WorldEngine.perform(state, "请家人照料", seed = 1).success)
    }

    @Test
    fun immortalDoctorCuresChronicAndDisability() {
        val state = GameState(location = "修仙坊市", silver = 600)
        Medical.afflict(state, Medical.Kind.CHRONIC, 3)
        state.disability = 2
        assertTrue(WorldEngine.perform(state, "求仙医", seed = 1).success)
        assertTrue(Medical.conditions(state).isEmpty())
        assertEquals(1, state.disability)
        val mortal = GameState(location = "柳溪镇", silver = 9999)
        Medical.afflict(mortal, Medical.Kind.CHRONIC, 2)
        assertFalse(WorldEngine.perform(mortal, "求仙医", seed = 1).success)
    }

    @Test
    fun dailyProgressionSequelaeAndChronicCycle() {
        val state = GameState(health = 90)
        Medical.afflict(state, Medical.Kind.LIGHT_WOUND, 1)
        Medical.conditions(state).first().daysLeft = 1
        // 直接改实体需回写：用 settleDay 前先同步编码
        val c = Medical.conditions(state).first()
        state.medicalConditions.clear()
        state.medicalConditions.add(c.copy(daysLeft = 1).encode())
        val events = Medical.settleDay(state)
        assertTrue(events.any { it.contains("痊愈") })
        assertTrue(Medical.conditions(state).isEmpty())
        assertEquals(0, state.injuryLevel)
    }

    @Test
    fun detailedDeathCauseAndStats() {
        val state = GameState(health = 0)
        Medical.afflict(state, Medical.Kind.PLAGUE, 3)
        assertEquals("时疫不治", Lifespan.deathCause(state))
        Lifespan.checkDeath(state)
        assertEquals(1, state.deathCauseStats["时疫不治"])
        assertTrue(Medical.deathStatsText(state).contains("时疫不治×1"))
    }

    @Test
    fun saveRoundTripMedicalFields() {
        val state = GameState()
        Medical.afflict(state, Medical.Kind.INTERNAL, 2, "比武")
        state.disability = 1
        state.deathCauseStats["重伤不治"] = 2
        val decoded = SaveCodec.decode(SaveCodec.encode(state)).state
        assertTrue(Medical.conditions(decoded)
            .any { it.kind == Medical.Kind.INTERNAL && it.origin == "比武" })
        assertEquals(1, decoded.disability)
        assertEquals(2, decoded.deathCauseStats["重伤不治"])
        // 旧档无医疗字段默认康健
        val old = SaveCodec.encode(GameState()).toMutableMap()
        old.remove("medicalConditions"); old.remove("disability")
        old.remove("deathCauseStats"); old.remove("saveChecksum")
        val oldState = SaveCodec.decode(old).state
        assertTrue(Medical.conditions(oldState).isEmpty())
    }
}
