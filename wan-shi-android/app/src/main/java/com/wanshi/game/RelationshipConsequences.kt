package com.wanshi.game

import kotlin.math.min

/**
 * P1.4 关系后果：P1.1 四维关系真正影响玩法。
 *
 * - 交谈意愿与敏感话题门槛由 [NpcWillingness] 读信任/怨恨判定，
 *   拒绝原因可追溯（信任不足 / 心怀怨恨 / 疲劳 / 心情低落）。
 * - 赊账：商人信任达标才可赊购，额度随信任增长且有上限；债务
 *   记录在 [GameState.npcDebts] 并随存档持久化，还清才涨信任，
 *   部分还款重复提交不能刷关系。赊购与 P0.4 买卖一样先校验后
 *   结算：库存、行囊、债务严格对应，拒绝不扣任何资源。
 * - 活计/帮忙：关系达标解锁向 NPC 讨活计（耗时耗体力、工钱由
 *   NPC 资财支付）与请其帮忙指点；每位 NPC 每天至多一次，
 *   [GameState.npcFavorDays] 持久化防刷。
 */
object RelationshipConsequences {
    const val CREDIT_MIN_TRUST = 30
    const val CREDIT_CAP = 100
    const val CREDIT_MAX_RESENTMENT = 30
    const val WORK_MIN_TRUST = 15
    const val WORK_MIN_CLOSENESS = 20
    const val HELP_MIN_TRUST = 35
    const val HELP_MIN_CLOSENESS = 40
    const val FAVOR_MAX_RESENTMENT = 40
    const val WORK_MINUTES = 120
    const val WORK_STAMINA_COST = 15
    const val HELP_MINUTES = 60

    enum class Kind { CREDIT_BUY, REPAY_CREDIT, WORK, HELP }

    data class Command(
        val kind: Kind,
        val personName: String = "",
        val item: String = "",
        val quantity: Int = 0
    )

    private val creditRegex = Regex("^赊(?:购|账买|买)?\\s*(.+?)\\s*(\\d+)$")

    /** Parse P1.4 commands; syntax only, no state is touched here. */
    fun findCommand(state: GameState, input: String): Command? {
        creditRegex.find(input)?.let { match ->
            return Command(
                Kind.CREDIT_BUY,
                item = match.groupValues[1].trim(),
                quantity = match.groupValues[2].toIntOrNull() ?: 0
            )
        }
        val named = state.people.firstOrNull { input.contains(it.name) }
        return when {
            input.contains("还赊账") || input.contains("还账") ->
                Command(Kind.REPAY_CREDIT, personName = named?.name ?: "")
            listOf("讨活计", "接活计", "找活计", "做工", "打工").any { input.contains(it) } ->
                Command(Kind.WORK, personName = named?.name ?: "")
            (input.contains("请") && input.contains("帮忙")) || input.contains("求助") ->
                Command(Kind.HELP, personName = named?.name ?: "")
            else -> null
        }
    }

    fun perform(state: GameState, command: Command): ActionOutcome = when (command.kind) {
        Kind.CREDIT_BUY -> settleCreditPurchase(state, command.item, command.quantity)
        Kind.REPAY_CREDIT -> repayCredit(state, command.personName)
        Kind.WORK -> takeWork(state, command.personName)
        Kind.HELP -> askHelp(state, command.personName)
    }

    /** Credit limit a merchant extends at [trust]; 0 below the gate. */
    fun creditLimit(trust: Int): Int =
        if (trust < CREDIT_MIN_TRUST) 0 else min(CREDIT_CAP, trust * 2)

    fun debtTo(state: GameState, personId: String): Int =
        (state.npcDebts[personId] ?: 0).coerceAtLeast(0)

    // ---- 赊账 ----------------------------------------------------------

    /**
     * Buy on credit at the current shop. Validates shop, hours, merchant
     * presence, stock and the relationship gate before settling; a
     * rejection mutates nothing. On success stock/inventory/debt move
     * by matching amounts and no silver changes hands until repayment.
     */
    fun settleCreditPurchase(state: GameState, item: String, quantity: Int): ActionOutcome {
        val shop = ActionRules.shops[state.location]
            ?: return reject("这里没有对外营业的商铺，无处赊账。可交易地点：集市、医馆、作坊、书斋、静室、修仙坊市。")
        val merchant = state.people.firstOrNull { it.id == shop.merchantId }
            ?: return reject("店主不在店内，暂时无法赊账。")
        if (state.hour !in shop.openHours)
            return reject(merchant.name + "此时已经歇业，营业时间为" + shop.hoursText + "。")
        if (ActionRules.scheduledLocation(merchant, state.hour) != shop.location)
            return reject(merchant.name + "暂时不在店内，当前所在：" +
                ActionRules.scheduledLocation(merchant, state.hour) + "。")
        val definition = ItemCatalog.find(item)
        if (quantity <= 0 || quantity > 99 || definition == null || !definition.tradable)
            return reject("商品名称或数量无效。请使用物品图鉴中的可交易商品，数量为1至99。")
        val stock = ActionRules.shopStockCount(state, shop, item)
        if (stock < quantity)
            return reject(merchant.name + "这里的" + item + "库存不足，现有" + stock + "份。")
        val rel = Relationships.ofPerson(state, merchant)
        if (rel.resentment >= CREDIT_MAX_RESENTMENT)
            return reject(merchant.name + "冷着脸道：「你我之间还有旧账未清，恕不赊欠。」（心怀怨恨）")
        val limit = creditLimit(rel.trust)
        if (limit <= 0)
            return reject(merchant.name + "摇头道：「小本生意，概不赊账。等咱们再熟络些再说。」（信任不足）")
        val total = Skills.buyUnitPrice(
            state, RegionalMarkets.regionalPrice(state, shop.location, definition, stock)
        ) * quantity
        val owed = debtTo(state, merchant.id)
        if (owed + total > limit)
            return reject(merchant.name + "翻了翻账本：「你已欠我" + owed + "两，赊账额度" + limit +
                "两，这批货" + total + "两，超了。先还些旧账吧。」")
        ActionRules.changeShopStock(state, shop, item, -quantity)
        // 赊购计数饱和(1599):脏档该物MAX再赊购回绕为负,店铺库存已扣、
        // 债务已记且成功文本赊购份数与行囊矛盾;饱和于MAX,正常值与
        // 负脏值(coerceAtLeast(0)口径)逐值不变,不设库存上限钳(无锚)。
        val ownedGoods = (state.inventory[item] ?: 0).coerceAtLeast(0)
        state.inventory[item] =
            if (ownedGoods > Int.MAX_VALUE - quantity) Int.MAX_VALUE else ownedGoods + quantity
        state.npcDebts[merchant.id] = owed + total
        merchant.location = shop.location
        journal(state, "在" + state.location + "向" + merchant.name + "赊购" + item + quantity +
            "份，欠账" + total + "两，累计欠" + (owed + total) + "两。")
        return ActionOutcome(
            merchant.name + "在账本上记了一笔：「" + item + "×" + quantity + "，共" + total +
                "两，记得还。」（欠" + merchant.name + " " + (owed + total) + "两，额度" + limit + "两）",
            5 + quantity, true
        )
    }

    /**
     * Repay credit owed to the merchant of the current shop (or the named
     * one, who must be that merchant and present). Silver and merchant
     * wealth move by the same amount; trust only rises when the debt is
     * fully cleared, so dribbling partial repayments cannot farm it.
     */
    fun repayCredit(state: GameState, personName: String): ActionOutcome {
        val shop = ActionRules.shops[state.location]
            ?: return reject("这里没有商铺，无法还赊账。去欠账的商铺找店主吧。")
        val merchant = state.people.firstOrNull { it.id == shop.merchantId }
            ?: return reject("店主不在店内，暂时无法还账。")
        if (personName.isNotBlank() && personName != merchant.name)
            return reject("你欠的是" + personName + "的账，这里是" + merchant.name + "的铺子。")
        if (state.hour !in shop.openHours)
            return reject(merchant.name + "此时已经歇业，营业时间为" + shop.hoursText + "。")
        if (ActionRules.scheduledLocation(merchant, state.hour) != shop.location)
            return reject(merchant.name + "暂时不在店内，当前所在：" +
                ActionRules.scheduledLocation(merchant, state.hour) + "。")
        val owed = debtTo(state, merchant.id)
        if (owed <= 0) return reject("你并不欠" + merchant.name + "的赊账。")
        if (state.silver <= 0) return reject("你身无分文，拿什么还" + merchant.name + "的账？")
        val amount = min(state.silver.coerceAtLeast(0), owed).coerceAtLeast(0)
        state.silver -= amount
        // 1575:还赊账入商贩wealth饱和不回绕(合1021/1039/
        // 1555/1559/1563/1567/1571口径),amount=min(现银,欠账)
        // >=1但wealth解码无钳:近MAX旧+=amount翻负,商贩反成
        // 负翁且玩家银已扣、欠账已销三边不一致。改Long加钳
        // MAX,负wealth不钳0,扣银/销账/信任逐字不变。
        merchant.wealth = (merchant.wealth.toLong() + amount)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val remaining = owed - amount
        if (remaining > 0) state.npcDebts[merchant.id] = remaining
        else state.npcDebts.remove(merchant.id)
        if (remaining == 0) {
            Relationships.changePerson(state, merchant, trustDelta = 3, resentmentDelta = -5)
        }
        journal(state, "你还了" + merchant.name + "赊账" + amount + "两" +
            if (remaining > 0) "，还欠" + remaining + "两。" else "，旧账两清。")
        return ActionOutcome(
            "你把" + amount + "两银子还给" + merchant.name + "。" +
                if (remaining > 0) merchant.name + "在账本上划了一笔：「还差" + remaining + "两。」"
                else merchant.name + "笑道：「账清了，往后赊账也好说话。」",
            10, true
        )
    }

    // ---- 活计与帮忙 ----------------------------------------------------

    private fun resolvePresent(state: GameState, personName: String): Pair<PersonState?, String?> {
        val named = state.people.firstOrNull { it.name == personName }
        if (personName.isNotBlank() && named == null) return null to "这里没有叫" + personName + "的人。"
        val target = named ?: state.people.firstOrNull { it.location == state.location }
            ?: return null to "这里暂时没有可以托付的人。"
        if (target.location != state.location)
            return null to (target.name + "现在在" + target.location + "，不在你所在的" +
                state.location + "。先过去再说吧。")
        return target to null
    }

    private fun favorRejection(state: GameState, target: PersonState): String? {
        val rel = Relationships.ofPerson(state, target)
        return when {
            rel.resentment >= FAVOR_MAX_RESENTMENT ->
                target.name + "沉着脸道：「我不想和你打交道。」（心怀怨恨）"
            target.fatigue >= 90 ->
                target.name + "摆摆手：「我实在乏得很，今天帮不了你。」（太过疲劳）"
            state.npcFavorDays[target.id] == Relationships.absoluteDay(state) ->
                "你今天已经麻烦过" + target.name + "了，改日再来吧。"
            else -> null
        }
    }

    fun workReward(occupation: String): Int = when (occupation) {
        "修士商贩" -> 25
        "修士" -> 20
        "工匠" -> 15
        "医者" -> 14
        "商贩", "猎户" -> 12
        "药农", "读书人" -> 10
        "农户", "渔户" -> 8
        else -> 8
    }

    /**
     * Take a paid odd job from an NPC who trusts you enough. The wage is
     * paid out of the NPC's own wealth (asset conservation), costs time
     * and stamina, and each NPC offers work at most once a day.
     */
    fun takeWork(state: GameState, personName: String): ActionOutcome {
        val (target, error) = resolvePresent(state, personName)
        if (target == null) return reject(error ?: "这里暂时没有可以托付的人。")
        favorRejection(state, target)?.let { return reject(it) }
        val rel = Relationships.ofPerson(state, target)
        if (rel.trust < WORK_MIN_TRUST && rel.closeness < WORK_MIN_CLOSENESS)
            return reject(target.name + "打量你一眼：「我这儿的活计只托付给熟人。」（信任不足）")
        if (state.stamina < WORK_STAMINA_COST)
            return reject("你体力不支（需要" + WORK_STAMINA_COST + "，现有" + state.stamina +
                "），干不了活，先休息恢复体力。")
        val reward = workReward(target.occupation)
        if (target.wealth < reward)
            return reject(target.name + "叹气道：「我手头也紧，实在雇不起人。」")
        state.npcFavorDays[target.id] = Relationships.absoluteDay(state)
        target.wealth -= reward
        state.silver += reward
        Relationships.changePerson(state, target, trustDelta = 1, respectDelta = 1)
        journal(state, "你替" + target.name + "做了一晌活计，得工钱" + reward + "两。")
        return ActionOutcome(
            "你替" + target.name + "忙活了一晌，活计做得利落。" + target.name +
                "付给你工钱" + reward + "两：「下次有活还找你。」",
            WORK_MINUTES, true, -WORK_STAMINA_COST
        )
    }

    /**
     * Ask a trusted NPC for guidance/help. The benefit follows their
     * occupation (study, medicine, cultivation or plain rest), shares
     * the once-a-day favor gate with work, and is refused with a
     * traceable reason when trust is lacking.
     */
    fun askHelp(state: GameState, personName: String): ActionOutcome {
        val (target, error) = resolvePresent(state, personName)
        if (target == null) return reject(error ?: "这里暂时没有可以托付的人。")
        favorRejection(state, target)?.let { return reject(it) }
        val rel = Relationships.ofPerson(state, target)
        if (rel.trust < HELP_MIN_TRUST && rel.closeness < HELP_MIN_CLOSENESS)
            return reject(target.name + "摇头道：「这事我帮不上，你另请高明吧。」（信任不足）")
        state.npcFavorDays[target.id] = Relationships.absoluteDay(state)
        Relationships.changePerson(state, target, trustDelta = 1)
        val (effect, staminaDelta) = when (target.occupation) {
            "读书人" -> { state.literacy += 2; "指点了你几处读书的关窍，学识积累+2。" to -3 }
            "医者", "药农" -> { state.herbalism += 2; "教你辨认了几味草药，药理积累+2。" to -3 }
            "修士", "修士商贩" -> { state.cultivation += 2; "随口点拨了吐纳的法门，修行积累+2。" to -3 }
            else -> "招呼你坐下歇脚，还塞给你一碗热茶，体力恢复了些。" to 10
        }
        journal(state, target.name + "帮了你一把：" + effect)
        return ActionOutcome(target.name + effect, HELP_MINUTES, true, staminaDelta)
    }

    private fun reject(message: String): ActionOutcome = ActionOutcome(message, 0, false, 0)

    private fun journal(state: GameState, entry: String) {
        state.journal.add(0, entry)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
