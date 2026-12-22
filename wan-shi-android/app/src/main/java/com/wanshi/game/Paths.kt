package com.wanshi.game

/**
 * P4.17 机缘、暴毙风险与多道修行。
 *
 * 设计总纲补充（用户 2026-12-16）：玩家可以是平民、可以一步
 * 登天（奇遇/天生灵根体质/贵人）、可以一步步往上爬，也可以
 * 突然暴毙（疾病、意外、仇杀、走火入魔），生生死死皆正常，
 * 轮回承接；也可以成为天生主角式的顶级高手（极稀有天赋+
 * 机缘链）。怪物与势力没有绝对正派反派：功法道路分领域——
 * 正道、魔道、鬼道、妖道、地狱/冥界等都可修行，只是代价、
 * 资源、世人态度与因果不同，不做道德二分标签；妖族可成
 * 势力可交互（妖族势力入外交矩阵的后续扩展点）。
 *
 * 机缘系统极低频、确定性种子、长冷却：贵人相助、洞府遗泽、
 * 灵药奇遇、一步登天（极稀有）。暴毙风险有健康预警：风险分
 * 由伤病、仇怨、走火入魔隐患构成，高风险先预警，极端情形
 * 在线结算才可能暴毙，轮回承接，不离线暴毙。
 */
object Paths {
    data class PathDef(
        val id: String, val name: String, val gainPercent: Int,
        val costNote: String, val attitudeNote: String
    )

    val PATHS = listOf(
        PathDef("zheng", "正道", 100, "资源正统，突破稳健",
            "世人敬重，官府宗门亲近"),
        PathDef("mo", "魔道", 130, "进境快，心魔与反噬风险高",
            "世人戒备，正道敌视"),
        PathDef("gui", "鬼道", 115, "借阴气修行，损阳寿气血",
            "世人畏惧，佛门敌视"),
        PathDef("yao", "妖道", 120, "借妖族血脉与妖丹，肉身强横",
            "妖族亲近，人族戒备"),
        PathDef("ming", "冥界道", 110, "通幽冥，寿元与因果纠缠",
            "世人避讳，鬼道亲近")
    )

    fun pathOf(state: GameState): PathDef =
        PATHS.firstOrNull { it.id == state.cultivationPath } ?: PATHS[0]

    fun summary(state: GameState): String {
        val path = pathOf(state)
        return "道途：" + path.name + "（修为效率" + path.gainPercent +
            "%，" + path.costNote + "；" + path.attitudeNote +
            "）· 因果业力" + state.karma + " · 暴毙风险" +
            deathRisk(state) + "/100" + riskWarning(state)
    }

    fun isPathCommand(input: String): Boolean =
        input.contains("道途") || input.contains("转修") ||
            PATHS.any { input.contains(it.name) } ||
            input.contains("机缘") || input.contains("奇遇")

    fun command(state: GameState, input: String): ActionOutcome {
        val target = PATHS.firstOrNull { input.contains(it.name) }
        if (target == null || (!input.contains("转修") &&
                !input.contains("改修") && !input.contains("入"))) {
            return ActionOutcome(
                summary(state) + "\n可选道途：" + PATHS.joinToString("、") {
                    it.name + "(" + it.gainPercent + "%)"
                } + "\n用法：「转修魔道」。转修有代价：修为损耗一成、因果变化。",
                0, true
            )
        }
        if (target.id == pathOf(state).id) {
            return ActionOutcome("你已走" + target.name + "之路。", 0, false)
        }
        if (Cultivation.realmIndex(state) < 1 && target.id != "zheng") {
            return ActionOutcome(
                "未入炼气，尚不识" + target.name + "门径。先修炼入门。",
                0, false
            )
        }
        val lost = state.cultivation / 10
        state.cultivation -= lost
        state.cultivationPath = target.id
        state.karma += when (target.id) {
            "mo" -> 10; "gui" -> 8; "yao" -> 5; "ming" -> 6; else -> -5
        }
        // 世人态度传导：魔道鬼道令正道 NPC 戒备，妖道令猎户戒备。
        Relationships.ensure(state)
        if (target.id in setOf("mo", "gui", "ming")) {
            state.people.forEach { person ->
                Relationships.changePerson(
                    state, person, trustDelta = -3, resentmentDelta = 2
                )
            }
            state.factionStanding["官府"] =
                ((state.factionStanding["官府"] ?: 0) - 5).coerceAtLeast(-50)
        }
        state.journal.add(0, "转修" + target.name + "，修为损耗" + lost + "。")
        trimJournal(state)
        return ActionOutcome(
            "你转修" + target.name + "：修为损耗" + lost + "，" +
                target.costNote + "；" + target.attitudeNote + "。",
            360, true, -30
        )
    }

    /** 道途对修为入账的修正（%），接入 Cultivation.gain。 */
    fun gainPercent(state: GameState): Int = pathOf(state).gainPercent

    // ---- 暴毙风险与健康预警 ----

    fun deathRisk(state: GameState): Int {
        Relationships.ensure(state)
        val maxResentment = state.relationships.values
            .maxOfOrNull { it.resentment } ?: 0
        var risk = 0
        risk += state.playerIllness * 25
        risk += state.injuryLevel * 15
        risk += (50 - state.health).coerceAtLeast(0)
        risk += maxResentment / 3
        if (pathOf(state).id == "mo") risk += 10
        if (state.age > Lifespan.lifespanYears(state) - 10) risk += 15
        return risk.coerceIn(0, 100)
    }

    fun riskWarning(state: GameState): String = when {
        deathRisk(state) >= 80 -> "（命悬一线！速就医调养、化解仇怨）"
        deathRisk(state) >= 55 -> "（风险颇高，宜调养避祸）"
        deathRisk(state) >= 30 -> "（略有风险）"
        else -> ""
    }

    // ---- 机缘/奇遇 ----

    const val FORTUNE_COOLDOWN_DAYS = 360L

    /**
     * 每日机缘判定：极低频确定性种子（约千分之三/日），
     * 长冷却；天生高品灵根/稀有体质机缘链概率略升。
     * 一步登天极稀有（机缘中的百分之一）。
     */
    fun settleDay(state: GameState): List<String> {
        val today = Relationships.absoluteDay(state)
        if (state.lastFortuneDay >= 0 &&
            today - state.lastFortuneDay < FORTUNE_COOLDOWN_DAYS) {
            return emptyList()
        }
        val root = Cultivation.spiritRoot(state)
        val talentBonus = if (root.gradeIndex >= 7 ||
            root.constitution != "凡体") 2 else 0
        val seed = (state.name.hashCode() * 31 +
            today.toInt() * 17) % 1000
        val roll = ((seed % 1000) + 1000) % 1000
        if (roll >= 3 + talentBonus) return emptyList()
        state.lastFortuneDay = today
        val kind = roll % 4
        val entry = when (kind) {
            0 -> {
                val gained = Cultivation.gain(state, 60)
                "机缘·洞府遗泽：你在山中发现前人洞府遗泽，修行积累+" +
                    gained + "。"
            }
            1 -> {
                // 贵人银饱和(1603):脏档银两MAX再赠200回绕为负,
                // 赠银文本与银两矛盾且机缘冷却已记不可退;饱和于MAX,
                // 正常值与负脏值逐值不变,不设银两上限钳(无锚)。
                state.silver =
                    if (state.silver > Int.MAX_VALUE - 200) Int.MAX_VALUE else state.silver + 200
                // 贵人声望饱和(1643):脏档声望MAX再+5回绕为负,
                // 引荐文本与声望矛盾且机缘冷却已记不可退;饱和于MAX,
                // 正常值与负脏值逐值不变,不设声望上限钳(无锚)。
                state.jianghuReputation =
                    if (state.jianghuReputation > Int.MAX_VALUE - 5) Int.MAX_VALUE
                    else state.jianghuReputation + 5
                "机缘·贵人相助：一位贵人赏识你的品性，赠银200两并引荐江湖人脉。"
            }
            2 -> {
                // 机缘养元丹饱和(1583):脏档养元丹MAX/MAX-1再+2回绕为负,
                // 机缘360日冷却已耗不可重领且文本养元丹×2与行囊矛盾;
                // 饱和于MAX,正常值与负脏值逐值不变,不设库存上限钳(上限无锚)。
                val ownedPills = state.inventory["养元丹"] ?: 0
                state.inventory["养元丹"] =
                    if (ownedPills > Int.MAX_VALUE - 2) Int.MAX_VALUE
                    else ownedPills + 2
                state.health = (state.health + 20).coerceAtMost(100)
                "机缘·灵药奇遇：你采得罕见灵药，炼成养元丹×2，气血大增。"
            }
            else -> {
                // 一步登天：极稀有，直接跨一境（仍受境界上限）。
                if (Cultivation.realmIndex(state) <
                    Lifespan.REALMS.lastIndex) {
                    state.realmBreakthroughs += 1
                    val realm = Cultivation.realm(state).label
                    state.cultivation = maxOf(state.cultivation,
                        Cultivation.realm(state).minCultivation)
                    "机缘·一步登天：天降机缘，你顿悟突破至" + realm +
                        "！天生主角，不过如此。"
                } else {
                    val gained = Cultivation.gain(state, 200)
                    "机缘·天降灵雨：灵雨灌体，修行积累+" + gained + "。"
                }
            }
        }
        state.journal.add(0, entry)
        trimJournal(state)
        return listOf(entry)
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
