package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.7 修仙成长与突破。 */
class CultivationTest {
    @Test fun realmLockedByBreakthroughNotRawCultivation() {
        val state = GameState()
        state.cultivation = 60
        assertEquals("凡人", Cultivation.realm(state).label)
        assertEquals("第12层圆满（可突破）", Cultivation.layerLabel(state))
    }

    @Test fun oldSaveDerivesRealmFromCultivation() {
        val encoded = SaveCodec.encode(GameState(cultivation = 160)).toMutableMap()
        encoded.remove("realmBreakthroughs")
        val restored = SaveCodec.decode(encoded).state
        assertEquals("筑基", Cultivation.realm(restored).label)
    }

    @Test fun aptitudeAndTechniqueScaleGain() {
        val cultivator = GameState(background = "落魄修士旁支")
        val farmer = GameState(background = "农户人家")
        assertTrue(Cultivation.aptitudePercent(cultivator) >
            Cultivation.aptitudePercent(farmer))
        val gainedC = Cultivation.gain(cultivator, 100)
        val gainedF = Cultivation.gain(farmer, 100)
        assertTrue(gainedC > gainedF)
        assertTrue(gainedF >= 50)
    }

    @Test fun consumePillDeductsAndGains() {
        val state = GameState()
        state.inventory["聚气散"] = 2
        val outcome = WorldEngine.perform(state, "服用聚气散")
        assertTrue(outcome.success)
        assertEquals(1, state.inventory["聚气散"])
        assertTrue(state.cultivation > 0)
    }

    @Test fun consumeMissingItemRejectedWithoutCost() {
        val state = GameState()
        val before = state.cultivation
        val outcome = WorldEngine.perform(state, "炼化下品灵石")
        assertFalse(outcome.success)
        assertEquals(before, state.cultivation)
    }

    @Test fun breakthroughRejectedWhenCultivationShort() {
        val state = GameState(location = "静室")
        state.inventory["聚气散"] = 1
        val outcome = Cultivation.breakthrough(state)
        assertFalse(outcome.success)
        assertEquals(1, state.inventory["聚气散"])
        assertEquals(0, state.realmBreakthroughs)
    }

    @Test fun breakthroughRejectedAtMundaneLocation() {
        val state = GameState(location = "集市")
        state.cultivation = 60
        state.inventory["聚气散"] = 1
        val rejection = Cultivation.breakthroughRejection(state)
        assertTrue(rejection!!.contains("灵气"))
        assertEquals(1, state.inventory["聚气散"])
    }

    @Test fun breakthroughChanceDeterministicAndBounded() {
        val state = GameState(location = "静室", health = 90)
        state.cultivation = 80
        val chance = Cultivation.breakthroughChance(state)
        assertEquals(chance, Cultivation.breakthroughChance(state))
        assertTrue(chance in 15..95)
    }

    @Test fun breakthroughSettlesOnceWithCooldown() {
        val state = GameState(location = "静室", health = 100)
        state.cultivation = 500
        state.inventory["聚气散"] = 3
        state.inventory["下品灵石"] = 5
        val outcome = Cultivation.breakthrough(state)
        // Either success (realm up) or failure (injury + rollback);
        // both consume the cost and start the cooldown.
        assertEquals(1, state.breakthroughAttempts)
        if (outcome.success) {
            assertEquals(1, state.realmBreakthroughs)
            assertEquals("炼气", Cultivation.realm(state).label)
        } else {
            assertTrue(state.injuryLevel > 0)
            assertTrue(state.cultivation < 500)
        }
        val again = Cultivation.breakthrough(state)
        assertFalse(again.success)
        assertTrue(again.message.contains("一月") || again.message.contains("伤"))
    }

    @Test fun breakthroughExtendsLifespanAndRaisesRespect() {
        val state = GameState(location = "静室", health = 100)
        state.cultivation = 500
        state.inventory["聚气散"] = 1
        val lifespanBefore = Lifespan.lifespanYears(state)
        Relationships.ensure(state)
        val respectBefore = Relationships.ofPerson(
            state, state.people.first { it.id == "npc_cultivator" }).respect
        val outcome = Cultivation.breakthrough(state)
        if (outcome.success) {
            assertTrue(Lifespan.lifespanYears(state) > lifespanBefore)
            val respectAfter = Relationships.ofPerson(
                state, state.people.first { it.id == "npc_cultivator" }).respect
            assertTrue(respectAfter > respectBefore)
        }
    }

    @Test fun realmChainMatchesUserSetting() {
        // 设定原文：凡人/武道->炼气->筑基->结丹->元婴->化神->
        // 炼虚->合体->大乘->渡劫/飞升，每境 12 层。
        assertEquals(
            listOf("凡人", "炼气", "筑基", "结丹", "元婴",
                "化神", "炼虚", "合体", "大乘", "渡劫"),
            Lifespan.REALMS.map { it.label })
        assertEquals(12, Lifespan.LAYERS_PER_REALM)
    }

    @Test fun twelveLayersWithinRealm() {
        val state = GameState()
        state.realmBreakthroughs = 1
        state.cultivation = 50
        assertEquals(1, Cultivation.layer(state))
        state.cultivation = 100
        assertEquals(7, Cultivation.layer(state))
        state.cultivation = 149
        assertEquals(12, Cultivation.layer(state))
        state.cultivation = 150
        assertEquals("第12层圆满（可突破）", Cultivation.layerLabel(state))
    }

    @Test fun lifespanCapsMatchSetting() {
        val state = GameState()
        val base = Lifespan.lifespanYears(state)
        state.realmBreakthroughs = 4
        // 元婴寿元上限 1100（凡人修仙传尺度，基础中值 90 + 1010）。
        assertEquals(base + 1010, Lifespan.lifespanYears(state))
        state.realmBreakthroughs = 9
        assertTrue(Lifespan.lifespanYears(state) > 30000)
    }

    @Test fun spiritRootGradesFourteenAndDeterministic() {
        assertEquals(14, Cultivation.ROOT_GRADES.size)
        assertEquals("残灵根", Cultivation.ROOT_GRADES.first())
        assertEquals("太初道根", Cultivation.ROOT_GRADES.last())
        val state = GameState()
        assertEquals(Cultivation.spiritRoot(state),
            Cultivation.spiritRoot(state))
        assertTrue(Cultivation.spiritRootText(state).contains("灵根"))
        assertTrue(Cultivation.aptitudePercent(state) in 70..140)
    }

    @Test fun breakthroughBeyondNascentSoulHasCost() {
        assertEquals("极品灵石×1", Cultivation.costText(6))
        assertEquals("极品灵石×10", Cultivation.costText(9))
        val state = GameState(location = "静室", health = 100)
        state.realmBreakthroughs = 4
        state.cultivation = 2600
        val rejection = Cultivation.breakthroughRejection(state)
        assertTrue(rejection!!.contains("上品灵石"))
    }

    @Test fun oldSaveRealmIndexThreeIsCoreFormation() {
        val state = GameState()
        state.realmBreakthroughs = 3
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("结丹", Cultivation.realm(restored).label)
    }

    @Test fun saveRoundTripKeepsRealmState() {
        val state = GameState()
        state.cultivation = 60
        state.realmBreakthroughs = 1
        state.breakthroughAttempts = 2
        state.lastBreakthroughDay = 123L
        state.sectInvitation = true
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(1, restored.realmBreakthroughs)
        assertEquals(2, restored.breakthroughAttempts)
        assertEquals(123L, restored.lastBreakthroughDay)
        assertTrue(restored.sectInvitation)
    }
}
