package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 真机问题回归：体力0气血1问200次不晕不死、台词就两句。 */
class VitalityDialogueTest {

    private fun countyState(): GameState {
        val state = GameState(location = "青河县", health = 90, stamina = 85)
        state.people.first { it.name == "钱掌柜" }.location = "青河县"
        return state
    }

    @Test
    fun spammingSameTopicGetsRefusedThenDismissed() {
        val state = countyState()
        val replies = (1..8).map {
            WorldEngine.perform(state, "询问钱掌柜：近况", seed = 100 + it).message
        }
        // 前两次正常答，第三次起厌烦拒绝，第五次起赶人且当日不再理。
        assertTrue(replies[2].contains("厌烦") || replies[2].contains("重复"))
        assertTrue(replies[4].contains("赶人"))
        assertTrue(replies[7].contains("赶人"))
        // 台词不连复。
        for (i in 1 until replies.size) assertNotEquals(replies[i - 1], replies[i])
        // 对话耗体力与时间。
        assertTrue(state.stamina < 85)
    }

    @Test
    fun travelToMarketThenSpamVendorGetsDismissed() {
        // 云端 EmulatorSubstituteQaTest 同路径的纯逻辑回归: 开局在柳溪镇,
        // 先去集市再连问周掌柜。NPC 地点必须按日程同步(7时商贩在集市),
        // 否则当面询问吃位置门控, 防刷永远不触发。
        val state = GameState()
        WorldEngine.perform(state, "去集市")
        assertEquals("集市", state.location)
        val replies = (1..6).map {
            WorldEngine.perform(state, "询问周掌柜：近况", seed = 200 + it).message
        }
        assertTrue("连问6次应赶人: " + replies.last(),
            replies.any { it.contains("赶人") || it.contains("不再答你") })
    }

    @Test
    fun twoHundredQuestionsCannotStayAtZeroStamina() {
        val state = countyState()
        var fainted = false
        repeat(200) {
            val out = WorldEngine.perform(state, "询问钱掌柜：近况", seed = it)
            if (out.message.contains("晕倒") || out.message.contains("昏睡")) fainted = true
            if (state.dead) return@repeat
        }
        // 要么晕倒强制昏睡恢复，要么死亡承继；绝不停在体力0继续刷。
        assertTrue(fainted || state.dead)
        assertTrue(state.dead || state.stamina > 0)
    }

    @Test
    fun zeroStaminaActionFaintsAndDoesNotExecute() {
        val state = countyState()
        state.stamina = 0
        state.health = 50
        val hourBefore = state.hour
        val out = WorldEngine.perform(state, "读书", seed = 1)
        assertFalse(out.success)
        assertTrue(out.message.contains("晕倒"))
        assertTrue(state.stamina > 0)
        assertNotEquals(hourBefore, state.hour)
    }

    @Test
    fun faintingAtCriticalHealthCanKillAndTriggerSuccession() {
        val state = countyState()
        state.stamina = 0
        state.health = 3
        state.hunger = 95
        WorldEngine.perform(state, "读书", seed = 1)
        assertTrue(state.health <= 0)
        assertTrue(state.dead)
        assertTrue(state.deathSummary.contains("气血耗尽"))
    }

    @Test
    fun healthZeroIsDeathNotFloorOne() {
        val state = countyState()
        state.health = 0
        val out = WorldEngine.perform(state, "休息", seed = 1)
        assertTrue(state.dead)
        assertTrue(out.message.contains("气血耗尽"))
    }

    @Test
    fun restAndFoodRecoverStamina() {
        val state = countyState()
        state.stamina = 5
        WorldEngine.perform(state, "睡觉", seed = 1)
        assertTrue(state.stamina > 40)
        state.hunger = 80
        state.inventory["粗粮饼"] = 1
        WorldEngine.perform(state, "吃饭", seed = 1)
        assertTrue(state.hunger < 80)
    }

    @Test
    fun dialogueContextAntiSpamFieldsRoundTrip() {
        val state = countyState()
        repeat(3) { WorldEngine.perform(state, "询问钱掌柜：近况", seed = it) }
        val encoded = DialogueContexts.encode(state.dialogueContexts)
        val decoded = DialogueContexts.decode(encoded)
        val ctx = decoded.values.first { it.npcId == "npc_county_merchant" }
        assertEquals(3, ctx.repeatStreak)
        assertTrue(ctx.annoyance > 0)
        assertEquals(3, ctx.talksToday)
    }

    @Test
    fun repliesVaryByTimeAndMood() {
        val state = countyState()
        val person = state.people.first { it.name == "钱掌柜" }
        state.hour = 23
        val night = DialogueIntents.flavor(state, person, null, 1)
        state.hour = 6
        val morning = DialogueIntents.flavor(state, person, null, 1)
        assertNotEquals(night, morning)
        person.mood = 10
        state.hour = 15
        assertTrue(DialogueIntents.flavor(state, person, null, 1).isNotEmpty())
    }

    @Test
    fun entrySettlementFaintsOnZeroStaminaOldSave() {
        // 旧档体力0气血3进游戏：当场晕倒结算，不挂状态。
        val state = countyState()
        state.stamina = 0; state.health = 3
        val text = WorldEngine.entrySettlement(state)
        assertTrue(text != null && text.contains("晕倒"))
        assertTrue(state.stamina > 0 || state.dead)
        // 正常状态入口无事。
        val ok = countyState()
        assertEquals(null, WorldEngine.entrySettlement(ok))
    }

    @Test
    fun faintAloneCannotKillHealthySixteenYearOld() {
        // 真机回归：16 岁气血未垂危时，单纯体力耗尽晕倒不得直接气血耗尽死亡。
        val state = GameState(age = 16, health = 30, stamina = 0, hunger = 95)
        val out = WorldEngine.perform(state, "读书", seed = 7)
        assertTrue(out.message.contains("晕倒"))
        assertFalse(state.dead)
        assertTrue(state.health >= 5)
    }
}
