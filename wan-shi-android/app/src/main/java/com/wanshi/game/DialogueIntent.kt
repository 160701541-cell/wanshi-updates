package com.wanshi.game

/**
 * P2.2 topic intent layer: what the player is actually trying to do in
 * a conversation, classified before willingness/gating so each intent
 * can carry its own relationship consequences.
 *
 * Classification is rule-based and honest about failure: a topic that
 * matches nothing is [Intent.UNKNOWN] and the NPC asks for clarification
 * instead of pretending to understand. Sensitive/private gating stays in
 * [NpcWillingness] (P1.4); this layer adds intent-specific gates (an
 * invitation from a near-stranger is declined, help is refused while
 * resentment is high) and per-intent relationship effects, all with
 * traceable refusal reasons.
 */
enum class DialogueIntent(val label: String) {
    GREETING("问候"),
    RECENT("近况"),
    NEWS("打听消息"),
    BUSINESS("生意"),
    HELP("求助"),
    INVITE("邀请"),
    QUESTION("质疑"),
    APOLOGY("道歉"),
    PROMISE("承诺"),
    CHAT("闲谈"),
    UNKNOWN("未明")
}

object DialogueIntents {

    data class Effect(
        val closenessDelta: Int = 0,
        val trustDelta: Int = 0,
        val respectDelta: Int = 0,
        val resentmentDelta: Int = 0,
        val moodDelta: Int = 0
    )

    private val markers: List<Pair<DialogueIntent, List<String>>> = listOf(
        DialogueIntent.APOLOGY to listOf("道歉", "对不起", "赔罪", "是我不对", "请原谅", "多有得罪"),
        DialogueIntent.PROMISE to listOf(
            "我答应", "我保证", "我承诺", "答应你", "下次给你", "改日给你", "一定给你", "兑现承诺"
        ),
        DialogueIntent.INVITE to listOf("邀请", "请你来", "一起去", "来我家", "同去", "赏脸"),
        DialogueIntent.HELP to listOf("帮忙", "求助", "拜托", "委托", "求你", "相助", "帮我"),
        DialogueIntent.QUESTION to listOf("为什么", "怎么回事", "质疑", "是不是你", "你为何", "凭什么"),
        DialogueIntent.BUSINESS to listOf("生意", "买卖", "价钱", "价格", "货物", "进货", "行情"),
        DialogueIntent.NEWS to listOf("消息", "传闻", "听说", "新鲜事", "打听", "秘密", "私事"),
        DialogueIntent.RECENT to listOf("近况", "可好", "最近如何", "身体如何", "近来如何"),
        DialogueIntent.GREETING to listOf("你好", "问候", "早安", "幸会", "久仰", "见过")
    )

    fun classify(rawTopic: String): DialogueIntent {
        val topic = rawTopic.trim()
        if (topic.isBlank() || topic == "随意聊聊" || topic == "闲聊" || topic == "聊聊家常") {
            return DialogueIntent.CHAT
        }
        for ((intent, words) in markers) {
            if (words.any { topic.contains(it) }) return intent
        }
        return DialogueIntent.UNKNOWN
    }

    /**
     * Intent-specific gate on top of willingness. Returns a refusal line
     * naming its cause, or null when the intent may proceed.
     */
    fun gate(
        intent: DialogueIntent, person: PersonState,
        relationship: RelationshipState?
    ): String? {
        val trust = relationship?.trust ?: 0
        val closeness = relationship?.closeness ?: person.affinity
        val resentment = relationship?.resentment ?: 0
        return when (intent) {
            DialogueIntent.INVITE ->
                if (closeness < 5 && trust < 10) {
                    "我们还不算熟络，你的邀约我先婉谢了。（关系尚浅）"
                } else null
            DialogueIntent.HELP ->
                if (resentment >= 30) {
                    "你先前做的事我还记着，这个忙我帮不了。（心怀怨恨）"
                } else null
            DialogueIntent.QUESTION ->
                if (resentment >= 60) {
                    "你这般质问，我无话可说。（心怀怨恨）"
                } else null
            else -> null
        }
    }

    /**
     * Relationship effect of a willing conversation. [baseAffinityDelta]
     * is the P0 willingness result (new specific topic = +1, repeat/idle
     * = 0); [coolingDown] zeroes positive gains so repeating an intent
     * inside its P2.1 cooldown cannot farm relationship.
     */
    fun effect(
        intent: DialogueIntent, relationship: RelationshipState?,
        baseAffinityDelta: Int, coolingDown: Boolean
    ): Effect {
        val trust = relationship?.trust ?: 0
        val resentment = relationship?.resentment ?: 0
        val gain = if (coolingDown) 0 else 1
        return when (intent) {
            DialogueIntent.GREETING ->
                Effect(closenessDelta = gain, moodDelta = gain)
            DialogueIntent.RECENT, DialogueIntent.NEWS, DialogueIntent.BUSINESS ->
                Effect(
                    closenessDelta = baseAffinityDelta,
                    trustDelta = baseAffinityDelta
                )
            DialogueIntent.HELP ->
                Effect(trustDelta = gain)
            DialogueIntent.INVITE ->
                Effect(closenessDelta = gain, trustDelta = gain, moodDelta = gain)
            DialogueIntent.QUESTION ->
                if (trust >= 10) Effect(respectDelta = gain)
                else Effect(resentmentDelta = 2, moodDelta = -2)
            DialogueIntent.APOLOGY ->
                if (resentment > 0) {
                    Effect(trustDelta = 1, resentmentDelta = -4, moodDelta = 2)
                } else Effect(moodDelta = gain)
            DialogueIntent.PROMISE ->
                Effect(trustDelta = gain)
            DialogueIntent.CHAT, DialogueIntent.UNKNOWN -> Effect()
        }
    }

    /** Clarification instead of pretending to understand an unknown topic. */
    fun clarification(person: PersonState): String =
        "你这话我没听明白——是想打听消息、谈生意，还是有事相托？说具体些，我才好答你。（话题未明）"

    /**
     * State-driven reply (P2.5): intent line composed with the corpus
     * context (occupation/region/identity/personality/relationship/
     * situation). News/business still go through FactGate in the
     * engine first; this corpus never invents specifics for them.
     */
    fun reply(
        state: GameState, person: PersonState,
        relationship: RelationshipState?,
        intent: DialogueIntent, topic: String, seed: Int
    ): String {
        val context = DialogueLibrary.contextOf(state, person, relationship, intent, topic)
        return when (intent) {
            DialogueIntent.NEWS, DialogueIntent.BUSINESS ->
                DialogueLibrary.forTopic(person, topic, seed)
            DialogueIntent.CHAT ->
                DialogueLibrary.forContext(context, seed)
            DialogueIntent.UNKNOWN -> clarification(person)
            else -> intentLine(intent, seed) + " " +
                DialogueLibrary.forContext(context, seed + 11)
        }
    }

    /** Intent-flavoured reply line; business/news reuse the topic corpus. */
    fun reply(
        person: PersonState, intent: DialogueIntent, topic: String, seed: Int
    ): String = when (intent) {
        DialogueIntent.NEWS, DialogueIntent.BUSINESS ->
            DialogueLibrary.forTopic(person, topic, seed)
        DialogueIntent.CHAT -> DialogueLibrary.forPerson(person, seed)
        DialogueIntent.UNKNOWN -> clarification(person)
        else -> intentLine(intent, seed) + " " +
            DialogueLibrary.forPerson(person, seed + 11)
    }


    /** 时辰/心情/关系调味句：同一话题不同境况说不同的话。 */
    fun flavor(state: GameState, person: PersonState, relationship: RelationshipState?, seed: Int): String {
        val pool = when {
            state.hour in 21..23 || state.hour in 0..4 -> listOf(
                "夜深了，我长话短说。", "这个时辰还来找我，定是有要紧事。", "灯都快熄了，你说吧。")
            state.hour in 5..7 -> listOf(
                "起这么早？正好，我刚开门。", "晨光正好，有话慢慢说。", "我刚忙完清早的活计。")
            state.hour in 12..13 -> listOf(
                "正用饭呢，不嫌弃就坐下一起。", "晌午歇口气，你来得巧。", "刚扒拉两口饭，你说。")
            person.mood <= 30 -> listOf(
                "我今日心里堵得慌，话可能不好听。", "唉，正烦着呢，你长话短说。", "心情不佳，莫怪我怠慢。")
            person.mood >= 75 -> listOf(
                "今日心情好，你尽管问。", "哈哈，你来得正是时候。", "人逢喜事，话也多些。")
            (relationship?.closeness ?: person.affinity) >= 30 -> listOf(
                "自家人，不必拘礼。", "你我之间，有话直说。", "坐近些，慢慢聊。")
            (relationship?.closeness ?: person.affinity) <= 0 -> listOf(
                "你我素不相识，先说清来意吧。", "阁下是？有事请讲。", "萍水相逢，话说在明处。")
            else -> listOf("你说，我听着。", "嗯，这事得从头说起。", "坐下说，不急。")
        }
        return pool[Math.floorMod(seed, pool.size)]
    }

    /** 重复追问的厌烦/拒绝/赶人台词，按程度分档、轮换不连复。 */
    fun repeatRefusal(streak: Int, seed: Int): String {
        val pool = when {
            streak >= 5 -> listOf(
                "够了！同一句话问个没完，你当我是复读的鹦鹉？今日不见客了，走吧！（赶人）",
                "我把话撂这儿：今天不再答你任何事，改日再来也得换个话题。（赶人）",
                "再问下去休怪我翻脸。送客！（赶人）")
            streak >= 3 -> listOf(
                "这事我已经答过好几遍了，你到底听没听进去？（厌烦）",
                "翻来覆去就这一句，我没工夫陪你耗。（厌烦）",
                "我知道的都说了，再问也是这句。换个话题，或者改日再来。（厌烦）")
            else -> listOf(
                "刚说过的事，怎么又问？（重复追问）",
                "这事方才已经讲明了，你记性倒差。（重复追问）")
        }
        return pool[Math.floorMod(seed, pool.size)]
    }

    private fun intentLine(intent: DialogueIntent, seed: Int): String {
        val pool = when (intent) {
            DialogueIntent.GREETING -> listOf(
                "好，好，难得你还记得来看看我。", "托福，一切都还过得去。", "你来了？坐下说吧。", "哟，稀客。先喝口茶再说话。", "见你精神还好，我便放心了。", "你这一来，倒让我想起前些日子的事。", "坐吧，别站着，怪生分的。", "难得清闲，正想找个人说说话。"
            )
            DialogueIntent.RECENT -> listOf(
                "日子还是照常过，只是每天都有些琐碎事情要忙。",
                "最近还算平顺，暂时没有什么大事。", "有劳挂念，眼下尚能应付。",
                "前几日忙得脚不沾地，这两天才缓过来。", "家里一切都好，就是手头活计排得满。",
                "说不上好也说不上坏，日子总得往前过。", "身子骨还硬朗，就是夜里睡得浅。",
                "刚把手头的事料理完，正想歇口气。"
            )
            DialogueIntent.HELP -> listOf(
                "你先说说是什么事，我看看能不能搭把手。",
                "力所能及的事，我不会推辞；太难的我也得直说。",
                "求人办事先把来龙去脉讲清，我才好帮你。"
            )
            DialogueIntent.INVITE -> listOf(
                "难得你相邀，我记下了，到时尽量赴约。",
                "好意心领了，我安排一下手头的事便去。",
                "既然你开口，我便走这一趟。"
            )
            DialogueIntent.QUESTION -> listOf(
                "你既问到这份上，我便直说：事情不是你想的那样。",
                "这话问得突然，不过我行得正，不怕你问。",
                "其中缘由一两句说不清，你容我慢慢讲。"
            )
            DialogueIntent.APOLOGY -> listOf(
                "罢了，你肯认错，这事便翻篇吧。",
                "话说开了就好，往后彼此多担待。",
                "我也不是记仇的人，你心里有数便好。"
            )
            DialogueIntent.PROMISE -> listOf(
                "好，我记下你这句话了，可别让我空等。",
                "君子一言，我便等你的下文。",
                "你既答应了，我便信你这一回。"
            )
            else -> listOf("你说的这件事，我得想一想。")
        }
        return pool[Math.floorMod(seed, pool.size)]
    }
}
