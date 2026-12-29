package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Feed 36 条第一批（v0.4.49 候选）：
 * D24 Equilibrium 快慢状态、D26 关系五类五档+雾、E29 缺货平滑定价。
 * 数字量级对 cluster-d/cluster-e 原型（连骂 3 天次晨 anger≈0.04、
 * resentment≈0.45；缺货 10 tick 末价 21.261、丰收 5.581）。
 */
class FeedBatch1Test {

    // ---- D24 快慢状态 ----

    @Test fun threeDaysOfInsultsAngerFadesResentmentStays() {
        val state = GameState()
        val person = state.people.first { it.id == "npc_vendor" }
        repeat(3) {
            Relationships.applyInsult(state, person)
            state.day += 1
            Relationships.settleDay(state)
        }
        val rel = Relationships.ofPerson(state, person)
        // 次晨怒气基本消散（原型 0.042），怨恨保留四成上下（原型 44.6）。
        assertTrue("anger=${rel.anger}", rel.anger in 0.02..0.08)
        assertTrue("resentment=${rel.resentment}", rel.resentment in 38..52)
        // mood 过夜回归中性 60 附近。
        assertTrue("mood=${person.mood}", person.mood in 55..65)
    }

    @Test fun settleDayIsIdempotentWithinSameDay() {
        val state = GameState()
        val person = state.people.first()
        Relationships.applyInsult(state, person)
        Relationships.settleDay(state)
        val angerAfterFirst = Relationships.ofPerson(state, person).anger
        val resentAfterFirst = Relationships.ofPerson(state, person).resentmentExact
        Relationships.settleDay(state)
        Relationships.settleDay(state)
        val rel = Relationships.ofPerson(state, person)
        assertEquals(angerAfterFirst, rel.anger, 0.0)
        assertEquals(resentAfterFirst, rel.resentmentExact, 0.0)
    }

    @Test fun sameInsultHurtsMoreWithOldGrudge() {
        val calm = RelationshipState(toId = "a", kind = "npc", resentment = 0)
        val grudging = RelationshipState(toId = "b", kind = "npc", resentment = 80)
        Relationships.insult(calm)
        Relationships.insult(grudging)
        assertTrue(grudging.anger > calm.anger)
        val trusting = RelationshipState(toId = "c", kind = "npc", trust = 100)
        Relationships.insult(trusting)
        assertTrue(trusting.anger < calm.anger)
    }

    @Test fun idleClosenessDecaysSlowlyKinSlower() {
        val state = GameState()
        val person = state.people.first { it.id == "npc_vendor" }
        Relationships.changePerson(state, person, closenessDelta = 60)
        // 久疏 31 天起微衰：连结 30 天，60 -> 约 58（×0.999^30）。
        repeat(62) {
            state.day += 1
            Relationships.settleDay(state)
        }
        val rel = Relationships.ofPerson(state, person)
        assertTrue("closeness=${rel.closeness}", rel.closeness in 55..59)
        assertEquals(rel.closeness, person.affinity) // 镜像同步
    }

    // ---- D26 五类五档 + 雾 ----

    @Test fun legacyKindsParseIntoFiveKinds() {
        assertEquals(RelationKind.KIN, RelationKind.parse("家人·父亲"))
        assertEquals(RelationKind.KIN, RelationKind.parse("亲族·母亲"))
        assertEquals(RelationKind.INLAW, RelationKind.parse("姻亲·岳父"))
        assertEquals(RelationKind.TEACHER, RelationKind.parse("师生"))
        assertEquals(RelationKind.CLASSMATE, RelationKind.parse("同年"))
        assertEquals(RelationKind.NATIVE, RelationKind.parse("同乡"))
        assertEquals(RelationKind.OTHER, RelationKind.parse("npc"))
        assertEquals(RelationKind.OTHER, RelationKind.parse("隐藏·旧识"))
        assertTrue(RelationKind.NATIVE.publicKind)
        assertTrue(RelationKind.CLASSMATE.publicKind)
        assertFalse(RelationKind.KIN.publicKind)
    }

    @Test fun tiersCoverFiveGradesWithResentmentOverride() {
        fun tierOf(closeness: Int, resentment: Int = 0) =
            RelationshipState(toId = "x", kind = "npc",
                closeness = closeness, resentment = resentment)
        assertEquals(0, tierOf(0).tier())
        assertEquals(1, tierOf(5).tier())
        assertEquals(2, tierOf(20).tier())
        assertEquals(3, tierOf(40).tier())
        assertEquals(4, tierOf(70).tier())
        assertEquals("亲近", tierOf(70).tierLabel())
        assertEquals("心怀怨恨", tierOf(90, resentment = 50).tierLabel())
    }

    @Test fun secondDegreeKinTieHiddenByFogUntilInvestigated() {
        val state = GameState()
        // A-B 一度，B-C 师生（二度，非公开），B-D 同乡（二度，公开）。
        Relationships.changeBetween(state, "npc_a", "npc_b", closenessDelta = 50)
        Relationships.setKind(state, "npc_b", "npc_c", RelationKind.TEACHER)
        Relationships.changeBetween(state, "npc_b", "npc_c", closenessDelta = 60)
        Relationships.setKind(state, "npc_b", "npc_d", RelationKind.NATIVE)
        Relationships.changeBetween(state, "npc_b", "npc_d", closenessDelta = 30)
        val outer = RelationGraph.outerRing(state, "npc_a")
        val outerIds = outer.map { it.otherId }.toSet()
        assertFalse("未探查师生二度边应被雾遮住", "npc_c" in outerIds)
        assertTrue("同乡公开二度边可见", "npc_d" in outerIds)
        assertFalse("一度关系不进外圈", "npc_b" in outerIds)
        val investigated = RelationGraph.outerRing(
            state, "npc_a", investigated = setOf("npc_c"))
        assertTrue("探查后师生边可见",
            investigated.any { it.otherId == "npc_c" })
    }

    @Test fun oldSaveKindAndDimensionsSurviveMigration() {
        // 旧格式 8 字段记录（无 anger/精确值）+ 旧 kind "家人·父亲"。
        val sep = "\u001F"; val rec = "\u001E"
        val legacy = "v1" + rec + listOf(
            "player", "fam_father", "家人·父亲", "66", "40", "30", "5", "12"
        ).joinToString(sep)
        val decoded = Relationships.decode(legacy)
        val rel = decoded.getValue("fam_father")
        assertEquals(66, rel.closeness)
        assertEquals(40, rel.trust)
        assertEquals(5, rel.resentment)
        assertEquals(RelationKind.KIN, rel.kindEnum())
        assertEquals(0.0, rel.anger, 0.0)
        // 新格式往返保 anger/精确值。
        rel.anger = 0.5; rel.resentmentExact = 44.6; rel.closenessExact = 65.5
        val roundTrip = Relationships.decode(Relationships.encode(decoded))
        assertEquals(rel, roundTrip.getValue("fam_father"))
    }

    @Test fun saveRoundTripKeepsNewFieldsAndOldSaveDefaults() {
        val state = GameState()
        state.marketShortagePermille["白米"] = 375
        state.relationshipSettleDay = 123L
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(375, restored.marketShortagePermille["白米"])
        assertEquals(123L, restored.relationshipSettleDay)
        // 旧存档无新字段：默认空表/-1，不崩。
        val encoded = SaveCodec.encode(GameState()).toMutableMap()
        encoded.remove("marketShortagePermille")
        encoded.remove("relationshipSettleDay")
        val old = SaveCodec.decode(encoded).state
        assertTrue(old.marketShortagePermille.isEmpty())
        assertEquals(-1L, old.relationshipSettleDay)
    }

    // ---- E29 缺货平滑定价 ----

    private fun runMarket(
        demand: Double, supply: Double, stock0: Double, ticks: Int = 10
    ): Pair<Double, List<Double>> {
        var price = 10.0
        var stock = stock0
        val traded = mutableListOf<Double>()
        repeat(ticks) {
            val t = minOf(demand, supply + stock)
            traded.add(t)
            stock = stock + supply - t
            price = MarketPricing.reprice(price, 10, demand, supply, stock)
        }
        return price to traded
    }

    @Test fun shortageRaisesPriceAndCutsTradedVolume() {
        val (price, traded) = runMarket(demand = 100.0, supply = 40.0, stock0 = 20.0)
        assertEquals(listOf(60.0) + List(9) { 40.0 }, traded)
        assertEquals(21.261, price, 0.01)
        assertEquals(0.4, MarketPricing.shortageRate(100.0, 60.0), 1e-9)
        assertEquals(0.6, MarketPricing.shortageRate(100.0, 40.0), 1e-9)
    }

    @Test fun harvestLowersPriceNormalMarketStays() {
        val (harvestPrice, harvestTraded) =
            runMarket(demand = 100.0, supply = 160.0, stock0 = 100.0)
        assertTrue(harvestTraded.all { it == 100.0 })
        assertEquals(5.581, harvestPrice, 0.01)
        val (normalPrice, _) = runMarket(demand = 100.0, supply = 100.0, stock0 = 100.0)
        assertEquals(10.0, normalPrice, 1e-9)
    }

    @Test fun extremeShortageClampsAndEmptyMarketDoesNotMove() {
        val (price, _) = runMarket(demand = 1000.0, supply = 0.0, stock0 = 0.0, ticks = 30)
        assertEquals(30.0, price, 1e-9) // base×3 上限
        assertEquals(10.0, MarketPricing.reprice(10.0, 10, 0.0, 0.0, 0.0), 0.0)
        assertEquals(0.0, MarketPricing.shortageRate(0.0, 0.0), 0.0)
        // 确定性：同输入重跑逐位一致。
        assertEquals(runMarket(100.0, 40.0, 20.0).first,
            runMarket(100.0, 40.0, 20.0).first, 0.0)
    }

    @Test fun stockCurveIsSmoothMonotonicNoStepJumps() {
        var prev = Economy.stockPercent(0)
        assertTrue(prev in 155..170)
        for (stock in 1..80) {
            val pct = Economy.stockPercent(stock)
            assertTrue("stock=$stock pct=$pct prev=$prev", pct <= prev)
            assertTrue("跨档跳价 stock=$stock", prev - pct <= 13)
            prev = pct
        }
        assertEquals(100, Economy.stockPercent(12))
        assertTrue(Economy.stockPercent(40) in 65..75)
    }

    @Test fun shortageEmaTracksAndStaysBounded() {
        var ema = 0
        repeat(10) {
            ema = MarketPricing.updateShortageEmaPermille(ema, 100.0, 40.0)
        }
        // 缺货率恒 0.6，EMA 应逼近 600 千分比。
        assertTrue("ema=$ema", ema in 540..600)
        assertEquals(0, MarketPricing.updateShortageEmaPermille(0, 0.0, 0.0))
    }
}
