package com.wanshi.game

import com.wanshi.game.core.GameEventBus
import com.wanshi.game.core.SystemRegistry
import com.wanshi.game.data.ContentTables
import com.wanshi.game.settings.GameSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchitectureTest {

    @Test
    fun registryHasBuiltInsInEveryCategory() {
        SystemRegistry.registerBuiltIns()
        assertTrue(SystemRegistry.all().size >= 28)
        for (category in SystemRegistry.Category.values()) {
            assertTrue(
                "分类 ${category.label} 应有登记系统",
                SystemRegistry.byCategory(category).isNotEmpty()
            )
        }
        assertNotNull(SystemRegistry.find("war"))
        assertNotNull(SystemRegistry.find("npc-api"))
        // 幂等：重复登记内置清单不重复添加
        val before = SystemRegistry.all().size
        SystemRegistry.registerBuiltIns()
        assertEquals(before, SystemRegistry.all().size)
        // id 全局唯一
        val ids = SystemRegistry.all().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun eventBusDeliversInOrderAndClears() {
        GameEventBus.clear()
        val received = mutableListOf<String>()
        GameEventBus.subscribe("war-declared") { received += "a:${it.detail}" }
        GameEventBus.subscribeAll { received += "all:${it.type}" }
        GameEventBus.publish(
            GameEventBus.Event("war-declared", "diplomacy", day = 100, detail = "北境")
        )
        GameEventBus.publish(
            GameEventBus.Event("harvest", "economy", day = 101)
        )
        assertEquals(listOf("a:北境", "all:war-declared", "all:harvest"), received)
        GameEventBus.clear()
        assertEquals(0, GameEventBus.listenerCount("war-declared"))
    }

    @Test
    fun settingsRoundTripAndClamp() {
        val settings = GameSettings(
            fontScale = 1.2f,
            animationsEnabled = false,
            worldClockSpeed = 2.0f,
            ambushWarning = false,
            warReportDetail = 2,
            lastTab = "world"
        )
        assertEquals(settings, GameSettings.decode(settings.encode()))
        // 损坏/越界值回退到安全范围，不崩
        val repaired = GameSettings.decode(
            mapOf(
                "fontScale" to "99",
                "worldClockSpeed" to "abc",
                "warReportDetail" to "-5",
                "unknownFutureField" to "x"
            )
        )
        assertEquals(1.4f, repaired.fontScale)
        assertEquals(1.0f, repaired.worldClockSpeed)
        assertEquals(0, repaired.warReportDetail)
        assertEquals(GameSettings(), GameSettings.decode(emptyMap()))
    }

    @Test
    fun contentTablesAggregateExistingData() {
        val tables = ContentTables.tables()
        assertEquals(listOf("items", "techniques", "grades"), tables.map { it.id })
        assertTrue(tables.all { it.entryCount > 0 && it.categories.isNotEmpty() })
        assertEquals(tables.sumOf { it.entryCount }, ContentTables.totalEntries())
        assertTrue(tables.first { it.id == "grades" }.categories.contains("棱彩"))
    }
}
