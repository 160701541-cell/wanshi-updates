package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P2.5 corpus management: state-driven, deterministic, gated. */
class DialogueCorpusTest {

    private fun context(
        occupation: String = "农户",
        region: String = "柳溪镇",
        identity: String = "乡里人",
        personality: String = "温和",
        relationship: String = "陌生",
        situation: String = "白日",
        location: String = "柳溪镇",
        intent: DialogueIntent = DialogueIntent.CHAT,
        topic: String = ""
    ) = DialogueLibrary.CorpusContext(
        occupation, region, identity, personality,
        relationship, situation, location, intent, topic
    )

    @Test
    fun sameStateAndSeedAlwaysPickSameLine() {
        val ctx = context()
        assertEquals(
            DialogueLibrary.forContext(ctx, 42),
            DialogueLibrary.forContext(ctx.copy(), 42)
        )
        assertEquals(
            DialogueLibrary.stateHash(ctx, 42),
            DialogueLibrary.stateHash(ctx.copy(), 42)
        )
    }

    @Test
    fun changingAnyDimensionChangesSelection() {
        val base = context()
        val variants = listOf(
            base.copy(occupation = "医者"),
            base.copy(region = "临江府", location = "临江府"),
            base.copy(identity = "修士"),
            base.copy(personality = "爽直"),
            base.copy(relationship = "亲近"),
            base.copy(situation = "夜里"),
            base.copy(intent = DialogueIntent.GREETING)
        )
        variants.forEach { variant ->
            assertNotEquals(
                DialogueLibrary.stateHash(base, 7),
                DialogueLibrary.stateHash(variant, 7)
            )
        }
        // Relationship opening is part of the composed line.
        assertTrue(
            DialogueLibrary.forContext(base.copy(relationship = "亲近"), 7)
                .contains("惦记") ||
                DialogueLibrary.forContext(base.copy(relationship = "亲近"), 7)
                    .contains("自家人")
        )
        assertTrue(
            DialogueLibrary.forContext(base.copy(relationship = "交恶"), 7)
                .let { it.contains("没脸") || it.contains("没什么好说") || it.contains("有脸") }
        )
    }

    @Test
    fun everyOccupationHasItsOwnPool() {
        val occupations = listOf(
            "农户", "商贩", "工匠", "读书人", "医者", "修士", "旅人",
            "渔户", "药农", "猎户", "修士商贩"
        )
        occupations.forEach { occupation ->
            assertTrue(occupation, DialogueLibrary.occupations().contains(occupation))
            val lines = (0..30).map { DialogueLibrary.forOccupation(occupation, it) }.toSet()
            assertTrue(occupation, lines.size >= 5)
        }
        // Unknown trades fall back to traveller lines only, never to a
        // flattening of every pool that leaks other trades' facts.
        val fallback = (0..30).map { DialogueLibrary.forOccupation("不存在的职业", it) }.toSet()
        val traveller = (0..30).map { DialogueLibrary.forOccupation("旅人", it) }.toSet()
        assertEquals(traveller, fallback)
    }

    @Test
    fun occupationLinesDifferByTrade() {
        val farmer = DialogueLibrary.forContext(context(occupation = "农户"), 3)
        val healer = DialogueLibrary.forContext(
            context(occupation = "医者", identity = "医者"), 3
        )
        val fisher = DialogueLibrary.forContext(context(occupation = "渔户"), 3)
        assertNotEquals(farmer, healer)
        assertNotEquals(farmer, fisher)
        assertNotEquals(healer, fisher)
    }

    @Test
    fun regionIdentityPersonalitySituationDerivation() {
        assertEquals("临江府", DialogueLibrary.regionOf("临江府"))
        assertEquals("青河县", DialogueLibrary.regionOf("青河县"))
        assertEquals("坊市", DialogueLibrary.regionOf("修仙坊市"))
        assertEquals("山野", DialogueLibrary.regionOf("山林"))
        assertEquals("柳溪镇", DialogueLibrary.regionOf("集市"))

        val state = GameState(location = "临江府", hour = 22)
        val vendor = state.people.first { it.id == "npc_vendor" }
        assertEquals("行商", DialogueLibrary.identityOf(vendor))
        assertEquals(
            DialogueLibrary.personalityOf(vendor),
            DialogueLibrary.personalityOf(vendor.copy())
        )
        assertEquals("夜里", DialogueLibrary.situationOf(state, vendor))
        vendor.fatigue = 90
        assertEquals("疲惫", DialogueLibrary.situationOf(state, vendor))

        val ctx = DialogueLibrary.contextOf(
            state, vendor, null, DialogueIntent.CHAT, ""
        )
        assertEquals("临江府", ctx.region)
        assertEquals("行商", ctx.identity)
    }

    @Test
    fun sensitiveTopicsNeverDrawSpecificsFromCorpus() {
        val topics = listOf("玄色印记的来历", "账册上写了谁", "货单是谁的", "他的秘密", "幕后收货人是谁")
        topics.forEach { topic ->
            val line = DialogueLibrary.forContext(context(topic = topic), 5)
            assertFalse(line, line.contains("临江府商行"))
            assertFalse(line, line.contains("货仓"))
            assertTrue(
                line,
                line.contains("不便多说") || line.contains("不敢乱讲") ||
                    line.contains("知道得越少")
            )
            val person = PersonState("npc_x", "某人", "商贩")
            val topicLine = DialogueLibrary.forTopic(person, topic, 5)
            assertFalse(topicLine, topicLine.contains("临江府"))
        }
    }

    @Test
    fun corpusPoolsCoverAllDimensions() {
        val sizes = DialogueLibrary.poolSizes()
        listOf("occupation", "region", "identity", "personality", "relationship", "situation")
            .forEach { dimension ->
                assertTrue(dimension, (sizes[dimension] ?: 0) >= 10)
            }
        assertTrue(DialogueLibrary.totalLines() >= 150)
    }

    @Test
    fun stateDrivenReplyDiffersByRelationshipAndPlace() {
        val state = GameState(location = "柳溪镇", hour = 10)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = state.location
        val stranger = DialogueIntents.reply(
            state, vendor, null, DialogueIntent.GREETING, "你好", 11
        )
        val close = Relationships.changePerson(
            state, vendor, closenessDelta = 80, trustDelta = 60
        )
        val intimate = DialogueIntents.reply(
            state, vendor, close, DialogueIntent.GREETING, "你好", 11
        )
        assertNotEquals(stranger, intimate)

        // 地点维度参与选句；单个 seed 可能撞句，跨 seed 应有差异。
        val elsewhereLines = (1..12).map { seed ->
            state.location = "临江府"
            DialogueIntents.reply(state, vendor, close, DialogueIntent.CHAT, "", seed)
        }
        val homeLines = (1..12).map { seed ->
            state.location = "柳溪镇"
            DialogueIntents.reply(state, vendor, close, DialogueIntent.CHAT, "", seed)
        }
        assertTrue(homeLines.zip(elsewhereLines).any { (a, b) -> a != b })
        state.location = "柳溪镇"
        val home = DialogueIntents.reply(
            state, vendor, close, DialogueIntent.CHAT, "", 11
        )
        // Deterministic: same state again, same line.
        assertEquals(
            home,
            DialogueIntents.reply(state, vendor, close, DialogueIntent.CHAT, "", 11)
        )
    }

    @Test
    fun engineConversationUsesCorpusWithoutLeakingQuestFacts() {
        val state = GameState(location = "集市", hour = 10)
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        val outcome = WorldEngine.perform(state, "询问周掌柜：随意聊聊", seed = 9)
        assertTrue(outcome.success)
        assertFalse(outcome.message.contains("临江府商行"))
        assertFalse(outcome.message.contains("货仓"))
    }

    @Test
    fun curatedCorpusIntegrated940AndReachable() {
        assertEquals(940, DialogueCorpusPack.entries.size)
        assertEquals(940, DialogueCorpusPack.entries.map { it.id }.toSet().size)
        assertEquals(940, DialogueCorpusPack.entries.map { it.text }.toSet().size)
        assertEquals(940, DialogueLibrary.poolSizes()["curated"])
        // Shopkeeper topic lines actually trigger for a craftsman NPC.
        val craftsman = PersonState("npc_c", "孙木匠", "工匠", wealth = 800)
        val line = DialogueLibrary.forTopic(craftsman, "木器行家具怎么做", 3)
        assertTrue(line.isNotBlank())
        // Occupation aliases: county merchant speaks merchant corpus.
        val merchant = PersonState("npc_m", "钱掌柜", "县城商贩", wealth = 1500)
        assertTrue(DialogueLibrary.forTopic(merchant, "议价", 1).isNotBlank())
        assertTrue(DialogueCorpusPack.occupationAliases("县城商贩").contains("商贩"))
    }

    @Test
    fun everyEngineOccupationHasOwnLinePool() {
        // 引擎里出现的职业不得回落旅人台词（边军说渡口、船老大说驿站一眼假）。
        val engineOccupations = listOf(
            "农户", "商贩", "工匠", "读书人", "医者", "修士", "渔户", "药农",
            "猎户", "修士商贩", "县城商贩", "府城商贩", "边塞商贩", "渔港商贩",
            "边军守卒", "药谷医者", "采药人", "船老大", "化形妖修"
        )
        engineOccupations.forEach { occupation ->
            assertTrue(occupation, occupation in DialogueLibrary.occupations())
            val lines = (0..5).map { DialogueLibrary.forOccupation(occupation, it) }
            assertTrue(occupation, lines.all { it.isNotBlank() })
            assertTrue(occupation, lines.toSet().size >= 4)
        }
    }

    @Test
    fun corpusHasNoKnownTypos() {
        assertTrue(DialogueCorpusPack.entries.none { it.text.contains("硫确") })
    }

    @Test
    fun wealthTierGatesContradictoryLines() {
        assertEquals("贫寒", DialogueCorpusPack.wealthTier(16))
        assertEquals("富裕", DialogueCorpusPack.wealthTier(12000))
        assertFalse(DialogueCorpusPack.wealthAllows("家里大院还有仆役伺候", "贫寒"))
        assertFalse(DialogueCorpusPack.wealthAllows("住茅草屋还得借粮", "富裕"))
        assertTrue(DialogueCorpusPack.wealthAllows("住茅草屋还得借粮", "贫寒"))
    }
}
