package com.wanshi.game

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldEnvironmentTest {
    @Test
    fun everyTravelDestinationHasVisibleSceneDetails() {
        val destinations = listOf(
            "柳溪镇", "集市", "镇外田地", "溪边", "山林", "山中古观",
            "医馆", "作坊", "书斋", "静室", "住处", "青河县", "修仙坊市", "临江府"
        )
        destinations.forEach { place ->
            val profile = WorldEnvironment.profile(place)
            assertTrue("$place 缺少场景描述", profile.description.isNotBlank())
            assertFalse("$place 没有可见细节", profile.visibleDetails.isEmpty())
            assertFalse("$place 没有活动提示", profile.commonActivities.isEmpty())
        }
    }

    @Test
    fun unknownLocationDoesNotInventSpecificLandmarks() {
        val profile = WorldEnvironment.profile("未命名地点")
        assertTrue(profile.description.contains("尚无完整的场景记录"))
        assertTrue(profile.visibleDetails.contains("尚未记录具体地标"))
    }
}
