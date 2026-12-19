package com.wanshi.game

import kotlin.math.max

/**
 * P4.2 区域旅行与路途风险：在既有区域路线图耗时之上，旅行方式
 * （步行 / 雇车 / 骑乘）有时间、体力、银钱成本差异，先校验后
 * 结算、拒绝不扣资源。路途风险由路程、时段、季节（P4.1）与
 * 地方治安（P3.6 townSecurity）确定性决定，长途才可能遭遇
 * 野兽、盘查、商队或迷路；遭遇后果有限、不堵主线、不凭空
 * 生成资产（商队只给消息，野兽只伤人，盘查只收过路钱）。
 * 遭遇冷却按路线持久化（travelLog），同一路线同日不重复遭遇。
 */
object Travel {
    enum class Mode(val label: String) {
        WALK("步行"), CART("雇车"), RIDE("骑乘")
    }

    data class Plan(val mode: Mode, val minutes: Int, val stamina: Int, val silver: Int)

    /** Direct road minutes between places; null when no road is known. */
    private val routes = mapOf(
        "柳溪镇" to mapOf("集市" to 10, "镇外田地" to 25, "溪边" to 20, "山林" to 55, "山中古观" to 100, "医馆" to 8, "作坊" to 12, "书斋" to 10, "静室" to 18, "住处" to 8, "青河县" to 180),
        "青河县" to mapOf("柳溪镇" to 180, "临江府" to 360, "修仙坊市" to 30, "山林" to 240, "山中古观" to 280, "北境边塞" to 600),
        "临江府" to mapOf("青河县" to 360, "东海渔港" to 420),
        "修仙坊市" to mapOf("青河县" to 30, "山中古观" to 270),
        "集市" to mapOf("柳溪镇" to 10, "医馆" to 12, "作坊" to 15, "书斋" to 12),
        "镇外田地" to mapOf("柳溪镇" to 25, "山林" to 35, "溪边" to 25),
        "溪边" to mapOf("柳溪镇" to 20, "镇外田地" to 25, "山林" to 30),
        "山林" to mapOf("柳溪镇" to 55, "镇外田地" to 35, "溪边" to 30, "山中古观" to 45, "青河县" to 240, "南疆药谷" to 480),
        "山中古观" to mapOf("山林" to 45, "柳溪镇" to 100, "青河县" to 280, "修仙坊市" to 270),
        "医馆" to mapOf("柳溪镇" to 8, "集市" to 12),
        "作坊" to mapOf("柳溪镇" to 12, "集市" to 15),
        "书斋" to mapOf("柳溪镇" to 10, "集市" to 12),
        "静室" to mapOf("柳溪镇" to 18),
        "住处" to mapOf("柳溪镇" to 8),
        // P4.9 百州远方区域：长途跋涉，雇车/骑乘与路途风险更重要。
        "北境边塞" to mapOf("青河县" to 600),
        "南疆药谷" to mapOf("山林" to 480),
        "东海渔港" to mapOf("临江府" to 420)
    )

    val destinations = listOf(
        "北境边塞", "南疆药谷", "东海渔港", "修仙坊市", "山中古观", "镇外田地", "集市", "溪边", "山林", "医馆",
        "作坊", "书斋", "静室", "住处", "柳溪镇", "青河县", "临江府"
    )

    /** Walking minutes origin->destination, via town/county when needed. */
    fun baseMinutes(origin: String, destination: String): Int? {
        if (origin == destination) return 0
        // Dijkstra 多跳最短路（柳溪镇→青河县→临江府→东海渔港）。
        val dist = mutableMapOf(origin to 0)
        val visited = mutableSetOf<String>()
        while (true) {
            val current = dist.entries
                .filter { it.key !in visited }
                .minByOrNull { it.value } ?: break
            if (current.key == destination) return current.value
            visited.add(current.key)
            routes[current.key]?.forEach { (next, minutes) ->
                val candidate = current.value + minutes
                if (candidate < (dist[next] ?: Int.MAX_VALUE)) {
                    dist[next] = candidate
                }
            }
        }
        return dist[destination]
    }

    /**
     * 舆图官道单一真值 (map-land-1222): 地图只画这里返回的直达路,
     * 不再在 WanshiMap 里手写 roadBy 列表——旧图画了不存在的
     * 山中古观-南疆药谷/集市-山中古观, 又漏青河县-山林/山林-南疆药谷/
     * 修仙坊市-山中古观/柳溪镇-山林, 玩家按图走会走错路。
     * 返回去重后的无向边 (a<b 字典序), 仅含 [only] 内的地点。
     */
    fun roadPairs(only: Set<String>): List<Pair<String, String>> {
        val edges = sortedSetOf<Pair<String, String>>(
            compareBy<Pair<String, String>> { it.first }.thenBy { it.second }
        )
        routes.forEach { (from, tos) ->
            if (from !in only) return@forEach
            tos.keys.forEach { to ->
                if (to in only && to != from) {
                    edges.add(if (from < to) from to to else to to from)
                }
            }
        }
        return edges.toList()
    }

    /**
     * 最短路线途经地点 (含起点终点), 无路返回空表。
     * 舆图用它高亮 当前->已选 的真实行进路线, 与 baseMinutes 同一 Dijkstra。
     */
    fun shortestPath(origin: String, destination: String): List<String> {
        if (origin == destination) return listOf(origin)
        val dist = mutableMapOf(origin to 0)
        val prev = mutableMapOf<String, String>()
        val visited = mutableSetOf<String>()
        while (true) {
            val current = dist.entries
                .filter { it.key !in visited }
                .minByOrNull { it.value } ?: break
            if (current.key == destination) break
            visited.add(current.key)
            routes[current.key]?.forEach { (next, minutes) ->
                val candidate = current.value + minutes
                if (candidate < (dist[next] ?: Int.MAX_VALUE)) {
                    dist[next] = candidate
                    prev[next] = current.key
                }
            }
        }
        if (destination !in dist) return emptyList()
        val path = mutableListOf(destination)
        var at = destination
        while (at != origin) {
            at = prev[at] ?: return emptyList()
            path.add(at)
        }
        return path.reversed()
    }

    private fun via(origin: String, destination: String, hub: String): Int? {
        if (origin == hub || destination == hub) return null
        val first = routes[origin]?.get(hub) ?: return null
        val second = routes[hub]?.get(destination) ?: return null
        return first + second
    }

    fun parseMode(input: String): Mode = when {
        listOf("雇车", "搭车", "乘车", "坐车", "马车").any { input.contains(it) } -> Mode.CART
        listOf("骑马", "骑乘", "策马").any { input.contains(it) } -> Mode.RIDE
        else -> Mode.WALK
    }

    fun hasHorse(state: GameState): Boolean = (state.inventory["马匹"] ?: 0) > 0

    /** Cost plan for a journey; cart is faster but paid, riding needs a horse. */
    fun plan(baseMinutes: Int, mode: Mode): Plan = when (mode) {
        Mode.WALK -> Plan(mode, baseMinutes, ActionRules.travelStaminaCost(baseMinutes), 0)
        Mode.CART -> Plan(
            mode,
            max(5, baseMinutes * 3 / 5),
            max(1, ActionRules.travelStaminaCost(baseMinutes) / 3),
            max(2, baseMinutes / 30)
        )
        Mode.RIDE -> Plan(
            mode,
            max(5, baseMinutes / 2),
            max(1, ActionRules.travelStaminaCost(baseMinutes) / 2),
            0
        )
    }

    /** Why this plan cannot start, or null when it can. No resources spent. */
    fun rejection(state: GameState, destination: String, plan: Plan): String? = when {
        plan.mode == Mode.RIDE && !hasHorse(state) ->
            "你没有马匹，无法骑乘。可在作坊购置马匹，或改步行/雇车前往" + destination + "。"
        state.silver < plan.silver ->
            "银钱不足（雇车前往" + destination + "需要" + plan.silver + "两，现有" + state.silver + "两）。"
        state.stamina < plan.stamina ->
            "体力不足（前往" + destination + "需要" + plan.stamina + "，现有" + state.stamina + "），先休息再赶路。"
        else -> null
    }

    /**
     * Deterministic road risk 0..90: distance, night travel, harsh
     * season and poor town security raise it; a cart's company lowers it.
     */
    fun riskScore(state: GameState, baseMinutes: Int, mode: Mode): Int {
        var score = when {
            baseMinutes >= 180 -> 30
            baseMinutes >= 60 -> 18
            baseMinutes >= 30 -> 10
            else -> 4
        }
        score += when (state.hour % 24) {
            in 21..23, in 0..4 -> 15
            in 18..20 -> 6
            else -> 0
        }
        score += when (Seasons.of(state).season) {
            Seasons.Season.WINTER -> 10
            Seasons.Season.SUMMER -> 5
            else -> 0
        }
        score += (50 - state.townSecurity.coerceIn(0, 100)) / 2
        score += Weather.travelRiskDelta(Weather.of(state))
        score += Regions.securityRiskDelta(state.location)
        score += when (mode) {
            Mode.CART -> -8
            Mode.RIDE -> -4
            Mode.WALK -> 0
        }
        return score.coerceIn(0, 90)
    }

    fun riskLabel(score: Int): String = when {
        score >= 45 -> "高"
        score >= 25 -> "中"
        else -> "低"
    }

    fun estimateText(state: GameState, destination: String): String {
        val base = baseMinutes(state.location, destination) ?: return "路线未勘明"
        val walk = plan(base, Mode.WALK)
        val cart = plan(base, Mode.CART)
        return "步行约" + walk.minutes + "分/体力" + walk.stamina +
            "，雇车约" + cart.minutes + "分/" + cart.silver + "两" +
            "，路途风险" + riskLabel(riskScore(state, base, Mode.WALK))
    }

    fun summary(state: GameState): String =
        "出行：步行免费耗体力，雇车更快但付银钱（指令如「雇车去青河县」），" +
            "有马匹可骑乘（「骑马去青河县」）。长途夜行、隆冬与治安差时路途风险更高。"

    data class Encounter(val text: String, val extraMinutes: Int)

    /**
     * Settle a possible road encounter for a long journey. Deterministic
     * in (absolute day, route, mode); same route same day never repeats
     * (cooldown in state.travelLog). Returns null when the road is quiet.
     */
    fun settleEncounter(
        state: GameState, origin: String, destination: String,
        baseMinutes: Int, mode: Mode
    ): Encounter? {
        if (baseMinutes < 55) return null
        val today = Relationships.absoluteDay(state)
        val key = origin + "->" + destination
        if (state.travelLog[key] == today) return null
        val hash = (today * 1000003L + key.hashCode() * 31L + mode.ordinal * 7L)
        val roll = (((hash % 100) + 100) % 100).toInt()
        if (roll >= riskScore(state, baseMinutes, mode)) return null
        state.travelLog[key] = today
        return when (((hash / 100) % 4 + 4) % 4) {
            0L -> {
                state.health = max(0, state.health - 4)
                Encounter(
                    "途中林影里窜出一头野兽，你且战且退才甩开它，气血-4。" +
                        "（想正面解决，可去山林「迎战野兽」。）", 20
                )
            }
            1L -> {
                val toll = minOf(5, max(0, state.silver))
                state.silver -= toll
                Encounter(
                    if (toll > 0) "路口有巡丁盘查，验看路引后收了" + toll + "两过路钱才放行。"
                    else "路口有巡丁盘查，见你身无余钱，盘问几句便放行了。", 15
                )
            }
            2L -> Encounter(
                "你与一支商队同行了半程，听他们说" +
                    (if (Seasons.of(state).isMarketDay) "今日集市农货便宜" else "下个集市日农货供应足") +
                    "，一路平安。", 0
            )
            else -> Encounter("山路岔口雾气渐起，你绕了些远路才辨清方向，多耗了半个时辰。", 30)
        }
    }
}
