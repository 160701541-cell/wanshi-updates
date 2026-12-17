package com.wanshi.game

/**
 * P2.3 fact gating: an NPC may only state what they experienced, what
 * they heard (labelled with source, credibility and age), or admit they
 * do not know. News/business replies no longer fall back to an
 * omniscient occupation corpus for subjects outside the NPC's scope.
 *
 * Knowledge is seeded deterministically from occupation and the P2.1
 * facts the player told them; rumours the player passes on are recorded
 * as heard-from-player, never upgraded to first-hand fact. Main-quest
 * clues keep their own gates in [MainQuestEngine]: even a trusted NPC
 * only repeats a vague rumour about the black mark here, so this layer
 * can neither bypass nor block the quest.
 */
enum class KnowledgeKind(val label: String) {
    EXPERIENCED("亲历"),
    HEARD("听说"),
    UNKNOWN("不知道")
}

data class KnowledgeEntry(
    val subject: String,
    val text: String,
    val kind: KnowledgeKind,
    val source: String,
    /** Base credibility 0..100 before age decay. */
    val credibility: Int,
    /** Absolute day learned (see Relationships.absoluteDay). */
    val learnedDay: Long
) {
    fun ageDays(day: Long): Long = (day - learnedDay).coerceAtLeast(0)

    /** Heard rumours go stale; first-hand experience does not decay. */
    fun effectiveCredibility(day: Long): Int = when (kind) {
        KnowledgeKind.EXPERIENCED -> credibility.coerceIn(0, 100)
        KnowledgeKind.HEARD ->
            (credibility - ageDays(day).toInt() * 2).coerceIn(5, 100)
        KnowledgeKind.UNKNOWN -> 0
    }

    fun isStale(day: Long): Boolean =
        kind == KnowledgeKind.HEARD && ageDays(day) > STALE_AFTER_DAYS

    companion object {
        const val STALE_AFTER_DAYS = 45L
    }
}

object FactGate {
    const val MAX_ENTRIES_PER_NPC = 24
    private const val VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    /** Subject -> markers that make a topic about that subject. */
    private val subjectMarkers: List<Pair<String, List<String>>> = listOf(
        "玄色印记" to listOf("玄色印记", "账册", "货单", "印记药材"),
        "林砚失踪" to listOf("林砚", "失踪", "药农侄子"),
        "临江府" to listOf("临江府", "临江商行", "商行"),
        "山中古观" to listOf("古观", "山中古观"),
        "修行坊市" to listOf("修仙坊市", "坊市", "灵石", "修炼", "修行", "符纸"),
        "市集行情" to listOf("生意", "买卖", "价钱", "价格", "行情", "货物", "进货", "集市"),
        "农事收成" to listOf("收成", "庄稼", "农事", "田地", "雨水", "粮价"),
        "医药病症" to listOf("药材", "病症", "看病", "草药", "医馆", "风寒"),
        "渔获水势" to listOf("鲜鱼", "渔获", "水势", "溪边", "捕鱼", "钓鱼"),
        "山林猎物" to listOf("猎物", "狩猎", "打猎", "山林", "兽皮"),
        "读书科举" to listOf("读书", "科举", "县学", "文章", "秀才", "考试"),
        "手艺活计" to listOf("木料", "手艺", "工匠", "做工", "修补", "作坊")
    )

    private val newsMarkers = listOf("消息", "传闻", "听说", "新鲜事", "打听")

    fun subjectOf(topic: String): String? {
        val normalized = topic.trim()
        return subjectMarkers.firstOrNull { (_, markers) ->
            markers.any { normalized.contains(it) }
        }?.first
    }

    fun isNewsTopic(topic: String): Boolean =
        newsMarkers.any { topic.contains(it) } || subjectOf(topic) != null

    /** Seed/refresh knowledge for every NPC; existing entries are kept. */
    fun ensure(state: GameState) {
        val day = Relationships.absoluteDay(state)
        state.people.forEach { person ->
            val entries = state.npcKnowledge.getOrPut(person.id) { mutableListOf() }
            seed(person, day).forEach { entry ->
                if (entries.none { it.subject == entry.subject && it.kind == entry.kind }) {
                    entries.add(entry)
                }
            }
            // P2.1 facts the player told them are heard, never first-hand.
            DialogueContexts.peek(state, person)?.knownFacts?.forEach { fact ->
                val subject = subjectOf(fact) ?: "玩家近况"
                if (entries.none { it.text == fact }) {
                    entries.add(
                        KnowledgeEntry(
                            subject, fact, KnowledgeKind.HEARD,
                            "你亲口告诉我", 80, day
                        )
                    )
                }
            }
            trim(entries)
        }
    }

    private fun seed(person: PersonState, day: Long): List<KnowledgeEntry> {
        fun exp(subject: String, text: String) = KnowledgeEntry(
            subject, text, KnowledgeKind.EXPERIENCED, "本人亲历", 95, day
        )
        fun heard(subject: String, text: String, source: String, cred: Int) =
            KnowledgeEntry(subject, text, KnowledgeKind.HEARD, source, cred, day)

        val own = when (person.occupation) {
            "商贩" -> listOf(
                exp("市集行情", "集市上的货源、价钱和赊账规矩，我天天经手，心里有数。"),
                heard("临江府", "临江府商行近来收药材收得勤，价钱给得也高。", "过往客商", 55),
                heard("玄色印记", "带玄色印记的药材包在集市上出现过，来路我也说不清。", "摊位邻里", 45)
            )
            "农户" -> listOf(
                exp("农事收成", "田里的收成、雨水和粮价，是我自家地里的事。"),
                heard("市集行情", "镇上粮铺的价钱比集市高些，不过秤公道。", "村里邻里", 60)
            )
            "读书人" -> listOf(
                exp("读书科举", "县学、文章和科举的规矩，我日日温习，略知一二。"),
                heard("临江府", "府城新来了位讲学先生，听说学问很好。", "同窗", 60)
            )
            "医者" -> listOf(
                exp("医药病症", "病症、药性和药柜存货，是我坐堂问诊的本分。"),
                heard("山林猎物", "山里湿气重，关节疼的人多了起来。", "出诊时听病人说", 65)
            )
            "工匠" -> listOf(
                exp("手艺活计", "木料、工期和手艺活的价钱，我接活多年，自有分寸。"),
                heard("市集行情", "铁料最近涨价，旧价钱做不了新活。", "材料行伙计", 70)
            )
            "修士" -> listOf(
                exp("修行坊市", "吐纳节律、坊市规矩和灵石通兑，是修行人的日常。"),
                heard("山中古观", "古观近来夜里有人进出，不像是寻常香客。", "同道闲谈", 50)
            )
            "修士商贩" -> listOf(
                exp("修行坊市", "坊市的交换规矩、灵材行情，我天天在柜台后看着。"),
                exp("市集行情", "灵材与凡俗货物的价差，我心里有本账。"),
                heard("山中古观", "有人借古观收购带印记的药材，雇主是谁没人说得清。", "坊市客人", 55)
            )
            "渔户" -> listOf(
                exp("渔获水势", "溪里的水势、鱼汛和渡口规矩，我下网多年最清楚。"),
                heard("山林猎物", "山脚那块地夜里常有怪声，没人敢种。", "渡口船工", 45)
            )
            "药农" -> listOf(
                exp("医药病症", "药圃里的草药长势和采收时令，是我亲手照料的。"),
                exp("林砚失踪", "我侄子林砚进山采药未归，最后传信说在溪边见过陌生人。"),
                heard("玄色印记", "集市药材包上见过玄色印记，和符纸上的一模一样。", "集市上亲眼所见后听人议论", 60)
            )
            "猎户" -> listOf(
                exp("山林猎物", "山林里的猎套、兽踪和山道，我天天走。"),
                heard("山中古观", "古观后山夜里有灯火，不像守观人点灯。", "同行猎户", 50)
            )
            "边塞商贩" -> listOf(
                exp("边塞皮货", "皮货马匹的行情、边军的采买规矩，我在边塞经营多年。"),
                heard("北境军情", "近来烽火台夜里点过几次火，守军说是演练。", "守卒闲谈", 50)
            )
            "边军守卒" -> listOf(
                exp("北境军情", "烽火台的班次、边墙的巡防，是我守了十二年的本分。"),
                heard("边塞皮货", "韩铁山的皮货行价钱公道，军中采买都找他。", "同袍", 65)
            )
            "药谷医者" -> listOf(
                exp("医药病症", "南疆瘴毒、谷中药性，是百草堂世代相传的学问。"),
                heard("珍稀药材", "深谷里有株老灵芝，采药人都不敢轻易去碰。", "采药人", 45)
            )
            "采药人" -> listOf(
                exp("珍稀药材", "谷中哪条药径出什么药、什么时令采，我闭着眼都认得。"),
                heard("临江府", "听说临江府药材价钱比谷里高好几倍。", "过往药商", 60)
            )
            "渔港商贩" -> listOf(
                exp("渔港行情", "渔获珍珠的收购价、海上商路，是我商会吃饭的本事。"),
                heard("临江府", "府城大户近来爱收珍珠，价钱一路涨。", "府城客商", 65)
            )
            "船老大" -> listOf(
                exp("渔获水势", "东海的潮汐风浪、鱼汛航道，我跑了半辈子海。"),
                heard("渔港行情", "沈潮生压收购价压得狠，港上后生都有怨言。", "渔民闲谈", 60)
            )
            else -> listOf(
                exp("玩家近况", "我只知道自己眼前的日子，远处的事不敢乱说。")
            )
        }
        // Everyone has heard *something* about town news, at low credit.
        return own + heard(
            "镇上消息", "近来镇上往来的人多了，说法也多，真假难辨。",
            "街坊闲谈", 40
        )
    }

    fun knowledgeOf(state: GameState, person: PersonState): List<KnowledgeEntry> {
        ensure(state)
        return state.npcKnowledge[person.id].orEmpty()
    }

    /** Best entry for a subject: experienced beats heard, fresher wins ties. */
    fun lookup(
        state: GameState, person: PersonState, subject: String
    ): KnowledgeEntry? {
        val day = Relationships.absoluteDay(state)
        return knowledgeOf(state, person)
            .filter { it.subject == subject }
            .maxWithOrNull(
                compareBy<KnowledgeEntry> {
                    when (it.kind) {
                        KnowledgeKind.EXPERIENCED -> 2
                        KnowledgeKind.HEARD -> 1
                        KnowledgeKind.UNKNOWN -> 0
                    }
                }.thenBy { it.effectiveCredibility(day) }
                    .thenBy { it.learnedDay }
            )
    }

    /**
     * Fact-gated answer for a news/business topic, or null when the
     * topic is not a factual subject (ordinary chat keeps its corpus).
     * Unknown subjects are answered honestly instead of inventing lore.
     */
    fun answer(state: GameState, person: PersonState, topic: String): String? {
        if (!isNewsTopic(topic)) return null
        val day = Relationships.absoluteDay(state)
        val subject = subjectOf(topic) ?: "镇上消息"
        val entry = lookup(state, person, subject)
        if (entry == null || entry.kind == KnowledgeKind.UNKNOWN) {
            return "「" + subject + "」这事我没亲历，也没听过可靠的说法，" +
                "不敢乱讲。你去问问行当里的人吧。（不知道）"
        }
        return when (entry.kind) {
            KnowledgeKind.EXPERIENCED ->
                entry.text + "（亲历）"
            KnowledgeKind.HEARD -> {
                val age = entry.ageDays(day)
                val ageText = if (age <= 0) "近日" else age.toString() + "日前"
                val staleText = if (entry.isStale(day)) "，只是这消息已经旧了，未必还作数" else ""
                "我听" + entry.source + "说：" + entry.text +
                    "（传闻·" + entry.source + "·可信度约" +
                    entry.effectiveCredibility(day) + "%·" + ageText + "听说" +
                    staleText + "）"
            }
            KnowledgeKind.UNKNOWN ->
                "这事我不知道，不敢乱讲。（不知道）"
        }
    }

    /** Record something the player told this NPC as heard-from-player. */
    fun learnFromPlayer(state: GameState, person: PersonState, topic: String) {
        val text = topic.trim()
        if (text.isBlank() || text == "随意聊聊") return
        val factMarkers = listOf("我是", "我家", "我住", "我叫", "我来自", "听说", "消息")
        if (factMarkers.none { text.contains(it) }) return
        ensure(state)
        val entries = state.npcKnowledge.getOrPut(person.id) { mutableListOf() }
        val entryText = "玩家说过：「" + text.take(40) + "」"
        if (entries.any { it.text == entryText }) return
        entries.add(
            KnowledgeEntry(
                subjectOf(text) ?: "玩家近况", entryText,
                KnowledgeKind.HEARD, "你亲口告诉我", 80,
                Relationships.absoluteDay(state)
            )
        )
        trim(entries)
    }

    private fun trim(entries: MutableList<KnowledgeEntry>) {
        while (entries.size > MAX_ENTRIES_PER_NPC) {
            val heard = entries.firstOrNull { it.kind == KnowledgeKind.HEARD }
            if (heard != null) entries.remove(heard) else entries.removeAt(0)
        }
    }

    // ---- persistence (own codec, same style as DialogueContexts) ----

    fun encode(knowledge: Map<String, List<KnowledgeEntry>>): String =
        (listOf(VERSION) + knowledge.entries.sortedBy { it.key }.flatMap { (npcId, entries) ->
            entries.map { entry ->
                listOf(
                    npcId, entry.subject, entry.text, entry.kind.name,
                    entry.source, entry.credibility.toString(),
                    entry.learnedDay.toString()
                ).joinToString(FIELD_SEP) { escape(it) }
            }
        }).joinToString(RECORD_SEP)

    /** Malformed records are skipped; missing data decodes empty. */
    fun decode(encoded: String?): Map<String, MutableList<KnowledgeEntry>> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val parts = encoded.split(RECORD_SEP)
        if (parts.firstOrNull() != VERSION) return emptyMap()
        val result = linkedMapOf<String, MutableList<KnowledgeEntry>>()
        parts.drop(1).filter { it.isNotEmpty() }.forEach { record ->
            val f = record.split(FIELD_SEP).map { unescape(it) }
            if (f.size < 7 || f[0].isBlank() || f[1].isBlank()) return@forEach
            val kind = KnowledgeKind.values().firstOrNull { it.name == f[3] }
                ?: return@forEach
            val credibility = f[5].toIntOrNull() ?: return@forEach
            val learnedDay = f[6].toLongOrNull() ?: return@forEach
            val entries = result.getOrPut(f[0]) { mutableListOf() }
            if (entries.size < MAX_ENTRIES_PER_NPC) {
                entries.add(
                    KnowledgeEntry(
                        f[1], f[2], kind, f[4],
                        credibility.coerceIn(0, 100), learnedDay
                    )
                )
            }
        }
        return result
    }

    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(FIELD_SEP, "\\u001F")
        .replace(RECORD_SEP, "\\u001E")
        .replace("\n", "\\n")

    private fun unescape(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when {
                    value[i + 1] == '\\' -> { out.append('\\'); i += 2 }
                    value[i + 1] == 'n' -> { out.append('\n'); i += 2 }
                    value.startsWith("\\u001F", i) -> { out.append(FIELD_SEP); i += 6 }
                    value.startsWith("\\u001E", i) -> { out.append(RECORD_SEP); i += 6 }
                    else -> { out.append(c); i += 1 }
                }
            } else {
                out.append(c); i += 1
            }
        }
        return out.toString()
    }
}
