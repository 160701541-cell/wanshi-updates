package com.wanshi.game

/**
 * 施工线14 经济市场交易深化（在 Economy/RegionalMarkets/ActionRules.settleTrade 之上）。
 *
 * 现有缺口：单笔买卖已守恒，但没有批量价、摆摊、收购订单、
 * 交易税费与玩家交易对市价的冲击——玩家只能当顾客，不能当商贩，
 * 大宗贩运与单件同价，倾销不压价。
 *
 * 本模块只用既有 GameState 字段（silver/inventory/marketStock/
 * marketPrices/journal/guildMember/location/hour），不改存档结构：
 * - 批量折扣：买入数量分档让利，商会会员额外让利，总折扣封顶，
 *   折后单价仍过 PriceGuard 钳制，防刷银。
 * - 摆摊：集市/城镇白天摆摊，按区域收购价上浮出售给过路客，
 *   需求量由库存压力与时辰决定，扣摊位税；货与银等额移动，
 *   卖出量进 marketStock（倾销压后续价）。
 * - 收购订单：商会/城镇每日确定性订单（品类、数量、溢价），
 *   交货等额结算，订单完成量进 marketStock。
 * - 价格冲击：大宗交易后按量微调 marketPrices，钳制 [base/2, base*2]。
 * 所有结算先校验后动账，拒绝不扣资源；数量 1..99 与既有口径一致。
 *
 * economy-0044 双边记账：摆摊/订单原为 silver+= 无付款方铸币、摊位税
 * 蒸发。现付款方=当地商铺店主（无店取最富商贩，同 Professions 时薪
 * 付款方先例），摆摊散客现钱封顶成交量、订单商会周转兜底、税入店主，
 * Δ(玩家银+ΣNPC财富)=0、货进对口库存，不铸币不蒸发。
 */
object MarketTrade {
    const val MAX_QTY = 99
    const val STALL_TAX_PERCENT = 3
    const val ORDER_PREMIUM_PERCENT = 15
    private val stallLocations = setOf("集市", "柳溪镇", "青河县", "临江府", "东海渔港", "北境边塞", "南疆药谷")

    /** 批量买入折扣%：10+ 让3，30+ 让6，60+ 让10；商会再让2；封顶12。 */
    fun bulkDiscountPercent(state: GameState, quantity: Int): Int {
        var pct = when {
            quantity >= 60 -> 10
            quantity >= 30 -> 6
            quantity >= 10 -> 3
            else -> 0
        }
        if (state.guildMember && quantity >= 10) pct += 2
        return pct.coerceIn(0, 12)
    }

    /** 折后批量单价：过 PriceGuard 钳制，永不低于基础价一半。 */
    fun bulkUnitPrice(state: GameState, definition: ItemDefinition, quantity: Int): Int {
        val regional = RegionalMarkets.regionalPrice(
            state, state.location, definition,
            state.marketStock[definition.name] ?: 0
        )
        val bargained = Skills.buyUnitPrice(state, regional)
        val discounted = bargained.toLong() * (100 - bulkDiscountPercent(state, quantity)) / 100
        return PriceGuard.clampUnitPrice(discounted, definition.basePrice)
    }

    /**
     * 价格冲击：成交量越大市价移动越多（买入抬价、卖出压价），
     * 每 10 件移动约 1%，单次封顶 5%，结果钳制防爆价/归零。
     */
    fun applyPriceImpact(state: GameState, definition: ItemDefinition, quantity: Int, buying: Boolean) {
        val move = (quantity / 10).coerceIn(0, 5)
        if (move == 0) return
        val current = state.marketPrices[definition.name] ?: definition.basePrice
        val percent = if (buying) 100 + move else 100 - move
        state.marketPrices[definition.name] =
            PriceGuard.clampUnitPrice(current.toLong() * percent / 100, definition.basePrice)
    }

    /** 当地付款方：商铺店主优先，无店取最富商贩（时薪付款方同口径）。 */
    private fun counterparty(state: GameState): PersonState? {
        val shop = ActionRules.shops[state.location]
        if (shop != null) {
            state.people.firstOrNull { it.id == shop.merchantId }?.let { return it }
        }
        return state.people.filter { it.occupation.contains("商贩") }
            .maxByOrNull { it.wealth }
    }

    /** 货入对口库存：有商铺进该店库存（专科 key），无店进集市库存。 */
    private fun stockIn(state: GameState, item: String, quantity: Int) {
        val shop = ActionRules.shops[state.location]
        if (shop != null) ActionRules.changeShopStock(state, shop, item, quantity)
        else state.marketStock[item] =
            (state.marketStock[item] ?: 0).coerceAtLeast(0) + quantity
    }

    /** 摆摊需求量：白天客流、库存越堆需求越低，确定性无随机。 */
    fun stallDemand(state: GameState, definition: ItemDefinition): Int {
        if (state.location !in stallLocations || state.hour !in 6..18) return 0
        val stock = state.marketStock[definition.name] ?: 0
        val base = when (state.hour) {
            in 8..11, in 14..17 -> 8
            else -> 4
        }
        return (base + RegionalMarkets.stockPressurePercent(stock) / 10).coerceIn(0, 12)
    }

    /**
     * 摆摊出售：单价=区域收购价上浮20%（零售），扣3%摊位税，
     * 实际成交量=min(持有, 需求, 请求量)。银/货/marketStock 等额移动。
     */
    fun stallSell(state: GameState, item: String, quantity: Int): ActionOutcome {
        val definition = ItemCatalog.find(item)
        if (definition == null || !definition.tradable || quantity !in 1..MAX_QTY) {
            return ActionOutcome("摆摊商品或数量无效，数量为1至99。", 0, false)
        }
        if (state.location !in stallLocations) {
            return ActionOutcome("这里人流太少摆不了摊，去集市或城镇。", 0, false)
        }
        if (state.hour !in 6..18) return ActionOutcome("夜里收摊了，白天再摆。", 0, false)
        val owned = (state.inventory[item] ?: 0).coerceAtLeast(0)
        if (owned <= 0) return ActionOutcome("你没有" + item + "可摆摊出售。", 0, false)
        val demand = stallDemand(state, definition)
        if (demand <= 0) return ActionOutcome("今日" + item + "行情冷清，无人问津（库存已堆高）。", 0, false)
        val unit = PriceGuard.clampUnitPrice(
            RegionalMarkets.sellPriceAt(state, state.location, definition).toLong() * 120 / 100,
            definition.basePrice
        )
        // 散客现钱封顶：买家付不起整批就少卖，付不起一件拒卖不扣货。
        val buyer = counterparty(state)
            ?: return ActionOutcome("今日无人带现钱逛摊，摆摊无从成交。", 0, false)
        val affordable = buyer.wealth.coerceAtLeast(0) / unit
        if (affordable <= 0) {
            return ActionOutcome("逛摊的人手头现钱不足，收不起" + item + "。", 0, false)
        }
        val sold = minOf(quantity, owned, demand, affordable)
        val gross = unit.toLong() * sold
        if (!PriceGuard.totalFitsInt(gross)) return ActionOutcome("这批货总价超出可结算上限。", 0, false)
        val tax = (gross * STALL_TAX_PERCENT / 100).toInt()
        val net = gross.toInt() - tax
        // 双边记账：买家付 gross，玩家得 net，摊位税入当地店主
        // （买家即店主时等效只付 net），Σ银两恒定不铸币不蒸发。
        buyer.wealth -= gross.toInt()
        state.inventory[item] = owned - sold
        state.silver += net
        val taxHolder = ActionRules.shops[state.location]
            ?.let { shop -> state.people.firstOrNull { it.id == shop.merchantId } }
            ?: buyer
        taxHolder.wealth += tax
        stockIn(state, item, sold)
        applyPriceImpact(state, definition, sold, buying = false)
        state.journal.add(0, "在" + state.location + "摆摊卖出" + item + sold + "份，净收入" + net + "两（摊位税" + tax + "两）。")
        trimJournal(state)
        return ActionOutcome(
            "摆摊卖出" + item + "×" + sold + "，单价" + unit + "两，扣摊位税" + tax +
                "两，净收入" + net + "两。" + Skills.gainText(state, Skills.TRADE, 1),
            60 + sold * 2, true, -5
        )
    }

    /** 每日收购订单：按绝对日确定性轮换品类，商会会员溢价更高。 */
    data class Order(val item: String, val quantity: Int, val unitPrice: Int)

    fun dailyOrder(state: GameState): Order? {
        val candidates = listOf("白米", "木料", "止血散", "食盐", "兽皮", "铁矿石")
        val day = Relationships.absoluteDay(state)
        val name = candidates[((day % candidates.size) + candidates.size).toInt() % candidates.size]
        val definition = ItemCatalog.find(name) ?: return null
        val premium = ORDER_PREMIUM_PERCENT + if (state.guildMember) 5 else 0
        val unit = PriceGuard.clampUnitPrice(
            RegionalMarkets.sellPriceAt(state, state.location, definition).toLong() * (100 + premium) / 100,
            definition.basePrice
        )
        return Order(name, 10 + (day % 3).toInt() * 5, unit)
    }

    fun orderText(state: GameState): String {
        val order = dailyOrder(state) ?: return "今日无收购订单。"
        return "今日收购订单：" + order.item + "×" + order.quantity + "，单价" + order.unitPrice +
            "两（溢价收购）。输入「交订单」交货。"
    }

    /** 交订单：持有不足拒绝不扣；足量等额结算，货进 marketStock。 */
    fun fulfillOrder(state: GameState): ActionOutcome {
        if (state.location !in stallLocations) {
            return ActionOutcome("收购订单只在集市城镇交货。", 0, false)
        }
        val order = dailyOrder(state) ?: return ActionOutcome("今日无收购订单。", 0, false)
        val owned = (state.inventory[order.item] ?: 0).coerceAtLeast(0)
        if (owned < order.quantity) {
            return ActionOutcome(
                "订单需" + order.item + "×" + order.quantity + "，你只有" + owned + "份。", 0, false)
        }
        val totalLong = order.unitPrice.toLong() * order.quantity
        if (!PriceGuard.totalFitsInt(totalLong)) return ActionOutcome("订单总价超出可结算上限。", 0, false)
        val total = totalLong.toInt()
        // 收购方双边记账：当地店主现钱不足由商会最富商贩周转兜底，
        // 全池付不起拒单不扣货（同 settleTrade 商家现钱门禁口径）。
        val local = counterparty(state)
        val payer = when {
            local != null && local.wealth >= total -> local
            else -> state.people.filter { it.occupation.contains("商贩") }
                .maxByOrNull { it.wealth }?.takeIf { it.wealth >= total }
        } ?: return ActionOutcome(
            "收购方手头现钱不足，暂时收不起这批" + order.item + "，明日再来。", 0, false)
        val definition = ItemCatalog.find(order.item)!!
        payer.wealth -= total
        state.inventory[order.item] = owned - order.quantity
        state.silver += total
        stockIn(state, order.item, order.quantity)
        applyPriceImpact(state, definition, order.quantity, buying = false)
        state.journal.add(0, "交收购订单" + order.item + order.quantity + "份，收入" + total + "两。")
        trimJournal(state)
        return ActionOutcome(
            "交订单成功：" + order.item + "×" + order.quantity + "，收入" + total + "两。" +
                Skills.gainText(state, Skills.TRADE, 2),
            30, true, -3
        )
    }

    fun isMarketTradeCommand(input: String): Boolean =
        listOf("摆摊", "收购订单", "交订单", "批量价").any { input.contains(it) }

    fun command(state: GameState, input: String): ActionOutcome = when {
        input.contains("交订单") -> fulfillOrder(state)
        input.contains("收购订单") -> ActionOutcome(orderText(state), 0, true)
        input.contains("摆摊") -> {
            val match = Regex("摆摊\\s*(?:卖)?\\s*(.+?)\\s*(\\d+)$").find(input.trim())
            if (match == null) ActionOutcome("用法：「摆摊白米10」。\n" + orderText(state), 0, true)
            else stallSell(state, match.groupValues[1].trim(),
                match.groupValues[2].toIntOrNull() ?: 0)
        }
        input.contains("批量价") -> {
            val match = Regex("批量价\\s*(.+?)\\s*(\\d+)$").find(input.trim())
            val definition = match?.let { ItemCatalog.find(it.groupValues[1].trim()) }
            val qty = match?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (definition == null || qty !in 1..MAX_QTY) {
                ActionOutcome("用法：「批量价白米30」。", 0, true)
            } else {
                val unit = bulkUnitPrice(state, definition, qty)
                ActionOutcome(
                    definition.name + "批量" + qty + "份单价" + unit + "两（折扣" +
                        bulkDiscountPercent(state, qty) + "%），共" + unit.toLong() * qty + "两。",
                    0, true
                )
            }
        }
        else -> ActionOutcome(orderText(state), 0, true)
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
