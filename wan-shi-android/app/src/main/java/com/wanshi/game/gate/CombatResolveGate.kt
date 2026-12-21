package com.wanshi.game.gate

// CombatResolveGate stage：战斗结算门（纯逻辑，未合入主源）
// 治整类：无武器/法力空还能放招、超距命中、格挡闪避无判定、伤害 NaN/负数回血、
// 连点绕冷却、境界差碾压无上限秒杀、滥杀无辜不记业障、NPC 与玩家规则不对称。
// 玩家/NPC 同走此门；境界默认不可见只影响显示，不影响结算（特征判定另册）。
object CombatResolveGate {
    enum class Reject { BAD_INPUT, DEAD_ACTOR, DEAD_TARGET, NO_WEAPON, NO_MANA, NO_STAMINA,
        COOLDOWN, OUT_OF_RANGE, CASTING, STUNNED, SAME_FACTION_PEACE }
    enum class Outcome { HIT, CRIT, BLOCKED, DODGED, MISSED }
    data class Skill(val id: String, val mana: Double, val stamina: Double, val cooldownSec: Double,
                     val rangeM: Double, val baseDamage: Double, val needsWeapon: Boolean,
                     val castSec: Double = 0.0)
    data class Fighter(val hp: Double, val maxHp: Double, val mana: Double, val stamina: Double,
                       val realm: Int, val layer: Int, val attack: Double, val defense: Double,
                       val agility: Double, val hasWeapon: Boolean, val stunned: Boolean = false,
                       val castingUntilSec: Double = -1.0)
    data class Result(val ok: Boolean, val reject: Reject? = null, val outcome: Outcome? = null,
                      val damage: Double = 0.0, val manaLeft: Double = 0.0, val staminaLeft: Double = 0.0,
                      val cooldownUntilSec: Double = 0.0, val karmaDelta: Int = 0, val killed: Boolean = false)

    private fun bad(vararg v: Double) = v.any { it.isNaN() || it.isInfinite() }

    // 境界压制：每差一境 +15% 伤害、每差一层 +1%，总钳 [0.4, 2.5] 防秒杀/刮痧无界
    fun realmFactor(aRealm: Int, aLayer: Int, dRealm: Int, dLayer: Int): Double {
        val f = 1.0 + 0.15 * (aRealm - dRealm) + 0.01 * (aLayer - dLayer)
        return f.coerceIn(0.4, 2.5)
    }

    /**
     * roll01: [0,1) 确定性随机（调用方种子注入，禁内部随机不可复现）
     * innocent: 目标无辜（未主动攻击/非通缉/非夺宝反杀）→ 击杀记业障 +10，普通命中不记
     * peaceZone: 村内和平区同阵营禁出手（防大街乱砍 NPC 无后果）
     */
    fun resolve(nowSec: Double, atk: Fighter, def: Fighter, skill: Skill, distM: Double,
                cooldownUntilSec: Double, roll01: Double, innocent: Boolean = false,
                peaceZone: Boolean = false, sameFaction: Boolean = false): Result {
        if (bad(nowSec, distM, cooldownUntilSec, roll01, atk.hp, def.hp, atk.mana, atk.stamina,
                skill.mana, skill.stamina, skill.cooldownSec, skill.rangeM, skill.baseDamage,
                atk.attack, def.defense, def.agility) ||
            skill.id.isBlank() || skill.mana < 0 || skill.stamina < 0 || skill.cooldownSec < 0 ||
            skill.rangeM <= 0 || skill.baseDamage < 0 || distM < 0 || roll01 < 0 || roll01 >= 1 ||
            atk.maxHp <= 0 || def.maxHp <= 0 || atk.realm < 0 || def.realm < 0 ||
            atk.layer !in 1..12 || def.layer !in 1..12)
            return Result(false, Reject.BAD_INPUT)
        if (atk.hp <= 0) return Result(false, Reject.DEAD_ACTOR)
        if (def.hp <= 0) return Result(false, Reject.DEAD_TARGET)
        if (atk.stunned) return Result(false, Reject.STUNNED)
        if (nowSec < atk.castingUntilSec) return Result(false, Reject.CASTING)
        if (peaceZone && sameFaction) return Result(false, Reject.SAME_FACTION_PEACE)
        if (skill.needsWeapon && !atk.hasWeapon) return Result(false, Reject.NO_WEAPON)
        if (atk.mana < skill.mana) return Result(false, Reject.NO_MANA)
        if (atk.stamina < skill.stamina) return Result(false, Reject.NO_STAMINA)
        if (nowSec < cooldownUntilSec) return Result(false, Reject.COOLDOWN) // 连点不绕冷却
        if (distM > skill.rangeM) return Result(false, Reject.OUT_OF_RANGE)

        val manaLeft = atk.mana - skill.mana
        val stamLeft = atk.stamina - skill.stamina
        val cdUntil = nowSec + skill.cooldownSec

        // 闪避：敏捷差决定，上限 35% 防全闪；格挡：防御方有武器且 roll 落格挡段减伤 70%
        val dodgeP = (0.05 + 0.01 * (def.agility - atk.agility)).coerceIn(0.0, 0.35)
        if (roll01 < dodgeP)
            return Result(true, outcome = Outcome.DODGED, manaLeft = manaLeft, staminaLeft = stamLeft, cooldownUntilSec = cdUntil)
        val blockP = if (def.hasWeapon) 0.20 else 0.0
        val blocked = roll01 < dodgeP + blockP
        val crit = !blocked && roll01 >= 0.92

        var dmg = (skill.baseDamage + atk.attack) * realmFactor(atk.realm, atk.layer, def.realm, def.layer)
        dmg -= def.defense * 0.5
        if (blocked) dmg *= 0.30
        if (crit) dmg *= 1.8
        if (dmg < 1.0) dmg = 1.0 // 破防最低 1，不出现负伤回血/零伤假命中
        val killed = dmg >= def.hp
        return Result(true, outcome = when { blocked -> Outcome.BLOCKED; crit -> Outcome.CRIT; else -> Outcome.HIT },
            damage = dmg, manaLeft = manaLeft, staminaLeft = stamLeft, cooldownUntilSec = cdUntil,
            karmaDelta = if (killed && innocent) 10 else 0, killed = killed)
    }
}
