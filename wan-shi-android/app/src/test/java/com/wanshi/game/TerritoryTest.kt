package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.21 领地沙盒。 */
class TerritoryTest {
    @Test fun pioneerWildLand() {
        val state = GameState(location = "柳溪镇", silver = 1000)
        assertTrue(WorldEngine.perform(state, "开拓青溪原").success)
        assertEquals(700, state.silver)
        val holding = Territory.playerHolding(state)!!
        assertEquals("村庄", holding.levelName)
        assertEquals(30, holding.population)
        // 已有主不可再开拓。
        assertFalse(WorldEngine.perform(state, "开拓青溪原").success)
    }

    @Test fun pioneerGates() {
        val far = GameState(location = "临江府", silver = 1000)
        assertFalse(WorldEngine.perform(far, "开拓青溪原").success)
        val poor = GameState(location = "柳溪镇", silver = 100)
        assertFalse(WorldEngine.perform(poor, "开拓青溪原").success)
        assertEquals(100, poor.silver)
    }

    @Test fun buildRecruitTradeUpgrade() {
        val state = GameState(location = "柳溪镇", silver = 5000, stamina = 90)
        WorldEngine.perform(state, "开拓青溪原")
        assertTrue(WorldEngine.perform(state, "建设领地").success)
        assertTrue(WorldEngine.perform(state, "招揽流民").success)
        val holding = Territory.playerHolding(state)!!
        assertTrue(holding.population > 30)
        // 人口不足不可升级。
        assertFalse(WorldEngine.perform(state, "升级领地").success)
        holding.population = 250
        // 同步回状态后升级。
        state.territories.clear()
        state.territories.add(holding.encode())
        assertTrue(WorldEngine.perform(state, "升级领地").success)
        assertEquals("小镇", Territory.playerHolding(state)!!.levelName)
    }

    @Test fun conquerOtherHolding() {
        val state = GameState(location = "柳溪镇", silver = 1000)
        state.realmBreakthroughs = 3
        state.territories.add(
            Territory.Holding("qingxi", "沧浪帮", 0, 50, 3, 5, 40, 5, 0)
                .encode())
        assertTrue(WorldEngine.perform(state, "攻占青溪原").success)
        assertEquals("player", Territory.holdings(state)[0].owner)
    }

    @Test fun conquerStrongDefenseFails() {
        val state = GameState(location = "柳溪镇", health = 90)
        state.territories.add(
            Territory.Holding("qingxi", "大晟朝廷", 2, 2000, 50, 30, 90, 200, 0)
                .encode())
        assertTrue(WorldEngine.perform(state, "攻占青溪原").success)
        assertEquals("大晟朝廷", Territory.holdings(state)[0].owner)
        assertTrue(state.health < 90)
    }

    @Test fun dailyTaxAndHazardShock() {
        val state = GameState(location = "柳溪镇", silver = 1000)
        WorldEngine.perform(state, "开拓青溪原")
        val holding = Territory.playerHolding(state)!!
        holding.population = 1000
        holding.industry = 20
        state.territories.clear()
        state.territories.add(holding.encode())
        Territory.settleDay(state)
        assertTrue(Territory.playerHolding(state)!!.treasury > 0)
        state.hazardFamine = 90
        val popBefore = Territory.playerHolding(state)!!.population
        repeat(20) { day ->
            state.day = day + 1
            Territory.settleDay(state)
        }
        assertTrue(Territory.playerHolding(state)!!.population < popBefore)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState(location = "柳溪镇", silver = 1000)
        WorldEngine.perform(state, "开拓青溪原")
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(1, Territory.holdings(restored).size)
        assertEquals("player", Territory.holdings(restored)[0].owner)
        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertTrue(old.territories.isEmpty())
    }
}
