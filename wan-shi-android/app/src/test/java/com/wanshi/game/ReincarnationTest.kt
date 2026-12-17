package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 转世重生体系：记忆保留/新开局无记忆/魂穿投胎·夺舍/身穿。 */
class ReincarnationTest {

    private fun previousLife(): GameState {
        val previous = GameState(
            name = "沈长青", age = 88, silver = 5000, location = "青河县",
            cultivation = 500
        )
        previous.realmBreakthroughs = 3
        previous.techniques.add("yin_qi")
        previous.activeTechnique = "yin_qi"
        val vendor = previous.people.first { it.id == "npc_vendor" }
        Relationships.changePerson(previous, vendor, closenessDelta = 70)
        val scholar = previous.people.first { it.id == "npc_scholar" }
        Relationships.changePerson(previous, scholar, resentmentDelta = 60)
        previous.dead = true
        previous.deathSummary = Lifespan.lifeSummary(previous, "寿终")
        return previous
    }

    @Test fun freshStartHasNoMemory() {
        val fresh = GameState()
        assertEquals("fresh", fresh.rebirthPath)
        assertTrue(fresh.pastLifeMemories.isEmpty())
        assertEquals(0, fresh.memoryAwakening)
        assertTrue(Reincarnation.summary(fresh).contains("无前世记忆"))
        assertEquals(100, Reincarnation.memoryGainPercent(fresh))
    }

    @Test fun soulRebirthKeepsMemoryAndAwakensWithAge() {
        val previous = previousLife()
        val fresh = GameState()
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.SOUL_REBIRTH)
        assertEquals("soul_rebirth", fresh.rebirthPath)
        assertEquals(2, fresh.lifeNumber)
        assertEquals(12, fresh.age)
        assertEquals(55, fresh.memoryAwakening)
        assertTrue(fresh.silver < 100)
        assertTrue(fresh.location in Succession.BIRTHPLACES)
        // 记忆四类齐全：识人/功法/地点/恩怨。
        val kinds = Reincarnation.memories(fresh).map { it.kind }.toSet()
        assertTrue("person" in kinds)
        assertTrue("technique" in kinds)
        assertTrue("place" in kinds)
        assertTrue(Reincarnation.memoryOf(fresh, "place", "青河县") != null)
        // 记忆渐醒：跨年结算觉醒度爬升。
        val before = fresh.memoryAwakening
        fresh.age = 13
        fresh.day = 2
        Reincarnation.settleDay(fresh, crossedYear = true)
        assertTrue(fresh.memoryAwakening > before)
        fresh.age = 20
        for (d in 3..60) {
            fresh.day = d
            Reincarnation.settleDay(fresh, crossedYear = false)
        }
        assertEquals(100, fresh.memoryAwakening)
    }

    @Test fun memoryAffectsGameplay() {
        val previous = previousLife()
        val fresh = GameState()
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.SOUL_REBIRTH)
        fresh.memoryAwakening = 100
        // 功法记忆：修炼加成 + 重修免学费。
        assertEquals(115, Reincarnation.memoryGainPercent(fresh))
        val relearn = WorldEngine.perform(fresh, "重修引气诀")
        assertTrue(relearn.success)
        assertTrue("yin_qi" in fresh.techniques)
        // 地点记忆：去故地赶路省时。
        val familiar = Reincarnation.familiarRouteMinutes(fresh, "青河县", 180)
        assertTrue(familiar < 180)
        assertEquals(180, Reincarnation.familiarRouteMinutes(fresh, "北境边塞", 180))
        // 识人：认得出前世故人。
        val recognize = WorldEngine.perform(fresh, "认人周掌柜")
        assertTrue(recognize.message.contains("认出了周掌柜"))
        // 前世记忆指令可查。
        val summary = WorldEngine.perform(fresh, "前世记忆")
        assertTrue(summary.message.contains("魂穿·投胎"))
    }

    @Test fun possessionInheritsHostIdentityWithRejection() {
        val previous = previousLife()
        val fresh = GameState()
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.SOUL_POSSESSION)
        assertEquals("soul_possession", fresh.rebirthPath)
        assertTrue(fresh.hostIdentity.isNotBlank())
        assertTrue(fresh.name in previous.people.map { it.name })
        assertTrue(fresh.identityRegistered)
        assertEquals(85, fresh.memoryAwakening)
        assertTrue(fresh.soulRejection in 25..85)
        assertTrue(fresh.pastLifeMemories.isNotEmpty())
        // 稳固神魂压制排斥。
        val before = fresh.soulRejection
        val outcome = WorldEngine.perform(fresh, "稳固神魂")
        assertTrue(outcome.success)
        assertTrue(fresh.soulRejection < before)
        // 排斥过高日结反噬气血。
        fresh.soulRejection = 90
        fresh.health = 80
        fresh.day = 5
        val entries = Reincarnation.settleDay(fresh, crossedYear = false)
        assertTrue(entries.any { it.contains("排斥剧烈") })
        assertTrue(fresh.health < 80)
    }

    @Test fun mortalSoulPossessionRejectionHigher() {
        val mortal = GameState(name = "凡人甲", age = 30, location = "柳溪镇")
        mortal.dead = true
        val freshMortal = GameState()
        Lifespan.applyReincarnation(
            mortal, freshMortal, Reincarnation.Path.SOUL_POSSESSION)
        val previous = previousLife()
        val freshCultivator = GameState()
        Lifespan.applyReincarnation(
            previous, freshCultivator, Reincarnation.Path.SOUL_POSSESSION)
        assertTrue(freshMortal.soulRejection > freshCultivator.soulRejection)
    }

    @Test fun bodyCrossKeepsBodyButNoIdentityOrLanguage() {
        val previous = previousLife()
        previous.martialPower = 120
        previous.health = 77
        val fresh = GameState()
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.BODY_CROSS)
        assertEquals("body_cross", fresh.rebirthPath)
        assertEquals("沈长青", fresh.name)
        assertEquals(60, fresh.age)
        assertEquals(77, fresh.health)
        assertEquals(120, fresh.martialPower)
        assertEquals(100, fresh.memoryAwakening)
        assertFalse(fresh.identityRegistered)
        assertEquals(25, fresh.languageFamiliarity)
        assertEquals(0, fresh.silver)
        assertTrue(fresh.family.isEmpty())
        assertTrue(fresh.cultivation < previous.cultivation)
        // 言语不通办不了户籍；学本地话后攒钱可办。
        assertFalse(WorldEngine.perform(fresh, "办理户籍").success)
        repeat(8) { WorldEngine.perform(fresh, "学本地话") }
        assertTrue(fresh.languageFamiliarity >= 40)
        fresh.silver = 100
        assertTrue(WorldEngine.perform(fresh, "办理户籍").success)
        assertTrue(fresh.identityRegistered)
        assertEquals(70, fresh.silver)
    }

    @Test fun heirPathUnchangedAndNoPastLifeMemory() {
        val previous = previousLife()
        previous.children.add("沈承业~20~1~5~火")
        val fresh = GameState()
        Lifespan.applyReincarnation(previous, fresh)
        assertEquals("heir", fresh.rebirthPath)
        assertEquals("沈承业", fresh.name)
        assertTrue(fresh.pastLifeMemories.isEmpty())
        assertEquals(0, fresh.memoryAwakening)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val previous = previousLife()
        val fresh = GameState()
        Lifespan.applyReincarnation(
            previous, fresh, Reincarnation.Path.SOUL_POSSESSION)
        val restored = SaveCodec.decode(SaveCodec.encode(fresh)).state
        assertEquals("soul_possession", restored.rebirthPath)
        assertEquals(fresh.pastLifeMemories, restored.pastLifeMemories)
        assertEquals(fresh.memoryAwakening, restored.memoryAwakening)
        assertEquals(fresh.soulRejection, restored.soulRejection)
        assertEquals(fresh.hostIdentity, restored.hostIdentity)
        assertTrue(restored.identityRegistered)

        val body = GameState()
        Lifespan.applyReincarnation(
            previousLife(), body, Reincarnation.Path.BODY_CROSS)
        val bodyRestored = SaveCodec.decode(SaveCodec.encode(body)).state
        assertEquals("body_cross", bodyRestored.rebirthPath)
        assertFalse(bodyRestored.identityRegistered)
        assertEquals(25, bodyRestored.languageFamiliarity)
        assertTrue(bodyRestored.family.isEmpty())

        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertEquals("fresh", old.rebirthPath)
        assertTrue(old.pastLifeMemories.isEmpty())
        assertTrue(old.identityRegistered)
        assertEquals(100, old.languageFamiliarity)
    }
}
