package com.wanshi.game.gate

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * 势力外交门（stage，未接调用方）。
 * 用户拍板：势力间与人与人可外交交互，玩家与 NPC 规则对称，世界不围着玩家转。
 * 本门只做确定性结算：随机数由调用方传入 roll∈[0,1)，门内不掷骰，
 * 保证存档回放与单测可复现。关系值域 [-100,100]，所有增减钳位。
 */
object DiplomacyGate {

    enum class Tier { MORTAL_ENEMY, HOSTILE, NEUTRAL, FRIENDLY, ALLIED }

    enum class Act { GIFT, TRADE, MARRIAGE, ALLIANCE, DECLARE_WAR, TRUCE, TRIBUTE, THREATEN, BETRAY }

    data class Party(
        val id: String,
        val alive: Boolean = true,          // 势力存续 / 个人在世
        val power: Int = 100,               // 综合实力（兵力+境界+财力折算，>=0）
        val isPlayer: Boolean = false       // 仅登记，结算不读——对称铁律
    )

    data class Bond(
        val relation: Int = 0,              // -100..100
        val atWar: Boolean = false,
        val allied: Boolean = false,
        val warDays: Int = 0,
        val lastActDay: Map<Act, Int> = emptyMap()
    )

    sealed class Result {
        data class Ok(val bond: Bond, val relationDelta: Int, val reputationDelta: Int = 0, val note: String) : Result()
        data class Reject(val reason: String) : Result()
    }

    // 参数表（照单施工数值）
    const val REL_MIN = -100
    const val REL_MAX = 100
    const val ALLIANCE_MIN_REL = 50        // 结盟最低关系
    const val MARRIAGE_MIN_REL = 30        // 联姻最低关系
    const val TRADE_MIN_REL = -20          // 通商最低关系（敌对以下禁商）
    const val GIFT_MAX_DELTA = 10          // 单次赠礼关系增量封顶，防刷好感
    const val GIFT_SILVER_PER_POINT = 50   // 每 50 两银换 1 点（边际递减另算）
    const val BETRAY_REL_PENALTY = -40     // 背盟对受害方关系
    const val BETRAY_REP_PENALTY = -20     // 背盟全势力声誉（天下共知）
    const val TRUCE_MIN_WAR_DAYS = 30      // 开战未满 30 日不得议和，防反复横跳
    const val DECLARE_WAR_REL = -60        // 宣战后关系直接压到至多 -60
    const val THREATEN_MIN_POWER_RATIO = 2.0 // 实力不足对方 2 倍，威胁无效反噬
    const val DECAY_PER_DAY = 1            // 关系每日向 0 衰减 1 点（战争/同盟不衰减）

    val COOLDOWN_DAYS: Map<Act, Int> = mapOf(
        Act.GIFT to 7, Act.TRADE to 30, Act.MARRIAGE to 365, Act.ALLIANCE to 180,
        Act.DECLARE_WAR to 90, Act.TRUCE to 90, Act.TRIBUTE to 90,
        Act.THREATEN to 30, Act.BETRAY to 365
    )

    fun tier(relation: Int): Tier = when {
        relation <= -60 -> Tier.MORTAL_ENEMY
        relation < -20 -> Tier.HOSTILE
        relation <= 20 -> Tier.NEUTRAL
        relation < 60 -> Tier.FRIENDLY
        else -> Tier.ALLIED
    }

    private fun clampRel(v: Int) = v.coerceIn(REL_MIN, REL_MAX)

    /** 每日推进：非战争非同盟关系向 0 衰减；战争计天。 */
    fun tickDay(bond: Bond): Bond {
        val rel = if (bond.atWar || bond.allied || bond.relation == 0) bond.relation
                  else bond.relation - sign(bond.relation.toDouble()).toInt() * DECAY_PER_DAY
        return bond.copy(relation = clampRel(rel), warDays = if (bond.atWar) bond.warDays + 1 else 0)
    }

    /**
     * 外交行动结算。actor/target 对称：不读 isPlayer。
     * amount: GIFT=银两，TRIBUTE=银两，其余忽略。roll∈[0,1) 仅 THREATEN 用。
     */
    fun act(actor: Party, target: Party, bond: Bond, act: Act, day: Int, amount: Int = 0, roll: Double = 0.0): Result {
        if (actor.id == target.id) return Result.Reject("不能对自己外交")
        if (!actor.alive) return Result.Reject("发起方已灭亡/身故")
        if (!target.alive) return Result.Reject("对方已灭亡/身故")
        if (actor.power < 0 || target.power < 0) return Result.Reject("实力为负，数据损坏")
        if (roll.isNaN() || roll < 0.0 || roll >= 1.0) return Result.Reject("roll 越界[0,1)")
        val last = bond.lastActDay[act]
        val cd = COOLDOWN_DAYS.getValue(act)
        if (last != null && day - last < cd) return Result.Reject("${act}冷却中，还剩${cd - (day - last)}日")

        fun done(newBond: Bond, rep: Int = 0, note: String): Result {
            val stamped = newBond.copy(lastActDay = newBond.lastActDay + (act to day))
            return Result.Ok(stamped, stamped.relation - bond.relation, rep, note)
        }

        return when (act) {
            Act.GIFT -> {
                if (bond.atWar) return Result.Reject("交战中不能赠礼，先议和")
                if (amount <= 0) return Result.Reject("赠礼金额须为正")
                // 边际递减：关系越好，同额赠礼增量越小（已近满不刷）
                val raw = amount / GIFT_SILVER_PER_POINT
                val headroomFactor = (REL_MAX - bond.relation).coerceAtLeast(0) / 100.0
                val delta = min(GIFT_MAX_DELTA, (raw * headroomFactor).toInt()).coerceAtLeast(if (raw > 0) 1 else 0)
                if (delta == 0) return Result.Reject("礼太薄，对方无动于衷")
                done(bond.copy(relation = clampRel(bond.relation + delta)), note = "赠礼${amount}两，关系+$delta")
            }
            Act.TRADE -> {
                if (bond.atWar) return Result.Reject("交战中禁通商")
                if (bond.relation < TRADE_MIN_REL) return Result.Reject("关系${bond.relation}低于通商门槛$TRADE_MIN_REL")
                done(bond.copy(relation = clampRel(bond.relation + 3)), note = "通商互利，关系+3")
            }
            Act.MARRIAGE -> {
                if (bond.atWar) return Result.Reject("交战中不能联姻")
                if (bond.relation < MARRIAGE_MIN_REL) return Result.Reject("关系不足$MARRIAGE_MIN_REL，不能联姻")
                done(bond.copy(relation = clampRel(bond.relation + 15)), note = "联姻结亲，关系+15")
            }
            Act.ALLIANCE -> {
                if (bond.atWar) return Result.Reject("交战中不能结盟，先议和")
                if (bond.allied) return Result.Reject("已是同盟")
                if (bond.relation < ALLIANCE_MIN_REL) return Result.Reject("关系不足$ALLIANCE_MIN_REL，不能结盟")
                done(bond.copy(allied = true, relation = clampRel(bond.relation + 10)), note = "缔结同盟")
            }
            Act.DECLARE_WAR -> {
                if (bond.atWar) return Result.Reject("已在交战")
                if (bond.allied) return Result.Reject("同盟不得直接宣战，先背盟/解盟")
                done(bond.copy(atWar = true, warDays = 0,
                    relation = min(bond.relation, DECLARE_WAR_REL)), note = "宣战")
            }
            Act.TRUCE -> {
                if (!bond.atWar) return Result.Reject("未交战，无需议和")
                if (bond.warDays < TRUCE_MIN_WAR_DAYS)
                    return Result.Reject("开战仅${bond.warDays}日，未满${TRUCE_MIN_WAR_DAYS}日不得议和")
                done(bond.copy(atWar = false, warDays = 0,
                    relation = clampRel(bond.relation + 10)), note = "停战议和，关系+10")
            }
            Act.TRIBUTE -> {
                if (amount <= 0) return Result.Reject("朝贡金额须为正")
                // 弱者朝贡强者才有效；强者给弱者叫赠礼不叫朝贡
                if (actor.power >= target.power) return Result.Reject("实力不弱于对方，朝贡名不正，请用赠礼")
                val delta = min(8, amount / 100).coerceAtLeast(1)
                done(bond.copy(relation = clampRel(bond.relation + delta)), note = "朝贡${amount}两，关系+$delta")
            }
            Act.THREATEN -> {
                if (bond.atWar) return Result.Reject("已交战，威胁无意义")
                val ratio = if (target.power == 0) Double.MAX_VALUE else actor.power.toDouble() / target.power
                if (ratio < THREATEN_MIN_POWER_RATIO) {
                    // 虚张声势被识破：关系反噬
                    done(bond.copy(relation = clampRel(bond.relation - 10)), note = "威胁被识破，关系-10")
                } else if (roll < 0.7) {
                    done(bond.copy(relation = clampRel(bond.relation - 5)), note = "对方屈服让步，关系-5")
                } else {
                    done(bond.copy(relation = clampRel(bond.relation - 15)), note = "对方宁死不屈，关系-15")
                }
            }
            Act.BETRAY -> {
                if (!bond.allied) return Result.Reject("非同盟无从背盟")
                done(bond.copy(allied = false,
                    relation = clampRel(bond.relation + BETRAY_REL_PENALTY)),
                    rep = BETRAY_REP_PENALTY, note = "背弃同盟，天下共知")
            }
        }
    }

    /** 关系绝对值校验（存档读入防损坏）。 */
    fun isSane(bond: Bond): Boolean =
        bond.relation in REL_MIN..REL_MAX && bond.warDays >= 0 &&
        !(bond.atWar && bond.allied) && abs(bond.relation) <= 100
}
