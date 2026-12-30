package com.wanshi.game.text

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** 内置AI个体层：需求驱动 + 效用AI。算法提议、引擎校验结算。离线本地、种子确定性。 */
enum class Need { FOOD, MONEY, SAFETY, BELONG, DIGNITY, CULTIVATE, LIFESPAN }

data class AiPersonality(val brave: Double, val greedy: Double, val loyal: Double, val tough: Double) // 各 -1..1

enum class AiAction { WORK, TRADE, BORROW, STEAL, MIGRATE, JOIN_FACTION, COURT, MARRY, REVENGE, HELP, CULTIVATE, REST, FLEE }

data class NpcAiState(
    val id: Int, val name: String, var age: Int, val job: String,
    var silver: Int, var married: Boolean = false, var spouseId: Int = -1,
    var town: String = "柳溪镇", var alive: Boolean = true,
    val personality: AiPersonality,
    val needs: MutableMap<Need, Double> = Need.values().associateWith { 60.0 }.toMutableMap(), // 满足度0..100
    val grudges: MutableMap<Int, Double> = mutableMapOf(), // 对他人旧怨
    val favors: MutableMap<Int, Double> = mutableMapOf()
)

data class DecisionTrace(val npcId: Int, val day: Int, val action: AiAction, val targetId: Int, val scores: Map<AiAction, Double>, val reason: String)

object AiNeedsUtility {
    fun decayDay(n: NpcAiState, drought: Double = 0.0, hazard: Double = 0.0) {
        fun d(k: Need, v: Double) { n.needs[k] = max(0.0, (n.needs[k] ?: 60.0) - v) }
        d(Need.FOOD, 3.0 + drought * 5); d(Need.MONEY, 4.0); d(Need.SAFETY, hazard * 8)
        d(Need.BELONG, if (n.married) 1.0 else 2.5); d(Need.DIGNITY, 0.5)
        d(Need.CULTIVATE, 2.0); d(Need.LIFESPAN, if (n.age > 50) 1.5 else 0.2)
    }
    private fun pressure(n: NpcAiState, k: Need) = (100.0 - (n.needs[k] ?: 60.0)) / 100.0 // 0..1
    private fun curve(x: Double) = x * x * (3 - 2 * x) // 分段平滑防线性可预测

    fun scoreAll(n: NpcAiState, peers: List<NpcAiState>, rng: Random): Map<AiAction, Double> {
        val p = n.personality
        val wMoney = 1.0 + p.greedy * 0.6; val wRisk = 1.0 - p.brave * 0.5
        val maxGrudge = n.grudges.values.maxOrNull() ?: 0.0
        val s = mutableMapOf<AiAction, Double>()
        s[AiAction.WORK] = curve(pressure(n, Need.MONEY)) * wMoney + curve(pressure(n, Need.FOOD)) * 0.8
        s[AiAction.TRADE] = curve(pressure(n, Need.MONEY)) * wMoney * (if (n.job == "商贩") 1.4 else 0.6)
        s[AiAction.BORROW] = curve(pressure(n, Need.FOOD)) * 0.9 - (if (n.silver > 200) 0.5 else 0.0)
        s[AiAction.STEAL] = curve(pressure(n, Need.FOOD)) * curve(pressure(n, Need.MONEY)) * 1.6 * (1 - max(0.0, p.loyal)) / wRisk
        s[AiAction.MIGRATE] = if ((n.needs[Need.SAFETY] ?: 60.0) < 40) curve(pressure(n, Need.SAFETY)) * 1.5 else -1.0 + curve(pressure(n, Need.FOOD)) * 0.7 - pressure(n, Need.BELONG) * 0.3
        s[AiAction.JOIN_FACTION] = if ((n.needs[Need.SAFETY] ?: 60.0) < 50) curve(pressure(n, Need.SAFETY)) else -1.0 + curve(pressure(n, Need.DIGNITY)) * 0.6 + curve(pressure(n, Need.CULTIVATE)) * 0.5
        s[AiAction.COURT] = if (!n.married && n.age in 16..45) curve(pressure(n, Need.BELONG)) * 1.3 else -1.0
        s[AiAction.MARRY] = -1.0 // 由COURT成功转化
        s[AiAction.REVENGE] = curve(min(1.0, maxGrudge / 100.0)) * (1.0 + p.tough * 0.5) / wRisk
        s[AiAction.HELP] = (0.3 + max(0.0, p.loyal) * 0.7) * (1 - pressure(n, Need.FOOD))
        s[AiAction.CULTIVATE] = curve(pressure(n, Need.CULTIVATE)) + curve(pressure(n, Need.LIFESPAN)) * 0.8
        s[AiAction.REST] = 0.25
        s[AiAction.FLEE] = if ((n.needs[Need.SAFETY] ?: 60.0) < 30) curve(pressure(n, Need.SAFETY)) * 1.8 / wRisk else -1.0
        return s.mapValues { it.value + rng.nextDouble(-0.03, 0.03) } // 种子噪声防克隆同决策
    }

    /** 选Top1并结算（引擎校验：钱/人/规则，不过降级次选）。返回留痕。 */
    fun decideAndSettle(n: NpcAiState, peers: List<NpcAiState>, day: Int, rng: Random, log: MutableList<String>): DecisionTrace {
        val scores = scoreAll(n, peers, rng)
        val ranked = scores.entries.sortedByDescending { it.value }
        for ((action, _) in ranked) {
            val target = pickTarget(n, peers, action, rng)
            if (settle(n, action, target, rng, log, day)) {
                return DecisionTrace(n.id, day, action, target?.id ?: -1, scores, reasonOf(n, action))
            }
        }
        return DecisionTrace(n.id, day, AiAction.REST, -1, scores, "无可行行动，休整")
    }
    private fun pickTarget(n: NpcAiState, peers: List<NpcAiState>, a: AiAction, rng: Random): NpcAiState? = when (a) {
        AiAction.REVENGE -> n.grudges.maxByOrNull { it.value }?.let { g -> peers.firstOrNull { it.id == g.key } }
        AiAction.COURT -> peers.filter { it.id != n.id && !it.married && it.age in 16..45 && it.town == n.town }.randomOrNull(rng)
        AiAction.HELP, AiAction.BORROW -> peers.filter { it.id != n.id && it.town == n.town }.randomOrNull(rng)
        else -> null
    }
    private fun settle(n: NpcAiState, a: AiAction, t: NpcAiState?, rng: Random, log: MutableList<String>, day: Int): Boolean {
        fun up(k: Need, v: Double) { n.needs[k] = min(100.0, (n.needs[k] ?: 60.0) + v) }
        when (a) {
            AiAction.WORK -> { val earn = 15 + rng.nextInt(20); n.silver += earn; up(Need.MONEY, 12.0); up(Need.FOOD, 16.0) }
            AiAction.TRADE -> { if (n.silver < 50) return false; val gain = rng.nextInt(-20, 60); n.silver += gain; up(Need.MONEY, if (gain > 0) 15.0 else -5.0) }
            AiAction.BORROW -> { if (t == null || t.silver < 30) return false; t.silver -= 30; n.silver += 30; up(Need.FOOD, 20.0); n.favors[t.id] = (n.favors[t.id] ?: 0.0) + 10 }
            AiAction.STEAL -> { if (rng.nextDouble() < 0.4) { n.grudges[-999] = (n.grudges[-999] ?: 0.0) + 5; log += "第${day}天 ${n.name}行窃被察觉，镇上记了一笔"; up(Need.DIGNITY, -10.0) } else { n.silver += 40; up(Need.FOOD, 25.0) } }
            AiAction.MIGRATE -> { val from = n.town; n.town = listOf("青河县", "临江府", "邻村").random(rng); up(Need.SAFETY, 30.0); log += "第${day}天 ${n.name}自${from}迁往${n.town}" }
            AiAction.JOIN_FACTION -> { up(Need.SAFETY, 20.0); up(Need.DIGNITY, 10.0); log += "第${day}天 ${n.name}投靠势力求庇护" }
            AiAction.COURT -> { if (t == null) return false
                if (rng.nextDouble() < 0.35 + (n.favors[t.id] ?: 0.0) / 200.0) { n.married = true; t.married = true; n.spouseId = t.id; t.spouseId = n.id; up(Need.BELONG, 40.0); t.needs[Need.BELONG] = min(100.0, (t.needs[Need.BELONG] ?: 60.0) + 40); log += "第${day}天 ${n.name}与${t.name}成亲" }
                else { up(Need.BELONG, 5.0); log += "第${day}天 ${n.name}向${t.name}提亲未成" } }
            AiAction.REVENGE -> { if (t == null) return false; t.grudges[n.id] = (t.grudges[n.id] ?: 0.0) + 25; n.grudges[t.id] = max(0.0, (n.grudges[t.id] ?: 0.0) - 30); up(Need.DIGNITY, 20.0); log += "第${day}天 ${n.name}向${t.name}寻仇，结怨加深" }
            AiAction.HELP -> { if (t == null) return false; t.favors[n.id] = (t.favors[n.id] ?: 0.0) + 12; up(Need.BELONG, 8.0); log += "第${day}天 ${n.name}帮了${t.name}一把" }
            AiAction.CULTIVATE -> up(Need.CULTIVATE, 18.0)
            AiAction.FLEE -> { n.town = "邻村"; up(Need.SAFETY, 35.0); log += "第${day}天 ${n.name}避祸逃往邻村" }
            else -> { if (n.silver >= 10) { n.silver -= 10; up(Need.FOOD, 20.0) } else up(Need.FOOD, 3.0) }
        }
        if ((n.needs[Need.FOOD] ?: 60.0) <= 0.0) { n.alive = false; log += "第${day}天 ${n.name}饿死" }
        return true
    }
    private fun reasonOf(n: NpcAiState, a: AiAction): String {
        val worst = n.needs.minByOrNull { it.value }?.key
        return "最紧缺=$worst 银两=${n.silver} 选$a"
    }
}
