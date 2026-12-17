package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CourtTest {

    @Test fun imperialPathFromScholarToEmperor() {
        val s = GameState(background = "读书人家", examRank = 3, reputation = 80)
        Origins.applyTo(s)
        s.examRank = 3; s.reputation = 80
        assertTrue(WorldEngine.perform(s, "入仕", seed = 1).success)
        assertEquals(1, s.courtRank)
        // 上朝积累政绩晋升。
        s.merit = 300
        s.day = 2
        WorldEngine.perform(s, "上朝", seed = 2)
        assertTrue(s.courtRank >= 2)
        s.courtRank = 5; s.merit = 450
        assertTrue(WorldEngine.perform(s, "封王", seed = 3).success)
        assertEquals(6, s.courtRank)
        assertEquals("临江府", s.fief)
        // 摄政需势力+国运衰微。
        s.territories += "test"; s.territories += "test2"
        s.armyUnits += "步兵:100"
        s.nationalFortune = 40
        assertTrue(WorldEngine.perform(s, "摄政", seed = 4).success)
        assertEquals(7, s.courtRank)
        // 称帝需民心+国运<35。
        s.nationalFortune = 30
        val out = WorldEngine.perform(s, "称帝", seed = 5)
        assertTrue(out.success)
        assertEquals(8, s.courtRank)
        assertEquals("皇帝", Court.rankLabel(s))
    }

    @Test fun royalOriginsStartNearPower() {
        val royal = GameState(background = "皇室宗亲")
        Origins.applyTo(royal)
        assertEquals(3, royal.courtRank)
        assertEquals(StartPools.Rarity.PRISMATIC, StartPools.rarityOf("皇室宗亲"))
        val prince = GameState(background = "王府子弟")
        Origins.applyTo(prince)
        assertEquals(2, prince.courtRank)
        // 白身不能直接称帝，路径明示。
        val commoner = GameState(background = "农户人家")
        val out = WorldEngine.perform(commoner, "称帝", seed = 1)
        assertTrue(!out.success)
        assertTrue(out.message.contains("科举入仕"))
        assertTrue(Court.nextRequirement(commoner).contains("秀才"))
    }

    @Test fun courtSaveRoundTrip() {
        val s = GameState(courtRank = 6, merit = 500, fief = "临江府")
        val decoded = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(6, decoded.courtRank)
        assertEquals(500, decoded.merit)
        assertEquals("临江府", decoded.fief)
    }
}
