package com.wanshi.game

import kotlin.random.Random

/**
 * P4.31 仕途/皇权玩法链（用户追问：想当皇帝/王爷有没有玩法）。
 *
 * 路径明示、可达：科举入仕→官职晋升→封王（军功/宗室/拥立）
 * →摄政/篡位/开国称帝。含朝堂派系、奏折决策、国库税收、
 * 封地治理。身份池含皇室宗亲/王府子弟（继承点兑换），
 * 人物池涌现皇帝王爷重臣具名 NPC（PopulationPool 原型）。
 * 当皇帝不是按钮，是几十年积累：功名、军功、势力、民心、
 * 国运衰微的时机，缺一不可；篡位失败身死族灭，因果记账。
 */
object Court {

    /** 官职阶梯：0无 1县丞 2知县 3知府 4侍郎 5尚书 6王爷 7摄政 8皇帝。 */
    val RANKS = listOf(
        "白身", "县丞", "知县", "知府", "侍郎", "尚书", "王爷", "摄政王", "皇帝"
    )

    fun rankLabel(state: GameState): String =
        RANKS[state.courtRank.coerceIn(0, 8)]

    fun isCourtCommand(input: String): Boolean =
        listOf("上朝", "奏折", "晋升", "封王", "摄政", "称帝", "篡位",
            "开国", "治理封地", "朝堂", "入仕").any { input.contains(it) }

    /** 下一阶条件（图鉴明示，玩家知道还差什么）。 */
    fun nextRequirement(state: GameState): String = when (state.courtRank) {
        0 -> "入仕：科举中秀才（功名≥2）后「入仕」为县丞；皇室宗亲可直接入朝"
        1 -> "晋升知县：军功/政绩（merit）≥30，上朝批奏折积累"
        2 -> "晋升知府：merit≥80 且名声≥50"
        3 -> "晋升侍郎：merit≥150 且举人功名"
        4 -> "晋升尚书：merit≥250"
        5 -> "封王：merit≥400（军功封王）或皇室宗亲出身拥立"
        6 -> "摄政：王爷+势力（领地/军队/宗门支持）+国运衰微（<50）"
        7 -> "称帝：摄政+民心（名声≥70）+国运<35，或开国立朝"
        else -> "已登大宝：治理天下，国库税收、朝堂派系、封地分封皆在掌中"
    }

    fun command(state: GameState, input: String, seed: Int): ActionOutcome {
        val rng = Random(seed * 19L + 7)
        return when {
            input.contains("入仕") -> enterService(state)
            input.contains("上朝") || input.contains("奏折") -> courtSession(state, rng)
            input.contains("封王") -> becomePrince(state)
            input.contains("摄政") -> becomeRegent(state)
            input.contains("称帝") || input.contains("篡位") || input.contains("开国") ->
                becomeEmperor(state, rng)
            input.contains("治理封地") -> governFief(state)
            else -> ActionOutcome(
                "朝堂之事：" + rankLabel(state) + "。" + nextRequirement(state), 0, true)
        }
    }

    private fun enterService(state: GameState): ActionOutcome {
        if (state.courtRank >= 1) return ActionOutcome(
            "你已是" + rankLabel(state) + "。" + nextRequirement(state), 0, false)
        val royal = state.background in listOf("皇室宗亲", "王府子弟", "官宦之家")
        if (state.examRank < 2 && !royal) return ActionOutcome(
            "入仕无门：需科举中秀才，或皇室/官宦出身。先读书赶考吧。", 0, false)
        state.courtRank = 1
        state.factionStanding["官府"] = ((state.factionStanding["官府"] ?: 0) + 20)
        return ActionOutcome(
            "你入仕为县丞，正式踏入朝堂。派系林立，奏折如山——" +
                "上朝批奏折积累政绩，一步步往上爬。", 120, true)
    }

    /** 上朝批奏折：派系博弈与决策后果，积累 merit 与俸禄。 */
    private fun courtSession(state: GameState, rng: Random): ActionOutcome {
        if (state.courtRank < 1) return ActionOutcome(
            "白身不得上朝。先入仕。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.courtDay == today) return ActionOutcome(
            "今日朝会已散，明日再议。", 0, false)
        state.courtDay = today
        val issues = listOf(
            "边关军饷告急", "江南水患赈灾", "盐铁专营之争",
            "宗门与官府地界纠纷", "科举舞弊案", "藩王进京述职"
        )
        val issue = issues[rng.nextInt(issues.size)]
        val gain = rng.nextInt(5, 16)
        state.merit += gain
        val salaryDue = state.courtRank * 20
        val salaryPay = Professions.settlePay(
            state, Professions.PayPool.COURT, salaryDue)
        val salary = salaryPay.paid
        // 派系：清流/勋贵/宗门派态度此消彼长。
        val faction = listOf("清流", "勋贵", "宗门派")[rng.nextInt(3)]
        state.factionStanding[faction] =
            ((state.factionStanding[faction] ?: 0) + 5).coerceAtMost(100)
        // 晋升判定。
        val promoted = tryPromote(state)
        return ActionOutcome(
            "上朝议事：「" + issue + "」。你应对得体，政绩+" + gain +
                "，俸禄" + salary + "两（国库支付" +
                (if (salaryPay.arrears > 0) "，欠俸" + salaryPay.arrears + "两" else "") +
                "），" + faction + "对你青眼有加。" +
                if (promoted) " 圣旨下：晋升" + rankLabel(state) + "！" else
                    "（" + nextRequirement(state) + "）",
            180, true)
    }

    private fun tryPromote(state: GameState): Boolean {
        val can = when (state.courtRank) {
            1 -> state.merit >= 30
            2 -> state.merit >= 80 && state.reputation >= 50
            3 -> state.merit >= 150 && state.examRank >= 3
            4 -> state.merit >= 250
            else -> false
        }
        if (can) state.courtRank += 1
        return can
    }

    private fun becomePrince(state: GameState): ActionOutcome {
        if (state.courtRank >= 6) return ActionOutcome(
            "你已是" + rankLabel(state) + "。", 0, false)
        val royal = state.background in listOf("皇室宗亲", "王府子弟")
        if (!royal && state.merit < 400) return ActionOutcome(
            "封王无望：需军功政绩 merit≥400（当前" + state.merit +
                "），或皇室宗亲出身。异姓封王，历来是拿命换的。", 0, false)
        if (state.courtRank < 4 && !royal) return ActionOutcome(
            "官职太低：先做到侍郎以上，再谈封王。", 0, false)
        state.courtRank = 6
        state.fief = "临江府"
        state.reputation = (state.reputation + 15).coerceAtMost(100)
        return ActionOutcome(
            "圣旨下：封你为王，封地临江府！开府建牙，属官侍卫一应俱全。" +
                "治理封地、积累势力——再往上，就是摄政与大宝之位。", 240, true)
    }

    private fun becomeRegent(state: GameState): ActionOutcome {
        if (state.courtRank < 6) return ActionOutcome(
            "摄政需先封王。当前：" + rankLabel(state) + "。", 0, false)
        if (state.courtRank >= 7) return ActionOutcome("你已是摄政王。", 0, false)
        val power = state.territories.size * 30 + state.armyUnits.size * 20 +
            if (state.sectId.isNotBlank()) 30 else 0
        if (power < 60 || state.nationalFortune >= 50) return ActionOutcome(
            "摄政时机未到：需势力（领地/军队/宗门支持，当前" + power +
                "/60）且国运衰微（当前" + state.nationalFortune +
                "，需<50）。朝堂水深，急不得。", 0, false)
        state.courtRank = 7
        return ActionOutcome(
            "幼主登基，太后垂帘——你以皇叔/功臣之身摄政，" +
                "大权在握，天下奏折先过你的手。离大宝，只差一步与民心。", 240, true)
    }

    private fun becomeEmperor(state: GameState, rng: Random): ActionOutcome {
        if (state.courtRank >= 8) return ActionOutcome(
            "你已是皇帝，富有四海。治理天下吧。", 0, false)
        if (state.courtRank < 7) return ActionOutcome(
            "称帝？当前只是" + rankLabel(state) +
                "。路径：科举入仕→晋升→封王→摄政→称帝，一步不能少。", 0, false)
        if (state.reputation < 70 || state.nationalFortune >= 35) {
            // 强行篡位：成败判定，失败身死族灭（重伤+悬赏+恶名）。
            if (rng.nextDouble() < 0.3) {
                state.courtRank = 8
                state.dynastyName = "新朝"
                return ActionOutcome(
                    "你发动宫变，血洗朝堂，强行登基改元！名不正言不顺，" +
                        "天下藩王蠢蠢欲动，史官的笔比刀还利。", 300, true)
            }
            state.health = (state.health - 40).coerceAtLeast(0)
            // 1599:篡位失败恶名入账饱和不回绕(合1595口径),
            // 脏档notoriety解码仅钳>=0近MAX旧+=60翻负,
            // 悬赏/围剿/招揽阈值判定全错位。改Long加钳
            // MAX,负值不钳0,气血/悬赏/文案逐字不变。
            state.notoriety = (state.notoriety.toLong() + 60)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            state.bountyOrders += Consequences.Bounty(
                "官府", 5000, "谋反", Relationships.absoluteDay(state)).encode()
            return ActionOutcome(
                "篡位失败！禁军倒戈，你拼死突围，气血-40，天下悬赏5000两。" +
                    "民心未归、国运未衰时称帝，就是送死。", 300, false)
        }
        state.courtRank = 8
        state.dynastyName = "新朝"
        state.nationalFortune = 80
        return ActionOutcome(
            "国运衰微，民心所向，群臣劝进——你三辞三让，登基称帝，改元开国！" +
                "从白身到大宝，这条路你走了" + state.age + "年。", 300, true)
    }

    private fun governFief(state: GameState): ActionOutcome {
        if (state.fief.isBlank()) return ActionOutcome(
            "你还没有封地。封王之后，临江府便是你的封地。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.fiefDay == today) return ActionOutcome(
            "今日已治理封地，府库账目已清，明日再议。", 0, false)
        state.fiefDay = today
        val taxDue = 100 + state.reputation
        val taxPay = Professions.settlePay(
            state, Professions.PayPool.COURT, taxDue)
        val tax = taxPay.paid
        state.merit += 5
        return ActionOutcome(
            "治理封地" + state.fief + "：轻徭薄赋，兴修水利，封地税收" +
                tax + "两入府库（国库转移" +
                (if (taxPay.arrears > 0) "，欠" + taxPay.arrears + "两" else "") +
                "），政绩+5，民心渐附。", 240, true)
    }

    fun summary(state: GameState): String =
        "朝堂：" + rankLabel(state) + " · 政绩军功 " + state.merit +
            (if (state.fief.isNotBlank()) " · 封地" + state.fief else "") +
            " · 国运" + state.nationalFortune + " · " + nextRequirement(state)
}
