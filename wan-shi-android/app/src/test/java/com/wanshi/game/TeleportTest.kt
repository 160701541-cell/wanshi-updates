package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 传送阵最小接线: 短距双向一条真传送, 失败不扣费。 */
class TeleportTest {

    private fun stateAt(location: String, stones: Int): GameState {
        val s = GameState()
        s.location = location
        s.inventory["下品灵石"] = stones
        return s
    }

    @Test fun feeFormulaBounds() {
        assertEquals(9, Teleport.feeFor(Teleport.Tier.SHORT, 8))
        assertEquals(5, Teleport.feeFor(Teleport.Tier.SHORT, 0))
        assertEquals(20, Teleport.feeFor(Teleport.Tier.SHORT, 100))
        assertEquals(200, Teleport.feeFor(Teleport.Tier.LONG, 1000))
    }

    @Test fun shortBidirectionalTeleportDeductsAndMoves() {
        val s = stateAt("柳溪镇", 20)
        val r = Teleport.command(s, "传送至青河县")
        assertTrue(r.success)
        assertEquals("青河县", s.location)
        assertEquals(11, s.inventory["下品灵石"])
        assertTrue("tp_liuxi" in s.exploredTeleportIds)
        assertTrue("tp_qinghe" in s.exploredTeleportIds)
    }

    @Test fun insufficientStonesNoDeductNoMove() {
        val s = stateAt("柳溪镇", 8)
        val r = Teleport.command(s, "传送至青河县")
        assertFalse(r.success)
        assertEquals("柳溪镇", s.location)
        assertEquals(8, s.inventory["下品灵石"])
        assertEquals(-1L, s.lastTeleportGameMinute)
    }

    @Test fun cooldownBlocksSecondJumpAt119AllowsAt120() {
        val s = stateAt("柳溪镇", 100)
        assertTrue(Teleport.command(s, "传送至青河县").success)
        s.minute += 119
        val blocked = Teleport.command(s, "传送至柳溪镇")
        assertFalse(blocked.success)
        assertEquals("青河县", s.location)
        assertEquals(91, s.inventory["下品灵石"])
        s.minute += 1
        assertTrue(Teleport.command(s, "传送至柳溪镇").success)
        assertEquals("柳溪镇", s.location)
        assertEquals(82, s.inventory["下品灵石"])
    }

    @Test fun noNodeHereRejected() {
        val s = stateAt("临江府", 100)
        assertFalse(Teleport.command(s, "传送至柳溪镇").success)
        assertEquals(100, s.inventory["下品灵石"])
    }

    @Test fun bareCommandOnlyReportsInfo() {
        val s = stateAt("柳溪镇", 100)
        val r = Teleport.command(s, "传送阵")
        assertTrue(r.success)
        assertEquals("柳溪镇", s.location)
        assertEquals(100, s.inventory["下品灵石"])
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val s = stateAt("青河县", 11)
        s.exploredTeleportIds.addAll(listOf("tp_liuxi", "tp_qinghe"))
        s.lastTeleportGameMinute = 123456L
        val back = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(listOf("tp_liuxi", "tp_qinghe"), back.exploredTeleportIds)
        assertEquals(123456L, back.lastTeleportGameMinute)
        val old = SaveCodec.decode(emptyMap()).state
        assertTrue(old.exploredTeleportIds.isEmpty())
        assertEquals(-1L, old.lastTeleportGameMinute)
    }
}
