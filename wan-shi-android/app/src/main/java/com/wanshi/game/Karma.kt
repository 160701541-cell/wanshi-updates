package com.wanshi.game

/**
 * 因果业障（用户拍板）：滥杀无辜积业障，业障到顶（[CAP]）
 * 绝慧、无法突破，须天地灵宝抵消；杀人夺宝不算滥杀，
 * 自卫反击、猎兽亦不积业障。误伤、借刀/队友下手按轻重
 * 折算。业障与功德（state.karma，正负）是两本账：行善
 * 涨功德，但不冲销业障——业障只能以灵宝抵消。
 *
 * 隐患式积攒、非随机突发：业障过半起有可观察征兆
 * （[omen]），突破胜算随业障确定性下降，到顶才硬拦截，
 * 玩家全程看得见自己离绝慧还有多远。
 *
 * 击杀分类由事实判定（[classify]），不由玩家自称：
 * 说「夺宝」不算夺宝，对方先动手/争夺灵宝在先才是。
 */
object Karma {

    /** 业障上限：到顶绝慧。 */
    const val CAP = 100

    /** 征兆阈值：过半心魔渐生，八成慧光蒙尘。 */
    const val OMEN_HALF = 50
    const val OMEN_HIGH = 80

    enum class KillKind(val label: String, val debt: Int) {
        INNOCENT("滥杀无辜", 25),
        TREASURE("杀人夺宝", 0),
        SELF_DEFENSE("自卫反击", 0),
        ACCIDENTAL("误伤致死", 8),
        TEAMMATE("借刀/队友下手", 15),
        BEAST("猎兽", 0)
    }

    /**
     * 按事实分类一次致死。优先级：队友/借刀下手 > 误伤 >
     * 自卫（对方先动手）> 夺宝（争夺灵宝在先）> 滥杀无辜。
     * 野兽/妖兽不入人伦因果，恒为 [KillKind.BEAST]。
     */
    fun classify(
        victimIsBeast: Boolean = false,
        teammateDealtKillingBlow: Boolean = false,
        accidental: Boolean = false,
        victimAttackedFirst: Boolean = false,
        contestedTreasure: Boolean = false
    ): KillKind = when {
        victimIsBeast -> KillKind.BEAST
        teammateDealtKillingBlow -> KillKind.TEAMMATE
        accidental -> KillKind.ACCIDENTAL
        victimAttackedFirst -> KillKind.SELF_DEFENSE
        contestedTreasure -> KillKind.TREASURE
        else -> KillKind.INNOCENT
    }

    /**
     * 击杀结算：按分类积业障（钳制 0..[CAP]），返回结算
     * 文案（无业障时为空串，调用方不拼）。所有致死点必须
     * 经此结算，禁止各系统自己改 karmicDebt。
     */
    fun applyKill(state: GameState, kind: KillKind): String {
        if (kind.debt <= 0) return ""
        val before = state.karmicDebt
        state.karmicDebt = (before + kind.debt).coerceIn(0, CAP)
        val gained = state.karmicDebt - before
        return "（" + kind.label + "，业障+" + gained + "，现" +
            state.karmicDebt + "/" + CAP + "。" + omen(state) + "）"
    }

    /**
     * 业障单入口（草案 0033）：全仓致死点只准调此函数，
     * 禁直改 karmicDebt / 直调 applyKill 写死 KillKind。
     * 事实缺省全 false -> INNOCENT（+25）：宁可记滥杀，
     * 不许无事实白嫖夺宝/自卫的 0 业障。0 业障类补明示
     * 文案，让玩家看见夺宝/自卫/猎兽与滥杀的区分。
     */
    fun settleLethal(
        state: GameState,
        victimIsBeast: Boolean = false,
        teammateDealtKillingBlow: Boolean = false,
        accidental: Boolean = false,
        victimAttackedFirst: Boolean = false,
        contestedTreasure: Boolean = false
    ): String {
        val kind = classify(victimIsBeast, teammateDealtKillingBlow,
            accidental, victimAttackedFirst, contestedTreasure)
        if (kind.debt > 0) return applyKill(state, kind)
        return "（" + kind.label + "，不积业障，现" +
            state.karmicDebt + "/" + CAP + "。）"
    }

    /** 可观察征兆：未过半不显，过半/八成/到顶逐级加重。 */
    fun omen(state: GameState): String = when {
        state.karmicDebt >= CAP ->
            "业障到顶，慧光尽灭——绝慧之境，再难突破，须天地灵宝抵消。"
        state.karmicDebt >= OMEN_HIGH ->
            "慧光蒙尘，心魔丛生，突破胜算大减；业障再涨便至绝慧。"
        state.karmicDebt >= OMEN_HALF ->
            "夜梦冤魂，心魔渐生，突破已受业障牵制。"
        else -> ""
    }

    /** 突破胜算惩罚（百分点）：业障每 5 点扣 1，到顶前至多扣 19。 */
    fun breakthroughPenalty(state: GameState): Int =
        state.karmicDebt.coerceIn(0, CAP) / 5

    /** 绝慧拦截：业障到顶恒拒绝突破，与修为/灵物无关。 */
    fun breakthroughBlock(state: GameState): String? =
        if (state.karmicDebt >= CAP)
            "业障已满（" + CAP + "/" + CAP + "），绝慧蒙心，无法突破。" +
                "须以天地灵宝抵消业障（指令「抵消业障」）后方可再试。"
        else null

    /**
     * 天地灵宝抵消表：物品名 -> 单件抵消量。均为物品目录
     * 已有来源之物（清心丹出丹铺，何首乌出山林，人参/灵芝
     * 出深山，凝露花出灵田秘境），不凭空造物。
     */
    val RELICS: Map<String, Int> = linkedMapOf(
        "清心丹" to 5,
        "何首乌" to 8,
        "人参" to 8,
        "灵芝" to 10,
        "凝露花" to 15
    )

    fun isKarmaCommand(input: String): Boolean =
        input.contains("抵消业障") || input.contains("查业障") ||
            input.contains("业障多少")

    /**
     * 抵消/查询入口。指定灵宝（「以灵芝抵消业障」）用指定
     * 者；未指定时用库存中抵消量最小的灵宝，防误耗大灵宝。
     * 无业障/无灵宝/指定物不在身时拒绝且不扣任何物品；
     * 抵消量超过存量时只抵到零，余量浪费并明示。
     */
    fun command(state: GameState, input: String): ActionOutcome {
        if (!input.contains("抵消业障")) {
            val text = "业障 " + state.karmicDebt + "/" + CAP +
                if (state.karmicDebt > 0)
                    "。" + omen(state) + "灵宝抵消：" +
                        RELICS.entries.joinToString("、") {
                            it.key + "抵" + it.value
                        } + "（指令「抵消业障」或「以灵芝抵消业障」）。"
                else "，慧光清明。滥杀无辜才会积业障；夺宝、自卫、猎兽不积。"
            return ActionOutcome(text, 0, true)
        }
        if (state.karmicDebt <= 0) return ActionOutcome(
            "你并无业障在身，不必浪费灵宝。", 0, false)
        val named = RELICS.keys.firstOrNull { input.contains(it) }
        val item = named ?: RELICS.entries
            .filter { (state.inventory[it.key] ?: 0) > 0 }
            .minByOrNull { it.value }?.key
            ?: return ActionOutcome(
                "抵消业障须天地灵宝（" + RELICS.keys.joinToString("、") +
                    "），你行囊里一件也没有。", 0, false)
        if ((state.inventory[item] ?: 0) <= 0) return ActionOutcome(
            "你身上没有" + item + "。", 0, false)
        val power = RELICS.getValue(item)
        val cleared = minOf(power, state.karmicDebt)
        state.inventory[item] = (state.inventory[item] ?: 0) - 1
        if ((state.inventory[item] ?: 0) <= 0) state.inventory.remove(item)
        state.karmicDebt -= cleared
        val waste = if (power > cleared)
            "（灵力余" + (power - cleared) + "无处可抵，散入天地。）" else ""
        return ActionOutcome(
            "你以" + item + "抵消业障" + cleared + "，现业障 " +
                state.karmicDebt + "/" + CAP + "。" + waste + omen(state),
            30, true)
    }
}
