package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeWorldTest {

    @Test fun businessChainUpgradesAndSettles() {
        val s = GameState(silver = 5000)
        var out = WorldEngine.perform(s, "摆摊", seed = 1)
        assertTrue(out.success)
        assertEquals(1, s.businessTier)
        out = WorldEngine.perform(s, "开酒楼", seed = 2)
        assertEquals(2, s.businessTier)
        assertEquals("酒楼", s.businessType)
        out = WorldEngine.perform(s, "雇人", seed = 3)
        assertTrue(out.success)
        assertEquals(1, s.employees)
        // 每日结算有营收记录。
        s.day = 5; s.businessDay = -1
        val messages = Business.settleDay(s)
        assertTrue(messages.any { it.contains("经营结算") })
        // 本钱不足不能升级。
        val poor = GameState(silver = 10)
        assertTrue(!WorldEngine.perform(poor, "摆摊", seed = 1).success)
        assertEquals(0, poor.businessTier)
    }

    @Test fun eventPoolTriggersByConditionWithCooldown() {
        val s = GameState(silver = 1000, businessTier = 2, businessType = "酒楼")
        var fired = 0
        for (day in 1..60) {
            s.day = (day % 28) + 1
            s.month = (day / 28) + 1
            fired += EventPool.settleDay(s).size
        }
        assertTrue(fired > 0)
        // 无产业无恶名时经营/寻仇事件不触发。
        val plain = GameState()
        val eligibleTitles = EventPool.EVENTS
            .filter { it.condition(plain) }.map { it.title }
        assertTrue(eligibleTitles.none { it.contains("保护费") || it.contains("寻仇") })
    }

    @Test fun freeActionAlwaysRespondsWithCostOrOptions() {
        val s = GameState(background = "农户人家")
        Origins.applyTo(s)
        val farm = WorldEngine.perform(s, "我想种田", seed = 1)
        assertTrue(farm.success)
        assertTrue(farm.message.contains("相近可执行"))
        val unknown = WorldEngine.perform(s, "我想飞到月亮上去", seed = 1)
        assertTrue(!unknown.success)
        assertTrue(unknown.message.contains("可做的是"))
        assertTrue(unknown.message.contains("API"))
        // P4.32 起义已是真系统：天下尚安时起义被拦并说明门槛。
        val rebel = WorldEngine.perform(s, "我要造反称帝", seed = 1)
        assertTrue(rebel.message.contains("起义"))
    }

    @Test fun businessSaveRoundTrip() {
        val s = GameState(businessTier = 3, businessType = "镖局", employees = 5)
        s.eventCooldowns["fire"] = 100
        val decoded = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(3, decoded.businessTier)
        assertEquals("镖局", decoded.businessType)
        assertEquals(5, decoded.employees)
        assertEquals(100L, decoded.eventCooldowns["fire"])
        val legacy = SaveCodec.decode(mapOf("name" to "旧人")).state
        assertEquals(0, legacy.businessTier)
    }
}
