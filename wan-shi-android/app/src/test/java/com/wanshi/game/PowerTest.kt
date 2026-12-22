package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerTest {

    @Test fun rebellionToFoundingNation() {
        val s = GameState(reputation = 70, silver = 1000, nationalFortune = 40)
        assertTrue(WorldEngine.perform(s, "起义", seed = 1).success)
        assertEquals("起义", s.powerPath)
        assertTrue(s.bountyOrders.isNotEmpty())
        repeat(3) { i ->
            s.silver += 500; s.grainStock += 200; s.merit += 200
            assertTrue(WorldEngine.perform(s, "攻城", seed = 10 + i).success)
        }
        assertEquals(3, s.rebelCities)
        assertTrue(WorldEngine.perform(s, "建国", seed = 20).success)
        assertEquals(8, s.courtRank)
        assertEquals("大明", s.dynastyName)
    }

    @Test fun rebellionBlockedInPeacefulTimes() {
        val s = GameState(reputation = 30, nationalFortune = 80)
        assertFalse(WorldEngine.perform(s, "起义", seed = 1).success)
        assertEquals("", s.powerPath)
    }

    @Test fun secessionNeedsLandAndArmy() {
        val s = GameState()
        assertFalse(WorldEngine.perform(s, "自立为王", seed = 1).success)
        s.territories += "t1"; s.armyUnits += "步兵:100"
        assertTrue(WorldEngine.perform(s, "自立为王", seed = 2).success)
        assertEquals("割据", s.powerPath)
        assertTrue(Power.isRuler(s))
    }

    @Test fun coupNeedsRoyalBloodOrPrince() {
        val s = GameState()
        assertFalse(WorldEngine.perform(s, "夺嫡", seed = 1).success)
        val royal = GameState(background = "皇室宗亲", merit = 400, reputation = 90)
        royal.armyUnits += "步兵:500"
        var emperor = false
        for (seed in 1..20) {
            val copy = GameState(background = "皇室宗亲", merit = 400, reputation = 90)
            copy.armyUnits += "步兵:500"
            WorldEngine.perform(copy, "玄武门政变", seed = seed)
            if (copy.courtRank == 8) { emperor = true; break }
        }
        assertTrue("政变应有成功可能", emperor)
        assertEquals(0, royal.courtRank)
    }

    @Test fun femaleRegencyToEmpress() {
        val s = GameState(reputation = 85, nationalFortune = 40)
        assertTrue(WorldEngine.perform(s, "我是女子", seed = 1).success)
        assertEquals("女", s.gender)
        assertTrue(WorldEngine.perform(s, "入宫", seed = 2).success)
        s.factionStanding["外戚"] = 60
        assertTrue(WorldEngine.perform(s, "垂帘听政", seed = 3).success)
        assertEquals(7, s.courtRank)
        var empress = false
        for (seed in 1..20) {
            val c = GameState(reputation = 85, nationalFortune = 40)
            c.gender = "女"; c.powerPath = "垂帘"; c.courtRank = 7
            WorldEngine.perform(c, "垂帘听政称帝", seed = seed)
            if (c.courtRank == 8) { empress = true; assertEquals("大周", c.dynastyName); break }
        }
        assertTrue(empress)
    }

    @Test fun abdicationAndPuppet() {
        val s = GameState(reputation = 90, nationalFortune = 20)
        assertTrue(WorldEngine.perform(s, "禅让", seed = 1).success)
        assertEquals(8, s.courtRank)
        val r = GameState(courtRank = 7)
        assertTrue(WorldEngine.perform(r, "拥立傀儡", seed = 2).success)
        assertEquals("傀儡", r.powerPath)
        assertTrue(Power.isRuler(r))
    }

    @Test fun decreesNeedPowerAndApplyEffects() {
        val commoner = GameState()
        assertFalse(WorldEngine.perform(commoner, "颁布政令轻徭薄赋", seed = 1).success)
        val emperor = GameState(courtRank = 8, nationalFortune = 50, reputation = 50)
        val before = emperor.nationalFortune
        assertTrue(WorldEngine.perform(emperor, "颁布政令轻徭薄赋", seed = 2).success)
        assertTrue("light_tax" in emperor.policies)
        assertTrue(emperor.nationalFortune > before)
        // 同日第二令被拦。
        assertFalse(WorldEngine.perform(emperor, "颁布政令开海禁", seed = 3).success)
        emperor.day += 1
        assertTrue(WorldEngine.perform(emperor, "颁布政令开海禁", seed = 4).success)
        assertTrue(WorldEngine.perform(emperor, "废除政令轻徭薄赋", seed = 5).success)
        assertFalse("light_tax" in emperor.policies)
    }

    @Test fun powerFieldsRoundTripSave() {
        val s = GameState(gender = "女", powerPath = "垂帘", rebelCities = 2,
            courtRank = 7)
        s.sectRank = 3
        s.policies += "open_sea"; s.immortalLaws += "no_kill"
        s.researchLevels["iron"] = 2; s.researchProgress["iron"] = 30
        val restored = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals("女", restored.gender)
        assertEquals("垂帘", restored.powerPath)
        assertEquals(2, restored.rebelCities)
        assertEquals(listOf("open_sea"), restored.policies)
        assertEquals(3, restored.sectRank)
        assertEquals(listOf("no_kill"), restored.immortalLaws)
        assertEquals(2, restored.researchLevels["iron"])
        assertEquals(30, restored.researchProgress["iron"])
    }

    @Test fun rebellionNotorietyNearMaxSaturatesWithoutWrap() {
        // 1611:起义恶名+30,脏档notoriety近MAX旧+=
        // 翻负,悬赏/围剿阈值失效。钳MAX,正常逐点不变。
        fun rise(notoriety: Int): GameState {
            val s = GameState(reputation = 70, nationalFortune = 40,
                notoriety = notoriety)
            val out = WorldEngine.perform(s, "起义", seed = 1)
            assertTrue(out.success)
            assertEquals("起义", s.powerPath)
            assertEquals(1, s.bountyOrders.size)
            return s
        }
        assertEquals(Int.MAX_VALUE, rise(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, rise(Int.MAX_VALUE - 30).notoriety)
        assertEquals(Int.MAX_VALUE, rise(Int.MAX_VALUE).notoriety)
        assertEquals(30, rise(0).notoriety)
        assertEquals(-20, rise(-50).notoriety)
    }

    @Test fun secessionNotorietyNearMaxSaturatesWithoutWrap() {
        // 1615:割据恶名+20,脏档notoriety近MAX旧+=
        // 翻负,悬赏/围剿阈值失效。钳MAX,正常逐点不变。
        fun secede(notoriety: Int): GameState {
            val s = GameState(notoriety = notoriety)
            s.territories += "t1"; s.armyUnits += "步兵:100"
            val out = WorldEngine.perform(s, "自立为王", seed = 2)
            assertTrue(out.success)
            assertEquals("割据", s.powerPath)
            assertEquals(1, s.bountyOrders.size)
            return s
        }
        assertEquals(Int.MAX_VALUE, secede(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, secede(Int.MAX_VALUE - 20).notoriety)
        assertEquals(Int.MAX_VALUE, secede(Int.MAX_VALUE).notoriety)
        assertEquals(20, secede(0).notoriety)
        assertEquals(-30, secede(-50).notoriety)
    }

    @Test fun coupNotorietyNearMaxSaturatesWithoutWrap() {
        // 1619:政变成功恶名+25,脏档notoriety近MAX旧+=
        // 翻负,悬赏/围剿阈值失效。钳MAX,正常逐点不变。
        fun coup(notoriety: Int): GameState {
            for (seed in 1..100) {
                val s = GameState(background = "皇室宗亲", merit = 400,
                    reputation = 90, notoriety = notoriety)
                if (WorldEngine.perform(s, "玄武门政变", seed = seed).success) {
                    assertEquals("政变", s.powerPath); assertEquals(8, s.courtRank)
                    return s
                }
            }
            error("政变应有成功种子")
        }
        assertEquals(Int.MAX_VALUE, coup(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, coup(Int.MAX_VALUE - 25).notoriety)
        assertEquals(Int.MAX_VALUE, coup(Int.MAX_VALUE).notoriety)
        assertEquals(25, coup(0).notoriety)
        assertEquals(-25, coup(-50).notoriety)
    }

    @Test fun coupFailNotorietyNearMaxSaturatesWithoutWrap() {
        // 1623:政变失败恶名+50,脏档notoriety近MAX旧+=
        // 翻负,悬赏/围剿阈值失效。钳MAX,正常逐点不变。
        fun coupFail(notoriety: Int): GameState {
            for (seed in 1..100) {
                val s = GameState(background = "皇室宗亲", merit = 400,
                    reputation = 90, health = 100, notoriety = notoriety)
                WorldEngine.perform(s, "玄武门政变", seed = seed)
                if (s.bountyOrders.isNotEmpty()) {
                    assertEquals(65, s.health); return s
                }
            }
            error("政变应有失败种子")
        }
        assertEquals(Int.MAX_VALUE, coupFail(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, coupFail(Int.MAX_VALUE - 50).notoriety)
        assertEquals(Int.MAX_VALUE, coupFail(Int.MAX_VALUE).notoriety)
        assertEquals(50, coupFail(0).notoriety)
        assertEquals(0, coupFail(-50).notoriety)
    }

    @Test fun regencyFailNotorietyNearMaxSaturatesWithoutWrap() {
        // 1627:垂帘称帝失败恶名+30,脏档notoriety近MAX
        // 旧+=翻负,悬赏/围剿阈值失效。钳MAX,正常不变。
        fun regencyFail(notoriety: Int): GameState {
            for (seed in 1..100) {
                val s = GameState(reputation = 85,
                    notoriety = notoriety)
                s.gender = "女"; s.powerPath = "垂帘"
                s.courtRank = 7
                WorldEngine.perform(s, "垂帘听政称帝", seed = seed)
                if (s.courtRank == 7) return s
            }
            error("垂帘称帝应有失败种子")
        }
        assertEquals(Int.MAX_VALUE, regencyFail(Int.MAX_VALUE - 1).notoriety)
        assertEquals(Int.MAX_VALUE, regencyFail(Int.MAX_VALUE - 30).notoriety)
        assertEquals(Int.MAX_VALUE, regencyFail(Int.MAX_VALUE).notoriety)
        assertEquals(30, regencyFail(0).notoriety)
        assertEquals(-20, regencyFail(-50).notoriety)
    }
}
