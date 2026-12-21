// SalaryGate: 职位俸禄发放结算门 (stage 纯逻辑, 未合入主源)
// 依据: 12:48 定位缺口「宗门职位 dailySilver 无发放代码」; 玩家/NPC 同规则;
//       双轨时钟 现实5分钟=游戏1天, 按游戏日结算。货币整数文, 1000文=1两, 杜绝浮点毒化。
// 治整类: 连点/重进重复发薪、时钟回拨倒扣、势力金库发成负数、欠薪蒸发、
//         离职/死亡后继续发薪、离线久挂机一夜暴富、同势力一人多份俸禄刷钱。
package com.wanshi.game.gate

enum class HolderKind { PLAYER, NPC }

data class Position(
    val id: String,
    val holderId: String,
    val holderKind: HolderKind,     // 同规则: 结算不看身份
    val factionId: String,
    val dailyWen: Long,             // 日俸(文), 合法 1..MAX_DAILY_WEN
    val startDay: Long,             // 任职首日(含)
    val endDayExclusive: Long?      // 离职/死亡日(不含); null=在任
)

data class SalaryState(
    val lastSettledDay: Long,       // 已结算到的游戏日(不含该日之后), 幂等锚
    val treasuryWen: Long,          // 势力金库, 永不为负
    val arrearsWen: Long            // 累计欠薪, 永不蒸发
)

data class SalaryResult(
    val paidWen: Long,
    val newArrearsWen: Long,        // 本次新增欠薪
    val settledDays: Long,
    val forfeitedDays: Long,        // 超离线补发上限作废天数(具名, 不静默)
    val state: SalaryState,
    val violations: List<String>
)

object SalaryGate {
    const val MAX_DAILY_WEN: Long = 100_000L   // 100两/日封顶, 超=数据错误具名拒绝
    const val MAX_CATCHUP_DAYS: Long = 30L     // 离线补发上限30游戏日, 超出作废具名

    fun auditPositions(positions: List<Position>): List<String> {
        val v = mutableListOf<String>()
        val ids = HashSet<String>()
        val holderFaction = HashSet<String>()
        for (p in positions) {
            if (!ids.add(p.id)) v += "DUP_POSITION_ID:${p.id}"
            if (!holderFaction.add(p.holderId + "@" + p.factionId))
                v += "DUP_HOLDER_FACTION:${p.holderId}@${p.factionId}"
            if (p.dailyWen <= 0L) v += "NONPOSITIVE_DAILY:${p.id}"
            if (p.dailyWen > MAX_DAILY_WEN) v += "DAILY_OVER_CAP:${p.id}"
            if (p.endDayExclusive != null && p.endDayExclusive <= p.startDay)
                v += "BAD_TERM:${p.id}"
            if (p.holderId.isBlank() || p.factionId.isBlank()) v += "BLANK_OWNER:${p.id}"
        }
        return v
    }

    /**
     * 结算单个职位到 todayDay(不含今日, 今日俸禄明日结)。
     * 守恒: paid + newArrears == due; 金库只减 paid; 欠薪只增不减(还款走 repayArrears)。
     * 幂等: 同日重复结算 paid=0; 时钟回拨具名拒绝且状态不变。
     */
    fun settle(p: Position, s: SalaryState, todayDay: Long): SalaryResult {
        val bad = auditPositions(listOf(p))
        if (bad.isNotEmpty()) return SalaryResult(0, 0, 0, 0, s, bad)
        if (s.treasuryWen < 0L || s.arrearsWen < 0L)
            return SalaryResult(0, 0, 0, 0, s, listOf("NEGATIVE_STATE:${p.id}"))
        if (todayDay < s.lastSettledDay)
            return SalaryResult(0, 0, 0, 0, s, listOf("CLOCK_ROLLBACK:${p.id}"))

        val termEnd = p.endDayExclusive ?: Long.MAX_VALUE
        val from = maxOf(s.lastSettledDay, p.startDay)
        val until = minOf(todayDay, termEnd)
        if (until <= from) {
            // 未到任职/已离职/同日重复: 锚推进到 today 但不发薪, 防离职后补发
            val anchor = maxOf(s.lastSettledDay, minOf(todayDay, termEnd))
            return SalaryResult(0, 0, 0, 0, s.copy(lastSettledDay = anchor), emptyList())
        }
        val rawDays = until - from
        val days = minOf(rawDays, MAX_CATCHUP_DAYS)
        val forfeited = rawDays - days
        val due = days * p.dailyWen           // days<=30, daily<=1e5, 无溢出
        val paid = minOf(due, s.treasuryWen)
        val newArrears = due - paid
        val next = SalaryState(
            lastSettledDay = until,
            treasuryWen = s.treasuryWen - paid,
            arrearsWen = s.arrearsWen + newArrears
        )
        return SalaryResult(paid, newArrears, days, forfeited, next, emptyList())
    }

    /** 金库有钱时先还欠薪: 还款额 = min(欠薪, 金库), 守恒且两者不为负。 */
    fun repayArrears(s: SalaryState): SalaryResult {
        if (s.treasuryWen < 0L || s.arrearsWen < 0L)
            return SalaryResult(0, 0, 0, 0, s, listOf("NEGATIVE_STATE:repay"))
        val paid = minOf(s.arrearsWen, s.treasuryWen)
        val next = s.copy(treasuryWen = s.treasuryWen - paid, arrearsWen = s.arrearsWen - paid)
        return SalaryResult(paid, 0, 0, 0, next, emptyList())
    }
}
