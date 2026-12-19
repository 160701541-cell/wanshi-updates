package com.wanshi.game

import kotlin.math.floor
import kotlin.math.sqrt

/**
 * v0.4.2 NPC 灵根与可见修士（策划空间 getspiritrootmodel 照单）。
 * 14 品出生即定：无62/残14/伪11/杂6.5/凡品3.6/中品1.7/上品0.72/
 * 地0.28/天0.09/异0.07/变异0.025/圣0.008/道0.0015/仙0.0005（%）。
 * 可修炼（伪灵根及以上）23.99%；漏斗 被发现38%→有功法61%→引气72%
 * →筑基9%→结丹14%，有灵根者约83%终身凡人。玩家与 NPC 同一分布、
 * 同一漏斗、同一修炼速度公式（规则对称，不给 NPC 暗改）。
 * 可见密度=√(人口/320)×60/(60+距宗门km)×灵气因子；村庄320人
 * 距宗门45km 约每月5.2次修士痕迹（驻留0.4/弟子路过1.03/御剑
 * 过境3.4/坊市摊0.09/落魄0.14/除妖引来0.17）。
 */
object SpiritRootNpc {

    data class Grade(
        val index: Int, val name: String, val probPct: Double,
        val elements: String, val speedMult: Double,
        val ceiling: String, val ceilingLayer: Int, val sectAccept: String
    )

    /** ceilingLayer: 炼气层数上限；13=筑基 14=结丹 15=元婴 16=化神 17=炼虚 18=合体 19=大乘 20=渡劫 21=飞升。 */
    val GRADES = listOf(
        Grade(0, "无灵根", 62.0, "无", 0.0, "凡人/武道天人", 0, "不收（可做杂役）"),
        Grade(1, "残灵根", 14.0, "残缺单系", 0.12, "炼气3层", 3, "不收"),
        Grade(2, "伪灵根", 11.0, "五系混杂", 0.35, "炼气9层", 9, "杂役/外门边缘"),
        Grade(3, "杂灵根", 6.5, "四系", 0.55, "炼气12层/筑基门槛", 12, "外门"),
        Grade(4, "凡品灵根", 3.6, "三系", 0.8, "筑基", 13, "外门→内门"),
        Grade(5, "中品灵根", 1.7, "双系", 1.15, "结丹", 14, "内门"),
        Grade(6, "上品灵根", 0.72, "单系偏强", 1.55, "元婴", 15, "内门重点培养"),
        Grade(7, "地灵根", 0.28, "单系纯净", 2.0, "化神", 16, "真传候选"),
        Grade(8, "天灵根", 0.09, "单系天成", 2.6, "炼虚（结丹无瓶颈）", 17, "真传，长老亲传"),
        Grade(9, "异灵根", 0.07, "风/雷/冰/暗", 2.3, "合体", 18, "真传（功法稀缺）"),
        Grade(10, "变异灵根", 0.025, "变异融合", 3.1, "大乘", 19, "宗主亲传"),
        Grade(11, "圣灵根", 0.008, "圣体伴生", 3.8, "渡劫", 20, "圣地争夺"),
        Grade(12, "道灵根", 0.0015, "近道", 4.6, "渡劫+", 20, "传说"),
        Grade(13, "仙灵根", 0.0005, "仙缘", 5.5, "飞升之资", 21, "传说")
    )

    const val CULTIVABLE_PCT = 23.99
    const val DISCOVERED_RATE = 0.38
    const val TECHNIQUE_RATE = 0.61
    const val QI_SUCCESS_RATE = 0.72
    const val FOUNDATION_RATE = 0.09
    const val CORE_RATE = 0.14

    /** 血脉倍率（策划 inheritance）：双凡1/一方残伪1.6/一方炼气2.4/双炼气或筑基3.8/结丹以上6。 */
    fun bloodMult(parentBestLayer: Int, parentBestGrade: Int): Double = when {
        parentBestLayer >= 14 -> 6.0
        parentBestLayer >= 13 -> 3.8
        parentBestLayer >= 1 -> 2.4
        parentBestGrade >= 1 -> 1.6
        else -> 1.0
    }

    /**
     * 出生灵根抽取（确定性种子）：u∈[0,100) 按 14 品概率落档；
     * 血脉倍率>1 时把无/残档概率按倍率压缩（可修炼概率×倍率，
     * 封顶 95%），品级上移概率由调用方种子决定（见 rollForSeed）。
     */
    fun gradeForRoll(uPct: Double, bloodMult: Double = 1.0): Grade {
        val cultTarget = minOf(95.0, CULTIVABLE_PCT * bloodMult)
        val cultScale = if (bloodMult == 1.0) 1.0 else cultTarget / CULTIVABLE_PCT
        val nonCult = 100.0 - cultTarget
        val nonCultScale = if (bloodMult == 1.0) 1.0 else nonCult / (100.0 - CULTIVABLE_PCT)
        var acc = 0.0
        for (g in GRADES) {
            val p = g.probPct * if (g.index >= 2) cultScale else nonCultScale
            acc += p
            if (uPct < acc) return g
        }
        return GRADES.last()
    }

    fun rollForSeed(seed: Int, bloodMult: Double = 1.0): Grade {
        val u = SceneDynamics.hash01(seed xor 0x51F7) * 100.0
        var g = gradeForRoll(u, bloodMult)
        // 品级+1档概率：一方残伪8%/炼气15%/筑基25%（策划 inheritance）
        val upP = when {
            bloodMult >= 3.8 -> 0.25; bloodMult >= 2.4 -> 0.15
            bloodMult >= 1.6 -> 0.08; else -> 0.0
        }
        if (upP > 0 && g.index in 1..12 &&
            SceneDynamics.hash01(seed xor 0x9E37) < upP) g = GRADES[g.index + 1]
        return g
    }

    data class NpcProfile(
        val seed: Int, val grade: Grade, val discovered: Boolean,
        val hasTechnique: Boolean, val qiSuccess: Boolean,
        val techniqueSource: String
    ) {
        val cultivable: Boolean get() = grade.index >= 2
        val isCultivator: Boolean get() = qiSuccess
    }

    private val SOURCES = listOf(
        "宗门收徒" to 46.0, "家族传承" to 27.0, "散修奇遇" to 12.0,
        "坊市购买" to 9.0, "朝廷/军中" to 6.0)

    /** NPC 全漏斗档案：出生灵根→被发现→功法来源→引气，全部种子确定。 */
    fun profile(seed: Int, bloodMult: Double = 1.0,
                funnelBoost: Double = 1.0): NpcProfile {
        val grade = rollForSeed(seed, bloodMult)
        if (grade.index < 2) return NpcProfile(seed, grade, false, false, false, "")
        val discovered = SceneDynamics.hash01(seed xor 0x1B56) <
            (DISCOVERED_RATE * funnelBoost).coerceAtMost(0.98)
        val hasTech = discovered && SceneDynamics.hash01(seed xor 0x2C6D) <
            (TECHNIQUE_RATE * funnelBoost).coerceAtMost(0.98)
        val qi = hasTech && SceneDynamics.hash01(seed xor 0x3D7E) < QI_SUCCESS_RATE
        var source = ""
        if (hasTech) {
            var u = SceneDynamics.hash01(seed xor 0x4E8F) * 100.0
            for ((name, pct) in SOURCES) { if (u < pct) { source = name; break }; u -= pct }
            if (source.isEmpty()) source = SOURCES.last().first
        }
        return NpcProfile(seed, grade, discovered, hasTech, qi, source)
    }

    /**
     * 随年份修炼（与玩家同一速度公式）：炼气每层基准约1.8年/速度倍率，
     * 筑基起每大境约25年/倍率递增；不超过品级天花板。返回层数编码
     * （0未引气 1..12炼气 13筑基 14结丹 15元婴 16化神 17炼虚 18合体 19大乘 20渡劫）。
     */
    fun layerAfterYears(profile: NpcProfile, yearsCultivating: Double): Int {
        if (!profile.qiSuccess || yearsCultivating <= 0) return 0
        val speed = profile.grade.speedMult
        var layer = 0
        var remain = yearsCultivating
        while (layer < profile.grade.ceilingLayer) {
            val cost = if (layer < 12) 1.8 / speed
                else 25.0 * (1 shl (layer - 12)) / speed
            if (remain < cost) break
            remain -= cost; layer++
        }
        return layer
    }

    fun realmLabel(layer: Int): String = when {
        layer <= 0 -> "凡人"
        layer <= 12 -> "炼气${layer}层"
        layer == 13 -> "筑基"
        layer == 14 -> "结丹"
        layer == 15 -> "元婴"
        layer == 16 -> "化神"
        layer == 17 -> "炼虚"
        layer == 18 -> "合体"
        layer == 19 -> "大乘"
        layer == 20 -> "渡劫"
        else -> "飞升"
    }

    /** 命名 NPC 档案：以 id+姓名为种子，年龄未知时按壮年30岁、12岁起修估算。 */
    fun profileOf(person: PersonState, assumedAge: Int = 30): Pair<NpcProfile, Int> {
        val seed = (person.id + "·" + person.name).hashCode()
        val prof = profile(seed)
        val years = maxOf(0.0, assumedAge - 12.0)
        return prof to layerAfterYears(prof, years)
    }

    // ---------- 测灵根事件（策划 testing 照单） ----------
    data class TestChannel(val name: String, val cycle: String, val ageWindow: String,
                           val accuracyPct: Int, val cost: String)
    val TEST_CHANNELS = listOf(
        TestChannel("宗门收徒大典", "大宗门3年一届，中小宗门1–2年", "6–16岁（骨龄）", 96, "免费（宗门承担），路费自理"),
        TestChannel("家族自测", "随时", "6岁起", 88, "测灵盘500灵石（家族资产）"),
        TestChannel("坊市测灵摊", "坊市开市日", "不限", 82, "2两银/次"),
        TestChannel("高人路过点化", "随机事件（可见密度公式）", "不限", 99, "免费（机缘）"),
        TestChannel("自悟感气", "长期接触灵气/灵物", "12岁+", 60, "无")
    )

    /** 村镇宗门巡回测灵：3年一届，届年由地点种子定；当届在正月集市日。 */
    fun sectTestYear(location: String, year: Int): Boolean =
        ((year + (location.hashCode() and 0x7fffffff) % 3) % 3) == 0

    fun isTestCommand(input: String): Boolean =
        input.contains("测灵大典") || input.contains("巡回测灵") ||
            input.contains("村里测灵") || input.contains("给孩子测灵")

    /** 测灵事件结算：本村6–16岁孩童按14品分布测出结果，凡品以上被宗门看中。 */
    fun testEventText(state: GameState): String {
        val due = sectTestYear(state.location, state.year)
        val seedBase = (state.location.hashCode() * 31 + state.year * 7)
        val kids = 14
        var cultivable = 0; var accepted = 0; var best = GRADES[0]
        for (i in 0 until kids) {
            val g = rollForSeed(seedBase + i * 104729)
            if (g.index >= 2) cultivable++
            if (g.index >= 4) accepted++
            if (g.index > best.index) best = g
        }
        return if (due) {
            "今年是宗门巡回测灵之年。外门弟子在祠堂前支起测灵石（下品灵石驱动，测1人耗0.02灵石），" +
            "全村6–16岁的孩子排队按掌。测了${kids}个孩子：有可修炼灵根的${cultivable}个，" +
            "其中凡品以上被宗门看中的${accepted}个（最高${best.name}）。" +
            "伪灵根的孩子多半只能做杂役，残灵根与无灵根的孩子垂头回家——仙缘这道门，窄得很。"
        } else {
            "今年没有宗门巡回测灵（村镇3年一届，错过等3年，6–16岁骨龄窗口是硬约束）。" +
            "急着知道孩子有没有灵根，可去坊市测灵摊（2两银/次，准头约八成，提防假测灵石骗局），" +
            "或等路过的高人神识一扫（机缘）。按往届算，本村${kids}个孩子里约${cultivable}个有可修炼灵根。"
        }
    }

    // ---------- 可见修士（策划 visible 照单） ----------
    enum class VisibleKind(val label: String, val basePerMonth: Double, val note: String) {
        RESIDENT("驻留散修", 0.4, "在本地定居/隐居的低阶修士，卖符治病看风水"),
        DISCIPLE("宗门弟子路过", 1.03, "采购、巡山、收徒、除妖委托"),
        FLYOVER("御剑过境", 3.4, "筑基以上遁光掠过，凡人抬头看流光"),
        MARKET_STALL("坊市修士摊位", 0.09, "集市日修士摊位：符箓丹药灵材"),
        FALLEN("落魄修士借宿", 0.14, "受伤/落魄修士隐匿村中，收徒/传功机缘源"),
        DEMON_CALL("除妖引来修士", 0.17, "隐患积攒触发，非随机突发")
    }

    /** 可见密度公式：√(人口/320)×60/(60+距宗门km)×灵气因子。 */
    fun visibleDensity(population: Int, distToSectKm: Double, auraFactor: Double = 1.0): Double =
        sqrt(population / 320.0) * (60.0 / (60.0 + distToSectKm)) * auraFactor

    fun expectedPerMonth(kind: VisibleKind, population: Int,
                         distToSectKm: Double, auraFactor: Double = 1.0): Double =
        // 策划基准率以村庄(320人/45km/灵气100%,密度0.571)标定，换算回密度1的基准
        kind.basePerMonth / visibleDensity(320, 45.0) *
            visibleDensity(population, distToSectKm, auraFactor)

    fun totalPerMonth(population: Int, distToSectKm: Double, auraFactor: Double = 1.0): Double =
        VisibleKind.values().sumOf { expectedPerMonth(it, population, distToSectKm, auraFactor) }

    data class VisibleCultivator(
        val kind: VisibleKind, val name: String, val layer: Int,
        val grade: Grade, val dialogue: String
    )

    private val CULT_NAMES = listOf("青衣散修", "白发老道", "负剑女子", "灰袍行者", "佩玉青年", "独臂老修")

    /**
     * 今日在场可见修士（确定性日程，存在天数≈策划月率×停留天数）：
     * 驻留散修一住十余日（每月约12天在场）、弟子路过每月2日、
     * 御剑过境每月约3–4日白天、坊市摊逢集市日、落魄借宿每月2日。
     * 坊市/县城/宗门附近密度更高，驻留与摊位常驻。
     */
    fun visibleToday(state: GameState): List<VisibleCultivator> {
        val loc = state.location
        val day = state.day
        val market = Seasons.of(state).isMarketDay
        val dense = loc.contains("坊市") || loc.contains("县") || loc.contains("府") || loc.contains("古观")
        val out = mutableListOf<VisibleCultivator>()
        fun make(kind: VisibleKind, slot: Int, layer: Int, dialogue: String) {
            val seed = loc.hashCode() * 131 + state.year * 17 + state.month * 7 + slot * 7919
            val name = CULT_NAMES[(SceneDynamics.hash01(seed) * CULT_NAMES.size).toInt()
                .coerceIn(0, CULT_NAMES.size - 1)]
            // 在场修士灵根至少伪灵根（已引气者），按条件分布抽
            var g = rollForSeed(seed + 13)
            if (g.index < 2) g = GRADES[2 + (seed and 1)]
            out += VisibleCultivator(kind, name, layer, g, dialogue)
        }
        if (dense || day in 1..12) make(VisibleKind.RESIDENT, 1, 5,
            "贫道在贵地借住些时日，卖几张平安符，也替人看风水、治些疑难。灵根这东西，十人里也就两三个能修，测出来还得有功法——难啊。")
        if (day == 3 || day == 18 || (dense && day % 5 == 0)) make(VisibleKind.DISCIPLE, 2, 8,
            "在下奉师门之命下山采购灵材，顺道看看有没有好苗子。凡品以上灵根、六到十六岁，可随我去山门测灵。")
        if (market || dense) make(VisibleKind.MARKET_STALL, 3, 6,
            "符箓、丹药、灵材，童叟无欺。测灵根两银一次——旁边那摊测谁都说有灵根的，是骗子，别上当。")
        if (day == 10 || day == 25) make(VisibleKind.FALLEN, 4, 7,
            "……多谢收留。贫道早年也是宗门弟子，如今落魄至此。你若有灵根，我这残篇功法，倒可传你几句。")
        return out
    }

    /** 御剑过境：每月约3–4日、白天时辰，遁光掠过天际（画面流光+剑影）。 */
    fun flyoverNow(state: GameState): Boolean =
        state.day % 9 == 1 && state.hour in 6..18

    fun flyoverText(state: GameState): String =
        if (flyoverNow(state)) "天上一道遁光掠过——筑基以上的修士御剑过境，村里孩童仰头追着看，老人说那是仙人赶路。"
        else ""

    /** 本地人口/距宗门估算（与策划 tiers 对齐）：村320/45km、镇3200、县18000。 */
    fun settlementParams(location: String): Pair<Int, Double> = when {
        location.contains("府") || location.contains("京") -> 220000 to 25.0
        location.contains("县") -> 18000 to 30.0
        location.contains("坊市") -> 3200 to 15.0
        location.contains("镇") -> 3200 to 35.0
        location.contains("古观") || location.contains("宗门") -> 6500 to 5.0
        else -> 320 to 45.0
    }

    fun summary(state: GameState): String {
        val (pop, dist) = settlementParams(state.location)
        val vis = visibleToday(state)
        val sb = StringBuilder()
        sb.append(state.location).append("修士可见度：按人口").append(pop)
            .append("、距宗门").append(dist.toInt()).append("km计，每月约")
            .append(String.format("%.1f", totalPerMonth(pop, dist)))
            .append("次修士痕迹（大半是天上御剑过境）。")
        if (vis.isEmpty()) sb.append("今日街上没有修士露面——村里罕见是生态，不是没有仙缘。")
        else sb.append("今日在场：").append(vis.joinToString("、") {
            // 同 Crowd.eventTag: 玩家可见文案不直写境界, 只写气息。
            it.name + "（" + it.kind.label + "·" +
                RealmSense.combatTell(RealmSense.realmIndexOfNpcLayer(it.layer)) +
                "·" + it.grade.name + "）"
        }).append("，可在街上点选交谈。")
        val fly = flyoverText(state)
        if (fly.isNotEmpty()) sb.append(fly)
        return sb.toString()
    }

    fun isSummaryCommand(input: String): Boolean =
        input.contains("修士可见") || input.contains("有没有修士") || input.contains("村里修士")
}
