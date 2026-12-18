package com.wanshi.game.ui

import com.wanshi.game.Crowd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NpcBubbleTest {
    private fun agent(action: Crowd.CrowdAction, role: Crowd.Role = Crowd.Role.FARMER,
                      event: String = "", dialogue: String = "") = Crowd.Agent(
        seed = 1, name = "沈小满", role = role, stage = Crowd.LifeStage.ADULT,
        action = action, laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
        phase = 0f, bodyWidth = 1f, eventTag = event, dialogue = dialogue)

    @Test fun bubbleLabels() {
        val talk = NpcBubble.label(agent(Crowd.CrowdAction.TALK))!!
        assertTrue("真台词非状态词: $talk", talk != "交谈中" && talk.length >= 4)
        assertEquals("劳作中", NpcBubble.label(agent(Crowd.CrowdAction.LABOR)))
        val cry = NpcBubble.label(agent(Crowd.CrowdAction.WALK, Crowd.Role.VENDOR))!!
        assertTrue("吆喝显货品价格: $cry", cry != "吆喝中" && cry.contains("文"))
        assertEquals("赶集", NpcBubble.label(agent(Crowd.CrowdAction.WALK, event = "赶集")))
        // excerpt 取首句(以。！？；断句, 逗号不截断): 整句台词进气泡
        assertEquals("客官来啦，里边请", NpcBubble.label(agent(Crowd.CrowdAction.WALK, dialogue = "客官来啦，里边请。")))
        assertNull(NpcBubble.label(agent(Crowd.CrowdAction.WALK)))
    }

    @Test fun internalNamedTagNeverLeaksAsBubble() {
        // eventTag="命名" 只是名牌/点选的内部标记，不能当玩家可见气泡
        assertNull(NpcBubble.label(agent(Crowd.CrowdAction.WALK, event = "命名")))
        val talk = NpcBubble.label(agent(Crowd.CrowdAction.TALK, event = "命名"))
        assertTrue(talk == null || !talk.contains("命名"))
    }
}
