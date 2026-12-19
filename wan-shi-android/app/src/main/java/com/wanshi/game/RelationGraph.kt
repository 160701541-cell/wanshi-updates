package com.wanshi.game

/**
 * 线30 关系网：NPC 与 NPC 之间的关系 + 关系图查询。
 *
 * 旧版关系表只以目标 ID 为键、fromId 恒为 player，NPC 之间存不下
 * 关系（同目标多条互相覆盖），世界只围着玩家转，违「玩家与 NPC
 * 规则对称」。本文件补三件事：
 * 1. [seedNpcWeb] 确定性播种 NPC-NPC 关系网：同地为同乡/同行，
 *    异地稀疏播「隐藏·旧识/恩怨」——看似无关的 NPC 之间有隐藏链，
 *    未揭示前不进关系图（kind 前缀「隐藏·」，无须改存档格式）。
 * 2. [neighbors]/[path]/[strongest] 供无限画布关系图牵线查询：
 *    无向边（任一方向有记录即连通），BFS 找最短关系链。
 * 3. [effectiveCloseness]/[effectiveResentment] 久疏衰减的只读视图：
 *    lastInteractionDay 此前只写不读，十年不来往亲近不降不合常理；
 *    衰减只算视图不改存档值，阈值判定逐步切到视图口径。
 */
object RelationGraph {
    const val HIDDEN_PREFIX = "隐藏·"

    data class Tie(val otherId: String, val relationship: RelationshipState, val outgoing: Boolean)

    fun isHidden(rel: RelationshipState): Boolean = rel.kind.startsWith(HIDDEN_PREFIX)

    /**
     * 幂等播种：已有任一 NPC-NPC 记录（键含 '>'）即视为已播种，
     * 返回新增条数。值由双方 ID 哈希确定性推导，同一对人两个方向
     * 数值不同（我亲近你 ≠ 你亲近我），重开新档结果一致。
     */
    fun seedNpcWeb(state: GameState): Int {
        if (state.relationships.keys.any { it.contains('>') }) return 0
        var added = 0
        val people = state.people
        for (i in people.indices) {
            for (j in i + 1 until people.size) {
                val a = people[i]
                val b = people[j]
                val kind = when {
                    a.location == b.location && a.occupation == b.occupation -> "同行"
                    a.location == b.location -> "同乡"
                    hash(a.id, b.id, 7) % 23 == 0 -> HIDDEN_PREFIX + "恩怨"
                    hash(a.id, b.id, 7) % 17 == 0 -> HIDDEN_PREFIX + "旧识"
                    else -> continue
                }
                added += seedDirection(state, a.id, b.id, kind)
                added += seedDirection(state, b.id, a.id, kind)
            }
        }
        return added
    }

    private fun seedDirection(state: GameState, fromId: String, toId: String, kind: String): Int {
        val key = Relationships.key(fromId, toId)
        if (state.relationships.containsKey(key)) return 0
        val rel = when {
            kind == HIDDEN_PREFIX + "恩怨" -> RelationshipState(
                fromId = fromId, toId = toId, kind = kind,
                closeness = -30 - hash(fromId, toId, 1) % 31,
                trust = hash(fromId, toId, 2) % 16,
                respect = hash(fromId, toId, 3) % 41,
                resentment = 40 + hash(fromId, toId, 4) % 41
            )
            kind == HIDDEN_PREFIX + "旧识" -> RelationshipState(
                fromId = fromId, toId = toId, kind = kind,
                closeness = 35 + hash(fromId, toId, 1) % 31,
                trust = 30 + hash(fromId, toId, 2) % 41,
                respect = hash(fromId, toId, 3) % 51,
                resentment = hash(fromId, toId, 4) % 11
            )
            else -> {
                val closeness = hash(fromId, toId, 1) % 81 - 20
                RelationshipState(
                    fromId = fromId, toId = toId, kind = kind,
                    closeness = closeness,
                    trust = hash(fromId, toId, 2) % 61,
                    respect = hash(fromId, toId, 3) % 51,
                    resentment = if (closeness < 0) -closeness / 2 else hash(fromId, toId, 4) % 11
                )
            }
        }
        state.relationships[key] = rel
        return 1
    }

    /** 非负确定性哈希（String.hashCode 跨运行稳定）。 */
    private fun hash(a: String, b: String, salt: Int): Int =
        Math.floorMod(a.hashCode() * 31 + b.hashCode() + salt * 101, 1_000_003)

    /** 某人的全部关系边（出+入），隐藏边默认不露面。 */
    fun neighbors(state: GameState, id: String, includeHidden: Boolean = false): List<Tie> =
        state.relationships.values
            .filter { (it.fromId == id || it.toId == id) && (includeHidden || !isHidden(it)) }
            .map { rel ->
                if (rel.fromId == id) Tie(rel.toId, rel, outgoing = true)
                else Tie(rel.fromId, rel, outgoing = false)
            }
            .sortedByDescending { kotlin.math.abs(it.relationship.closeness) }

    fun strongest(state: GameState, id: String, limit: Int = 5): List<Tie> =
        neighbors(state, id).take(limit.coerceAtLeast(0))

    /**
     * 两人之间最短关系链（含两端 ID），无链返回空表。
     * 隐藏边默认不参与——牵出隐藏链须先 [reveal] 或显式 includeHidden。
     */
    fun path(
        state: GameState, fromId: String, toId: String,
        includeHidden: Boolean = false, maxDepth: Int = 6
    ): List<String> {
        if (fromId == toId) return listOf(fromId)
        val prev = mutableMapOf<String, String?>(fromId to null)
        var frontier = listOf(fromId)
        var depth = 0
        while (frontier.isNotEmpty() && depth < maxDepth) {
            val next = mutableListOf<String>()
            for (node in frontier) {
                for (tie in neighbors(state, node, includeHidden)) {
                    if (tie.otherId in prev) continue
                    prev[tie.otherId] = node
                    if (tie.otherId == toId) {
                        val chain = mutableListOf(toId)
                        var cur: String? = node
                        while (cur != null) {
                            chain.add(cur)
                            cur = prev[cur]
                        }
                        return chain.reversed()
                    }
                    next.add(tie.otherId)
                }
            }
            frontier = next
            depth++
        }
        return emptyList()
    }

    /** 揭示一对人的隐藏关系（双向去前缀）；本无隐藏返回 false。 */
    fun reveal(state: GameState, aId: String, bId: String): Boolean {
        var revealed = false
        for ((from, to) in listOf(aId to bId, bId to aId)) {
            val rel = state.relationships[Relationships.key(from, to)] ?: continue
            if (isHidden(rel)) {
                state.relationships[Relationships.key(from, to)] =
                    rel.copy(kind = rel.kind.removePrefix(HIDDEN_PREFIX))
                revealed = true
            }
        }
        return revealed
    }

    /**
     * 久疏衰减视图：30 天内不衰减，其后每 30 天亲近向 0 漂移 1 点，
     * 家人减半（血缘不因疏远清零）。从未互动（-1）不衰减。
     */
    fun effectiveCloseness(rel: RelationshipState, today: Long): Int {
        if (rel.lastInteractionDay < 0) return rel.closeness
        val idle = today - rel.lastInteractionDay
        if (idle <= 30) return rel.closeness
        var drift = ((idle - 30) / 30).toInt()
        if (rel.kind.startsWith("家人")) drift /= 2
        return when {
            rel.closeness > 0 -> maxOf(0, rel.closeness - drift)
            rel.closeness < 0 -> minOf(0, rel.closeness + drift)
            else -> 0
        }
    }

    /** 怨恨衰减更慢：每 90 天降 1 点，记仇比记恩久。 */
    fun effectiveResentment(rel: RelationshipState, today: Long): Int {
        if (rel.lastInteractionDay < 0) return rel.resentment
        val idle = today - rel.lastInteractionDay
        if (idle <= 90) return rel.resentment
        return maxOf(0, rel.resentment - ((idle - 90) / 90).toInt())
    }
}
