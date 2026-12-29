package com.wanshi.game

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 商队组队（batch6 分片2）：招募在场 NPC 组队、组队出发、途中事件、
 * 抵达分账解散的真结算子系统。纯 Kotlin，只读写 GameState 既有字段
 * （silver/inventory/marketPrices/people/location/journal/stamina/
 * reputation/lastTravelMode）+ 新增单串字段 caravanParty（队伍编码，
 * 见 GameState 类体与 restoreFrom；存档编解码须整合层同步加字段）。
 *
 * 指令语法（WorldEngine.perform 路由，须在 NPC 日程同步之后）：
 * - 招募商队队友<人名>            在场 NPC，好感/佣金双门槛
 * - 商队状态                      队伍/分成/佣金/本地商路明码
 * - 商队组队出发<终点>            默认投银（身家一半，10..200 两）
 * - 商队组队出发<终点>投<N>两     指定进货银两
 * - 商队组队出发<终点>投<N>两带<物品><数量>  另带行囊货物入队贩卖
 * - 解散商队                      出发前解散，定金不退、好感-2
 * 别名：商队招募<人名> / 商队出发<终点>… / 组队出发<终点>…
 *
 * 结算口径（确定性种子，同 seed 同结果）：
 * 进货成本=投银+带货市价；售价因子=1+物价档差*0.18+路程溢价
 * (步行分钟/6000，上限0.30)+市况摆动(-10%..+15%)；途中按天掷事件
 * （劫匪/恶劣天气/货损/顺风顺水），劫匪概率随路况、护卫型队友压低；
 * 食宿关卡费、佣金尾款从售货款扣；净利润>0 按分成（队友各
 * 10/15/20%，玩家余数）分账，亏损由出资的玩家承担、佣金照付。
 * 抵达后队友落点终点、队伍自动解散。
 */
object CaravanParty {

    const val MAX_TEAMMATES = 4
    const val MIN_AFFINITY = 0          // 好感为负直接拒绝
    const val FRIEND_AFFINITY = 10      // 达到此好感免定金门槛减半（见 recruit）
    const val MIN_INVEST = 10           // 最少进货银两
    const val DEFAULT_INVEST_CAP = 200

    /** 商队真边：与文字层 TextWorld.EDGES 中 caravanRoute=true 的 8 条边逐条对应。 */
    data class Route(
        val from: String, val to: String,
        val walkMinutes: Int,
        val roadQuality: Int,           // 1险 2差 3平 4官道
        val fromTier: Int, val toTier: Int  // 物价档 1廉 2平 3贵 4极贵
    ) {
        /** 商队天数：每日赶路约 600 分钟。 */
        val days: Int get() = max(1, ceil(walkMinutes / 600.0).toInt())
        fun reversed(): Route = Route(to, from, walkMinutes, roadQuality, toTier, fromTier)
    }

    val ROUTES: List<Route> = listOf(
        Route("柳溪镇", "青河县", 180, 4, 2, 2),
        Route("集市", "青河县", 170, 4, 2, 2),
        Route("青河县", "临江府", 600, 4, 2, 3),
        Route("青河县", "修仙坊市", 120, 3, 2, 4),
        Route("临江府", "东海渔港", 720, 4, 3, 2),
        Route("临江府", "北境边塞", 1440, 3, 3, 3),
        Route("山林", "南疆药谷", 900, 1, 1, 3),
        Route("东海渔港", "北境边塞", 1800, 2, 2, 3)
    )

    /** 从 [from] 出发可达的商队路线（双向）。 */
    fun routesFrom(from: String): List<Route> = ROUTES.flatMap { route ->
        when (from) {
            route.from -> listOf(route)
            route.to -> listOf(route.reversed())
            else -> emptyList()
        }
    }

    fun routeBetween(from: String, to: String): Route? =
        routesFrom(from).firstOrNull { it.to == to }

    /** 队友一条：编码进 GameState.caravanParty 单串。 */
    data class Member(
        val npcId: String, val name: String,
        val sharePercent: Int,          // 净利润分成 %
        val wagePerDay: Int,            // 佣金 两/天
        val depositPaid: Int,           // 已付定金（招募时）
        val guard: Boolean              // 护卫型（压劫匪概率）
    )

    fun encode(members: List<Member>): String = members.joinToString(";") {
        listOf(it.npcId, it.name, it.sharePercent, it.wagePerDay, it.depositPaid,
            if (it.guard) 1 else 0).joinToString("|")
    }

    /** 容错解码：坏段跳过，不因脏档崩。 */
    fun decode(raw: String): List<Member> = raw.split(";").mapNotNull { seg ->
        val p = seg.split("|")
        if (p.size != 6) null else {
            val share = p[2].toIntOrNull(); val wage = p[3].toIntOrNull()
            val deposit = p[4].toIntOrNull()
            if (share == null || wage == null || deposit == null || p[0].isBlank()) null
            else Member(p[0], p[1], share.coerceIn(0, 60), wage.coerceAtLeast(0),
                deposit.coerceAtLeast(0), p[5] == "1")
        }
    }

    fun members(state: GameState): List<Member> = decode(state.caravanParty)

    private fun saveMembers(state: GameState, members: List<Member>) {
        state.caravanParty = encode(members)
    }

    /** 职业本事档：0普通 1行商/水陆熟手 2护卫/修士。 */
    fun skillTier(occupation: String): Int = when {
        listOf("猎户", "守卒", "军", "镖", "修士", "妖修").any { occupation.contains(it) } -> 2
        listOf("商", "船", "渔", "药", "工匠").any { occupation.contains(it) } -> 1
        else -> 0
    }

    fun wagePerDay(occupation: String): Int = 3 + skillTier(occupation) * 2
    fun sharePercent(occupation: String): Int = 10 + skillTier(occupation) * 5
    fun isGuard(occupation: String): Boolean = skillTier(occupation) >= 2

    fun isCaravanCommand(input: String): Boolean =
        input.startsWith("商队") || input.startsWith("招募商队队友") ||
            input.startsWith("解散商队") || input.startsWith("组队出发")

    /** perform 路由入口；[input] 已 trim。 */
    fun command(state: GameState, input: String, seed: Int): ActionOutcome = when {
        input.startsWith("招募商队队友") ->
            recruit(state, input.removePrefix("招募商队队友").trim())
        input.startsWith("商队招募") ->
            recruit(state, input.removePrefix("商队招募").trim())
        input == "解散商队" || input == "商队解散" -> dissolve(state)
        input == "商队状态" || input == "商队" -> status(state)
        input.startsWith("商队组队出发") ->
            depart(state, input.removePrefix("商队组队出发").trim(), seed)
        input.startsWith("商队出发") ->
            depart(state, input.removePrefix("商队出发").trim(), seed)
        input.startsWith("组队出发") ->
            depart(state, input.removePrefix("组队出发").trim(), seed)
        else -> ActionOutcome(
            "商队指令：招募商队队友<人名>、商队状态、" +
                "商队组队出发<终点>投<银两>两、解散商队。", 0, false)
    }

    // ------------------------------------------------------------ 招募

    /**
     * 招募门槛：须在场；好感<0 拒绝；富商（财富>1000 且行商）好感<30
     * 看不上小商队；定金=预估佣金（按本地最长商路天数）一半，好感
     * >=[FRIEND_AFFINITY] 定金减半，银两不足拒绝。定金当场付给本人。
     */
    fun recruit(state: GameState, name: String): ActionOutcome {
        if (name.isBlank()) return ActionOutcome(
            "招募谁？写「招募商队队友<人名>」，人须在你所在的" + state.location + "。", 0, false)
        val party = members(state)
        if (party.size >= MAX_TEAMMATES) return ActionOutcome(
            "商队已有" + party.size + "名队友（上限" + MAX_TEAMMATES + "），先出发或解散再招募。", 0, false)
        val npc = state.people.firstOrNull { it.name == name }
            ?: return ActionOutcome("没听说过「" + name + "」这个人，招募不了。", 0, false)
        if (party.any { it.npcId == npc.id }) return ActionOutcome(
            npc.name + "已经在你的商队里了。", 0, false)
        if (npc.location != state.location) return ActionOutcome(
            npc.name + "现在在" + npc.location + "，不在你所在的" + state.location +
                "，须当面招募。", 0, false)
        if (npc.affinity < MIN_AFFINITY) return ActionOutcome(
            npc.name + "对你好感" + npc.affinity + "（为负），摇头拒绝：" +
                "「咱俩这交情，我可不敢把命押在你的商队上。」先修复关系再来。", 0, false)
        if (npc.wealth > 1000 && npc.occupation.contains("商") && npc.affinity < 30) {
            return ActionOutcome(
                npc.name + "家大业大（财富" + npc.wealth + "），好感" + npc.affinity +
                    "未到30，看不上小商队：「等你做大了再来谈。」", 0, false)
        }
        val estDays = routesFrom(state.location).maxOfOrNull { it.days } ?: 1
        val wage = wagePerDay(npc.occupation)
        val estCommission = wage * estDays
        var deposit = max(1, ceil(estCommission / 2.0).toInt())
        if (npc.affinity >= FRIEND_AFFINITY) deposit = max(1, deposit / 2)
        if (state.silver < deposit) return ActionOutcome(
            "银两不足：招募" + npc.name + "须先付定金" + deposit + "两" +
                "（佣金" + wage + "两/天，预估" + estDays + "天共" + estCommission +
                "两，好感" + npc.affinity + "），你只有" + state.silver + "两。", 0, false)
        state.silver -= deposit
        npc.wealth += deposit
        val member = Member(npc.id, npc.name, sharePercent(npc.occupation),
            wage, deposit, isGuard(npc.occupation))
        saveMembers(state, party + member)
        return ActionOutcome(
            npc.name + "（" + npc.occupation + "，好感" + npc.affinity + "）应下了：" +
                "定金" + deposit + "两已付，佣金" + wage + "两/天，净利润分成" +
                member.sharePercent + "%" + (if (member.guard) "，兼护卫压阵" else "") +
                "。商队现有队友" + (party.size + 1) + "名，用「商队状态」查看、" +
                "「商队组队出发<终点>」出发。", 15, true, -1)
    }

    fun status(state: GameState): ActionOutcome {
        val party = members(state)
        val routes = routesFrom(state.location)
        val routeText = if (routes.isEmpty()) "此地无商队路线，先去有商路的地点。"
        else "本地商路：" + routes.joinToString("；") {
            it.from + "→" + it.to + "（约" + it.days + "天，路况" + roadLabel(it.roadQuality) +
                "，物价档" + it.fromTier + "→" + it.toTier + "）"
        } + "。"
        if (party.isEmpty()) return ActionOutcome(
            "商队尚无队友。在场的人可用「招募商队队友<人名>」招募" +
                "（好感为负拒绝，定金先付）。" + routeText, 0, true)
        val shareSum = party.sumOf { it.sharePercent }
        return ActionOutcome(
            "商队队友" + party.size + "名：" + party.joinToString("；") {
                it.name + "（分成" + it.sharePercent + "%，佣金" + it.wagePerDay +
                    "两/天，定金已付" + it.depositPaid + "两" +
                    (if (it.guard) "，护卫" else "") + "）"
            } + "。玩家分成" + (100 - shareSum) + "%。" + routeText, 0, true)
    }

    fun dissolve(state: GameState): ActionOutcome {
        val party = members(state)
        if (party.isEmpty()) return ActionOutcome("商队本就没有队友，无可解散。", 0, false)
        var depositTotal = 0
        for (member in party) {
            depositTotal += member.depositPaid
            state.people.firstOrNull { it.id == member.npcId }?.let {
                it.affinity = max(-100, it.affinity - 2)
                it.lastMemory = "商队未出发便被解散，定金留下，好感-2"
            }
        }
        saveMembers(state, emptyList())
        return ActionOutcome(
            "商队解散：" + party.joinToString("、") { it.name } +
                "各自散去，已付定金共" + depositTotal + "两不退，众人好感-2。", 10, true, -1)
    }

    // ------------------------------------------------------------ 出发结算

    data class TripEvent(val kind: String, val text: String, val cargoLossPercent: Int,
                         val extraMinutes: Int)

    data class TripResult(
        val events: List<TripEvent>, val grossSilver: Int,
        val travelMinutes: Int, val marketSwingPercent: Int
    )

    /**
     * 纯途中模拟（确定性种子）：按天掷事件，售价因子见类头。
     * [guardCount] 压低劫匪概率；货损按剩余货值百分比累计。
     */
    fun simulateTrip(route: Route, cargoCost: Int, guardCount: Int, seed: Int): TripResult {
        val rng = Random(seed * 1_000_003 + route.from.hashCode() * 31 + route.to.hashCode())
        val banditBase = when (route.roadQuality) { 1 -> 35; 2 -> 25; 3 -> 12; else -> 6 }
        val banditChance = max(2, banditBase - guardCount * 8)
        val events = mutableListOf<TripEvent>()
        var remainPercent = 100
        var extraMinutes = 0
        for (day in 1..route.days) {
            val roll = rng.nextInt(100)
            when {
                roll < banditChance -> {
                    val loss = rng.nextInt(10, 26) - guardCount * 3
                    val realLoss = loss.coerceIn(3, 25)
                    remainPercent = remainPercent * (100 - realLoss) / 100
                    events += TripEvent("劫匪",
                        "第" + day + "天遇劫匪拦路" +
                            (if (guardCount > 0) "，护卫压阵周旋" else "，只能破财免灾") +
                            "，货物损失约" + realLoss + "%。", realLoss, 60)
                    extraMinutes += 60
                }
                roll < banditChance + 20 -> {
                    val loss = rng.nextInt(3, 9)
                    remainPercent = remainPercent * (100 - loss) / 100
                    events += TripEvent("天气",
                        "第" + day + "天天气恶劣，车马难行，货物受潮损耗约" + loss +
                            "%，多耗2个时辰。", loss, 120)
                    extraMinutes += 120
                }
                roll < banditChance + 35 -> {
                    val loss = rng.nextInt(5, 13)
                    remainPercent = remainPercent * (100 - loss) / 100
                    events += TripEvent("货损",
                        "第" + day + "天颠簸货损，碎了约" + loss + "%的货。", loss, 0)
                }
                roll >= 92 -> events += TripEvent("顺遂",
                    "第" + day + "天顺风顺水，脚夫说这趟走得格外顺。", 0, 0)
            }
        }
        val swing = rng.nextInt(-10, 16)
        val factor = 1.0 + (route.toTier - route.fromTier) * 0.18 +
            min(0.30, route.walkMinutes / 6000.0) + swing / 100.0
        val gross = max(0, (cargoCost * remainPercent / 100.0 * factor).roundToInt())
        return TripResult(events, gross, route.walkMinutes + 60 + extraMinutes, swing)
    }

    /**
     * 组队出发：解析「<终点>[投<N>两][带<物品><数量>]」，全门槛校验后
     * 一次结算整趟（耗时走 ActionOutcome.minutesSpent，引擎统一推进时钟）。
     */
    fun depart(state: GameState, arg: String, seed: Int): ActionOutcome {
        val party = members(state)
        if (party.isEmpty()) return ActionOutcome(
            "商队还没有队友，组队出发须先招募：「招募商队队友<在场人名>」" +
                "（好感/定金门槛见招募结果），或自行前往探路。", 0, false)
        val routes = routesFrom(state.location)
        val route = routes.firstOrNull { arg.startsWith(it.to) }
            ?: return ActionOutcome(
                "从" + state.location + "出发的商队路线：" +
                    (if (routes.isEmpty()) "无，此地不是商队起点。"
                     else routes.joinToString("、") { it.to + "（约" + it.days + "天）" }) +
                    "。写法：「商队组队出发<终点>投<银两>两」。", 0, false)
        val absent = party.filter { member ->
            state.people.firstOrNull { it.id == member.npcId }?.location != state.location
        }
        if (absent.isNotEmpty()) return ActionOutcome(
            "队友不在" + state.location + "：" + absent.joinToString("、") { it.name } +
                "，人齐了再出发（或「解散商队」重组）。", 0, false)
        if (state.stamina < 15) return ActionOutcome(
            "体力不足（" + state.stamina + "），先休息进食再带队出发。", 0, false)

        val rest = arg.removePrefix(route.to)
        val investMatch = Regex("投(\\d+)两").find(rest)
        val invest = investMatch?.groupValues?.get(1)?.toIntOrNull()
            ?: min(DEFAULT_INVEST_CAP, max(MIN_INVEST, state.silver / 2))
        if (invest < MIN_INVEST) return ActionOutcome(
            "进货银两太少：至少投" + MIN_INVEST + "两，写法「商队组队出发" +
                route.to + "投50两」。", 0, false)
        if (state.silver < invest) return ActionOutcome(
            "银两不足：进货须投" + invest + "两，你只有" + state.silver +
                "两。少投些或先赚钱。", 0, false)

        // 带货：行囊货物按市价入队，出发即扣行囊。
        var cargoItem = ""; var cargoQty = 0; var cargoValue = 0
        val cargoMatch = Regex("带(.+?)(\\d+)$").find(rest.replace(Regex("投\\d+两"), ""))
        if (cargoMatch != null) {
            cargoItem = cargoMatch.groupValues[1].trim()
            cargoQty = cargoMatch.groupValues[2].toIntOrNull() ?: 0
            val owned = state.inventory[cargoItem] ?: 0
            val price = state.marketPrices[cargoItem]
            if (cargoQty <= 0 || owned < cargoQty) return ActionOutcome(
                "行囊里「" + cargoItem + "」只有" + owned + "份，带不了" + cargoQty + "份。", 0, false)
            if (price == null || price <= 0) return ActionOutcome(
                "「" + cargoItem + "」无市价可估，商队不收此货。", 0, false)
            cargoValue = price * cargoQty
        }

        val cargoCost = invest + cargoValue
        val trip = simulateTrip(route, cargoCost, party.count { it.guard }, seed)

        // 费用：食宿每人每天1两 + 关卡费（路况越差打点越多）。
        val headCount = party.size + 1
        val livingCost = headCount * route.days
        val tollCost = when (route.roadQuality) { 1 -> 6; 2 -> 4; 3 -> 2; else -> 1 } * route.days
        val commissionTotal = party.sumOf { it.wagePerDay * route.days }
        val depositTotal = party.sumOf { it.depositPaid }
        val commissionTail = max(0, commissionTotal - depositTotal)
        val netProfit = trip.grossSilver - cargoCost - livingCost - tollCost - commissionTotal

        // 分账：净利润>0 按分成付队友；佣金尾款照付（售货款优先，
        // 不足从玩家银两补，仍不足则欠付明示+好感/名声代价）。
        val sharePayouts = party.map { member ->
            if (netProfit > 0) netProfit * member.sharePercent / 100 else 0
        }
        val owedToParty = commissionTail + sharePayouts.sum()
        // 总账：可支配现金=售货款+投银后余银；先付食宿关卡，再付队友
        // 尾款与分成；不够则欠付明示，银两永不为负。
        val cashAvailable = trip.grossSilver + (state.silver - invest)
        val totalOut = livingCost + tollCost + owedToParty
        val paidOut = min(totalOut, max(0, cashAvailable))
        val partyPaidTotal = min(owedToParty,
            max(0, paidOut - livingCost - tollCost))
        val shortfall = totalOut - paidOut

        state.silver = max(0, cashAvailable - paidOut)
        if (cargoQty > 0) {
            val left = (state.inventory[cargoItem] ?: 0) - cargoQty
            if (left > 0) state.inventory[cargoItem] = left else state.inventory.remove(cargoItem)
        }
        // 队友落点/入账/好感：按应得比例分实付，欠付则好感跌。
        party.forEachIndexed { idx, member ->
            val npc = state.people.firstOrNull { it.id == member.npcId } ?: return@forEachIndexed
            val owed = max(0, member.wagePerDay * route.days - member.depositPaid) +
                sharePayouts[idx]
            val paid = if (owedToParty > 0)
                partyPaidTotal * owed / owedToParty else 0
            npc.wealth += paid
            npc.location = route.to
            npc.fatigue = min(100, npc.fatigue + route.days * 6)
            npc.affinity = (npc.affinity + when {
                shortfall > 0 -> -5
                sharePayouts[idx] > 0 -> 3
                netProfit <= 0 -> -1
                else -> 1
            }).coerceIn(-100, 100)
            npc.lastMemory = "随商队" + route.from + "→" + route.to +
                "，分得" + paid + "两（佣金尾款+分成）"
        }
        if (shortfall > 0) state.reputation = max(0, state.reputation - 3)
        state.location = route.to
        state.lastTravelMode = "商队"
        saveMembers(state, emptyList())   // 抵达分账后解散

        val eventText = if (trip.events.isEmpty()) "途中无事。"
            else trip.events.joinToString("\n") { it.text }
        val cargoText = if (cargoQty > 0)
            "，另带" + cargoItem + cargoQty + "份（市价" + cargoValue + "两）" else ""
        val profitText = if (netProfit > 0)
            "净利润" + netProfit + "两，按分成付队友共" + sharePayouts.sum() +
                "两，你留" + (netProfit - sharePayouts.sum()) + "两。"
            else "这趟亏了" + (-netProfit) + "两（亏损由出资的你承担，佣金照付）。"
        val shortfallText = if (shortfall > 0)
            "\n售货款与你的银两不够付清，尚欠队友" + shortfall +
                "两，众人好感-5、你的名声-3。" else ""
        val message = "商队出发：" + route.from + "→" + route.to + "，队友" +
            party.joinToString("、") { it.name } + "，投银进货" + invest + "两" +
            cargoText + "，约" + route.days + "天（路况" + roadLabel(route.roadQuality) +
            "，物价档" + route.fromTier + "→" + route.toTier + "）。\n" + eventText +
            "\n抵达" + route.to + "售货得" + trip.grossSilver + "两（市况" +
            (if (trip.marketSwingPercent >= 0) "+" else "") + trip.marketSwingPercent +
            "%），食宿" + livingCost + "两、关卡" + tollCost + "两、佣金共" +
            commissionTotal + "两（定金已付" + depositTotal + "两，尾款" +
            commissionTail + "两）。" + profitText + "你现有银两" + state.silver +
            "两。商队就地解散。" + shortfallText
        state.journal.add(0, "商队" + route.from + "→" + route.to + "抵达分账，净利润" +
            netProfit + "两，商队解散。")
        return ActionOutcome(message, trip.travelMinutes, true,
            -min(30, route.days * 8))
    }

    fun roadLabel(quality: Int): String = when (quality) {
        1 -> "险"; 2 -> "差"; 3 -> "平"; else -> "官道"
    }
}
