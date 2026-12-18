package com.wanshi.game.ui

import com.wanshi.game.Crowd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NpcBubbleTest {
    private fun agent(action: Crowd.CrowdAction, role: Crowd.Role = Crowd.Role.FARMER,
                      event: String = "", dialogue: String = "") = Crowd.Agent(
        seed = 1, name = "沈小满", role = role, stage = Crowd.LifeStage.ADULT,
        action = action, laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
        phase = 0f, bodyWidth = 1f, eventTag = event, dialogue = dialogue)

    @Test fun bubbleLabels() {
        assertEquals("交谈中", NpcBubble.label(agent(Crowd.CrowdAction.TALK)))
        assertEquals("劳作中", NpcBubble.label(agent(Crowd.CrowdAction.LABOR)))
        assertEquals("吆喝中", NpcBubble.label(agent(Crowd.CrowdAction.WALK, Crowd.Role.VENDOR)))
        assertEquals("赶集", NpcBubble.label(agent(Crowd.CrowdAction.WALK, event = "赶集")))
        assertEquals("有话说", NpcBubble.label(agent(Crowd.CrowdAction.WALK, dialogue = "客官")))
        assertNull(NpcBubble.label(agent(Crowd.CrowdAction.WALK)))
    }
}
