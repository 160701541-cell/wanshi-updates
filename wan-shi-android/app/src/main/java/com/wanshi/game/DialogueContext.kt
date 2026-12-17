package com.wanshi.game

/**
 * P2.1 dialogue context model: per-NPC conversation state that sits
 * alongside (not instead of) the long-term memory in [NpcMemories].
 *
 * Long-term memory answers "what have we talked about, ever"; the context
 * answers "where does this conversation stand": the most recent topics,
 * facts the player has told this NPC, promises the player made to them
 * and whether they were kept, and a per-topic cooldown so asking the
 * same thing again and again is noticed instead of farmed.
 *
 * Pure Kotlin and persisted by NPC id through [SaveCodec]; old saves
 * without the field derive a context from existing long-term memories,
 * so nobody forgets the player after the upgrade.
 */
data class PlayerPromise(
    val text: String,
    val madeDay: Long,
    /** Absolute day the promise falls due; -1 means no fixed date. */
    val dueDay: Long = -1,
    var fulfilled: Boolean = false,
    /** P2.4: fulfilment reward / overdue penalty each settle once. */
    var rewarded: Boolean = false,
    var overduePenalized: Boolean = false
)

/** P2.4: a secret about this NPC that the player told someone else. */
data class PendingLeak(
    val text: String,
    val toldToNpcId: String,
    val day: Long,
    var settled: Boolean = false
)

data class DialogueContext(
    val npcId: String,
    /** Most recent topic notes, oldest first, capped. */
    val recentTopics: MutableList<String> = mutableListOf(),
    /** Facts this NPC knows about the player from conversation. */
    val knownFacts: MutableList<String> = mutableListOf(),
    val promises: MutableList<PlayerPromise> = mutableListOf(),
    /** Topic category -> absolute day it was last asked about. */
    val topicLastAskedDay: MutableMap<String, Long> = mutableMapOf(),
    /** Topic category -> how many times it has been asked in total. */
    val topicAskCounts: MutableMap<String, Int> = mutableMapOf(),
    /** P2.4: topic category -> day repeat-question penalty last settled. */
    val repeatPenaltyDays: MutableMap<String, Long> = mutableMapOf(),
    /** P2.4: last day a gift was accepted, and how many that day. */
    var lastGiftDay: Long = -1,
    var giftCountToday: Int = 0,
    /** P2.4: leaked secrets about this NPC awaiting discovery. */
    val pendingLeaks: MutableList<PendingLeak> = mutableListOf(),
    // 防刷对话（真机问题）：同日重复话题连问次数/厌烦度/赶人期限/
    // 上一句台词（防连复）/同日交谈次数。旧档缺字段时取默认值。
    var repeatStreak: Int = 0,
    var lastCategory: String = "",
    var annoyance: Int = 0,
    var dismissedUntilDay: Long = -1,
    var lastTalkDay: Long = -1,
    var talksToday: Int = 0,
    var lastReply: String = ""
) {
    fun openPromises(): List<PlayerPromise> = promises.filter { !it.fulfilled }
    fun overduePromises(day: Long): List<PlayerPromise> =
        openPromises().filter { it.dueDay >= 0 && day > it.dueDay }
}

object DialogueContexts {
    const val MAX_RECENT_TOPICS = 6
    const val MAX_KNOWN_FACTS = 12
    const val MAX_PROMISES = 8

    /** Asking the same category again within this many days is "again so soon". */
    const val COOLDOWN_DAYS = 2L

    private const val VERSION = "v2"
    private const val LEGACY_VERSION = "v1"
    private const val FIELD_SEP = "\u001F"
    private const val RECORD_SEP = "\u001E"

    private val promiseMarkers = listOf(
        "我答应", "我保证", "我承诺", "答应你", "下次给你", "改日给你", "一定给你", "回头给你"
    )
    private val fulfillMarkers = listOf("兑现承诺", "履行承诺", "说话算话", "答应你的事办好了")
    private val factMarkers = listOf("我是", "我家", "我住", "我叫", "我来自", "我打算", "我想去")

    /** Context for [person], deriving one from long-term memory if absent. */
    fun of(state: GameState, person: PersonState): DialogueContext =
        state.dialogueContexts.getOrPut(person.id) { derive(person) }

    fun peek(state: GameState, person: PersonState): DialogueContext? =
        state.dialogueContexts[person.id]

    /** Make sure every NPC has a context (used before saving). */
    fun ensure(state: GameState) {
        state.people.forEach { of(state, it) }
    }

    /** Old-save derivation: recent topics and facts from long-term memory. */
    fun derive(person: PersonState): DialogueContext {
        val context = DialogueContext(person.id)
        person.memories.takeLast(MAX_RECENT_TOPICS).forEach { memory ->
            context.recentTopics.add(memory.note)
            context.topicAskCounts[memory.category] =
                (context.topicAskCounts[memory.category] ?: 0) + memory.count
        }
        person.memories.takeLast(MAX_KNOWN_FACTS).forEach { memory ->
            val fact = "玩家提起过「" + memory.note + "」"
            if (fact !in context.knownFacts) context.knownFacts.add(fact)
        }
        return context
    }

    data class Cooldown(
        val category: String,
        /** Asked about this category before, ever. */
        val askedBefore: Boolean,
        /** Asked again within [COOLDOWN_DAYS] of the last time. */
        val coolingDown: Boolean,
        val askCount: Int
    )

    /** Cooldown state for asking [rawTopic] on absolute [day], before recording. */
    fun cooldown(context: DialogueContext, rawTopic: String, day: Long): Cooldown {
        val (category, _) = NpcMemories.classify(rawTopic)
        val lastDay = context.topicLastAskedDay[category]
        return Cooldown(
            category = category,
            askedBefore = (context.topicAskCounts[category] ?: 0) > 0,
            coolingDown = lastDay != null && day - lastDay in 0..COOLDOWN_DAYS,
            askCount = context.topicAskCounts[category] ?: 0
        )
    }

    /**
     * Record one conversation turn: recent topic, known fact, cooldown
     * bookkeeping, and promise detection. Returns the promise recorded
     * or fulfilled by this turn, if any, so the reply can acknowledge it.
     */
    fun recordTopic(
        state: GameState, person: PersonState, rawTopic: String
    ): PlayerPromise? {
        val context = of(state, person)
        val day = Relationships.absoluteDay(state)
        val topic = rawTopic.trim()
        val (category, _) = NpcMemories.classify(topic)
        val note = if (topic.isBlank() || topic == "随意聊聊") "闲聊家常" else topic.take(30)

        context.recentTopics.remove(note)
        context.recentTopics.add(note)
        while (context.recentTopics.size > MAX_RECENT_TOPICS) {
            context.recentTopics.removeAt(0)
        }
        context.topicLastAskedDay[category] = day
        context.topicAskCounts[category] = (context.topicAskCounts[category] ?: 0) + 1

        if (topic.isNotBlank() && topic != "随意聊聊") {
            val fact = if (factMarkers.any { topic.contains(it) }) {
                "玩家说过：「" + topic.take(40) + "」"
            } else {
                "玩家提起过「" + note + "」"
            }
            if (fact !in context.knownFacts) {
                context.knownFacts.add(fact)
                while (context.knownFacts.size > MAX_KNOWN_FACTS) {
                    context.knownFacts.removeAt(0)
                }
            }
        }

        if (fulfillMarkers.any { topic.contains(it) }) {
            val open = context.openPromises().firstOrNull()
            if (open != null) {
                open.fulfilled = true
                return open
            }
        }
        if (promiseMarkers.any { topic.contains(it) }) {
            val dueInDays = when {
                listOf("明天", "明日").any { topic.contains(it) } -> 1L
                listOf("三天", "三日").any { topic.contains(it) } -> 3L
                listOf("七天", "七日", "一周").any { topic.contains(it) } -> 7L
                listOf("下次", "改日", "回头").any { topic.contains(it) } -> 3L
                else -> -1L
            }
            val promise = PlayerPromise(
                text = topic.take(60), madeDay = day,
                dueDay = if (dueInDays >= 0) day + dueInDays else -1
            )
            context.promises.add(promise)
            while (context.promises.size > MAX_PROMISES) {
                // Forget fulfilled promises first; never drop an open one silently.
                val fulfilled = context.promises.firstOrNull { it.fulfilled }
                if (fulfilled != null) context.promises.remove(fulfilled)
                else context.promises.removeAt(0)
            }
            return promise
        }
        return null
    }

    /** Record a promise directly (quests/events), due in [dueInDays] if >= 0. */
    fun recordPromise(
        state: GameState, person: PersonState, text: String, dueInDays: Long = -1
    ): PlayerPromise {
        val day = Relationships.absoluteDay(state)
        val promise = PlayerPromise(
            text = text.take(60), madeDay = day,
            dueDay = if (dueInDays >= 0) day + dueInDays else -1
        )
        of(state, person).promises.add(promise)
        return promise
    }

    /**
     * A line showing the conversation has a past: an open (especially
     * overdue) promise is mentioned first, then a topic asked again
     * inside its cooldown. Null when there is nothing to remark on.
     */
    fun contextLine(
        state: GameState, person: PersonState, rawTopic: String
    ): String? {
        val context = peek(state, person) ?: return null
        val day = Relationships.absoluteDay(state)
        val overdue = context.overduePromises(day).firstOrNull()
        if (overdue != null) {
            return "你先前答应我的事——「" + overdue.text + "」，日子已经过了，可别忘了。"
        }
        val cool = cooldown(context, rawTopic, day)
        if (cool.coolingDown && cool.askCount >= 1) {
            return "这事你这几日已经问过" + cool.askCount + "回了，我知道的还是那些。"
        }
        val open = context.openPromises().firstOrNull()
        if (open != null && Math.floorMod(day + person.id.hashCode(), 3) == 0) {
            return "对了，你答应我的「" + open.text + "」，我可记着呢。"
        }
        return null
    }

    // ---- persistence (own codec, same style as Relationships) ----

    fun encode(contexts: Map<String, DialogueContext>): String =
        (listOf(VERSION) + contexts.values.sortedBy { it.npcId }.map { context ->
            val fields = mutableListOf<String>()
            fields.add(context.npcId)
            fields.add(context.recentTopics.size.toString())
            fields.addAll(context.recentTopics)
            fields.add(context.knownFacts.size.toString())
            fields.addAll(context.knownFacts)
            fields.add(context.promises.size.toString())
            context.promises.forEach { promise ->
                fields.add(promise.text)
                fields.add(promise.madeDay.toString())
                fields.add(promise.dueDay.toString())
                fields.add(if (promise.fulfilled) "1" else "0")
                fields.add(if (promise.rewarded) "1" else "0")
                fields.add(if (promise.overduePenalized) "1" else "0")
            }
            fields.add(context.topicLastAskedDay.size.toString())
            context.topicLastAskedDay.entries.sortedBy { it.key }.forEach { (key, day) ->
                fields.add(key); fields.add(day.toString())
            }
            fields.add(context.topicAskCounts.size.toString())
            context.topicAskCounts.entries.sortedBy { it.key }.forEach { (key, count) ->
                fields.add(key); fields.add(count.toString())
            }
            fields.add(context.repeatPenaltyDays.size.toString())
            context.repeatPenaltyDays.entries.sortedBy { it.key }.forEach { (key, day) ->
                fields.add(key); fields.add(day.toString())
            }
            fields.add(context.lastGiftDay.toString())
            fields.add(context.giftCountToday.toString())
            fields.add(context.pendingLeaks.size.toString())
            context.pendingLeaks.forEach { leak ->
                fields.add(leak.text)
                fields.add(leak.toldToNpcId)
                fields.add(leak.day.toString())
                fields.add(if (leak.settled) "1" else "0")
            }
            fields.add(context.repeatStreak.toString())
            fields.add(context.lastCategory)
            fields.add(context.annoyance.toString())
            fields.add(context.dismissedUntilDay.toString())
            fields.add(context.lastTalkDay.toString())
            fields.add(context.talksToday.toString())
            fields.add(context.lastReply)
            fields.joinToString(FIELD_SEP) { escape(it) }
        }).joinToString(RECORD_SEP)

    /** Malformed records are skipped; missing data decodes empty. */
    fun decode(encoded: String?): Map<String, DialogueContext> {
        if (encoded.isNullOrBlank()) return emptyMap()
        val parts = encoded.split(RECORD_SEP)
        val version = parts.firstOrNull()
        if (version != VERSION && version != LEGACY_VERSION) return emptyMap()
        val result = linkedMapOf<String, DialogueContext>()
        parts.drop(1).filter { it.isNotEmpty() }.forEach { record ->
            val fields = record.split(FIELD_SEP).map { unescape(it) }
            decodeRecord(fields, version == VERSION)?.let { result[it.npcId] = it }
        }
        return result
    }

    private fun decodeRecord(fields: List<String>, v2: Boolean): DialogueContext? {
        var index = 0
        fun next(): String? = fields.getOrNull(index++)
        fun nextCount(max: Int): Int? {
            val count = next()?.toIntOrNull() ?: return null
            return if (count in 0..max) count else null
        }
        val npcId = next()?.takeIf { it.isNotBlank() } ?: return null
        val context = DialogueContext(npcId)
        val topicCount = nextCount(MAX_RECENT_TOPICS) ?: return null
        repeat(topicCount) { context.recentTopics.add(next() ?: return null) }
        val factCount = nextCount(MAX_KNOWN_FACTS) ?: return null
        repeat(factCount) { context.knownFacts.add(next() ?: return null) }
        val promiseCount = nextCount(MAX_PROMISES) ?: return null
        repeat(promiseCount) {
            val text = next() ?: return null
            val madeDay = next()?.toLongOrNull() ?: return null
            val dueDay = next()?.toLongOrNull() ?: return null
            val fulfilled = next() ?: return null
            val rewarded = if (v2) (next() ?: return null) == "1" else fulfilled == "1"
            val penalized = if (v2) (next() ?: return null) == "1" else false
            context.promises.add(
                PlayerPromise(
                    text, madeDay, dueDay.coerceAtLeast(-1), fulfilled == "1",
                    rewarded, penalized
                )
            )
        }
        val cooldownCount = nextCount(64) ?: return null
        repeat(cooldownCount) {
            val key = next() ?: return null
            val day = next()?.toLongOrNull() ?: return null
            if (key.isNotBlank()) context.topicLastAskedDay[key] = day
        }
        val countCount = nextCount(64) ?: return null
        repeat(countCount) {
            val key = next() ?: return null
            val count = next()?.toIntOrNull() ?: return null
            if (key.isNotBlank()) context.topicAskCounts[key] = count.coerceIn(0, 9999)
        }
        if (v2) {
            val repeatCount = nextCount(64) ?: return null
            repeat(repeatCount) {
                val key = next() ?: return null
                val day = next()?.toLongOrNull() ?: return null
                if (key.isNotBlank()) context.repeatPenaltyDays[key] = day
            }
            context.lastGiftDay = next()?.toLongOrNull() ?: return null
            context.giftCountToday = (next()?.toIntOrNull() ?: return null).coerceIn(0, 99)
            val leakCount = nextCount(16) ?: return null
            repeat(leakCount) {
                val text = next() ?: return null
                val toldTo = next() ?: return null
                val day = next()?.toLongOrNull() ?: return null
                val settled = next() ?: return null
                context.pendingLeaks.add(PendingLeak(text, toldTo, day, settled == "1"))
            }
        }
        // 防刷字段为尾随可选字段：旧记录没有时保持默认值。
        context.repeatStreak = (next()?.toIntOrNull() ?: 0).coerceIn(0, 999)
        context.lastCategory = next() ?: ""
        context.annoyance = (next()?.toIntOrNull() ?: 0).coerceIn(0, 100)
        context.dismissedUntilDay = next()?.toLongOrNull() ?: -1
        context.lastTalkDay = next()?.toLongOrNull() ?: -1
        context.talksToday = (next()?.toIntOrNull() ?: 0).coerceIn(0, 999)
        context.lastReply = next() ?: ""
        return context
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
