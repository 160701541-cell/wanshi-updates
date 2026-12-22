package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.13 武道线（金庸语境）与体修线（设定原文），寿元对齐凡人修仙传。 */
class MartialTest {
    @Test fun martialChainJinYongStyle() {
        assertEquals(
            listOf("不入流", "三流", "二流", "一流", "绝顶", "宗师", "先天"),
            Martial.MARTIAL_REALMS.map { it.label }
        )
        assertEquals(
            listOf("未锻体", "锻皮", "炼筋", "淬骨", "换血", "通脉",
                "先天", "宗师", "大宗师", "陆地神仙"),
            Martial.BODY_STAGES.map { it.label }
        )
    }

    @Test fun lifespanAlignedToFanrenScale() {
        val mortal = Lifespan.lifespanYears(GameState())
        assertTrue(mortal in 82..98)
        val qi = GameState(); qi.realmBreakthroughs = 1
        assertTrue(Lifespan.lifespanYears(qi) in 112..128)
        val foundation = GameState(); foundation.realmBreakthroughs = 2
        assertTrue(Lifespan.lifespanYears(foundation) in 222..238)
        val core = GameState(); core.realmBreakthroughs = 3
        assertTrue(Lifespan.lifespanYears(core) in 512..528)
        val nascent = GameState(); nascent.realmBreakthroughs = 4
        assertTrue(Lifespan.lifespanYears(nascent) in 1092..1108)
        val spirit = GameState(); spirit.realmBreakthroughs = 5
        assertTrue(Lifespan.lifespanYears(spirit) in 2192..2208)
    }

    @Test fun trainMartialHunterAptitude() {
        val hunter = GameState(background = "猎户人家", stamina = 90)
        val scholar = GameState(background = "读书人家", stamina = 90)
        assertTrue(WorldEngine.perform(hunter, "习武").success)
        assertTrue(WorldEngine.perform(scholar, "习武").success)
        assertTrue(hunter.martialPower > scholar.martialPower)
        assertEquals("不入流", Martial.martialRealm(hunter).label)
    }

    @Test fun martialBreakthroughGateAndSuccess() {
        val state = GameState(background = "猎户人家", health = 100)
        val blocked = WorldEngine.perform(state, "突破武道")
        assertFalse(blocked.success)
        assertEquals(0, state.martialBreakthroughs)
        state.martialPower = 500
        var tries = 0
        while (state.martialBreakthroughs == 0 && tries < 10) {
            state.health = 100; state.injuryLevel = 0
            state.martialPower = 500
            WorldEngine.perform(state, "突破武道")
            tries++
        }
        assertEquals(1, state.martialBreakthroughs)
        assertEquals("三流", Martial.martialRealm(state).label)
        assertTrue(state.journal.any { it.contains("武道突破") })
    }

    @Test fun bodyTrainingAndBreakthroughConsumesSupply() {
        val state = GameState(background = "猎户人家", stamina = 90, health = 100)
        assertTrue(WorldEngine.perform(state, "锻体").success)
        assertTrue(state.bodyPower > 0)
        state.bodyPower = 500
        // 无补给拒绝且不进阶。
        val blocked = WorldEngine.perform(state, "突破体修")
        assertFalse(blocked.success)
        assertEquals(0, state.bodyBreakthroughs)
        state.inventory["淬体丹"] = 3
        var tries = 0
        while (state.bodyBreakthroughs == 0 && tries < 3) {
            state.health = 100; state.injuryLevel = 0; state.bodyPower = 500
            WorldEngine.perform(state, "突破体修")
            tries++
        }
        assertEquals(1, state.bodyBreakthroughs)
        assertEquals("锻皮", Martial.bodyStage(state).label)
        assertTrue((state.inventory["淬体丹"] ?: 0) < 3)
    }

    @Test fun martialBodyBoostCombatStaminaLifespan() {
        val plain = GameState()
        val trained = GameState()
        trained.martialBreakthroughs = 4 // 绝顶
        trained.bodyBreakthroughs = 5 // 通脉
        assertTrue(Combat.playerAttack(trained) > Combat.playerAttack(plain))
        assertTrue(Combat.playerDefence(trained) > Combat.playerDefence(plain))
        assertTrue(Combat.playerSpeed(trained) > Combat.playerSpeed(plain))
        assertTrue(LifeCycle.staminaCap(trained) > LifeCycle.staminaCap(plain))
        // 寿元取三线最高：绝顶上限 200。
        assertTrue(Lifespan.lifespanYears(trained) in 192..208)
        // 与灵修兼修不叠加：结丹 520 档覆盖武道档。
        trained.realmBreakthroughs = 3
        assertTrue(Lifespan.lifespanYears(trained) in 512..528)
    }

    @Test fun layersTwelvePerRealm() {
        val state = GameState()
        state.martialPower = 19
        assertTrue(Martial.martialLayer(state) in 1..12)
        state.martialBreakthroughs = 1
        state.martialPower = 59
        assertEquals(12, Martial.martialLayer(state))
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.martialPower = 123; state.martialBreakthroughs = 2
        state.bodyPower = 45; state.bodyBreakthroughs = 1
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(123, restored.martialPower)
        assertEquals(2, restored.martialBreakthroughs)
        assertEquals(45, restored.bodyPower)
        assertEquals(1, restored.bodyBreakthroughs)
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("martialPower", "martialBreakthroughs", "martialAttempts",
            "bodyPower", "bodyBreakthroughs", "bodyAttempts")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertEquals(0, old.martialPower)
        assertEquals("不入流", Martial.martialRealm(old).label)
        assertEquals("未锻体", Martial.bodyStage(old).label)
    }

    @Test fun trainPowerSaturatesAtMaxNotWrap() {
        // 猎户gained=7:脏档MAX习武/锻体仍MAX不回绕为负,
        // MAX-6饱和、MAX-7恰满、正常0->7,两线同式整处清。
        fun martial(power: Int): Int {
            val state = GameState(background = "猎户人家", stamina = 90)
            state.martialPower = power
            assertTrue(Martial.trainMartial(state).success)
            return state.martialPower
        }
        fun body(power: Int): Int {
            val state = GameState(background = "猎户人家", stamina = 90)
            state.bodyPower = power
            assertTrue(Martial.bodyCommand(state, "锻体").success)
            return state.bodyPower
        }
        assertEquals(Int.MAX_VALUE, martial(Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, martial(Int.MAX_VALUE - 6))
        assertEquals(Int.MAX_VALUE, martial(Int.MAX_VALUE - 7))
        assertEquals(7, martial(0))
        assertEquals(Int.MAX_VALUE, body(Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, body(Int.MAX_VALUE - 6))
        assertEquals(Int.MAX_VALUE, body(Int.MAX_VALUE - 7))
        assertEquals(7, body(0))
    }
}
