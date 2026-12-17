package com.wanshi.game

import org.junit.Assert.*
import org.junit.Test

class InheritanceLedgerTest {
    @Test fun achievementSettledOnceAcrossLives() {
        val settled = mutableSetOf<String>()
        val first = InheritanceLedger.settle(2, 6, 500_000, 120, 3, 96,
            listOf("筑基有成", "桃李满门"), settled)
        assertEquals(2, first.newAchievements.size)
        assertTrue(first.total > 200)
        // 复活后重复达成同一成就：不给点，账单标注跳过
        val second = InheritanceLedger.settle(2, 6, 500_000, 120, 3, 96,
            listOf("筑基有成", "桃李满门", "金丹大道"), settled)
        assertEquals(listOf("金丹大道"), second.newAchievements)
        assertEquals(2, second.skippedAchievements.size)
        assertEquals(first.total - 25, second.total) // 少一个新成就的25点
        assertTrue(second.lines.any { it.note.contains("已结算") })
        println("LEDGER first=${first.total} second=${second.total}")
    }

    @Test fun presetRoundTripAndReviveTiers() {
        val preset = InheritanceLedger.IdentityPreset("农户", "三代同堂",
            listOf("tough", "smart"), 42)
        assertEquals(preset, InheritanceLedger.IdentityPreset.decode(preset.encode()))
        assertTrue(InheritanceLedger.ReviveTier.SAME_IDENTITY.cost >
            InheritanceLedger.ReviveTier.SOUL_REBIRTH.cost)
        assertEquals(0, InheritanceLedger.ReviveTier.FRESH.cost)
    }
}
