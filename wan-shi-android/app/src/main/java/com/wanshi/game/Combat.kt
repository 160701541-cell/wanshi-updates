package com.wanshi.game

/**
 * P3.5 combat mechanics.
 *
 * A deterministic, testable simplified fight — no stateless text
 * win/lose and no untestable randomness. An encounter resolves in
 * rounds:
 *
 *   - speed decides who strikes first each round; a ranged weapon
 *     opens at distance 3, melee at distance 1, and a foe must close
 *     the distance before it can hit back;
 *   - hit chance = 65 + attacker accuracy - defender evasion,
 *     clamped to 20..95, rolled against a deterministic hash of
 *     (seed, round, side) so the same state always fights the same;
 *   - damage = attack - defence, at least 1; weapons and armour from
 *     the inventory change attack/defence, arrows and medicine are
 *     consumed and accounted, stamina is spent per round;
 *   - damage taken grades injury （无伤/轻伤/中伤/重伤）, which
 *     persists and recovers one grade per day;
 *   - fleeing and surrendering are real options with deterministic
 *     outcomes; defeat is never a Game Over — the player is mauled,
 *     robbed of a little silver, or expelled with alert raised, and
 *     the main quest is never blocked.
 *
 * Loot comes from the foe itself (beast meat/hide), never created
 * from market stock, keeping P0.4 asset conservation intact.
 */
object Combat {

    enum class Foe(val label: String, val hp: Int, val attack: Int,
                   val defence: Int, val speed: Int, val evasion: Int) {
        BEAST("山林野兽", 30, 9, 1, 12, 8),
        GUARD("货仓护卫", 45, 11, 3, 9, 4)
    }

    enum class Tactic { FIGHT, FLEE, SURRENDER }

    data class Result(
        val outcome: String, // 胜利 / 败退 / 逃脱 / 被追上 / 投降
        val rounds: Int,
        val damageDealt: Int,
        val damageTaken: Int,
        val playerFirst: Boolean,
        val message: String,
        val minutes: Int,
        val staminaDelta: Int
    )

    const val MAX_ROUNDS = 8
    const val STAMINA_PER_ROUND = 4
    const val MIN_STAMINA = 12

    // ---- equipment -------------------------------------------------
    private val weaponPower = mapOf(
        "青锋灵剑" to 30, "下品飞剑" to 18, "符文剑" to 12, "灵木剑" to 12, "铁剑" to 8, "猎弓" to 7,
        "短刀" to 6, "弓箭" to 5, "柴刀" to 4, "镰刀" to 3
    )
    private val armourPower = mapOf(
        "铁甲" to 8, "皮甲" to 5, "木盾" to 3, "护腕" to 2,
        "中阶护身符" to 4, "护身符" to 2
    )

    fun bestWeapon(state: GameState): Pair<String, Int> =
        weaponPower.entries.filter { (state.inventory[it.key] ?: 0) > 0 }
            .maxByOrNull { it.value }?.let { it.key to it.value }
            ?: ("拳脚" to 0)

    fun armourValue(state: GameState): Int =
        armourPower.entries.filter { (state.inventory[it.key] ?: 0) > 0 }
            .sumOf { it.value }.coerceAtMost(12)

    fun isRanged(weapon: String): Boolean = weapon == "猎弓" || weapon == "弓箭"

    fun playerAttack(state: GameState): Int = 6 +
        // 主动装备后以装备位为准 (换弱武器攻击真下降); 未装备保留旧
        // 「持有最强」兼容旧档。
        (if (state.equippedWeapon.isNotEmpty() || state.equippedTool.isNotEmpty())
            ItemUse.equippedAttackBonus(state) else bestWeapon(state).second) +
        state.cultivation / 20 + Martial.attackBonus(state)

    fun playerDefence(state: GameState): Int =
        armourValue(state) + ItemUse.equippedDefenceBonus(state) +
            Martial.defenceBonus(state) + ArtifactUse.guardBonus(state)

    fun playerSpeed(state: GameState): Int =
        10 + state.cultivation / 30 - state.injuryLevel * 2 +
            Martial.speedBonus(state)

    fun playerAccuracy(state: GameState): Int =
        10 + state.literacy / 10 + if (isRanged(bestWeapon(state).first)) 5 else 0

    fun playerEvasion(state: GameState): Int =
        6 + state.cultivation / 25 - state.injuryLevel * 2 +
            Martial.speedBonus(state) / 2

    // ---- deterministic round rules ---------------------------------
    fun hitChance(accuracy: Int, evasion: Int): Int =
        (65 + accuracy - evasion).coerceIn(20, 95)

    fun damage(attack: Int, defence: Int): Int = maxOf(1, attack - defence)

    /** Deterministic roll in 0..99 for one side of one round. */
    fun roll(seed: Int, round: Int, side: Int): Int {
        var h = seed * 31 + round * 131 + side * 17
        h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
        return ((h % 100) + 100) % 100
    }

    fun injuryLabel(level: Int): String = when (level.coerceIn(0, 3)) {
        0 -> "无伤"; 1 -> "轻伤"; 2 -> "中伤"; else -> "重伤"
    }

    /** Injury grade from damage taken in one fight, cumulative. */
    fun injuryFor(current: Int, damageTaken: Int): Int {
        val added = when {
            damageTaken >= 30 -> 3
            damageTaken >= 18 -> 2
            damageTaken >= 8 -> 1
            else -> 0
        }
        return maxOf(current, added).coerceIn(0, 3)
    }

    /** Flee succeeds when player speed + head start beats the foe. */
    fun fleeScore(state: GameState, foe: Foe): Int =
        playerSpeed(state) * 2 + (if (isRanged(bestWeapon(state).first)) 6 else 0) -
            foe.speed * 2 + state.stamina / 10

    /**
     * P5.3 NPC 自主攻击玩家：走同一套确定性战斗规则（命中/伤害/
     * 伤势分档），NPC 只能控制自身，攻击强度按职业，至多三回合，
     * 玩家修为与护具真实抵挡。返回结算文案。
     */
    fun npcAttack(state: GameState, person: PersonState, seed: Int): String {
        val npcMove = CombatMoves.npcMove(person.occupation)
        val npcAttackPower = when (person.occupation) {
            "猎户" -> 12
            "修士", "修士商贩" -> 14
            "工匠" -> 10
            else -> 7
        } + npcMove.damageBonus
        var damageTaken = 0
        var rounds = 0
        for (round in 1..3) {
            rounds = round
            val hit = roll(seed, round, 1) < hitChance(10 + npcMove.hitBonus, playerEvasion(state))
            if (hit) {
                damageTaken += damage(npcAttackPower, playerDefence(state))
            }
            // Player cultivation pressure may drive the NPC off.
            if (state.cultivation >= 150 && round >= 1) break
            if (damageTaken >= 25) break
        }
        // 败退不致死(类注释铁律): NPC出手至多重伤, 气血保底1, 不触发死亡轮回。
        state.health = (state.health - damageTaken).coerceAtLeast(1)
        state.injuryLevel = injuryFor(state.injuryLevel, damageTaken)
        state.stamina = (state.stamina - rounds * STAMINA_PER_ROUND).coerceAtLeast(0)
        if (damageTaken > 0) state.combatLosses++ else state.combatWins++
        state.lastCombatResult = if (damageTaken > 0) "被" + person.name + "所伤" else "逼退" + person.name
        val text = person.name + "使「" + npcMove.name + "」对你出手！" + rounds + "回合交手，你" +
            if (damageTaken > 0) {
                "受了" + damageTaken + "点伤害（" + injuryLabel(state.injuryLevel) + "）。"
            } else {
                "凭修为与身法逼退了对方，未受伤害。"
            }
        state.journal.add(0, text)
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        return text
    }

    // ---- command routing -------------------------------------------
    fun foeAt(state: GameState): Foe? = when (state.location) {
        "山林" -> Foe.BEAST
        "临江府" -> Foe.GUARD
        else -> null
    }

    fun isCombatCommand(input: String): Boolean =
        listOf("搏斗", "交手", "攻击野兽", "迎战", "逃跑", "投降", "强攻", "游斗")
            .any { input.contains(it) } || CombatMoves.parse(input) != null

    fun tacticOf(input: String): Tactic = when {
        input.contains("逃跑") || input.contains("逃走") -> Tactic.FLEE
        input.contains("投降") || input.contains("求饶") -> Tactic.SURRENDER
        else -> Tactic.FIGHT
    }

    /** Why combat is refused here, or null. Checked before any cost. */
    fun rejection(state: GameState, foe: Foe?): String? = when {
        foe == null ->
            "这里没有可交手的对象。山林里有野兽，临江府货仓有护卫；" +
                "在别处动手只会招来官府。"
        state.stamina < MIN_STAMINA ->
            "体力不足（交手至少需要" + MIN_STAMINA + "，现有" + state.stamina +
                "），先休息或吃点东西。"
        state.health <= 5 ->
            "你伤势太重（健康 " + state.health + "），再动手怕是要倒在这里。" +
                "先养伤，或选择逃跑/投降。"
        state.combatDays[foe.name] == Relationships.absoluteDay(state) ->
            "今日已与" + foe.label + "交过手了，对方（或兽群）有了防备，明日再来。"
        else -> null
    }

    /**
     * Resolve one encounter. Callers must check [rejection] first for
     * FIGHT; flee/surrender are always allowed (they are the way out
     * when hurt). Mutates health/injury/inventory/silver/alert and
     * records the result for P3.6 echoes.
     */
    fun perform(state: GameState, input: String, seed: Int): ActionOutcome {
        val foe = foeAt(state)
        val tactic = tacticOf(input)
        if (tactic == Tactic.FIGHT) {
            val rejection = rejection(state, foe)
            if (rejection != null) return ActionOutcome(rejection, 0, false)
        } else if (foe == null) {
            return ActionOutcome("这里没有追兵，你不必" +
                if (tactic == Tactic.FLEE) "逃跑。" else "投降。", 0, false)
        }
        val enemy = foe!!
        val result = when (tactic) {
            Tactic.FLEE -> resolveFlee(state, enemy)
            Tactic.SURRENDER -> resolveSurrender(state, enemy)
            Tactic.FIGHT -> resolveFight(state, enemy, input, seed)
        }
        state.combatDays[enemy.name] = Relationships.absoluteDay(state)
        state.lastCombatResult = enemy.label + "·" + result.outcome
        state.journal.add(0, "战斗·在" + state.location + "与" + enemy.label +
            result.outcome + "（" + result.rounds + "回合，伤势" +
            injuryLabel(state.injuryLevel) + "）。")
        return ActionOutcome(result.message, result.minutes,
            result.outcome == "胜利" || result.outcome == "逃脱",
            result.staminaDelta)
    }

    private fun resolveFlee(state: GameState, foe: Foe): Result {
        return if (fleeScore(state, foe) >= 0) {
            state.combatLosses++
            Result("逃脱", 1, 0, 0, true,
                "你虚晃一招转身就跑，借地形甩开了" + foe.label +
                    "。狼狈是狼狈，好歹全身而退。", 20, -10)
        } else {
            val taken = damage(foe.attack, playerDefence(state))
            applyDamage(state, taken)
            state.combatLosses++
            Result("被追上", 1, 0, taken, false,
                foe.label + "速度更快，追上来给了你一下（-" + taken +
                    " 健康，伤势" + injuryLabel(state.injuryLevel) +
                    "），你连滚带爬才脱身。", 25, -12)
        }
    }

    private fun resolveSurrender(state: GameState, foe: Foe): Result {
        state.combatLosses++
        return if (foe == Foe.GUARD) {
            val fine = minOf(15, maxOf(0, state.silver) / 3).coerceAtLeast(0) // 无钱/负银罚款为0, 不倒找钱
            state.silver -= fine
            raiseAlert(state, 15)
            state.location = "青河县"
            Result("投降", 0, 0, 0, false,
                "你举手投降，护卫搜走" + fine + "两银子，把你押出临江府丢在青河县。" +
                    "临江府警戒上升，但交涉的路还在，主线不会堵死。", 120, -6)
        } else {
            val taken = damage(foe.attack / 2, playerDefence(state))
            applyDamage(state, taken)
            Result("投降", 0, 0, taken, false,
                "你伏地装死，野兽撕咬几下（-" + taken + " 健康）便悻悻离去。" +
                    "伤势" + injuryLabel(state.injuryLevel) + "，命是保住了。", 30, -6)
        }
    }

    private fun resolveFight(
        state: GameState, foe: Foe, input: String, seed: Int
    ): Result {
        val weapon = bestWeapon(state).first
        val ranged = isRanged(weapon)
        var distance = if (ranged) 3 else 1
        var foeHp = foe.hp
        var dealt = 0
        var taken = 0
        var rounds = 0
        var arrowsUsed = 0
        val playerFirst = playerSpeed(state) >= foe.speed
        val aggressive = input.contains("强攻")
        // T06: 指定招式先过门槛(武器/修为/体力/距离), 不过则降级普攻并明示;
        // 未指定按武器选已解锁最高阶攻击招。招式体力另扣, 不免费。
        val wanted = CombatMoves.parse(input)
        val moveGate = wanted?.let { CombatMoves.rejection(state, it, weapon, distance) }
        val move = if (wanted != null && moveGate == null) wanted
            else CombatMoves.defaultFor(state, weapon)
        val foeMove = CombatMoves.foeMove(foe)
        var foeControlled = false
        // Medicine: one dose of herbs mid-fight if the player asked.
        var healed = 0
        if ((input.contains("用药") || input.contains("敷药")) &&
            (state.inventory["常见草药"] ?: 0) > 0) {
            state.inventory["常见草药"] = (state.inventory["常见草药"] ?: 0) - 1
            healed = 8
            state.health = minOf(100, state.health + healed)
        }
        while (rounds < MAX_ROUNDS && foeHp > 0 && state.health > 0) {
            rounds++
            val order = if (playerFirst) listOf(0, 1) else listOf(1, 0)
            for (side in order) {
                if (foeHp <= 0 || state.health <= 0) break
                if (side == 0) {
                    if (!ranged && distance > 1) { distance--; continue }
                    if (ranged && weapon == "弓箭") {
                        if ((state.inventory["弓箭"] ?: 0) <= arrowsUsed) continue
                        arrowsUsed++
                    }
                    val acc = playerAccuracy(state) + move.hitBonus +
                        if (aggressive) 5 else 0
                    if (roll(seed, rounds, 0) < hitChance(acc, foe.evasion)) {
                        val dmg = damage(playerAttack(state) + move.damageBonus +
                            if (aggressive) 3 else 0, foe.defence)
                        foeHp -= dmg; dealt += dmg
                        if (move.controlChance > 0 &&
                            roll(seed, rounds, 2) < move.controlChance) foeControlled = true
                    }
                    if (move.heal > 0 && rounds == 1)
                        state.health = minOf(100, state.health + move.heal)
                } else {
                    if (foeControlled) { foeControlled = false; continue }
                    if (distance > 1) { distance--; continue }
                    val ev = playerEvasion(state) + move.guardBonus -
                        if (aggressive) 4 else 0
                    if (roll(seed, rounds, 1) < hitChance(10 + foeMove.hitBonus, ev)) {
                        val dmg = damage(foe.attack + foeMove.damageBonus,
                            playerDefence(state) + move.guardBonus)
                        taken += dmg
                        state.health = maxOf(0, state.health - dmg)
                    }
                }
            }
        }
        if (arrowsUsed > 0) {
            state.inventory["弓箭"] =
                maxOf(0, (state.inventory["弓箭"] ?: 0) - arrowsUsed)
        }
        state.injuryLevel = injuryFor(state.injuryLevel, taken)
        val staminaDelta = -(rounds * STAMINA_PER_ROUND + move.staminaCost)
        val healText = if (healed > 0) "，敷药恢复" + healed + "健康" else ""
        return if (foeHp <= 0) {
            state.combatWins++
            val lootText = if (foe == Foe.BEAST) {
                state.inventory["兽肉"] = (state.inventory["兽肉"] ?: 0) + 2
                state.inventory["兽皮"] = (state.inventory["兽皮"] ?: 0) + 1
                "，猎得兽肉2份、兽皮一张"
            } else {
                raiseAlert(state, 20)
                "，护卫倒地不起，临江府警戒大涨"
            }
            // 草案0033 致死意图位：猎兽恒致死走 BEAST 结算；
            // 对人默认击退/倒地不致死不结算，明示下死手才致死
            // 走单入口。attackedFirst/contestedTreasure 遭遇起源
            // 尚未传入 resolveFight，缺省 false（见 README 缺陷）。
            val lethal = foe == Foe.BEAST || input.contains("下死手") ||
                input.contains("杀死") || input.contains("补刀")
            val debtText = if (lethal) Karma.settleLethal(state,
                victimIsBeast = foe == Foe.BEAST) else ""
            Result("胜利", rounds, dealt, taken, playerFirst,
                "你以" + weapon + "使「" + move.name + "」" +
                    (if (moveGate != null) "（" + moveGate + "）" else "") +
                    "与" + foe.label + "（" + foeMove.name + "）缠斗" + rounds +
                    "回合（" + if (playerFirst) "你先手" else "对方先手" +
                    "），造成" + dealt + "伤害、承受" + taken + "伤害" +
                    healText + (if (lethal && foe != Foe.BEAST) "，终于将其斩杀" else "，终于将其击退") + lootText +
                    "。伤势" + injuryLabel(state.injuryLevel) + "。" + debtText,
                rounds * 6, staminaDelta)
        } else {
            state.combatLosses++
            // 败退结算保命: T06招式加成叠加后单场可打空60气血(seed3护卫16/击),
            // 旧结算只驱逐/罚款/警戒不保底, 气血0被上层判死=变相Game Over,
            // 与本类"defeat is never a Game Over"矛盾。败退至多重伤保底1。
            state.health = maxOf(1, state.health)
            val consequence = if (foe == Foe.GUARD) {
                val fine = minOf(10, maxOf(0, state.silver) / 4).coerceAtLeast(0) // 无钱/负银罚款为0, 不倒找钱
                state.silver -= fine
                raiseAlert(state, 25)
                state.location = "青河县"
                "护卫将你打翻在地，搜走" + fine + "两银子，押出临江府。" +
                    "警戒上升，但交涉路径仍在，主线不堵死。"
            } else {
                "野兽将你扑倒撕咬，你挣脱后退到林缘，保住性命。"
            }
            Result("败退", rounds, dealt, taken, playerFirst,
                "你使「" + move.name + "」与" + foe.label + "缠斗" + rounds + "回合，造成" + dealt +
                    "伤害、承受" + taken + "伤害" + healText + "，终究不敌。" +
                    consequence + "伤势" + injuryLabel(state.injuryLevel) +
                    "，需静养恢复。",
                rounds * 6, staminaDelta)
        }
    }

    private fun applyDamage(state: GameState, taken: Int) {
        // 被追上/装死投降同属败退保命分支, 气血保底1不致死。
        state.health = maxOf(1, state.health - taken)
        state.injuryLevel = injuryFor(state.injuryLevel, taken)
    }

    private fun raiseAlert(state: GameState, delta: Int) {
        val current = Stealth.alertAt(state, state.location)
        state.alertLocation = state.location
        state.alertLevel = (current + delta).coerceIn(0, 100)
    }

    /** Daily recovery: injury eases one grade, health mends a little. */
    fun recoverDaily(state: GameState) {
        if (state.injuryLevel > 0) {
            state.injuryLevel--
            state.health = minOf(100, state.health + 5)
        }
        // 无伤日常恢复归 LifeCycle（受饥饿/疾病门控），此处不重复回血。
    }
}
