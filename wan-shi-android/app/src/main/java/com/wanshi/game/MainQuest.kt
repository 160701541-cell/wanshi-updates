package com.wanshi.game

/**
 * First complete story arc: a missing herbalist, a burned talisman and a hidden deal.
 * Every chapter is advanced by player actions in the world; the quest never teleports
 * the character or silently grants clues.
 */
object MainQuestEngine {
    // 主线剧情物品饱和(1579):脏档剧情物品MAX再+1回绕为负,阶段已推进
    // 不可重领且货单残页负值过不了stage8凭据门主线永久卡死;饱和于MAX,
    // 正常值与负脏值逐值不变,不设库存上限钳(上限无锚)。
    private fun addQuestItem(state: GameState, item: String) {
        val owned = state.inventory[item] ?: 0
        state.inventory[item] =
            if (owned > Int.MAX_VALUE - 1) Int.MAX_VALUE else owned + 1
    }

    const val VOL1_FINAL_STAGE = 6
    const val FINAL_STAGE = 10

    fun title(stage: Int): String = when (stage) {
        0 -> "第一卷：溪山失踪案"
        1 -> "第一章：林婶的求助"
        2 -> "第二章：溪边遗物"
        3 -> "第三章：山径追踪"
        4 -> "第四章：坊市暗线"
        5 -> "第五章：古观抉择"
        6 -> "第二卷第一章：账册余波"
        7 -> "第二卷第二章：玄色印记再现"
        8 -> "第二卷第三章：临江府商行"
        9 -> "第二卷第四章：夜探货仓"
        else -> "第二卷完：货仓里的名字"
    }

    fun description(stage: Int): String = when (stage) {
        0, 1 -> "药农林婶的侄子林砚进山采药后失踪。她不相信这是寻常迷路，想请你帮忙查清。"
        2 -> "林婶说林砚最后一次传信提到溪边有陌生人清洗过一件东西。去溪边寻找遗留线索。"
        3 -> "溪边找到烧焦的符纸残片。沿着河滩留下的脚印进入山林，查明他们去了哪里。"
        4 -> "脚印通向一条废弃山道，线索指向青河县修仙坊市。玄市执事或许知道这批符纸的来历。"
        5 -> "执事承认有人收购带有特殊印记的药材。最后线索指向山中古观。你必须决定如何接近那里。"
        6 -> "林砚已经获救，但账册上的名字只写了一半。先回去向林婶复命，让她安心，也听听她还知道什么。"
        7 -> "林婶说，账册里那种玄色印记，近来在集市的药材包上也出现过。去集市找周掌柜打听，看看货是从哪里来的。"
        8 -> "货单残页指向临江府的一家商行。那里是玄色印记药材的源头，亲自去查一查商行的底细。"
        9 -> "商行管事推说货单是伪造的，但货仓夜里却有人进出。决定如何查清货仓里到底存着什么。"
        else -> "货仓里存着整箱带玄色印记的药材，账本上写着一个你意想不到的名字。第二卷结束，真正的幕后人浮出水面。"
    }

    fun objective(stage: Int): String = when (stage) {
        0, 1 -> "前往镇外田地，找林婶询问林砚失踪前的情况。"
        2 -> "前往溪边，检查岸边石缝与旧渡口。"
        3 -> "前往山林，追踪通往废弃山道的脚印。"
        4 -> "前往青河县修仙坊市，询问玄市执事。"
        5 -> "前往山中古观，选择一种方式查明真相。"
        6 -> "前往镇外田地，向林婶复命，告诉她林砚已经平安。"
        7 -> "前往集市，询问周掌柜玄色印记药材的来历（关系熟络些，他才肯说实话）。"
        8 -> "经青河县前往临江府，调查货单上的商行（带上玄市货单残页）。"
        9 -> "在临江府选择潜入货仓，或出示货单与商行交涉。"
        else -> "第二卷已完成。你可以继续自由生活、修行、经商或探索。"
    }

    fun perform(state: GameState, input: String, seed: Int): ActionOutcome? {
        val command = input.trim()
        if (state.mainQuestStage >= FINAL_STAGE) return null
        // P3.2: the attempt must match the current graph node, and the
        // node's world-state gates (location, clues, evidence, NPC
        // presence/trust) decide whether it may proceed. A keyword
        // alone never jumps a stage; blocked attempts record a named
        // non-terminal failure state instead of ending the quest.
        QuestGraph.ensure(state)
        val node = QuestGraph.node(maxOf(state.mainQuestStage, 1)) ?: return null
        if (!QuestGraph.matches(node, command)) return null
        val gate = QuestGraph.gateFailure(state, node)
        if (gate != null) {
            QuestGraph.failNode(state, gate)
            return gateOutcome(state, node, gate)
        }
        val outcome = performNode(state, command, seed, node)
        if (outcome != null && outcome.success) {
            QuestGraph.completeNode(state, node)
        }
        return outcome
    }

    /** Existing player-facing wording for each graph gate failure. */
    private fun gateOutcome(
        state: GameState, node: QuestNode, failure: String
    ): ActionOutcome {
        val npc = state.people.firstOrNull { it.id == node.requiredNpcId }
        val message = when {
            failure.startsWith("缺少线索") ->
                "你还缺少关键线索，贸然行动只会打草惊蛇。先把手头的线索查清。（" + failure + "）"
            failure.contains("缺少") && node.stage == 8 ->
                "商行管事上下打量你：「没凭没据，凭什么查我们商行？」你需要那张玄市货单残页作凭据。"
            failure.contains("信任") ->
                "周掌柜瞥了你一眼，含糊道：「什么印记不印记的，我这小摊子哪懂这些。」他还不够信任你——多和他聊聊、熟络些再来问。"
            failure.contains("不在") && node.stage == 1 ->
                "林婶现在不在药圃，听说她去了" + (npc?.location ?: "不知去向") + "。你可以稍后再来。"
            failure.contains("不在") && node.stage == 4 ->
                "玄市执事此刻不在柜台，当前去向：" + (npc?.location ?: "不知去向") + "。你需要等他回来。"
            failure.contains("不在") && node.stage == 6 ->
                "林婶现在不在药圃，听说她去了" + (npc?.location ?: "不知去向") + "。你可以稍后再来。"
            failure.contains("不在") ->
                "周掌柜现在不在集市，当前去向：" + (npc?.location ?: "不知去向") + "。"
            else -> when (node.stage) {
                1 -> "林婶白日在镇外田地照料药圃。先去镇外田地再找她。"
                2 -> "线索指向溪边旧渡口。你需要亲自去那里查看。"
                3 -> "脚印已经进入山林。先前往山林再追踪。"
                4 -> "清单上的交货地点是青河县玄市。先前往修仙坊市。"
                5 -> "古观位于山林深处。先前往山中古观，再决定如何行动。"
                6 -> "林婶还在镇外田地等消息。先去镇外田地向她复命。"
                7 -> "带印记的药材包出现在集市。先去集市找周掌柜打听。"
                8 -> "商行在临江府。经青河县前往临江府再调查。"
                else -> "货仓在临江府商行后院。先前往临江府。"
            }
        }
        // Refused-by-trust / missing-proof attempts still take a little
        // time, as before; wrong-place attempts cost nothing.
        val minutes = if (failure.contains("信任") ||
            (failure.contains("缺少") && node.stage == 8)
        ) 10 else 0
        return ActionOutcome(message, minutes, false)
    }

    private fun performNode(
        state: GameState, command: String, seed: Int, node: QuestNode
    ): ActionOutcome? {
        return when (state.mainQuestStage) {
            0, 1 -> if (QuestGraph.matches(node, command)) {
                if (state.location != "镇外田地") ActionOutcome("林婶白日在镇外田地照料药圃。先去镇外田地再找她。", 0, false)
                else if (state.people.firstOrNull { it.id == "npc_herbalist" }?.location != state.location) {
                    val currentPlace = state.people.firstOrNull { it.id == "npc_herbalist" }?.location ?: "不知去向"
                    ActionOutcome("林婶现在不在药圃，听说她去了" + currentPlace + "。你可以稍后再来。", 0, false)
                } else {
                    state.mainQuestStage = 2
                    state.journal.add(0, "主线·林婶托你寻找失踪的侄子林砚。她交代：林砚最后一次传信提到溪边陌生人。")
                    ActionOutcome("林婶攥着一截断裂的药篓绳，告诉你林砚三日前进山未归。她拿出一张简陋路线图：林砚最后曾在溪边停留。她恳求你查明去向。", 25, true, -2)
                }
            } else null
            2 -> if (QuestGraph.matches(node, command)) {
                if (state.location != "溪边") ActionOutcome("线索指向溪边旧渡口。你需要亲自去那里查看。", 0, false)
                else {
                    state.mainQuestStage = 3
                    addQuestItem(state, "烧焦符纸残片")
                    state.journal.add(0, "主线·你在溪边石缝中找到烧焦符纸残片，上面有半枚玄色印记。")
                    ActionOutcome("你在旧渡口石缝里找到烧焦的符纸残片。纸边有一道不属于凡俗符箓的玄色印记，附近还留着几枚新鲜脚印，朝山林延伸。获得：烧焦符纸残片×1。", 45, true, -5)
                }
            } else null
            3 -> if (QuestGraph.matches(node, command)) {
                if (state.location != "山林") ActionOutcome("脚印已经进入山林。先前往山林再追踪。", 0, false)
                else {
                    state.mainQuestStage = 4
                    addQuestItem(state, "带印记的药材清单")
                    state.journal.add(0, "主线·你沿脚印找到一处临时藏身点，拾获带有玄色印记的药材清单。")
                    ActionOutcome("你沿脚印穿过林间旧道，在一处废弃猎棚里发现药材清单。清单上的几味药都被标了玄色印记，末尾写着交货地点：青河县玄市。获得：带印记的药材清单×1。", 75, true, -12)
                }
            } else null
            4 -> if (QuestGraph.matches(node, command)) {
                if (state.location != "修仙坊市") ActionOutcome("清单上的交货地点是青河县玄市。先前往修仙坊市。", 0, false)
                else if (state.people.firstOrNull { it.id == "npc_fair_keeper" }?.location != state.location) {
                    val currentPlace = state.people.firstOrNull { it.id == "npc_fair_keeper" }?.location ?: "不知去向"
                    ActionOutcome("玄市执事此刻不在柜台，当前去向：" + currentPlace + "。你需要等他回来。", 0, false)
                } else {
                    state.mainQuestStage = 5
                    state.journal.add(0, "主线·玄市执事辨认出清单印记，供出山中古观的交货地点。")
                    ActionOutcome("玄市执事看过清单后脸色微变。他承认有人借古观收购带印记的药材，但不肯透露雇主，只告诉你交货地点在山中古观。他提醒你：古观里不止凡人。", 30, true, -2)
                }
            } else null
            5 -> {
                val approach = when {
                    command.contains("潜入古观") -> "潜入"
                    command.contains("敲门求见") || command.contains("交涉古观") -> "交涉"
                    command.contains("强闯古观") -> "强闯"
                    else -> null
                }
                if (approach == null) null
                else if (state.location != "山中古观") ActionOutcome("古观位于山林深处。先前往山中古观，再决定如何行动。", 0, false)
                else if (approach == "潜入" &&
                    Stealth.rejection(state, Stealth.routeOf(command)) != null
                ) {
                    ActionOutcome(Stealth.rejection(state, Stealth.routeOf(command))!!, 0, false)
                } else {
                    // P3.4: infiltration is judged by stealth rules
                    // (time/route/cover/alert), not by the keyword.
                    val stealth = if (approach == "潜入")
                        Stealth.attempt(state, command, "古观") else null
                    if (stealth != null && stealth.result == Stealth.Result.CAUGHT) {
                        return ActionOutcome(
                            stealth.message, stealth.minutes, false, stealth.staminaDelta
                        )
                    }
                    val outcome = when (approach) {
                        "潜入" -> {
                            addQuestItem(state, "古观账册")
                            stealth!!.message + "你在偏殿找到账册，记载有人以灵石收购凡人药农采得的稀有药材。你还发现林砚被关在柴房，成功将他救出。" +
                                if (stealth.result == Stealth.Result.CLEAN)
                                    "无人察觉，你还顺手记下了账册边角的收货暗号。" else ""
                        }
                        "交涉" -> {
                            // 主线封口银饱和(1607):脏档银两MAX再收20回绕为负,
                            // 二十两封口费文本与银两矛盾且阶段已推进不可重领;
                            // 饱和于MAX,正常值与负脏值逐值不变,不设上限钳(无锚)。
                            state.silver =
                                if (state.silver > Int.MAX_VALUE - 20) Int.MAX_VALUE else state.silver + 20
                            "你没有贸然动手，而是以药材清单和符纸残片当面质问守观人。对方担心事情闹大，交出账册并放走林砚，还给了你二十两封口费。"
                        }
                        else -> {
                            state.health = (state.health - 12).coerceAtLeast(0)
                            addQuestItem(state, "古观账册")
                            "你强行闯入古观，与守观人发生冲突。你受了些伤，但夺得账册并找到被关押的林砚。"
                        }
                    }
                    state.mainQuestChoice = approach
                    state.mainQuestStage = VOL1_FINAL_STAGE
                    state.journal.add(0, "主线·古观真相：$approach。林砚获救，账册揭开了灵材收购的黑市交易。")
                    state.journal.add(0, "《溪山失踪案》第一卷完成。")
                    ActionOutcome(outcome + " 林砚已获救。你查明这是一场借凡人采药之名进行的灵材黑市交易。第一卷主线完成。", stealth?.minutes ?: if (approach == "强闯") 60 else 90, true, stealth?.staminaDelta ?: if (approach == "强闯") -18 else -8)
                }
            }
            6 -> if (QuestGraph.matches(node, command)) {
                val herbalist = state.people.firstOrNull { it.id == "npc_herbalist" }
                if (state.location != "镇外田地") ActionOutcome("林婶还在镇外田地等消息。先去镇外田地向她复命。", 0, false)
                else if (herbalist?.location != state.location) {
                    ActionOutcome("林婶现在不在药圃，听说她去了" + (herbalist?.location ?: "不知去向") + "。你可以稍后再来。", 0, false)
                } else {
                    state.mainQuestStage = 7
                    // 主线谢礼银饱和(1611):脏档银两MAX再收十五两谢礼回绕为负,
                    // 十五两谢礼日志与银两矛盾且阶段已推进至7不可重领;
                    // 饱和于MAX,正常值与负脏值逐值不变,不设上限钳(无锚)。
                    state.silver =
                        if (state.silver > Int.MAX_VALUE - 15) Int.MAX_VALUE else state.silver + 15
                    Relationships.changePerson(state, herbalist, closenessDelta = 5, trustDelta = 3, respectDelta = 2)
                    NpcMemories.remember(herbalist, "拜托你帮忙寻找林砚，已经平安归来", state.dateText(), state.location)
                    state.journal.add(0, "主线·你向林婶复命：林砚平安。林婶塞给你十五两谢礼，又说集市药材包上也见过玄色印记。")
                    val approachText = when (state.mainQuestChoice) {
                        "潜入" -> "你把潜入古观救人的经过慢慢讲给她听"
                        "强闯" -> "她看着你身上的伤，连声道谢又心疼"
                        else -> "你把与守观人交涉的经过告诉了她"
                    }
                    ActionOutcome(approachText + "。林婶拉着你的手掉眼泪，硬塞给你十五两银子。她压低声音说：前几日集市上有人卖带玄色印记的药材包，和符纸上的一模一样。", 30, true, -2)
                }
            } else null
            7 -> if (QuestGraph.matches(node, command)) {
                val vendor = state.people.firstOrNull { it.id == "npc_vendor" }
                if (state.location != "集市") ActionOutcome("带印记的药材包出现在集市。先去集市找周掌柜打听。", 0, false)
                else if (vendor?.location != state.location) {
                    ActionOutcome("周掌柜现在不在集市，当前去向：" + (vendor?.location ?: "不知去向") + "。", 0, false)
                } else if (vendor.affinity < 5 && vendor.memories.size < 2) {
                    ActionOutcome("周掌柜瞥了你一眼，含糊道：「什么印记不印记的，我这小摊子哪懂这些。」他还不够信任你——多和他聊聊、熟络些再来问。", 10, false)
                } else {
                    state.mainQuestStage = 8
                    addQuestItem(state, "玄市货单残页")
                    NpcMemories.remember(vendor, "玄色印记药材的来历", state.dateText(), state.location)
                    state.journal.add(0, "主线·周掌柜供出带玄色印记的药材来自临江府商行，并交给你一张玄市货单残页。")
                    ActionOutcome("周掌柜把你拉到摊后，低声说那批药材是临江府一家商行托人寄卖的，货单上就有玄色印记。他塞给你一张货单残页：「柳溪镇只是个过路站，源头在临江府。你若要追，先把自己练扎实。」获得：玄市货单残页×1。", 30, true, -2)
                }
            } else null
            8 -> if (QuestGraph.matches(node, command)) {
                if (state.location != "临江府") ActionOutcome("商行在临江府。经青河县前往临江府再调查。", 0, false)
                else if ((state.inventory["玄市货单残页"] ?: 0) < 1) {
                    ActionOutcome("商行管事上下打量你：「没凭没据，凭什么查我们商行？」你需要那张玄市货单残页作凭据。", 10, false)
                } else {
                    state.mainQuestStage = 9
                    state.journal.add(0, "主线·临江府商行管事否认货单，但货仓夜里有人进出，明显有鬼。")
                    ActionOutcome("你出示货单残页，管事脸色一变，随即推说货单是伪造的，把你请出了门。可你留意到，商行后院的货仓白天上锁，墙根却有新鲜的车辙印。", 45, true, -4)
                }
            } else null
            9 -> {
                val approach = when {
                    command.contains("潜入货仓") || command.contains("夜探货仓") -> "潜入货仓"
                    command.contains("出示货单") || command.contains("与商行交涉") -> "出示货单交涉"
                    else -> null
                }
                if (approach == null) null
                else if (state.location != "临江府") ActionOutcome("货仓在临江府商行后院。先前往临江府。", 0, false)
                else if (approach == "潜入货仓" &&
                    Stealth.rejection(state, Stealth.routeOf(command)) != null
                ) {
                    // Lockdown refuses stealth only; negotiation below
                    // stays open so the main quest is never blocked.
                    ActionOutcome(Stealth.rejection(state, Stealth.routeOf(command))!!, 0, false)
                } else {
                    val stealth = if (approach == "潜入货仓")
                        Stealth.attempt(state, command, "货仓") else null
                    if (stealth != null && stealth.result == Stealth.Result.CAUGHT) {
                        return ActionOutcome(
                            stealth.message, stealth.minutes, false, stealth.staminaDelta
                        )
                    }
                    val outcome = if (approach == "潜入货仓") {
                        addQuestItem(state, "商行账本")
                        if (stealth!!.result == Stealth.Result.CLEAN &&
                            state.questClues.none { it.id == "inv_warehouse_names" }
                        ) {
                            state.questClues.add(
                                QuestClue(
                                    "inv_warehouse_names", "货仓收货名单",
                                    "夜探货仓亲见", Relationships.absoluteDay(state),
                                    "临江府", 90, true
                                )
                            )
                        }
                        stealth.message + "整箱带玄色印记的药材码得整整齐齐。你抄下账本最后一页，上面写着收货人的名字——一个你绝想不到的人。" +
                            if (stealth.result == Stealth.Result.CLEAN)
                                "无人察觉，你还记下了整份收货名单（记录线索：「货仓收货名单」）。" else ""
                    } else {
                        // 主线商行封口银饱和(1615):脏档银两MAX再收三十两封口费回绕为负,
                        // 三十两封口费文本与银两矛盾且阶段已推进至FINAL_STAGE不可重领;
                        // 饱和于MAX,正常值与负脏值逐值不变,不设上限钳(无锚)。
                        state.silver =
                            if (state.silver > Int.MAX_VALUE - 30) Int.MAX_VALUE else state.silver + 30
                        addQuestItem(state, "商行账本")
                        "你带着货单残页找上商行东家，点明要报官。东家权衡再三，交出账本并给了你三十两封口费，只求不牵连商行。"
                    }
                    state.mainQuestChoice = approach
                    state.mainQuestStage = FINAL_STAGE
                    state.journal.add(0, "主线·货仓真相：$approach。账本揭开了玄色印记药材的收货人。")
                    state.journal.add(0, "《玄色印记》第二卷完成。")
                    ActionOutcome(outcome + " 第二卷主线完成。", stealth?.minutes ?: 90, true, stealth?.staminaDelta ?: -10)
                }
            }
            else -> null
        }
    }
}
