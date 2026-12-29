package com.wanshi.game

/**
 * P3.2 quest state graph.
 *
 * Main-quest progress used to be a bare stage integer advanced by
 * keyword matches in [MainQuestEngine]. This graph data-fies every
 * node: objective, action markers (several phrasings, never one magic
 * keyword), location gate, required clues/evidence, NPC who must be
 * present and how much they must know/trust, failure states and the
 * next node. A keyword alone never advances a stage: the engine
 * checks the node's gates against world state first.
 *
 * Clues are first-class records (source, day acquired, location,
 * credibility, verified or not) so P3.3 investigation can build on
 * them. `mainQuestStage` remains the compatibility progress field;
 * old saves derive their clue set from the stage they already reached
 * instead of losing progress.
 */
data class QuestClue(
    val id: String,
    val title: String,
    val source: String,
    /** Absolute day acquired; -1 when derived from an old save. */
    val acquiredDay: Long,
    val location: String,
    /** 0..100; physical evidence is high, hearsay lower. */
    val credibility: Int,
    val verified: Boolean,
    /** Inventory item backing this clue, if any. */
    val evidenceItem: String = ""
)

data class QuestNode(
    val stage: Int,
    val title: String,
    val objective: String,
    /** Any of these phrasings counts as attempting the node. */
    val actionMarkers: List<String>,
    /** Player must be here; empty means anywhere. */
    val locationGate: String = "",
    /** Clue ids that must already be recorded. */
    val requiredClues: List<String> = emptyList(),
    /** Inventory evidence that must be carried. */
    val requiredItem: String = "",
    /** NPC who must be present at the gate location. */
    val requiredNpcId: String = "",
    /** Minimum affinity/memories before that NPC will talk. */
    val minAffinity: Int = 0,
    val minMemories: Int = 0,
    /** Clue granted on completion. */
    val grantsClue: String = "",
    /** NPC knowledge recorded on completion: npcId to level. */
    val npcKnowledge: Map<String, String> = emptyMap(),
    /** Named non-terminal failure states this node can enter. */
    val failureStates: List<String> = emptyList(),
    val nextStage: Int = stage + 1
)

object QuestGraph {
    private const val VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    val clueCatalogue: Map<String, QuestClue> = listOf(
        QuestClue(
            "lin_yan_last_message", "林砚最后传信", "林婶转述", -1, "镇外田地",
            credibility = 60, verified = false
        ),
        QuestClue(
            "burned_talisman", "烧焦符纸残片", "溪边石缝亲手拾获", -1, "溪边",
            credibility = 95, verified = true, evidenceItem = "烧焦符纸残片"
        ),
        QuestClue(
            "marked_herb_list", "带印记的药材清单", "山林猎棚拾获", -1, "山林",
            credibility = 90, verified = true, evidenceItem = "带印记的药材清单"
        ),
        QuestClue(
            "ancient_temple_deal", "古观交货地点", "玄市执事供述", -1, "修仙坊市",
            credibility = 75, verified = false
        ),
        QuestClue(
            "temple_ledger", "古观账册", "古观偏殿取得", -1, "山中古观",
            credibility = 95, verified = true, evidenceItem = "古观账册"
        ),
        QuestClue(
            "marked_herb_pack", "集市玄色印记药材包", "林婶目击转述", -1, "镇外田地",
            credibility = 65, verified = false
        ),
        QuestClue(
            "cargo_document", "玄市货单残页", "周掌柜交付", -1, "集市",
            credibility = 90, verified = true, evidenceItem = "玄市货单残页"
        ),
        QuestClue(
            "trading_house_suspicion", "商行货仓夜有进出", "临江府商行外观察", -1, "临江府",
            credibility = 70, verified = false
        ),
        QuestClue(
            "trading_house_ledger", "商行账本", "货仓取得/商行交出", -1, "临江府",
            credibility = 95, verified = true, evidenceItem = "商行账本"
        )
    ).associateBy { it.id }

    val nodes: List<QuestNode> = listOf(
        QuestNode(
            stage = 1, title = "第一章：林婶的求助",
            objective = "前往镇外田地，找林婶询问林砚失踪前的情况。",
            actionMarkers = listOf("询问林婶", "找林婶", "问林婶", "向林婶打听"),
            locationGate = "镇外田地", requiredNpcId = "npc_herbalist",
            grantsClue = "lin_yan_last_message",
            npcKnowledge = mapOf("npc_herbalist" to "已托付寻人"),
            failureStates = listOf("林婶不在药圃", "尚未抵达镇外田地")
        ),
        QuestNode(
            stage = 2, title = "第二章：溪边遗物",
            objective = "前往溪边，检查岸边石缝与旧渡口。",
            actionMarkers = listOf("检查溪边", "搜查溪边", "寻找遗物", "查看石缝", "搜查旧渡口"),
            locationGate = "溪边", requiredClues = listOf("lin_yan_last_message"),
            grantsClue = "burned_talisman",
            failureStates = listOf("尚未抵达溪边")
        ),
        QuestNode(
            stage = 3, title = "第三章：山径追踪",
            objective = "前往山林，追踪通往废弃山道的脚印。",
            actionMarkers = listOf("追踪脚印", "追查山道", "沿脚印", "跟踪脚印"),
            locationGate = "山林", requiredClues = listOf("burned_talisman"),
            grantsClue = "marked_herb_list",
            failureStates = listOf("尚未抵达山林")
        ),
        QuestNode(
            stage = 4, title = "第四章：坊市暗线",
            objective = "前往青河县修仙坊市，询问玄市执事。",
            actionMarkers = listOf("询问玄市执事", "找玄市执事", "问玄市执事"),
            locationGate = "修仙坊市", requiredClues = listOf("marked_herb_list"),
            requiredNpcId = "npc_fair_keeper",
            grantsClue = "ancient_temple_deal",
            npcKnowledge = mapOf("npc_fair_keeper" to "已知玩家在查印记药材"),
            failureStates = listOf("玄市执事不在柜台", "尚未抵达修仙坊市")
        ),
        QuestNode(
            stage = 5, title = "第五章：古观抉择",
            objective = "前往山中古观，选择一种方式查明真相。",
            actionMarkers = listOf("潜入古观", "敲门求见", "交涉古观", "强闯古观"),
            locationGate = "山中古观", requiredClues = listOf("ancient_temple_deal"),
            grantsClue = "temple_ledger",
            failureStates = listOf("尚未抵达山中古观", "强闯受伤")
        ),
        QuestNode(
            stage = 6, title = "第二卷第一章：账册余波",
            objective = "前往镇外田地，向林婶复命，告诉她林砚已经平安。",
            actionMarkers = listOf("向林婶复命", "找林婶复命", "告诉林婶", "向林婶报平安"),
            locationGate = "镇外田地", requiredNpcId = "npc_herbalist",
            grantsClue = "marked_herb_pack",
            npcKnowledge = mapOf("npc_herbalist" to "已知林砚平安"),
            failureStates = listOf("林婶不在药圃", "尚未抵达镇外田地")
        ),
        QuestNode(
            stage = 7, title = "第二卷第二章：玄色印记再现",
            objective = "前往集市，询问周掌柜玄色印记药材的来历（关系熟络些，他才肯说实话）。",
            actionMarkers = listOf("玄色印记", "印记药材", "药材包来历"),
            locationGate = "集市", requiredClues = listOf("marked_herb_pack"),
            requiredNpcId = "npc_vendor", minAffinity = 5, minMemories = 2,
            grantsClue = "cargo_document",
            npcKnowledge = mapOf("npc_vendor" to "已供出临江府源头"),
            failureStates = listOf("周掌柜不够信任", "周掌柜不在集市", "尚未抵达集市")
        ),
        QuestNode(
            stage = 8, title = "第二卷第三章：临江府商行",
            objective = "经青河县前往临江府，调查货单上的商行（带上玄市货单残页）。",
            actionMarkers = listOf("调查商行", "打听商行", "找商行", "查商行"),
            locationGate = "临江府", requiredClues = listOf("cargo_document"),
            requiredItem = "玄市货单残页",
            grantsClue = "trading_house_suspicion",
            failureStates = listOf("缺少货单残页凭据", "尚未抵达临江府", "商行已起戒心")
        ),
        QuestNode(
            stage = 9, title = "第二卷第四章：夜探货仓",
            objective = "在临江府选择潜入货仓，或出示货单与商行交涉。",
            actionMarkers = listOf("潜入货仓", "出示货单", "与商行交涉", "夜探货仓"),
            locationGate = "临江府",
            requiredClues = listOf("trading_house_suspicion"),
            grantsClue = "trading_house_ledger",
            failureStates = listOf("尚未抵达临江府")
        )
    )

    fun node(stage: Int): QuestNode? = nodes.firstOrNull { it.stage == stage }

    fun matches(node: QuestNode, command: String): Boolean =
        node.actionMarkers.any { command.contains(it) }

    fun hasClue(state: GameState, clueId: String): Boolean =
        state.questClues.any { it.id == clueId }

    /**
     * 主线关键物品全集: 线索实物凭据 + 节点 requiredItem。赠礼/出售等
     * 任何把物品移出行囊的路径都必须排除本集(见 FamilyActions.GIFT、
     * DialogueConsequences.performGift), 否则 stage8 凭据被自动送走后
     * 无补领=主线永久软锁(审计致命4)。
     */
    val keyItems: Set<String> =
        (clueCatalogue.values.map { it.evidenceItem } +
            nodes.map { it.requiredItem })
            .filter { it.isNotBlank() }.toSet()

    fun isKeyItem(item: String): Boolean = item in keyItems

    /**
     * 已软锁旧档恢复: 当前节点需要凭据、凭据不在包内、但取得该凭据
     * 的线索已经记录(或阶段已推进到本节点, ensure 回填后必然成立)
     * 时补领 1 份。凭据无合法消耗路径(stage9 出示不消耗), 故补领
     * 不会刷物; 包内已有时不动作、不重复记纪事。返回补领物名。
     */
    fun recoverMissingRequiredEvidence(state: GameState): String? {
        val node = node(state.mainQuestStage) ?: return null
        val item = node.requiredItem
        if (item.isBlank() || (state.inventory[item] ?: 0) >= 1) return null
        val earned = node.requiredClues.all { hasClue(state, it) }
        if (!earned) return null
        state.inventory[item] = 1
        state.journal.add(0, "主线·你翻遍行囊,凭着已记录的线索补回了" +
            item + ",总算没有误了正事。")
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
        return item
    }

    /**
     * Backfill clues implied by the stage already reached (old saves,
     * or stages set before this graph existed). Never removes clues
     * and never re-grants inventory evidence.
     */
    fun ensure(state: GameState) {
        val implied = nodes
            .filter { it.stage < state.mainQuestStage && it.grantsClue.isNotBlank() }
            .map { it.grantsClue }
        implied.forEach { clueId ->
            if (!hasClue(state, clueId)) {
                clueCatalogue[clueId]?.let { state.questClues.add(it) }
            }
        }
        // NPC knowledge implied by completed nodes.
        nodes.filter { it.stage < state.mainQuestStage }.forEach { node ->
            node.npcKnowledge.forEach { (npcId, level) ->
                // 后期节点覆盖前期认知（已托付→已知平安）。
                state.questNpcKnowledge[npcId] = level
            }
        }
        // 审计致命4恢复路径: ensure 在读档(SaveGame)与主线门检时
        // 都会调用, 已把凭据送走的旧档在此自动补领, 不再软锁。
        recoverMissingRequiredEvidence(state)
    }

    /** Record a clue with acquisition metadata; idempotent per id. */
    fun grantClue(state: GameState, clueId: String): QuestClue? {
        val template = clueCatalogue[clueId] ?: return null
        val existing = state.questClues.firstOrNull { it.id == clueId }
        if (existing != null) {
            // ensure() 预填的模板线索补齐取得元数据。
            if (existing.acquiredDay < 0) {
                val filled = existing.copy(
                    acquiredDay = Relationships.absoluteDay(state),
                    location = state.location
                )
                state.questClues[state.questClues.indexOf(existing)] = filled
                return filled
            }
            return existing
        }
        val clue = template.copy(
            acquiredDay = Relationships.absoluteDay(state),
            location = state.location
        )
        state.questClues.add(clue)
        return clue
    }

    /** Complete the current node: clue, NPC knowledge, clear failure. */
    fun completeNode(state: GameState, node: QuestNode) {
        if (node.grantsClue.isNotBlank()) grantClue(state, node.grantsClue)
        node.npcKnowledge.forEach { (npcId, level) ->
            state.questNpcKnowledge[npcId] = level
        }
        state.questFailure = ""
    }

    /** Enter a named, non-terminal failure state for the current node. */
    fun failNode(state: GameState, failure: String) {
        state.questFailure = failure
    }

    /**
     * Gate check independent of phrasing: returns the failure state
     * blocking [node], or null when the attempt may proceed. Location,
     * clues, carried evidence, NPC presence and NPC trust are all
     * world state, so a keyword alone can never jump a stage.
     */
    fun gateFailure(state: GameState, node: QuestNode): String? {
        ensure(state)
        if (node.locationGate.isNotBlank() && state.location != node.locationGate) {
            return node.failureStates.firstOrNull { it.startsWith("尚未抵达") }
                ?: "尚未抵达" + node.locationGate
        }
        val missingClue = node.requiredClues.firstOrNull { !hasClue(state, it) }
        if (missingClue != null) {
            return "缺少线索：" + (clueCatalogue[missingClue]?.title ?: missingClue)
        }
        if (node.requiredItem.isNotBlank() &&
            (state.inventory[node.requiredItem] ?: 0) < 1
        ) {
            return node.failureStates.firstOrNull { it.contains("缺少") }
                ?: "缺少凭据：" + node.requiredItem
        }
        if (node.requiredNpcId.isNotBlank()) {
            val npc = state.people.firstOrNull { it.id == node.requiredNpcId }
            if (npc == null || npc.location != state.location) {
                return node.failureStates.firstOrNull {
                    it.contains("不在")
                } ?: "关键人物不在场"
            }
            if (node.minAffinity > 0 &&
                npc.affinity < node.minAffinity &&
                npc.memories.size < node.minMemories
            ) {
                return node.failureStates.firstOrNull { it.contains("信任") }
                    ?: "对方不够信任你"
            }
        }
        return null
    }

    /** Clues for UI display, in acquisition order. */
    fun cluesForDisplay(state: GameState): List<QuestClue> {
        ensure(state)
        return state.questClues.toList()
    }

    // ---- persistence (own codec, corrupt data derives from stage) ----

    private fun escape(text: String): String = text
        .replace("%", "%25").replace(FIELD_SEP, "%1F").replace(RECORD_SEP, "%1E")

    private fun unescape(text: String): String = text
        .replace("%1E", RECORD_SEP).replace("%1F", FIELD_SEP).replace("%25", "%")

    fun encodeClues(clues: List<QuestClue>): String =
        (listOf(VERSION) + clues.map { clue ->
            listOf(
                clue.id, clue.title, clue.source, clue.acquiredDay.toString(),
                clue.location, clue.credibility.toString(),
                if (clue.verified) "1" else "0", clue.evidenceItem
            ).joinToString(FIELD_SEP) { escape(it) }
        }).joinToString(RECORD_SEP)

    fun decodeClues(encoded: String?): List<QuestClue> {
        if (encoded.isNullOrBlank()) return emptyList()
        val records = encoded.split(RECORD_SEP)
        if (records.firstOrNull() != VERSION) return emptyList()
        return records.drop(1).mapNotNull { record ->
            val fields = record.split(FIELD_SEP).map { unescape(it) }
            if (fields.size != 8 || fields[0].isBlank()) return@mapNotNull null
            QuestClue(
                id = fields[0], title = fields[1], source = fields[2],
                acquiredDay = fields[3].toLongOrNull() ?: -1,
                location = fields[4],
                credibility = (fields[5].toIntOrNull() ?: 50).coerceIn(0, 100),
                verified = fields[6] == "1",
                evidenceItem = fields[7]
            )
        }
    }

    fun encodeNpcKnowledge(knowledge: Map<String, String>): String =
        (listOf(VERSION) + knowledge.entries.sortedBy { it.key }.map {
            escape(it.key) + FIELD_SEP + escape(it.value)
        }).joinToString(RECORD_SEP)

    fun decodeNpcKnowledge(encoded: String?): Map<String, String> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val records = encoded.split(RECORD_SEP)
        if (records.firstOrNull() != VERSION) return emptyMap()
        val result = linkedMapOf<String, String>()
        records.drop(1).forEach { record ->
            val fields = record.split(FIELD_SEP).map { unescape(it) }
            if (fields.size == 2 && fields[0].isNotBlank()) {
                result[fields[0]] = fields[1]
            }
        }
        return result
    }
}
