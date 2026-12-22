package com.wanshi.game

import kotlin.math.max
import kotlin.math.min

/**
 * P4.10 科举、征税与继承：凡俗社会的三条制度线。
 *
 * 科举按世界时钟年度举行（每年三月），成绩由识字与读书熟练度
 * （P4.3）确定性决定，不掷骰子；功名（童生/秀才/举人）带来
 * NPC 敬重、官府势力、免税与年俸。作弊可抬分，但被查获的
 * 判定同样确定性，后果是罚银、革功名、禁考三年。
 *
 * 征税每年正月按资产核定（田税+商税），功名与宗门身份减免；
 * 先校验后结算，银钱不足转欠税，欠税损官府态度并招盘查，
 * 「缴税」可补缴。资产守恒：税银只从玩家银钱扣除。
 *
 * 继承：可立遗嘱指定在世家人为继承人。轮回时遗产经上限与
 * 遗产税后归继承人家族（不进新一世玩家口袋，与 P5.2 防刷
 * 一致，新一世只得纪事与因果）；家人离世时其家产按遗嘱/
 * 亲疏分配事件写入纪事。
 */
object Civics {
    val rankNames = listOf("无功名", "童生", "秀才", "举人")
    private val thresholds = listOf(0, 60, 140, 260)
    private val examFees = listOf(0, 10, 20, 40)
    private val stipends = listOf(0, 0, 20, 50)

    const val ESTATE_CAP = 500
    const val ESTATE_TAX_PERCENT = 20

    fun rankLabel(state: GameState): String =
        rankNames[state.examRank.coerceIn(0, 3)]

    /** 确定性考分：识字 + 读书熟练度折算。 */
    fun examScore(state: GameState): Int =
        state.literacy + Skills.points(state, Skills.STUDY) * 2

    fun nextThreshold(state: GameState): Int? =
        thresholds.getOrNull(state.examRank + 1)

    fun examPlace(rank: Int): String = if (rank >= 2) "临江府" else "青河县"

    /** 作弊被查判定：确定性（年份+姓名），约三分之一。 */
    fun cheatCaught(state: GameState): Boolean =
        Math.floorMod(state.year * 31 + state.name.hashCode(), 3) == 0

    fun isExamCommand(input: String): Boolean =
        listOf("参加科举", "赶考", "应试", "考功名").any { input.contains(it) }

    fun isCheatCommand(input: String): Boolean = input.contains("作弊")

    fun isTaxCommand(input: String): Boolean =
        listOf("缴税", "补税", "纳税", "交税").any { input.contains(it) }

    fun isWillCommand(input: String): Boolean = input.contains("遗嘱")

    fun exam(state: GameState, cheat: Boolean): ActionOutcome {
        if (state.examRank >= 3) {
            return ActionOutcome("你已是举人功名，再往上是进士科，需赴京赶考，暂未开放。", 0, false)
        }
        if (state.year < state.examBanUntilYear) {
            return ActionOutcome(
                "你因科场舞弊被禁考至" + state.examBanUntilYear + "年，考场进不得。", 0, false
            )
        }
        if (state.month != 3) {
            return ActionOutcome(
                "科举每年三月举行，如今是" + state.month + "月。先读书温习，三月再赴考。", 0, false
            )
        }
        val place = examPlace(state.examRank + 1)
        if (state.location != place) {
            return ActionOutcome(
                "考" + rankNames[state.examRank + 1] + "要去" + place + "的考场应试。", 0, false
            )
        }
        if (state.examYear == state.year) {
            return ActionOutcome("你今年已经应过试了，明年三月再来。", 0, false)
        }
        val fee = examFees[state.examRank + 1]
        if (state.silver < fee) {
            return ActionOutcome("赶考盘缠需" + fee + "两，你银钱不足。", 0, false)
        }
        if (state.stamina < 20) {
            return ActionOutcome("你体力不支，撑不过考场，先休息恢复。", 0, false)
        }
        // 先校验后结算：盘缠与年份标记一次落账。
        state.silver -= fee
        state.examYear = state.year
        if (cheat && cheatCaught(state)) {
            val fine = min(state.silver.coerceAtLeast(0), 50).coerceAtLeast(0)
            state.silver -= fine
            state.examRank = 0
            state.examBanUntilYear = state.year + 3
            faction(state, "官府", -15)
            state.journal.add(0, "科场舞弊被查获：罚银" + fine + "两，革去功名，禁考三年。")
            return ActionOutcome(
                "夹带被搜检官当场拿获！罚银" + fine + "两，革去功名，禁考三年。读书人的脸面丢尽了。",
                240, false, -20
            )
        }
        val score = examScore(state) + if (cheat) 80 else 0
        val threshold = thresholds[state.examRank + 1]
        return if (score >= threshold) {
            state.examRank += 1
            faction(state, "官府", 8)
            Relationships.ensure(state)
            state.people.forEach { person ->
                Relationships.changePerson(state, person, respectDelta = 3)
            }
            state.journal.add(0, "科举放榜：" + state.name + "考中" + rankLabel(state) + "，乡里道贺。")
            ActionOutcome(
                "放榜了——你考中" + rankLabel(state) + "（考分" + score + "）！" +
                    "乡里敬重，官府也高看一眼" +
                    (if (stipends[state.examRank] > 0) "，每年有年俸" + stipends[state.examRank] + "两" else "") + "。",
                240, true, -20
            )
        } else {
            ActionOutcome(
                "名落孙山（考分" + score + "，需" + threshold + "）。" +
                    "多读书、练读书熟练度，明年再战。",
                240, false, -20
            )
        }
    }

    /** 年度税额核定：资产折算，功名/宗门减免。 */
    fun annualTaxDue(state: GameState): Int {
        val inventoryValue = state.inventory.entries.sumOf { (name, count) ->
            (ItemCatalog.find(name)?.basePrice ?: 0) * count.coerceAtLeast(0)
        }
        var due = max(0, state.silver) / 25 + inventoryValue / 50
        // 田税基数：务农出身或有田产者另加，功名可免。
        if (state.background.contains("农")) due += 8
        due = when (state.examRank) {
            1 -> due / 2
            2 -> due / 4
            3 -> 0
            else -> due
        }
        if (state.sectId.isNotBlank()) due = due * 3 / 4
        return max(0, due)
    }

    /**
     * 正月征税与年俸，只结算一次（taxYear 守卫）。返回纪事条目。
     * 银钱不足的部分转欠税，不凭空扣成负数。
     */
    fun settleYear(state: GameState): List<String> {
        if (state.dead || state.taxYear == state.year) return emptyList()
        state.taxYear = state.year
        val entries = mutableListOf<String>()
        val stipend = stipends[state.examRank.coerceIn(0, 3)]
        if (stipend > 0) {
            state.silver += stipend
            entries += "官府发下" + rankLabel(state) + "年俸" + stipend + "两。"
        }
        val due = annualTaxDue(state)
        if (due > 0) {
            val paid = min(state.silver.coerceAtLeast(0), due)
            state.silver -= paid
            val owed = due - paid
            if (owed > 0) {
                state.taxDebt += owed
                faction(state, "官府", -5)
                entries += "正月征税核定" + due + "两，你只缴得起" + paid +
                    "两，欠税" + owed + "两记在官府账上（累计欠" + state.taxDebt +
                    "两），盘查会盯上你。可用「缴税」补缴。"
            } else {
                entries += "正月征税核定" + due + "两，已如数缴纳" +
                    (if (state.examRank > 0) "（功名减免后）" else "") + "。"
            }
        } else if (state.examRank >= 3) {
            entries += "举人功名免税，正月征税与你无关。"
        }
        return entries
    }

    fun payTax(state: GameState): ActionOutcome {
        if (state.taxDebt <= 0) return ActionOutcome("你并不欠税，官府账上清清白白。", 0, false)
        if (state.silver <= 0) return ActionOutcome("你身无余钱，补不了欠税。", 0, false)
        val paid = min(state.silver.coerceAtLeast(0), state.taxDebt).coerceAtLeast(0)
        state.silver -= paid
        state.taxDebt -= paid
        if (state.taxDebt == 0) faction(state, "官府", 5)
        return ActionOutcome(
            "你补缴欠税" + paid + "两" +
                (if (state.taxDebt > 0) "，还欠" + state.taxDebt + "两。" else "，欠税已清，官府态度缓和。"),
            60, true, -5
        )
    }

    /** 立遗嘱：指定在世家人为继承人（按关系或姓名匹配）。 */
    fun makeWill(state: GameState, input: String): ActionOutcome {
        val heir = state.family.firstOrNull {
            it.alive && (input.contains(it.name) || input.contains(it.relation))
        } ?: return ActionOutcome(
            "遗嘱要指定一位在世家人，如「立遗嘱给" +
                (state.family.firstOrNull { it.alive }?.relation ?: "家人") + "」。",
            0, false
        )
        state.willHeir = heir.relation + ":" + heir.name
        state.journal.add(0, "你立下遗嘱，身后家产由" + heir.relation + heir.name + "继承。")
        return ActionOutcome(
            "遗嘱已立：身后家产由" + heir.relation + heir.name +
                "继承（遗产上限" + ESTATE_CAP + "两，另征遗产税" + ESTATE_TAX_PERCENT + "%）。",
            60, true, -5
        )
    }

    fun heirOf(state: GameState): FamilyMember? {
        if (state.willHeir.isBlank()) return null
        val relation = state.willHeir.substringBefore(":")
        val name = state.willHeir.substringAfter(":", "")
        return state.family.firstOrNull {
            it.alive && it.relation == relation && it.name == name
        }
    }

    /**
     * 轮回遗产结算：上限内资产扣遗产税后归继承人家族。
     * 返回纪事文案；新一世玩家不直接获得资产（防刷）。
     */
    fun settleEstate(previous: GameState): String? {
        val heir = heirOf(previous) ?: return null
        val gross = min(previous.silver.coerceAtLeast(0), ESTATE_CAP)
        if (gross <= 0) return null
        val tax = gross * ESTATE_TAX_PERCENT / 100
        val net = gross - tax
        return "前世遗产" + gross + "两，征遗产税" + tax + "两后，" +
            net + "两归" + heir.relation + heir.name + "一家，保全了家族生计。"
    }

    /** 家人离世遗产分配：家产归遗嘱继承人或最亲近在世家人。 */
    fun familyEstateEvent(state: GameState, member: FamilyMember): String? {
        val estate = member.wealth.coerceAtLeast(0)
        if (estate <= 0) return null
        val heir = heirOf(state)?.takeIf { it != member }
            ?: state.family.filter { it.alive && it != member }
                .maxByOrNull { it.affinity }
        // 1559:遗产入继承人wealth饱和不回绕(合1021/1039/1555
        // 口径),estate无上限(异于settleEstate封顶500)且wealth
        // 解码无钳:旧estate*20在estate>107374182时Int乘法回绕
        // 税变负/归零凭空造钱,net入近MAX继承人再翻负。税改
        // Long算(net恒<=MAX fitsInt),入账Long加钳MAX,负
        // wealth不钳0,文案正常值逐字不变(余数无账另刀)。
        val tax = (estate.toLong() * ESTATE_TAX_PERCENT / 100).toInt()
        val net = estate - tax
        if (heir != null) heir.wealth =
            (heir.wealth.toLong() + net)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return member.relation + member.name + "身后家产" + estate + "两，征遗产税" +
            tax + "两后" +
            (if (heir != null) "由" + heir.relation + heir.name + "继承。"
            else "无人继承，充入族中公产。")
    }

    private fun faction(state: GameState, name: String, delta: Int) {
        state.factionStanding[name] =
            ((state.factionStanding[name] ?: 0) + delta).coerceIn(-50, 50)
    }

    fun summary(state: GameState): String {
        val next = nextThreshold(state)
        return "功名：" + rankLabel(state) +
            (if (next != null) "（考分" + examScore(state) + "/" + next +
                "，每年三月于" + examPlace(state.examRank + 1) + "应试）" else "") +
            " · 欠税" + state.taxDebt + "两" +
            " · 遗嘱：" + (heirOf(state)?.let { it.relation + it.name } ?: "未立")
    }
}
