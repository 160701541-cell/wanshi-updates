package com.wanshi.game

/**
 * P4.24 丹药炼制与法宝谱系。
 *
 * 设定原文（xinyanshuo 设定稿 §4，见 SETTINGS_ABSORBED）：
 * 丹药炼制含配方/火候/丹毒，法宝谱系凡铁→符文→法器→
 * 灵器→本命法宝。此前丹药只是成品消耗、旁门丹道/炼器
 * 只是单材料习练（P4.19），本切片补生产树深循环：
 * 丹方多材料守恒、炼丹炉品阶、确定性成功率（丹道阶位+
 * 炉品+药学+火候）、失败炸炉损料、成丹品质、服丹积
 * 丹毒（药力打折、每日消退、过量伤身）；法宝逐阶祭炼
 * 耗真实材料、温养积灵性、结丹后灵器可炼本命法宝，
 * 品阶真实进战斗武器表。丹谷/旁门丹道、市场买卖衔接：
 * 自炼丹药与法宝都是物品表成品，可入市出售（资产守恒，
 * 材料从同一库存扣除，不凭空生成）。
 */
object Alchemy {
    data class Recipe(
        val product: String, val materials: Map<String, Int>,
        val tier: Int, val note: String
    )

    val RECIPES = listOf(
        Recipe("辟谷丹", mapOf("白米" to 3), 0, "粗粮精炼，短期辟谷"),
        Recipe("止血散", mapOf("常见草药" to 2), 0, "外伤药，医修亦通"),
        Recipe("聚气散", mapOf("低阶灵草" to 2), 1, "辅助炼气入门丹"),
        Recipe("淬体丹", mapOf("兽骨" to 2, "蛇胆" to 1), 1, "淬炼体魄，体修常备"),
        Recipe("养气丹", mapOf("低阶灵草" to 1, "凝露花" to 1), 2, "滋养真气"),
        Recipe("养元丹", mapOf("凝露花" to 1, "人参" to 1), 3, "滋养元气，突破护持")
    )

    /** 炼丹炉品阶：0 无炉（借坊市地火，成功率低）…3 紫铜丹炉。 */
    val FURNACES = listOf("无炉借火", "粗陶丹炉", "炼丹炉", "紫铜丹炉")
    val FURNACE_COST = listOf(0, 80, 300, 1200)

    /** 法宝谱系（设定原文）：凡铁→符文→法器→灵器→本命法宝。 */
    val ARTIFACT_TIERS = listOf("凡铁", "符文", "法器", "灵器", "本命法宝")
    val ARTIFACT_ITEMS = listOf("铁剑", "符文剑", "下品飞剑", "青锋灵剑", "青锋灵剑")

    /** 祭炼升阶材料：目标阶 -> 材料（本体物品另扣）。 */
    val REFINE_COST: Map<Int, Map<String, Int>> = mapOf(
        1 to mapOf("朱砂" to 2, "下品灵石" to 1),
        2 to mapOf("钢锭" to 1, "妖兽骨" to 1),
        3 to mapOf("中品灵石" to 1, "妖丹" to 1),
        4 to mapOf("上品灵石" to 1)
    )

    fun isAlchemyCommand(input: String): Boolean =
        input.contains("炼丹") || input.contains("丹方") ||
            input.contains("丹炉") || input.contains("丹毒") ||
            input.contains("法宝") || input.contains("祭炼") ||
            input.contains("温养") ||
            RECIPES.any { input.contains("炼制" + it.product) }

    fun summary(state: GameState): String {
        val artifact = if (state.artifactTier < 0) "无法宝（持铁剑后「祭炼法宝」）"
        else ARTIFACT_ITEMS[state.artifactTier] + "·" +
            ARTIFACT_TIERS[state.artifactTier] + "（温养" +
            state.artifactNurture + "）"
        return "丹药法宝：炉「" + FURNACES[state.furnaceTier] +
            "」丹毒" + state.pillToxicity + "，法宝" + artifact +
            "。用法「丹方」「炼丹聚气散」「买丹炉」「祭炼法宝」「温养法宝」"
    }

    fun command(state: GameState, input: String): ActionOutcome = when {
        input.contains("丹方") -> ActionOutcome(
            RECIPES.joinToString("；") { r ->
                r.product + "需" + r.materials.entries.joinToString("+") {
                    it.key + "×" + it.value
                } + "（成功率约" + successRate(state, r) + "%）"
            } + "。用法「炼丹聚气散」。", 0, true)
        input.contains("买丹炉") || input.contains("升级丹炉") -> buyFurnace(state)
        input.contains("祭炼") -> refine(state)
        input.contains("温养") -> nurture(state)
        input.contains("炼丹") || RECIPES.any {
            input.contains("炼制" + it.product)
        } -> {
            val recipe = RECIPES.firstOrNull { input.contains(it.product) }
            if (recipe == null) ActionOutcome(
                "炼什么丹？先看「丹方」，如「炼丹聚气散」。", 0, false)
            else refinePill(state, recipe)
        }
        else -> ActionOutcome(summary(state), 0, true)
    }

    /** 成功率：丹方阶位压制，丹道阶/炉品/药学/火候（体力充盈）抬升。 */
    fun successRate(state: GameState, recipe: Recipe): Int {
        val daoLevel = FiveSects.doorLevel(state, "dandao")
        val rate = 55 - recipe.tier * 12 + daoLevel * 6 +
            state.furnaceTier * 8 + state.herbalism / 5 +
            if (state.stamina >= 60) 5 else 0
        return rate.coerceIn(15, 95)
    }

    fun refinePill(state: GameState, recipe: Recipe): ActionOutcome {
        if ((state.sideDoors["dandao"] ?: 0) <= 0 &&
            state.fiveSectId != "dangu") {
            return ActionOutcome(
                "你未学丹道，火候配方一窍不通。先「学旁门丹道」或拜入丹谷。",
                0, false)
        }
        val today = Relationships.absoluteDay(state)
        if (state.alchemyDay == today) {
            return ActionOutcome("今日已开炉炼丹，炉火需养，明日再炼。", 0, false)
        }
        val missing = recipe.materials.entries.firstOrNull {
            (state.inventory[it.key] ?: 0) < it.value
        }
        if (missing != null) {
            return ActionOutcome(
                "炼" + recipe.product + "需" + missing.key + "×" +
                    missing.value + "，你只有" +
                    (state.inventory[missing.key] ?: 0) +
                    "。材料须真实备齐，不凭空成丹。", 0, false)
        }
        if (state.stamina < 25) {
            return ActionOutcome("炼丹耗神，体力不足（需25），先休整。", 0, false)
        }
        // 先校验后结算：材料守恒扣除，成败皆耗料（炸炉代价）。
        recipe.materials.forEach { (item, count) ->
            state.inventory[item] = (state.inventory[item] ?: 0) - count
        }
        state.alchemyDay = today
        state.alchemyAttempts += 1
        val seed = state.name.hashCode() + today.toInt() * 31 +
            recipe.product.hashCode() + state.alchemyAttempts * 101
        val roll = ((seed % 100) + 100) % 100
        val rate = successRate(state, recipe)
        // 旁门熟练饱和(1551):脏档MAX再+6/+2回绕为负,已学反判未学;
        // 饱和于MAX,正常值逐值不变。
        val daoGain = if (roll < rate) 6 else 2
        val daoPoints = state.sideDoors["dandao"] ?: 5
        state.sideDoors["dandao"] =
            if (daoPoints > Int.MAX_VALUE - daoGain) Int.MAX_VALUE
            else daoPoints + daoGain
        return if (roll < rate) {
            // 品质：大成功出双丹（火候极佳），仍由材料转化。
            val count = if (roll < rate / 5) 2 else 1
            // 旁门产物饱和(1555):脏档产物MAX再+count回绕为负,成丹反消失;
            // 饱和于MAX,正常值逐值不变。
            val ownedPill = state.inventory[recipe.product] ?: 0
            state.inventory[recipe.product] =
                if (ownedPill > Int.MAX_VALUE - count) Int.MAX_VALUE
                else ownedPill + count
            ActionOutcome(
                "炉火正旺，你炼成「" + recipe.product + "」×" + count +
                    (if (count > 1) "（火候极佳，成丹双份）" else "") +
                    "。丹道熟练+6，可自服亦可入市出售。",
                300, true, -25)
        } else {
            ActionOutcome(
                "火候失控，炉中焦糊——炼" + recipe.product +
                    "失败，材料尽损。丹道熟练+2，失败亦是学费。",
                300, true, -25)
        }
    }

    fun buyFurnace(state: GameState): ActionOutcome {
        if (state.furnaceTier >= FURNACES.lastIndex) {
            return ActionOutcome("你已持紫铜丹炉，炉品到顶。", 0, false)
        }
        val next = state.furnaceTier + 1
        val cost = FURNACE_COST[next]
        if (state.location != "修仙坊市" && state.location != "南疆药谷") {
            return ActionOutcome(
                "丹炉须去修仙坊市或南疆药谷（丹谷驻地）购置。", 0, false)
        }
        if (state.silver < cost) {
            return ActionOutcome(
                FURNACES[next] + "售价" + cost + "两，你银钱不足。", 0, false)
        }
        state.silver -= cost
        state.furnaceTier = next
        return ActionOutcome(
            "你购得「" + FURNACES[next] + "」（耗银" + cost +
                "两），炼丹成功率提升。", 60, true)
    }

    /**
     * 祭炼法宝：本体物品+材料守恒转化升阶。
     * 无阶时持铁剑认主为凡铁；灵器→本命需结丹且温养足够。
     */
    fun refine(state: GameState): ActionOutcome {
        if (state.artifactTier < 0) {
            if ((state.inventory["铁剑"] ?: 0) <= 0) {
                return ActionOutcome(
                    "祭炼法宝先须有器胚：持一把铁剑（凡铁）再来。", 0, false)
            }
            state.artifactTier = 0
            state.artifactNurture = 0
            return ActionOutcome(
                "你以心血祭炼铁剑，认主为凡铁法宝。备齐朱砂与下品灵石可升符文。",
                120, true, -15)
        }
        val tier = state.artifactTier
        if (tier >= ARTIFACT_TIERS.lastIndex) {
            return ActionOutcome("本命法宝已成，与你心神相连，无需再升。", 0, false)
        }
        val next = tier + 1
        if (next == 4) {
            if (Cultivation.realmIndex(state) < 3) {
                return ActionOutcome(
                    "炼本命法宝需结丹境界以丹火温养，你境界未到。", 0, false)
            }
            if (state.artifactNurture < 30) {
                return ActionOutcome(
                    "灵器灵性未足（温养" + state.artifactNurture +
                        "/30），先「温养法宝」积灵性。", 0, false)
            }
        }
        if ((state.sideDoors["lianqi"] ?: 0) <= 0 && next in 2..3) {
            return ActionOutcome(
                "升法器以上需炼器根基，先「学旁门炼器」。", 0, false)
        }
        val body = ARTIFACT_ITEMS[tier]
        if ((state.inventory[body] ?: 0) <= 0) {
            return ActionOutcome(
                "你的法宝本体「" + body + "」不在行囊中，无法祭炼。", 0, false)
        }
        val cost = REFINE_COST.getValue(next)
        val missing = cost.entries.firstOrNull {
            (state.inventory[it.key] ?: 0) < it.value
        }
        if (missing != null) {
            return ActionOutcome(
                "升" + ARTIFACT_TIERS[next] + "需" + missing.key + "×" +
                    missing.value + "，你只有" +
                    (state.inventory[missing.key] ?: 0) + "。", 0, false)
        }
        if (state.stamina < 30) {
            return ActionOutcome("祭炼耗神，体力不足（需30）。", 0, false)
        }
        cost.forEach { (item, count) ->
            state.inventory[item] = (state.inventory[item] ?: 0) - count
        }
        if (ARTIFACT_ITEMS[next] != body) {
            state.inventory[body] = (state.inventory[body] ?: 0) - 1
            // 旁门产物饱和(1555):同上,祭炼新法宝+1不回绕为负。
            val ownedNext = state.inventory[ARTIFACT_ITEMS[next]] ?: 0
            state.inventory[ARTIFACT_ITEMS[next]] =
                if (ownedNext > Int.MAX_VALUE - 1) Int.MAX_VALUE
                else ownedNext + 1
        }
        state.artifactTier = next
        // 低阶温养保留(1543):灵性唯一消费是灵器升本命的温养30门槛,
        // 低阶温养若升阶清零则每日120分-10体力全丢弃;仅升本命清零。
        if (next == ARTIFACT_TIERS.lastIndex) {
            state.artifactNurture = 0
        }
        if ((state.sideDoors["lianqi"] ?: 0) > 0) {
            // 旁门熟练饱和(1551):同上,祭炼+6不回绕为负。
            val lianqiPoints = state.sideDoors["lianqi"] ?: 0
            state.sideDoors["lianqi"] =
                if (lianqiPoints > Int.MAX_VALUE - 6) Int.MAX_VALUE
                else lianqiPoints + 6
        }
        state.journal.add(0, "法宝祭炼升至" + ARTIFACT_TIERS[next] +
            "「" + ARTIFACT_ITEMS[next] + "」。")
        while (state.journal.size > 200) {
            state.journal.removeAt(state.journal.lastIndex)
        }
        return ActionOutcome(
            "祭炼功成，法宝升至" + ARTIFACT_TIERS[next] + "「" +
                ARTIFACT_ITEMS[next] + "」，锋芒更盛（战斗加成提升）。",
            300, true, -30)
    }

    fun nurture(state: GameState): ActionOutcome {
        if (state.artifactTier < 0) {
            return ActionOutcome("你尚无法宝，先持铁剑「祭炼法宝」认主。", 0, false)
        }
        // 温养满阶零消费守卫(1535):灵性唯一消费是灵器升本命的
        // 温养30门槛,本命已成后再温养无任何消费,拒绝不耗时耗体力。
        if (state.artifactTier >= ARTIFACT_TIERS.lastIndex) {
            return ActionOutcome(
                "本命法宝已成，与你心神相连，无需再温养积灵性。", 0, false)
        }
        val today = Relationships.absoluteDay(state)
        if (state.nurtureDay == today) {
            return ActionOutcome("今日已温养法宝，灵性需时日沉淀。", 0, false)
        }
        if (state.stamina < 10) {
            return ActionOutcome("体力不足（需10）。", 0, false)
        }
        // 温养超门槛零消费守卫(1539):灵性唯一消费是灵器升本命的
        // 温养30门槛且升阶清零,灵器已达30再温养余量无消费,拒绝不耗时。
        if (state.artifactTier == ARTIFACT_TIERS.lastIndex - 1 &&
            state.artifactNurture >= 30) {
            return ActionOutcome(
                "灵器灵性已足（温养" + state.artifactNurture +
                    "/30），可「祭炼法宝」升本命，无需再温养。", 0, false)
        }
        state.nurtureDay = today
        val gained = 3 + Cultivation.realmIndex(state)
        // 温养灵性饱和(1547):脏档MAX再增量Int回绕为负,灵器30门槛
        // 反判未足且summary显负;饱和于MAX,正常值逐值不变。
        state.artifactNurture =
            if (state.artifactNurture > Int.MAX_VALUE - gained) Int.MAX_VALUE
            else state.artifactNurture + gained
        return ActionOutcome(
            "你以真气徐徐温养「" + ARTIFACT_ITEMS[state.artifactTier] +
                "」，灵性+" + gained + "（现" + state.artifactNurture + "）。",
            120, true, -10)
    }

    /**
     * 服丹积丹毒（设定原文「丹毒自负」）：返回药力百分比。
     * 丹毒高则药力打折，过量伤身；灵石非丹不积毒。
     */
    fun onConsumePill(state: GameState, item: String): Int {
        if (item.contains("灵石")) return 100
        val toxicity = when (item) {
            "辟谷丹", "止血散" -> 2
            "聚气散", "淬体丹" -> 6
            "养气丹" -> 9
            "养元丹" -> 14
            else -> 5
        }
        state.pillToxicity = (state.pillToxicity + toxicity).coerceAtMost(100)
        if (state.pillToxicity >= 80) {
            state.health = (state.health - 5).coerceAtLeast(0)
        }
        return when {
            state.pillToxicity >= 70 -> 40
            state.pillToxicity >= 45 -> 65
            state.pillToxicity >= 25 -> 85
            else -> 100
        }
    }

    /** 每日结算：丹毒自然消退（运功排毒），只消不涨。 */
    fun settleDay(state: GameState) {
        if (state.pillToxicity > 0) {
            state.pillToxicity = (state.pillToxicity - 2).coerceAtLeast(0)
        }
    }
}
