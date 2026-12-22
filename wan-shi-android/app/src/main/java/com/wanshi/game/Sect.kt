package com.wanshi.game

/**
 * P4.8 师承与宗门。
 *
 * 师承：可拜现有修士 NPC 为师（青衣修士、玄市执事），门槛含
 * 关系亲近/信任、玩家境界不高于师父、资质与师父意愿（怨恨
 * 过高拒绝），先校验后结算。师父传功加速修炼（每日一次）、
 * 布置师门任务、危难时庇护（降低警戒、助疗伤）；叛师后果
 * 严重（师父怨恨大涨、敬重崩塌、被逐出同门宗门、不得再拜
 * 同一人），师父怨恨过高亦会逐出师门。师徒关系走 P1.1
 * 统一模型（敬重/信任/怨恨）。
 *
 * 宗门：青云宗（正道，需炼气或招揽）与散修联盟（门槛低）
 * 二选一加入，贡献点经宗门任务与宗门活动（集市日/节日按
 * 世界时钟节令触发）积累，兑换丹药功法先校验贡献后扣除、
 * 资产守恒；入宗提升本宗势力态度、降低敌对宗门态度
 * （P3.6 factionStanding 衔接）。状态持久化，旧档无师无宗。
 * 引擎决定身份与后果，NPC API 人设框架包含师承宗门身份，
 * 模型不得改写。
 */
object Sect {
    data class MasterDef(val npcId: String, val realmIndex: Int, val sectId: String)
    data class SectDef(
        val id: String, val name: String, val rivalId: String,
        val minRealmIndex: Int, val minCultivation: Int, val note: String
    )

    val MASTERS = listOf(
        MasterDef("npc_cultivator", 2, "qingyun"),
        MasterDef("npc_fair_keeper", 3, "sanxiu")
    )
    val SECTS = listOf(
        SectDef("qingyun", "青云宗", "sanxiu", 1, 50,
            "正道大宗，规矩森严，丹药功法齐全"),
        SectDef("sanxiu", "散修联盟", "qingyun", 0, 10,
            "散修互助，来去自由，资源靠自己挣")
    )

    fun sectOf(state: GameState): SectDef? = SECTS.firstOrNull { it.id == state.sectId }
    fun masterOf(state: GameState): PersonState? =
        state.people.firstOrNull { it.id == state.masterId }

    fun identityText(state: GameState): String {
        val master = masterOf(state)?.let { "师承" + it.name } ?: "无师承"
        val sect = sectOf(state)?.let {
            it.name + "弟子（贡献" + state.sectContribution + "）"
        } ?: "无宗门"
        return master + " · " + sect
    }

    private fun faction(state: GameState, name: String, delta: Int) {
        state.factionStanding[name] =
            ((state.factionStanding[name] ?: 0) + delta).coerceIn(-50, 50)
    }

    // ---- 师承 ----

    fun isMentorCommand(input: String): Boolean =
        input.contains("拜师") || input.contains("传功") ||
            input.contains("师门任务") || input.contains("叛师") ||
            input.contains("求师父庇护")

    fun mentorCommand(state: GameState, input: String): ActionOutcome = when {
        input.contains("叛师") -> betray(state)
        input.contains("传功") -> lesson(state)
        input.contains("师门任务") -> masterTask(state)
        input.contains("求师父庇护") -> shelter(state)
        else -> apprentice(state, input)
    }

    fun apprenticeRejection(state: GameState, def: MasterDef): String? {
        val master = state.people.firstOrNull { it.id == def.npcId }
            ?: return "此人不在此地。"
        if (state.masterId.isNotBlank()) {
            return "你已有师承（" + (masterOf(state)?.name ?: "") +
                "），叛师另投是大忌，先想清楚。"
        }
        if (state.betrayedMasterId == def.npcId) {
            return master.name + "冷眼看你：「叛师之人，不再收。」"
        }
        if (Cultivation.realmIndex(state) > def.realmIndex) {
            return "你的境界已在" + master.name + "之上，他教不了你了。"
        }
        if (Cultivation.aptitudePercent(state) < 85) {
            return master.name + "摇头：「你资质驳杂，与我功法不合。」"
        }
        Relationships.ensure(state)
        val rel = Relationships.ofPerson(state, master)
        if (rel.resentment >= 30) {
            return master.name + "对你心怀怨恨，不肯收你为徒。"
        }
        if (rel.closeness < 30 && rel.trust < 20) {
            return master.name + "与你交情尚浅（需亲近30或信任20），" +
                "先多来往、帮忙，再谈拜师。"
        }
        return null
    }

    private fun apprentice(state: GameState, input: String): ActionOutcome {
        val def = MASTERS.firstOrNull { d ->
            state.people.firstOrNull { it.id == d.npcId }
                ?.let { input.contains(it.name) } == true
        } ?: return ActionOutcome(
            "可拜师之人：青衣修士（筑基，青云宗）、玄市执事（结丹，散修联盟）。" +
                "如「拜师青衣修士」。", 0, false
        )
        apprenticeRejection(state, def)?.let { return ActionOutcome(it, 0, false) }
        val master = state.people.first { it.id == def.npcId }
        state.masterId = def.npcId
        Relationships.changePerson(state, master, trustDelta = 10, respectDelta = 15)
        state.journal.add(0, "拜" + master.name + "为师，入其门下修行。")
        trimJournal(state)
        return ActionOutcome(
            "你行了拜师礼，" + master.name + "受了茶，正式收你为徒。" +
                "此后可「请师父传功」「做师门任务」，危难时「求师父庇护」。",
            60, true, -5
        )
    }

    /** 师父怨恨过高自动逐出；返回逐出文案或 null。 */
    private fun checkExpulsion(state: GameState): String? {
        val master = masterOf(state) ?: return null
        Relationships.ensure(state)
        if (Relationships.ofPerson(state, master).resentment >= 70) {
            state.masterId = ""
            state.journal.add(0, "被" + master.name + "逐出师门。")
            trimJournal(state)
            return master.name + "怒道：「你屡屡忤逆，从今日起逐出师门！」"
        }
        return null
    }

    private fun lesson(state: GameState): ActionOutcome {
        checkExpulsion(state)?.let { return ActionOutcome(it, 0, false) }
        val master = masterOf(state)
            ?: return ActionOutcome("你尚无师承，无人传功。先拜师。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.masterLessonDay == today) {
            return ActionOutcome("今日师父已传过功，贪多嚼不烂，明日再来。", 0, false)
        }
        state.masterLessonDay = today
        val base = 6 + Cultivation.realmIndex(state) * 4
        val gained = Cultivation.gain(state, base)
        Relationships.changePerson(state, master, closenessDelta = 1, respectDelta = 1)
        return ActionOutcome(
            master.name + "亲自指点吐纳关窍，修行积累+" + gained +
                "。（" + Cultivation.realmText(state) + "）",
            120, true, -10
        )
    }

    private fun masterTask(state: GameState): ActionOutcome {
        checkExpulsion(state)?.let { return ActionOutcome(it, 0, false) }
        val master = masterOf(state)
            ?: return ActionOutcome("你尚无师承。先拜师。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.masterTaskDay == today) {
            return ActionOutcome("今日师门任务已完成，明日再来领命。", 0, false)
        }
        if (state.stamina < 20) {
            return ActionOutcome("体力不足20，先休息再做师门任务。", 0, false)
        }
        state.masterTaskDay = today
        val gained = Cultivation.gain(state, 4)
        state.sectContribution += if (state.sectId.isNotBlank()) 3 else 0
        Relationships.changePerson(state, master, trustDelta = 2)
        return ActionOutcome(
            "你替" + master.name + "跑腿采办、整理药圃，事毕得指点，" +
                "修行积累+" + gained +
                if (state.sectId.isNotBlank()) "，宗门贡献+3。" else "。",
            180, true, -20
        )
    }

    private fun shelter(state: GameState): ActionOutcome {
        val master = masterOf(state)
            ?: return ActionOutcome("你尚无师承，无人庇护。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.masterShelterDay == today) {
            return ActionOutcome("师父今日已为你出过头，余事自己担着。", 0, false)
        }
        state.masterShelterDay = today
        val alertBefore = state.alertLevel
        state.alertLevel = (state.alertLevel - 30).coerceAtLeast(0)
        if (state.injuryLevel > 0) state.injuryLevel -= 1
        state.health = (state.health + 10).coerceAtMost(100)
        return ActionOutcome(
            master.name + "出面替你斡旋疗伤：警戒" + alertBefore + "→" +
                state.alertLevel + "，伤势好转一分。",
            60, true, -5
        )
    }

    private fun betray(state: GameState): ActionOutcome {
        val master = masterOf(state)
            ?: return ActionOutcome("你并无师承，何谈叛师。", 0, false)
        val def = MASTERS.firstOrNull { it.npcId == master.id }
        state.betrayedMasterId = master.id
        state.masterId = ""
        Relationships.changePerson(
            state, master, closenessDelta = -30, trustDelta = -40,
            respectDelta = -30, resentmentDelta = 40
        )
        var sectText = ""
        if (def != null && state.sectId == def.sectId) {
            val sectName = sectOf(state)?.name ?: ""
            state.sectId = ""
            state.sectContribution = 0
            faction(state, sectName, -30)
            sectText = "你亦被" + sectName + "除名，贡献清零。"
        }
        state.journal.add(0, "叛出" + master.name + "门下，江湖声名受损。")
        trimJournal(state)
        return ActionOutcome(
            "你与" + master.name + "决裂叛师。他怒极反笑：「从此恩断义绝。」" +
                sectText, 30, true, -5
        )
    }

    // ---- 宗门 ----

    fun isSectCommand(input: String): Boolean =
        SECTS.any { input.contains(it.name) } ||
            input.contains("宗门任务") || input.contains("宗门活动") ||
            input.contains("兑换") && EXCHANGE.keys.any { input.contains(it) } ||
            input.contains("退出宗门")

    fun sectCommand(state: GameState, input: String): ActionOutcome = when {
        input.contains("退出宗门") -> leaveSect(state)
        input.contains("宗门任务") -> sectTask(state)
        input.contains("宗门活动") -> sectActivity(state)
        input.contains("兑换") -> exchange(state, input)
        else -> joinSect(state, input)
    }

    fun joinRejection(state: GameState, def: SectDef): String? {
        if (state.sectId == def.id) return "你已是" + def.name + "弟子。"
        if (state.sectId.isNotBlank()) {
            return "你已在" + (sectOf(state)?.name ?: "他宗") +
                "，先退出宗门再谈改投（贡献将清零）。"
        }
        if (Cultivation.realmIndex(state) < def.minRealmIndex &&
            !(def.id == "qingyun" && state.sectInvitation)
        ) {
            return def.name + "只收" +
                Lifespan.REALMS[def.minRealmIndex].label +
                "以上修士，你境界未到。"
        }
        if (state.cultivation < def.minCultivation) {
            return def.name + "入门需修行积累" + def.minCultivation +
                "，现有" + state.cultivation + "。"
        }
        return null
    }

    private fun joinSect(state: GameState, input: String): ActionOutcome {
        val def = SECTS.firstOrNull { input.contains(it.name) }
            ?: return ActionOutcome("可加入：青云宗、散修联盟。", 0, false)
        joinRejection(state, def)?.let { return ActionOutcome(it, 0, false) }
        state.sectId = def.id
        state.sectContribution = 0
        faction(state, def.name, 20)
        val rival = SECTS.first { it.id == def.rivalId }
        faction(state, rival.name, -10)
        state.journal.add(0, "加入" + def.name + "，成为外门弟子。")
        trimJournal(state)
        return ActionOutcome(
            "你拜入" + def.name + "（" + def.note + "）。" +
                "可「做宗门任务」攒贡献、「兑换聚气散」等，" +
                "集市日与节日有「宗门活动」。" + rival.name + "对你多了几分戒心。",
            60, true, -5
        )
    }

    private fun leaveSect(state: GameState): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("你并无宗门。", 0, false)
        faction(state, sect.name, -15)
        state.sectId = ""
        state.sectContribution = 0
        state.journal.add(0, "退出" + sect.name + "，贡献清零。")
        trimJournal(state)
        return ActionOutcome("你退出" + sect.name + "，贡献清零，江湖路远。", 30, true)
    }

    private fun sectTask(state: GameState): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("你尚无宗门。先加入青云宗或散修联盟。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.sectTaskDay == today) {
            return ActionOutcome("今日宗门任务已完成，明日再来。", 0, false)
        }
        if (state.stamina < 25) {
            return ActionOutcome("体力不足25，先休息。", 0, false)
        }
        state.sectTaskDay = today
        val reward = 8 + Cultivation.realmIndex(state) * 2
        state.sectContribution += reward
        faction(state, sect.name, 1)
        return ActionOutcome(
            "你完成" + sect.name + "巡山/采办任务，贡献+" + reward +
                "（现有" + state.sectContribution + "）。",
            240, true, -25
        )
    }

    private fun sectActivity(state: GameState): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("你尚无宗门。先加入青云宗或散修联盟。", 0, false)
        val info = Seasons.of(state)
        if (!info.isMarketDay && info.festival == null) {
            return ActionOutcome(
                sect.name + "活动在集市日与节日举行，今日无活动。", 0, false
            )
        }
        val today = Relationships.absoluteDay(state)
        if (state.sectActivityDay == today) {
            return ActionOutcome("今日宗门活动你已参加过。", 0, false)
        }
        state.sectActivityDay = today
        state.sectContribution += 5
        val gained = Cultivation.gain(state, 3)
        return ActionOutcome(
            "你参加" + sect.name + (info.festival ?: "集市日") +
                "活动，听长老讲法，与同门切磋：贡献+5，修行积累+" + gained + "。",
            180, true, -15
        )
    }

    /** 贡献兑换表：物品 -> 贡献价。 */
    val EXCHANGE = linkedMapOf(
        "聚气散" to 10, "养气丹" to 18, "养元丹" to 35,
        "下品灵石" to 40, "淬体丹" to 25
    )

    private fun exchange(state: GameState, input: String): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("兑换需先加入宗门。", 0, false)
        val item = EXCHANGE.keys.firstOrNull { input.contains(it) }
            ?: return ActionOutcome(
                "可兑换：" + EXCHANGE.entries.joinToString("、") {
                    it.key + "(" + it.value + "贡献)"
                }, 0, false
            )
        val price = EXCHANGE.getValue(item)
        if (state.sectContribution < price) {
            return ActionOutcome(
                "兑换" + item + "需贡献" + price + "，现有" +
                    state.sectContribution + "，先做宗门任务。", 0, false
            )
        }
        state.sectContribution -= price
        // 1635 宗门贡献兑换物入库存整处:inventory经decodeIntMap
        // 解码未钳,满额再兑换旧回绕为负(贡献已扣、整堆变负)。
        // Long加后钳MAX,负脏钳0;贡献价/兑换表/文案口径不变。
        state.inventory[item] =
            ((state.inventory[item] ?: 0).coerceAtLeast(0).toLong() + 1)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return ActionOutcome(
            "你在" + sect.name + "以贡献" + price + "兑换" + item +
                "×1（剩余贡献" + state.sectContribution + "）。",
            30, true
        )
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
