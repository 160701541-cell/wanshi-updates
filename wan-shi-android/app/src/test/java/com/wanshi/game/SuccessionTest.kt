package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.23 后代继承/绝代新档 + 灵根遗传。 */
class SuccessionTest {
    @Test fun marryAndBearChildWithRoot() {
        val state = GameState(location = "集市", hour = 10, silver = 500)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        Relationships.changePerson(state, vendor, closenessDelta = 80)
        assertTrue(WorldEngine.perform(state, "成婚周掌柜").success)
        assertEquals("周掌柜", state.spouseName)
        assertTrue(WorldEngine.perform(state, "添丁").success)
        val kids = Succession.children(state)
        assertEquals(1, kids.size)
        assertTrue(kids[0].rootGrade in 0..13)
        assertTrue(kids[0].rootElement.isNotBlank())
        // 同年不可再添丁。
        assertFalse(WorldEngine.perform(state, "添丁").success)
    }

    @Test fun inheritanceGradeDistributionBoundaries() {
        // 双亲高品：后代品阶整体高于双亲凡人。
        val highAvg = (0..999).map { Succession.inheritGrade(8, 8, it) }
            .average()
        val lowAvg = (0..999).map { Succession.inheritGrade(1, 1, it) }
            .average()
        val mixedAvg = (0..999).map { Succession.inheritGrade(8, 1, it) }
            .average()
        assertTrue(highAvg > mixedAvg)
        assertTrue(mixedAvg > lowAvg)
        // 稀有度衰减：双亲高品后代太初级仍极稀有。
        val topCount = (0..999).count { Succession.inheritGrade(8, 8, it) >= 11 }
        assertTrue(topCount <= 5)
        // 双亲有灵根后代大概率有灵根（>=凡品）。
        val rooted = (0..999).count { Succession.inheritGrade(5, 5, it) >= 3 }
        assertTrue(rooted > 700)
    }

    @Test fun elementInheritanceTendencyAndMutation() {
        val fromA = (0..999).count {
            Succession.inheritElement("火", "水", it) == "火"
        }
        assertTrue(fromA > 350)
        val mutated = (0..999).count {
            Succession.inheritElement("火", "水", it) in listOf("风", "雷", "冰")
        }
        assertTrue(mutated in 1..80)
    }

    @Test fun childInheritsOnDeath() {
        val previous = GameState(name = "沈长青", silver = 1000,
            location = "临江府")
        previous.children.add("沈承业~20~1~5~火")
        previous.dynastyName = "大雍"
        val fresh = GameState()
        val text = Succession.settleDeath(previous, fresh)
        assertTrue(text.contains("后代继承"))
        assertEquals("沈承业", fresh.name)
        assertEquals(20, fresh.age)
        assertEquals("临江府", fresh.location)
        // 遗产上限+遗产税后到手，不全额。
        assertTrue(fresh.silver < 1000)
        assertTrue(fresh.silver > 100)
        assertEquals("大雍", fresh.dynastyName)
    }

    @Test fun extinctLineNewArchiveRandomBirth() {
        val previous = GameState(name = "沈长青", silver = 5000,
            location = "柳溪镇")
        previous.children.add("沈承业~20~0~5~火")
        previous.dynastyName = "大雍"
        previous.hazardWar = 55
        val fresh = GameState()
        val text = Succession.settleDeath(previous, fresh)
        assertTrue(text.contains("绝代新档"))
        assertTrue(fresh.location in Succession.BIRTHPLACES)
        assertTrue(fresh.background in Succession.ORIGINS)
        assertEquals(30, fresh.silver)
        // 世界延续：朝代/隐患不重置。
        assertEquals("大雍", fresh.dynastyName)
        assertEquals(55, fresh.hazardWar)
        assertTrue(fresh.journal.any { it.contains("绝代新档") })
    }

    @Test fun revengeMarkCarriesAcrossLives() {
        val previous = GameState(name = "沈长青")
        previous.children.add("沈承业~18~1~4~木")
        val enemy = previous.people.first { it.id == "npc_vendor" }
        Relationships.changePerson(previous, enemy, resentmentDelta = 60)
        val fresh = GameState()
        Succession.settleDeath(previous, fresh)
        assertTrue(fresh.karmaMarks.any { it.contains("血仇未报") })
    }

    @Test fun childrenAgeAndDanger() {
        val state = GameState()
        state.children.add("沈承业~10~1~4~木")
        Succession.settleYear(state)
        assertEquals(11, Succession.children(state)[0].age)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState()
        state.spouseName = "周掌柜"
        state.children.add("沈承业~3~1~6~雷")
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals("周掌柜", restored.spouseName)
        assertEquals(6, Succession.children(restored)[0].rootGrade)
        assertEquals("雷", Succession.children(restored)[0].rootElement)
        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertEquals("", old.spouseName)
        assertTrue(old.children.isEmpty())
    }
}
