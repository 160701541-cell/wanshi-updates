package com.wanshi.game.ui

import kotlin.random.Random

/**
 * 《万世》P04 人物创建模板 + P15 战斗快照组装（batch6 分片5）。
 *
 * 纯 Kotlin 无 Compose/引擎依赖，本地 kotlinc 真跑（verify/）。
 * 数据真源与边界（查基线核实，不编造）：
 * - 出身 11 身份：宿主从 Origins.ALL 映射 TextOrigin 传入（含
 *   结构化 silver/literacy/herbalism/cultivation 时用真基线，
 *   未给回退 GameState 默认值并明示，绝不从文案猜数字）。
 * - 属性：引擎 GameState 无根骨/悟性/福缘字段（batch2
 *   WorldEngine.kt 核实），可分配项只用既有字段 health 气血 /
 *   stamina 体力 / literacy 识字 / herbalism 药学 /
 *   cultivation 修为 / martialPower 武道 / bodyPower 锻体；
 *   分配增量进确认指令，宿主钩子落字段（README 片段）。
 * - 天赋：StartPools 不在本切片文件内，抽选由宿主映射
 *   TextTalentOption 传入；未传 P04 明示未抽，不自编天赋池。
 * - 招式 66：CombatMoves 不在本切片文件内，招式表由宿主映射
 *   TextHostMove 传入；未传只显通用搏斗并明示，不自编招式名。
 * - 战斗指令搏斗/游斗/逃跑/投降均为 Combat.isCombatCommand
 *   已核实词汇；招式指令「招式:{name}」由宿主钩子翻译为招式名
 *   直送引擎（CombatMoves.parse 语义待宿主核实，见 README）。
 * - 性别：GameState 无性别字段，指令携带性别，落点待宿主新增
 *   存档字段（README 未接项明示），页面不假装已持久化。
 */
object TextCreateCombat {

    /** 默认可分配属性点（宿主 createAttributePoints=-1 时）。 */
    const val DEFAULT_ATTRIBUTE_POINTS = 12

    // ------------------------------------------------------------ P04 姓名池

    private val SURNAMES = listOf(
        "沈", "陆", "顾", "苏", "林", "江", "宋", "唐", "韩", "柳",
        "陈", "周", "吴", "郑", "王", "李", "张", "刘", "杨", "黄",
        "赵", "徐", "孙", "胡", "朱", "高", "罗", "梁", "谢", "何",
        "郭", "马", "冯", "于", "董", "萧", "程", "曹", "袁", "邓"
    )
    private val GIVEN_MALE = listOf(
        "知远", "长风", "子安", "怀瑾", "景行", "云舟", "明轩", "浩然",
        "文博", "天宇", "子墨", "清晏", "修远", "承泽", "临渊", "望舒",
        "既明", "思齐", "守拙", "归朴", "听松", "观澜", "砚秋", "鹤鸣"
    )
    private val GIVEN_FEMALE = listOf(
        "清漪", "若兰", "晚晴", "疏影", "听雪", "映月", "采薇", "扶摇",
        "云舒", "星遥", "月白", "青梧", "栖凤", "照水", "含章", "织锦",
        "栖迟", "望月", "归晚", "听澜", "映雪", "清欢", "素心", "明珠"
    )

    /**
     * 种子姓名池：同种子同池（可复现），男女名混排去重。
     * count 超过组合上限时返回全部可生成数，不重复凑数。
     */
    fun namePool(seed: Long, count: Int = 15): List<String> {
        if (count <= 0) return emptyList()
        val rnd = Random(seed)
        val out = LinkedHashSet<String>()
        var guard = 0
        while (out.size < count && guard < count * 60) {
            guard++
            val given = if (rnd.nextBoolean()) {
                GIVEN_MALE[rnd.nextInt(GIVEN_MALE.size)]
            } else {
                GIVEN_FEMALE[rnd.nextInt(GIVEN_FEMALE.size)]
            }
            out += SURNAMES[rnd.nextInt(SURNAMES.size)] + given
        }
        return out.toList()
    }

    /** 自填姓名校验：1..8 字，无指令分隔符/空白/控制字符。 */
    fun isValidName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || n.length > 8) return false
        return n.none { it == '|' || it == ':' || it == '=' || it == ',' ||
            it.isWhitespace() || it.isISOControl() }
    }

    // ------------------------------------------------------------ P04 属性

    /**
     * 某出身的属性定义：基线=出身结构化真值（识字/药学/修为）
     * 或 GameState 默认（气血90/体力85/武道0/锻体0，batch2
     * WorldEngine.kt 核实）；只能加点不能扣到基线下，
     * 上限=基线+总点数与绝对上限取小（气血/体力绝对上限100，
     * 与引擎 minOf(100,..) 回复口径一致）。
     */
    fun attributeDefsFor(origin: TextOrigin?, points: Int): List<TextAttributeDef> {
        val p = points.coerceAtLeast(0)
        fun def(key: String, label: String, base: Int, absCap: Int, detail: String) =
            TextAttributeDef(key, label, base, base, minOf(absCap, base + p), detail)
        return listOf(
            def("health", "气血", 90, 100, "GameState.health，受伤扣减、养伤恢复"),
            def("stamina", "体力", 85, 100, "GameState.stamina，行动与交手消耗"),
            def("literacy", "识字", origin?.literacy?.takeIf { it >= 0 } ?: 10,
                100, "GameState.literacy，科举考分与命中相关"),
            def("herbalism", "药学", origin?.herbalism?.takeIf { it >= 0 } ?: 0,
                100, "GameState.herbalism，采药制药"),
            def("cultivation", "修为", origin?.cultivation?.takeIf { it >= 0 } ?: 0,
                1000, "GameState.cultivation，境界与战斗加成"),
            def("martialPower", "武道", 0, 1000, "GameState.martialPower，江湖武道档位"),
            def("bodyPower", "锻体", 0, 1000, "GameState.bodyPower，筋骨皮膜")
        )
    }

    /** 基线口径注脚：结构化真值还是回退默认值，一眼可判。 */
    fun baselineNoteFor(origin: TextOrigin?): String {
        if (origin == null) return "未选出身：属性基线为引擎默认值。"
        val structured = origin.literacy >= 0 || origin.herbalism >= 0 ||
            origin.cultivation >= 0 || origin.silver >= 0
        return if (structured) {
            "基线为「" + origin.name + "」出身真值" +
                (if (origin.silver >= 0) "（银" + origin.silver + "两" +
                    (if (origin.itemsText.isNotBlank()) "、" + origin.itemsText else "") +
                    (if (origin.startLocation.isNotBlank()) "、起于" + origin.startLocation else "") + "）"
                else "") + "；气血/体力/武道/锻体为引擎默认基线。"
        } else {
            "宿主未给「" + origin.name + "」结构化基线，识字/药学/修为" +
                "暂按引擎默认值显示；开局结算仍以引擎 Origins 为准。"
        }
    }

    // ------------------------------------------------------------ P04 组装

    /**
     * 宿主契约 -> P04 创建模板。origins 为空返回 null（页面保留
     * 空状态兜底）；宿主已给 createInfo 时组装层不调用本函数。
     */
    fun buildCreateInfo(host: TextHostState): TextCreateInfo? {
        if (host.origins.isEmpty()) return null
        val seed = if (host.createSeed != 0L) host.createSeed else host.worldSeed
        val points = if (host.createAttributePoints >= 0) {
            host.createAttributePoints
        } else DEFAULT_ATTRIBUTE_POINTS
        val defaultOrigin = host.origins.firstOrNull {
            it.name == host.createDefaultOriginName
        } ?: host.origins.firstOrNull { it.command.isNotBlank() }
            ?: host.origins.first()
        val defs = attributeDefsFor(defaultOrigin, points)
        return TextCreateInfo(
            nameOptions = namePool(seed),
            genderOptions = listOf("男", "女"),
            ageOptions = listOf("12岁", "16岁", "20岁", "28岁", "40岁"),
            talentOptions = host.createTalents.map { talentLabel(it) },
            attributeLines = defs.map {
                TextLedgerLine(it.label, it.base.toString(), "", it.detail)
            },
            confirmTemplate = "出身:{origin}|姓名:{name}|性别:{gender}" +
                "|年龄:{age}|天赋:{talent}|属性:{attrs}",
            rerollNote = if (host.createTalents.isEmpty()) {
                "天赋尚未抽选：宿主抽选（正负搭配）后在此呈现，未抽不影响开局。"
            } else if (host.createTalentPickLimit > 0) {
                "从抽选天赋中至多选 " + host.createTalentPickLimit + " 项带入本世。"
            } else {
                "本世天赋为宿主抽选结果（正负搭配），全取带入，不可增减。"
            },
            originOptions = host.origins,
            defaultOriginName = defaultOrigin.name,
            talents = host.createTalents,
            talentPickLimit = host.createTalentPickLimit.coerceAtLeast(0),
            attributeDefs = defs,
            attributePoints = points,
            customNameAllowed = true,
            baselineNote = baselineNoteFor(defaultOrigin)
        )
    }

    fun talentLabel(t: TextTalentOption): String =
        (if (t.positive) "【正】" else "【负】") + t.name +
            listOf(t.rarityText, t.description).filter { it.isNotBlank() }
                .joinToString("，", prefix = "（", postfix = "）")
                .takeIf { t.rarityText.isNotBlank() || t.description.isNotBlank() }
                .orEmpty()

    // ---------------------------------------------------- P04 选择/校验/指令

    /** P04 一次选择：attributes 为最终值（基线+分配），非增量。 */
    data class CreateSelection(
        val originName: String,
        val name: String,
        val gender: String = "",
        val age: Int = 16,
        val talentIds: List<String> = emptyList(),
        val attributes: Map<String, Int> = emptyMap()
    )

    /** 校验选择，返回中文错误列表；空=可确认开局。 */
    fun validateCreate(info: TextCreateInfo, sel: CreateSelection): List<String> {
        val errors = mutableListOf<String>()
        val origin = info.originOptions.firstOrNull { it.name == sel.originName }
        if (origin == null) {
            errors += "出身「" + sel.originName + "」不在身份池"
        } else if (origin.command.isBlank()) {
            errors += "出身「" + origin.name + "」指令待宿主接线"
        }
        if (!isValidName(sel.name)) {
            errors += "姓名须为1至8字且不含分隔符"
        }
        if (info.genderOptions.isNotEmpty() && sel.gender !in info.genderOptions) {
            errors += "性别未选"
        }
        if (sel.age !in 6..80) errors += "年龄须在6至80岁之间"
        val knownTalents = info.talents.map { it.id }.toSet()
        if (sel.talentIds.any { it !in knownTalents }) {
            errors += "天赋含未抽选项"
        }
        if (info.talentPickLimit > 0) {
            if (sel.talentIds.size > info.talentPickLimit) {
                errors += "天赋至多选" + info.talentPickLimit + "项"
            }
        } else if (info.talents.isNotEmpty() &&
            sel.talentIds.toSet() != knownTalents
        ) {
            errors += "本世天赋为抽选全取，不可增减"
        }
        val defs = attributeDefsFor(origin, info.attributePoints)
        val defByKey = defs.associateBy { it.key }
        var spent = 0
        for ((key, value) in sel.attributes) {
            val def = defByKey[key]
            if (def == null) {
                errors += "属性「" + key + "」不是引擎字段"
                continue
            }
            if (value < def.min) errors += def.label + "不能低于出身基线" + def.min
            if (value > def.max) errors += def.label + "不能超过" + def.max
            spent += (value - def.base).coerceAtLeast(0)
        }
        if (spent > info.attributePoints) {
            errors += "属性点超支：已分配" + spent + "点，上限" +
                info.attributePoints + "点"
        }
        return errors
    }

    /** 已分配点数（最终值-基线之和，负增量不计）。 */
    fun spentPoints(info: TextCreateInfo, sel: CreateSelection): Int {
        val origin = info.originOptions.firstOrNull { it.name == sel.originName }
        val defByKey = attributeDefsFor(origin, info.attributePoints)
            .associateBy { it.key }
        return sel.attributes.entries.sumOf { (key, value) ->
            val def = defByKey[key] ?: return@sumOf 0
            (value - def.base).coerceAtLeast(0)
        }
    }

    /**
     * 确认开局指令（扩展格式，与既有「出身:{origin}」兼容：
     * 首段即旧指令，宿主钩子解析其余段；旧宿主未接钩子时会因
     * 出身名带后缀判未开放——必须先接 README 钩子再启用本页）。
     * 属性段只写增量「key+增量」，宿主在 Origins.applyTo 后叠加。
     */
    fun buildConfirmCommand(info: TextCreateInfo, sel: CreateSelection): String {
        val origin = info.originOptions.firstOrNull { it.name == sel.originName }
        val defByKey = attributeDefsFor(origin, info.attributePoints)
            .associateBy { it.key }
        val attrs = sel.attributes.entries
            .mapNotNull { (key, value) ->
                val def = defByKey[key] ?: return@mapNotNull null
                val delta = value - def.base
                if (delta > 0) key to delta else null
            }
            .sortedBy { it.first }
            .joinToString(",") { it.first + "+" + it.second }
        return buildString {
            append("出身:").append(sel.originName)
            append("|姓名:").append(sel.name.trim())
            if (sel.gender.isNotBlank()) append("|性别:").append(sel.gender)
            append("|年龄:").append(sel.age)
            if (sel.talentIds.isNotEmpty()) {
                append("|天赋:").append(sel.talentIds.joinToString(","))
            }
            if (attrs.isNotEmpty()) append("|属性:").append(attrs)
        }
    }

    /** 确认指令解析结果；attributeDeltas 为增量（key->+值）。 */
    data class ParsedCreateCommand(
        val originName: String,
        val name: String = "",
        val gender: String = "",
        val age: Int = -1,
        val talentIds: List<String> = emptyList(),
        val attributeDeltas: Map<String, Int> = emptyMap(),
        val legacy: Boolean = false
    )

    /**
     * 解析确认指令：旧格式「出身:{origin}」与扩展格式都认；
     * 格式坏（无出身段/出身空/年龄或属性非数字/未知段）返回
     * null，宿主明示未开局，不半截结算。
     */
    fun parseConfirmCommand(raw: String): ParsedCreateCommand? {
        val text = raw.trim()
        if (!text.startsWith("出身:")) return null
        val segments = text.split("|")
        val origin = segments.first().removePrefix("出身:").trim()
        if (origin.isEmpty()) return null
        if (segments.size == 1) {
            return ParsedCreateCommand(originName = origin, legacy = true)
        }
        var name = ""
        var gender = ""
        var age = -1
        var talentIds = emptyList<String>()
        val deltas = mutableMapOf<String, Int>()
        for (seg in segments.drop(1)) {
            when {
                seg.startsWith("姓名:") -> name = seg.removePrefix("姓名:").trim()
                seg.startsWith("性别:") -> gender = seg.removePrefix("性别:").trim()
                seg.startsWith("年龄:") -> {
                    age = seg.removePrefix("年龄:").trim().toIntOrNull()
                        ?: return null
                }
                seg.startsWith("天赋:") -> talentIds =
                    seg.removePrefix("天赋:").split(",")
                        .map { it.trim() }.filter { it.isNotEmpty() }
                seg.startsWith("属性:") -> {
                    val body = seg.removePrefix("属性:").trim()
                    if (body.isNotEmpty()) {
                        for (part in body.split(",")) {
                            val kv = part.split("+")
                            if (kv.size != 2) return null
                            val delta = kv[1].trim().toIntOrNull() ?: return null
                            if (delta < 0) return null
                            deltas[kv[0].trim()] = delta
                        }
                    }
                }
                else -> return null
            }
        }
        return ParsedCreateCommand(origin, name, gender, age, talentIds, deltas)
    }

    // ------------------------------------------------------------ P15 快照

    /**
     * 四战术真选项。数值注脚源自 Combat.kt 常量（游斗命中-6/
     * 闪避+8，搏斗为基准结算）；逃跑/投降代价源自 resolveFlee/
     * resolveSurrender 结算口径。改引擎常量须同步此处文案。
     */
    fun tacticOptions(snapshot: TextHostCombat? = null): List<TextOption> =
        listOf(
            TextOption(
                "搏斗", "以当前所学与武器搏斗（引擎回合结算）", "搏斗",
                enabled = snapshot?.canFight != false,
                disabledReason = snapshot?.fightDisabledReason.orEmpty()
            ),
            TextOption(
                "游斗", "周旋拉扯：命中-6、闪避+8，寻破绽", "游斗",
                enabled = snapshot?.canSkirmish != false,
                disabledReason = snapshot?.skirmishDisabledReason.orEmpty()
            ),
            TextOption(
                "逃跑", "脱身为上，付体力与面子（速度定成败）", "逃跑",
                enabled = snapshot?.canFlee != false,
                consequence = "付代价",
                disabledReason = snapshot?.fleeDisabledReason.orEmpty()
            ),
            TextOption(
                "投降", "认输保命：护卫搜银押送，野兽撕咬后离去", "投降",
                enabled = snapshot?.canSurrender != false,
                consequence = "付代价",
                disabledReason = snapshot?.surrenderDisabledReason.orEmpty()
            )
        )

    /** 招式指令 -> 招式名（宿主钩子翻译后直送引擎）；非招式指令 null。 */
    fun combatMoveNameOf(command: String): String? =
        command.trim().takeIf { it.startsWith("招式:") }
            ?.removePrefix("招式:")?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * 宿主战斗快照 -> P15 页面数据。气血未给（-1）不画假条；
     * 敌方境界未探知明示不可见；招式未传 moves 为空，页面显
     * 通用搏斗+明示注脚；日志空时以 lastResultText 兜底，
     * 两者皆空页面显对峙文案（不编回合）。
     */
    fun buildCombatInfo(
        snapshot: TextHostCombat,
        fallbackSelfRealmText: String = ""
    ): TextCombatInfo {
        val enemyRealm = snapshot.enemyRealmKnownText.ifBlank {
            "境界不可见（未探查）"
        }
        val selfRealm = snapshot.selfRealmText.ifBlank { fallbackSelfRealmText }
        val enemyState = snapshot.enemyStateText.ifBlank {
            listOf(
                hpText("气血", snapshot.enemyHp, snapshot.enemyMaxHp),
                enemyRealm
            ).filter { it.isNotBlank() }.joinToString(" · ")
        }
        val selfState = listOf(
            hpText("气血", snapshot.selfHp, snapshot.selfMaxHp),
            if (snapshot.selfStamina >= 0) "体力 " + snapshot.selfStamina else "",
            selfRealm,
            snapshot.selfInjuryText
        ).filter { it.isNotBlank() }.joinToString(" · ")
        val learned = snapshot.moves.count { it.learned }
        return TextCombatInfo(
            enemyName = snapshot.enemyName,
            enemyStateText = enemyState,
            selfStateText = selfState,
            moves = snapshot.moves.map { move ->
                TextOption(
                    label = move.name,
                    detail = move.detail,
                    command = if (move.learned) "招式:" + move.name else "",
                    enabled = move.learned,
                    consequence = if (move.staminaCost >= 0) {
                        "耗体力" + move.staminaCost
                    } else "",
                    disabledReason = if (move.learned) "" else {
                        move.disabledReason.ifBlank { "尚未学会" }
                    }
                )
            },
            items = snapshot.items,
            log = snapshot.log.ifEmpty {
                listOf(snapshot.lastResultText).filter { it.isNotBlank() }
            },
            enemyHp = snapshot.enemyHp,
            enemyMaxHp = snapshot.enemyMaxHp,
            selfHp = snapshot.selfHp,
            selfMaxHp = snapshot.selfMaxHp,
            enemyRealmKnownText = enemyRealm,
            selfRealmText = selfRealm,
            roundText = if (snapshot.round > 0) {
                "第" + snapshot.round + "回合"
            } else "",
            tacticOptions = tacticOptions(snapshot),
            movesNoteText = when {
                snapshot.moves.isEmpty() ->
                    "招式表待宿主填入（CombatMoves 66招），暂以通用搏斗结算"
                snapshot.movesTotal > 0 ->
                    "已学 " + learned + " / " + snapshot.movesTotal + " 招"
                else -> "已学 " + learned + " 招"
            }
        )
    }

    private fun hpText(label: String, hp: Int, maxHp: Int): String = when {
        hp < 0 -> ""
        maxHp > 0 -> label + " " + hp + "/" + maxHp
        else -> label + " " + hp
    }
}
