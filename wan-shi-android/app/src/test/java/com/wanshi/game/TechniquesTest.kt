package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P4.12 灵根检测与功法实体。 */
class TechniquesTest {
    @Test fun rootHiddenBeforeTest() {
        val state = GameState()
        assertFalse(state.rootTested)
        assertEquals("灵根未检测", Cultivation.displayRootText(state))
        assertFalse(Cultivation.realmText(state)
            .contains(Cultivation.spiritRoot(state).grade))
        assertTrue(Techniques.summary(state).contains("未检测"))
    }

    @Test fun testAtFairChargesFeeAndReveals() {
        val state = GameState(location = "修仙坊市", silver = 100)
        val outcome = WorldEngine.perform(state, "检测灵根")
        assertTrue(outcome.success)
        assertTrue(state.rootTested)
        assertEquals(80, state.silver)
        assertTrue(outcome.message.contains(Cultivation.spiritRootText(state)))
        assertTrue(state.journal.any { it.contains("检测灵根") })
    }

    @Test fun testRejectionsConsumeNothing() {
        val wrongPlace = GameState(location = "柳溪镇", silver = 100)
        assertFalse(WorldEngine.perform(wrongPlace, "检测灵根").success)
        assertEquals(100, wrongPlace.silver)
        assertFalse(wrongPlace.rootTested)
        val poor = GameState(location = "修仙坊市", silver = 5)
        assertFalse(WorldEngine.perform(poor, "检测灵根").success)
        assertEquals(5, poor.silver)
        val done = GameState(location = "修仙坊市", silver = 100)
        done.rootTested = true
        assertFalse(WorldEngine.perform(done, "检测灵根").success)
        assertEquals(100, done.silver)
    }

    @Test fun sectMemberTestsFreeAtQuietRoom() {
        val state = GameState(location = "静室", silver = 0)
        state.sectId = "sanxiu"
        val outcome = WorldEngine.perform(state, "检测灵根")
        assertTrue(outcome.success)
        assertEquals(0, state.silver)
        assertTrue(state.rootTested)
    }

    @Test fun highGradeRootTriggersSectInvitation() {
        // 慕容雪确定性推导为地灵根（品阶下标 6）。
        val state = GameState(name = "慕容雪", location = "修仙坊市", silver = 100)
        assertEquals(6, Cultivation.spiritRoot(state).gradeIndex)
        val outcome = WorldEngine.perform(state, "检测灵根")
        assertTrue(outcome.success)
        assertTrue(state.sectInvitation)
    }

    @Test fun buyTechniqueAtFairDeductsSilver() {
        val state = GameState(location = "修仙坊市", silver = 100)
        val outcome = WorldEngine.perform(state, "购买引气诀")
        assertTrue(outcome.success)
        assertEquals(70, state.silver)
        assertTrue("yin_qi" in state.techniques)
        assertEquals("yin_qi", state.activeTechnique)
        // 重复购买拒绝且不扣钱。
        assertFalse(WorldEngine.perform(state, "购买引气诀").success)
        assertEquals(70, state.silver)
    }

    @Test fun buyRejectionsConsumeNothing() {
        val wrongPlace = GameState(location = "柳溪镇", silver = 500)
        assertFalse(WorldEngine.perform(wrongPlace, "购买引气诀").success)
        assertEquals(500, wrongPlace.silver)
        val poor = GameState(location = "修仙坊市", silver = 10)
        assertFalse(WorldEngine.perform(poor, "购买引气诀").success)
        assertEquals(10, poor.silver)
        assertTrue(poor.techniques.isEmpty())
    }

    @Test fun prerequisiteAndRealmGatesBlock() {
        val state = GameState(location = "修仙坊市", silver = 1000)
        // 归元诀需炼气 + 前置引气诀。
        val blocked = WorldEngine.perform(state, "购买归元诀")
        assertFalse(blocked.success)
        assertEquals(1000, state.silver)
        WorldEngine.perform(state, "购买引气诀")
        val stillBlocked = WorldEngine.perform(state, "购买归元诀")
        assertFalse(stillBlocked.success)
        assertTrue(stillBlocked.message.contains("炼气"))
    }

    @Test fun sectExchangeAndMasterTeaching() {
        val state = GameState(location = "山中古观", silver = 0) // SectGate：青云宗驻地兑换
        state.sectId = "qingyun"
        state.sectContribution = 50
        val exchanged = WorldEngine.perform(state, "兑换引气诀")
        assertTrue(exchanged.success)
        assertEquals(30, state.sectContribution)
        assertTrue("yin_qi" in state.techniques)
        // 师父传授：每日一次。
        state.masterId = "npc_cultivator"
        val taught = WorldEngine.perform(state, "请师父传授青木诀")
        assertTrue(taught.success)
        assertTrue("qing_mu" in state.techniques)
        val again = WorldEngine.perform(state, "请师父传授玄水诀")
        assertFalse(again.success)
        assertFalse("xuan_shui" in state.techniques)
    }

    @Test fun affinitySameElementBeatsOvercoming() {
        // 沈知远为火灵根：离火诀同属性全额，玄水诀水克火为负。
        val state = GameState()
        assertEquals("火", Cultivation.spiritRoot(state).element)
        val fire = Techniques.defOf("li_huo")!!
        val water = Techniques.defOf("xuan_shui")!!
        val wood = Techniques.defOf("qing_mu")!!
        assertEquals(12, Techniques.affinityPercent(state, fire))
        assertTrue(Techniques.affinityPercent(state, water) < 0)
        // 木生火：功法生灵根得五成。
        assertEquals(6, Techniques.affinityPercent(state, wood))
        state.techniques.add("li_huo")
        state.activeTechnique = "li_huo"
        assertEquals(12, Techniques.activeBonusPercent(state))
        assertTrue(Cultivation.techniquePercent(state) > 100)
    }

    @Test fun switchActiveTechnique() {
        val state = GameState(location = "修仙坊市", silver = 500)
        WorldEngine.perform(state, "购买引气诀")
        WorldEngine.perform(state, "购买离火诀")
        assertEquals("yin_qi", state.activeTechnique)
        val outcome = WorldEngine.perform(state, "主修离火诀")
        assertTrue(outcome.success)
        assertEquals("li_huo", state.activeTechnique)
        assertFalse(WorldEngine.perform(state, "主修青木诀").success)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val state = GameState(location = "修仙坊市", silver = 100)
        WorldEngine.perform(state, "检测灵根")
        WorldEngine.perform(state, "购买引气诀")
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertTrue(restored.rootTested)
        assertEquals(state.rootTestDay, restored.rootTestDay)
        assertEquals(listOf("yin_qi"), restored.techniques)
        assertEquals("yin_qi", restored.activeTechnique)
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        listOf("rootTested", "rootTestDay", "techniques",
            "activeTechnique", "techniqueLessonDay")
            .forEach { encoded.remove(it) }
        val old = SaveCodec.decode(encoded).state
        assertFalse(old.rootTested)
        assertTrue(old.techniques.isEmpty())
        assertEquals("", old.activeTechnique)
    }
}
