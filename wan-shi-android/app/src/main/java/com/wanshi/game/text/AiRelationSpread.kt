package com.wanshi.game.text

import kotlin.math.min
import kotlin.random.Random

/** 关系网传播：流言扩散衰减失真、仇恨恩情连带、集体态度聚合。 */
data class RelationEdge(val from: Int, val to: Int, val kind: String, val strength: Double) // kind: 亲属/邻里/同门/枢纽
data class Rumor(val id: Int, val text: String, val truth: Double, val sourceId: Int, var reach: MutableSet<Int> = mutableSetOf(), var credibility: Double = 1.0)

object AiRelationSpread {
    /** 流言沿关系网扩散一轮：每跳可信度衰减，传播者性格决定失真与半径。 */
    fun spreadRumor(rumor: Rumor, edges: List<RelationEdge>, npcs: Map<Int, NpcAiState>, rng: Random): Int {
        val frontier = rumor.reach.toList().ifEmpty { listOf(rumor.sourceId) }
        var newReach = 0
        for (src in frontier) {
            val speaker = npcs[src] ?: continue
            val radius = if (speaker.job in listOf("商贩", "衙役")) 1.6 else 1.0 // 枢纽人物扩散半径大
            for (e in edges.filter { it.from == src }) {
                if (e.to in rumor.reach) continue
                val p = min(0.95, e.strength * radius * rumor.credibility)
                if (rng.nextDouble() < p) { rumor.reach += e.to; newReach++ }
            }
        }
        rumor.credibility *= 0.85 // 每轮衰减
        return newReach
    }
    /** 仇恨连带：打了儿子老子记账，衰减系数入账；恩情同理。 */
    fun propagateGrudge(edges: List<RelationEdge>, npcs: Map<Int, NpcAiState>, victimId: Int, offenderId: Int, amount: Double, decay: Double = 0.5) {
        for (e in edges.filter { it.to == victimId && it.kind == "亲属" }) {
            val kin = npcs[e.from] ?: continue
            kin.grudges[offenderId] = (kin.grudges[offenderId] ?: 0.0) + amount * decay * e.strength
        }
    }
    fun propagateFavor(edges: List<RelationEdge>, npcs: Map<Int, NpcAiState>, beneficiaryId: Int, helperId: Int, amount: Double, decay: Double = 0.4) {
        for (e in edges.filter { it.to == beneficiaryId && it.kind == "亲属" }) {
            val kin = npcs[e.from] ?: continue
            kin.favors[helperId] = (kin.favors[helperId] ?: 0.0) + amount * decay * e.strength
        }
    }
    /** 集体态度：个体态度加权聚合，枢纽放大。返回 -100..100。 */
    fun collectiveAttitude(npcs: Collection<NpcAiState>, targetId: Int): Double {
        if (npcs.isEmpty()) return 0.0
        var sum = 0.0; var wsum = 0.0
        for (n in npcs) {
            val w = if (n.job in listOf("商贩", "衙役")) 2.0 else 1.0
            val att = (n.favors[targetId] ?: 0.0) - (n.grudges[targetId] ?: 0.0)
            sum += att * w; wsum += w
        }
        return (sum / wsum).coerceIn(-100.0, 100.0)
    }
}
