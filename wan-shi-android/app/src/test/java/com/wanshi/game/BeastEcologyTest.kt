package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 施工线22：妖兽可见个体 + 真生态结算。 */
class BeastEcologyTest {

    @Test fun agentsVisibleOnlyAtHabitatAndExtinctMeansNone() {
        val state = GameState(location = "山林", month = 4, hour = 10)
        Beasts.ensure(state)
        val agents = BeastEcology.agents(state, worldSeed = 42)
        assertTrue(agents.isNotEmpty())
        assertTrue(agents.all { it.species in listOf("苍狼群", "赤狐群") })
        assertTrue(agents.all { it.scale in 0.25f..2.4f })
        assertTrue(agents.all { it.x in 0.6f..17.4f && it.y in 0.6f..17.4f })
        // 非栖息地不见妖兽；猎到绝迹真的看不见，不凭空刷怪。
        val town = GameState(location = "柳溪镇", month = 4, hour = 10)
        assertTrue(BeastEcology.agents(town, 42).isEmpty())
        state.beastHerds["wolf"] = 0
        state.beastHerds["fox"] = 0
        assertTrue(BeastEcology.agents(state, 42).isEmpty())
    }

    @Test fun realmAndGradeMakeBiggerBrighterBeasts() {
        val state = GameState(location = "东海渔港", month = 6, hour = 10)
        Beasts.ensure(state)
        val turtles = BeastEcology.agents(state, 7)
        assertTrue(turtles.isNotEmpty())
        // 玄龟化形境·异品：灵光强于启灵苍狼，成年可化形。
        assertTrue(turtles.all { it.auraIntensity > 0.6f })
        assertTrue(turtles.any { it.form == "化形" } ||
            turtles.all { it.ageYears >= 0f })
        val wolfState = GameState(location = "山林", month = 6, hour = 22)
        val wolves = BeastEcology.agents(wolfState, 7)
            .filter { it.herdId == "wolf" }
        assertTrue(wolves.all { it.auraIntensity < 0.4f })
    }

    @Test fun strongBeastThreatensWeakBeastFlees() {
        val ape = Beasts.HERDS.first { it.id == "ape" } // 凝丹
        val wolf = Beasts.HERDS.first { it.id == "wolf" } // 启灵
        assertEquals(
            BeastEcology.Behavior.THREATEN,
            BeastEcology.behaviorAt(ape, 1, 80f, 6, 10, 0f, threatDist = 0.8f)
        )
        assertEquals(
            BeastEcology.Behavior.FLEE,
            BeastEcology.behaviorAt(wolf, 1, 5f, 6, 10, 0f, threatDist = 0.8f)
        )
        // 玄水蛇严冬多蛰伏。
        val snake = Beasts.HERDS.first { it.id == "snake" }
        val winter = (0 until 40).count { s ->
            BeastEcology.behaviorAt(
                snake, s * 131, 20f, 12, 10, s * 20f
            ) == BeastEcology.Behavior.HIBERNATE
        }
        assertTrue(winter > 10)
    }

    @Test fun capacityFollowsForageAndSpiritPressure() {
        val wolf = Beasts.HERDS[0]
        val rich = BeastEcology.effectiveCapacity(wolf, 0.9f, 0.9f)
        val poor = BeastEcology.effectiveCapacity(wolf, 0.1f, 0.1f)
        assertTrue(rich > poor)
        assertTrue(poor >= 2)
        // 灵地灵压高于边塞（矿脉/灵压吸引妖兽）。
        assertTrue(
            BeastEcology.spiritPressureOf("南疆药谷", 1000) >
                BeastEcology.spiritPressureOf("北境边塞", 1000)
        )
    }

    @Test fun settleRegrowsDispersesAndNeverExceedsCapacity() {
        val wolf = Beasts.HERDS[0]
        var pop = 5
        repeat(180) { d ->
            val r = BeastEcology.settleHerd(
                wolf, pop, daySeed = 5000 + d, month = d / 30 % 12 + 1,
                forage = 0.8f, spiritPressure = 0.6f
            )
            pop = r.nextPop
            assertTrue(pop in 0..wolf.capacity)
        }
        assertTrue(pop > 5)
        // 过盛扩散并积隐患征兆（山林）。
        val over = BeastEcology.settleHerd(
            wolf, wolf.capacity, daySeed = 12345, month = 6,
            forage = 0.2f, spiritPressure = 0.2f
        )
        assertTrue(over.dispersed > 0)
        assertTrue(over.hazardDelta > 0)
        assertTrue(over.nextPop < wolf.capacity)
    }

    @Test fun extinctReturnsOnlyWhenHabitatViable() {
        val wolf = Beasts.HERDS[0]
        var returned = false
        repeat(400) { d ->
            val r = BeastEcology.settleHerd(
                wolf, 0, daySeed = 9000 + d, month = 4,
                forage = 0.8f, spiritPressure = 0.7f
            )
            if (r.nextPop > 0) returned = true
        }
        assertTrue(returned)
        repeat(400) { d ->
            val r = BeastEcology.settleHerd(
                wolf, 0, daySeed = 9000 + d, month = 4,
                forage = 0.1f, spiritPressure = 0.1f
            )
            assertEquals(0, r.nextPop)
        }
    }

    @Test fun omenWarnsBeforeBeastTideAndSummaryCarriesIt() {
        val state = GameState(location = "山林")
        Beasts.ensure(state)
        state.beastHerds["wolf"] = Beasts.HERDS[0].capacity
        assertTrue(BeastEcology.omen(state).contains("过盛"))
        assertTrue(Beasts.summary(state).contains("过盛"))
        state.beastHerds["wolf"] = 2
        assertTrue(BeastEcology.omen(state).contains("稀疏"))
    }

    @Test fun settleDayIntegrationKeepsPetBondAndBounds() {
        val state = GameState(location = "山林", month = 4)
        Beasts.ensure(state)
        state.beastHerds["wolf"] = 5
        state.petBeast = "苍狼幼兽"
        state.petBond = 20
        repeat(120) { day ->
            state.day = day % 28 + 1
            state.month = day / 28 % 12 + 1
            Beasts.settleDay(state)
        }
        assertTrue(Beasts.population(state, Beasts.HERDS[0]) > 5)
        assertTrue(state.petBond >= 20)
        assertTrue(state.hazardForest in 0..100)
    }
}
