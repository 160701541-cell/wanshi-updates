package com.wanshi.game

/**
 * 物品真使用结算（黑板「物品不能用」闭环）：10 件村落高频物品为手定
 * 覆盖值，其余目录物品按分类+参考价+稀有度派生规格（specFor），
 * 食物/饮品/药品/丹药/灵药/药材可吃可服，兵器/法器/工具/农具/
 * 衣物/护具可装备；材料类（木材/矿料/布料等）不假装可用，
 * 返回明确用途原因（制作/出售），见 unusableReason。
 * 效果全部落 GameState 数值（hunger/health/injuryLevel/equipped*），
 * 装备加成由 Combat 读取 equipped 字段派生，重复装备不叠加。
 */
object ItemUse {
    /** 背包种类上限（现行无容量概念，见报告断点⑤；只拦新增种类，不没收旧档）。 */
    const val MAX_KINDS = 60

    data class Spec(
        val slot: String,          // eat / medicine / tool / clothing / weapon
        val hungerDelta: Int = 0,  // 负数=解饿
        val healthDelta: Int = 0,
        val injuryDelta: Int = 0,  // 负数=伤势减轻
        val attackBonus: Int = 0,  // 与 Combat.weaponPower 现行值对齐
        val defenceBonus: Int = 0
    )

    val SPECS: Map<String, Spec> = linkedMapOf(
        // 食物：粗粮饼与 WorldEngine 吃饭分支现行 -35 对齐；馒头略好。
        "粗粮饼" to Spec("eat", hungerDelta = -35),
        "白面馒头" to Spec("eat", hungerDelta = -30, healthDelta = 2),
        // 药：止血散对齐 Medical.takeMedicine 的 +12 档并减一档伤势；
        // 疗伤散高于止血散、低于回春丹 +25。
        "止血散" to Spec("medicine", healthDelta = 12, injuryDelta = -1),
        "疗伤散" to Spec("medicine", healthDelta = 18),
        // 工具：装备后 Combat 攻击派生（柴刀与 weaponPower 现行 4 对齐，
        // 铁锄新增 3）；采集/耕作效率加成不在本切片，不宣称。
        "铁锄" to Spec("tool", attackBonus = 3),
        "柴刀" to Spec("tool", attackBonus = 4),
        // 衣物：防御派生，棉衣保暖档高于粗布衣。
        "粗布衣" to Spec("clothing", defenceBonus = 1),
        "棉衣" to Spec("clothing", defenceBonus = 2),
        // 武器：与 Combat.weaponPower 现行值对齐（短刀 6 / 铁剑 8）。
        "短刀" to Spec("weapon", attackBonus = 6),
        "铁剑" to Spec("weapon", attackBonus = 8)
    )

    private val EAT_CATEGORIES = setOf("食物", "肉类", "水产", "蔬菜", "水果", "干货")
    private val MATERIAL_CATEGORIES = setOf(
        "粮食", "食材", "调料", "木材", "建材", "布料", "原料", "材料", "金属",
        "矿料", "灵材", "修行材料", "法器材料", "工具材料", "饰品材料", "油料",
        "燃料", "织物", "文具", "家具", "器具", "典籍", "功法", "符箓", "灵石",
        "货币", "票据", "香料", "妆饰", "日用品", "照明用品", "丹炉", "牲畜",
        "蛊物", "卜算用品", "傀儡", "修行用品", "符文法器", "灵器"
    )

    private fun rarityTier(rarity: String): Int = when (rarity) {
        "常见" -> 0; "少见" -> 1; "珍贵" -> 2; "稀有" -> 3; else -> 1
    }

    /**
     * 全目录规格：手定覆盖优先，其余按分类派生。
     * 数值锚点与手定 10 件同档：食物解饿 10~28（粗粮饼 35 为主食档），
     * 药品气血 8~26（止血散 12/回春档 25），兵器攻击 5~12（铁剑 8），
     * 工具攻击 2~4（柴刀 4），衣物防御 1~4（棉衣 2），不越档碾压。
     */
    fun specFor(name: String): Spec? {
        SPECS[name]?.let { return it }
        // 炼化/服用走 Cultivation 既有表，优先于分类派生，防丹药误派生回血
        if (name in Cultivation.CONSUMABLES) return Spec("cultivate")
        val def = ItemCatalog.find(name) ?: return null
        val tier = rarityTier(def.rarity)
        return when {
            name.contains("辟谷") -> Spec("eat", hungerDelta = -60)
            def.category in EAT_CATEGORIES ->
                Spec("eat", hungerDelta = -(8 + minOf(def.basePrice, 40) / 2))
            def.category == "饮品" ->
                Spec("eat", hungerDelta = -5, healthDelta = if (def.basePrice >= 6) 1 else 0)
            def.category == "食材" && def.use.contains("食用") ->
                Spec("eat", hungerDelta = -(6 + minOf(def.basePrice, 20) / 2))
            def.category in setOf("药品", "灵药") -> Spec(
                "medicine",
                healthDelta = 6 + minOf(def.basePrice, 100) / 5,
                injuryDelta = if (def.basePrice >= 20) -1 else 0
            )
            def.category == "药材" -> Spec(
                "medicine",
                healthDelta = 3 + minOf(def.basePrice, 60) / 10,
                injuryDelta = if (name.contains("止血")) -1 else 0
            )
            def.category == "兵器" ->
                Spec("weapon", attackBonus = 5 + tier * 2 + if (tier == 3) 1 else 0)
            def.category == "法器" && (def.use.contains("战斗") || def.use.contains("御剑")) ->
                Spec("weapon", attackBonus = 9 + tier)
            def.category == "法器" ->
                Spec("clothing", defenceBonus = 3 + tier)
            def.category in setOf("工具", "农具") ->
                Spec("tool", attackBonus = 2 + minOf(def.basePrice, 20) / 10)
            def.category == "护具" ->
                Spec("clothing", defenceBonus = 2 + tier)
            def.category in setOf("衣物", "饰品") ->
                Spec("clothing", defenceBonus = 1 + tier)
            else -> null
        }
    }

    /** 材料类不可直接使用的明确原因（UI 与拒绝文案共用，禁止静默）。 */
    fun unusableReason(name: String): String {
        val def = ItemCatalog.find(name) ?: return "没有这样东西。"
        if (specFor(name) != null) return ""
        // 筑基丹等突破丹药不在 CONSUMABLES：明示用途，不回血也不硬塞炼化表
        if (def.category == "丹药")
            return name + "是" + def.use + "所用丹药，不能直接当疗伤药服用，突破时再用。"
        return if (def.category in MATERIAL_CATEGORIES)
            name + "是" + def.category + "，用途「" + def.use + "」，不能直接吃/装备，可出售或留待制作。"
        else name + "暂时还不能直接使用，可出售。"
    }

    fun isItemCommand(input: String): Boolean =
        input.startsWith("使用物品:") || input.startsWith("装备物品:") ||
            input.startsWith("卸下物品:") || input.startsWith("卖出物品:")

    fun command(state: GameState, input: String): ActionOutcome = when {
        input.startsWith("使用物品:") -> use(state, input.removePrefix("使用物品:").trim())
        input.startsWith("装备物品:") -> equip(state, input.removePrefix("装备物品:").trim())
        input.startsWith("卸下物品:") -> unequip(state, input.removePrefix("卸下物品:").trim())
        input.startsWith("卖出物品:") -> sellOne(state, input.removePrefix("卖出物品:").trim())
        else -> ActionOutcome("物品指令无效。", 0, false)
    }

    private fun owned(state: GameState, name: String): Int =
        (state.inventory[name] ?: 0).coerceAtLeast(0)

    /** 吃/服药：数量 0、已饱、满血无伤时拒绝且不消耗（防点了没效果还扣物品）。 */
    fun use(state: GameState, name: String): ActionOutcome {
        // 炼化/服用零新结算：转 Cultivation.consume（持有/病重/丹毒校验全在彼处）
        if (specFor(name)?.slot == "cultivate")
            return Cultivation.consume(state, "炼化" + name)
        val spec = specFor(name)
            ?: return ActionOutcome(unusableReason(name), 0, false)
        if (spec.slot !in setOf("eat", "medicine"))
            return ActionOutcome(name + "要装备在身上才起作用，点「装备」试试。", 0, false)
        if (owned(state, name) <= 0)
            return ActionOutcome("你行囊里没有" + name + "。", 0, false)
        // 满腹带回血吃食守卫(1527):满腹只拦零效果吃食;带回血的
        // 饮品/馒头未满血时照常可用,满血时仍拒不白耗。
        if (spec.slot == "eat" && state.hunger <= 0 &&
            (spec.healthDelta <= 0 || state.health >= 100))
            return ActionOutcome("你已经吃饱了，先留着" + name + "吧。", 0, false)
        if (spec.slot == "medicine" && state.health >= 100 && state.injuryLevel <= 0)
            return ActionOutcome("你气血充盈、无伤无痛，用不上" + name + "。", 0, false)
        state.inventory[name] = owned(state, name) - 1
        val beforeHunger = state.hunger
        val beforeHealth = state.health
        val beforeInjury = state.injuryLevel
        state.hunger = (state.hunger + spec.hungerDelta).coerceIn(0, 100)
        state.health = (state.health + spec.healthDelta).coerceIn(0, 100)
        state.injuryLevel = (state.injuryLevel + spec.injuryDelta).coerceIn(0, 3)
        // 若装备中的同名件被吃/用掉最后一件，清装备位防幽灵加成。
        clearEquipIfGone(state, name)
        return ActionOutcome(
            (if (spec.slot == "eat") "你吃下" else "你服下") + name +
                "。饥饿 " + beforeHunger + "→" + state.hunger +
                "，气血 " + beforeHealth + "→" + state.health +
                (if (beforeInjury != state.injuryLevel)
                    "，伤势 " + Combat.injuryLabel(beforeInjury) + "→" +
                        Combat.injuryLabel(state.injuryLevel) else "") +
                "，剩余 " + owned(state, name) + " 件。",
            10, true
        )
    }

    /** 装备：同槽替换（旧件留在行囊），重复装备同一件幂等不叠加。 */
    fun equip(state: GameState, name: String): ActionOutcome {
        val spec = specFor(name)
            ?: return ActionOutcome(unusableReason(name), 0, false)
        if (spec.slot in setOf("eat", "medicine"))
            return ActionOutcome(name + "是消耗品，点「使用」吃/服下。", 0, false)
        if (owned(state, name) <= 0)
            return ActionOutcome("你行囊里没有" + name + "。", 0, false)
        val current = equippedIn(state, spec.slot)
        if (current == name)
            return ActionOutcome(name + "已经装备在身上了。", 0, false)
        setEquipped(state, spec.slot, name)
        val bonus = when {
            spec.attackBonus > 0 -> "攻击 +" + spec.attackBonus
            spec.defenceBonus > 0 -> "防御 +" + spec.defenceBonus
            else -> ""
        }
        return ActionOutcome(
            "你装备了" + name + (if (bonus.isNotEmpty()) "（" + bonus + "）" else "") +
                (if (current.isNotEmpty()) "，换下了" + current else "") +
                "。当前攻击 " + Combat.playerAttack(state) +
                "，防御 " + Combat.playerDefence(state) + "。",
            5, true
        )
    }

    fun unequip(state: GameState, name: String): ActionOutcome {
        val spec = specFor(name) ?: return ActionOutcome(unusableReason(name), 0, false)
        if (equippedIn(state, spec.slot) != name)
            return ActionOutcome(name + "本来就没装备在身上。", 0, false)
        setEquipped(state, spec.slot, "")
        return ActionOutcome("你卸下了" + name + "。当前攻击 " + Combat.playerAttack(state) +
            "，防御 " + Combat.playerDefence(state) + "。", 5, true)
    }

    /**
     * 卖 1 件：价格与守恒全部委托既有 settleTrade（其价格链经 PriceGuard
     * 守卫后才可合并本文件）；这里只预检总价能落进 Int，防极品类高价溢出。
     * 装备中的最后一件卖出后清装备位。
     */
    fun sellOne(state: GameState, name: String): ActionOutcome {
        val definition = ItemCatalog.find(name)
            ?: return ActionOutcome("没有" + name + "这样东西。", 0, false)
        if (!definition.tradable)
            return ActionOutcome(name + "不可交易。", 0, false)
        if (owned(state, name) <= 0)
            return ActionOutcome("你行囊里没有" + name + "。", 0, false)
        val unit = ActionRules.safeUnitPrice(state, definition)
        if (!PriceGuard.totalFitsInt(PriceGuard.totalPrice(unit, 1)))
            return ActionOutcome(name + "价钱太高，寻常商铺收不起。", 0, false)
        val outcome = ActionRules.settleTrade(state, buying = false, item = name, quantity = 1)
        if (outcome.success) clearEquipIfGone(state, name)
        return outcome
    }

    /** 新增种类是否超容（供 settleTrade 买入分支移植调用，见移植说明）。 */
    fun bagFullForNewKind(state: GameState, name: String): Boolean =
        owned(state, name) <= 0 &&
            state.inventory.count { it.value > 0 } >= MAX_KINDS

    fun equippedIn(state: GameState, slot: String): String = when (slot) {
        "weapon" -> state.equippedWeapon
        "tool" -> state.equippedTool
        "clothing" -> state.equippedClothing
        else -> ""
    }

    private fun setEquipped(state: GameState, slot: String, name: String) {
        when (slot) {
            "weapon" -> state.equippedWeapon = name
            "tool" -> state.equippedTool = name
            "clothing" -> state.equippedClothing = name
        }
    }

    private fun clearEquipIfGone(state: GameState, name: String) {
        if (owned(state, name) > 0) return
        if (state.equippedWeapon == name) state.equippedWeapon = ""
        if (state.equippedTool == name) state.equippedTool = ""
        if (state.equippedClothing == name) state.equippedClothing = ""
    }

    /** Combat 派生加成：只认装备位且仍持有，重复装备/换装天然不叠加。 */
    fun equippedAttackBonus(state: GameState): Int =
        listOf(state.equippedWeapon, state.equippedTool)
            .filter { it.isNotEmpty() && owned(state, it) > 0 }
            .maxOfOrNull { specFor(it)?.attackBonus ?: 0 } ?: 0

    fun equippedDefenceBonus(state: GameState): Int =
        if (state.equippedClothing.isNotEmpty() && owned(state, state.equippedClothing) > 0)
            specFor(state.equippedClothing)?.defenceBonus ?: 0 else 0
}
