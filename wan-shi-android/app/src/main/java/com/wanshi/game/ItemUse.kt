package com.wanshi.game

/**
 * 村落切片 10 件高频物品的真使用结算：食物/药/工具/衣物/武器各 2。
 * 效果全部落 GameState 数值（hunger/health/injuryLevel/equipped*），
 * 装备加成由 Combat 读取 equipped 字段派生，重复装备不叠加。
 * 其余目录物品返回明确拒绝，不假装可用（扩表须逐件给数值并过门禁）。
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
        val spec = SPECS[name]
            ?: return ActionOutcome(name + "暂时还不能直接使用（本切片只接通 10 件村落高频物品）。", 0, false)
        if (spec.slot !in setOf("eat", "medicine"))
            return ActionOutcome(name + "要装备在身上才起作用，点「装备」试试。", 0, false)
        if (owned(state, name) <= 0)
            return ActionOutcome("你行囊里没有" + name + "。", 0, false)
        if (spec.slot == "eat" && state.hunger <= 0)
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
        val spec = SPECS[name]
            ?: return ActionOutcome(name + "暂时还不能装备（本切片只接通 10 件村落高频物品）。", 0, false)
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
        val spec = SPECS[name] ?: return ActionOutcome(name + "不在可装备清单里。", 0, false)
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
            .maxOfOrNull { SPECS[it]?.attackBonus ?: 0 } ?: 0

    fun equippedDefenceBonus(state: GameState): Int =
        if (state.equippedClothing.isNotEmpty() && owned(state, state.equippedClothing) > 0)
            SPECS[state.equippedClothing]?.defenceBonus ?: 0 else 0
}
