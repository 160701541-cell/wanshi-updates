package com.wanshi.game

/**
 * P3.6 branches and echoes.
 *
 * Key choices used to end at the quest reward. They are now
 * systematised into world echoes: each recorded choice maps to
 * observable, one-time consequences across NPC attitudes (via the
 * P1.1 unified relationship entry), town security, market supply /
 * prices, faction standing and a chronicle entry:
 *
 *   - vol.1 temple approach （潜入/交涉/强闯） — read from the journal
 *     ("主线·古观真相：X") so old saves derive it even though
 *     mainQuestChoice is later overwritten by vol.2;
 *   - vol.2 warehouse approach （潜入货仓/出示货单交涉）;
 *   - first combat win / loss (P3.5 record);
 *   - a settled leaked secret and a kept / broken promise (P2.4
 *     records in dialogue contexts).
 *
 * Every echo settles exactly once: applied ids persist in the save,
 * and re-deriving from an old save applies each missing echo once
 * without replaying prices or relationships on later loads.
 */
object Echoes {

    data class Echo(val id: String, val chronicle: String)

    fun securityLabel(security: Int): String = when {
        security >= 75 -> "夜不闭户"
        security >= 60 -> "大体安稳"
        security >= 45 -> "风声渐紧"
        security >= 30 -> "人心惶惶"
        else -> "盗匪横行"
    }

    fun factionLabel(standing: Int): String = when {
        standing >= 15 -> "颇有交情"
        standing > 0 -> "略有好感"
        standing == 0 -> "素无往来"
        standing > -15 -> "心存芥蒂"
        else -> "势同水火"
    }

    /** Vol.1 approach from journal (old saves) or current choice. */
    fun vol1Approach(state: GameState): String? {
        val fromJournal = state.journal.firstNotNullOfOrNull { entry ->
            listOf("潜入", "交涉", "强闯").firstOrNull {
                entry.contains("古观真相：$it")
            }
        }
        if (fromJournal != null) return fromJournal
        return state.mainQuestChoice.takeIf {
            state.mainQuestStage >= 6 && it in listOf("潜入", "交涉", "强闯")
        }
    }

    fun vol2Approach(state: GameState): String? {
        val fromJournal = state.journal.firstNotNullOfOrNull { entry ->
            listOf("潜入货仓", "出示货单交涉").firstOrNull {
                entry.contains("货仓真相：$it")
            }
        }
        if (fromJournal != null) return fromJournal
        return state.mainQuestChoice.takeIf {
            it in listOf("潜入货仓", "出示货单交涉")
        }
    }

    private fun person(state: GameState, name: String): PersonState? =
        state.people.firstOrNull { it.name == name }

    private fun adjustPrice(state: GameState, item: String, percent: Int) {
        val current = state.marketPrices[item] ?: return
        state.marketPrices[item] =
            maxOf(1, current * (100 + percent) / 100)
    }

    /** Herb supply lives in the clinic's specialty stock. */
    private fun adjustHerbStock(state: GameState, delta: Int) {
        val key = "医馆::常见草药"
        // 1639 药草库存整处:specialtyMarketStock经restoreMarket
        // 解码未钳,满额+6/+4旧回绕为负再被maxOf压成0(整堆清零)。
        // Long加后钳[0,MAX],负脏钳0;三回响增减量/文案不变。
        state.specialtyMarketStock[key] =
            ((state.specialtyMarketStock[key] ?: 0).coerceAtLeast(0)
                .toLong() + delta)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun faction(state: GameState, name: String, delta: Int) {
        state.factionStanding[name] =
            ((state.factionStanding[name] ?: 0) + delta).coerceIn(-50, 50)
    }

    private fun security(state: GameState, delta: Int) {
        state.townSecurity = (state.townSecurity + delta).coerceIn(0, 100)
    }

    /**
     * Apply every echo whose choice is recorded but not yet settled.
     * Returns chronicle lines for newly applied echoes (also written
     * to the journal). Safe to call repeatedly and on old saves.
     */
    fun applyPending(state: GameState): List<String> {
        val applied = mutableListOf<String>()
        fun once(id: String, chronicle: String, effect: () -> Unit) {
            if (id in state.echoesApplied) return
            effect()
            state.echoesApplied.add(id)
            val line = "回响·$chronicle"
            state.journal.add(0, line)
            applied.add(line)
        }

        when (vol1Approach(state)) {
            "潜入" -> once("vol1_stealth",
                "林砚平安归来，药农们敢重新进山采药，镇上草药供应回暖；" +
                    "古观吃了暗亏却抓不到把柄。") {
                person(state, "林婶")?.let {
                    Relationships.changePerson(state, it, trustDelta = 8, respectDelta = 5)
                }
                security(state, 5)
                adjustHerbStock(state, 6)
                faction(state, "古观", -10)
            }
            "交涉" -> once("vol1_negotiate",
                "古观封口费的事在商人圈里传开，人人都知道你是个能谈价钱的人；" +
                    "黑市收敛，草药货源一时吃紧。") {
                person(state, "周掌柜")?.let {
                    Relationships.changePerson(state, it, trustDelta = 5)
                }
                adjustHerbStock(state, -4)
                faction(state, "商行", 10)
            }
            "强闯" -> once("vol1_force",
                "强闯古观的事传遍柳溪镇，官府巡夜加了倍，草药价应声而涨；" +
                    "青衣修士对你的胆气另眼相看，古观则记下了这笔账。") {
                person(state, "青衣修士")?.let {
                    Relationships.changePerson(state, it, respectDelta = 8, resentmentDelta = 5)
                }
                security(state, -10)
                adjustPrice(state, "常见草药", 20)
                faction(state, "古观", -20)
                faction(state, "官府", -5)
            }
        }

        when (vol2Approach(state)) {
            "潜入货仓" -> once("vol2_stealth",
                "临江府黑市账本失窃，收货人连夜收手，灵材黑价回落；" +
                    "商行上下人人自危，镇上治安反而清净了些。") {
                person(state, "周掌柜")?.let {
                    Relationships.changePerson(state, it, respectDelta = 6)
                }
                security(state, 8)
                adjustPrice(state, "下品灵石", -10)
                faction(state, "商行", -15)
            }
            "出示货单交涉" -> once("vol2_negotiate",
                "商行东家认栽赔钱的事传开，商人们对你客气了许多，" +
                    "药材货源也松动了；官府对这种私了颇有微词。") {
                person(state, "周掌柜")?.let {
                    Relationships.changePerson(state, it, trustDelta = 8)
                }
                security(state, -3)
                adjustHerbStock(state, 4)
                faction(state, "商行", 15)
                faction(state, "官府", -5)
            }
        }

        if (state.combatWins > 0) {
            once("combat_first_win",
                "你在山林（或货仓）打赢一仗的消息传开，赵山对你刮目相看，" +
                    "镇外小道也安生了些。") {
                person(state, "赵山")?.let {
                    Relationships.changePerson(state, it, respectDelta = 6)
                }
                security(state, 3)
            }
        }
        if (state.combatLosses > 0) {
            once("combat_first_loss",
                "你败退受伤的事被人瞧见，赵山捎来伤药并指点了几招保命的法子；" +
                    "镇外风声却更紧了。") {
                person(state, "赵山")?.let {
                    Relationships.changePerson(state, it, closenessDelta = 4)
                }
                security(state, -3)
            }
        }

        val contexts = state.dialogueContexts.values
        if (contexts.any { ctx -> ctx.pendingLeaks.any { it.settled } }) {
            once("leak_settled",
                "你泄露他人私事的话传到了许秀才耳朵里，读书人最重信义，" +
                    "他对你的观感淡了几分。") {
                person(state, "许秀才")?.let {
                    Relationships.changePerson(state, it, respectDelta = -5)
                }
                security(state, -2)
            }
        }
        if (contexts.any { ctx -> ctx.promises.any { it.rewarded } }) {
            once("promise_kept",
                "你守诺的事被传了出去，周掌柜拍着柜台说你是可信之人。") {
                person(state, "周掌柜")?.let {
                    Relationships.changePerson(state, it, trustDelta = 5)
                }
            }
        }
        if (contexts.any { ctx -> ctx.promises.any { it.overduePenalized } }) {
            once("promise_broken",
                "你失信于人的事传开，周掌柜赊账时对你多了几分提防。") {
                person(state, "周掌柜")?.let {
                    Relationships.changePerson(state, it, trustDelta = -5)
                }
            }
        }
        return applied
    }

    /** One-line summary for UI: security + non-neutral factions. */
    fun summary(state: GameState): String {
        val factions = state.factionStanding.entries
            .filter { it.value != 0 }
            .joinToString("、") { it.key + factionLabel(it.value) }
        return "地方治安 " + state.townSecurity + "（" +
            securityLabel(state.townSecurity) + "）" +
            if (factions.isEmpty()) "" else "；势力：$factions"
    }
}
