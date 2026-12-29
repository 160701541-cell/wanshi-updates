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
 * 3. [effectiveCloseness]/[effectiveResentment] 久疏衰减视图：D24 起
 *    衰减由 Relationships.settleDay 每日实扣进存档值，视图只回存档值，
 *    不再二次漂移（防双重衰减）。
 * 4. D26 雾规则：二度关系只进外圈——未探查时只露公开类（同乡/同年），
 *    亲族/姻亲/师生须探查（investigated 含对方 ID）才可见，与境界
 *    探查同一口径；一度关系（本人参与）不受雾影响，隐藏边仍走 reveal。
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
     * D26 雾规则判定：[viewerId] 看一条关系边是否可见。
     * 本人参与的一度边可见（隐藏边除外）；二度边未探查只露公开类
     * （同乡/同年），亲族/姻亲/师生/其他须 [investigated] 含任一端 ID。
     */
    fun isVisibleTo(
        rel: RelationshipState, viewerId: String,
        investigated: Set<String> = emptySet()
    ): Boolean {
        if (isHidden(rel)) return false
        if (rel.fromId == viewerId || rel.toId == viewerId) return true
        if (rel.kindEnum().publicKind) return true
        return rel.fromId in investigated || rel.toId in investigated
    }

    /**
     * D26 外圈：二度关系（朋友的朋友）只进外圈，不与一度混排、不全连。
     * 按雾规则过滤后每人只保留最强一条边，亲近绝对值降序。
     */
    fun outerRing(
        state: GameState, viewerId: String,
        investigated: Set<String> = emptySet()
    ): List<Tie> {
        val direct = neighbors(state, viewerId).map { it.otherId }.toSet()
        val best = linkedMapOf<String, Tie>()
        for (mid in direct) {
            for (tie in neighbors(state, mid)) {
                val other = tie.otherId
                if (other == viewerId || other in direct) continue
                if (!isVisibleTo(tie.relationship, viewerId, investigated)) continue
                val prev = best[other]
                if (prev == null || kotlin.math.abs(tie.relationship.closeness) >
                    kotlin.math.abs(prev.relationship.closeness)) {
                    best[other] = tie
                }
            }
        }
        return best.values.sortedByDescending {
            kotlin.math.abs(it.relationship.closeness)
        }
    }

    /**
     * 久疏衰减视图（D24 后口径）：衰减已由 Relationships.settleDay
     * 每日实扣（久疏亲近 ×0.999/日、亲族 ×0.9995），视图回存档值，
     * 不再按 idle 二次漂移。保留签名供旧调用方平滑迁移。
     */
    fun effectiveCloseness(rel: RelationshipState, today: Long): Int = rel.closeness

    /** 怨恨同理：settleDay 每日 ×0.995 实扣，视图不二次衰减。 */
    fun effectiveResentment(rel: RelationshipState, today: Long): Int = rel.resentment
}
