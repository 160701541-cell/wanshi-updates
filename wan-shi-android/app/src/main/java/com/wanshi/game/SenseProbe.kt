package com.wanshi.game

/**
 * 神识探查（用户 2026-12-19 拍板）：境界默认看不见。
 *
 * 判断他人境界只有三条路：同/低境界一眼看穿、神识探查、
 * 战斗特征推断（炼气千纸鹤/法器、筑基御剑、元婴神识化形、
 * 化神法天象地，名称参考《凡人修仙传》）。界面与名牌禁止
 * 直露他人境界/灵根，只显示「上次所知」标记。
 *
 * 探查被发现规则：探查落在对方神识范围内必被发现且对方
 * 能锁定探查者；范围外（探查者境界更高、站在对方神识外
 * 的环带里）几乎无感，境界差越大越无感；对方身法（敏捷）
 * 高时另有无方向的微弱提示，只知「有人窥探」不知是谁、
 * 不知方位。被锁定发现是冒犯：怨恨累积，90 天内三次
 * 被发现触发敌意。
 *
 * 得知境界只标记上次所知（[GameState.knownRealms]），不随
 * 对方突破自动更新；标记超过一年（360 游戏日）为旧闻。
 * 看不穿的旧同辈改称前辈（见 [addressForm]）。
 */
object SenseProbe {

    /** 各境界神识范围（米），下标与 Lifespan.REALMS 对齐；凡人无神识。 */
    val SENSE_RANGE_M = listOf(0, 30, 120, 400, 1200, 4000, 12000, 40000, 120000, 400000)

    /**
     * 文本指令无坐标时的回退距离（米，草案待策划照单）：
     * 结果文案必须标注「同地近距估算」，不许静默冒充真距离。
     * UI 路径应传 MainActivity.selectedDistM 真距离。
     */
    const val FALLBACK_DISTANCE_M = 15

    /** 上次所知标记保鲜期（游戏日）：超过即旧闻。 */
    const val MARK_FRESH_DAYS = 360L

    /** 被发现计数衰减期（游戏日）：超过则 strikes 清零。 */
    const val STRIKE_DECAY_DAYS = 90L

    /** 90 天内被发现达到此次数触发敌意。 */
    const val HOSTILE_STRIKES = 3

    enum class Tier { EXACT, VAGUE, UNFATHOMABLE, UNKNOWN, OUT_OF_RANGE }

    enum class Detection { NONE, VAGUE_HINT, DETECTED_IDENTITY }

    data class Result(
        val tier: Tier,
        val detection: Detection,
        /** 被发现概率（%），供 UI/日志展示与矩阵验收。 */
        val detectPct: Int,
        /** 无方向微弱提示概率（%）。 */
        val hintPct: Int,
        /** EXACT 时的对方境界下标；VAGUE/UNFATHOMABLE 时为推断下限；否则 -1。 */
        val knownRealmIndex: Int,
        /** EXACT 且层数已知时的层数 1..12，否则 -1。 */
        val knownLayer: Int
    )

    fun senseRangeM(realmIndex: Int): Int =
        SENSE_RANGE_M[realmIndex.coerceIn(0, SENSE_RANGE_M.lastIndex)]

    /**
     * 范围外被发现概率（%）：境界差 1→8、2→3、≥3→1（几乎无感）。
     * 范围内恒 100（必被发现），由 [probe] 直接判定，不走此表。
     */
    fun outsideDetectPct(realmDiff: Int): Int = when {
        realmDiff <= 0 -> 100
        realmDiff == 1 -> 8
        realmDiff == 2 -> 3
        else -> 1
    }

    /** 身法（敏捷）带来的无方向提示概率（%）：身法 14 起步，每点 +3，封顶 30。 */
    fun hintPct(targetAgility: Int): Int =
        ((targetAgility - 14) * 3).coerceIn(0, 30)

    /**
     * 纯判定（无副作用，roll 由调用方种子给出，保证确定性与可测）：
     * [rollDetect]/[rollHint] ∈ [0,1)。
     */
    fun probe(
        proberRealm: Int, targetRealm: Int, targetLayer: Int = -1,
        distanceM: Int, targetAgility: Int,
        rollDetect: Double = 0.0, rollHint: Double = 0.0
    ): Result {
        val hint = hintPct(targetAgility)
        if (proberRealm <= 0) {
            // 凡人无神识：凡人看凡人是寻常眼力，修士境界看不见。
            return if (targetRealm <= 0) Result(Tier.EXACT, Detection.NONE, 0, 0, 0, -1)
            else Result(Tier.UNKNOWN, Detection.NONE, 0, 0, -1, -1)
        }
        if (distanceM > senseRangeM(proberRealm)) {
            return Result(Tier.OUT_OF_RANGE, Detection.NONE, 0, 0, -1, -1)
        }
        val tier = when {
            targetRealm <= proberRealm -> Tier.EXACT
            targetRealm == proberRealm + 1 -> Tier.VAGUE
            else -> Tier.UNFATHOMABLE
        }
        val knownRealm = when (tier) {
            Tier.EXACT -> targetRealm
            Tier.VAGUE -> proberRealm + 1
            else -> proberRealm + 2
        }
        val knownLayer = if (tier == Tier.EXACT) targetLayer else -1
        // 对方神识范围内必被发现并被锁定（凡人无神识，永不锁定）。
        if (targetRealm > 0 && distanceM <= senseRangeM(targetRealm)) {
            return Result(tier, Detection.DETECTED_IDENTITY, 100, hint, knownRealm, knownLayer)
        }
        val pct = outsideDetectPct(proberRealm - targetRealm)
        val detection = when {
            rollDetect * 100 < pct -> Detection.DETECTED_IDENTITY
            rollHint * 100 < hint -> Detection.VAGUE_HINT
            else -> Detection.NONE
        }
        return Result(tier, detection, pct, hint, knownRealm, knownLayer)
    }

    // ---- 战斗特征推断：只给境界下限，不给确切境界 ----

    enum class Feature(val label: String, val minRealmIndex: Int) {
        PAPER_CRANE("千纸鹤传讯", 1),
        ARTIFACT("御使法器", 1),
        SWORD_FLIGHT("御剑飞行", 2),
        SENSE_FORM("神识化形", 4),
        DHARMA_BODY("法天象地", 5)
    }

    /** 由层数编码（SpiritRootNpc.realmLabel 的编码）换算境界下标。 */
    fun realmIndexOfLayerCode(code: Int): Int = when {
        code <= 0 -> 0
        code <= 12 -> 1
        else -> (code - 11).coerceAtMost(Lifespan.REALMS.lastIndex)
    }

    /** 炼气层数编码即层数；其余境界层数未知返回 -1。 */
    fun layerOfLayerCode(code: Int): Int = if (code in 1..12) code else -1

    /** NPC 身法（敏捷）：种子确定性 8..20 + 境界下标，与 Combat.playerSpeed 同尺度。 */
    fun agilityOfNpc(seed: Int, realmIndex: Int): Int =
        8 + (SceneDynamics.hash01(seed xor 0xA61) * 13).toInt() + realmIndex

    // ---- 上次所知标记：knownRealms[id] = "境界|层|绝对天|来源|下限0/1" ----

    data class Mark(
        val realmIndex: Int, val layer: Int, val day: Long,
        val source: String, val lowerBound: Boolean
    ) {
        fun isStale(nowDay: Long): Boolean = nowDay - day > MARK_FRESH_DAYS
    }

    fun markOf(state: GameState, id: String): Mark? {
        val raw = state.knownRealms[id] ?: return null
        val f = raw.split("|")
        if (f.size < 5) return null
        val realm = f[0].toIntOrNull() ?: return null
        val day = f[2].toLongOrNull() ?: return null
        return Mark(realm.coerceIn(0, Lifespan.REALMS.lastIndex),
            f[1].toIntOrNull() ?: -1, day, f[3], f[4] == "1")
    }

    /**
     * 写入标记：确切所知恒覆盖；下限推断只在强于旧标记或旧标记
     * 已过期时覆盖，弱推断不冲掉确切旧闻。
     */
    fun recordMark(state: GameState, id: String, mark: Mark) {
        val old = markOf(state, id)
        val now = Relationships.absoluteDay(state)
        val accept = when {
            old == null -> true
            !mark.lowerBound -> true
            old.lowerBound -> mark.realmIndex >= old.realmIndex
            else -> old.isStale(now) && mark.realmIndex > old.realmIndex
        }
        if (accept) {
            state.knownRealms[id] = listOf(
                mark.realmIndex.toString(), mark.layer.toString(),
                mark.day.toString(), mark.source,
                if (mark.lowerBound) "1" else "0"
            ).joinToString("|")
        }
    }

    fun realmLabel(realmIndex: Int, layer: Int): String {
        val base = Lifespan.REALMS[realmIndex.coerceIn(0, Lifespan.REALMS.lastIndex)].label
        return if (layer in 1..12 && realmIndex > 0) base + "第" + layer + "层" else base
    }

    /** 界面唯一允许展示的他人境界文案：上次所知，绝不直露当前境界。 */
    fun knownText(state: GameState, id: String): String {
        val mark = markOf(state, id) ?: return "境界未明（未曾探查）"
        val now = Relationships.absoluteDay(state)
        val age = (now - mark.day).coerceAtLeast(0)
        val core = if (mark.lowerBound) "至少" + realmLabel(mark.realmIndex, -1)
            else realmLabel(mark.realmIndex, mark.layer)
        val whenText = when {
            age == 0L -> "今日所知"
            age < 30 -> age.toString() + "天前所知"
            else -> (age / 30).toString() + "个月前所知"
        }
        return (if (mark.isStale(now)) "旧闻：" else "上次所知：") + core +
            "（" + mark.source + "·" + whenText +
            if (mark.isStale(now)) "，如今未必" else "" + "）"
    }

    /**
     * 称呼：同境界道友、低境界小友；看不穿（探查 VAGUE/
     * UNFATHOMABLE，或标记显示对方不低于自己且已过期）称前辈
     * ——旧同辈如今看不穿，改称前辈；全然未知称阁下。
     */
    fun addressForm(state: GameState, id: String, lastTier: Tier? = null): String {
        val mine = Cultivation.realmIndex(state)
        val mark = markOf(state, id)
        return when {
            lastTier == Tier.VAGUE || lastTier == Tier.UNFATHOMABLE -> "前辈"
            mark == null -> "阁下"
            mark.lowerBound && mark.realmIndex > mine -> "前辈"
            !mark.lowerBound && mark.realmIndex > mine -> "前辈"
            !mark.lowerBound && mark.realmIndex == mine &&
                mark.isStale(Relationships.absoluteDay(state)) -> "前辈"
            mark.realmIndex == mine -> "道友"
            mark.realmIndex < mine -> "小友"
            else -> "阁下"
        }
    }

    // ---- 探查结算：写标记、被发现累积怨恨/敌意 ----

    data class Outcome(val text: String, val result: Result, val hostile: Boolean)

    /**
     * 对一名在场者探查并结算。[person] 非空时被发现走统一关系
     * 入口扣怨恨；可见修士等无 PersonState 者只记 strikes。
     */
    fun probeAndSettle(
        state: GameState, id: String, displayName: String,
        targetRealm: Int, targetLayer: Int, distanceM: Int,
        targetAgility: Int, person: PersonState? = null
    ): Outcome {
        val mine = Cultivation.realmIndex(state)
        val now = Relationships.absoluteDay(state)
        val seed = (id.hashCode() * 31 + now.toInt() * 7 + state.hour)
        val result = probe(
            mine, targetRealm, targetLayer, distanceM, targetAgility,
            rollDetect = SceneDynamics.hash01(seed xor 0x5EED).toDouble(),
            rollHint = SceneDynamics.hash01(seed xor 0xBEEF).toDouble()
        )
        if (result.tier == Tier.OUT_OF_RANGE) {
            return Outcome("对方在你的神识范围（" + senseRangeM(mine) +
                "米）之外，探不到。", result, false)
        }
        if (result.tier == Tier.UNKNOWN) {
            return Outcome("你尚无神识，看不出" + displayName +
                "的境界——只能从其手段特征推断。", result, false)
        }
        recordMark(state, id, Mark(
            result.knownRealmIndex, result.knownLayer, now, "神识探查",
            lowerBound = result.tier != Tier.EXACT
        ))
        val seen = when (result.tier) {
            Tier.EXACT -> "神识一扫，" + displayName + "的境界一览无余：" +
                realmLabel(result.knownRealmIndex, result.knownLayer) + "。"
            Tier.VAGUE -> "神识探去如泥牛入海，只觉气息远胜于你——" +
                displayName + "至少高你一个大境，看不真切。"
            else -> "神识探去如临深渊，" + displayName +
                "的境界深不可测，绝非你能窥探。"
        }
        var hostile = false
        var reaction = ""
        when (result.detection) {
            Detection.DETECTED_IDENTITY -> {
                val strikes = bumpStrikes(state, id, now)
                val resentment = 4 + maxOf(0, targetRealm - mine) * 4 + (strikes - 1) * 6
                if (person != null) {
                    Relationships.changePerson(state, person,
                        closenessDelta = -2, resentmentDelta = resentment)
                }
                hostile = strikes >= HOSTILE_STRIKES
                reaction = if (hostile) displayName +
                    "目光如电锁定你——屡次窥探，已动真怒，敌意已生！"
                else displayName + "若有所觉，目光扫向你这边——探查被发现了（怨恨+" +
                    resentment + "）。"
            }
            Detection.VAGUE_HINT ->
                reaction = displayName + "眉头微动，似有所觉，却辨不清方位。"
            Detection.NONE -> {}
        }
        val address = addressForm(state, id, result.tier)
        return Outcome(seen + reaction + "（称呼：" + address + "）", result, hostile)
    }

    /** 观察到战斗特征：只记下限标记，返回文案。 */
    fun observeFeature(state: GameState, id: String, displayName: String,
                       feature: Feature): String {
        recordMark(state, id, Mark(feature.minRealmIndex, -1,
            Relationships.absoluteDay(state), feature.label + "所见", lowerBound = true))
        return displayName + "使出" + feature.label + "——此乃" +
            realmLabel(feature.minRealmIndex, -1) + "以上的手段，其境界至少在此。"
    }

    /** probeStrikes[id] = "次数|最近被发现绝对天"，超衰减期清零重计。 */
    private fun bumpStrikes(state: GameState, id: String, now: Long): Int {
        val f = state.probeStrikes[id]?.split("|")
        val prevCount = f?.getOrNull(0)?.toIntOrNull() ?: 0
        val prevDay = f?.getOrNull(1)?.toLongOrNull() ?: -1L
        val count = if (prevDay >= 0 && now - prevDay <= STRIKE_DECAY_DAYS)
            prevCount + 1 else 1
        state.probeStrikes[id] = count.toString() + "|" + now
        return count
    }

    fun strikesOf(state: GameState, id: String): Int {
        val f = state.probeStrikes[id]?.split("|") ?: return 0
        val day = f.getOrNull(1)?.toLongOrNull() ?: return 0
        if (Relationships.absoluteDay(state) - day > STRIKE_DECAY_DAYS) return 0
        return f.getOrNull(0)?.toIntOrNull() ?: 0
    }

    // ---- 指令入口：神识探查<姓名> / 探查<姓名> ----

    fun isProbeCommand(input: String): Boolean =
        input.startsWith("神识探查") || input.startsWith("探查") ||
            input.startsWith("探一探")

    fun command(state: GameState, input: String): ActionOutcome {
        val name = input.removePrefix("神识探查").removePrefix("探查")
            .removePrefix("探一探").trim()
        // 同地命名 NPC 优先；其次今日在场可见修士。
        val person = state.people.firstOrNull {
            it.location == state.location && (name.isEmpty() || it.name.contains(name))
        }
        if (person != null) {
            val (_, code) = SpiritRootNpc.profileOf(person)
            val realm = realmIndexOfLayerCode(code)
            val outcome = probeAndSettle(
                state, person.id, person.name, realm, layerOfLayerCode(code),
                distanceM = FALLBACK_DISTANCE_M,
                targetAgility = agilityOfNpc(person.id.hashCode(), realm),
                person = person
            )
            return ActionOutcome(outcome.text + "（同地近距估算）", 5, true)
        }
        val vis = SpiritRootNpc.visibleToday(state).firstOrNull {
            name.isEmpty() || it.name.contains(name)
        } ?: return ActionOutcome(
            "此处没有可探查之人（探查须与对方同地、且在神识范围内）。", 0, false)
        val realm = realmIndexOfLayerCode(vis.layer)
        val outcome = probeAndSettle(
            state, "vis:" + vis.name, vis.name, realm, layerOfLayerCode(vis.layer),
            distanceM = FALLBACK_DISTANCE_M,
            targetAgility = agilityOfNpc(vis.name.hashCode(), realm)
        )
        return ActionOutcome(outcome.text + "（同地近距估算）", 5, true)
    }
}
