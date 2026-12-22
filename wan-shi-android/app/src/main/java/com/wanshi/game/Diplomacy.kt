package com.wanshi.game

/**
 * P4.15 势力外交：国家、朝堂、宗门、门派之间交互外交。
 *
 * 势力间关系矩阵（友好/中立/敌对/同盟/附属/宣战）由引擎按
 * 势力利益、实力与积怨确定性推进：每日演化、积怨推高
 * P4.14 隐患（朝廷-北境部族积怨驱动战争隐患、青云宗-散修
 * 联盟积怨驱动宗门大战隐患、朝堂派系积怨驱动政变隐患），
 * 大事件由此驱动而非随机。外交行动（结盟、联姻、纳贡、
 * 通商、宣战、停战、调停、刺探）由引擎在关系跨阈时自动
 * 发生并入纪事；玩家可作使者传话、斡旋、调停、站队，
 * 影响有上限（单次 ±5、每日一次），个人无法扭转大势。
 *
 * 个人层面外交即现有关系四维+承诺/泄密/赠礼；势力身份对
 * 个人关系传导：敌对势力成员互相戒备（怨恨上升、信任受限），
 * 同盟势力成员亲近。NPC API 人设框架包含势力立场。
 */
object Diplomacy {
    data class FactionDef(
        val id: String, val name: String, val kind: String,
        val power: Int, val interest: String
    )

    val FACTIONS = listOf(
        FactionDef("court", "大晟朝廷", "国家朝堂", 90, "维稳、赋税、边防"),
        FactionDef("north", "北境部族", "邻国部族", 70, "牧场、互市、劫掠"),
        FactionDef("qingyun", "青云宗", "修仙宗门", 80, "灵脉、秘境、正道名望"),
        FactionDef("sanxiu", "散修联盟", "修仙宗门", 65, "坊市、自由、资源"),
        FactionDef("shaolin", "少林寺", "武林门派", 60, "佛门香火、武林秩序"),
        FactionDef("wudang", "武当派", "武林门派", 55, "道门清修、江湖声望"),
        FactionDef("gaibang", "丐帮", "武林门派", 45, "消息、江湖义气"),
        FactionDef("xuelian", "血莲教", "邪教", 40, "传教、血祭、颠覆"),
        FactionDef("yaizu", "妖族", "妖族势力", 75, "领地、灵脉、血脉繁衍")
    )

    fun factionOf(name: String): FactionDef? =
        FACTIONS.firstOrNull { it.name == name || it.id == name }

    private fun key(a: String, b: String): String =
        if (a < b) a + "|" + b else b + "|" + a

    /** 关系基线：利益冲突者天然积怨，利益相合者亲近。 */
    private fun baseline(a: String, b: String): Int {
        val pair = setOf(a, b)
        return when {
            pair == setOf("court", "north") -> -35
            pair == setOf("qingyun", "sanxiu") -> -30
            pair == setOf("court", "xuelian") -> -70
            pair == setOf("shaolin", "xuelian") -> -60
            pair == setOf("wudang", "xuelian") -> -55
            pair == setOf("gaibang", "xuelian") -> -45
            pair == setOf("shaolin", "wudang") -> 35
            pair == setOf("court", "shaolin") -> 20
            pair == setOf("court", "gaibang") -> 10
            pair == setOf("qingyun", "shaolin") -> 15
            pair == setOf("court", "yaizu") -> -20
            pair == setOf("qingyun", "yaizu") -> -30
            pair == setOf("gaibang", "yaizu") -> -10
            pair == setOf("xuelian", "yaizu") -> 10
            else -> 0
        }
    }

    fun ensure(state: GameState) {
        for (i in FACTIONS.indices) {
            for (j in i + 1 until FACTIONS.size) {
                val k = key(FACTIONS[i].id, FACTIONS[j].id)
                if (k !in state.diplomacyScores) {
                    state.diplomacyScores[k] =
                        baseline(FACTIONS[i].id, FACTIONS[j].id)
                }
            }
        }
    }

    fun score(state: GameState, aId: String, bId: String): Int {
        ensure(state)
        return state.diplomacyScores[key(aId, bId)] ?: 0
    }

    fun statusOf(score: Int, override: String = ""): String = when {
        override.isNotBlank() -> override
        score >= 60 -> "同盟"
        score >= 25 -> "友好"
        score <= -60 -> "宣战"
        score <= -25 -> "敌对"
        else -> "中立"
    }

    fun status(state: GameState, aId: String, bId: String): String =
        statusOf(score(state, aId, bId),
            state.diplomacyStatus[key(aId, bId)] ?: "")

    /**
     * 关系档位日常后果（line-faction F1 原包形态：HEAD 已含
     * faction-1222 传导版 adjust(propagate)，本段只读 status、
     * 不动 adjust；测试以 propagate=false 隔离传导）：
     * 商路两对——朝廷与北境互市、青云与散修坊市。友好通商降价、
     * 敌对宣战商队绕道涨价；基线两对皆敌对（-35/-30），商路
     * 不畅 +10% 是世界现状，玩家斡旋通商能真把物价压下来。
     */
    fun tradePercent(state: GameState): Int {
        fun term(a: String, b: String): Int = when (status(state, a, b)) {
            "同盟" -> -6
            "附属" -> -4
            "友好" -> -3
            "敌对" -> 5
            "宣战" -> 10
            else -> 0
        }
        return (term("court", "north") + term("qingyun", "sanxiu"))
            .coerceIn(-12, 20)
    }

    fun tradeText(state: GameState): String {
        val p = tradePercent(state)
        return when {
            p > 0 -> "商路受阻（物价+" + p + "%）"
            p < 0 -> "商路通畅（物价" + p + "%）"
            else -> "商路如常"
        }
    }

    /** 盟友驰援实力：同盟/附属势力 power 合计，中立友好不发兵。 */
    fun alliedPower(state: GameState, factionId: String): Int =
        FACTIONS.filter { it.id != factionId }
            .filter { status(state, factionId, it.id) in listOf("同盟", "附属") }
            .sumOf { it.power }

    /**
     * 边境战事盟军驰援人数：朝廷与北境敌对/宣战时，朝廷盟友
     * 按实力五分之一发兵；基线朝廷无同盟为 0，不改现有平衡，
     * 结盟（玩家动作/有机演化）后才真有援军进 War.playerUnits。
     */
    fun courtReinforcement(state: GameState): Int =
        if (score(state, "court", "north") <= -25)
            alliedPower(state, "court") / 5 else 0

    /**
     * 关系变动并向第三方传导（势力外交不是孤立两两数）：
     * A 与 B 交好，A 的盟友对 B 亦趋暖、A 的仇敌对 B 趋冷，
     * 传导量为变动的五分之一（整数截断，小变动不传导防噪声）。
     * propagate=false 供传导内部调用，防递归放大。
     */
    fun adjust(
        state: GameState, aId: String, bId: String, delta: Int,
        propagate: Boolean = true
    ) {
        ensure(state)
        if (aId == bId || delta == 0) return
        val k = key(aId, bId)
        state.diplomacyScores[k] =
            ((state.diplomacyScores[k] ?: 0) + delta).coerceIn(-100, 100)
        if (!propagate) return
        val spread = delta / 5
        if (spread == 0) return
        for (c in FACTIONS) {
            if (c.id == aId || c.id == bId) continue
            val ac = score(state, aId, c.id)
            val bc = score(state, bId, c.id)
            if (ac >= 25) adjust(state, bId, c.id, spread, false)
            else if (ac <= -25) adjust(state, bId, c.id, -spread, false)
            if (bc >= 25) adjust(state, aId, c.id, spread, false)
            else if (bc <= -25) adjust(state, aId, c.id, -spread, false)
        }
    }

    /** 某势力当前头号对头：关系最低者，同分取实力强者。 */
    fun rivalOf(state: GameState, factionId: String): FactionDef? =
        FACTIONS.filter { it.id != factionId }
            .minWithOrNull(
                compareBy<FactionDef> { score(state, factionId, it.id) }
                    .thenByDescending { it.power }
            )

    /**
     * 眼界解锁（设计总纲）：凡人只知乡里势力，炼气/有门派
     * 宗门身份/声望者知百州格局，筑基以上知天下大势秘辛。
     */
    fun horizonLevel(state: GameState): Int = when {
        Cultivation.realmIndex(state) >= 2 -> 2
        Cultivation.realmIndex(state) >= 1 ||
            state.martialSectId.isNotBlank() || state.sectId.isNotBlank() ||
            state.jianghuReputation >= 20 -> 1
        else -> 0
    }

    fun summary(state: GameState): String {
        ensure(state)
        if (horizonLevel(state) == 0) {
            return "你只知柳溪镇一带乡里事，天下大势非凡人所能窥见。" +
                "（修行入门或拜入门派后眼界渐开）"
        }
        val notable = mutableListOf<String>()
        for (i in FACTIONS.indices) {
            for (j in i + 1 until FACTIONS.size) {
                val a = FACTIONS[i]; val b = FACTIONS[j]
                val s = score(state, a.id, b.id)
                if (s >= 25 || s <= -25) {
                    notable.add(a.name + "-" + b.name + "：" +
                        status(state, a.id, b.id) + "(" + s + ")")
                }
            }
        }
        val base = if (notable.isEmpty()) "天下势力大体相安。"
            else notable.joinToString("；")
        // 玩家在各势力眼中的态度须可见，否则站队/纳贡无反馈闭环。
        val standing = FACTIONS.mapNotNull { f ->
            val v = state.factionStanding[f.name] ?: 0
            if (v == 0) null else f.name + (if (v > 0) "+" else "") + v
        }
        return if (standing.isEmpty()) base
            else base + "。对你态度：" + standing.joinToString("、")
    }

    /**
     * 每日演化：关系向基线缓慢回归，积怨（低于 -40）有概率
     * 进一步恶化并推高对应隐患；跨阈触发外交行动纪事。
     * 确定性种子，同日重复结算由调用方日结算保证一次。
     */
    fun settleDay(state: GameState): List<String> {
        ensure(state)
        val entries = mutableListOf<String>()
        val seed = state.year * 372 + state.month * 31 + state.day
        for (i in FACTIONS.indices) {
            for (j in i + 1 until FACTIONS.size) {
                val a = FACTIONS[i]; val b = FACTIONS[j]
                val k = key(a.id, b.id)
                val before = state.diplomacyScores[k] ?: 0
                val base = baseline(a.id, b.id)
                var after = before + when {
                    before < base -> 1
                    before > base -> -1
                    else -> 0
                }
                // 积怨恶化：确定性低频。
                if (before <= -40 && (seed + i * 7 + j * 13) % 17 == 0) {
                    after -= 3
                }
                // 利益相合者通商联姻渐亲。
                if (base >= 20 && (seed + i * 5 + j * 11) % 23 == 0) {
                    after += 2
                }
                after = after.coerceIn(-100, 100)
                state.diplomacyScores[k] = after
                // 附属条约生命周期：此前 diplomacyStatus 无任何写入方，
                // 「附属」只是存档里的死字符串。关系极亲（>=75）且
                // 实力悬殊（强者>=弱者1.5倍）时弱者附属强者；
                // 关系跌破 40 则解附。条约事件优先于普通跨阈纪事。
                val overrideBefore = state.diplomacyStatus[k] ?: ""
                var treatyEvent: String? = null
                if (overrideBefore == "附属" && after < 40) {
                    state.diplomacyStatus.remove(k)
                    treatyEvent = "外交·解附：" + a.name + "与" + b.name +
                        "附属关系解除，各自为政。"
                } else if (overrideBefore.isBlank() && after >= 75) {
                    val stronger = if (a.power >= b.power) a else b
                    val weaker = if (stronger === a) b else a
                    if (stronger.power * 2 >= weaker.power * 3) {
                        state.diplomacyStatus[k] = "附属"
                        treatyEvent = "外交·纳附：" + weaker.name +
                            "实力不济，附属" + stronger.name +
                            "，岁贡称臣以求庇护。"
                    }
                }
                val beforeStatus = statusOf(before, overrideBefore)
                val afterStatus =
                    statusOf(after, state.diplomacyStatus[k] ?: "")
                if (treatyEvent != null) {
                    entries.add(treatyEvent)
                } else if (beforeStatus != afterStatus) {
                    entries.add(diplomaticEvent(a, b, afterStatus))
                }
            }
        }
        // 隐患由外交积怨驱动（P4.14 衔接）。
        val warScore = score(state, "court", "north")
        if (warScore <= -40) {
            state.hazardWar = (state.hazardWar + 1).coerceAtMost(100)
        }
        val sectScore = score(state, "qingyun", "sanxiu")
        if (sectScore <= -40) {
            state.hazardSectWar = (state.hazardSectWar + 1).coerceAtMost(100)
        }
        val cultScore = score(state, "court", "xuelian")
        if (cultScore <= -60 && state.townSecurity < 40) {
            state.hazardCult = (state.hazardCult + 1).coerceAtMost(100)
        }
        return entries
    }

    private fun diplomaticEvent(
        a: FactionDef, b: FactionDef, status: String
    ): String = when (status) {
        "同盟" -> "外交·结盟：" + a.name + "与" + b.name +
            "缔结同盟，互通有无，联姻通商。"
        "友好" -> "外交·通商：" + a.name + "与" + b.name +
            "关系转暖，开互市、通使节。"
        "敌对" -> "外交·交恶：" + a.name + "与" + b.name +
            "积怨加深，边境/江湖摩擦不断。"
        "宣战" -> "外交·宣战：" + a.name + "与" + b.name +
            "正式宣战，大战阴云笼罩。"
        else -> "外交·停战：" + a.name + "与" + b.name +
            "达成停战，暂罢干戈。"
    }

    fun isDiplomacyCommand(input: String): Boolean =
        input.contains("外交") || input.contains("斡旋") ||
            input.contains("调停") || input.contains("传话") ||
            input.contains("站队") || input.contains("势力关系") ||
            input.contains("通商") || input.contains("纳贡") ||
            input.contains("结盟") || input.contains("停战")

    /**
     * 玩家使者行动：影响上限单次 ±5、每日一次；需江湖声望
     * 或门派/宗门身份为凭。站队则一方亲近、一方交恶。
     */
    fun command(state: GameState, input: String): ActionOutcome {
        ensure(state)
        if (input.contains("势力关系") || input == "外交") {
            return ActionOutcome(summary(state), 0, true)
        }
        // 按输入中出现顺序解析：旧实现按 FACTIONS 表序，
        // 「站队散修联盟与青云宗」会误站青云宗。
        val named = FACTIONS.filter { input.contains(it.name) }
            .sortedBy { input.indexOf(it.name) }
        // 「站队青云宗」单势力亦可：对头取其当前头号仇敌。
        val pair: Pair<FactionDef, FactionDef>? = when {
            named.size >= 2 -> named[0] to named[1]
            named.size == 1 && input.contains("站队") ->
                rivalOf(state, named[0].id)?.let { named[0] to it }
            else -> null
        }
        if (pair == null) {
            return ActionOutcome(
                summary(state) + "\n用法：「斡旋大晟朝廷与北境部族」" +
                    "「调停青云宗与散修联盟」「站队青云宗」" +
                    "「通商少林寺与武当派」「纳贡大晟朝廷与北境部族」。",
                0, true
            )
        }
        val today = Relationships.absoluteDay(state)
        if (state.envoyDay == today) {
            return ActionOutcome("你今日已奔走外交，明日再议。", 0, false)
        }
        val credential = state.jianghuReputation >= 10 ||
            state.martialSectId.isNotBlank() || state.sectId.isNotBlank()
        if (!credential) {
            return ActionOutcome(
                "人微言轻：作使者需江湖声望 10 以上，或有门派/宗门身份。",
                0, false
            )
        }
        val a = pair.first; val b = pair.second
        // 前置校验不通过不消耗当日使者次数。
        if (input.contains("纳贡") && state.silver < 20) {
            return ActionOutcome(
                "纳贡需备银 20 两打点使节，你囊中不足。", 0, false)
        }
        if (input.contains("结盟") && score(state, a.id, b.id) < 50) {
            return ActionOutcome(
                a.name + "与" + b.name + "关系未至可结盟（需 50，现" +
                    score(state, a.id, b.id) + "），先斡旋通商再议。",
                0, false)
        }
        if (input.contains("停战") && score(state, a.id, b.id) > -25) {
            return ActionOutcome(
                a.name + "与" + b.name + "本无战事，何须停战。", 0, false)
        }
        state.envoyDay = today
        return if (input.contains("纳贡")) {
            state.silver -= 20
            adjust(state, a.id, b.id, 5)
            factionStanding(state, a.name, 3)
            factionStanding(state, b.name, 3)
            ActionOutcome(
                "你备银 20 两促成" + a.name + "向" + b.name +
                    "纳贡修好，关系+5（现" + score(state, a.id, b.id) +
                    "，" + status(state, a.id, b.id) + "），两边都记你的人情。",
                240, true, -15
            )
        } else if (input.contains("通商")) {
            adjust(state, a.id, b.id, 5)
            state.townSecurity = (state.townSecurity + 1).coerceAtMost(100)
            // 1631:江湖声望解码仅钳>=0(SaveGame:822)近MAX旧+=1翻负,
            // 使者资格/眼界/建派阈值(>=10/20/30)全失效;Long饱和钳MAX,
            // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
            state.jianghuReputation =
                (state.jianghuReputation.toLong() + 1)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            ActionOutcome(
                "你牵线" + a.name + "与" + b.name + "开互市通商，关系+5（现" +
                    score(state, a.id, b.id) + "，" +
                    status(state, a.id, b.id) + "），商路渐通，治安微升。",
                240, true, -15
            )
        } else if (input.contains("结盟")) {
            state.diplomacyStatus[key(a.id, b.id)] = "同盟"
            adjust(state, a.id, b.id, 5)
            ActionOutcome(
                "你见证" + a.name + "与" + b.name + "缔结同盟，互为奥援。",
                240, true, -15
            )
        } else if (input.contains("停战")) {
            val delta = if (score(state, a.id, b.id) <= -60) 2 else 5
            adjust(state, a.id, b.id, delta)
            ActionOutcome(
                "你奔走停战，" + a.name + "与" + b.name + "暂罢干戈，关系+" +
                    delta + "（现" + score(state, a.id, b.id) + "，" +
                    status(state, a.id, b.id) + "）。积怨未消，和平脆弱。",
                240, true, -20
            )
        } else if (input.contains("站队")) {
            adjust(state, a.id, b.id, -5)
            factionStanding(state, a.name, 8)
            factionStanding(state, b.name, -8)
            ActionOutcome(
                "你公开站队" + a.name + "，" + a.name + "记下这份情，" +
                    b.name + "则视你为敌。两势力关系更趋紧张。",
                180, true, -15
            )
        } else {
            // 斡旋/调停/传话：影响有上限，积怨深者收效甚微。
            val before = score(state, a.id, b.id)
            val delta = if (before <= -60) 2 else 5
            adjust(state, a.id, b.id, delta)
            // 1635:江湖声望解码仅钳>=0近MAX旧+=2翻负,
            // 使者资格/眼界/建派阈值(>=10/20/30)全失效;Long饱和钳MAX,
            // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
            state.jianghuReputation =
                (state.jianghuReputation.toLong() + 2)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            ActionOutcome(
                "你奔走于" + a.name + "与" + b.name + "之间传话斡旋，" +
                    "关系缓和" + delta + "（现" + score(state, a.id, b.id) +
                    "，" + status(state, a.id, b.id) +
                    "）。个人影响有限，大势仍由利益与积怨决定。江湖声望+2。",
                240, true, -20
            )
        }
    }

    private fun factionStanding(state: GameState, name: String, delta: Int) {
        state.factionStanding[name] =
            ((state.factionStanding[name] ?: 0) + delta).coerceIn(-50, 50)
    }

    /**
     * 势力身份对个人关系传导：玩家所属势力与 NPC 立场敌对时
     * 互相戒备。返回文案并在入派/站队时由调用方结算关系。
     */
    /** NPC 所属势力 id：按职业归属，覆盖九势力而非旧版四类粗分。 */
    fun npcFactionId(person: PersonState): String? {
        val occ = person.occupation
        return when {
            occ.contains("血莲") -> "xuelian"
            occ.contains("妖") -> "yaizu"
            occ.contains("边军") || occ.contains("官差") ||
                occ.contains("衙役") || occ.contains("捕快") -> "court"
            occ.contains("北境") || occ.contains("牧民") -> "north"
            occ.contains("散修") -> "sanxiu"
            occ.contains("修士") || occ.contains("道长") -> "qingyun"
            occ.contains("僧") || occ.contains("和尚") -> "shaolin"
            occ.contains("道士") || occ.contains("道人") -> "wudang"
            occ.contains("丐") || occ.contains("乞") ||
                occ.contains("猎户") -> "gaibang"
            else -> null
        }
    }

    fun personalStanceText(state: GameState, person: PersonState): String {
        val npcId = npcFactionId(person)
        val npcFaction = npcId?.let { factionOf(it)?.name } ?: "乡里百姓"
        val playerFactionId = when {
            state.martialSectId.isNotBlank() -> state.martialSectId
            state.sectId.isNotBlank() -> state.sectId
            else -> ""
        }
        val playerFaction = Jianghu.sectOf(state)?.name
            ?: Sect.sectOf(state)?.name ?: "无门无派"
        val relation = if (npcId != null &&
            FACTIONS.any { it.id == playerFactionId } &&
            npcId != playerFactionId
        ) {
            "；两势力" + status(state, playerFactionId, npcId) +
                "(" + score(state, playerFactionId, npcId) + ")"
        } else ""
        val standing = state.factionStanding[npcFaction] ?: 0
        val standingText =
            if (standing != 0) "；该势力对你态度" + standing else ""
        return "势力立场：" + npcFaction + "；玩家所属：" +
            playerFaction + relation + standingText
    }

    /** 敌对传导结算：加入门派/宗门后敌对势力 NPC 怨恨上升。 */
    fun applyHostilityTransmission(state: GameState) {
        ensure(state)
        val playerFactionId = when {
            state.martialSectId.isNotBlank() -> state.martialSectId
            state.sectId.isNotBlank() -> state.sectId
            else -> return
        }
        if (FACTIONS.none { it.id == playerFactionId }) return
        Relationships.ensure(state)
        state.people.forEach { person ->
            val npcFactionId = npcFactionId(person)
                ?: return@forEach
            if (npcFactionId == playerFactionId) return@forEach
            val s = score(state, playerFactionId, npcFactionId)
            if (s <= -25) {
                Relationships.changePerson(
                    state, person, trustDelta = -3, resentmentDelta = 3
                )
            } else if (s >= 25) {
                Relationships.changePerson(state, person, closenessDelta = 2)
            }
        }
    }
}
