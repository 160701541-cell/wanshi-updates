package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonUiTest {
    @Test fun mortalTierIsPlainAndLocalOnly() {
        val s = GameState(cultivation = 0)
        assertEquals(0, HorizonUi.tierLevel(s))
        assertEquals(listOf("乡里动态"), HorizonUi.tier(s).layers)
        val feed = HorizonUi.worldFeed(s)
        assertTrue(feed.none { it.category == "列国" || it.category == "势力" })
    }

    @Test fun realmUnlocksRicherInterface() {
        val mortal = HorizonUi.tier(GameState(cultivation = 0))
        val foundation = HorizonUi.tier(GameState(cultivation = 150))
        val nascent = HorizonUi.tier(GameState(cultivation = 1000))
        assertTrue(foundation.sceneHeightDp > mortal.sceneHeightDp)
        assertTrue(foundation.layers.size > mortal.layers.size)
        assertTrue(nascent.layers.contains("棱彩饰纹"))
        assertTrue(nascent.borderDp > foundation.borderDp)
    }

    @Test fun feedGrowsWithHorizonAndDedupes() {
        val s = GameState(cultivation = 400)
        s.journal.add(0, "宗门大战爆发，天下震动。")
        s.journal.add(0, "宗门大战爆发，天下震动。")
        s.warLog.add("军团战 胜 斩获粮草")
        val feed = HorizonUi.worldFeed(s)
        assertTrue(feed.any { it.category == "势力" })
        assertTrue(feed.any { it.category == "列国" })
        assertTrue(feed.any { it.category == "战报" })
        assertEquals(feed.size, feed.distinctBy { it.category + it.text }.size)
        assertTrue(feed.size <= 6)
    }

    @Test fun sceneMoodFollowsTimeAndWeather() {
        val night = GameState(hour = 23)
        assertEquals("夜幕", HorizonUi.sceneMood(night).label)
        val day = GameState(hour = 10, month = 4)
        assertTrue(HorizonUi.sceneMood(day).tintAlpha in 0f..0.5f)
    }

    @Test fun chronicleStartsWithCurrentLife() {
        val s = GameState(cultivation = 50)
        val nodes = HorizonUi.chronicleNodes(s)
        assertTrue(nodes.first().contains("第1世"))
        assertTrue(nodes.first().contains("炼气"))
    }
}
