package com.wanshi.game

/**
 * P4.7 修仙成长与突破。
 *
 * 境界体系按用户设定原文（docs/development/SETTINGS_ABSORBED.md）：
 * 凡人/武道 -> 炼气 -> 筑基 -> 结丹 -> 元婴 -> 化神 -> 炼虚
 * -> 合体 -> 大乘 -> 渡劫/飞升，每境 12 层（用户 2026-12-16
 * 拍板）。灵根品界 14 品（残灵根..太初道根）与五行/变异
 * 属性、体质表同出设定原文，确定性推导、检测前不泄露的
 * 完整流程列后续切片，本切片先接入资质折算与展示。
 * 修为积累不自动升境：
 * 境界由成功突破的次数锁定（[GameState.realmBreakthroughs]），
 * 寿元、战斗压制与 NPC 敬重只认已突破的境界；旧档缺字段时
 * 按已有修行积累推导，不回退玩家进度。
 *
 * 修为来源 accountable：日常修炼、闭关（P5.1）、丹药、灵石
 * 炼化、机缘事件，全部经 [gain] 按资质/功法适配折算入账；
 * 丹药灵石消耗先校验后扣除，拒绝不扣资源。突破需修为圆满、
 * 灵物、灵气地点与心境气血，成功率确定性计算（同状态同结果，
 * 不纯随机），失败受伤、修为倒退并生心魔纪事，有冷却防连刷。
 * 突破后家人与 NPC 态度变化（敬重），筑基起触发宗门招揽钩子
 * （P4.8 衔接）。引擎决定境界与后果，模型（P5.3）只在人设
 * 框架内表达，不得改写境界事实。
 */
object Cultivation {
    /** 已突破境界下标 0..9，与 Lifespan.REALMS 对齐。 */
    fun realmIndex(state: GameState): Int =
        state.realmBreakthroughs.coerceIn(0, Lifespan.REALMS.lastIndex)

    fun realm(state: GameState): Lifespan.Realm = Lifespan.REALMS[realmIndex(state)]

    fun nextRealm(state: GameState): Lifespan.Realm? =
        Lifespan.REALMS.getOrNull(realmIndex(state) + 1)

    /** 旧档推导：按已有修行积累对应的境界下标。 */
    fun derivedRealmIndex(cultivation: Int): Int =
        Lifespan.REALMS.indexOfLast { cultivation >= it.minCultivation }
            .coerceAtLeast(0)

    /**
     * 当前层数 1..12：按境内存量进度均分 12 层；修为达到
     * 下一境门槛即第 12 层圆满，可尝试突破。渡劫境以自身
     * 门槛为跨度继续分层，圆满后为飞升做准备。
     */
    fun layer(state: GameState): Int {
        val current = realm(state)
        val next = nextRealm(state)
        val span = if (next != null) next.minCultivation - current.minCultivation
            else current.minCultivation
        if (span <= 0) return Lifespan.LAYERS_PER_REALM
        val progress = (state.cultivation - current.minCultivation)
            .coerceAtLeast(0)
        return (1 + progress * Lifespan.LAYERS_PER_REALM / span)
            .coerceIn(1, Lifespan.LAYERS_PER_REALM)
    }

    /** 层数文案：第 X 层，圆满时标注可突破/待飞升。 */
    fun layerLabel(state: GameState): String {
        val next = nextRealm(state)
        val ready = next != null && state.cultivation >= next.minCultivation
        return when {
            ready -> "第" + Lifespan.LAYERS_PER_REALM + "层圆满（可突破）"
            next == null && layer(state) >= Lifespan.LAYERS_PER_REALM ->
                "第" + Lifespan.LAYERS_PER_REALM + "层圆满（待飞升）"
            else -> "第" + layer(state) + "层"
        }
    }

    fun realmText(state: GameState): String {
        val next = nextRealm(state)
        val progress = if (next == null) "已至当前体系之巅"
        else "距" + next.label + "需修为" + next.minCultivation +
            "（现有" + state.cultivation + "）"
        return "境界：" + realm(state).label + layerLabel(state) +
            " · 修行积累" + state.cultivation + " · " + progress +
            " · " + displayRootText(state) + " · 资质" +
            if (state.rootTested) aptitudeLabel(state) else "未检测"
    }

    // ---- 灵根品界（设定原文，14 品）----

    /** 灵根品阶表（低->高），原文照录，不擅自改名。 */
    val ROOT_GRADES = listOf(
        "残灵根", "伪灵根", "杂灵根", "凡品", "中品", "上品",
        "地灵根", "天灵根", "极品天灵根", "异灵根", "圣灵根",
        "仙灵根", "先天灵根", "太初道根"
    )

    /** 五行与变异属性（设定原文节选全表）。 */
    val ROOT_ELEMENTS = listOf(
        "金", "木", "水", "火", "土", "风", "雷", "冰", "光", "暗",
        "毒", "血", "魂", "阴", "阳", "星", "空", "时", "幻", "音",
        "磁", "生", "死", "梦", "重", "虚", "因果", "轮回", "造化",
        "混沌", "鸿蒙", "虚无"
    )

    /** 体质表（设定原文）。 */
    val CONSTITUTIONS = listOf(
        "凡体", "剑骨", "天生道体", "先天剑胎", "荒古圣体", "混沌圣体",
        "玄阴体", "纯阳体", "寒髓体", "雷灵体", "龙血体", "凤灵体",
        "九窍玲珑心", "先天药体", "不灭战体", "五行道体",
        "无垢仙体", "天煞孤星", "噬灵体", "灵眸", "百脉通明",
        "轮回道体", "重瞳", "妖族血脉", "古巫体"
    )

    data class SpiritRoot(val element: String, val gradeIndex: Int,
                          val constitution: String) {
        val grade: String get() = ROOT_GRADES[gradeIndex]
    }

    private fun stableHash(text: String): Int =
        ((text.hashCode() % 100000) + 100000) % 100000

    /**
     * 灵根确定性推导：同名角色恒定，旧档无需迁移。品阶分布
     * 以凡品/中品/杂灵根为主，高品极稀有（设定：天赋有代价，
     * 不给永久无条件加成）；变异属性只在异灵根及以上出现。
     * 检测前不展示的完整流程列后续切片。
     */
    fun spiritRoot(state: GameState): SpiritRoot {
        val h = stableHash(state.name + "·灵根")
        val gradeIndex = when (h % 1000) {
            in 0..29 -> 0      // 残灵根 3%
            in 30..89 -> 1     // 伪灵根 6%
            in 90..269 -> 2    // 杂灵根 18%
            in 270..569 -> 3   // 凡品 30%
            in 570..799 -> 4   // 中品 23%
            in 800..919 -> 5   // 上品 12%
            in 920..969 -> 6   // 地灵根 5%
            in 970..989 -> 7   // 天灵根 2%
            in 990..994 -> 8   // 极品天灵根
            in 995..997 -> 9   // 异灵根
            998 -> 10          // 圣灵根
            else -> 11 + (h / 1000) % 3  // 仙/先天/太初，极稀有
        }
        val element = if (gradeIndex >= 9) {
            ROOT_ELEMENTS[5 + stableHash(state.name + "·异") %
                (ROOT_ELEMENTS.size - 5)]
        } else {
            ROOT_ELEMENTS[stableHash(state.name + "·属") % 5]
        }
        val constitution = if (stableHash(state.name + "·体") % 100 < 92) {
            "凡体"
        } else {
            CONSTITUTIONS[1 + stableHash(state.name + "·体质") %
                (CONSTITUTIONS.size - 1)]
        }
        return SpiritRoot(element, gradeIndex, constitution)
    }

    /** 展示用灵根文案：检测前不泄露品阶（设定 §1）。 */
    fun displayRootText(state: GameState): String =
        if (state.rootTested) spiritRootText(state) else "灵根未检测"

    fun spiritRootText(state: GameState): String {
        val root = spiritRoot(state)
        return root.element + "灵根·" + root.grade +
            if (root.constitution != "凡体") "·" + root.constitution else ""
    }

    /** 灵根品阶对资质的折算（百分点）：低品受限，高品占优。 */
    fun rootGradeBonus(state: GameState): Int =
        (spiritRoot(state).gradeIndex - 3) * 3

    /** 资质（%）：出身、先天体质与灵根品阶确定性推导，恒定。 */
    fun aptitudePercent(state: GameState): Int {
        val origin = when {
            state.background.contains("修士") -> 15
            state.background.contains("读书") -> 5
            state.background.contains("猎户") -> 3
            state.background.contains("行商") -> -3
            else -> 0
        }
        return (100 + origin + Lifespan.constitution(state.name) * 2 +
            rootGradeBonus(state)).coerceIn(70, 140)
    }

    fun aptitudeLabel(state: GameState): String = when (aptitudePercent(state)) {
        in 125..140 -> "绝世"
        in 115..124 -> "上佳"
        in 105..114 -> "良好"
        in 95..104 -> "中平"
        in 85..94 -> "平平"
        else -> "驳杂"
    }

    /**
     * 功法适配：出身悟性 + 主修功法五行相性（P4.12）。
     * 无主修功法时只有出身项，旧档行为不变。
     */
    fun techniquePercent(state: GameState): Int {
        val origin = when {
            state.background.contains("修士") -> 110
            state.background.contains("读书") -> 105
            state.background.contains("猎户") -> 102
            else -> 100
        }
        return (origin + Techniques.activeBonusPercent(state)).coerceIn(60, 160)
    }

    /**
     * 修为入账统一入口：按资质与功法适配折算，至少入账基础值
     * 的一半（不因资质差而颗粒无收），返回实际入账。
     */
    fun gain(state: GameState, base: Int): Int {
        if (base <= 0) return 0
        // Long 中间量：极品炼化 base=1500万，Int 连乘百分比会溢出回绕。
        val scaled = base.toLong() * aptitudePercent(state) / 100 *
            techniquePercent(state) / 100 * Paths.gainPercent(state) / 100 *
            Reincarnation.memoryGainPercent(state) / 100
        val gained = scaled.coerceAtLeast((base.toLong() + 1) / 2)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        state.cultivation = (state.cultivation.toLong() + gained)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return gained
    }

    /** 可服用/炼化的灵物：名称 -> 基础修为。 */
    val CONSUMABLES = linkedMapOf(
        "聚气散" to 8, "养气丹" to 12, "养元丹" to 20,
        // 灵石炼化与 ×100 兑换阶梯严格正比（15/下品当量）：拆分或
        // 合并后再炼化总修为不变，兑换→炼化套利闭环为零（fix-1404）。
        "淬体丹" to 10, "下品灵石" to 15, "中品灵石" to 1_500,
        "上品灵石" to 150_000, "极品灵石" to 15_000_000
    )

    fun isConsumeCommand(input: String): Boolean =
        (input.contains("服用") || input.contains("炼化") || input.contains("服下")) &&
            CONSUMABLES.keys.any { input.contains(it) }

    /** 服用丹药/炼化灵石：先校验持有，扣除后修为入账。 */
    fun consume(state: GameState, input: String): ActionOutcome {
        val item = CONSUMABLES.keys.firstOrNull { input.contains(it) }
            ?: return ActionOutcome("你要服用什么？可服用聚气散、养气丹、养元丹，或炼化灵石。", 0, false)
        val held = state.inventory[item] ?: 0
        if (held <= 0) {
            return ActionOutcome("你行囊里没有" + item + "，无法服用。", 0, false)
        }
        if (state.playerIllness >= 2) {
            return ActionOutcome("病势沉重，药力难化，先去医馆诊治。", 0, false)
        }
        state.inventory[item] = held - 1
        // P4.24 丹毒：服丹积毒，药力按毒性打折（灵石不积）。
        val potency = Alchemy.onConsumePill(state, item)
        val gained = gain(state, CONSUMABLES.getValue(item) * potency / 100)
        return ActionOutcome(
            "你" + (if (item.contains("灵石")) "炼化" else "服下") + item +
                "，灵气入体，修行积累+" + gained + "。（" + realmText(state) + "）",
            60, true, -5
        )
    }

    /** 突破所需灵物（任一组合满足即可）：境界下标 -> 候选清单。 */
    fun breakthroughCost(nextIndex: Int): List<Map<String, Int>> = when (nextIndex) {
        1 -> listOf(mapOf("聚气散" to 1), mapOf("下品灵石" to 1))
        2 -> listOf(mapOf("下品灵石" to 3, "养元丹" to 1))
        3 -> listOf(mapOf("中品灵石" to 1, "养元丹" to 2))
        4 -> listOf(mapOf("上品灵石" to 1))
        5 -> listOf(mapOf("上品灵石" to 3))
        6 -> listOf(mapOf("极品灵石" to 1))
        7 -> listOf(mapOf("极品灵石" to 2))
        8 -> listOf(mapOf("极品灵石" to 5))
        else -> listOf(mapOf("极品灵石" to 10))
    }

    fun costText(nextIndex: Int): String =
        breakthroughCost(nextIndex).joinToString(" 或 ") { combo ->
            combo.entries.joinToString("+") { it.key + "×" + it.value }
        }

    private fun affordableCombo(state: GameState, nextIndex: Int): Map<String, Int>? =
        breakthroughCost(nextIndex).firstOrNull { combo ->
            combo.all { (item, count) -> (state.inventory[item] ?: 0) >= count }
        }

    /** 心境：怨恨缠身、重伤病痛皆损心境；亲近之人多则心安。 */
    fun mindset(state: GameState): Int {
        Relationships.ensure(state)
        val resentment = state.relationships.values.maxOfOrNull { it.resentment } ?: 0
        val close = state.people.count { it.affinity >= 60 }
        return (60 + close * 5 - resentment / 2 - state.injuryLevel * 10 -
            state.playerIllness * 15).coerceIn(0, 100)
    }

    /**
     * 突破成功率（%）确定性：资质、心境、气血、地点灵气与
     * 修为盈余共同决定，钳制 15..95，同状态恒定。
     */
    fun breakthroughChance(state: GameState): Int {
        val next = nextRealm(state) ?: return 0
        val surplus = (state.cultivation - next.minCultivation).coerceAtLeast(0)
        val realmPenalty = (realmIndex(state)) * 3
        return (45 + (aptitudePercent(state) - 100) / 2 +
            (mindset(state) - 60) / 3 + (state.health - 70) / 5 +
            Retreat.auraOf(state.location) * 6 +
            (surplus / 20).coerceAtMost(10) - realmPenalty -
            Karma.breakthroughPenalty(state)).coerceIn(10, 95)
    }

    fun breakthroughRejection(state: GameState): String? {
        // 业障到顶绝慧：先于修为/灵物拦截，根因先说清。
        Karma.breakthroughBlock(state)?.let { return it }
        val next = nextRealm(state)
            ?: return "你已至渡劫圆满，再进一步便是飞升——天劫之事，非人力可强求。"
        if (state.cultivation < next.minCultivation) {
            return "修为未至圆满：突破" + next.label + "需修行积累" +
                next.minCultivation + "，现有" + state.cultivation +
                "。先修炼、闭关或服用丹药灵石积累。"
        }
        if (Retreat.auraOf(state.location) < 2) {
            return "此地灵气驳杂，不宜突破。请前往静室、山中古观、山林或修仙坊市。"
        }
        if (state.health < 50 || state.playerIllness > 0 || state.injuryLevel >= 2) {
            return "气血/伤病未愈，强行突破恐走火入魔，先调养身体。"
        }
        val today = Relationships.absoluteDay(state)
        if (state.lastBreakthroughDay >= 0 && today - state.lastBreakthroughDay < 30) {
            return "上次突破距今不足一月，经脉未稳，静养后再试。"
        }
        if (affordableCombo(state, realmIndex(state) + 1) == null) {
            return "突破" + next.label + "需灵物护持：" +
                costText(realmIndex(state) + 1) + "，你行囊里不足。"
        }
        return null
    }

    fun isBreakthroughCommand(input: String): Boolean =
        input.contains("突破") && !input.contains("打听")

    /**
     * 突破结算：校验通过才扣灵物；成败由确定性掷点
     * （状态哈希）与成功率比较，同状态重试结果一致，
     * 靠改善心境/气血/灵气/修为盈余提高胜算，而非刷随机。
     */
    fun breakthrough(state: GameState): ActionOutcome {
        breakthroughRejection(state)?.let { return ActionOutcome(it, 0, false) }
        val nextIndex = realmIndex(state) + 1
        val next = Lifespan.REALMS[nextIndex]
        val combo = affordableCombo(state, nextIndex)!!
        combo.forEach { (item, count) ->
            state.inventory[item] = (state.inventory[item] ?: 0) - count
        }
        state.breakthroughAttempts += 1
        state.lastBreakthroughDay = Relationships.absoluteDay(state)
        val chance = breakthroughChance(state)
        val roll = ((state.name.hashCode() * 31 + state.breakthroughAttempts * 17 +
            state.cultivation) % 100 + 100) % 100
        return if (roll < chance) {
            state.realmBreakthroughs = nextIndex
            state.health = (state.health + 10).coerceAtMost(100)
            // 凡俗张力：境界跃升，家人与 NPC 敬重上升，亲近者
            // 亦有疏离感（亲近微降），宗门招揽钩子开启。
            Relationships.ensure(state)
            state.people.forEach { person ->
                Relationships.changePerson(state, person, respectDelta = 6)
            }
            state.family.filter { it.alive }.forEach { member ->
                Relationships.changeFamily(
                    state, member, closenessDelta = -2, respectDelta = 8
                )
            }
            if (nextIndex >= 2) state.sectInvitation = true
            val text = "灵气灌体，经脉轰鸣——你突破至" + next.label +
                "！寿元随之大增，镇上人看你的眼神都变了。" +
                if (nextIndex >= 2) "已有宗门听闻你的名声，招揽之意渐起。" else ""
            state.journal.add(0, "突破" + next.label + "（" + state.age + "岁）。")
            trimJournal(state)
            ActionOutcome(text, 240, true, -30)
        } else {
            val lost = (state.cultivation / 20).coerceAtLeast(5)
            state.cultivation = (state.cultivation - lost)
                .coerceAtLeast(realm(state).minCultivation)
            state.injuryLevel = (state.injuryLevel + 1).coerceAtMost(3)
            state.health = (state.health - 15).coerceAtLeast(0)
            val text = "突破" + next.label + "失败：灵气逆冲经脉，你受了内伤，" +
                "修行积累倒退" + lost + "，心魔丛生。静养一月、" +
                "稳固心境气血后再试。（本次胜算" + chance + "%）"
            state.journal.add(0, "突破" + next.label + "失败，心魔入体，静养待时。")
            trimJournal(state)
            ActionOutcome(text, 240, false, -40)
        }
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }

    /** 人生页突破条件摘要。 */
    fun breakthroughHint(state: GameState): String {
        val next = nextRealm(state) ?: return "已至渡劫圆满，静待飞升之机。"
        val rejection = breakthroughRejection(state)
        return if (rejection == null) {
            "可尝试突破" + next.label + "（胜算约" + breakthroughChance(state) +
                "%，需" + costText(realmIndex(state) + 1) + "）"
        } else rejection
    }
}
