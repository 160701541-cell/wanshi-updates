package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CivilizationTest {

    @Test fun sectPromotionLadder() {
        val s = GameState(sectId = "qingyun", realmBreakthroughs = 1,
            sectContribution = 60)
        assertTrue(WorldEngine.perform(s, "宗门晋升", seed = 1).success)
        assertEquals(1, s.sectRank)
        // 长老需筑基+贡献200，未达被拦并明示。
        val blocked = WorldEngine.perform(s, "宗门晋升", seed = 2)
        assertFalse(blocked.success)
        assertTrue(blocked.message.contains("长老"))
        s.realmBreakthroughs = 5; s.sectContribution = 2000; s.reputation = 90
        repeat(4) { WorldEngine.perform(s, "宗门晋升", seed = 10 + it) }
        assertEquals(5, s.sectRank)
        assertEquals("仙盟盟主", Civilization.sectRankLabel(s))
    }

    @Test fun immortalLawsNeedLeader() {
        val disciple = GameState(sectId = "qingyun")
        assertFalse(WorldEngine.perform(disciple, "颁布仙律禁杀令", seed = 1).success)
        val master = GameState(sectId = "qingyun", reputation = 50)
        master.sectRank = 4
        assertTrue(WorldEngine.perform(master, "颁布仙律禁杀令", seed = 2).success)
        assertTrue("no_kill" in master.immortalLaws)
        assertTrue(master.reputation > 50)
        assertTrue(WorldEngine.perform(master, "颁布仙律征伐令", seed = 3).success)
        assertTrue(master.hazardSectWar >= 30)
    }

    @Test fun researchProgressAndBreakthrough() {
        val s = GameState(silver = 5000, literacy = 50)
        var leveled = false
        for (day in 1..10) {
            s.day = day
            WorldEngine.perform(s, "研究农具改良", seed = day)
            if (Civilization.researchLevel(s, "farm_tools") >= 1) {
                leveled = true; break
            }
        }
        assertTrue(leveled)
        assertTrue(s.grainStock >= 100)
    }

    @Test fun researchPrerequisiteAndCost() {
        val s = GameState(silver = 5000)
        val blocked = WorldEngine.perform(s, "研究火药火器", seed = 1)
        assertFalse(blocked.success)
        assertTrue(blocked.message.contains("冶铁"))
        val poor = GameState(silver = 10)
        assertFalse(WorldEngine.perform(poor, "研究农具改良", seed = 2).success)
    }

    @Test fun eraAdvancesWithTech() {
        val s = GameState()
        assertEquals("农耕时代", Civilization.era(s))
        s.researchLevels["iron"] = 3; s.researchLevels["farm_tools"] = 2
        assertEquals("铁器时代", Civilization.era(s))
        s.researchLevels["gunpowder"] = 5; s.researchLevels["navigation"] = 5
        s.researchLevels["printing"] = 5
        assertEquals("航海时代", Civilization.era(s))
    }

    @Test fun cultivationResearchLine() {
        val s = GameState(silver = 5000, realmBreakthroughs = 3)
        val before = s.cultivation
        var leveled = false
        for (day in 1..10) {
            s.day = day
            WorldEngine.perform(s, "研究功法研发", seed = day * 3)
            if (Civilization.researchLevel(s, "technique_dev") >= 1) {
                leveled = true; break
            }
        }
        assertTrue(leveled)
        assertTrue(s.cultivation > before)
    }
}
