package com.wanshi.game

/**
 * P4.5 土地/渔场/矿点产能与天气。
 *
 * 天气由游戏日期 + 地点确定性推导（季节决定分布），不新增持久化
 * 状态；后续实时化时只需把日期来源换成服务器时钟，分布不变。
 * 产能点（田地药草、渔场、矿点、林地、猎场）有存量与恢复：
 * 采集从存量中扣除，过度采集递减至枯竭，休养生息按日恢复，
 * 恢复速度随季节与天气变化。存量随存档持久化，旧档安全默认满存量。
 */
object Weather {
    enum class Kind(val label: String) {
        SUNNY("晴"), CLOUDY("阴"), RAIN("雨"), SNOW("雪"), FOG("雾")
    }

    /** 确定性哈希：同日同地同天气，跨地点可不同。 */
    fun of(year: Int, month: Int, day: Int, location: String): Kind {
        val season = Seasons.seasonOf(month)
        var hash = Seasons.absoluteDay(year, month, day) * 2654435761L
        hash = hash xor (location.hashCode().toLong() * 40503L)
        val roll = (((hash % 100) + 100) % 100).toInt()
        // P4.9 区域气候：北境苦寒多雪、南疆湿热多雨雾、东海多雾。
        when (location) {
            Regions.NORTH -> {
                if (season == Seasons.Season.WINTER && roll < 70) return Kind.SNOW
                if (season == Seasons.Season.AUTUMN && roll < 25) return Kind.SNOW
                if (season == Seasons.Season.SPRING && roll < 15) return Kind.SNOW
            }
            Regions.SOUTH -> {
                if (roll < 45) return Kind.RAIN
                if (roll < 65) return Kind.FOG
            }
            Regions.EAST -> {
                if (roll < 35) return Kind.FOG
                if (roll < 55) return Kind.RAIN
            }
        }
        return when (season) {
            Seasons.Season.SPRING -> when {
                roll < 40 -> Kind.SUNNY
                roll < 65 -> Kind.CLOUDY
                roll < 90 -> Kind.RAIN
                else -> Kind.FOG
            }
            Seasons.Season.SUMMER -> when {
                roll < 55 -> Kind.SUNNY
                roll < 75 -> Kind.CLOUDY
                roll < 95 -> Kind.RAIN
                else -> Kind.FOG
            }
            Seasons.Season.AUTUMN -> when {
                roll < 55 -> Kind.SUNNY
                roll < 80 -> Kind.CLOUDY
                roll < 92 -> Kind.RAIN
                else -> Kind.FOG
            }
            Seasons.Season.WINTER -> when {
                roll < 35 -> Kind.SUNNY
                roll < 60 -> Kind.CLOUDY
                roll < 85 -> Kind.SNOW
                roll < 95 -> Kind.FOG
                else -> Kind.RAIN
            }
        }
    }

    fun of(state: GameState, location: String = state.location): Kind =
        of(state.year, state.month, state.day, location)

    /**
     * 日内天气演化(天空线): 一天分4个6小时块, 以当日天气为基线,
     * 每块确定性掷骰决定维持/好转一步/变坏一步(晴<->阴<->雨雪雾链),
     * 绝不晴直接跳雪、夏季不出雪、冬季降水为雪。纯函数同输入同输出,
     * 画面层用它(Weather.of 仍管经济/采集日口径, 不动平衡)。
     * 隐患式演化: 变坏须先经阴天块, 玩家能从云层压暗预判。
     */
    fun intraDay(year: Int, month: Int, day: Int, location: String, hour: Int): Kind {
        val base = of(year, month, day, location)
        val block = (hour.coerceIn(0, 23)) / 6
        if (block == 0) return base
        val season = Seasons.seasonOf(month)
        val precip = if (season == Seasons.Season.WINTER) Kind.SNOW else Kind.RAIN
        // 强度链: 0晴 1阴 2降水/雾(雾只作基线维持或散为阴, 不凭空起雾)
        fun level(k: Kind) = when (k) { Kind.SUNNY -> 0; Kind.CLOUDY -> 1; else -> 2 }
        fun at(l: Int, from: Kind) = when (l) {
            0 -> Kind.SUNNY; 1 -> Kind.CLOUDY
            else -> if (from == Kind.FOG) Kind.FOG else precip
        }
        var cur = base
        for (b in 1..block) {
            var h = Seasons.absoluteDay(year, month, day) * 2654435761L
            h = h xor (location.hashCode().toLong() * 40503L) xor (b.toLong() * 97L)
            val roll = (((h % 100) + 100) % 100).toInt()
            val l = level(cur)
            cur = at(when {
                roll < 55 -> l                 // 维持
                roll < 80 -> (l - 1).coerceAtLeast(0)  // 好转一步
                else -> (l + 1).coerceAtMost(2)        // 变坏一步
            }, cur)
        }
        return cur
    }

    fun intraDay(state: GameState, location: String = state.location): Kind =
        intraDay(state.year, state.month, state.day, location, state.hour)

    /**
     * 天气对采集的修正：雨天鱼活跃、草药难采；雪天狩猎易寻踪
     * 但伐木采矿受阻；雾天狩猎捕鱼都难。只修正已有收获的增减，
     * 调用方仍须保证不把空手变有获、收获不为负。
     */
    fun gatherDelta(kind: String, weather: Kind): Int = when (weather) {
        Kind.RAIN -> when (kind) {
            "fish" -> 1
            "herb", "wood" -> -1
            else -> 0
        }
        Kind.SNOW -> when (kind) {
            "hunt" -> 1
            "wood", "mine", "herb" -> -1
            else -> 0
        }
        Kind.FOG -> when (kind) {
            "hunt", "fish" -> -1
            else -> 0
        }
        Kind.SUNNY -> if (kind == "herb") 1 else 0
        Kind.CLOUDY -> 0
    }

    /** 天气对路途风险的修正（衔接 P4.2 Travel.riskScore）。 */
    fun travelRiskDelta(weather: Kind): Int = when (weather) {
        Kind.SNOW -> 12
        Kind.RAIN -> 8
        Kind.FOG -> 6
        Kind.CLOUDY -> 2
        Kind.SUNNY -> 0
    }

    /** 天气对 NPC 清晨心情的修正。 */
    fun moodDelta(weather: Kind): Int = when (weather) {
        Kind.SUNNY -> 1
        Kind.RAIN, Kind.SNOW -> -1
        else -> 0
    }

    fun summary(state: GameState): String =
        "今日" + state.location + "天气：" + of(state).label + "。"
}

/**
 * 产能点存量：key 为 "kind@location"（kind 与采集行动一致：
 * herb/fish/wood/mine/hunt）。存量上限与恢复速度按 kind 与季节/
 * 天气变化；采集实际所得不超过存量，枯竭后须休养恢复。
 */
object SiteCapacity {
    // 上限按 NPC 日产 + 玩家采集的同池需求定：粮田/水源为新增全类节点，
    // 与灵草/木材/渔场/猎场同一存量池，NPC 与玩家同规则抽取。
    private val maxStock = mapOf(
        "herb" to 36, "fish" to 30, "wood" to 40, "mine" to 16, "hunt" to 20,
        "grain" to 60, "water" to 24
    )

    fun maxOf(kind: String): Int = maxStock[kind] ?: 20

    fun key(kind: String, location: String): String = kind + "@" + location

    /** 当前存量（先按经过天数结算恢复）；未记录的点视为满存量。 */
    fun stock(state: GameState, kind: String, location: String): Int {
        recover(state)
        return (state.siteStock[key(kind, location)] ?: maxOf(kind))
            .coerceIn(0, maxOf(kind))
    }

    /**
     * 按绝对天数差恢复全部已记录产能点，每日只结算一次
     * （siteStockDay 记录上次结算日，重复调用不重复恢复）。
     * 春夏恢复快、冬季慢；雨天草木/渔场恢复加倍。
     */
    fun recover(state: GameState) {
        val today = Seasons.absoluteDay(state.year, state.month, state.day)
        if (state.siteStockDay < 0) {
            state.siteStockDay = today
            return
        }
        val elapsed = (today - state.siteStockDay).coerceIn(0, 60)
        if (elapsed == 0L) return
        state.siteStockDay = today
        val season = Seasons.of(state).season
        val seasonRate = when (season) {
            Seasons.Season.SPRING, Seasons.Season.SUMMER -> 3
            Seasons.Season.AUTUMN -> 2
            Seasons.Season.WINTER -> 1
        }
        state.siteStock.keys.toList().forEach { siteKey ->
            val kind = siteKey.substringBefore("@")
            val location = siteKey.substringAfter("@", "")
            // 分kind恢复：矿点不再生（矿石守恒走 Resources 矿脉储量，
            // 此处只是浅层矿眼存量）；粮田秋收最快、水源靠降雨补给最快。
            var rate = when (kind) {
                "mine" -> 0
                "grain" -> when (season) {
                    Seasons.Season.AUTUMN -> 20
                    Seasons.Season.WINTER -> 4
                    else -> 12
                }
                "water" -> 8
                "fish" -> seasonRate + 2
                "herb", "wood" -> seasonRate + 1
                else -> seasonRate
            }
            val weather = Weather.of(state.year, state.month, state.day, location)
            if (weather == Weather.Kind.RAIN && kind in listOf("herb", "fish", "water", "grain")) rate += 2
            if (weather == Weather.Kind.SNOW && kind != "hunt") rate = (rate - 1).coerceAtLeast(0)
            val current = (state.siteStock[siteKey] ?: maxOf(kind)).coerceIn(0, maxOf(kind))
            state.siteStock[siteKey] =
                (current + rate * elapsed.toInt()).coerceIn(0, maxOf(kind))
        }
    }

    /**
     * 从产能点收获：实际所得 = min(请求量, 存量)，存量相应扣除。
     * 请求量已含季节/天气/熟练度修正；存量不足时递减直至枯竭，
     * 不凭空生成。返回实际所得。
     */
    fun harvest(state: GameState, kind: String, location: String, requested: Int): Int {
        if (requested <= 0) return 0
        val available = stock(state, kind, location)
        val taken = minOf(requested, available)
        state.siteStock[key(kind, location)] = available - taken
        return taken
    }

    /** 存量状态文案：丰饶 / 尚可 / 稀疏 / 枯竭。 */
    fun label(state: GameState, kind: String, location: String): String {
        val ratio = stock(state, kind, location).toDouble() / maxOf(kind)
        return when {
            ratio >= 0.75 -> "丰饶"
            ratio >= 0.4 -> "尚可"
            ratio > 0.0 -> "稀疏"
            else -> "枯竭"
        }
    }

    private val kindNames = mapOf(
        "herb" to "药草", "fish" to "渔场", "wood" to "林木",
        "mine" to "矿脉", "hunt" to "猎物", "grain" to "粮田", "water" to "水源"
    )

    /** 当前地点可见的产能点摘要（世界页展示）。 */
    fun summary(state: GameState): String {
        val kinds = when (state.location) {
            "山林" -> listOf("herb", "wood", "mine", "hunt")
            "镇外田地" -> listOf("grain", "herb", "water")
            "溪边" -> listOf("fish", "water")
            "柳溪镇" -> listOf("water")
            Regions.NORTH -> listOf("hunt", "mine")
            Regions.SOUTH -> listOf("herb")
            Regions.EAST -> listOf("fish")
            else -> emptyList()
        }
        if (kinds.isEmpty()) return Weather.summary(state)
        val parts = kinds.joinToString("、") { kind ->
            (kindNames[kind] ?: kind) + label(state, kind, state.location)
        }
        return Weather.summary(state) + "此处产能：" + parts + "。"
    }
}
