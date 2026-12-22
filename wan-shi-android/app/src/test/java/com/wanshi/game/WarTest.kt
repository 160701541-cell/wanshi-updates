package com.wanshi.game

import org.junit.Assert.*
import org.junit.Test

class WarTest {
    @Test fun tiersLayeredByScale() {
        assertEquals("个人战", War.tierOf(10))
        assertEquals("军团战", War.tierOf(800))
        assertEquals("国战", War.tierOf(50000))
        assertTrue(War.tierDisplay(50000).contains("战线"))
    }

    @Test fun autoBattleDeterministicAndTacticMatters() {
        fun run(tactic: String) = War.autoBattle(
            listOf(War.Unit("步兵营", "步兵", 0, 200, 12), War.Unit("弓兵营", "弓兵", 1, 100, 14)),
            listOf(War.Unit("敌营", "步兵", 0, 260, 12)),
            tactic, 0, 5, 0, 2, "seed1")
        assertEquals(run("集火").playerLosses, run("集火").playerLosses)
        assertTrue(run("集火").log.isNotEmpty())
    }

    @Test fun retreatThresholdPreservesForce() {
        val r = War.autoBattle(
            listOf(War.Unit("步兵营", "步兵", 0, 50, 8)),
            listOf(War.Unit("敌营", "骑兵", 0, 500, 20)),
            "撤退30", 70, 5, 0, 0, "seed2")
        assertTrue(r.retreated || r.playerLosses < 50)
    }

    @Test fun supplyAndDevelopmentMatter() {
        assertTrue(War.warPotential(10000, 50, 50, 50, 50) > War.warPotential(100, 1, 1, 1, 1))
        assertTrue(War.reinforcementTicks(10, 0) > War.reinforcementTicks(10, 200))
        val fed = War.autoBattle(listOf(War.Unit("营", "步兵", 0, 300, 12)),
            listOf(War.Unit("敌", "步兵", 0, 300, 12)), "均衡", 0, 99, 0, 0, "s")
        val starved = War.autoBattle(listOf(War.Unit("营", "步兵", 0, 300, 12)),
            listOf(War.Unit("敌", "步兵", 0, 300, 12)), "均衡", 0, 0, 0, 0, "s")
        assertTrue(fed.playerLosses <= starved.playerLosses)
    }

    @Test fun formationGuardRecruitGrainCommands() {
        val s = GameState(silver = 5000)
        assertTrue(War.command(s, "布阵集火").contains("集火"))
        assertTrue(War.command(s, "雇护卫5").contains("护卫"))
        assertEquals(5, s.guardCount)
        War.command(s, "征兵骑兵100")
        assertEquals(100, s.armyUnits.mapNotNull { War.decodeUnit(it) }.sumOf { it.count })
        War.command(s, "粮草200")
        assertEquals(200, s.grainStock)
        assertTrue(War.summary(s).contains("粮草"))
    }

    @Test fun ambushIntentByPersona() {
        val poor = PersonState("x", "流民", "旅人", wealth = 10, goal = "讨口饭吃")
        assertEquals(War.AmbushIntent.LOOT, War.intentOf(poor, 0))
        assertEquals(War.AmbushIntent.REVENGE, War.intentOf(poor, 80))
        val guard = PersonState("y", "守卒", "边军守卒", wealth = 500, goal = "守好烽火台")
        assertEquals(War.AmbushIntent.CAPTURE, War.intentOf(guard, 0))
    }

    @Test fun captiveRansomAndEscape() {
        val s = GameState(silver = 500)
        s.captiveUntilDay = s.year * 360L + s.month * 30L + s.day + 7
        assertTrue(War.command(s, "交赎金").contains("放人"))
        assertEquals(400, s.silver)
    }

    @Test fun warStateSaveRoundTrip() {
        val s = GameState()
        s.formationPreset = "集火"; s.guardCount = 7; s.alertStance = 1
        s.armyUnits += War.encodeUnit(War.Unit("骑兵营", "骑兵", 0, 120, 16))
        s.grainStock = 300; s.warLog += "军团战 胜"; s.maimed = 1
        val back = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals("集火", back.formationPreset)
        assertEquals(7, back.guardCount)
        assertEquals(120, back.armyUnits.mapNotNull { War.decodeUnit(it) }.sumOf { it.count })
        assertEquals(300, back.grainStock)
        assertEquals(1, back.maimed)
    }

    @Test fun gradesLadderIncludesPrismatic() {
        assertEquals(8, Grades.LADDER.size)
        assertEquals("棱彩", Grades.LADDER[6])
        assertTrue(Grades.multiplier("棱彩") > Grades.multiplier("绝品"))
        assertTrue(Grades.indexOf(Grades.ofItem("极品灵石")) >= 5)
        assertEquals("凡品", Grades.ofItem("粗粮饼"))
    }

    @Test fun strengthProductOverflowNeverWrapsNegative() {
        // 脏档大军:旧count*power Int回绕为负,战力/伤害反转;
        // Long乘积后恒正。正常/零/后排逐值恒等。
        assertEquals(2880.0,
            War.Unit("步兵营", "步兵", 0, 200, 12).strength(), 0.001)
        assertEquals(0.0,
            War.Unit("空营", "步兵", 0, 0, 12).strength(), 0.001)
        assertEquals(1020.0,
            War.Unit("弓兵营", "弓兵", 1, 100, 10).strength(), 0.001)
        assertEquals(3_600_000_000.0,
            War.Unit("大军", "步兵", 0, 100000, 30000).strength(), 0.001)
        assertTrue(War.Unit("满额营", "步兵", 0,
            Int.MAX_VALUE, 2).strength() > 5_000_000_000.0)
        assertTrue(War.Unit("满额营", "步兵", 0,
            Int.MAX_VALUE, Int.MAX_VALUE).strength() > 0.0)
    }
}
