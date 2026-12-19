package com.wanshi.game

import kotlin.math.max
import kotlin.math.min

/**
 * 自走棋式战斗与大规模战争（用户拍板：不要回合制）。
 * 战前布阵/预设决定胜负，开打自动结算，玩家观战；
 * 个人战/军团战/国战分层展示，人数以建制单位结算，不逐人渲染。
 * 战前多年发育、粮草调度、预警情报、常备军与援军驰援决定战局；
 * 偷袭无布阵时间，平时预设的护卫/警戒/法宝丹药生效，
 * 战后处置由偷袭 NPC 的人设目的决定。
 */
object War {
    data class Unit(
        val name: String, val type: String, val row: Int,
        var count: Int, val power: Int, var morale: Int = 70
    ) {
        fun strength(): Double =
            count * power * (0.5 + morale / 100.0) * (if (row == 0) 1.0 else 0.85)
    }

    data class BattleResult(
        val tier: String, val playerWon: Boolean,
        val playerLosses: Int, val enemyLosses: Int,
        val log: List<String>, val retreated: Boolean = false
    )

    fun tierOf(total: Int): String = when {
        total < 50 -> "个人战"
        total < 5000 -> "军团战"
        else -> "国战"
    }

    /** 分层展示说明：缩放层级切换，不逐人渲染。 */
    fun tierDisplay(total: Int): String = when (tierOf(total)) {
        "个人战" -> "个人战：1v1/小队对峙特写，双方血条境界可见"
        "军团战" -> "军团战：部队方块/旗帜/兵种图标+人数士气，地图式推演"
        else -> "国战：区域级战线推进，建制单位结算，关键节点特写（主将单挑/法宝对轰）"
    }

    private fun hash(seed: String): Int {
        var h = 2166136261L
        for (c in seed) { h = h xor c.code.toLong(); h *= 16777619L }
        return (h and 0x7fffffff).toInt()
    }

    /**
     * 自动结算：战术预设（集火/保后排/撤退阈值%）、粮草、士气、
     * 地形、将领境界共同决定。确定性：同种子同结果。
     */
    fun autoBattle(
        player: List<Unit>, enemy: List<Unit>, tactic: String,
        retreatAtPercent: Int, grainDays: Int, terrainBonus: Int,
        generalRealm: Int, seed: String
    ): BattleResult {
        val p = player.map { it.copy() }.toMutableList()
        val e = enemy.map { it.copy() }.toMutableList()
        val total = p.sumOf { it.count } + e.sumOf { it.count }
        val log = mutableListOf<String>()
        log += tierDisplay(total)
        val pStart = max(1, p.sumOf { it.count })
        var tick = 0
        var retreated = false
        while (p.any { it.count > 0 } && e.any { it.count > 0 } && tick < 60) {
            tick++
            // 粮草：断粮士气崩
            if (tick > grainDays * 6) p.forEach { it.morale = max(0, it.morale - 8) }
            fun strike(atk: MutableList<Unit>, def: MutableList<Unit>, isPlayer: Boolean) {
                for (u in atk.filter { it.count > 0 }) {
                    val alive = def.filter { it.count > 0 }
                    if (alive.isEmpty()) break
                    val target = when {
                        isPlayer && tactic.contains("集火") -> alive.minByOrNull { it.count }!!
                        isPlayer && tactic.contains("保后排") ->
                            alive.filter { it.row == 0 }.firstOrNull() ?: alive.first()
                        else -> alive.filter { it.row == 0 }.firstOrNull() ?: alive.first()
                    }
                    val jitter = 85 + hash(seed + tick + u.name) % 31
                    var dmg = u.strength() * jitter / 100.0 / max(1, target.power)
                    if (isPlayer) dmg *= (100 + terrainBonus + generalRealm * 4) / 100.0
                    val loss = min(target.count, max(if (u.count > 0) 1 else 0, dmg.toInt() / 10))
                    target.count -= loss
                    if (tick <= 3 || target.count == 0) {
                        log += u.name + "（" + u.type + "×" + u.count + "）冲击" +
                            target.name + "，敌损" + loss + "，余" + target.count
                    }
                }
            }
            strike(p, e, true)
            strike(e, p, false)
            val pNow = p.sumOf { it.count }
            if (retreatAtPercent > 0 && pNow * 100 / pStart <= retreatAtPercent &&
                e.any { it.count > 0 }) {
                retreated = true
                log += "伤亡触及预设撤退阈值（" + retreatAtPercent + "%），全军按预设撤退保全建制"
                break
            }
        }
        val pLoss = pStart - p.sumOf { it.count }
        val eLoss = enemy.sumOf { it.count } - e.sumOf { it.count }
        val won = !retreated && e.all { it.count <= 0 }
        log += if (won) "敌军溃散，此战告捷" else if (retreated) "撤退成功，保留再战之力" else "我军败退"
        return BattleResult(tierOf(total), won, pLoss, eLoss, log, retreated)
    }

    /** 战争潜力：战前多年发育（人口/产业/军备/粮仓/城防）。 */
    fun warPotential(population: Int, industry: Int, arms: Int, granary: Int, walls: Int): Int =
        (population / 100 + industry * 2 + arms * 3 + granary * 2 + walls * 2).coerceIn(0, 1000)

    /** 预警情报：隐患积攒可见征兆，提前侦知敌军集结。 */
    fun warningLevel(state: GameState): Int =
        max(state.hazardWar, state.hazardSectWar).coerceIn(0, 100)

    fun warningText(state: GameState): String = when {
        warningLevel(state) >= 80 -> "边境烽火已燃，敌军集结完毕，突袭随时可能发生，常备军与城防先顶"
        warningLevel(state) >= 50 -> "边境摩擦、征兵征粮，探子回报敌军正在集结，可提前动员布防"
        warningLevel(state) >= 25 -> "流言四起，商队绕道，似有兵戈征兆"
        else -> "四境暂安，无明显战争征兆"
    }

    /** 援军驰援：按距离延迟到达，动员速度受发育影响。 */
    fun reinforcementTicks(distance: Int, mobilization: Int): Int =
        max(1, distance * 2 - mobilization / 20)

    // ---- 状态字段编码（armyUnits: 名称|兵种|排|人数|战力） ----
    fun encodeUnit(u: Unit): String =
        listOf(u.name, u.type, u.row, u.count, u.power).joinToString("|")

    fun decodeUnit(s: String): Unit? {
        val p = s.split("|")
        if (p.size < 5) return null
        return Unit(p[0], p[1], p[2].toIntOrNull() ?: 0,
            p[3].toIntOrNull() ?: 0, p[4].toIntOrNull() ?: 10)
    }

    fun playerUnits(state: GameState): List<Unit> {
        val units = state.armyUnits.mapNotNull { decodeUnit(it) }.toMutableList()
        units += Unit(state.name, "主将", 0, 1, 30 + Cultivation.realmIndex(state) * 25)
        if (state.guardCount > 0) units += Unit("护卫队", "护卫", 0, state.guardCount, 18)
        if ((state.petBeast).isNotBlank()) units += Unit(state.petBeast, "妖兽", 0, 1, 40)
        // 同盟驰援：边境敌对时朝廷盟友发兵，无同盟为 0 不改平衡。
        val allies = Diplomacy.courtReinforcement(state)
        if (allies > 0) units += Unit("盟军驰援", "援军", 0, allies, 16)
        return units
    }

    fun isWarCommand(input: String): Boolean =
        listOf("布阵", "战术", "雇护卫", "警戒", "征兵", "粮草", "军团", "国战", "战争推演", "赎金", "逃脱")
            .any { input.contains(it) }

    fun command(state: GameState, input: String): String {
        val day = state.year * 360L + state.month * 30L + state.day
        return when {
            input.contains("布阵") || input.contains("战术") -> {
                state.formationPreset = when {
                    input.contains("集火") -> "集火"
                    input.contains("保后排") -> "保后排"
                    input.contains("撤退") -> "撤退30"
                    else -> "均衡"
                }
                "战前布阵预设已定：" + state.formationPreset +
                    "。开打后自动战斗，不给临场准备时间，站位/兵种/法宝丹药/将领技能时机皆按预设执行。"
            }
            input.contains("雇护卫") -> {
                val n = input.filter { it.isDigit() }.toIntOrNull() ?: 5
                val cost = n * 20
                if (state.silver < cost) "雇" + n + "名护卫需" + cost + "两，现银不足。"
                else {
                    state.silver -= cost; state.guardCount += n
                    "雇下" + n + "名护卫随行（共" + state.guardCount + "人），偷袭时先顶在前面。花费" + cost + "两。"
                }
            }
            input.contains("警戒") -> {
                state.alertStance = if (input.contains("放松")) 0 else 1
                if (state.alertStance == 1) "已进入警戒状态：法宝丹药随身、护卫轮值，偷袭时反应更快，但体力消耗略增。"
                else "已放松警戒。"
            }
            input.contains("征兵") -> {
                val n = input.filter { it.isDigit() }.toIntOrNull() ?: 100
                val cost = n * 2
                if (state.silver < cost) "征兵" + n + "需军饷" + cost + "两，现银不足。发育多年攒下的家底决定能养多少兵。"
                else {
                    state.silver -= cost
                    val type = when {
                        input.contains("骑") -> "骑兵"; input.contains("弓") -> "弓兵"
                        input.contains("修士") -> "修士团"; else -> "步兵"
                    }
                    val power = when (type) { "骑兵" -> 16; "弓兵" -> 14; "修士团" -> 60; else -> 12 }
                    state.armyUnits += encodeUnit(Unit(type + "营", type, if (type == "弓兵") 1 else 0, n, power))
                    "征募" + type + n + "人编入建制，花费军饷" + cost + "两。现有部队：" +
                        state.armyUnits.mapNotNull { decodeUnit(it) }.joinToString("、") { it.name + "×" + it.count }
                }
            }
            input.contains("粮草") -> {
                val n = input.filter { it.isDigit() }.toIntOrNull() ?: 100
                val cost = n / 2
                if (state.silver < cost) "购粮" + n + "石需" + cost + "两，现银不足。"
                else {
                    state.silver -= cost; state.grainStock += n
                    "粮草入仓" + n + "石（共" + state.grainStock + "石）。补给线断了士气会崩，粮仓是多年发育的底气。"
                }
            }
            input.contains("赎金") || input.contains("逃脱") -> captiveCommand(state, input, day)
            else -> warSimulation(state, input, day)
        }
    }

    private fun captiveCommand(state: GameState, input: String, day: Long): String {
        if (state.captiveUntilDay < day) return "你并未被俘。"
        return if (input.contains("赎金")) {
            val ransom = 100
            if (state.silver < ransom) "赎金" + ransom + "两，现银不足，只能等家人筹措或寻机逃脱。"
            else {
                state.silver -= ransom; state.captiveUntilDay = -1
                state.journal += "交赎金" + ransom + "两，脱离俘虏之身。"
                "交了赎金" + ransom + "两，对方按约放人。"
            }
        } else {
            val ok = hash(state.name + day) % 100 < 35 + state.guardCount * 2
            if (ok) {
                state.captiveUntilDay = -1
                state.journal += "趁夜逃脱囚禁。"
                "趁守卫换班，你逃了出来。"
            } else "逃脱失败，被加了镣铐，守卫更严了。"
        }
    }

    private fun warSimulation(state: GameState, input: String, day: Long): String {
        val enemyScale = when {
            input.contains("国战") -> 20000
            input.contains("军团") -> 800
            else -> 30
        }
        val enemy = listOf(
            Unit("敌步兵营", "步兵", 0, enemyScale * 6 / 10, 12),
            Unit("敌骑兵营", "骑兵", 0, enemyScale * 2 / 10, 16),
            Unit("敌弓兵营", "弓兵", 1, enemyScale * 2 / 10, 14)
        )
        val grainDays = if (state.grainStock > 0) max(1, state.grainStock / 50) else 1
        val result = autoBattle(
            playerUnits(state), enemy, state.formationPreset,
            if (state.formationPreset.contains("撤退")) 30 else 0,
            grainDays, if (state.location == "山林") 10 else 0,
            Cultivation.realmIndex(state), state.name + day + input
        )
        // 伤亡真实扣除建制
        var lossesLeft = result.playerLosses
        val updated = state.armyUnits.mapNotNull { decodeUnit(it) }.map { u ->
            val cut = min(u.count, lossesLeft); lossesLeft -= cut
            encodeUnit(u.copy(count = u.count - cut))
        }.filter { (decodeUnit(it)?.count ?: 0) > 0 }
        state.armyUnits.clear(); state.armyUnits.addAll(updated)
        state.grainStock = max(0, state.grainStock - 20)
        state.warLog += result.tier + " " + (if (result.playerWon) "胜" else "败") +
            " 损" + result.playerLosses + " 歼" + result.enemyLosses
        if (state.warLog.size > 20) state.warLog.removeAt(0)
        state.journal += result.tier + "推演：" + result.log.last()
        return warningText(state) + "\n" + result.log.joinToString("\n") +
            "\n粮草余" + state.grainStock + "石。策略在战前与调度，开打后只能观战。"
    }

    // ---- 偷袭 ----
    enum class AmbushIntent { LOOT, REVENGE, CAPTURE, SILENCE }

    fun intentOf(person: PersonState, resentment: Int): AmbushIntent = when {
        resentment >= 60 -> AmbushIntent.REVENGE
        person.goal.contains("守") || person.occupation.contains("守") -> AmbushIntent.CAPTURE
        person.wealth < 50 -> AmbushIntent.LOOT
        else -> AmbushIntent.SILENCE
    }

    /**
     * 路途偷袭：不可预知，无布阵时间；护卫/警戒/境界/随身丹药决定结果。
     * 返回 null 表示未发生。处置由偷袭者人设目的决定。
     */
    fun checkAmbush(state: GameState, routeKey: String): String? {
        val day = state.year * 360L + state.month * 30L + state.day
        val risk = 4 + (100 - state.townSecurity) / 10 + warningLevel(state) / 20 -
            state.alertStance * 3
        if (hash(state.name + routeKey + day) % 100 >= risk) return null
        val attacker = state.people.maxByOrNull {
            Relationships.ofPerson(state, it).resentment
        } ?: return null
        val resentment = Relationships.ofPerson(state, attacker).resentment
        val intent = intentOf(attacker, resentment)
        val defense = state.guardCount * 6 + state.alertStance * 15 +
            Cultivation.realmIndex(state) * 20 +
            if ((state.inventory["止血散"] ?: 0) > 0) 8 else 0
        val attack = 30 + hash(attacker.id + day) % 50
        if (defense >= attack) {
            state.journal += "路遇" + attacker.name + "偷袭，护卫与预设生效，击退来敌。"
            return "半路杀出" + attacker.name + "偷袭！幸亏提前有准备（护卫" +
                state.guardCount + "人" + (if (state.alertStance == 1) "、警戒状态" else "") +
                "），将其击退。能不能打过，全看平时准备。"
        }
        return when (intent) {
            AmbushIntent.LOOT -> {
                val taken = min(state.silver, 30 + hash(routeKey) % 70)
                state.silver -= taken; attacker.wealth += taken
                state.health = max(0, state.health - 15)
                state.journal += "被" + attacker.name + "劫财" + taken + "两。"
                attacker.name + "为劫财偷袭，搜刮走" + taken + "两后遁去，你受了轻伤。"
            }
            AmbushIntent.CAPTURE -> {
                state.captiveUntilDay = day + 7
                state.journal += "被" + attacker.name + "俘虏，可交赎金或寻机逃脱。"
                attacker.name + "将你擒下关押。可输入「交赎金」或「逃脱」，也可等家人来救。"
            }
            AmbushIntent.REVENGE -> {
                state.maimed = min(3, state.maimed + 1)
                state.health = max(0, state.health - 40)
                state.injuryLevel = min(3, state.injuryLevel + 1)
                state.journal += "被" + attacker.name + "寻仇打残，需长期治疗。"
                attacker.name + "寻仇而来，将你打成重伤伤残（伤残" + state.maimed +
                    "级，影响属性，需医馆长期治疗）。"
            }
            AmbushIntent.SILENCE -> {
                state.health = max(0, state.health - 60)
                state.injuryLevel = 3
                state.journal += "遭" + attacker.name + "灭口偷袭，九死一生。"
                attacker.name + "下死手灭口，你拼死逃出，气血大损，险些丧命——若真死了，便由后代继承或绝代新档。"
            }
        }
    }

    fun summary(state: GameState): String {
        val units = state.armyUnits.mapNotNull { decodeUnit(it) }
        return "布阵预设：" + state.formationPreset + " · 护卫" + state.guardCount +
            "人 · 警戒" + (if (state.alertStance == 1) "开" else "关") +
            " · 部队" + units.sumOf { it.count } + "人（" +
            units.joinToString("、") { it.name + "×" + it.count } + "）· 粮草" +
            state.grainStock + "石 · " + warningText(state) +
            (if (Diplomacy.courtReinforcement(state) > 0)
                " · 盟军可驰援" + Diplomacy.courtReinforcement(state) + "人" else "") +
            (if (state.warLog.isNotEmpty()) "\n最近战报：" + state.warLog.last() else "")
    }
}
