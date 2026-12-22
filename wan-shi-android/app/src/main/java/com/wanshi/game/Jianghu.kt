package com.wanshi.game

/**
 * P4.14 世俗江湖：武林门派、宗教与极端事件隐患。
 *
 * 门派为金庸式武林门派（少林、武当、丐帮、华山），与修仙
 * 宗门（青云宗/散修联盟）区分：门派收凡俗武者，凭武道档位
 * 入门，门派任务攒声望。宗教含佛门、道门、民间信仰与邪教
 * 血莲教（虚构）；势力态度走 P3.6 factionStanding，区域与
 * 官府衔接 P4.9/P4.10。NPC 人设框架包含门派/宗教身份。
 *
 * 极端事件（饥荒、邪教血祭、密林之灾）关键机制：不是随机
 * 突然发生，而是隐患值积攒到阈值才爆发。积攒有可观察征兆
 * （粮价、流民、传教、林中异象、官府门派态度），玩家可
 * 预警、疏散、举报、备粮降低隐患或减轻损失；隐患蓄谋过
 * 不可阻止点后，个人之力无法阻止爆发，只能减轻损失、逃生、
 * 事后收拾。爆发改变治安、物价、势力格局并入纪事，频率
 * 极低且有长冷却。表现克制，不渲染血腥细节。
 */
object Jianghu {
    data class SectDef(
        val id: String, val name: String, val kind: String,
        val minMartialIndex: Int, val note: String
    )

    /** 武林门派与宗教势力（与修仙宗门区分）。 */
    val SECTS = listOf(
        SectDef("shaolin", "少林寺", "佛门武林门派", 1, "佛门正宗，棍法与内功并重"),
        SectDef("wudang", "武当派", "道门武林门派", 1, "道门清修，以柔克刚"),
        SectDef("gaibang", "丐帮", "武林门派", 0, "弟子遍天下，消息灵通"),
        SectDef("huashan", "华山派", "武林门派", 2, "剑法凌厉，门规森严"),
        SectDef("tudi", "土地庙会", "民间信仰", 0, "乡里祭祀，守望相助"),
        SectDef("xuelian", "血莲教", "邪教", 0, "以血祭蛊惑人心，官府严打")
    )

    fun sectOf(state: GameState): SectDef? =
        SECTS.firstOrNull { it.id == state.martialSectId }

    fun identityText(state: GameState): String =
        sectOf(state)?.let {
            it.name + "弟子（" + it.kind + "，江湖声望" +
                state.jianghuReputation + "）"
        } ?: "无武林门派"

    /** NPC 的门派/宗教身份（人设框架，确定性按职业推导）。 */
    fun npcIdentity(person: PersonState): String = when {
        person.occupation.contains("猎户") -> "与丐帮消息往来"
        person.occupation.contains("医者") -> "常去土地庙会义诊"
        person.occupation.contains("读书") -> "敬佛道、不信邪教"
        person.occupation.contains("边军") -> "军中习武，与华山派有旧"
        person.occupation.contains("修士") -> "修仙者，不涉世俗门派"
        else -> "寻常百姓，逢年节拜土地庙"
    }

    fun isJianghuCommand(input: String): Boolean =
        input.contains("门派") || input.contains("江湖") ||
            SECTS.any { input.contains(it.name) } ||
            input.contains("举报") || input.contains("疏散") ||
            input.contains("备粮") || input.contains("预警") ||
            input.contains("隐患") || input.contains("血莲教") ||
            input.contains("参军") || input.contains("避祸") ||
            input.contains("囤粮")

    fun command(state: GameState, input: String): ActionOutcome {
        val sect = SECTS.firstOrNull { input.contains(it.name) }
        return when {
            input.contains("隐患") || input.contains("征兆") ->
                ActionOutcome(omenText(state), 30, true, -3)
            input.contains("举报") -> reportCult(state)
            input.contains("疏散") -> evacuate(state)
            input.contains("备粮") -> stockGrain(state)
            input.contains("预警") -> warn(state)
            input.contains("参军") -> enlist(state)
            input.contains("避祸") -> flee(state)
            input.contains("囤粮") -> hoard(state)
            sect != null && (input.contains("加入") || input.contains("拜入")) ->
                joinSect(state, sect)
            input.contains("门派任务") -> sectTask(state)
            else -> ActionOutcome(
                identityText(state) + "\n武林门派：" + SECTS.joinToString("、") {
                    it.name + "(" + it.kind + ")"
                } + "\n用法：「加入丐帮」「门派任务」「查看隐患」「举报血莲教」" +
                    "「疏散乡民」「备粮」「预警官府」。",
                0, true
            )
        }
    }

    private fun joinSect(state: GameState, sect: SectDef): ActionOutcome {
        if (sect.id == "xuelian") {
            return ActionOutcome(
                "血莲教以血祭蛊惑人心，是官府严打的邪教。你若加入，" +
                    "便是与官府和武林正道为敌——此路不通。",
                0, false
            )
        }
        if (state.martialSectId.isNotBlank()) {
            return ActionOutcome(
                "你已是" + (sectOf(state)?.name ?: "") + "弟子，江湖规矩不可另投他派。",
                0, false
            )
        }
        if (Martial.martialIndex(state) < sect.minMartialIndex) {
            return ActionOutcome(
                sect.name + "收徒需武道" +
                    Martial.MARTIAL_REALMS[sect.minMartialIndex].label +
                    "以上，你如今是" + Martial.martialRealm(state).label +
                    "。先习武。",
                0, false
            )
        }
        state.martialSectId = sect.id
        Diplomacy.applyHostilityTransmission(state)
        faction(state, sect.name, 10)
        if (sect.id == "shaolin" || sect.id == "wudang") {
            faction(state, "血莲教", -10)
        }
        state.journal.add(0, "拜入" + sect.name + "（" + sect.kind + "）。")
        trimJournal(state)
        return ActionOutcome(
            "你拜入" + sect.name + "。" + sect.note +
                "。可「门派任务」攒江湖声望。",
            120, true, -10
        )
    }

    private fun sectTask(state: GameState): ActionOutcome {
        val sect = sectOf(state)
            ?: return ActionOutcome("你无武林门派，先加入一派再领任务。", 0, false)
        val today = Relationships.absoluteDay(state)
        if (state.martialSectTaskDay == today) {
            return ActionOutcome("今日门派任务已做完，明日再来。", 0, false)
        }
        state.martialSectTaskDay = today
        // 1639:江湖声望解码仅钳>=0近MAX旧+=5翻负,
        // 使者资格/眼界/建派阈值(>=10/20/30)全失效;Long饱和钳MAX,
        // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
        state.jianghuReputation =
            (state.jianghuReputation.toLong() + 5)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        state.martialPower += 3
        // 门派巡查压制邪教隐患：正道门派任务的江湖作用。
        state.hazardCult = (state.hazardCult - 2).coerceAtLeast(0)
        return ActionOutcome(
            "你为" + sect.name + "巡查乡里、护送商旅：江湖声望+5，内力+3，" +
                "邪教活动稍受压制。",
            180, true, -18
        )
    }

    // ---- 极端事件隐患 ----

    const val HAZARD_THRESHOLD = 100
    const val UNSTOPPABLE_POINT = 80
    const val DISASTER_COOLDOWN_DAYS = 720L

    val HAZARD_KINDS = listOf(
        "famine", "cult", "forest", "war", "sectWar", "coup"
    )

    fun hazardOf(state: GameState, kind: String): Int = when (kind) {
        "famine" -> state.hazardFamine
        "cult" -> state.hazardCult
        "forest" -> state.hazardForest
        "war" -> state.hazardWar
        "sectWar" -> state.hazardSectWar
        else -> state.hazardCoup
    }

    fun isUnstoppable(state: GameState, kind: String): Boolean =
        hazardOf(state, kind) >= UNSTOPPABLE_POINT

    /** 征兆文案：隐患过半即可观察，未过半只见寻常。 */
    fun omenText(state: GameState): String {
        val lines = mutableListOf<String>()
        if (state.hazardFamine >= 50) {
            lines.add("粮价飞涨，集市上流民渐多，老农摇头叹气——饥荒隐患" +
                state.hazardFamine + "/100。")
        }
        if (state.hazardCult >= 50) {
            lines.add("血莲教传教日盛，夜里有人聚会低语，官府贴出严打告示——" +
                "邪教隐患" + state.hazardCult + "/100。")
        }
        if (state.hazardForest >= 50) {
            lines.add("密林深处异象频生，猎户说兽群躁动、雾气不散——" +
                "密林隐患" + state.hazardForest + "/100。")
        }
        if (state.hazardWar >= 50) {
            lines.add("边境摩擦不断，官府征兵征粮，粮价与军械价格齐涨——" +
                "战争隐患" + state.hazardWar + "/100。")
        }
        if (state.hazardSectWar >= 50) {
            lines.add("青云宗与散修联盟积怨日深，灵脉秘境之争一触即发——" +
                "宗门大战隐患" + state.hazardSectWar + "/100。")
        }
        if (state.hazardCoup >= 50) {
            lines.add("朝堂派系倾轧，储位之争暗流涌动，京中戒严——" +
                "政变隐患" + state.hazardCoup + "/100。")
        }
        if (lines.isEmpty()) {
            return "乡里平静，未见大灾征兆。粮价、流民、传教、林中异象皆在寻常范围。"
        }
        val unstoppable = HAZARD_KINDS
            .any { isUnstoppable(state, it) }
        return lines.joinToString("\n") + if (unstoppable) {
            "\n隐患已蓄谋至深，以个人之力怕是难以阻止，只能备粮、疏散、减轻损失。"
        } else {
            "\n尚可干预：备粮、举报、预警官府、疏散乡民皆可降低隐患。"
        }
    }

    private fun reportCult(state: GameState): ActionOutcome {
        if (state.hazardCult < 30) {
            return ActionOutcome("血莲教活动尚不明显，官府无从查起。先留意征兆。", 0, false)
        }
        if (isUnstoppable(state, "cult")) {
            state.hazardCult = (state.hazardCult - 5).coerceAtLeast(0)
            faction(state, "官府", 3)
            return ActionOutcome(
                "你向官府举报血莲教据点。官府出兵清剿外围，但其蓄谋已深，" +
                    "核心未动——隐患只降少许，怕是难以阻止，只能疏散乡民减轻损失。",
                120, true, -10
            )
        }
        state.hazardCult = (state.hazardCult - 25).coerceAtLeast(0)
        faction(state, "官府", 5)
        faction(state, "血莲教", -10)
        // 1643:江湖声望解码仅钳>=0近MAX旧+=3翻负,
        // 使者资格/眼界/建派阈值(>=10/20/30)全失效;Long饱和钳MAX,
        // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
        state.jianghuReputation =
            (state.jianghuReputation.toLong() + 3)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return ActionOutcome(
            "你向官府举报血莲教传教据点，官府连夜查封，教众四散。" +
                "邪教隐患大降，江湖声望+3。",
            120, true, -10
        )
    }

    private fun evacuate(state: GameState): ActionOutcome {
        val worst = HAZARD_KINDS
            .maxByOrNull { hazardOf(state, it) } ?: "famine"
        if (hazardOf(state, worst) < 50) {
            return ActionOutcome("未见大灾征兆，疏散乡民只会徒增恐慌。", 0, false)
        }
        state.disasterMitigation = (state.disasterMitigation + 30).coerceAtMost(80)
        // 1647:江湖声望解码仅钳>=0近MAX旧+=4翻负,
        // 使者资格/眼界/建派阈值(>=10/20/30)全失效;Long饱和钳MAX,
        // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
        state.jianghuReputation =
            (state.jianghuReputation.toLong() + 4)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return ActionOutcome(
            "你劝说乡民暂避亲友、转移老弱与存粮。真到爆发时，损失当可减轻。" +
                "江湖声望+4。",
            180, true, -15
        )
    }

    private fun stockGrain(state: GameState): ActionOutcome {
        val rice = state.inventory["白米"] ?: 0
        val coarse = state.inventory["糙米"] ?: 0
        if (rice + coarse < 5) {
            return ActionOutcome("备粮需行囊中有米粮至少 5 份，先去集市采买。", 0, false)
        }
        if (isUnstoppable(state, "famine")) {
            state.disasterMitigation = (state.disasterMitigation + 20).coerceAtMost(80)
            return ActionOutcome(
                "饥荒蓄势已深，备粮阻止不了大势，但你囤下的米粮能护住自家与近邻。",
                60, true, -8
            )
        }
        state.hazardFamine = (state.hazardFamine - 15).coerceAtLeast(0)
        state.disasterMitigation = (state.disasterMitigation + 10).coerceAtMost(80)
        return ActionOutcome(
            "你与乡里共备米粮、开仓平价，粮价稍稳，饥荒隐患下降。",
            60, true, -8
        )
    }

    private fun warn(state: GameState): ActionOutcome {
        val worst = HAZARD_KINDS
            .maxByOrNull { hazardOf(state, it) } ?: "famine"
        if (hazardOf(state, worst) < 50) {
            return ActionOutcome("征兆未明，预警官府只会被当作杞人忧天。", 0, false)
        }
        faction(state, "官府", 2)
        return when (worst) {
            "famine" -> {
                if (!isUnstoppable(state, "famine")) {
                    state.hazardFamine = (state.hazardFamine - 10).coerceAtLeast(0)
                }
                ActionOutcome("你预警官府粮荒将至，官府开仓放粮、设粥棚，隐患稍降。", 120, true, -10)
            }
            "cult" -> reportCult(state)
            "war", "sectWar", "coup" -> ActionOutcome(
                "大势蓄谋已久，预警也只能让官府/宗门早做准备，个人无法阻止。" +
                    "备粮、疏散、避祸为上。",
                120, true, -10
            )
            else -> {
                if (!isUnstoppable(state, "forest")) {
                    state.hazardForest = (state.hazardForest - 10).coerceAtLeast(0)
                }
                ActionOutcome("你预警官府与猎户密林异象，封山巡查，隐患稍降。", 120, true, -10)
            }
        }
    }

    /**
     * 每日隐患积攒（确定性、极低频）：治安低、粮价高、冬季、
     * 邪教势力强、林地过度采集都会推高对应隐患；寻常日子
     * 隐患缓慢消退。冷却期内不积攒。返回纪事条目。
     */
    fun settleDay(state: GameState): List<String> {
        val today = Relationships.absoluteDay(state)
        if (state.lastDisasterDay >= 0 &&
            today - state.lastDisasterDay < DISASTER_COOLDOWN_DAYS) {
            return emptyList()
        }
        // 已达阈值先爆发，不被当日消退拉回阈值下（隐患积满必爆）。
        if (HAZARD_KINDS.any { hazardOf(state, it) >= HAZARD_THRESHOLD }) {
            return checkOutbreak(state, today)
        }
        val seed = state.year * 372 + state.month * 31 + state.day
        // 饥荒：冬季与粮价高时积攒，其余消退。
        val ricePrice = state.marketPrices["白米"] ?: 5
        state.hazardFamine = when {
            state.month in 11..12 || state.month == 1 ->
                state.hazardFamine + if (seed % 9 == 0) 2 else 0
            ricePrice >= 9 -> state.hazardFamine + if (seed % 7 == 0) 2 else 0
            else -> state.hazardFamine - 1
        }.coerceIn(0, HAZARD_THRESHOLD)
        // 邪教：治安低时传教扩张，正道门派声望压制。
        val cultStanding = state.factionStanding["血莲教"] ?: 0
        state.hazardCult = when {
            state.townSecurity < 35 ->
                state.hazardCult + if (seed % 8 == 0) 2 else 0
            cultStanding > 10 -> state.hazardCult + if (seed % 11 == 0) 1 else 0
            else -> state.hazardCult - 1
        }.coerceIn(0, HAZARD_THRESHOLD)
        // 密林：林地产能枯竭时异象积攒。
        val forestStock = state.siteStock.entries
            .filter { it.key.contains("山林") }.minOfOrNull { it.value }
        state.hazardForest = when {
            forestStock != null && forestStock <= 2 ->
                state.hazardForest + if (seed % 10 == 0) 2 else 0
            else -> state.hazardForest - 1
        }.coerceIn(0, HAZARD_THRESHOLD)
        // 国家大战：治安低、北境边塞势力紧张时边境摩擦积攒。
        val borderStanding = state.factionStanding["边军都护府"] ?: 0
        state.hazardWar = when {
            state.townSecurity < 30 || borderStanding < -15 ->
                state.hazardWar + if (seed % 13 == 0) 2 else 0
            else -> state.hazardWar - 1
        }.coerceIn(0, HAZARD_THRESHOLD)
        // 宗门大战：青云宗/散修联盟任一势力态度极端时积怨积攒。
        val qingyun = state.factionStanding["青云宗"] ?: 0
        val sanxiu = state.factionStanding["散修联盟"] ?: 0
        state.hazardSectWar = when {
            qingyun <= -20 || sanxiu <= -20 ->
                state.hazardSectWar + if (seed % 12 == 0) 2 else 0
            else -> state.hazardSectWar - 1
        }.coerceIn(0, HAZARD_THRESHOLD)
        // 政变：官府势力态度低落、税负沉重时朝堂暗流积攒。
        val gov = state.factionStanding["官府"] ?: 0
        state.hazardCoup = when {
            gov < -15 || state.taxDebt > 100 ->
                state.hazardCoup + if (seed % 14 == 0) 2 else 0
            else -> state.hazardCoup - 1
        }.coerceIn(0, HAZARD_THRESHOLD)
        return checkOutbreak(state, today)
    }

    /** 阈值爆发：改变治安/物价/势力，入纪事，长冷却，克制表现。 */
    fun checkOutbreak(state: GameState, today: Long): List<String> {
        val kind = HAZARD_KINDS
            .firstOrNull { hazardOf(state, it) >= HAZARD_THRESHOLD }
            ?: return emptyList()
        val mitigation = state.disasterMitigation.coerceIn(0, 80)
        val lossScale = 100 - mitigation
        state.lastDisasterDay = today
        state.disasterMitigation = 0
        state.hazardFamine = 0; state.hazardCult = 0; state.hazardForest = 0
        state.hazardWar = 0; state.hazardSectWar = 0; state.hazardCoup = 0
        val entry = when (kind) {
            "famine" -> {
                state.townSecurity = (state.townSecurity - 15 * lossScale / 100)
                    .coerceAtLeast(0)
                state.marketPrices["白米"] =
                    ((state.marketPrices["白米"] ?: 5) * 2).coerceAtMost(20)
                state.silver = (state.silver - state.silver / 10 * lossScale / 100)
                    .coerceAtLeast(0)
                "大灾·饥荒：连年歉收终成饥荒，粮价飞涨，流民四起。" +
                    if (mitigation > 0) "因你早有备粮疏散，乡里损失大为减轻。" else
                    "乡里损失惨重，官府开仓赈济，治安大坏。"
            }
            "cult" -> {
                state.townSecurity = (state.townSecurity - 20 * lossScale / 100)
                    .coerceAtLeast(0)
                faction(state, "血莲教", -30)
                faction(state, "官府", 10)
                if (mitigation < 50) {
                    state.health = (state.health - 15).coerceAtLeast(0)
                }
                "大灾·血莲教之乱：邪教蓄谋已久，终在夜里举事，官府与武林正道联手镇压。" +
                    if (mitigation > 0) "因你早有疏散，乡民伤亡大为减轻。" else
                    "乡里人心惶惶，治安大坏，血莲教元气大伤。"
            }
            "war" -> {
                state.townSecurity = (state.townSecurity - 25 * lossScale / 100)
                    .coerceAtLeast(0)
                state.marketPrices["白米"] =
                    ((state.marketPrices["白米"] ?: 5) * 2).coerceAtMost(20)
                state.taxDebt += 30 * lossScale / 100
                state.warUntilDay = today + 180
                faction(state, "官府", -5)
                "大事件·国家大战：边境摩擦终成大战，朝廷征兵征粮，赋税加重，" +
                    "北境道路封锁。可「参军」报国、「避祸」远走，或囤粮待价而沽" +
                    "（发国难财必有因果）。" +
                    if (mitigation > 0) "因你早有备粮疏散，乡里损失减轻。" else ""
            }
            "sectWar" -> {
                state.townSecurity = (state.townSecurity - 15 * lossScale / 100)
                    .coerceAtLeast(0)
                faction(state, "青云宗", -15)
                faction(state, "散修联盟", -15)
                if (state.sectId.isNotBlank() && mitigation < 50) {
                    state.health = (state.health - 10).coerceAtLeast(0)
                }
                "大事件·宗门大战：青云宗与散修联盟为灵脉秘境大打出手，" +
                    "修仙坊市一度关闭，两宗元气大伤，势力格局重洗。" +
                    if (mitigation > 0) "你早有避让，未被卷入。" else ""
            }
            "coup" -> {
                state.townSecurity = (state.townSecurity - 20 * lossScale / 100)
                    .coerceAtLeast(0)
                faction(state, "官府", -20)
                state.taxDebt += 20 * lossScale / 100
                "大事件·政变：朝堂派系终至摊牌，京中一夜易主，地方官吏大换血，" +
                    "赋税与治安一时大乱，NPC 或站队或逃亡。" +
                    if (mitigation > 0) "你早有避祸，未受牵连。" else ""
            }
            else -> {
                state.townSecurity = (state.townSecurity - 10 * lossScale / 100)
                    .coerceAtLeast(0)
                faction(state, "官府", 5)
                "大灾·密林之灾：林中兽群躁动冲出，雾气蔽日，猎户封山月余。" +
                    if (mitigation > 0) "因你早有预警疏散，损失大为减轻。" else
                    "田地受损，乡里谈林色变。"
            }
        }
        return listOf(entry)
    }

    private fun enlist(state: GameState): ActionOutcome {
        val today = Relationships.absoluteDay(state)
        if (today > state.warUntilDay) {
            return ActionOutcome("如今并无大战，官府未在征兵。", 0, false)
        }
        // 1651:江湖声望解码仅钳>=0近MAX旧+=10翻负,
        // 使者资格/眼界/建派阈值(>=10/20/30)全失效;Long饱和钳MAX,
        // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
        state.jianghuReputation =
            (state.jianghuReputation.toLong() + 10)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        // 1659:内力解码仅钳>=0近MAX旧+=20翻负,
        // 武道层数/突破门槛/powerOf全失效;Long饱和钳MAX,
        // 负值不钳0下限(负值仅内存脏态),正常值逐点不变。
        state.martialPower =
            (state.martialPower.toLong() + 20)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        faction(state, "官府", 10)
        state.health = (state.health - 10).coerceAtLeast(0)
        state.journal.add(0, "大战期间参军报国。")
        trimJournal(state)
        return ActionOutcome(
            "你投军报国，历经战阵：江湖声望+10，内力+20，官府态度转好，" +
                "但也受了些伤。战争非个人可止，能做的唯有尽人事。",
            720, true, -40
        )
    }

    private fun flee(state: GameState): ActionOutcome {
        val today = Relationships.absoluteDay(state)
        if (today > state.warUntilDay && hazardOf(state, "war") < 50 &&
            hazardOf(state, "coup") < 50) {
            return ActionOutcome("天下尚安，不必避祸远走。", 0, false)
        }
        state.disasterMitigation = (state.disasterMitigation + 30).coerceAtMost(80)
        return ActionOutcome(
            "你收拾行囊暂避乡野，避开兵祸与政争漩涡。留得青山在。",
            360, true, -25
        )
    }

    private fun hoard(state: GameState): ActionOutcome {
        val rice = state.inventory["白米"] ?: 0
        if (rice < 10) {
            return ActionOutcome("囤粮待价需白米至少 10 份。", 0, false)
        }
        val gain = rice * 3
        state.inventory["白米"] = 0
        state.silver += gain
        faction(state, "官府", -10)
        Relationships.ensure(state)
        state.people.forEach { person ->
            Relationships.changePerson(state, person, resentmentDelta = 5)
        }
        state.journal.add(0, "大战期间囤粮高价售出，乡里怨声载道。")
        trimJournal(state)
        return ActionOutcome(
            "你高价售出囤粮，得银" + gain + "两。然发国难财，乡里怨恨、" +
                "官府盯上了你——因果自有报应。",
            60, true, -5
        )
    }

    private fun faction(state: GameState, name: String, delta: Int) {
        state.factionStanding[name] =
            ((state.factionStanding[name] ?: 0) + delta).coerceIn(-50, 50)
    }

    private fun trimJournal(state: GameState) {
        while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
    }
}
