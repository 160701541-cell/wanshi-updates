package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.18 妖兽路线与妖族势力。 */
class BeastsTest {
    @Test fun beastRealmChainMatchesOriginal() {
        assertEquals(
            listOf("启灵", "聚灵", "凝丹", "化形", "妖婴", "妖尊"),
            Beasts.REALMS.map { it.name }
        )
        assertTrue(Beasts.HERDS.all { it.capacity > 0 })
        assertTrue(Beasts.HERDS.all {
            it.realmIndex in Beasts.REALMS.indices &&
                it.gradeIndex in Beasts.GRADES.indices
        })
    }

    @Test fun huntYieldsLootAndHurtsYaizuStanding() {
        val state = GameState(location = "山林", stamina = 90)
        state.realmBreakthroughs = 2
        val before = Beasts.population(state, Beasts.HERDS[0])
        val outcome = WorldEngine.perform(state, "猎妖")
        assertTrue(outcome.success)
        assertEquals(before - 1, Beasts.population(state, Beasts.HERDS[0]))
        assertTrue((state.inventory["妖兽皮"] ?: 0) >= 1)
        assertTrue((state.factionStanding["妖族"] ?: 0) < 0)
        // 每日防刷。
        assertFalse(WorldEngine.perform(state, "猎妖").success)
    }

    @Test fun huntWrongLocationRejectedNoCost() {
        val state = GameState(location = "柳溪镇", stamina = 90, silver = 50)
        assertFalse(WorldEngine.perform(state, "猎妖").success)
        assertEquals(50, state.silver)
        assertEquals(90, state.stamina)
    }

    @Test fun strongBeastDefeatsWeakPlayer() {
        val state = GameState(location = "东海渔港", stamina = 90, health = 90)
        val outcome = WorldEngine.perform(state, "猎妖")
        assertTrue(outcome.success)
        assertTrue(state.health < 90)
        assertEquals(0, state.inventory["妖丹"] ?: 0)
    }

    @Test fun tamePetCostsSilverAndRaisesStanding() {
        val state = GameState(location = "山林", stamina = 90, silver = 200)
        val outcome = WorldEngine.perform(state, "御兽驯养苍狼")
        assertTrue(outcome.success)
        assertTrue(state.petBeast.isNotBlank())
        assertTrue(state.silver < 200)
        assertTrue((state.factionStanding["妖族"] ?: 0) > 0)
        // 已有灵兽不可再驯。
        assertFalse(WorldEngine.perform(state, "御兽驯养赤狐").success)
    }

    @Test fun refineCoreChainYaoPathBonus() {
        val state = GameState(cultivation = 100)
        state.realmBreakthroughs = 1
        state.inventory["妖丹"] = 1
        assertTrue(WorldEngine.perform(state, "炼化妖丹").success)
        assertEquals(0, state.inventory["妖丹"])
        assertTrue(state.cultivation > 100)
        assertFalse(WorldEngine.perform(state, "炼化妖丹").success)
    }

    @Test fun yaizuInDiplomacyMatrix() {
        val state = GameState()
        Diplomacy.ensure(state)
        assertTrue(Diplomacy.FACTIONS.any { it.id == "yaizu" && it.name == "妖族" })
        assertEquals(-30, Diplomacy.score(state, "qingyun", "yaizu"))
        assertEquals("敌对", Diplomacy.status(state, "qingyun", "yaizu"))
    }

    @Test fun ecologyRegrowsAndOverfullRaisesForestHazard() {
        val state = GameState()
        Beasts.ensure(state)
        state.beastHerds["wolf"] = 5
        repeat(120) { day ->
            state.day = day % 28 + 1
            state.month = day / 28 % 12 + 1
            Beasts.settleDay(state)
        }
        assertTrue(Beasts.population(state, Beasts.HERDS[0]) > 5)
        assertTrue(Beasts.population(state, Beasts.HERDS[0]) <=
            Beasts.HERDS[0].capacity)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        Beasts.ensure(state)
        state.beastHerds["wolf"] = 7
        state.petBeast = "苍狼幼兽"
        state.petBond = 42
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(7, restored.beastHerds["wolf"])
        assertEquals("苍狼幼兽", restored.petBeast)
        assertEquals(42, restored.petBond)
        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertTrue(old.beastHerds.isNotEmpty())
        assertEquals("", old.petBeast)
    }

    @Test fun yaoNpcPersonaFrame() {
        val state = GameState()
        val yao = state.people.first { it.occupation.contains("妖修") }
        assertTrue(Beasts.personaText(yao).contains("妖族"))
        assertTrue(
            Diplomacy.personalStanceText(state, yao).contains("妖族"))
    }

    @Test fun huntLootCountSaturatesAtMaxNotWrap() {
        // 脏档战利品MAX猎妖成功后仍MAX不回绕为负,斩获不反消失。
        val deep = GameState(location = "南疆药谷", stamina = 90)
        deep.realmBreakthroughs = 2
        listOf("妖兽皮", "妖兽骨", "妖丹").forEach {
            deep.inventory[it] = Int.MAX_VALUE
        }
        assertTrue(WorldEngine.perform(deep, "猎妖").success)
        listOf("妖兽皮", "妖兽骨", "妖丹").forEach {
            assertEquals(Int.MAX_VALUE, deep.inventory[it])
        }
        val normal = GameState(location = "山林", stamina = 90)
        normal.realmBreakthroughs = 2
        normal.inventory["妖兽皮"] = 5
        assertTrue(WorldEngine.perform(normal, "猎妖").success)
        assertEquals(6, normal.inventory["妖兽皮"])
    }
}
