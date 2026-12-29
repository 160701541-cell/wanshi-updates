package com.wanshi.game

/**
 * P2.4 multi-turn consequences: what a conversation leaves behind.
 *
 * Promises kept raise trust and promises left overdue damage it, each
 * settling exactly once; telling one NPC another's private affairs is
 * recorded as a leak and hurts when the subject finds out; asking the
 * same thing again inside its cooldown wears patience once a day; and
 * gifts to NPCs are judged by occupation preference and relationship,
 * capped daily so they cannot be farmed. Everything writes through
 * the P1.1 relationship entry point and into long-term memory, and
 * the settled flags persist in the P2.1 dialogue context.
 */
object DialogueConsequences {

    private val secretMarkers = listOf(
        "秘密", "私事", "家底", "别告诉", "不要告诉", "别跟人说", "私下告诉你"
    )

    /** Reward a fulfilled promise once; returns a reply line if settled. */
    fun settleFulfilled(
        state: GameState, person: PersonState, promise: PlayerPromise?
    ): String? {
        if (promise == null || !promise.fulfilled || promise.rewarded) return null
        promise.rewarded = true
        Relationships.changePerson(
            state, person, closenessDelta = 2, trustDelta = 3,
            respectDelta = 1, resentmentDelta = -2
        )
        NpcMemories.remember(
            person, "兑现了承诺：" + promise.text, state.dateText(), state.location
        )
        return "你说话算话，我心里记下了这份情。（兑现承诺·信任上升）"
    }

    /**
     * Penalise every promise that has fallen overdue, once each.
     * Called from the unified action settlement after the clock moves,
     * so crossing the due day is when trust is lost.
     */
    fun settleOverdue(state: GameState): List<String> {
        val day = Relationships.absoluteDay(state)
        val lines = mutableListOf<String>()
        state.people.forEach { person ->
            val context = DialogueContexts.peek(state, person) ?: return@forEach
            context.openPromises()
                .filter { it.dueDay >= 0 && day > it.dueDay && !it.overduePenalized }
                .forEach { promise ->
                    promise.overduePenalized = true
                    Relationships.changePerson(
                        state, person, closenessDelta = -2, trustDelta = -3,
                        resentmentDelta = 4
                    )
                    NpcMemories.remember(
                        person, "答应的事逾期未办：" + promise.text,
                        state.dateText(), state.location
                    )
                    lines.add(
                        person.name + "记着你逾期未办的承诺「" + promise.text +
                            "」，对你的信任打了折扣。（失信）"
                    )
                }
        }
        return lines
    }

    /**
     * Repeat questioning inside the P2.1 cooldown: patience wears once
     * per topic category per day, on top of the zero relationship gain.
     */
    fun settleRepeatQuestion(
        state: GameState, person: PersonState, topic: String,
        coolingDown: Boolean, askCount: Int
    ): String? {
        if (!coolingDown || askCount < 2) return null
        val context = DialogueContexts.of(state, person)
        val (category, _) = NpcMemories.classify(topic)
        val day = Relationships.absoluteDay(state)
        if (context.repeatPenaltyDays[category] == day) return null
        context.repeatPenaltyDays[category] = day
        Relationships.changePerson(state, person, resentmentDelta = 1)
        person.mood = (person.mood - 1).coerceIn(0, 100)
        return "你翻来覆去问同一件事，我有些不耐烦了。（重复追问）"
    }

    /** The NPC whose private affairs [topic] is about, if any. */
    fun leakVictim(
        state: GameState, target: PersonState, topic: String
    ): PersonState? {
        if (secretMarkers.none { topic.contains(it) }) return null
        return state.people.firstOrNull {
            it.id != target.id && topic.contains(it.name)
        }
    }

    /**
     * Record that the player told [target] about [victim]'s private
     * affairs. If the victim is right there, they find out at once;
     * otherwise it waits in their context until they next talk.
     * Returns consequence lines to append to the outcome.
     */
    fun recordLeak(
        state: GameState, target: PersonState, victim: PersonState, topic: String
    ): List<String> {
        val day = Relationships.absoluteDay(state)
        val victimContext = DialogueContexts.of(state, victim)
        val text = topic.trim().take(60)
        if (victimContext.pendingLeaks.any { it.text == text && !it.settled }) {
            return emptyList()
        }
        victimContext.pendingLeaks.add(PendingLeak(text, target.id, day))
        NpcMemories.remember(
            target, "向我透露了" + victim.name + "的私事",
            state.dateText(), state.location
        )
        return if (victim.location == state.location) {
            listOfNotNull(settleLeaks(state, victim))
        } else {
            listOf("你把" + victim.name + "的私事说给了" + target.name +
                "听。这话若传到" + victim.name + "耳里，怕是要生出嫌隙。（泄密）")
        }
    }

    /** Settle discovered leaks about [person] once each. */
    fun settleLeaks(state: GameState, person: PersonState): String? {
        val context = DialogueContexts.peek(state, person) ?: return null
        val pending = context.pendingLeaks.filter { !it.settled }
        if (pending.isEmpty()) return null
        pending.forEach { it.settled = true }
        Relationships.changePerson(
            state, person, closenessDelta = -3 * pending.size,
            trustDelta = -4 * pending.size, resentmentDelta = 6 * pending.size
        )
        NpcMemories.remember(
            person, "得知你把我的私事说给了别人听",
            state.dateText(), state.location
        )
        return person.name + "已经知道了你把他的私事说给别人听，" +
            "脸色很不好看。（泄密被知晓·信任受损）"
    }

    // ---- gifts to NPCs ----

    data class GiftCommand(val person: PersonState, val item: String)

    /**
     * Parse 送{item}给{name} / 把{item}送给{name} / 赠礼{name}{item}.
     * Family gift commands name a relation, not an NPC, so they never
     * match here and keep flowing to FamilyActions.
     */
    fun findGiftCommand(state: GameState, input: String): GiftCommand? {
        if (!listOf("送", "赠").any { input.contains(it) }) return null
        val person = state.people
            .filter { input.contains(it.name) }
            .maxByOrNull { it.name.length } ?: return null
        val item = ItemCatalog.all
            .filter { input.contains(it.name) }
            .maxByOrNull { it.name.length }?.name ?: return null
        return GiftCommand(person, item)
    }

    /** Occupation preference: 2 liked, 1 neutral, 0 disliked. */
    fun giftPreference(person: PersonState, item: String): Int {
        val definition = ItemCatalog.find(item) ?: return 1
        val likedCategories = when (person.occupation) {
            "商贩", "修士商贩" -> setOf("粮食", "干货", "饮品", "布料", "香料")
            "读书人" -> setOf("文具", "典籍", "饮品")
            "医者", "药农" -> setOf("药材", "药品", "饮品")
            "修士" -> setOf("灵石", "修行材料", "灵材", "符箓", "丹药")
            "农户" -> setOf("农具", "粮食", "食物", "工具")
            "渔户" -> setOf("工具", "饮品", "食物")
            "猎户" -> setOf("工具", "兵器", "饮品", "肉类")
            "工匠" -> setOf("工具", "工具材料", "木材", "金属")
            else -> setOf("食物", "饮品")
        }
        if (definition.category in likedCategories) return 2
        if (definition.category in setOf("兵器", "票据", "货币")) return 0
        return 1
    }

    fun performGift(state: GameState, command: GiftCommand): ActionOutcome {
        val person = command.person
        val item = command.item
        val definition = ItemCatalog.find(item)
        if (person.location != state.location) {
            return ActionOutcome(
                person.name + "现在在" + person.location + "，不在你所在的" +
                    state.location + "。", 0, false
            )
        }
        if (QuestGraph.isKeyItem(item)) {
            // 审计致命4类推: 主线凭据不可赠(当前凭据不在物品目录,
            // findGiftCommand 本就匹配不到; 此为引擎层双保险, 防
            // 日后凭据入目录后被送走软锁)。
            return ActionOutcome(
                item + "是查案的主线凭据,不能拿来送人。", 0, false
            )
        }
        if (definition == null || !definition.tradable) {
            return ActionOutcome("这样东西不适合拿来送人。", 0, false)
        }
        if ((state.inventory[item] ?: 0) < 1) {
            return ActionOutcome("你的行囊里没有" + item + "。", 0, false)
        }
        val relationship = Relationships.ofPerson(state, person)
        if (relationship.resentment >= 60 || person.affinity <= -10) {
            return ActionOutcome(
                person.name + "冷着脸把东西推了回来：「不必了。」（心怀怨恨）",
                5, false
            )
        }
        val context = DialogueContexts.of(state, person)
        val day = Relationships.absoluteDay(state)
        if (context.lastGiftDay == day && context.giftCountToday >= 1) {
            return ActionOutcome(
                person.name + "摆摆手：「今日已经收过你的东西了，心意到了就好。」" +
                    "（今日已赠礼）", 5, false
            )
        }
        // Validate-then-settle: only now does the item leave the bag.
        state.inventory[item] = (state.inventory[item] ?: 0) - 1
        if (context.lastGiftDay == day) context.giftCountToday++
        else {
            context.lastGiftDay = day
            context.giftCountToday = 1
        }
        val preference = giftPreference(person, item)
        val valueBonus = if (definition.basePrice >= 30) 1 else 0
        val (closeness, trust, line) = when (preference) {
            2 -> Triple(
                3 + valueBonus, 2,
                person.name + "眼睛一亮：「这" + item + "正合我用，你有心了。」" +
                    "（投其所好）"
            )
            0 -> Triple(
                0, 0,
                person.name + "皱了皱眉，还是收下了" + item +
                    "：「这东西……我用不上，先放着吧。」（并不合意）"
            )
            else -> Triple(
                1 + valueBonus, 1,
                person.name + "收下" + item + "，道了声谢。（赠礼）"
            )
        }
        if (closeness != 0 || trust != 0) {
            Relationships.changePerson(
                state, person, closenessDelta = closeness, trustDelta = trust
            )
        } else {
            Relationships.touchPerson(state, person)
        }
        if (preference == 2) person.mood = (person.mood + 2).coerceIn(0, 100)
        NpcMemories.remember(
            person, "送了我一份" + item, state.dateText(), state.location
        )
        HumanNature.recordFromPlayer(
            state, person, "赠礼",
            5 + preference * 5 + valueBonus * 10,
            "你送了" + person.name + "一份" + item
        )
        return ActionOutcome(line, 10, true, -1)
    }
}
