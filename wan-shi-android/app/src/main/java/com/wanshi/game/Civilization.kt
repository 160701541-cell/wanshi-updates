package com.wanshi.game

import kotlin.random.Random

/**
 * P4.33 文明系统：修仙版权力 + 科技/修仙研究双线（自我迭代）。
 *
 * 修仙权力：弟子→执事→长老→太上长老→掌门→仙盟盟主，
 * 靠境界+宗门贡献晋升；掌门可颁布仙律（禁杀令/开山收徒/
 * 闭关令/护山大阵/坊市税/斩妖令），影响宗门与江湖格局；
 * 仙盟盟主号令群宗，仙律及于天下修士。
 * 自创势力者（playerFactionId）同享掌门权柄。
 *
 * 研究双线：
 * - 世俗科技树：农具/水利/冶铁/火药/印刷/航海/医学/天文，
 *   国家/势力/个人投入银钱与时日推进，改变生产力（税收/粮产）、
 *   战争形态（火药军团）、文化传播（印刷）；
 * - 修仙研究：功法研发/丹方改良/阵法革新/炼器精进/灵植培育，
 *   投入灵石与修为感悟，产出真实增益（修炼速度/炼丹成功/
 *   护山阵威力）。
 * 研究有等级（0~5）、前置、进度与突破事件，不是点一下满级；
 * 时代由科技总等级决定（农耕→铁器→火器→航海），天下共享
 * 时代红利但领先者先得。
 */
object Civilization {

    val SECT_RANKS = listOf(
        "弟子", "执事", "长老", "太上长老", "掌门", "仙盟盟主"
    )

    fun sectRankLabel(state: GameState): String =
        if (state.sectId.isBlank() && state.fiveSectId.isBlank() &&
            state.playerFactionId.isBlank()) "散修"
        else SECT_RANKS[state.sectRank.coerceIn(0, 5)]

    fun isSectLeader(state: GameState): Boolean =
        state.sectRank >= 4 || state.playerFactionId.isNotBlank()

    fun isCivilizationCommand(input: String): Boolean =
        listOf(
            "宗门晋升", "竞选掌门", "掌门", "太上长老", "仙盟", "盟主",
            "颁布仙律", "仙律", "研究", "科技", "研发", "时代"
        ).any { input.contains(it) }

    fun command(state: GameState, input: String, seed: Int): ActionOutcome {
        val rng = Random(seed * 37L + 13)
        return when {
            input.contains("颁布仙律") || input.contains("仙律") ->
                immortalLaw(state, input)
            input.contains("研究") || input.contains("科技") ||
                input.contains("研发") || input.contains("时代") ->
                research(state, input, rng)
            else -> sectPromotion(state, rng)
        }
    }

    // ---- 修仙权力 ----

    private fun sectPromotion(state: GameState, rng: Random): ActionOutcome {
        if (state.sectId.isBlank() && state.fiveSectId.isBlank() &&
            state.playerFactionId.isBlank())
            return ActionOutcome(
                "散修无门无派，先拜入宗门（或自创势力），再谈掌门之位。",
                0, false)
        if (state.playerFactionId.isNotBlank() && state.sectRank < 4) {
            state.sectRank = 4
            return ActionOutcome(
                "你自创势力，自是掌门。颁布仙律、研发功法，皆由你定。",
                120, true)
        }
        val realm = Cultivation.realmIndex(state)
        val contrib = state.sectContribution + state.fiveSectContribution
        val need = when (state.sectRank) {
            0 -> "执事：炼气（境界≥1）+贡献≥50"
            1 -> "长老：筑基（境界≥2）+贡献≥200"
            2 -> "太上长老：结丹（境界≥3）+贡献≥500"
            3 -> "掌门：元婴（境界≥4）+贡献≥1000，或老掌门坐化时竞选"
            4 -> "仙盟盟主：化神（境界≥5）+天下名声≥85，群宗推举"
            else -> "已是仙盟盟主，号令群宗"
        }
        val can = when (state.sectRank) {
            0 -> realm >= 1 && contrib >= 50
            1 -> realm >= 2 && contrib >= 200
            2 -> realm >= 3 && contrib >= 500
            3 -> realm >= 4 && contrib >= 1000
            4 -> realm >= 5 && state.reputation >= 85
            else -> false
        }
        if (!can) return ActionOutcome(
            "宗门位阶：" + sectRankLabel(state) + "。下一阶——" + need +
                "（当前境界" + realm + "、贡献" + contrib + "）。", 0, false)
        state.sectRank += 1
        state.reputation = (state.reputation + 8).coerceAtMost(100)
        return ActionOutcome(
            "宗门大典，你晋升" + sectRankLabel(state) + "！" +
                if (state.sectRank >= 4)
                    "一门之主，颁布仙律、研发功法、号令弟子，皆在你一念之间。"
                else "地位日隆，离掌门之位又近一步。", 240, true)
    }

    data class ImmortalLaw(
        val id: String, val name: String, val desc: String,
        val reputation: Int, val security: Int, val karma: Int
    )

    val IMMORTAL_LAWS = listOf(
        ImmortalLaw("no_kill", "禁杀令", "门下不得滥杀凡人，违者废修为", 6, 4, 5),
        ImmortalLaw("open_gate", "开山收徒", "广开山门，有灵根者皆可入门", 4, 0, 2),
        ImmortalLaw("closed_gate", "闭山令", "封山闭关，不问世事", -2, 2, 0),
        ImmortalLaw("guard_array", "护山大阵", "倾力维护护山阵法，外敌难侵", 0, 8, 0),
        ImmortalLaw("market_tax", "坊市税", "坊市交易抽税充宗门库", -3, 0, -2),
        ImmortalLaw("demon_hunt", "斩妖令", "号令门下斩妖除魔，护一方平安", 8, 6, 6),
        ImmortalLaw("no_interfere", "不干政令", "修士不得干预朝堂，政宗分明", 2, 2, 3),
        ImmortalLaw("sect_war", "征伐令", "对敌对宗门宣战，夺灵脉地盘", -6, -6, -8)
    )

    private fun immortalLaw(state: GameState, input: String): ActionOutcome {
        if (!isSectLeader(state)) return ActionOutcome(
            "颁布仙律需掌门/仙盟盟主之位（当前" + sectRankLabel(state) +
                "）。仙律：" + IMMORTAL_LAWS.joinToString("；") { it.name },
            0, false)
        val target = IMMORTAL_LAWS.firstOrNull { input.contains(it.name) }
            ?: return ActionOutcome(
                "可颁仙律：" + IMMORTAL_LAWS.joinToString("；") {
                    it.name + "（" + it.desc + "）"
                } + "\n现行：" + activeLawNames(state), 0, true)
        if (target.id in state.immortalLaws) return ActionOutcome(
            "「" + target.name + "」已在施行。", 0, false)
        state.immortalLaws += target.id
        state.reputation = (state.reputation + target.reputation).coerceIn(0, 100)
        state.townSecurity = (state.townSecurity + target.security).coerceIn(0, 100)
        state.karma += target.karma
        if (target.id == "sect_war") state.hazardSectWar =
            (state.hazardSectWar + 30).coerceAtMost(100)
        return ActionOutcome(
            "颁布仙律「" + target.name + "」：" + target.desc + "。" +
                if (state.sectRank >= 5) "仙盟号令，天下宗门莫敢不从。"
                else "门下弟子凛然遵行。", 180, true)
    }

    fun activeLawNames(state: GameState): String =
        if (state.immortalLaws.isEmpty()) "无"
        else state.immortalLaws.mapNotNull { id ->
            IMMORTAL_LAWS.firstOrNull { it.id == id }?.name
        }.joinToString("、")

    // ---- 研究双线 ----

    data class ResearchDef(
        val id: String, val name: String, val line: String,
        val desc: String, val costSilver: Int, val prerequisite: String = ""
    )

    val RESEARCH = listOf(
        // 世俗科技
        ResearchDef("farm_tools", "农具改良", "科技", "曲辕犁水车，粮产大增", 100),
        ResearchDef("irrigation", "水利工程", "科技", "修渠筑坝，旱涝保收", 200, "farm_tools"),
        ResearchDef("iron", "冶铁精进", "科技", "高炉炼钢，兵甲锋利", 200),
        ResearchDef("gunpowder", "火药火器", "科技", "火铳火炮，战争形态为之一变", 400, "iron"),
        ResearchDef("printing", "活字印刷", "科技", "书籍贱如白菜，文教大兴", 250),
        ResearchDef("navigation", "航海造船", "科技", "海船远航，开海贸万里", 350, "iron"),
        ResearchDef("medicine", "医学本草", "科技", "防疫治病，人口滋长", 200),
        ResearchDef("astronomy", "天文历法", "科技", "历法精准，农时不误", 150),
        // 修仙研究
        ResearchDef("technique_dev", "功法研发", "修仙", "推演新功法，修炼事半功倍", 300),
        ResearchDef("pill_refine", "丹方改良", "修仙", "改良丹方，成丹率大增", 300),
        ResearchDef("array_innovate", "阵法革新", "修仙", "护山阵/聚灵阵威力倍增", 350),
        ResearchDef("artifact_forge", "炼器精进", "修仙", "法宝祭炼更上一层", 350),
        ResearchDef("spirit_plant", "灵植培育", "修仙", "灵药人工培育，药材不再稀缺", 250)
    )

    fun researchLevel(state: GameState, id: String): Int =
        state.researchLevels[id] ?: 0

    fun era(state: GameState): String {
        val tech = RESEARCH.filter { it.line == "科技" }
            .sumOf { researchLevel(state, it.id) }
        return when {
            tech >= 18 -> "航海时代"
            tech >= 10 -> "火器时代"
            tech >= 4 -> "铁器时代"
            else -> "农耕时代"
        }
    }

    private fun research(state: GameState, input: String, rng: Random): ActionOutcome {
        val target = RESEARCH.firstOrNull { input.contains(it.name) }
            ?: return ActionOutcome(
                "时代：" + era(state) + "。可研究：" +
                    RESEARCH.joinToString("；") {
                        it.name + "[" + it.line + " Lv" +
                            researchLevel(state, it.id) + "/5]"
                    } + "\n投入银钱与时日推进研究，等级越高耗资越大。",
                0, true)
        val level = researchLevel(state, target.id)
        if (level >= 5) return ActionOutcome(
            "「" + target.name + "」已臻化境（Lv5）。", 0, false)
        if (target.prerequisite.isNotBlank() &&
            researchLevel(state, target.prerequisite) < 1)
            return ActionOutcome(
                "前置未达：先研究「" +
                    RESEARCH.first { it.id == target.prerequisite }.name + "」。",
                0, false)
        val today = Relationships.absoluteDay(state)
        if (state.researchDay == today) return ActionOutcome(
            "今日已投入研究，学问之事欲速不达，明日再续。", 0, false)
        val cost = target.costSilver * (level + 1)
        if (state.silver < cost) return ActionOutcome(
            "研究「" + target.name + "」需银钱" + cost + "（现有" +
                state.silver + "）。国家/势力出资研究，个人亦可自掏腰包。",
            0, false)
        state.researchDay = today
        state.silver -= cost
        val gain = rng.nextInt(30, 61) +
            if (target.line == "修仙") Cultivation.realmIndex(state) * 5
            else state.literacy / 5
        val progress = (state.researchProgress[target.id] ?: 0) + gain
        return if (progress >= 100) {
            state.researchLevels[target.id] = level + 1
            state.researchProgress[target.id] = progress - 100
            applyResearchBenefit(state, target)
            ActionOutcome(
                "研究突破！「" + target.name + "」升至 Lv" + (level + 1) +
                    "：" + target.desc + "。时代：" + era(state) + "。",
                300, true)
        } else {
            state.researchProgress[target.id] = progress
            ActionOutcome(
                "投入研究「" + target.name + "」（-" + cost + "两），" +
                    "进度" + progress + "/100。学问如修行，贵在积累。",
                240, true)
        }
    }

    /** 研究突破的真实增益（生产力/战争/修炼），非文案。 */
    private fun applyResearchBenefit(state: GameState, def: ResearchDef) {
        when (def.id) {
            "farm_tools", "irrigation" -> state.grainStock += 100
            "iron" -> state.merit += 30
            "gunpowder" -> {
                state.merit += 60
                state.hazardWar = (state.hazardWar + 10).coerceAtMost(100)
            }
            "printing" -> state.literacy += 20
            "navigation" -> state.silver += 300
            "medicine" -> state.herbalism += 15
            "astronomy" -> state.literacy += 10
            "technique_dev" -> state.cultivation += 50
            "pill_refine" -> state.herbalism += 10
            "array_innovate" -> state.townSecurity =
                (state.townSecurity + 5).coerceAtMost(100)
            "artifact_forge" -> state.artifactNurture += 10
            "spirit_plant" -> state.inventory["常见草药"] =
                (state.inventory["常见草药"] ?: 0) + 10
        }
        if (Power.isRuler(state)) state.nationalFortune =
            (state.nationalFortune + 2).coerceAtMost(100)
    }

    fun summary(state: GameState): String =
        "文明：" + era(state) + " · 宗门位阶" + sectRankLabel(state) +
            " · 现行仙律：" + activeLawNames(state) +
            " · 研究：" + RESEARCH.filter { researchLevel(state, it.id) > 0 }
                .joinToString("、") { it.name + "Lv" + researchLevel(state, it.id) }
                .ifBlank { "无" }
}
