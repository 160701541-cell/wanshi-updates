package com.wanshi.game

/**
 * P4.12 灵根检测与功法实体。
 *
 * 按设定原文（xinyanshuo docs/CULTIVATION_GAMEPLAY_SYSTEM_V1.md
 * §1/§3、GAME_ENGINEERING_MASTER.md §5）：灵根需在合适地点检测，
 * 检测前不展示品阶（开局面板不泄露）；功法定义含流派、属性、
 * 适用境界、前置功法、传承来源，五行相生相克影响修炼效率，
 * 功法可交易、师承传授、宗门兑换。设定稿未给具体功法名表，
 * 首批功法按其字段框架落地（五行各入门/进阶两阶 + 通用 +
 * 变异），命名为引擎首批，后续按用户补充设定增补不改名。
 *
 * 资产守恒：检测费、购功法银钱、宗门兑换贡献先校验后扣除，
 * 拒绝不扣资源；师父传授需有师承且每日一次。检测结果写入
 * 纪事，高品灵根触发宗门招揽（sectInvitation）与 NPC 敬重。
 * 引擎决定灵根与相性事实，模型（P5.3）只在框架内表达，
 * 检测前人设框架亦不泄露品阶。
 */
object Techniques {
    data class TechniqueDef(
        val id: String, val name: String, val school: String,
        val element: String, val minRealmIndex: Int,
        val prerequisiteId: String, val bonusPercent: Int,
        val silverPrice: Int, val contributionPrice: Int,
        val note: String
    )

    /** 首批功法：五行入门/进阶、通用、变异（设定 §3 字段框架）。 */
    val TECHNIQUES = listOf(
        TechniqueDef("yin_qi", "引气诀", "通用", "", 0, "", 5, 30, 20,
            "散修入门吐纳，无属性，人人可修"),
        TechniqueDef("gui_yuan", "归元诀", "通用", "", 1, "yin_qi", 10, 120, 60,
            "调和经脉，筑基前稳固根基"),
        TechniqueDef("geng_jin", "庚金诀", "金行", "金", 0, "", 12, 80, 40,
            "金气锐利，利剑修与炼器"),
        TechniqueDef("jin_feng", "金锋剑诀", "金行", "金", 2, "geng_jin", 20, 400, 150,
            "剑气凝锋，筑基方可驾驭"),
        TechniqueDef("qing_mu", "青木诀", "木行", "木", 0, "", 12, 80, 40,
            "生机绵长，利灵植与疗伤"),
        TechniqueDef("wan_mu", "万木回春诀", "木行", "木", 2, "qing_mu", 20, 400, 150,
            "借草木生机滋养经脉"),
        TechniqueDef("xuan_shui", "玄水诀", "水行", "水", 0, "", 12, 80, 40,
            "柔中带韧，利丹道调和"),
        TechniqueDef("cang_lang", "沧浪诀", "水行", "水", 2, "xuan_shui", 20, 400, 150,
            "浪叠浪，修为积蓄后劲绵长"),
        TechniqueDef("li_huo", "离火诀", "火行", "火", 0, "", 12, 80, 40,
            "火气精纯，利炼丹炼器"),
        TechniqueDef("yan_yang", "炎阳诀", "火行", "火", 2, "li_huo", 20, 400, 150,
            "炎阳入体，霸道而伤经脉"),
        TechniqueDef("hou_tu", "厚土诀", "土行", "土", 0, "", 12, 80, 40,
            "根基沉稳，利阵法与守御"),
        TechniqueDef("zhen_yue", "镇岳诀", "土行", "土", 2, "hou_tu", 20, 400, 150,
            "如山岳镇压，突破时心境更稳"),
        TechniqueDef("feng_lei", "风雷诀", "变异", "风", 1, "yin_qi", 22, 600, 220,
            "风雷变异灵根专属，常人难入门"),
        TechniqueDef("xuan_bing", "玄冰诀", "变异", "冰", 1, "yin_qi", 22, 600, 220,
            "冰灵根专属，寒气伤人亦伤己")
    )

    fun defOf(id: String): TechniqueDef? = TECHNIQUES.firstOrNull { it.id == id }

    fun owned(state: GameState): List<TechniqueDef> =
        state.techniques.mapNotNull { defOf(it) }

    fun active(state: GameState): TechniqueDef? = defOf(state.activeTechnique)

    // 五行相生：木生火、火生土、土生金、金生水、水生木。
    private val GENERATES = mapOf(
        "木" to "火", "火" to "土", "土" to "金", "金" to "水", "水" to "木"
    )
    // 五行相克：木克土、土克水、水克火、火克金、金克木。
    private val OVERCOMES = mapOf(
        "木" to "土", "土" to "水", "水" to "火", "火" to "金", "金" to "木"
    )

    /**
     * 相性修正（百分点）：同属性全额加成；功法属性为灵根所生
     * （灵根生功法）得七成；功法生灵根得五成；相克为负；
     * 通用功法全额小加成；变异功法非对应变异灵根大打折扣。
     */
    fun affinityPercent(state: GameState, def: TechniqueDef): Int {
        if (def.element.isEmpty()) return def.bonusPercent
        val root = Cultivation.spiritRoot(state).element
        return when {
            def.element == root -> def.bonusPercent
            GENERATES[root] == def.element -> def.bonusPercent * 7 / 10
            GENERATES[def.element] == root -> def.bonusPercent / 2
            OVERCOMES[def.element] == root || OVERCOMES[root] == def.element ->
                -def.bonusPercent / 2
            else -> -def.bonusPercent * 3 / 4
        }
    }

    /** 当前主修功法对修炼效率的修正（百分点），无主修为 0。 */
    fun activeBonusPercent(state: GameState): Int =
        active(state)?.let { affinityPercent(state, it) } ?: 0

    fun summary(state: GameState): String {
        val rootText = if (state.rootTested) Cultivation.spiritRootText(state)
            else "灵根未检测（去修仙坊市检测台，或入宗门后检测）"
        val ownedText = owned(state).joinToString("、") { it.name }
            .ifEmpty { "尚未习得功法" }
        val activeText = active(state)?.let {
            "主修" + it.name + "（相性" +
                (if (affinityPercent(state, it) >= 0) "+" else "") +
                affinityPercent(state, it) + "%）"
        } ?: "未定主修功法"
        return rootText + " · 功法：" + ownedText + " · " + activeText
    }

    // ---- 灵根检测 ----

    const val TEST_FEE = 20

    fun isTestCommand(input: String): Boolean =
        input.contains("检测灵根") || input.contains("测灵根") ||
            input.contains("灵根检测")

    /**
     * 检测地点与费用：修仙坊市检测台收费 20 两；已入宗门者
     * 在坊市或静室由宗门免费检测。先校验后扣费。
     */
    fun testRejection(state: GameState): String? {
        if (state.rootTested) {
            return "你的灵根已经检测过了：" + Cultivation.spiritRootText(state) +
                "，不必再测。"
        }
        val inSect = state.sectId.isNotBlank()
        val placeOk = state.location == "修仙坊市" ||
            (inSect && state.location == "静室")
        if (!placeOk) {
            return "此地没有检测灵根的法器。去修仙坊市检测台（" + TEST_FEE +
                "两），或加入宗门后在静室免费检测。"
        }
        if (!inSect && state.silver < TEST_FEE) {
            return "检测台收费" + TEST_FEE + "两，你只有" + state.silver +
                "两。先攒钱，或加入宗门免费检测。"
        }
        return null
    }

    fun testRoot(state: GameState): ActionOutcome {
        testRejection(state)?.let { return ActionOutcome(it, 0, false) }
        val inSect = state.sectId.isNotBlank()
        val fee = if (inSect) 0 else TEST_FEE
        state.silver -= fee
        state.rootTested = true
        state.rootTestDay = Relationships.absoluteDay(state)
        val root = Cultivation.spiritRoot(state)
        val feeText = if (fee > 0) "（检测费" + fee + "两）" else "（宗门免费检测）"
        var text = "检测法器光华流转" + feeText + "——" +
            Cultivation.spiritRootText(state) + "。"
        text += when {
            root.gradeIndex >= 7 -> {
                state.sectInvitation = true
                Relationships.ensure(state)
                state.people.forEach { person ->
                    Relationships.changePerson(state, person, respectDelta = 8)
                }
                "此等资质百年难遇，消息传开，已有宗门遣人打听你的来历。"
            }
            root.gradeIndex >= 6 -> {
                state.sectInvitation = true
                "地灵根已属上乘，宗门招揽之意渐起，可考虑拜师入宗。"
            }
            root.gradeIndex >= 4 -> "资质中上，勤修不辍，前路可期。"
            root.gradeIndex >= 2 -> "资质平平，修仙之路要靠资源与毅力补拙。"
            else -> "灵根驳杂，灵修艰难；或可走体修、武道、工匠、商贾、文道之路，仍能影响修真世界。"
        }
        state.journal.add(0, "检测灵根：" + Cultivation.spiritRootText(state) +
            "（" + state.age + "岁）。")
        trimJournal(state)
        return ActionOutcome(text, 60, true, -5)
    }

    // ---- 功法获取与主修 ----

    fun isTechniqueCommand(input: String): Boolean =
        input.contains("功法") || TECHNIQUES.any { input.contains(it.name) }

    private fun learnRejection(state: GameState, def: TechniqueDef): String? {
        if (def.id in state.techniques) return "你已经习得" + def.name + "了。"
        if (Cultivation.realmIndex(state) < def.minRealmIndex) {
            return def.name + "需" +
                Lifespan.REALMS[def.minRealmIndex].label +
                "境界方可修习，你如今是" + Cultivation.realm(state).label + "。"
        }
        if (def.prerequisiteId.isNotBlank() &&
            def.prerequisiteId !in state.techniques) {
            return "修习" + def.name + "须先习得前置功法" +
                (defOf(def.prerequisiteId)?.name ?: def.prerequisiteId) + "。"
        }
        return null
    }

    private fun learn(state: GameState, def: TechniqueDef, source: String): String {
        state.techniques.add(def.id)
        if (state.activeTechnique.isBlank()) state.activeTechnique = def.id
        state.journal.add(0, source + "习得功法" + def.name + "。")
        trimJournal(state)
        return source + "习得" + def.name + "（" + def.school + "，" + def.note +
            "）。与你灵根相性" +
            (if (affinityPercent(state, def) >= 0) "+" else "") +
            affinityPercent(state, def) + "%" +
            if (state.activeTechnique == def.id) "，已定为主修。" else "。"
    }

    /**
     * 功法命令：购买（坊市，银钱）、兑换（宗门，贡献）、
     * 请师父传授（师承，每日一次）、主修切换、查看功法表。
     */
    fun techniqueCommand(state: GameState, input: String): ActionOutcome {
        val def = TECHNIQUES.firstOrNull { input.contains(it.name) }
        if (def == null) {
            return ActionOutcome(
                summary(state) + "\n可习功法：" + TECHNIQUES.joinToString("、") {
                    it.name + "(" + it.school + "," + it.silverPrice + "两/" +
                        it.contributionPrice + "贡献)"
                } + "\n用法：「购买引气诀」（修仙坊市）、「兑换引气诀」（宗门贡献）、" +
                    "「请师父传授引气诀」、「主修引气诀」。",
                0, true
            )
        }
        if (input.contains("主修") || input.contains("改修")) {
            if (def.id !in state.techniques) {
                return ActionOutcome("你尚未习得" + def.name + "，不能定为主修。", 0, false)
            }
            state.activeTechnique = def.id
            return ActionOutcome(
                "主修功法改为" + def.name + "，与灵根相性" +
                    (if (affinityPercent(state, def) >= 0) "+" else "") +
                    affinityPercent(state, def) + "%。",
                30, true, -3
            )
        }
        learnRejection(state, def)?.let { return ActionOutcome(it, 0, false) }
        return when {
            input.contains("传授") -> {
                val master = Sect.masterOf(state)
                    ?: return ActionOutcome("你没有师承，无人传授功法。先拜师，或去坊市购买、宗门兑换。", 0, false)
                val today = Relationships.absoluteDay(state)
                if (state.techniqueLessonDay == today) {
                    return ActionOutcome("师父今日已传授过功法，明日再来请教。", 0, false)
                }
                val masterDef = Sect.MASTERS.firstOrNull { it.npcId == master.id }
                if (masterDef != null && def.minRealmIndex > masterDef.realmIndex) {
                    return ActionOutcome(
                        master.name + "摇头：" + def.name + "超出为师所学，传不得你。",
                        0, false
                    )
                }
                state.techniqueLessonDay = today
                ActionOutcome(learn(state, def, master.name + "亲自传授，"), 180, true, -15)
            }
            input.contains("兑换") -> {
                val sect = Sect.sectOf(state)
                    ?: return ActionOutcome("兑换功法需先加入宗门。", 0, false)
                if (state.sectContribution < def.contributionPrice) {
                    return ActionOutcome(
                        "兑换" + def.name + "需贡献" + def.contributionPrice +
                            "，现有" + state.sectContribution + "，先做宗门任务。",
                        0, false
                    )
                }
                state.sectContribution -= def.contributionPrice
                ActionOutcome(
                    learn(state, def, "你在" + sect.name + "以贡献" +
                        def.contributionPrice + "兑换功法玉简，"),
                    60, true, -5
                )
            }
            else -> {
                if (state.location != "修仙坊市") {
                    return ActionOutcome(
                        "功法秘籍只在修仙坊市有售（或宗门兑换、师父传授）。",
                        0, false
                    )
                }
                if (state.silver < def.silverPrice) {
                    return ActionOutcome(
                        def.name + "售价" + def.silverPrice + "两，你只有" +
                            state.silver + "两。",
                        0, false
                    )
                }
                state.silver -= def.silverPrice
                ActionOutcome(
                    learn(state, def, "你在修仙坊市以" + def.silverPrice +
                        "两购得功法秘籍，"),
                    60, true, -5
                )
            }
        }
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
