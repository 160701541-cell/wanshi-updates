package com.wanshi.game.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分层几何 LOD 策略单测：近景保真、远景收敛、迟滞防抖、实例化分组。 */
class LodPolicyTest {

    @Test fun nearBuildingIsLod0FarIsLod2() {
        assertEquals(LodPolicy.Tier.LOD0,
            LodPolicy.tierFor(LodPolicy.Category.BUILDING, 10f))
        assertEquals(LodPolicy.Tier.LOD1,
            LodPolicy.tierFor(LodPolicy.Category.BUILDING, 60f))
        assertEquals(LodPolicy.Tier.LOD2,
            LodPolicy.tierFor(LodPolicy.Category.BUILDING, 200f))
    }

    @Test fun nearDetailNotFlattenedToMeetTotalBudget() {
        for (cat in LodPolicy.Category.values()) {
            assertTrue("$cat LOD0 必须显著高于 LOD1，禁止一刀削平",
                LodPolicy.nearDetailProtected(cat))
            assertTrue(LodPolicy.spec(cat, LodPolicy.Tier.LOD0).triangleTarget >
                LodPolicy.spec(cat, LodPolicy.Tier.LOD2).triangleTarget)
        }
    }

    @Test fun hysteresisPreventsTierFlicker() {
        // 建筑 LOD0 边界 35m，迟滞 4m 内保持 LOD0
        assertEquals(LodPolicy.Tier.LOD0, LodPolicy.tierFor(
            LodPolicy.Category.BUILDING, 38f, LodPolicy.Tier.LOD0))
        assertEquals(LodPolicy.Tier.LOD1, LodPolicy.tierFor(
            LodPolicy.Category.BUILDING, 41f, LodPolicy.Tier.LOD0))
    }

    @Test fun repeatedPropsShareInstanceGroup() {
        val a = LodPolicy.instanceGroup("stall", LodPolicy.Tier.LOD1, "pbr-atlas")
        val b = LodPolicy.instanceGroup("stall", LodPolicy.Tier.LOD1, "pbr-atlas")
        assertEquals(a, b)
        assertTrue(a != LodPolicy.instanceGroup("stall", LodPolicy.Tier.LOD0, "pbr-atlas"))
    }

    @Test fun visibleEstimateUsesTierNotStaticTotal() {
        val near = LodPolicy.visibleTriangleEstimate(
            listOf(LodPolicy.Category.BUILDING to 10f))
        val far = LodPolicy.visibleTriangleEstimate(
            listOf(LodPolicy.Category.BUILDING to 200f))
        assertTrue(near > far * 5)
    }

    @Test fun invisibleFaceRulesCoverGroundedAndCovered() {
        assertTrue(LodPolicy.InvisibleFaceRule.GROUNDED_BOX_BOTTOM in
            LodPolicy.invisibleFaceRules)
        assertTrue(LodPolicy.InvisibleFaceRule.COVERED_PLANE in
            LodPolicy.invisibleFaceRules)
    }
}
