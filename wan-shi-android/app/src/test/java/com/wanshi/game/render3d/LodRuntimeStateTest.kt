package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** LOD 逐实体状态回归：阈值迟滞、升级方向、实体回收与输入边界。 */
class LodRuntimeStateTest {

    @Test fun firstObservationUsesDistanceTier() {
        val state = LodRuntimeState(LodPolicy.Category.BUILDING)
        assertEquals(LodPolicy.Tier.LOD0, state.update(7, 35f))
        assertEquals(LodPolicy.Tier.LOD1, state.update(8, 60f))
        assertEquals(LodPolicy.Tier.LOD2, state.update(9, 120f))
    }

    @Test fun downgradeWaitsUntilBoundaryPlusFourMeters() {
        val state = LodRuntimeState(LodPolicy.Category.BUILDING)
        assertEquals(LodPolicy.Tier.LOD0, state.update(1, 10f))
        assertEquals(LodPolicy.Tier.LOD0, state.update(1, 39f))
        assertEquals(LodPolicy.Tier.LOD1, state.update(1, 39.01f))
        assertEquals(LodPolicy.Tier.LOD1, state.update(1, 94f))
        assertEquals(LodPolicy.Tier.LOD2, state.update(1, 94.01f))
    }

    @Test fun upgradeIsImmediateWhenApproaching() {
        val state = LodRuntimeState(LodPolicy.Category.BUILDING)
        assertEquals(LodPolicy.Tier.LOD2, state.update(1, 150f))
        assertEquals(LodPolicy.Tier.LOD1, state.update(1, 90f))
        assertEquals(LodPolicy.Tier.LOD0, state.update(1, 35f))
    }

    @Test fun hysteresisIsPerEntity() {
        val state = LodRuntimeState(LodPolicy.Category.BUILDING)
        state.update(1, 10f)
        state.update(2, 100f)
        assertEquals(LodPolicy.Tier.LOD0, state.update(1, 38f))
        assertEquals(LodPolicy.Tier.LOD2, state.current(2))
        assertEquals(2, state.trackedCount)
    }

    @Test fun forgetAndClearPreventStaleTierReuse() {
        val state = LodRuntimeState(LodPolicy.Category.BUILDING)
        state.update(1, 10f)
        state.forget(1)
        assertNull(state.current(1))
        assertEquals(LodPolicy.Tier.LOD1, state.update(1, 60f))
        state.clear()
        assertEquals(0, state.trackedCount)
        assertNull(state.current(1))
    }

    @Test fun invalidDistancesAndHysteresisAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            LodRuntimeState(LodPolicy.Category.BUILDING, Float.NaN)
        }
        val state = LodRuntimeState(LodPolicy.Category.BUILDING)
        assertThrows(IllegalArgumentException::class.java) { state.update(1, -1f) }
        assertThrows(IllegalArgumentException::class.java) { state.update(1, Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { state.update(1, Float.POSITIVE_INFINITY) }
        assertTrue(state.trackedCount == 0)
    }
}
