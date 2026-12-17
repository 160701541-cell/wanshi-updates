package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3.2 quest state graph: gates, clues, failures, migration. */
class QuestGraphTest {

    @Test
    fun graphCoversBothVolumesWithChainedNodes() {
        assertEquals((1..9).toList(), QuestGraph.nodes.map { it.stage })
        QuestGraph.nodes.forEach { node ->
            assertTrue(node.title, node.actionMarkers.size >= 2)
            assertTrue(node.title, node.objective.isNotBlank())
            assertTrue(node.title, node.failureStates.isNotEmpty())
            assertEquals(node.stage + 1, node.nextStage)
            if (node.grantsClue.isNotBlank()) {
                assertNotNull(node.grantsClue, QuestGraph.clueCatalogue[node.grantsClue])
            }
            node.requiredClues.forEach { clueId ->
                assertNotNull(clueId, QuestGraph.clueCatalogue[clueId])
            }
        }
        // Every required clue is granted by an earlier node.
        QuestGraph.nodes.forEach { node ->
            node.requiredClues.forEach { clueId ->
                assertTrue(
                    clueId,
                    QuestGraph.nodes.any {
                        it.stage < node.stage && it.grantsClue == clueId
                    }
                )
            }
        }
    }

    @Test
    fun keywordAloneNeverJumpsStageWithoutLocationGate() {
        val state = GameState(location = "柳溪镇", hour = 9)
        val outcome = WorldEngine.perform(state, "询问林婶", seed = 3)
        assertFalse(outcome.success)
        assertEquals(1, state.mainQuestStage)
        assertEquals("尚未抵达镇外田地", state.questFailure)
        assertTrue(QuestGraph.cluesForDisplay(state).isEmpty())
    }

    @Test
    fun synonymPhrasingsAttemptTheSameNode() {
        val state = GameState(location = "镇外田地", hour = 9)
        state.people.first { it.id == "npc_herbalist" }.location = "镇外田地"
        val outcome = WorldEngine.perform(state, "向林婶打听林砚的事", seed = 3)
        assertTrue(outcome.message, outcome.success)
        assertEquals(2, state.mainQuestStage)
        assertEquals("", state.questFailure)
        val clue = state.questClues.first { it.id == "lin_yan_last_message" }
        assertEquals("林婶转述", clue.source)
        assertEquals("镇外田地", clue.location)
        assertFalse(clue.verified)
        assertEquals(
            "已托付寻人", state.questNpcKnowledge["npc_herbalist"]
        )
    }

    @Test
    fun missingEvidenceBlocksEvenAtRightPlaceWithRightWords() {
        val state = GameState(location = "临江府", hour = 10)
        state.mainQuestStage = 8
        val outcome = WorldEngine.perform(state, "调查商行", seed = 5)
        assertFalse(outcome.success)
        assertEquals(8, state.mainQuestStage)
        assertEquals("缺少货单残页凭据", state.questFailure)
        // Failure is non-terminal: bring the evidence and it proceeds.
        state.inventory["玄市货单残页"] = 1
        val retry = WorldEngine.perform(state, "查商行", seed = 6)
        assertTrue(retry.message, retry.success)
        assertEquals(9, state.mainQuestStage)
        assertEquals("", state.questFailure)
        assertTrue(QuestGraph.hasClue(state, "trading_house_suspicion"))
    }

    @Test
    fun npcTrustGateRecordsFailureThenClears() {
        val state = GameState(location = "集市", hour = 10)
        state.mainQuestStage = 7
        val vendor = state.people.first { it.id == "npc_vendor" }
        vendor.location = "集市"
        val refused = WorldEngine.perform(state, "询问周掌柜：玄色印记", seed = 5)
        assertFalse(refused.success)
        assertEquals("周掌柜不够信任", state.questFailure)
        assertEquals(7, state.mainQuestStage)

        vendor.affinity = 20
        val outcome = WorldEngine.perform(state, "询问周掌柜：印记药材", seed = 6)
        assertTrue(outcome.message, outcome.success)
        assertEquals(8, state.mainQuestStage)
        assertEquals("", state.questFailure)
        val clue = state.questClues.first { it.id == "cargo_document" }
        assertTrue(clue.verified)
        assertEquals("玄市货单残页", clue.evidenceItem)
        assertEquals("已供出临江府源头", state.questNpcKnowledge["npc_vendor"])
    }

    @Test
    fun oldSaveStageDerivesCluesWithoutLosingProgress() {
        val decoded = SaveCodec.decode(
            mapOf(
                "schemaVersion" to "2", "saveInitialized" to "1",
                "mainQuestStage" to "8", "mainQuestChoice" to "潜入"
            )
        )
        val state = decoded.state
        assertEquals(8, state.mainQuestStage)
        assertEquals("潜入", state.mainQuestChoice)
        val clueIds = QuestGraph.cluesForDisplay(state).map { it.id }
        assertTrue(clueIds.containsAll(
            listOf(
                "lin_yan_last_message", "burned_talisman", "marked_herb_list",
                "ancient_temple_deal", "temple_ledger", "marked_herb_pack",
                "cargo_document"
            )
        ))
        assertEquals("已知林砚平安", state.questNpcKnowledge["npc_herbalist"])
        // Deriving clues never re-grants inventory evidence.
        assertEquals(0, state.inventory["玄市货单残页"] ?: 0)
    }

    @Test
    fun clueMetadataSurvivesSaveRoundTrip() {
        val state = GameState(location = "溪边", hour = 10, day = 4)
        state.mainQuestStage = 3
        QuestGraph.ensure(state)
        QuestGraph.grantClue(state, "burned_talisman")
        state.questFailure = "尚未抵达山林"
        val restored = SaveCodec.decode(SaveCodec.encode(state)).state
        assertEquals(3, restored.mainQuestStage)
        assertEquals("尚未抵达山林", restored.questFailure)
        val clue = restored.questClues.first { it.id == "burned_talisman" }
        assertEquals("溪边石缝亲手拾获", clue.source)
        assertEquals("溪边", clue.location)
        assertEquals(95, clue.credibility)
        assertTrue(clue.verified)
        assertTrue(clue.acquiredDay >= 0)
        // Idempotent: re-encoding the restored state changes nothing.
        val again = SaveCodec.decode(SaveCodec.encode(restored)).state
        assertEquals(
            restored.questClues.map { it.id },
            again.questClues.map { it.id }
        )
    }

    @Test
    fun corruptQuestBlocksFallBackToStageDerivation() {
        val decoded = SaveCodec.decode(
            mapOf(
                "schemaVersion" to "2", "saveInitialized" to "1",
                "mainQuestStage" to "6",
                "questClues" to "garbage",
                "questNpcKnowledge" to "also-garbage"
            )
        )
        assertEquals(6, decoded.state.mainQuestStage)
        assertTrue(QuestGraph.hasClue(decoded.state, "temple_ledger"))
        assertTrue(decoded.warnings.any { it.contains("questClues") })
        assertTrue(decoded.warnings.any { it.contains("questNpcKnowledge") })
    }

    @Test
    fun gateFailureIsPureStateCheck() {
        val state = GameState(location = "柳溪镇", hour = 9)
        val node = QuestGraph.node(1)!!
        assertEquals("尚未抵达镇外田地", QuestGraph.gateFailure(state, node))
        state.location = "镇外田地"
        state.people.first { it.id == "npc_herbalist" }.location = "住处"
        assertEquals("林婶不在药圃", QuestGraph.gateFailure(state, node))
        state.people.first { it.id == "npc_herbalist" }.location = "镇外田地"
        assertNull(QuestGraph.gateFailure(state, node))
    }

    @Test
    fun fullArcRecordsEveryClueInOrder() {
        val state = GameState(location = "柳溪镇", hour = 7)
        WorldEngine.perform(state, "去镇外田地", seed = 1)
        WorldEngine.perform(state, "询问林婶", seed = 2)
        WorldEngine.perform(state, "去溪边", seed = 3)
        WorldEngine.perform(state, "查看石缝", seed = 4)
        WorldEngine.perform(state, "去山林", seed = 5)
        WorldEngine.perform(state, "沿脚印追查", seed = 6)
        WorldEngine.perform(state, "去修仙坊市", seed = 7)
        WorldEngine.perform(state, "问玄市执事", seed = 8)
        WorldEngine.perform(state, "去山中古观", seed = 9)
        WorldEngine.perform(state, "潜入古观", seed = 10)
        assertEquals(MainQuestEngine.VOL1_FINAL_STAGE, state.mainQuestStage)
        assertEquals(
            listOf(
                "lin_yan_last_message", "burned_talisman", "marked_herb_list",
                "ancient_temple_deal", "temple_ledger"
            ),
            state.questClues.map { it.id }
        )
        assertTrue(state.questClues.all { it.acquiredDay >= 0 })
        assertEquals("", state.questFailure)
    }
}
