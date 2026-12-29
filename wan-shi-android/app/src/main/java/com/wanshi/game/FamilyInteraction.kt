package com.wanshi.game

import kotlin.math.min

/**
 * Visiting and talking with origin family members.
 *
 * Closeness (FamilyMember.affinity) grows with visits and is persisted with
 * the family save encoding. Reaching [CLOSENESS_THRESHOLD] triggers a
 * one-time family event: a gift suited to the relative, recorded in the
 * journal. Deceased relatives cannot be visited as living people; they can
 * be memorialised at home instead.
 */
object FamilyInteractions {
    const val CLOSENESS_THRESHOLD = 90
    const val AFFINITY_PER_VISIT = 2

    private val visitVerbs = listOf("拜访", "探望", "看望", "祭拜", "追忆", "聊天", "交谈", "说话")

    /** The family member named (by name or relation) in a visit command, if any. */
    fun findMentioned(state: GameState, input: String): FamilyMember? {
        if (visitVerbs.none { input.contains(it) }) return null
        return state.family.firstOrNull { input.contains(it.name) || input.contains(it.relation) }
    }

    fun visit(state: GameState, member: FamilyMember, seed: Int): ActionOutcome {
        if (!member.alive) return memorialise(state, member)
        val actual = FamilyEntities.actualLocation(member, state.hour)
        if (actual != state.location) {
            return ActionOutcome(
                member.relation + member.name + "现在在" + actual +
                    "，不在你所在的" + state.location + "。先过去再探望吧。", 0, false
            )
        }
        member.visits++
        Relationships.changeFamily(state, member, closenessDelta = AFFINITY_PER_VISIT, trustDelta = 1)
        val line = dialogueLine(member, seed)
        var message = "你探望了" + member.relation + member.name + "。" + member.name +
            "说道：「" + line + "」（亲近 " + member.affinity + "）"
        if (member.affinity >= CLOSENESS_THRESHOLD && !member.closenessRewarded) {
            member.closenessRewarded = true
            message += " " + closenessEvent(state, member)
        }
        return ActionOutcome(message, 30, true, -2)
    }

    private fun memorialise(state: GameState, member: FamilyMember): ActionOutcome {
        if (state.location != member.location) {
            return ActionOutcome(
                member.relation + member.name + "已经不在人世。他的牌位在" + member.location +
                    "，你可以在那里祭拜追忆。", 0, false
            )
        }
        member.visits++
        val entry = "你在" + member.location + "祭拜" + member.relation + member.name +
            "，把近来的事慢慢说给他听。"
        state.journal.add(0, entry)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        return ActionOutcome(
            entry + "香烟袅袅，你的心绪渐渐平静下来。（追忆 " + member.visits + " 次）",
            30, true, 3
        )
    }

    /** One-time gift/help event when closeness first reaches the threshold. */
    private fun closenessEvent(state: GameState, member: FamilyMember): String {
        val gift: Pair<String, Int>? = when {
            member.occupation.contains("行商") || member.occupation.contains("掌柜") ||
                member.occupation.contains("商人") -> null // gives silver instead, below
            member.occupation.contains("猎户") -> "兽皮" to 1
            member.occupation.contains("塾师") || member.occupation.contains("抄书") ||
                member.occupation.contains("秀才") -> "宣纸" to 2
            member.occupation.contains("祠堂") -> "下品灵石" to 1
            member.occupation.contains("农户") || member.occupation.contains("老农") -> "白米" to 2
            else -> "粗粮饼" to 2
        }
        val eventText = if (gift == null) {
            // 家人行商赠银饱和(1619):脏档银两MAX再收行商亲近二十两回绕为负,
            // 二十两银子文本与银两矛盾且closenessRewarded已置不可重领;
            // 饱和于MAX,正常值与负脏值逐值不变,不设上限钳(无锚)。
            state.silver =
                if (state.silver > Int.MAX_VALUE - 20) Int.MAX_VALUE else state.silver + 20
            member.name + "拉着你坐下，塞给你二十两银子：「在外头别亏着自己，家里有我。」"
        } else {
            // 家人赠礼饱和(1571):脏档赠物MAX再+1/+2回绕为负,
            // 一次性亲近事件赠礼反消失;饱和于MAX,正常值与负脏值逐值不变。
            val ownedGift = state.inventory[gift.first] ?: 0
            state.inventory[gift.first] =
                if (ownedGift > Int.MAX_VALUE - gift.second) Int.MAX_VALUE
                else ownedGift + gift.second
            member.name + "转身取来" + gift.first + "×" + gift.second +
                "塞到你手里：「拿着，家里惦记你。」"
        }
        state.journal.add(0, "家人" + member.name + "与你愈发亲近。" + eventText)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        return eventText
    }

    private fun dialogueLine(member: FamilyMember, seed: Int): String {
        val pool = when {
            member.affinity >= CLOSENESS_THRESHOLD -> listOf(
                "你能常回来，我心里就踏实了。",
                "家里一切都好，你只管去做自己的事。",
                "有空就回来吃饭，灶上总给你留着一份。"
            )
            member.affinity >= 70 -> listOf(
                "回来了？坐下喝口水，慢慢说。",
                "最近在外头可还顺当？别报喜不报忧。",
                "你小时候的事，我还记得清清楚楚。"
            )
            else -> listOf(
                "难得你还记得回来看看。",
                "坐吧。家里就这样，你也别太挂心。",
                "有什么事就直说，一家人不说两家话。"
            )
        }
        val occupationLine = when {
            member.occupation.contains("农户") || member.occupation.contains("老农") ->
                "地里的活计你不用操心，顾好自己就行。"
            member.occupation.contains("猎户") -> "进山千万小心，听见异响就退回来。"
            member.occupation.contains("行商") || member.occupation.contains("掌柜") ->
                "外头的人情账要记清，亲兄弟也要明算账。"
            member.occupation.contains("塾师") || member.occupation.contains("抄书") ||
                member.occupation.contains("秀才") -> "书读到哪里了？学问是安身立命的本钱。"
            member.occupation.contains("祠堂") -> "祠堂的香火我守着，祖上的事，你心里要有数。"
            else -> null
        }
        val base = pool[Math.floorMod(seed, pool.size)]
        return if (occupationLine != null && Math.floorMod(seed, 2) == 0) base + occupationLine else base
    }
}

/** P1.3 可执行家庭交互种类。 */
enum class FamilyAction { GREET, HELP, GIFT, BORROW, REPAY, CARE, APOLOGIZE }

/**
 * P1.3: executable family interactions beyond visiting. Every action is
 * validated before settlement (alive, actual location per P1.2 schedule,
 * stamina, items/silver, daily gates, debt cap) following P0.4 rules:
 * a rejection costs no time, stamina or resources. Relationship changes
 * go through the P1.1 unified entry; debt and daily gates persist in the
 * family save encoding, so repeat submission cannot farm rewards.
 */
object FamilyActions {
    const val BORROW_AMOUNT = 20
    const val DEBT_CAP = 60
    const val BORROW_MIN_TRUST = 30

    private val patterns: List<Pair<FamilyAction, List<String>>> = listOf(
        FamilyAction.APOLOGIZE to listOf("道歉", "赔不是", "赔罪"),
        FamilyAction.BORROW to listOf("借钱", "借银", "借些银"),
        FamilyAction.REPAY to listOf("还钱", "还银", "还债"),
        FamilyAction.GIFT to listOf("送礼", "赠礼", "送东西给"),
        FamilyAction.HELP to listOf("帮工", "干活", "帮忙做活"),
        FamilyAction.CARE to listOf("照料", "照顾"),
        FamilyAction.GREET to listOf("问候", "请安", "问好")
    )

    /** Parse "问候母亲" / "向母亲借钱" style commands, if any. */
    fun findCommand(state: GameState, input: String): Pair<FamilyMember, FamilyAction>? {
        val action = patterns.firstOrNull { (_, words) -> words.any { input.contains(it) } }?.first
            ?: return null
        val member = state.family.firstOrNull {
            input.contains(it.name) || input.contains(it.relation)
        } ?: return null
        return member to action
    }

    fun perform(state: GameState, member: FamilyMember, action: FamilyAction): ActionOutcome {
        if (!member.alive) {
            return reject(member.relation + member.name + "已经不在人世，你只能在" +
                member.location + "祭拜追忆。")
        }
        val actual = FamilyEntities.actualLocation(member, state.hour)
        if (actual != state.location) {
            return reject(member.relation + member.name + "现在在" + actual +
                "，不在你所在的" + state.location + "。先过去再说吧。")
        }
        val today = Relationships.absoluteDay(state)
        return when (action) {
            FamilyAction.GREET -> {
                if (member.lastGreetDay == today) return reject("你今天已经问候过" + member.name + "了。")
                member.lastGreetDay = today
                Relationships.changeFamily(state, member, closenessDelta = 1)
                ActionOutcome("你向" + member.relation + member.name + "问候起居。" +
                    member.name + "笑着应了，问你近来可好。（亲近 " + member.affinity + "）", 15, true, 0)
            }
            FamilyAction.HELP -> {
                if (member.lastHelpDay == today) return reject("你今天已经帮" + member.name + "干过活了，让人家也歇歇。")
                if (state.stamina < 12) return reject("你体力不支，帮不动活，先休息恢复体力。")
                member.lastHelpDay = today
                member.wealth = (member.wealth + 3).coerceAtMost(100000)
                member.health = (member.health + 1).coerceAtMost(100)
                Relationships.changeFamily(state, member, closenessDelta = 2, trustDelta = 2, respectDelta = 1)
                journal(state, "你帮" + member.relation + member.name + "干了半晌活，家里松快了些。")
                ActionOutcome("你挽起袖子帮" + member.relation + member.name + "干活，汗流浃背却心里踏实。" +
                    member.name + "直说有你搭手，活计轻省多了。（亲近 " + member.affinity + "）", 120, true, -12)
            }
            FamilyAction.GIFT -> {
                // 审计致命4: 自动选礼按字典序取第一件, 主线凭据
                // (如玄市货单残页)会被无意送走且无补领致 stage8
                // 软锁。选择层排除关键物品, 引擎层再拦截一次双保险。
                val item = state.inventory.entries
                    .filter { it.value > 0 && !QuestGraph.isKeyItem(it.key) }
                    .sortedBy { it.key }.firstOrNull()
                    ?: return reject(
                        if (state.inventory.entries.any {
                                it.value > 0 && QuestGraph.isKeyItem(it.key)
                            }
                        ) "行囊里只剩主线凭据,那是查案的证据,不能拿来送人。"
                        else "你的行囊里没有可以送人的东西。"
                    )
                if (QuestGraph.isKeyItem(item.key)) {
                    return reject(item.key + "是主线凭据,不能送人。")
                }
                state.inventory[item.key] = item.value - 1
                Relationships.changeFamily(state, member, closenessDelta = 3, trustDelta = 1)
                journal(state, "你送给" + member.relation + member.name + "一份" + item.key + "。")
                ActionOutcome("你把" + item.key + "送给" + member.relation + member.name + "。" +
                    member.name + "推辞不过，收下时眼里带笑。（亲近 " + member.affinity + "）", 15, true, 0)
            }
            FamilyAction.BORROW -> {
                val rel = Relationships.ofFamily(state, member)
                if (rel.trust < BORROW_MIN_TRUST && member.affinity < 60) {
                    return reject(member.name + "面露难色：「家里也紧巴，实在拿不出闲钱借你。」")
                }
                if (member.debt + BORROW_AMOUNT > DEBT_CAP) {
                    return reject("你已经欠" + member.name + member.debt + "两了，先还清旧账再说。")
                }
                member.debt += BORROW_AMOUNT
                // 家人借银饱和(1623):脏档银两MAX再借二十两回绕为负,
                // 欠账照记20而银两消失、数出二十两文本与银两矛盾;
                // 饱和于MAX,正常值与负脏值逐值不变,不设上限钳(无锚)。
                state.silver =
                    if (state.silver > Int.MAX_VALUE - BORROW_AMOUNT) Int.MAX_VALUE
                    else state.silver + BORROW_AMOUNT
                Relationships.changeFamily(state, member, closenessDelta = -1, resentmentDelta = 1)
                journal(state, "你向" + member.relation + member.name + "借了" + BORROW_AMOUNT +
                    "两银子，累计欠" + member.debt + "两。")
                ActionOutcome(member.name + "数出" + BORROW_AMOUNT + "两银子递给你：「拿去应急，记得还。」" +
                    "（欠" + member.name + " " + member.debt + "两）", 30, true, 0)
            }
            FamilyAction.REPAY -> {
                if (member.debt <= 0) return reject("你并不欠" + member.name + "的钱。")
                if (state.silver <= 0) return reject("你身无分文，拿什么还" + member.name + "？")
                val amount = min(state.silver.coerceAtLeast(0), member.debt).coerceAtLeast(0)
                state.silver -= amount
                member.debt -= amount
                Relationships.changeFamily(state, member, closenessDelta = 2, trustDelta = 3, resentmentDelta = -5)
                journal(state, "你还了" + member.relation + member.name + amount + "两银子" +
                    if (member.debt > 0) "，还欠" + member.debt + "两。" else "，旧账两清。")
                ActionOutcome("你把" + amount + "两银子还给" + member.name + "。" +
                    if (member.debt > 0) member.name + "点点头：「还差" + member.debt + "两，不急。」"
                    else member.name + "笑道：「一家人，账清了情分还在。」", 15, true, 0)
            }
            FamilyAction.CARE -> {
                if (member.lastCareDay == today) return reject("你今天已经照料过" + member.name + "了。")
                if (member.health >= 95 && member.illness == 0) return reject(member.name + "身体康健，不需要你照料。")
                if (state.stamina < 8) return reject("你体力不支，先休息恢复体力再照料家人。")
                member.lastCareDay = today
                member.health = (member.health + 6).coerceAtMost(100)
                if (member.illness == 1) member.illness = 0
                Relationships.changeFamily(state, member, closenessDelta = 2, trustDelta = 1)
                journal(state, "你照料" + member.relation + member.name + "，煎药擦身，守了好一阵。")
                ActionOutcome("你为" + member.relation + member.name + "煎药擦身，陪着说了会儿话。" +
                    member.name + "气色好了些。（健康" + FamilyEntities.healthLabel(member) +
                    "，亲近 " + member.affinity + "）", 60, true, -8)
            }
            FamilyAction.APOLOGIZE -> {
                val rel = Relationships.ofFamily(state, member)
                if (rel.resentment < 5) return reject("你与" + member.name + "并无芥蒂，不必道歉。")
                Relationships.changeFamily(state, member, closenessDelta = 2, trustDelta = 1, resentmentDelta = -15)
                journal(state, "你向" + member.relation + member.name + "赔了不是，旧怨消解了些。")
                ActionOutcome("你低头向" + member.relation + member.name + "道歉，把话说开。" +
                    member.name + "叹了口气：「一家人，不记这个仇。」", 30, true, 0)
            }
        }
    }

    private fun reject(message: String): ActionOutcome = ActionOutcome(message, 0, false, 0)

    private fun journal(state: GameState, entry: String) {
        state.journal.add(0, entry)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
