package com.wanshi.game

/**
 * 古代村落三制真引擎：常平/社仓、租佃分成、水利水权。
 *
 * 依据 1351 三审计（ever-normal-granary / tenant-rent /
 * irrigation-water-right，均为零引擎）。铁律：
 *  - 守恒：赈济/平粜真扣仓粮，籴入真扣仓银与市面粮，
 *    地租随亩数与收成，水量 Σ实得+输水损失=来水。
 *  - 隐患阈值非随机：欠租/淤塞/仓空只按累积量分级触发，
 *    本文件禁止 Random，同一输入必同一输出。
 *  - 仓空不压价：Economy 平准压价须先过 [canSuppressPrice]。
 * 单位：粮=斤（1 石≈120 斤），银=两，1 两≈50 斤糙米（平价锚）。
 * 状态单串存 GameState.ancientVillage，老档空串走默认底仓。
 */
object AncientVillage {

    data class State(
        var granaryStockJin: Long = 5376,   // 500 人村社仓容 112 石的 40% 底仓
        var granarySilver: Long = 134,      // 仓容斤数/50*0.5 两
        var granaryCapacityJin: Long = 13440,
        var tenantArrearsSilver: Long = 0,
        var canalSiltPermille: Int = 200,   // 淤塞 0..1000
        var pondStorage: Long = 10000,      // m3，默认半库
        var pondCapacity: Long = 20000,
        // 防重结键（preland-1443）：同日/同季/同年/同月重复调用直接
        // 返回零结算，防 perform 与 settleNewDay 双调双记。-1=未结算。
        // 编码追加在单串尾部，老档7字段解码默认-1，向后兼容。
        var granaryDay: Long = -1,
        var tenancySeasonKey: Long = -1,
        var maintenanceYear: Long = -1,
        var spoilageMonthKey: Long = -1
    )

    fun decode(raw: String?): State {
        if (raw.isNullOrBlank()) return State()
        val p = raw.split(",").map { it.trim().toLongOrNull() }
        if (p.size < 7 || p.take(7).any { it == null }) return State()
        val s = State(
            granaryStockJin = p[0]!!, granarySilver = p[1]!!,
            granaryCapacityJin = p[2]!!, tenantArrearsSilver = p[3]!!,
            canalSiltPermille = p[4]!!.toInt(), pondStorage = p[5]!!,
            pondCapacity = p[6]!!,
            // 防重结键为追加字段：缺失/损坏按未结算(-1)，不整串作废。
            granaryDay = p.getOrNull(7) ?: -1,
            tenancySeasonKey = p.getOrNull(8) ?: -1,
            maintenanceYear = p.getOrNull(9) ?: -1,
            spoilageMonthKey = p.getOrNull(10) ?: -1
        )
        // 存档损坏钳制：不负、不超容、不凭空生粮。
        s.granaryCapacityJin = s.granaryCapacityJin.coerceAtLeast(0)
        s.granaryStockJin = s.granaryStockJin.coerceIn(0, s.granaryCapacityJin)
        s.granarySilver = s.granarySilver.coerceAtLeast(0)
        s.tenantArrearsSilver = s.tenantArrearsSilver.coerceAtLeast(0)
        s.canalSiltPermille = s.canalSiltPermille.coerceIn(0, 1000)
        s.pondCapacity = s.pondCapacity.coerceAtLeast(0)
        s.pondStorage = s.pondStorage.coerceIn(0, s.pondCapacity)
        return s
    }

    fun encode(s: State): String = listOf(
        s.granaryStockJin, s.granarySilver, s.granaryCapacityJin,
        s.tenantArrearsSilver, s.canalSiltPermille.toLong(),
        s.pondStorage, s.pondCapacity,
        s.granaryDay, s.tenancySeasonKey,
        s.maintenanceYear, s.spoilageMonthKey
    ).joinToString(",")

    fun load(state: GameState): State = decode(state.ancientVillage)
    fun store(state: GameState, s: State) { state.ancientVillage = encode(s) }

    /** 平准压价门禁：仓里真有粮（>仓容 15% 储备线）才许压价。 */
    fun canSuppressPrice(state: GameState): Boolean {
        val s = load(state)
        return s.granaryStockJin > 0 &&
            s.granaryStockJin * 100 > s.granaryCapacityJin * 15
    }

    data class GranaryDay(
        val action: String, val jinMoved: Long,
        val silverDelta: Long, val note: String
    )

    /**
     * 每日仓储结算（单方向，籴粜同日互斥）：
     * hazard>=80 赈济（1 斤/人/日，真扣仓）；价>=130% 平粜
     * （留 15% 储备，日粜<=仓容 3%，粜价平价 120%）；
     * 价<=85% 籴入（日籴<=仓容 2%，籴价平价 85%，
     * 受余容/仓银/市面粮三重上限）。仓空赈济如实报无粮。
     * marketStock 白米 1 份≈10 斤，吞吐同步增减市面。
     * 契约（preland-1443）：silverDelta 仅报表，已在本函数内入
     * granarySilver，调用方禁止再加 state.silver（否则双记）；
     * jinMoved 按10斤整份结算，余斤留仓（旧版斤->份截断每日
     * 蒸发/凭空≤9斤）；同日重复调用返回"已结算"零变动。
     */
    fun settleGranaryDay(
        state: GameState, pricePercent: Int, population: Int
    ): GranaryDay {
        val s = load(state)
        val today = Relationships.absoluteDay(state)
        if (s.granaryDay == today) {
            return GranaryDay("已结算", 0, 0, "本日常平仓已结算，不重复记账")
        }
        s.granaryDay = today
        val result: GranaryDay = when {
            state.hazardFamine >= 80 -> {
                val need = population.coerceAtLeast(0).toLong()
                // 按10斤整份放赈，余斤留仓，仓减==市面增*10。
                val give = minOf(s.granaryStockJin, need) / 10 * 10
                if (give <= 0L) {
                    GranaryDay("赈济", 0, 0, "仓廪已空，无粮可放")
                } else {
                    s.granaryStockJin -= give
                    state.marketStock["白米"] =
                        (state.marketStock["白米"] ?: 0) + (give / 10).toInt()
                    GranaryDay("赈济", give, 0, "开仓赈济 $give 斤")
                }
            }
            pricePercent >= 130 -> {
                val reserve = s.granaryCapacityJin * 15 / 100
                val sell = minOf(
                    (s.granaryStockJin - reserve).coerceAtLeast(0),
                    s.granaryCapacityJin * 3 / 100
                ) / 10 * 10
                if (sell <= 0L) {
                    GranaryDay("平粜", 0, 0, "仓余已至储备线，停粜")
                } else {
                    val gain = sell * 120 / 5000 // 120% 平价，50 斤/两
                    s.granaryStockJin -= sell
                    s.granarySilver += gain
                    state.marketStock["白米"] =
                        (state.marketStock["白米"] ?: 0) + (sell / 10).toInt()
                    GranaryDay("平粜", sell, gain, "平粜 $sell 斤，回笼 $gain 两")
                }
            }
            pricePercent <= 85 -> {
                val marketJin = (state.marketStock["白米"] ?: 0).toLong() * 10
                val affordable = s.granarySilver * 5000 / 85
                val buy = minOf(
                    s.granaryCapacityJin - s.granaryStockJin,
                    s.granaryCapacityJin * 2 / 100,
                    affordable, marketJin
                ).coerceAtLeast(0) / 10 * 10
                if (buy <= 0L) {
                    GranaryDay("籴入", 0, 0, "仓满/银尽/市面无粮，停籴")
                } else {
                    val cost = buy * 85 / 5000
                    s.granaryStockJin += buy
                    s.granarySilver -= cost
                    state.marketStock["白米"] =
                        ((state.marketStock["白米"] ?: 0) - (buy / 10).toInt())
                            .coerceAtLeast(0)
                    GranaryDay("籴入", buy, -cost, "丰年籴入 $buy 斤，耗银 $cost 两")
                }
            }
            else -> GranaryDay("无", 0, 0, "价在平准带内，不籴不粜")
        }
        store(state, s)
        return result
    }

    /** 月仓耗：常月 0.3%，6-8 月霉变 0.8%，真扣库存入账。同月重调返回0。 */
    fun monthlySpoilage(state: GameState): Long {
        val s = load(state)
        val monthKey = state.year * 12L + state.month
        if (s.spoilageMonthKey == monthKey) return 0
        s.spoilageMonthKey = monthKey
        val permille = if (state.month in 6..8) 8 else 3
        val loss = s.granaryStockJin * permille / 1000
        s.granaryStockJin -= loss
        store(state, s)
        return loss
    }

    // ---------- 租佃分成 ----------

    enum class RentMode { SHARE, FIXED }

    data class TenancySeason(
        val harvestJin: Long, val landlordJin: Long,
        val tenantJin: Long, val dueSilver: Long,
        val paidSilver: Long, val arrearsSilver: Long,
        val stage: String, val reliefFlag: Boolean
    )

    /**
     * 季结地租：收成=亩数×亩产(上260/中200/下140)×收成年景
     * (千分比，封顶 1500 丰收、0 绝收)。分成上60/中50/下40；
     * 定额上105/中80/下55 斤/亩，灾年(<500)减半、绝收全免
     * 并置赈济判定旗。佃户银不足转欠租，欠租封顶 2 年租额；
     * 阶段按欠租/年租阈值确定性分级（征兆先于逼租）。
     * 契约（preland-1443）：landlordJin 与 dueSilver 是同一租额的
     * 粮/银两种表示，接线方只能入一本（都入即双记）；paidSilver
     * 只是对 tenantSilver 参数的计算，本函数未真扣佃户/真收地主，
     * 接线须补扣/收；同季重复调用返回 due=0 的零结算。
     */
    fun settleTenancySeason(
        state: GameState, mu: Int, grade: Int, mode: RentMode,
        harvestPermille: Int, tenantSilver: Long
    ): TenancySeason {
        val s = load(state)
        val seasonKey = state.year * 4L + (state.month - 1) / 3
        if (s.tenancySeasonKey == seasonKey) {
            val annual = maxOf(1L, mu.coerceAtLeast(0).toLong() *
                when (grade) { 0 -> 105L; 2 -> 55L; else -> 80L } * 4 / 50)
            return TenancySeason(
                harvestJin = 0, landlordJin = 0, tenantJin = 0,
                dueSilver = 0, paidSilver = 0,
                arrearsSilver = s.tenantArrearsSilver,
                stage = when {
                    s.tenantArrearsSilver >= annual * 2 -> "退佃诉讼"
                    s.tenantArrearsSilver >= annual -> "逼租扣押"
                    s.tenantArrearsSilver * 2 >= annual -> "催租"
                    else -> "正常"
                },
                reliefFlag = false
            )
        }
        s.tenancySeasonKey = seasonKey
        val yieldPerMu = when (grade) { 0 -> 260L; 2 -> 140L; else -> 200L }
        val sharePermille = when (grade) { 0 -> 600L; 2 -> 400L; else -> 500L }
        val fixedPerMu = when (grade) { 0 -> 105L; 2 -> 55L; else -> 80L }
        val permille = harvestPermille.coerceIn(0, 1500).toLong()
        val harvest = mu.coerceAtLeast(0).toLong() * yieldPerMu * permille / 1000
        var landlordJin = when (mode) {
            RentMode.SHARE -> harvest * sharePermille / 1000
            RentMode.FIXED -> {
                val base = mu.coerceAtLeast(0).toLong() * fixedPerMu
                when {
                    permille == 0L -> 0L
                    permille < 500 -> base / 2
                    else -> base
                }
            }
        }
        // 定额灾年亦不得超收成（旧版仅分成钳制：10亩中田年景100‰
        // 收200斤、定额减半仍400斤、欠租照记8两=租额超收成）。
        if (landlordJin > harvest) landlordJin = harvest
        val dueSilver = landlordJin / 50
        val paid = minOf(tenantSilver.coerceAtLeast(0), dueSilver)
        val annualRentSilver = maxOf(1L, mu.coerceAtLeast(0).toLong() * fixedPerMu * 4 / 50)
        s.tenantArrearsSilver = (s.tenantArrearsSilver + (dueSilver - paid))
            .coerceIn(0, annualRentSilver * 2)
        val stage = when {
            s.tenantArrearsSilver >= annualRentSilver * 2 -> "退佃诉讼"
            s.tenantArrearsSilver >= annualRentSilver -> "逼租扣押"
            s.tenantArrearsSilver * 2 >= annualRentSilver -> "催租"
            else -> "正常"
        }
        store(state, s)
        return TenancySeason(
            harvestJin = harvest, landlordJin = landlordJin,
            tenantJin = (harvest - landlordJin).coerceAtLeast(0),
            dueSilver = dueSilver, paidSilver = paid,
            arrearsSilver = s.tenantArrearsSilver, stage = stage,
            reliefFlag = permille == 0L
        )
    }

    // ---------- 水利水权 ----------

    data class WaterAlloc(
        val received: List<Long>, val loss: Long, val shortage: Boolean
    )

    /**
     * 按灌溉亩数比例分水（枯水同比例削，不搞上游优先）；
     * 输水损失=来水×淤塞度。守恒：Σ实得+损失=来水（整数
     * 余数依次补前户，不丢一滴）。来水<70% 定额置争水征兆。
     */
    fun allocateWater(
        state: GameState, inflow: Long, muPerHousehold: List<Int>,
        quotaTotal: Long
    ): WaterAlloc {
        val s = load(state)
        val inflowClamped = inflow.coerceAtLeast(0)
        val loss = inflowClamped * s.canalSiltPermille / 1000
        val effective = inflowClamped - loss
        val totalMu = muPerHousehold.sumOf { it.coerceAtLeast(0) }.toLong()
        if (totalMu <= 0L || muPerHousehold.isEmpty()) {
            return WaterAlloc(muPerHousehold.map { 0L }, inflowClamped, true)
        }
        val received = muPerHousehold
            .map { effective * it.coerceAtLeast(0) / totalMu }
            .toMutableList()
        var remainder = effective - received.sum()
        var i = 0
        while (remainder > 0 && received.isNotEmpty()) {
            received[i % received.size] += 1
            remainder -= 1
            i += 1
        }
        return WaterAlloc(
            received, loss,
            shortage = quotaTotal > 0 && inflowClamped * 100 < quotaTotal * 70
        )
    }

    /** 灌溉增产千分比：有上限 1600，断水减产，淹没天数再扣。 */
    fun yieldMultiplierPermille(
        receivedRatioPermille: Int, floodedDays: Int
    ): Int {
        val base = when {
            receivedRatioPermille >= 900 -> 1500
            receivedRatioPermille >= 600 -> 1300
            receivedRatioPermille >= 300 -> 1050
            else -> 650
        }
        val floodCut = when {
            floodedDays > 7 -> 700
            floodedDays >= 4 -> 300
            floodedDays >= 1 -> 100
            else -> 0
        }
        return (base - floodCut).coerceIn(100, 1600)
    }

    /** 维护摊派：0.5 工日/灌溉亩/年；欠缴淤塞+100‰/年封顶700，
     *  足缴恢复至<=50‰。淤塞>=500 为清淤征兆（阈值非随机）。 */
    fun settleMaintenance(
        state: GameState, irrigatedMu: Int, paidWorkDays: Int
    ): String {
        val s = load(state)
        if (s.maintenanceYear == state.year.toLong()) {
            return "本年水利维护已结算，不重复记账"
        }
        s.maintenanceYear = state.year.toLong()
        val due = irrigatedMu.coerceAtLeast(0) / 2
        val note: String
        if (paidWorkDays >= due) {
            s.canalSiltPermille = minOf(s.canalSiltPermille, 50)
            note = "清淤足缴，渠通"
        } else {
            s.canalSiltPermille = minOf(700, s.canalSiltPermille + 100)
            note = if (s.canalSiltPermille >= 500) {
                "维护欠缴，淤塞过半，须清淤"
            } else {
                "维护欠缴，淤塞加重"
            }
        }
        store(state, s)
        return note
    }

    /** 堰塘放水：真扣蓄水，不为负；旱季补水量=min(蓄水,需水)。 */
    fun drawPond(state: GameState, need: Long): Long {
        val s = load(state)
        val give = minOf(s.pondStorage, need.coerceAtLeast(0))
        s.pondStorage -= give
        store(state, s)
        return give
    }
}
