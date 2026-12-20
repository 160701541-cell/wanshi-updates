package com.wanshi.game.render3d
import org.junit.Assert.*
import org.junit.Test
class BodyPartsTest {
    @Test fun severArmDistalFallsAndBleeds() {
        val b = Body(); val r = b.hit(BodyPart.UPPER_ARM_L, DamageKind.CUT, 120f)
        assertTrue(r.contains("断裂")); assertTrue(b.parts[BodyPart.HAND_L]!!.severed)
        assertEquals(1, b.severedLimbs.size)
        repeat(60) { b.step(0.1f) }; assertTrue(b.severedLimbs[0].settled); assertTrue(b.bloodPoolMl > 0f)
    }
    @Test fun bleedToDeathAndBurn() {
        val b = Body(); b.hit(BodyPart.TORSO, DamageKind.CUT, 60f)
        var s = ""; repeat(200) { s = b.step(0.5f) }; assertTrue(b.dead)
        val c = Body(); c.hit(BodyPart.FOREARM_R, DamageKind.BURN, 80f); assertTrue(c.parts[BodyPart.FOREARM_R]!!.burn > 0.8f)
    }
    @Test fun organsHundredsAndInnerSight() {
        assertTrue(Organs.all.size > 300)
        val b = Body(); b.hit(BodyPart.TORSO, DamageKind.PIERCE, 30f); assertTrue(b.innerSight().isNotEmpty())
    }
}
