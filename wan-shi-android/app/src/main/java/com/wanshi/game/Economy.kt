package com.wanshi.game

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * P4.16 市场经济深化（在区域价差/产业链/季节价格/资产守恒之上）。
 *
 * 供需定价：库存、产能、季节、战争饥荒隐患冲击共同决定价格
 * 系数，价格有界 [基础价/2, 基础价*3] 防刷；官府平准仓在
 * 饥荒隐患高时压粮价。商路利润 = 区域价差 - 运输成本/损耗。
 * 商会行会：入会享进货折扣与商路情报。钱庄借贷：利息按日
 * 累计、抵押物、逾期罚息、破产清算与赈济。雇工工价、田产
 * 房产买卖租赁、地租日结。物价指数每日采样，通胀通缩有界。
 * 盐铁专卖：私售盐铁被官府查没罚款；走私黑市高收益高风险。
 * NPC 商人按利润自主定价（引擎框架，利润率有界）。
 * 所有交易先校验后结算、资产守恒，拒绝不扣资源。
 */
object Economy {
    const val LOAN_DAILY_RATE_PERMILLE = 3 // 日息 0.3%
    const val LOAN_LIMIT = 500
    const val HOUSE_PRICE = 300
    const val FIELD_PRICE = 150
    const val HOUSE_RENT_DAILY = 2
    const val FIELD_RENT_DAILY = 1
    const val WORKER_WAGE = 8
    const val GUILD_FEE = 50

    /**
     * E29 库存连续曲线（替代旧阶梯分档，跨档不再跳价）：
     * percent = 100 * ((目标库存+4)/(库存+4))^0.35，单调平滑。
     * 锚点对照旧档：库存0→162%(旧160) 2→141 5→122(旧130)
     * 10→105(旧110) 12→100 25→81(旧90) 40→70(旧75)。
     */
    fun stockPercent(stock: Int): Int =
        (100.0 * ((12.0 + 4.0) / (stock.coerceAtLeast(0) + 4.0)).pow(0.35))
            .roundToInt().coerceIn(50, 200)

    /** 供需价格系数（%）：库存低/隐患高/冬季涨价，库存高跌价。 */
    fun supplyDemandPercent(state: GameState, itemName: String): Int {
        val stock = state.marketStock[itemName] ?: 10
        var percent = stockPercent(stock)
        if (itemName == "白米" || itemName == "糙米") {
            percent += state.hazardFamine / 2
            if (state.month in 11..12 || state.month == 1) percent += 15
            // 官府平准仓：官府态度好且仓里真有粮才压粮价；
            // 仓空压价失效，实际扣粮在 AncientVillage 结算。
            if ((state.factionStanding["官府"] ?: 0) >= 10 &&
                state.hazardFamine >= 50 &&
                AncientVillage.canSuppressPrice(state)) {
                percent = minOf(percent, 140)
            }
        }
        if (state.warUntilDay >= Relationships.absoluteDay(state)) {
            percent += 25
        }
        // 势力关系后果：互市/坊市敌对商队绕道涨价，通商结盟降价。
        percent += Diplomacy.tradePercent(state)
        return percent.coerceIn(50, 300)
    }

    fun dynamicPrice(state: GameState, itemName: String): Int {
        val base = ItemCatalog.all.firstOrNull { it.name == itemName }
            ?.basePrice ?: return 0
        // Long 中间量：上品 base=10亿，base*300 的 Int 乘法回绕倒挂钳制。
        // boundary-fix B2 同类：base<=0 时上限 base*3<=0<下限 1 空区间闪退，
        // 上限恒不低于下限（与 PriceGuard.clampUnitPrice 同口径）。
        val floor = maxOf(1, base / 2).toLong()
        val ceiling = maxOf(floor,
            (base.toLong() * 3).coerceAtMost(Int.MAX_VALUE.toLong()))
        return (base.toLong() * supplyDemandPercent(state, itemName) / 100)
            .coerceIn(floor, ceiling)
            .toInt()
    }

    /** 商路利润：两地价差扣运输成本与损耗（每百里）。 */
    fun tradeRouteProfit(
        state: GameState, itemName: String,
        fromPrice: Int, toPrice: Int, distanceLi: Int
    ): Int {
        val transport = distanceLi / 50 + 1
        val spoilage = toPrice / 10
        return toPrice - fromPrice - transport - spoilage
    }

    /** NPC 商人定价：成本加利润率，利润率随关系与商会身份浮动。 */
    fun merchantPrice(state: GameState, itemName: String, affinity: Int): Int {
        val dynamic = dynamicPrice(state, itemName)
        var margin = 20 - affinity / 10
        if (state.guildMember) margin -= 5
        return (dynamic.toLong() * (100 + margin.coerceIn(0, 40)) / 100)
            .coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** 物价指数：主要商品动态价/基础价均值，100 为平价。 */
    fun priceIndex(state: GameState): Int {
        val samples = listOf("白米", "糙米", "木料", "止血散", "食盐")
        var total = 0; var count = 0
        samples.forEach { name ->
            val base = ItemCatalog.all.firstOrNull { it.name == name }
                ?.basePrice ?: return@forEach
            total += dynamicPrice(state, name) * 100 / base
            count++
        }
        return if (count == 0) 100 else total / count
    }

    fun summary(state: GameState): String {
        val index = priceIndex(state)
        val trend = when {
            state.priceIndexHistory.size < 2 -> "走势未明"
            index > state.priceIndexHistory.last() + 3 -> "物价上涨（通胀）"
            index < state.priceIndexHistory.last() - 3 -> "物价回落（通缩）"
            else -> "物价平稳"
        }
        val loan = if (state.loanSilver > 0) {
            "钱庄欠款" + state.loanSilver + "两（日息0.3%）"
        } else "无钱庄欠款"
        val property = if (state.properties.isEmpty()) "无田产房产"
        else "田产房产：" + state.properties.joinToString("、")
        val guild = if (state.guildMember) "商会会员" else "未入商会"
        return "物价指数" + index + "（" + trend + "）· 白米动态价" +
            dynamicPrice(state, "白米") + "两 · " + loan + " · " +
            property + " · " + guild + " · " + Diplomacy.tradeText(state)
    }

    fun isEconomyCommand(input: String): Boolean =
        listOf("钱庄", "借贷", "借款", "还贷", "买田", "买房", "租房",
            "收租", "商会", "走私", "黑市", "雇工", "物价", "盐铁")
            .any { input.contains(it) }

    fun command(state: GameState, input: String): ActionOutcome = when {
        input.contains("物价") -> ActionOutcome(summary(state), 0, true)
        input.contains("还贷") -> repayLoan(state)
        input.contains("借贷") || input.contains("借款") ||
            input.contains("钱庄") -> borrow(state, input)
        input.contains("买田") -> buyProperty(state, "田产", FIELD_PRICE)
        input.contains("买房") -> buyProperty(state, "房产", HOUSE_PRICE)
        input.contains("租房") -> rentHouse(state)
        input.contains("收租") -> collectRent(state)
        input.contains("商会") -> joinGuild(state)
        input.contains("走私") || input.contains("黑市") -> smuggle(state)
        input.contains("雇工") -> hireWorker(state)
        input.contains("盐铁") -> ActionOutcome(
            "盐铁为官府专卖，私售盐铁将被查没罚款；商会会员可凭引票合法经营。",
            0, true
        )
        else -> ActionOutcome(summary(state), 0, true)
    }

    private fun parseAmount(input: String, default: Int): Int =
        Regex("\\d+").find(input)?.value?.toIntOrNull() ?: default

    private fun borrow(state: GameState, input: String): ActionOutcome {
        if (state.location !in setOf("柳溪镇", "青河县", "临江府", "集市")) {
            return ActionOutcome("钱庄只在城镇集市有分号。", 0, false)
        }
        val amount = parseAmount(input, 100)
        if (amount <= 0 || state.loanSilver + amount > LOAN_LIMIT) {
            return ActionOutcome(
                "钱庄借贷上限" + LOAN_LIMIT + "两，你已欠" + state.loanSilver + "两。",
                0, false
            )
        }
        // 抵押：需有田产房产或贵重物品，否则额度减半。
        val hasCollateral = state.properties.isNotEmpty() ||
            state.inventory.any { (name, count) ->
                count > 0 && (ItemCatalog.all.firstOrNull { it.name == name }
                    ?.basePrice ?: 0) >= 50
            }
        if (!hasCollateral && state.loanSilver + amount > LOAN_LIMIT / 2) {
            return ActionOutcome(
                "无抵押借贷上限" + (LOAN_LIMIT / 2) + "两，先置田产房产或备贵重抵押物。",
                0, false
            )
        }
        state.loanSilver += amount
        state.silver += amount
        if (state.loanDay < 0) state.loanDay = Relationships.absoluteDay(state)
        return ActionOutcome(
            "钱庄借贷" + amount + "两到手，日息0.3%，欠款共" +
                state.loanSilver + "两。逾期罚息，破产将清算田产。",
            60, true, -5
        )
    }

    private fun repayLoan(state: GameState): ActionOutcome {
        if (state.loanSilver <= 0) return ActionOutcome("你无钱庄欠款。", 0, false)
        val pay = minOf(state.silver, state.loanSilver)
        if (pay <= 0) return ActionOutcome("你身无分文，无力还贷。", 0, false)
        state.silver -= pay
        state.loanSilver -= pay
        if (state.loanSilver == 0) state.loanDay = -1
        return ActionOutcome(
            "还贷" + pay + "两，剩余欠款" + state.loanSilver + "两。",
            30, true, -3
        )
    }

    private fun buyProperty(state: GameState, kind: String, price: Int): ActionOutcome {
        if (kind in state.properties) {
            return ActionOutcome("你已有" + kind + "，暂不可重复购置。", 0, false)
        }
        if (state.silver < price) {
            return ActionOutcome(
                kind + "售价" + price + "两，你只有" + state.silver + "两。",
                0, false
            )
        }
        state.silver -= price
        state.properties.add(kind)
        state.journal.add(0, "购置" + kind + "，花银" + price + "两。")
        trimJournal(state)
        return ActionOutcome(
            "你购置" + kind + "一处，花银" + price + "两。此后可收租，" +
                "亦可作钱庄抵押。",
            180, true, -10
        )
    }

    private fun rentHouse(state: GameState): ActionOutcome {
        if ("房产" in state.properties) {
            return ActionOutcome("你已有房产，不必租房。", 0, false)
        }
        if (state.silver < 10) return ActionOutcome("租房需先付押金租金 10 两。", 0, false)
        state.silver -= 10
        state.rentUntilDay = Relationships.absoluteDay(state) + 30
        return ActionOutcome("你租下民房一间，租期一月，押金租金 10 两。", 60, true, -5)
    }

    fun dailyRentIncome(state: GameState): Int =
        (if ("房产" in state.properties) HOUSE_RENT_DAILY else 0) +
            (if ("田产" in state.properties) FIELD_RENT_DAILY else 0)

    // 租金由 settleDay 每日自动入账，手动只查询不发银，防双收。
    // rentCollectDay 字段保留不删（存档兼容），不再写入。
    private fun collectRent(state: GameState): ActionOutcome {
        val income = dailyRentIncome(state)
        if (income <= 0) return ActionOutcome("你无田产房产，无租可收。", 0, false)
        return ActionOutcome(
            "田产房产租金每日" + income + "两，已自动入账，无需手动收取。", 0, true)
    }

    private fun joinGuild(state: GameState): ActionOutcome {
        if (state.guildMember) {
            return ActionOutcome("你已是商会会员，进货享折扣、盐铁可凭引票经营。", 0, false)
        }
        if (state.silver < GUILD_FEE) {
            return ActionOutcome("入商会需会费" + GUILD_FEE + "两。", 0, false)
        }
        state.silver -= GUILD_FEE
        state.guildMember = true
        return ActionOutcome(
            "你缴纳会费加入商会：进货折扣、商路情报、盐铁引票皆可享。",
            120, true, -8
        )
    }

    private fun smuggle(state: GameState): ActionOutcome {
        val salt = state.inventory["食盐"] ?: 0
        if (salt < 5) {
            return ActionOutcome("走私黑市需私盐至少 5 份作货。", 0, false)
        }
        // 确定性风险：治安越高越易被查，商会身份降低风险。
        val risk = (state.townSecurity / 2 -
            if (state.guildMember) 15 else 0).coerceIn(5, 60)
        val roll = ((state.name.hashCode() * 7 +
            Relationships.absoluteDay(state).toInt() * 31) % 100 + 100) % 100
        state.inventory["食盐"] = salt - 5
        return if (roll < risk) {
            val fine = minOf(state.silver, 50)
            state.silver -= fine
            state.factionStanding["官府"] =
                ((state.factionStanding["官府"] ?: 0) - 10).coerceAtLeast(-50)
            ActionOutcome(
                "走私被官府查获，私盐没收，罚款" + fine + "两，官府态度大跌。",
                180, false, -20
            )
        } else {
            val gain = 5 * dynamicPrice(state, "食盐") * 2
            state.silver += gain
            ActionOutcome(
                "黑市出手私盐，得银" + gain + "两。刀口舔血，见好就收。",
                180, true, -15
            )
        }
    }

    private fun hireWorker(state: GameState): ActionOutcome {
        if (state.silver < WORKER_WAGE) {
            return ActionOutcome("雇工工价每日" + WORKER_WAGE + "两，你银钱不足。", 0, false)
        }
        val today = Relationships.absoluteDay(state)
        if (state.hireDay == today) {
            return ActionOutcome("今日已雇工，明日再雇。", 0, false)
        }
        state.hireDay = today
        state.silver -= WORKER_WAGE
        val produced = if (state.location.contains("田") ||
            state.location == "柳溪镇") "糙米" else "木料"
        // 雇工产出饱和(1567):脏档产出MAX再+3回绕为负,
        // 付工价8却产出反消失;饱和于MAX,正常值与负脏值逐值不变。
        val ownedProduced = state.inventory[produced] ?: 0
        state.inventory[produced] =
            if (ownedProduced > Int.MAX_VALUE - 3) Int.MAX_VALUE
            else ownedProduced + 3
        return ActionOutcome(
            "雇工一日，工价" + WORKER_WAGE + "两，产出" + produced + "×3。",
            360, true, -10
        )
    }

    /**
     * 每日经济结算：借贷利息、租金收入自动入账（有田产房产）、
     * 物价指数采样（保留 30 日）、破产清算与赈济。
     */
    fun settleDay(state: GameState): List<String> {
        val entries = mutableListOf<String>()
        if (state.loanSilver > 0) {
            val interest = maxOf(1,
                (state.loanSilver * LOAN_DAILY_RATE_PERMILLE + 999) / 1000)
            state.loanSilver += interest
            if (state.loanSilver > LOAN_LIMIT * 2) {
                // 破产清算：田产房产抵债，余债免除，声望受损。
                val seized = state.properties.toList()
                state.properties.clear()
                state.loanSilver = 0
                state.loanDay = -1
                state.jianghuReputation =
                    (state.jianghuReputation - 10).coerceAtLeast(0)
                entries.add("破产清算：钱庄欠款滚至无力偿还，" +
                    if (seized.isEmpty()) "家产抵债，官府赈济免余债。"
                    else seized.joinToString("、") + "被钱庄收走抵债，余债免除。")
            }
        }
        val rent = dailyRentIncome(state)
        if (rent > 0) state.silver += rent
        state.priceIndexHistory.add(priceIndex(state))
        while (state.priceIndexHistory.size > 30) {
            state.priceIndexHistory.removeAt(0)
        }
        return entries
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}

/**
 * E29 缺货平滑定价。公式与参数源自 TradeCraftSimulation
 * (drevendev/trade_simulation, MIT License, Copyright 2026 Dreven)：
 * 压力 = 0.65×超额比 + 0.35×库存缺口比，log 空间调价，
 * 单 tick 步长钳制 ±0.18，价格钳制 [base/2, base×3]（万世口径）。
 * 纯函数无随机源：同输入重跑逐位一致（种子确定性）。
 * 每日顺序：先按现价成交（traded=min(需求,供给+库存)，守恒扣库存）
 * -> 记缺货率 EMA -> 调价供明日。需求/供给均为引擎量，模型不参与。
 */
object MarketPricing {
    const val W_SHORTAGE = 0.65
    const val W_INVENTORY = 0.35
    const val SPEED = 0.12
    const val MAX_LOG_STEP = 0.18
    const val TARGET_COVERAGE = 1.0
    /** 缺货率期望 EMA 平滑系数（上游 alpha=0.25）。 */
    const val SHORTAGE_EMA_ALPHA = 0.25

    /**
     * 一次调价。[stock] 为成交后剩余库存。空市（需求=供给=0）不动价；
     * base<=0 坏数据原样返回，永不抛错。
     */
    fun reprice(
        price: Double, base: Int, demand: Double, supply: Double, stock: Double
    ): Double {
        if (base <= 0 || (demand <= 0.0 && supply <= 0.0)) return price
        val d = demand.coerceAtLeast(0.0)
        val s = supply.coerceAtLeast(0.0)
        val excess = ((d - s) / maxOf(d + s, 1e-9)).coerceIn(-1.0, 1.0)
        val gap = ((TARGET_COVERAGE - stock.coerceAtLeast(0.0) / maxOf(d, 1e-9)) /
            TARGET_COVERAGE).coerceIn(-1.0, 1.0)
        val step = (SPEED * (W_SHORTAGE * excess + W_INVENTORY * gap))
            .coerceIn(-MAX_LOG_STEP, MAX_LOG_STEP)
        return (price * exp(step)).coerceIn(base / 2.0, base * 3.0)
    }

    /** 缺货率：需求未被成交满足的比例；需求为 0 时为 0。 */
    fun shortageRate(demand: Double, traded: Double): Double =
        if (demand <= 0.0) 0.0
        else ((demand - traded.coerceAtLeast(0.0)) / demand).coerceIn(0.0, 1.0)

    /**
     * 缺货率 EMA 更新（千分比 Int 存储，进存档 marketShortagePermille，
     * 旧存档缺失=0）。ema' = ema + alpha×(今日缺货率-ema)。
     */
    fun updateShortageEmaPermille(oldPermille: Int, demand: Double, traded: Double): Int {
        val old = oldPermille.coerceIn(0, 1000) / 1000.0
        val next = old + SHORTAGE_EMA_ALPHA * (shortageRate(demand, traded) - old)
        return (next * 1000.0).roundToInt().coerceIn(0, 1000)
    }
}
