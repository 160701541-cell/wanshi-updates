package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationGraphTest {
    @Test fun npcNpcDirectionsDoNotCollideInSaveCodec() {
        val state = GameState()
        Relationships.changeBetween(state, "npc_vendor", "npc_farmer", closenessDelta = 50)
        Relationships.changeBetween(state, "npc_farmer", "npc_vendor", closenessDelta = -10)
        val vendor = state.people.first { it.id == "npc_vendor" }
        Relationships.changePerson(state, vendor, closenessDelta = 7)
        val decoded = Relationships.decode(Relationships.encode(state.relationships))
        assertEquals(50, decoded[Relationships.key("npc_vendor", "npc_farmer")]!!.closeness)
        assertEquals(-10, decoded[Relationships.key("npc_farmer", "npc_vendor")]!!.closeness)
        // 玩家条目键仍是目标 ID，旧存档/旧代码口径不变。
        assertEquals(7, decoded["npc_vendor"]!!.closeness)
        assertEquals("npc_vendor", Relationships.key(Relationships.PLAYER_ID, "npc_vendor"))
    }

    @Test fun seedNpcWebIsIdempotentAndTiesSameTown() {
        val state = GameState()
        val added = RelationGraph.seedNpcWeb(state)
        assertTrue("同镇 NPC 应播种关系网", added > 0)
        assertEquals(0, RelationGraph.seedNpcWeb(state))
        val chain = RelationGraph.path(state, "npc_vendor", "npc_farmer")
        assertEquals(listOf("npc_vendor", "npc_farmer"), chain)
        assertTrue(RelationGraph.neighbors(state, "npc_vendor").isNotEmpty())
    }

    @Test fun hiddenTieStaysOutOfGraphUntilRevealed() {
        // 异地稀疏播种：确定性搜索一对会播出隐藏关系的 ID。
        var found: GameState? = null
        var otherId = ""
        for (i in 0..400) {
            val state = GameState()
            state.people.clear()
            state.people.add(PersonState("npc_a", "甲", "农户", location = "甲地"))
            otherId = "npc_x$i"
            state.people.add(PersonState(otherId, "乙", "商贩", location = "乙地"))
            RelationGraph.seedNpcWeb(state)
            val rel = state.relationships[Relationships.key("npc_a", otherId)]
            if (rel != null && RelationGraph.isHidden(rel)) {
                found = state
                break
            }
        }
        val state = found ?: error("400 对异地 NPC 应至少播出一对隐藏关系")
        assertTrue(RelationGraph.path(state, "npc_a", otherId).isEmpty())
        assertEquals(
            listOf("npc_a", otherId),
            RelationGraph.path(state, "npc_a", otherId, includeHidden = true)
        )
        assertTrue(RelationGraph.reveal(state, "npc_a", otherId))
        assertFalse(RelationGraph.reveal(state, "npc_a", otherId))
        assertEquals(listOf("npc_a", otherId), RelationGraph.path(state, "npc_a", otherId))
    }

    @Test fun idleDecayViewDriftsClosenessAndResentmentSlowly() {
        val rel = RelationshipState(
            toId = "npc_vendor", kind = "npc",
            closeness = 60, resentment = 50, lastInteractionDay = 0
        )
        assertEquals(60, RelationGraph.effectiveCloseness(rel, today = 30))
        assertEquals(59, RelationGraph.effectiveCloseness(rel, today = 60))
        assertEquals(50, RelationGraph.effectiveResentment(rel, today = 90))
        assertEquals(49, RelationGraph.effectiveResentment(rel, today = 180))
        // 视图不改存档原值；从未互动不衰减；家人减半。
        assertEquals(60, rel.closeness)
        val never = rel.copy(lastInteractionDay = -1)
        assertEquals(60, RelationGraph.effectiveCloseness(never, today = 100000))
        val kin = rel.copy(kind = "家人·母亲")
        assertEquals(59, RelationGraph.effectiveCloseness(kin, today = 90))
    }
}
