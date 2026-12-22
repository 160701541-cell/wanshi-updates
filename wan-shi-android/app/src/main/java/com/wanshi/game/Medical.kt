package com.wanshi.game

import kotlin.random.Random

/**
 * 伤病医疗深化：伤病分级、症状可见、多条医疗路径、费用疗程、
 * 后遗症残疾、家人照料、地区/势力医疗水平差异。
 *
 * 伤病实体存 GameState.medicalConditions（编码 kind|severity|
 * daysLeft|courseLeft|origin），与旧字段 playerIllness（0..2）/
 * injuryLevel（0..3）双向同步：旧系统（战斗/衰老疾病）照常写
 * 旧字段，本系统 reconcile 成实体；实体变化再写回旧字段，
 * 旧存档/旧测试不破。死因细化供 QA 统计（deathCauseStats）。
 */
object Medical {

    enum class Kind(
        val id: String, val label: String, val injury: Boolean,
        val baseDays: Int, val dailyDrain: Int, val baseCost: Int,
        val symptom: String
    ) {
        COLD("cold", "风寒", false, 4, 1, 10, "脸色发白、咳嗽流涕"),
        LIGHT_WOUND("light", "轻伤", true, 3, 0, 8, "伤口渗血、行动牵痛"),
        HEAVY_WOUND("heavy", "重伤", true, 10, 2, 40, "面如金纸、步履蹒跚"),
        FRACTURE("fracture", "骨折", true, 21, 1, 60, "肢体肿胀、佝偻拄杖"),
        INTERNAL("internal", "内伤", true, 14, 2, 80, "胸闷气短、嘴角带血"),
        POISON("poison", "中毒", false, 7, 3, 70, "唇色发青、冷汗涔涔"),
        PLAGUE("plague", "时疫", false, 12, 3, 50, "高热卧床、气息微弱"),
        CHRONIC("chronic", "慢性病", false, 30, 1, 45, "久病缠身、形销骨立")
    }

    data class Condition(
        val kind: Kind, var severity: Int, var daysLeft: Int,
        var courseLeft: Int = 0, var origin: String = ""
    ) {
        fun encode(): String =
            listOf(kind.id, severity.toString(), daysLeft.toString(),
                courseLeft.toString(), origin).joinToString("|")
        val label: String get() = kind.label +
            when (severity) { 1 -> "（轻）"; 2 -> "（中）"; else -> "（重）" }
    }

    fun decode(raw: String): Condition? {
        val p = raw.split("|")
        val kind = Kind.values().firstOrNull { it.id == p.getOrNull(0) } ?: return null
        return Condition(
            kind,
            (p.getOrNull(1)?.toIntOrNull() ?: 1).coerceIn(1, 3),
            (p.getOrNull(2)?.toIntOrNull() ?: kind.baseDays).coerceIn(0, 365),
            (p.getOrNull(3)?.toIntOrNull() ?: 0).coerceIn(0, 60),
            p.getOrNull(4) ?: ""
        )
    }

    fun conditions(state: GameState): MutableList<Condition> {
        ensure(state)
        return state.medicalConditions.mapNotNull { decode(it) }.toMutableList()
    }

    private fun store(state: GameState, list: List<Condition>) {
        state.medicalConditions.clear()
        state.medicalConditions.addAll(list.map { it.encode() })
        syncLegacy(state, list)
    }

    private fun syncLegacy(state: GameState, list: List<Condition>) {
        state.playerIllness = (list.filter { !it.kind.injury }
            .maxOfOrNull { it.severity } ?: 0).coerceAtMost(2)
        state.injuryLevel = (list.filter { it.kind.injury }
            .maxOfOrNull { it.severity } ?: 0).coerceAtMost(3)
    }

    /**
     * 与旧字段对账：实体为空时由旧字段生成；旧系统把等级调低
     * （战斗日恢复/疾病自愈）则实体同步降级，调高则新增/加重。
     */
    fun ensure(state: GameState) {
        val list = state.medicalConditions.mapNotNull { decode(it) }.toMutableList()
        if (list.isEmpty()) {
            if (state.playerIllness > 0) list += Condition(
                Kind.COLD, state.playerIllness, Kind.COLD.baseDays)
            if (state.injuryLevel > 0) list += Condition(
                if (state.injuryLevel >= 3) Kind.HEAVY_WOUND else Kind.LIGHT_WOUND,
                state.injuryLevel,
                if (state.injuryLevel >= 3) Kind.HEAVY_WOUND.baseDays
                else Kind.LIGHT_WOUND.baseDays)
            if (list.isNotEmpty()) store(state, list)
            return
        }
        reconcile(state, list, injury = true, legacy = state.injuryLevel)
        reconcile(state, list, injury = false, legacy = state.playerIllness)
        store(state, list)
    }

    private fun reconcile(
        state: GameState, list: MutableList<Condition>,
        injury: Boolean, legacy: Int
    ) {
        val mine = list.filter { it.kind.injury == injury }
        val derived = mine.maxOfOrNull { it.severity } ?: 0
        val cap = if (injury) 3 else 2
        when {
            legacy < derived && legacy < cap -> { // 旧字段封顶时不降级重症实体
                // 旧系统已治愈/降级：最重的一条同步降级或消除。
                val worst = mine.maxByOrNull { it.severity } ?: return
                worst.severity = legacy
                if (worst.severity <= 0) list.remove(worst)
            }
            legacy > derived && legacy <= cap -> {
                if (mine.isEmpty()) list += Condition(
                    if (injury) Kind.LIGHT_WOUND else Kind.COLD, legacy,
                    if (injury) Kind.LIGHT_WOUND.baseDays else Kind.COLD.baseDays)
                else mine.maxByOrNull { it.severity }!!.severity = legacy
            }
        }
    }

    /** 其他系统（战斗/中毒/时疫事件）挂伤病入口。 */
    fun afflict(state: GameState, kind: Kind, severity: Int, origin: String = ""): String {
        val list = conditions(state)
        val sev = severity.coerceIn(1, 3)
        val existing = list.firstOrNull { it.kind == kind }
        if (existing != null) {
            existing.severity = maxOf(existing.severity, sev)
            existing.daysLeft = maxOf(existing.daysLeft, kind.baseDays * sev / 2)
            if (origin.isNotEmpty()) existing.origin = origin
        } else {
            list += Condition(kind, sev, kind.baseDays * sev / 2 + 1, 0, origin)
        }
        store(state, list)
        return "你" + (if (origin.isNotEmpty()) "因" + origin else "") +
            "落下" + kind.label + "，" + kind.symptom + "。"
    }

    /** 症状可见：小人病容/佝偻/卧床的判定文本，供场景与界面。 */
    fun symptom(state: GameState): String {
        val list = conditions(state)
        if (list.isEmpty()) return if (state.disability > 0)
            "落下后遗症（残疾" + state.disability + "级），行动迟缓" else "气色康健"
        val worst = list.maxByOrNull { it.severity * 10 + it.kind.dailyDrain }!!
        val posture = when {
            worst.severity >= 3 || worst.kind == Kind.PLAGUE -> "卧床不起"
            worst.kind == Kind.FRACTURE || worst.severity == 2 -> "佝偻拄杖、步履蹒跚"
            else -> "面带病容"
        }
        return posture + "：" + list.joinToString("、") { it.label } +
            "（" + worst.kind.symptom + "）"
    }

    fun summary(state: GameState): String {
        val list = conditions(state)
        val base = if (list.isEmpty()) "无伤无病" else list.joinToString("；") {
            it.label + " 约需" + it.daysLeft + "日" +
                if (it.courseLeft > 0) "（疗程中剩" + it.courseLeft + "日）" else "（未医治）"
        }
        return "伤病：" + base + " · " + symptom(state) +
            if (state.disability > 0) " · 后遗症残疾" + state.disability + "级" else ""
    }

    /** 地区医疗水平 1..5：药谷/府城高，荒野低；宗门与医学研究加成。 */
    fun medicalLevel(state: GameState): Int {
        var level = when {
            state.location.contains("南疆药谷") -> 5
            state.location.contains("临江府") || state.location.contains("修仙坊市") -> 4
            state.location.contains("医馆") || state.location.contains("青河县") -> 3
            state.location.contains("山林") || state.location.contains("田地") ||
                state.location.contains("溪边") || state.location.contains("古观") -> 1
            else -> 2
        }
        if (state.sectId.isNotEmpty() || state.fiveSectId.isNotEmpty()) level += 1
        level += (state.researchLevels["medicine"] ?: 0).coerceAtMost(1)
        return level.coerceIn(1, 6)
    }

    fun isMedicalCommand(input: String): Boolean = listOf(
        "看病", "求医", "请郎中", "抓药", "针灸", "求仙医", "请仙医",
        "服丹药", "吃疗伤散", "服疗伤散", "吃回春丹", "服回春丹",
        "敷止血散", "解毒", "调息疗伤", "请家人照料", "家人照料我",
        "查看伤势", "查看病情", "伤病情况"
    ).any { input.contains(it) }

    fun command(state: GameState, input: String): ActionOutcome {
        val list = conditions(state)
        return when {
            input.contains("查看伤势") || input.contains("查看病情") ||
                input.contains("伤病情况") ->
                ActionOutcome(summary(state) + "。本地医疗水平" +
                    medicalLevel(state) + "级。路径：医馆郎中/针灸/丹药/" +
                    "调息自愈/家人照料/求仙医。", 10, true)
            input.contains("仙医") -> immortalDoctor(state, list)
            input.contains("针灸") -> acupuncture(state, list)
            input.contains("丹药") || input.contains("疗伤散") ||
                input.contains("回春丹") || input.contains("止血散") ||
                input.contains("解毒") -> takeMedicine(state, list, input)
            input.contains("调息疗伤") -> selfHeal(state, list)
            input.contains("家人照料") -> familyCare(state, list)
            else -> clinic(state, list)
        }
    }

    private fun noAilment() = ActionOutcome("你无伤无病，无需求医。", 0, false)

    /** 郎中/医馆：费用随伤病与地区水平，疗程数日；风寒在医馆旧价即愈。 */
    private fun clinic(state: GameState, list: MutableList<Condition>): ActionOutcome {
        if (list.isEmpty()) return noAilment()
        val level = medicalLevel(state)
        val atClinic = state.location == "医馆" || level >= 3
        if (!atClinic) return ActionOutcome(
            "此地医疗水平仅" + level + "级，无像样郎中。去医馆、青河县、" +
                "临江府或南疆药谷求医，或先服丹药/调息疗伤。", 0, false)
        // 旧语义：纯风寒在医馆按旧诊金即愈，草药可抵微恙。
        if (list.all { it.kind == Kind.COLD }) {
            val cost = LifeCycle.clinicCost(state.playerIllness)
            if (state.silver < cost) {
                if (state.playerIllness == 1 && (state.inventory["常见草药"] ?: 0) >= 2) {
                    state.inventory["常见草药"] = (state.inventory["常见草药"] ?: 0) - 2
                    store(state, emptyList())
                    state.health = (state.health + 10).coerceAtMost(100)
                    return ActionOutcome("陈郎中收下草药抵诊金，为你诊脉开方，病气渐退。", 60, true, -5)
                }
                return ActionOutcome("诊金需" + cost + "两，你银钱不足" +
                    "（微恙也可用常见草药2份抵诊金）。", 0, false)
            }
            state.silver -= cost
            store(state, emptyList())
            state.health = (state.health + 10).coerceAtMost(100)
            return ActionOutcome("郎中为你诊脉开方，服药后病气渐退。（诊金" + cost + "两）", 60, true, -5)
        }
        val cost = list.sumOf { it.kind.baseCost * it.severity } * (7 - level) / 4
        if (state.silver < cost) return ActionOutcome(
            "这身伤病诊金药费约需" + cost + "两，你银钱不足。可先服丹药、" +
                "请家人照料，或去医疗水平更高处（药谷/府城）疗效更好。", 0, false)
        state.silver -= cost
        val notes = mutableListOf<String>()
        list.forEach { c ->
            when {
                c.kind == Kind.FRACTURE && level < 3 ->
                    notes += "骨折需接骨，本地水平不足，只能固定止痛"
                c.kind == Kind.CHRONIC -> {
                    if (c.severity > 1) c.severity--
                    c.courseLeft = 7
                    notes += "慢性病难以根治，郎中开方调理，症状减轻"
                }
                else -> {
                    c.courseLeft = c.severity + 1
                    c.daysLeft = (c.daysLeft - level).coerceAtLeast(1)
                }
            }
        }
        store(state, list)
        state.health = (state.health + 4 * level).coerceAtMost(100)
        return ActionOutcome("郎中望闻问切，开方抓药（诊金药费" + cost + "两，医疗" +
            level + "级）。疗程已定，按日服药休养。" +
            if (notes.isNotEmpty()) notes.joinToString("；") + "。" else "",
            90, true, -6)
    }

    private fun acupuncture(state: GameState, list: MutableList<Condition>): ActionOutcome {
        if (list.isEmpty()) return noAilment()
        val level = medicalLevel(state)
        if (level < 3 && state.herbalism < 20) return ActionOutcome(
            "针灸需医馆以上水平或自身药学20（当前药学" + state.herbalism +
                "、本地医疗" + level + "级）。", 0, false)
        // 针灸零效果守卫(1531):各伤病病程已至下限且疗程已满时
        // 再针无任何变化,拒绝不收银不耗时,防没效果还扣费。
        if (list.all { it.daysLeft <= 1 && it.courseLeft >= 2 })
            return ActionOutcome(
                "伤病已至恢复下限，再针灸也无增益，先按疗程休养。", 0, false)
        val cost = 15 * list.maxOf { it.severity }
        if (state.silver < cost) return ActionOutcome("针灸需" + cost + "两，银钱不足。", 0, false)
        state.silver -= cost
        list.forEach { c ->
            val cut = when (c.kind) {
                Kind.INTERNAL, Kind.CHRONIC, Kind.FRACTURE -> 4
                Kind.POISON -> 1
                else -> 2
            }
            c.daysLeft = (c.daysLeft - cut).coerceAtLeast(1)
            c.courseLeft = maxOf(c.courseLeft, 2)
        }
        store(state, list)
        return ActionOutcome("银针落穴，气血渐通，内伤/慢性/骨折痛楚大减。（" +
            cost + "两）", 60, true, -4)
    }

    private fun takeMedicine(
        state: GameState, list: MutableList<Condition>, input: String
    ): ActionOutcome {
        if (list.isEmpty()) return noAilment()
        val item = listOf("回春丹", "疗伤散", "止血散", "解毒丹", "常见草药")
            .firstOrNull { input.contains(it) || input.contains("丹药") || input.contains("解毒") }
            ?.takeIf { (state.inventory[it] ?: 0) > 0 }
            ?: listOf("回春丹", "疗伤散", "止血散", "解毒丹")
                .firstOrNull { (state.inventory[it] ?: 0) > 0 }
            ?: return ActionOutcome("你行囊里没有丹药（回春丹/疗伤散/止血散/解毒丹）。", 0, false)
        state.inventory[item] = (state.inventory[item] ?: 0) - 1
        val notes = mutableListOf<String>()
        val iter = list.iterator()
        while (iter.hasNext()) {
            val c = iter.next()
            val power = when (item) {
                "回春丹" -> 12
                "疗伤散" -> if (c.kind.injury) 7 else 3
                "止血散" -> if (c.kind == Kind.LIGHT_WOUND || c.kind == Kind.HEAVY_WOUND) 6 else 1
                "解毒丹" -> if (c.kind == Kind.POISON) 12 else 1
                else -> 2
            }
            c.daysLeft -= power
            if (item == "回春丹" && c.severity > 1) c.severity--
            if (c.daysLeft <= 0 && c.kind != Kind.CHRONIC) {
                notes += c.kind.label + "痊愈"
                iter.remove()
            } else if (c.daysLeft <= 0) {
                c.daysLeft = Kind.CHRONIC.baseDays
                if (c.severity > 1) c.severity--
                notes += "慢性病被压下去了"
            }
        }
        store(state, list)
        state.health = (state.health + if (item == "回春丹") 25 else 12).coerceAtMost(100)
        if (item == "回春丹") state.pillToxicity += 1
        return ActionOutcome("你服下" + item + "，药力行开。" +
            if (notes.isNotEmpty()) notes.joinToString("、") + "。" else "伤病减轻。",
            30, true, -2)
    }

    private fun selfHeal(state: GameState, list: MutableList<Condition>): ActionOutcome {
        if (list.isEmpty()) return noAilment()
        if (state.stamina < 15) return ActionOutcome("体力不支，先休息进食再调息。", 0, false)
        list.forEach { c ->
            c.courseLeft = maxOf(c.courseLeft, 1)
            if (state.cultivation >= 50) c.daysLeft = (c.daysLeft - 1).coerceAtLeast(1)
        }
        store(state, list)
        return ActionOutcome("你闭目调息，以自身气血温养伤病" +
            if (state.cultivation >= 50) "，修为运转之下恢复加快。" else "，恢复虽慢却稳妥。",
            120, true, -12)
    }

    private fun familyCare(state: GameState, list: MutableList<Condition>): ActionOutcome {
        if (list.isEmpty()) return noAilment()
        val carer = state.family.firstOrNull { it.alive }
            ?: return ActionOutcome("身边无家人可照料，只能靠自己或求医。", 0, false)
        val today = Seasons.absoluteDay(state.year, state.month, state.day)
        if (state.medicalCareDay == today)
            return ActionOutcome("家人今日已照料过你，煎药擦身，守在床边。", 0, false)
        state.medicalCareDay = today
        list.forEach { it.courseLeft = maxOf(it.courseLeft, 1) }
        store(state, list)
        state.health = (state.health + 3).coerceAtMost(100)
        return ActionOutcome(carer.relation + carer.name +
            "为你煎药擦身、端水喂饭，守了半日。有人照料，恢复快些。", 60, true, 5)
    }

    private fun immortalDoctor(state: GameState, list: MutableList<Condition>): ActionOutcome {
        if (list.isEmpty() && state.disability == 0) return noAilment()
        val reachable = state.location.contains("修仙坊市") ||
            state.location.contains("南疆药谷") || state.sectId.isNotEmpty() ||
            state.cultivation >= 150
        if (!reachable) return ActionOutcome(
            "仙医只在修仙坊市、南疆药谷或宗门内坐诊，凡俗难请。" +
                "先去医馆郎中处，或修为到筑基自有门路。", 0, false)
        val stone = listOf("下品灵石", "灵石").firstOrNull { (state.inventory[it] ?: 0) > 0 }
        if (stone == null && state.silver < 500) return ActionOutcome(
            "仙医出手需下品灵石1枚或银500两，你付不起。", 0, false)
        if (stone != null) state.inventory[stone] = (state.inventory[stone] ?: 0) - 1
        else state.silver -= 500
        store(state, emptyList())
        if (state.disability > 0) state.disability--
        state.health = (state.health + 40).coerceAtMost(100)
        return ActionOutcome("仙医以灵气针法涤荡经脉，伤病尽去" +
            if (state.disability > 0) "，后遗症亦减轻一分。" else "，神清气爽。",
            120, true, -8)
    }

    /**
     * 每日伤病结算：病程推进、未治恶化、疗程加速、家人照料、
     * 痊愈后遗症、时疫/慢性/丹毒新发。返回纪事条目。
     */
    fun settleDay(state: GameState): List<String> {
        if (state.dead) return emptyList()
        val events = mutableListOf<String>()
        val list = conditions(state)
        val today = Seasons.absoluteDay(state.year, state.month, state.day)
        val cared = state.medicalCareDay == today - 1 ||
            state.family.any { it.alive && it.lastCareDay == today - 1 }
        val rng = Random(today * 104729L + state.name.hashCode())
        val iter = list.iterator()
        while (iter.hasNext()) {
            val c = iter.next()
            val treated = c.courseLeft > 0
            if (treated) c.courseLeft--
            var progress = 1 + if (treated) 1 else 0 + if (cared) 1 else 0
            if (c.kind == Kind.CHRONIC && !treated) progress = 0
            c.daysLeft -= progress
            // 未医治的重症可能恶化。
            if (!treated && c.severity < 3 &&
                c.kind in setOf(Kind.POISON, Kind.PLAGUE, Kind.INTERNAL) &&
                rng.nextInt(100) < 10) {
                c.severity++
                events += "你的" + c.kind.label + "未得医治，病情加重（" +
                    c.kind.symptom + "），再拖恐有性命之忧。"
            }
            // 每日损耗（风寒损耗已由 LifeCycle 结算，不重复扣）。
            val drain = if (c.kind == Kind.COLD) 0
                else c.kind.dailyDrain * c.severity / 2
            if (drain > 0) state.health =
                (state.health - if (cared) drain / 2 else drain).coerceAtLeast(0)
            if (c.daysLeft <= 0) {
                if (c.kind == Kind.CHRONIC) {
                    c.daysLeft = Kind.CHRONIC.baseDays
                    if (treated && c.severity > 1) c.severity--
                    events += "慢性病暂得压制，仍需长期调理。"
                } else {
                    iter.remove()
                    events += "你的" + c.kind.label + "痊愈了。"
                    // 重症未治痊愈易留后遗症残疾。
                    if (c.severity >= 2 && !treated && rng.nextInt(100) < 35 &&
                        state.disability < 3) {
                        state.disability++
                        events += "只是拖得太久，落下后遗症（残疾" +
                            state.disability + "级），行动迟缓，体力上限受损。"
                    }
                }
            }
        }
        // 新发：时疫（冬/饥荒隐患/繁华地）、慢性（高龄）、丹毒中毒。
        if (list.none { it.kind == Kind.PLAGUE } &&
            (state.hazardFamine >= 60 || Seasons.of(state).season == Seasons.Season.WINTER) &&
            rng.nextInt(1000) < if (state.hazardFamine >= 60) 6 else 1) {
            list += Condition(Kind.PLAGUE, if (state.health < 40) 2 else 1,
                Kind.PLAGUE.baseDays, 0, "时疫流行")
            events += "时疫流行，你染上疫病，高热卧床。速去医馆，莫拖延。"
        }
        if (state.age >= 55 && list.none { it.kind == Kind.CHRONIC } &&
            rng.nextInt(1000) < 2) {
            list += Condition(Kind.CHRONIC, 1, Kind.CHRONIC.baseDays, 0, "年老体衰")
            events += "年岁渐长，你落下慢性病根，需长期调理。"
        }
        if (state.pillToxicity >= 5 && list.none { it.kind == Kind.POISON } &&
            rng.nextInt(100) < 20) {
            list += Condition(Kind.POISON, 1, Kind.POISON.baseDays, 0, "丹毒积聚")
            events += "丹毒积聚发作，你唇色发青，中了毒。需解毒丹或求医。"
        }
        store(state, list)
        return events
    }

    /** 细化死因（QA 统计联动）：重症伤病优先于笼统气血耗尽。 */
    fun fatalCause(state: GameState): String? {
        val list = conditions(state)
        val worst = list.filter { it.severity >= 2 }
            .maxByOrNull { it.severity * 10 + it.kind.dailyDrain } ?: return null
        if (state.health > 5) return null
        return when (worst.kind) {
            Kind.PLAGUE -> "时疫不治"
            Kind.POISON -> "中毒身亡"
            Kind.FRACTURE, Kind.HEAVY_WOUND, Kind.INTERNAL -> "重伤不治"
            Kind.CHRONIC -> "久病不治"
            else -> "重病不治"
        }
    }

    /** QA 死因统计：每次死亡按细化死因计数，跨世保留在存档。 */
    fun recordDeath(state: GameState, cause: String) {
        state.deathCauseStats[cause] = (state.deathCauseStats[cause] ?: 0) + 1
    }

    fun deathStatsText(state: GameState): String =
        if (state.deathCauseStats.isEmpty()) "尚无死亡记录"
        else state.deathCauseStats.entries.sortedByDescending { it.value }
            .joinToString("、") { it.key + "×" + it.value }
}
