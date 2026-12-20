package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KarmaTest {

    @Test fun classifyByFactsNotClaims() {
        assertEquals(Karma.KillKind.INNOCENT, Karma.classify())
        assertEquals(Karma.KillKind.TREASURE,
            Karma.classify(contestedTreasure = true))
        assertEquals(Karma.KillKind.SELF_DEFENSE,
            Karma.classify(victimAttackedFirst = true, contestedTreasure = true))
        assertEquals(Karma.KillKind.ACCIDENTAL,
            Karma.classify(accidental = true, victimAttackedFirst = true))
        assertEquals(Karma.KillKind.TEAMMATE,
            Karma.classify(teammateDealtKillingBlow = true, accidental = true))
        assertEquals(Karma.KillKind.BEAST,
            Karma.classify(victimIsBeast = true, teammateDealtKillingBlow = true))
    }

    @Test fun debtTableAndCapClamp() {
        val s = GameState()
        assertEquals("", Karma.applyKill(s, Karma.KillKind.TREASURE))
        assertEquals("", Karma.applyKill(s, Karma.KillKind.SELF_DEFENSE))
        assertEquals("", Karma.applyKill(s, Karma.KillKind.BEAST))
        assertEquals(0, s.karmicDebt)
        Karma.applyKill(s, Karma.KillKind.ACCIDENTAL)
        assertEquals(8, s.karmicDebt)
        Karma.applyKill(s, Karma.KillKind.TEAMMATE)
        assertEquals(23, s.karmicDebt)
        Karma.applyKill(s, Karma.KillKind.INNOCENT)
        assertEquals(48, s.karmicDebt)
        repeat(3) { Karma.applyKill(s, Karma.KillKind.INNOCENT) }
        assertEquals(Karma.CAP, s.karmicDebt) // 钳制到顶，不溢出
    }

    @Test fun settleLethalSingleEntryFactsAndZeroText() {
        val s = GameState()
        // 无事实默认滥杀 +25；夺宝/自卫/猎兽 0 且明示不积
        assertTrue(Karma.settleLethal(s).contains("业障+25"))
        assertEquals(25, s.karmicDebt)
        assertTrue(Karma.settleLethal(s, contestedTreasure = true)
            .contains("杀人夺宝，不积业障"))
        assertTrue(Karma.settleLethal(s, victimAttackedFirst = true)
            .contains("自卫反击，不积业障"))
        assertTrue(Karma.settleLethal(s, victimIsBeast = true)
            .contains("猎兽，不积业障"))
        assertEquals(25, s.karmicDebt)
        // 借刀 +15、误伤 +8；到顶钳制且绝慧拦截
        Karma.settleLethal(s, teammateDealtKillingBlow = true)
        Karma.settleLethal(s, accidental = true)
        assertEquals(48, s.karmicDebt)
        repeat(3) { Karma.settleLethal(s) }
        assertEquals(Karma.CAP, s.karmicDebt)
        assertTrue(Karma.breakthroughBlock(s)!!.contains("绝慧"))
    }

    @Test fun omenThresholdsAreDeterministic() {
        val s = GameState()
        s.karmicDebt = 49
        assertEquals("", Karma.omen(s))
        s.karmicDebt = 50
        assertTrue(Karma.omen(s).contains("心魔渐生"))
        s.karmicDebt = 80
        assertTrue(Karma.omen(s).contains("慧光蒙尘"))
        s.karmicDebt = 100
        assertTrue(Karma.omen(s).contains("绝慧"))
    }

    @Test fun fullDebtBlocksBreakthroughNinetyNineDoesNot() {
        val s = GameState(location = "静室", health = 100)
        s.cultivation = 500
        s.inventory["聚气散"] = 1
        s.karmicDebt = 99
        assertFalse(Cultivation.breakthroughRejection(s)
            ?.contains("绝慧") ?: false)
        s.karmicDebt = 100
        val rejection = Cultivation.breakthroughRejection(s)
        assertTrue(rejection!!.contains("绝慧"))
        val attempts = s.breakthroughAttempts
        val out = Cultivation.breakthrough(s)
        assertFalse(out.success)
        assertEquals(attempts, s.breakthroughAttempts) // 拦截不扣尝试/灵物
        assertEquals(1, s.inventory["聚气散"])
    }

    @Test fun debtLowersBreakthroughChance() {
        val clean = GameState(location = "静室", health = 90)
        clean.cultivation = 80
        val laden = GameState(location = "静室", health = 90)
        laden.cultivation = 80
        laden.karmicDebt = 50
        assertEquals(10, Karma.breakthroughPenalty(laden))
        assertEquals(Cultivation.breakthroughChance(clean) - 10,
            Cultivation.breakthroughChance(laden))
    }

    @Test fun relicRedeemConsumesAndClamps() {
        val s = GameState()
        s.karmicDebt = 12
        s.inventory["灵芝"] = 1
        s.inventory["清心丹"] = 2
        // 未指定：先用抵消量最小的清心丹，不误耗灵芝。
        val out = Karma.command(s, "抵消业障")
        assertTrue(out.success)
        assertEquals(7, s.karmicDebt)
        assertEquals(1, s.inventory["清心丹"])
        assertEquals(1, s.inventory["灵芝"])
        // 指定大灵宝抵小业障：只抵到零，余量明示浪费。
        val out2 = Karma.command(s, "以灵芝抵消业障")
        assertTrue(out2.success)
        assertEquals(0, s.karmicDebt)
        assertTrue(out2.message.contains("散入天地"))
        assertFalse(s.inventory.containsKey("灵芝"))
    }

    @Test fun redeemRefusalsConsumeNothing() {
        val noDebt = GameState()
        noDebt.inventory["灵芝"] = 1
        assertFalse(Karma.command(noDebt, "抵消业障").success)
        assertEquals(1, noDebt.inventory["灵芝"])

        val noRelic = GameState()
        noRelic.karmicDebt = 30
        assertFalse(Karma.command(noRelic, "抵消业障").success)
        assertEquals(30, noRelic.karmicDebt)
        assertFalse(Karma.command(noRelic, "以灵芝抵消业障").success)
        assertEquals(30, noRelic.karmicDebt)
    }

    @Test fun murderAndHiredKillingAccrueDebt() {
        val s = GameState()
        WorldEngine.perform(s, "杀人", seed = 7)
        assertEquals(25, s.karmicDebt)
        // 黑市一日一市且有黑吃黑判定，多试几个种子取雇凶成交者。
        var hired: GameState? = null
        for (seed in 1..40) {
            val t = GameState(silver = 500)
            Consequences.blackMarket(t, "黑市雇凶", seed)
            if (t.karmicDebt > 0) { hired = t; break }
        }
        assertTrue(hired != null)
        assertEquals(15, hired!!.karmicDebt)
    }

    @Test fun saveRoundTripAndOldSaveDefaults() {
        val s = GameState()
        s.karmicDebt = 73
        val restored = SaveCodec.decode(SaveCodec.encode(s)).state
        assertEquals(73, restored.karmicDebt)
        val encoded = SaveCodec.encode(s).toMutableMap()
        encoded.remove("karmicDebt")
        assertEquals(0, SaveCodec.decode(encoded).state.karmicDebt)
        val corrupt = SaveCodec.encode(s).toMutableMap()
        corrupt["karmicDebt"] = "9999"
        assertEquals(Karma.CAP, SaveCodec.decode(corrupt).state.karmicDebt)
    }

    @Test fun restoreFromCarriesDebt() {
        val s = GameState()
        s.karmicDebt = 41
        val target = GameState()
        target.restoreFrom(s)
        assertEquals(41, target.karmicDebt)
    }
}
