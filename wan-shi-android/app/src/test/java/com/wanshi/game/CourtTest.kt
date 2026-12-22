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

    @Test fun governFiefOncePerDay() {
        // 旧版必FAIL：无日限同日刷20次全成功、入账3000（声誉50单次150）。
        val s = GameState(courtRank = 6, fief = "临江府", reputation = 50,
            silver = 0, merit = 0, day = 10)
        var successes = 0
        repeat(20) {
            if (Court.command(s, "治理封地", seed = 1).success) successes++
        }
        assertEquals(1, successes)
        assertEquals(150, s.silver)
        assertEquals(5, s.merit)
        // 次日可再治理一次；存档往返保留日限（防读档刷）。
        s.day = 11
        assertTrue(Court.command(s, "治理封地", seed = 1).success)
        assertEquals(300, s.silver)
        val restored = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(s.fiefDay, restored.fiefDay)
        assertTrue(!Court.command(restored, "治理封地", seed = 1).success)
        // 旧档无 fiefDay 默认 -1：当日可治理且只一次。
        val oldEncoded = SaveCodec.encode(s).toMutableMap()
        oldEncoded.remove("fiefDay")
        oldEncoded["saveChecksum"] = SaveCodec.checksum(oldEncoded)
        val old = SaveCodec.decode(oldEncoded).state
        assertEquals(-1L, old.fiefDay)
        assertTrue(Court.command(old, "治理封地", seed = 1).success)
        assertTrue(!Court.command(old, "治理封地", seed = 1).success)
    }

    @Test fun courtSaveRoundTrip() {
        val s = GameState(courtRank = 6, merit = 500, fief = "临江府")
        val decoded = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(6, decoded.courtRank)
        assertEquals(500, decoded.merit)
        assertEquals("临江府", decoded.fief)
    }

    @Test fun failedCoupNotorietyNearMaxSaturatesWithoutWrap() {
        // 1599:篡位失败恶名+60,脏档notoriety近MAX旧+=
        // 翻负,悬赏/围剿阈值失效。钳MAX,正常逐点不变。
        // 强行篡位成功率0.3须扫种子找失败分支。
        fun fail(notoriety: Int): GameState {
            for (seed in 1..60) {
                val s = GameState(courtRank = 7, reputation = 0,
                    nationalFortune = 80, health = 100,
                    notoriety = notoriety)
                val out = Court.command(s, "称帝", seed = seed)
                if (out.message.contains("篡位失败")) {
                    assertEquals(60, s.health)
                    assertEquals(7, s.courtRank)
                    assertEquals(1, s.bountyOrders.size)
                    return s
                }
            }
            throw AssertionError("篡位失败种子未找到")
        }
        assertEquals(Int.MAX_VALUE, fail(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, fail(Int.MAX_VALUE - 60).notoriety)
        assertEquals(Int.MAX_VALUE, fail(Int.MAX_VALUE).notoriety)
        assertEquals(60, fail(0).notoriety)
        assertEquals(10, fail(-50).notoriety)
    }
}
