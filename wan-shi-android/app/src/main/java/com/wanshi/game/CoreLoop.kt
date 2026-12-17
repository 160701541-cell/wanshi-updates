package com.wanshi.game

/**
 * 主体主循环引导（MASTER_PLAN §1/§4 P0）：把散落在各系统的状态
 * 收成玩家一眼能懂的「当前阶段 / 当前目标 / 下一步 / 警示」，
 * 覆盖开局→成长→成家立业→势力→死亡承继全程。
 * 纯 Kotlin 逻辑层，可 JVM 测试；只读状态不改状态。
 */
object CoreLoop {

    enum class Stage(val label: String) {
        START("立足"), GROW("成长"), FAMILY("成家立业"),
        POWER("势力"), LATE("暮年"), DEAD("此世已终")
    }

    data class Guide(
        val stage: Stage,
        val goal: String,
        val nextSteps: List<String>,
        val warnings: List<String>
    )

    fun stageOf(state: GameState): Stage = when {
        state.dead -> Stage.DEAD
        isLateLife(state) -> Stage.LATE
        hasPower(state) -> Stage.POWER
        hasFamilyOrCareer(state) -> Stage.FAMILY
        isEstablished(state) -> Stage.GROW
        else -> Stage.START
    }

    private fun isLateLife(state: GameState): Boolean {
        return state.age >= Lifespan.lifespanYears(state) - 10
    }

    private fun hasPower(state: GameState): Boolean =
        state.courtRank >= 4 || state.sectRank >= 3 ||
            state.territories.isNotEmpty() || state.playerFactionId.isNotBlank() ||
            state.powerPath.isNotBlank() || state.armyUnits.isNotEmpty()

    private fun hasFamilyOrCareer(state: GameState): Boolean =
        state.spouseName.isNotBlank() || state.children.isNotEmpty() ||
            state.businessTier > 0 || state.examRank >= 2 ||
            state.sectId.isNotBlank() || state.martialSectId.isNotBlank()

    private fun isEstablished(state: GameState): Boolean =
        state.silver >= 100 || state.literacy >= 30 ||
            Cultivation.realmIndex(state) >= 1 || state.martialPower >= 30 ||
            state.journal.size >= 10

    fun guide(state: GameState): Guide {
        val stage = stageOf(state)
        val warnings = warnings(state)
        val (goal, steps) = when (stage) {
            Stage.DEAD -> if (Succession.livingChildren(state).isNotEmpty())
                "后代承继家业，续写这一世的因果" to
                    listOf("由后代继承（身份/家产/仇家线索保留）", "报仇或守成，由你定")
            else
                "绝代无后，轮回新世" to
                    listOf("身份池抽取或花继承点选身份", "天赋池抽取", "新世出生地随机，世界延续")
            Stage.START -> "先活下去，站稳脚跟" to listOf(
                "做身份营生攒第一笔银钱（行动宫格）",
                "吃饱睡好，别让饥饿气血见底",
                "认识本地人物，摸清集市行情"
            )
            Stage.GROW -> "选一条路深耕，跨界先过门槛" to listOf(
                "营生/读书/习武/修行择一精进",
                "看跨界门槛：测灵根拜门、科举、入门派、入商会",
                "攒银钱与声望，为成家立业做准备"
            )
            Stage.FAMILY -> "成家立业，经营自己的根基" to listOf(
                "婚育留后（想报仇、想承继，先有后代）",
                "产业/功名/宗门地位继续往上走",
                "立遗嘱、备粮草，防灾荒战乱"
            )
            Stage.POWER -> "能力越大，眼界责任权利越大" to listOf(
                "经营势力/领地/朝堂，盯天下动态与隐患征兆",
                "外交、战争、政令仙律皆是棋局",
                "为后代与基业留后手"
            )
            Stage.LATE -> "安排身后事，善终亦是圆满" to listOf(
                "确认后代与遗嘱，家产有人承继",
                "了却因果：仇家、恩人、未竟之事",
                "成就与继承点将跨世结算"
            )
        }
        return Guide(stage, goal, steps, warnings)
    }

    /** 警示：主体生存与连贯性相关的硬提醒，优先级排序。 */
    fun warnings(state: GameState): List<String> {
        val out = mutableListOf<String>()
        if (state.dead) return out
        if (state.health <= 30) out += "气血危急（" + state.health + "），先疗伤休息"
        if (state.hunger >= 80) out += "饥饿难耐，先吃饭"
        if (state.stamina <= 15) out += "体力见底，先休息"
        if (state.playerIllness > 0) out += "身染疾病，去医馆看看"
        if (state.taxDebt > 0) out += "欠税" + state.taxDebt + "两，官府会追缴"
        if (state.bountyOrders.isNotEmpty())
            out += "身负悬赏" + state.bountyOrders.size + "道，赏金猎人可能找上门"
        if (state.captiveUntilDay >= Relationships.absoluteDay(state))
            out += "身陷囹圄：交赎金或寻机逃脱"
        if (state.age >= Lifespan.lifespanYears(state) - 5 && Succession.livingChildren(state).isEmpty())
            out += "寿元将近且无后代：绝代则只能轮回新档"
        if (state.hazardFamine >= 50) out += "饥荒征兆已现，备粮"
        if (War.warningLevel(state) >= 50) out += "战争征兆已现，备粮草护卫"
        return out
    }

    fun summary(state: GameState): String {
        val g = guide(state)
        return "人生阶段：" + g.stage.label + " · 当前目标：" + g.goal +
            "\n下一步：" + g.nextSteps.joinToString("；") +
            if (g.warnings.isNotEmpty())
                "\n⚠ " + g.warnings.joinToString("；") else ""
    }
}
