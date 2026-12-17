package com.wanshi.game

/**
 * One thing an NPC remembers about talking with the player.
 *
 * [category] is the broad topic (生意买卖, 修行之事, ...), [note] is what was
 * actually said, [count] how many times it came up. Entries are kept in
 * chronological order, most recent last.
 */
data class NpcMemory(
    val category: String,
    val note: String,
    val count: Int = 1,
    val importance: Int = 1,
    val lastDate: String = "",
    val location: String = ""
)

/**
 * Long-term NPC memory: accumulation, recall lines and save encoding.
 *
 * Pure Kotlin (no Android / org.json) so the whole round-trip is covered by
 * plain JVM unit tests, mirroring LifeBackgrounds. MainActivity stores the
 * encoded form inside each person's save JSON.
 */
object NpcMemories {
    const val MAX_PER_NPC = 12

    private const val VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    // lastMemory values written by the daily simulation, not real conversations.
    private val fillerMemories = setOf("尚未与你相识", "今日劳累，打算早些休息", "今日忙于自己的生活")

    /** Broad topic + importance for a raw player topic. */
    fun classify(rawTopic: String): Pair<String, Int> {
        val topic = rawTopic.trim()
        return when {
            topic.isBlank() || topic == "随意聊聊" -> "闲谈" to 1
            listOf("消息", "新鲜事", "传闻", "听说").any { topic.contains(it) } -> "镇上消息" to 1
            listOf("生意", "买卖", "价钱", "价格", "货物", "进货").any { topic.contains(it) } -> "生意买卖" to 2
            listOf("修行", "修炼", "灵石", "功法", "坊市", "修士").any { topic.contains(it) } -> "修行之事" to 3
            listOf("家人", "家里", "父亲", "母亲", "妹妹", "哥哥", "姐姐", "弟弟", "亲人").any { topic.contains(it) } -> "家中之事" to 2
            listOf("帮忙", "求助", "委托", "借钱", "拜托").any { topic.contains(it) } -> "请托之事" to 3
            listOf("生病", "病情", "药材", "受伤", "伤势").any { topic.contains(it) } -> "健康药事" to 2
            listOf("近况", "可好", "最近如何").any { topic.contains(it) } -> "近况" to 1
            else -> "其他话题" to 1
        }
    }

    private fun noteFor(rawTopic: String): String {
        val topic = rawTopic.trim()
        return if (topic.isBlank() || topic == "随意聊聊") "闲聊家常" else topic.take(30)
    }

    /**
     * Record a conversation. Repeating the same topic refreshes its entry
     * (count + 1, moved to most-recent) instead of duplicating it. Beyond
     * [MAX_PER_NPC] the least important, oldest entries are forgotten first;
     * the entry just recorded is never the one evicted.
     */
    fun remember(person: PersonState, rawTopic: String, dateText: String, location: String) {
        val (category, importance) = classify(rawTopic)
        val note = noteFor(rawTopic)
        val existing = person.memories.firstOrNull { it.category == category && it.note == note }
        if (existing != null) person.memories.remove(existing)
        person.memories.add(
            NpcMemory(
                category = category,
                note = note,
                count = (existing?.count ?: 0) + 1,
                importance = maxOf(importance, existing?.importance ?: 0),
                lastDate = dateText,
                location = location
            )
        )
        while (person.memories.size > MAX_PER_NPC) {
            val candidates = person.memories.dropLast(1)
            val evict = candidates.minWithOrNull(
                compareBy<NpcMemory> { it.importance }.thenBy { candidates.indexOf(it) }
            ) ?: break
            person.memories.remove(evict)
        }
    }

    /**
     * A line showing the NPC remembers earlier conversations, or null on a
     * first meeting. Same-category history is always recalled; otherwise the
     * most recent memory surfaces on alternate visits so it does not feel
     * mechanical.
     */
    fun recallLine(person: PersonState, rawTopic: String, seed: Int): String? {
        if (person.memories.isEmpty()) return null
        val (category, _) = classify(rawTopic)
        val sameTopic = person.memories.lastOrNull { it.category == category }
        if (sameTopic != null) {
            return if (sameTopic.count >= 2) {
                "这事你已经提过几次了——「" + sameTopic.note + "」，我都记着呢。"
            } else {
                "上回你提起「" + sameTopic.note + "」，我还记着。"
            }
        }
        if (Math.floorMod(seed, 2) != 0) return null
        val latest = person.memories.last()
        val where = if (latest.location.isBlank()) "" else "在" + latest.location
        return "上次" + where + "聊起「" + latest.note + "」，后来可有下文？"
    }

    fun encode(memories: List<NpcMemory>): String =
        (listOf(VERSION) + memories.takeLast(MAX_PER_NPC).map { memory ->
            listOf(
                memory.category, memory.note, memory.count.toString(),
                memory.importance.toString(), memory.lastDate, memory.location
            ).joinToString(FIELD_SEP) { escape(it) }
        }).joinToString(RECORD_SEP)

    /** Malformed or missing data decodes to an empty list. */
    fun decode(encoded: String?): List<NpcMemory> {
        if (encoded.isNullOrBlank()) return emptyList()
        val parts = encoded.split(RECORD_SEP)
        if (parts.firstOrNull() != VERSION) return emptyList()
        return parts.drop(1).filter { it.isNotEmpty() }.mapNotNull { record ->
            val fields = record.split(FIELD_SEP).map { unescape(it) }
            if (fields.size < 6 || fields[0].isBlank() || fields[1].isBlank()) return@mapNotNull null
            val count = fields[2].toIntOrNull() ?: return@mapNotNull null
            val importance = fields[3].toIntOrNull() ?: return@mapNotNull null
            NpcMemory(
                category = fields[0], note = fields[1],
                count = count.coerceIn(1, 999), importance = importance.coerceIn(1, 3),
                lastDate = fields[4], location = fields[5]
            )
        }.takeLast(MAX_PER_NPC)
    }

    /**
     * Restore from a save. Old saves have no encoded memories: a meaningful
     * [lastMemory] (an actual past conversation, not daily-simulation
     * filler) seeds one entry so the NPC does not forget the player
     * entirely after the upgrade.
     */
    fun restore(encoded: String?, lastMemory: String): List<NpcMemory> {
        val decoded = decode(encoded)
        if (decoded.isNotEmpty()) return decoded
        val legacy = lastMemory.trim()
        if (legacy.isBlank() || legacy in fillerMemories) return emptyList()
        return listOf(NpcMemory(category = "往事", note = legacy.take(40), count = 1, importance = 2))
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
