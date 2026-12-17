package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.20 势力生命周期与朝代更替。 */
class FactionLifecycleTest {
    @Test fun tierDerivedFromPower() {
        assertEquals("小帮派", FactionLifecycle.tierOfPower(10))
        assertEquals("门派", FactionLifecycle.tierOfPower(40))
        assertEquals("大派", FactionLifecycle.tierOfPower(70))
        assertEquals("顶级宗门", FactionLifecycle.tierOfPower(90))
    }

    @Test fun foundingGate() {
        val weak = GameState(silver = 1000)
        assertFalse(WorldEngine.perform(weak, "创建门派听雨楼").success)
        val poor = GameState(silver = 100)
        poor.jianghuReputation = 40
        assertFalse(WorldEngine.perform(poor, "创建门派听雨楼").success)
        val state = GameState(silver = 1000)
        state.jianghuReputation = 40
        assertTrue(WorldEngine.perform(state, "创建门派听雨楼").success)
        assertEquals(500, state.silver)
        assertTrue(state.playerFactionId.isNotBlank())
        val faction = FactionLifecycle.playerFaction(state)!!
        assertEquals("听雨楼", faction.name)
        // 入外交矩阵。
        assertTrue(state.diplomacyScores.keys.any {
            it.contains(faction.id)
        })
        // 不可重复创派/重名。
        assertFalse(WorldEngine.perform(state, "创建门派沧浪帮").success)
    }

    @Test fun npcFactionBornAndDissolves() {
        val state = GameState()
        FactionLifecycle.found(state, "铁剑盟", "江湖异人", byPlayer = false)
        assertEquals(1, FactionLifecycle.factions(state).size)
        // 实力弟子双低 -> 覆灭退出矩阵。
        val dying = FactionLifecycle.DynFaction(
            "dynX", "残破帮", 3, 1, "某人")
        state.customFactions.clear()
        state.customFactions.add(dying.encode())
        state.diplomacyScores["dynX|court"] = 0
        FactionLifecycle.settleDay(state)
        assertTrue(FactionLifecycle.factions(state).isEmpty())
        assertFalse(state.diplomacyScores.keys.any { it.contains("dynX") })
    }

    @Test fun dynastyChangeOnFortuneCollapse() {
        val state = GameState()
        state.nationalFortune = 5
        state.hazardCoup = 90
        val entries = FactionLifecycle.settleDynasty(state, seed = 1)
        assertTrue(entries.any { it.contains("改朝换代") })
        assertFalse(state.dynastyName == "大晟")
        assertEquals(state.year, state.dynastyFoundedYear)
        assertTrue(state.nationalFortune > 5)
    }

    @Test fun fortuneDecaysWithHazards() {
        val state = GameState()
        state.nationalFortune = 50
        state.hazardCoup = 80
        state.hazardWar = 80
        FactionLifecycle.settleDynasty(state, seed = 7)
        assertTrue(state.nationalFortune < 50)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState(silver = 1000)
        state.jianghuReputation = 40
        WorldEngine.perform(state, "创建门派听雨楼")
        state.dynastyName = "大雍"
        state.nationalFortune = 42
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(1, FactionLifecycle.factions(restored).size)
        assertEquals(state.playerFactionId, restored.playerFactionId)
        assertEquals("大雍", restored.dynastyName)
        assertEquals(42, restored.nationalFortune)
        val old = SaveCodec.decode(mapOf("name" to "旧档人")).state
        assertTrue(old.customFactions.isEmpty())
        assertEquals("大晟", old.dynastyName)
    }
}
