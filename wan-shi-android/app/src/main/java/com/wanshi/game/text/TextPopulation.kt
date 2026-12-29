package com.wanshi.game.text

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * 《万世》文字版 · 几十亿统计人口模型 + 实例化/回收（纯 Kotlin，无 Android 依赖）。
 *
 * 世界口径（用户 2026-12-29 拍板，旧 9,419 口径作废）：
 *  - 百州百国：开局约 100 国，无主之地约占陆地四成；
 *  - 总人口几十亿，走统计层（按国/无主区聚合结算，绝不逐人建对象）；
 *  - 关键 NPC 详细层上限 20,000 人逐人模拟；
 *  - 玩家接触统计人口时即时实例化为个体，离开后回收进统计层并保留痕迹，
 *    痕迹重要者可晋升进关键 NPC 名额。
 *
 * 守恒约定：任一统计单位 population = 尚未实例化的统计人口；
 * 世界总人口 = Σ统计人口 + 在场实例化个体 + 已晋升关键 NPC。
 * 实例化从统计层扣 1，回收还 1，晋升不还（转入详细层），个体死亡不还。
 */

// ---------------------------------------------------------------- 基础工具

/** SplitMix64 确定性随机：同种子同序列，跨平台一致。 */
class PopRng(seed: Long) {
    private var state: Long = seed
    fun nextLong(): Long {
        state += -7046029254386353131L // 0x9E3779B97F4A7C15
        var z = state
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }
    /** [0,1) */
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / (1L shl 53).toDouble()
    fun nextInt(bound: Int): Int {
        require(bound > 0)
        return ((nextDouble() * bound).toInt()).coerceIn(0, bound - 1)
    }
    fun range(lo: Double, hi: Double): Double = lo + nextDouble() * (hi - lo)
    fun rangeInt(lo: Int, hiInclusive: Int): Int = lo + nextInt(hiInclusive - lo + 1)
    fun chance(p: Double): Boolean = nextDouble() < p
    fun <T> pick(list: List<T>): T = list[nextInt(list.size)]
}

/** 种子混合：worldSeed ⊕ 单位 ⊕ 槽位 → 稳定子种子。 */
fun popMixSeed(vararg parts: Long): Long {
    var h = -7046029254386353131L
    for (p in parts) {
        h = h xor (p + -7046029254386353131L + (h shl 6) + (h ushr 2))
        h *= -4658895280553007687L
        h = h xor (h ushr 29)
    }
    return h
}

private fun clamp(v: Double, lo: Double, hi: Double): Double = min(hi, max(lo, v))

/** 按权重精确分摊 total（余数归最大权重组），保证合计恒等于 total，结算守恒。 */
private fun allocateExact(total: Long, weights: DoubleArray): LongArray {
    val out = LongArray(weights.size)
    if (total <= 0) return out
    val wSum = weights.sum().takeIf { it > 0 } ?: return out.also { it[0] = total }
    var assigned = 0L
    for (i in weights.indices) { out[i] = (total * weights[i] / wSum).toLong(); assigned += out[i] }
    var remainder = total - assigned
    val order = weights.indices.sortedByDescending { weights[it] }
    var k = 0
    while (remainder > 0) { out[order[k % order.size]]++; remainder--; k++ }
    return out
}

// ---------------------------------------------------------------- 枚举与常量

/** 年龄组：幼年 0-14 / 青年 15-34 / 壮年 35-59 / 老年 60+。 */
enum class AgeCohort(val label: String, val ageLo: Int, val ageHi: Int, val spanYears: Double) {
    CHILD("幼年", 0, 14, 15.0),
    YOUTH("青年", 15, 34, 20.0),
    ADULT("壮年", 35, 59, 25.0),
    ELDER("老年", 60, 95, 36.0),
}

/** 职业大类（26 职业归组口径）：份额合计恒为 1。 */
enum class OccupationGroup(val label: String) {
    FARMER("农户"), ARTISAN("工匠"), MERCHANT("商贾摊贩"), LABORER("雇工脚夫"),
    FISHER_HUNTER("渔猎樵采"), SCHOLAR_OFFICIAL("读书吏役医卜"),
    MONK_WANDERER("僧道游侠闲散"), CULTIVATOR("修士"), OTHER("无业老幼"),
}

/** 冲击事件：真扣人口、真压粮产与承载力，不是只出一条纪事。 */
enum class PopEventKind(val label: String) {
    FAMINE("灾荒"), WAR("战争"), PLAGUE("瘟疫"), FLOOD("水患"), DROUGHT("旱灾"), BUMPER_HARVEST("丰年"),
}

/** 模拟分档：详细/统计边界（见 [PopulationCostModel]）。 */
enum class SimTier(val label: String, val rule: String) {
    KEY_DETAILED("关键NPC·详细层", "≤20,000 人逐人日结算：作息/关系/记忆/生死全字段"),
    INSTANTIATED("在场个体·实例化层", "玩家接触才生成，在场逐时辰；离开回收进统计只留痕迹"),
    STATISTICAL_NATION("国家·统计层", "百国按年龄组×职业聚合日/年结算，几十亿人口只占百余行"),
    STATISTICAL_UNOWNED("无主区·统计层", "无主四成陆地按区聚合，无赋税、迁徙与灾荒照常结算"),
}

object PopulationConstants {
    const val DEFAULT_NATION_COUNT = 100
    const val DEFAULT_UNOWNED_REGION_COUNT = 40
    const val UNOWNED_LAND_SHARE = 0.40 // 无主之地约四成
    const val KEY_NPC_CAP = 20_000 // 关键 NPC 详细层名额
    const val ACTIVE_INSTANTIATED_CAP = 3_000 // 同时在场实例化上限（场景+近旁）
    const val TRACE_CAP = 50_000 // 回收痕迹保留上限（超出淘汰最旧未晋升者）
    const val GRAIN_NEED_SHI_PER_PERSON_YEAR = 3.0 // 人均年粮需（石）
    const val MEMORY_SUMMARY_CAP = 12
}

// ---------------------------------------------------------------- 统计单位（国 / 无主区）

/**
 * 一个统计单位：一国或一片无主区。
 * population 为统计层人口（不含已实例化/已晋升个体），恒等于四年龄组之和。
 */
class NationPopulation(
    val id: Int,
    val name: String,
    val isUnowned: Boolean,
    val landShare: Double, // 占全世界陆地份额
    initialPopulation: Long,
    cohortShares: DoubleArray,
    val occupationShares: DoubleArray, // 与 OccupationGroup 序对应，合计 1
    val landFertility: Double, // 0.5..1.5
    val urbanRatio: Double,
    var stability: Double, // 0..1
    val taxRate: Double, // 粮税率（无主区为 0）
    val mobilizationRate: Double, // 兵源动员率
    baseCarryingCapacity: Long,
    private val yieldPerFarmerShi: Double, // 每农户年粮产（石）
) {
    var childPop: Long = 0; private set
    var youthPop: Long = 0; private set
    var adultPop: Long = 0; private set
    var elderPop: Long = 0; private set

    val population: Long get() = childPop + youthPop + adultPop + elderPop

    var grainOutputShi: Long = 0; private set // 年粮产（石）
    var taxSilverLiang: Long = 0; private set // 年赋税（两银，粮税折银+商税）
    var militaryPool: Long = 0; private set // 兵源（可动员青壮男丁）
    var standingArmy: Long = 0; private set // 常备军估算
    var carryingCapacity: Long = baseCarryingCapacity; private set // 承载力（人）
    internal var baseCapacity: Long = baseCarryingCapacity

    var fertilityRate: Double = 0.034; internal set // 年出生率
    var mortalityRate: Double = 0.026; internal set // 年死亡率
    var granaryYears: Double = 0.4; internal set // 存粮可支年数
    var harvestMul: Double = 1.0; internal set // 当年丰歉系数

    // 冲击残留：事件后数年内压粮产/承载力，逐年恢复
    internal var shockGrainMul: Double = 1.0
    internal var shockCapacityMul: Double = 1.0
    internal var shockYearsLeft: Int = 0
    internal var birthDipYearsLeft: Int = 0

    init {
        require(cohortShares.size == 4 && occupationShares.size == OccupationGroup.values().size)
        val raw = LongArray(4) { (initialPopulation * cohortShares[it]).roundToLong() }
        raw[1] += initialPopulation - raw.sum() // 舍入差归青年组，保证合计精确
        childPop = raw[0]; youthPop = raw[1]; adultPop = raw[2]; elderPop = raw[3]
        recomputeEconomy()
    }

    fun cohortPop(cohort: AgeCohort): Long = when (cohort) {
        AgeCohort.CHILD -> childPop; AgeCohort.YOUTH -> youthPop
        AgeCohort.ADULT -> adultPop; AgeCohort.ELDER -> elderPop
    }

    fun cohortShare(cohort: AgeCohort): Double =
        if (population == 0L) 0.0 else cohortPop(cohort).toDouble() / population

    fun occupationShare(group: OccupationGroup): Double = occupationShares[group.ordinal]
    fun occupationPop(group: OccupationGroup): Long =
        (population * occupationShares[group.ordinal]).roundToLong()

    /** 人口/承载力：>1 即超载，饥荒与外迁压力上升。 */
    val pressure: Double get() =
        if (carryingCapacity <= 0) 9.9 else population.toDouble() / carryingCapacity

    /** 粮产/粮需：<1 即缺粮。 */
    val foodRatio: Double get() {
        val need = population * PopulationConstants.GRAIN_NEED_SHI_PER_PERSON_YEAR
        return if (need <= 0) 9.9 else grainOutputShi / need
    }

    internal fun addCohort(cohort: AgeCohort, delta: Long) {
        when (cohort) {
            AgeCohort.CHILD -> childPop = max(0L, childPop + delta)
            AgeCohort.YOUTH -> youthPop = max(0L, youthPop + delta)
            AgeCohort.ADULT -> adultPop = max(0L, adultPop + delta)
            AgeCohort.ELDER -> elderPop = max(0L, elderPop + delta)
        }
    }

    /** 按当前人口/冲击/丰歉重算粮产、赋税、兵源、承载力。数字随结算真变。 */
    fun recomputeEconomy() {
        val farmers = occupationPop(OccupationGroup.FARMER)
        grainOutputShi = (farmers * yieldPerFarmerShi * harvestMul * shockGrainMul).roundToLong()
        carryingCapacity = max(1L, (baseCapacity * shockCapacityMul).roundToLong())
        val grainTaxSilver = grainOutputShi * taxRate * 0.7 // 石粮折银约 0.7 两
        val commercialTax = occupationPop(OccupationGroup.MERCHANT) * 8.0 * taxRate *
            (0.5 + urbanRatio)
        taxSilverLiang = if (isUnowned) 0L else (grainTaxSilver + commercialTax).roundToLong()
        val ableMen = (youthPop + adultPop) / 2
        militaryPool = (ableMen * mobilizationRate).roundToLong()
        standingArmy = (militaryPool * if (isUnowned) 0.05 else 0.16).roundToLong()
        val surplusYears = (grainOutputShi -
            population * PopulationConstants.GRAIN_NEED_SHI_PER_PERSON_YEAR) /
            max(1.0, population * PopulationConstants.GRAIN_NEED_SHI_PER_PERSON_YEAR)
        granaryYears = clamp(granaryYears * 0.7 + max(0.0, surplusYears) * 0.5, 0.0, 2.5)
    }

    override fun toString(): String =
        "$name 人口$population 承载$carryingCapacity 压力${"%.2f".format(pressure)} " +
            "粮产${grainOutputShi}石 赋税${taxSilverLiang}两 兵源$militaryPool"
}

// ---------------------------------------------------------------- 实例化个体与痕迹

data class FamilyMember(val name: String, val relation: String, val age: Int, val occupation: String)

/** 性格四维 0..100：胆识·仁厚·精明·执拗。 */
data class Personality(val courage: Int, val kindness: Int, val shrewdness: Int, val stubbornness: Int)

/** 玩家接触统计人口时即时生成的个体。 */
data class InstantiatedPerson(
    val personId: Long,
    val unitId: Int,
    val unitName: String,
    val slot: Long,
    val name: String,
    val courtesyName: String?, // 字（成年读书人等才有）
    val isMale: Boolean,
    val age: Int,
    val occupation: OccupationGroup,
    val householdSize: Int,
    val family: List<FamilyMember>,
    val personality: Personality,
    val wealthTier: Int, // 1..5
    val health: Int, // 0..100
    val realm: String, // 绝大多数凡人
    var favorToPlayer: Int = 0, // -100..100
    var trustToPlayer: Int = 0,
    var grudgeToPlayer: Int = 0, // 0..100
    var encounters: Int = 0,
    val memorySummary: MutableList<String> = mutableListOf(),
) {
    val cohort: AgeCohort get() = when {
        age <= 14 -> AgeCohort.CHILD; age <= 34 -> AgeCohort.YOUTH
        age <= 59 -> AgeCohort.ADULT; else -> AgeCohort.ELDER
    }
    val displayName: String get() = if (courtesyName != null) "$name（字$courtesyName）" else name
}

/** 回收后保留的痕迹：再遇同一人时恢复身份与关系/记忆摘要。 */
data class PersonTrace(
    val personId: Long,
    val unitId: Int,
    val slot: Long,
    val snapshot: InstantiatedPerson,
    var lastSeenDay: Long,
    var promotedToKeyNpc: Boolean = false,
    var promotionReason: String? = null,
    var importance: Int = 0, // 记忆重要性累计，晋升判据之一
)

data class RecycleResult(
    val personId: Long, val returnedToStatistical: Boolean,
    val traceKept: Boolean, val suggestPromotion: Boolean, val message: String,
)

data class PromotionResult(
    val success: Boolean, val personId: Long,
    val keyNpcCount: Int, val keyNpcCap: Int, val message: String,
)

// ---------------------------------------------------------------- 结算报告

data class PopEventRecord(
    val day: Long, val unitId: Int, val unitName: String, val kind: PopEventKind,
    val severity: Double, val deaths: Long, val displaced: Long, val description: String,
)

data class UnitDelta(
    val unitId: Int, val unitName: String, val before: Long, val after: Long,
) { val delta: Long get() = after - before }

data class SettlementReport(
    val days: Int,
    val statisticalBefore: Long,
    val statisticalAfter: Long,
    val births: Long,
    val deaths: Long,
    val migrationMoved: Long, // 迁徙总量（迁出=迁入，守恒）
    val events: List<PopEventRecord>,
    val unitDeltas: List<UnitDelta>, // 按 |变化| 降序
) {
    val netChange: Long get() = statisticalAfter - statisticalBefore
}

// ---------------------------------------------------------------- 世界

class TextPopulationWorld(
    val worldSeed: Long,
    nationCount: Int = PopulationConstants.DEFAULT_NATION_COUNT,
    unownedRegionCount: Int = PopulationConstants.DEFAULT_UNOWNED_REGION_COUNT,
) {
    val nations: List<NationPopulation>
    val unownedRegions: List<NationPopulation>
    val units: List<NationPopulation> // 国家 + 无主区，id 即下标
    var currentDay: Long = 0; private set
    val currentYear: Long get() = currentDay / 365

    private val active = LinkedHashMap<Long, InstantiatedPerson>()
    private val keyNpcs = LinkedHashMap<Long, InstantiatedPerson>()
    private val traces = LinkedHashMap<Long, PersonTrace>()

    val activeInstantiatedCount: Int get() = active.size
    val keyNpcCount: Int get() = keyNpcs.size
    val traceCount: Int get() = traces.size

    init {
        require(nationCount in 1..1000 && unownedRegionCount in 0..1000)
        val rng = PopRng(popMixSeed(worldSeed, 0x504F50L)) // "POP"
        // 国名生成（去重）
        val usedNames = HashSet<String>()
        fun nationName(rank: Int): String {
            repeat(200) {
                val base = if (rng.chance(0.55)) rng.pick(NAME_CHARS).toString()
                else "${rng.pick(NAME_CHARS)}${rng.pick(NAME_CHARS)}"
                if (usedNames.add(base)) {
                    val suffix = when { rank < 3 -> "朝"; rank < 40 -> "国"; else -> "邦" }
                    return base + suffix
                }
            }
            return "第${rank + 1}国"
        }
        // 人口权重：幂律 + 对数均匀抖动 → 少数大帝国、多数中小国
        val weights = DoubleArray(nationCount) { i ->
            (i + 1).toDouble().pow(-0.72) * exp(rng.range(-0.9, 0.85))
        }
        val order = weights.indices.sortedByDescending { weights[it] }
        val targetNationPop = rng.range(3.6e9, 5.4e9) // 几十亿量级
        val weightSum = weights.sum()
        val landWeights = DoubleArray(nationCount) { sqrt(weights[it]) * rng.range(0.6, 1.7) }
        val landWeightSum = landWeights.sum()
        val nationList = ArrayList<NationPopulation>(nationCount)
        for ((rank, idx) in order.withIndex()) {
            val r = PopRng(popMixSeed(worldSeed, 10_000L + idx))
            val pop = max(200_000L, (targetNationPop * weights[idx] / weightSum).roundToLong())
            val fertility = r.range(0.55, 1.5)
            val urban = clamp(r.range(0.06, 0.42) + if (rank < 10) 0.08 else 0.0, 0.03, 0.55)
            val capacityRatio = r.range(0.78, 1.45) // 承载力/人口：有的宽裕有的超载
            nationList += NationPopulation(
                id = rank,
                name = nationName(rank),
                isUnowned = false,
                landShare = (1.0 - PopulationConstants.UNOWNED_LAND_SHARE) *
                    landWeights[idx] / landWeightSum,
                initialPopulation = pop,
                cohortShares = cohortShares(r),
                occupationShares = occupationShares(r, urban, unowned = false),
                landFertility = fertility,
                urbanRatio = urban,
                stability = r.range(0.35, 0.92),
                taxRate = r.range(0.04, 0.15),
                mobilizationRate = r.range(0.06, 0.18),
                baseCarryingCapacity = (pop * capacityRatio).roundToLong(),
                yieldPerFarmerShi = r.range(5.5, 8.5) * (0.7 + 0.3 * fertility),
            ).also {
                it.fertilityRate = r.range(0.034, 0.045)
                it.mortalityRate = r.range(0.020, 0.029)
                it.granaryYears = r.range(0.05, 1.2)
                it.recomputeEconomy()
            }
        }
        nations = nationList
        // 无主区：四成陆地、人口稀疏（约为国家总人口 4%~7%），无赋税
        val unownedTarget = targetNationPop * rng.range(0.04, 0.07)
        val uWeights = DoubleArray(unownedRegionCount) { exp(rng.range(-1.2, 0.9)) }
        val uSum = uWeights.sum().takeIf { it > 0 } ?: 1.0
        unownedRegions = (0 until unownedRegionCount).map { i ->
            val r = PopRng(popMixSeed(worldSeed, 20_000L + i))
            val pop = max(10_000L, (unownedTarget * uWeights[i] / uSum).roundToLong())
            NationPopulation(
                id = nationCount + i,
                name = "无主·${r.pick(NAME_CHARS)}${r.pick(UNOWNED_SUFFIX)}",
                isUnowned = true,
                landShare = PopulationConstants.UNOWNED_LAND_SHARE / max(1, unownedRegionCount),
                initialPopulation = pop,
                cohortShares = cohortShares(r),
                occupationShares = occupationShares(r, urban = 0.02, unowned = true),
                landFertility = r.range(0.4, 1.3),
                urbanRatio = r.range(0.0, 0.05),
                stability = r.range(0.15, 0.55),
                taxRate = 0.0,
                mobilizationRate = r.range(0.10, 0.25),
                baseCarryingCapacity = (pop * r.range(1.6, 4.0)).roundToLong(),
                yieldPerFarmerShi = r.range(3.8, 6.5),
            ).also {
                it.fertilityRate = r.range(0.036, 0.047)
                it.mortalityRate = r.range(0.024, 0.034)
                it.granaryYears = r.range(0.0, 0.4)
                it.recomputeEconomy()
            }
        }
        units = nations + unownedRegions
    }

    private fun cohortShares(r: PopRng): DoubleArray {
        // 古代结构：幼年约四分之一、青壮过半、老年约一成半
        val child = r.range(0.22, 0.30)
        val youth = r.range(0.30, 0.36)
        val elder = r.range(0.10, 0.18)
        val adult = max(0.10, 1.0 - child - youth - elder)
        val s = child + youth + adult + elder
        return doubleArrayOf(child / s, youth / s, adult / s, elder / s)
    }

    private fun occupationShares(r: PopRng, urban: Double, unowned: Boolean): DoubleArray {
        val farmer = if (unowned) r.range(0.55, 0.72)
        else clamp(r.range(0.62, 0.80) - urban * 0.55, 0.34, 0.80)
        val artisan = r.range(0.04, 0.09) + urban * 0.16
        val merchant = r.range(0.02, 0.05) + urban * 0.14
        val laborer = r.range(0.04, 0.09) + urban * 0.06
        val fisher = r.range(0.02, 0.07)
        val scholar = r.range(0.01, 0.035) + urban * 0.03
        val monk = r.range(0.008, 0.03)
        val cultivator = if (unowned) r.range(0.0005, 0.004) else r.range(0.0002, 0.002)
        val other = r.range(0.02, 0.05)
        val raw = doubleArrayOf(farmer, artisan, merchant, laborer, fisher, scholar, monk, cultivator, other)
        val s = raw.sum()
        return DoubleArray(raw.size) { raw[it] / s }
    }

    // ------------------------------------------------------------ 总量查询

    fun statisticalPopulation(): Long = units.sumOf { it.population }
    fun detailedPopulation(): Long = (active.size + keyNpcs.size).toLong()
    fun totalPopulation(): Long = statisticalPopulation() + detailedPopulation()
    fun nationPopulation(): Long = nations.sumOf { it.population }
    fun unownedPopulation(): Long = unownedRegions.sumOf { it.population }
    fun unit(id: Int): NationPopulation = units[id]

    fun summaryLines(topN: Int = 5): List<String> {
        val total = totalPopulation()
        val lines = mutableListOf(
            "世界总人口 $total（统计层 ${statisticalPopulation()} + 详细层 ${detailedPopulation()}）",
            "国家 ${nations.size} 个、人口 ${nationPopulation()}；" +
                "无主区 ${unownedRegions.size} 片（陆地四成）、人口 ${unownedPopulation()}",
            "关键NPC ${keyNpcs.size}/${PopulationConstants.KEY_NPC_CAP}，在场实例化 ${active.size}，痕迹 ${traces.size}",
        )
        nations.take(topN).forEach { lines += "  ${it.name} 人口${it.population} 粮产${it.grainOutputShi}石 赋税${it.taxSilverLiang}两 兵源${it.militaryPool} 承载${it.carryingCapacity}" }
        return lines
    }

    // ------------------------------------------------------------ 结算演化

    fun settleDay(allowRandomEvents: Boolean = true): SettlementReport =
        settleDays(1, allowRandomEvents)

    /**
     * 日结算：出生/死亡/老化/迁徙逐日推进，冲击事件可随机发生。
     * 迁徙守恒：迁出总量 = 迁入总量；总人口变化只来自出生、死亡与事件。
     */
    fun settleDays(days: Int, allowRandomEvents: Boolean = true): SettlementReport {
        require(days in 1..36_500)
        val before = units.map { it.population }
        val statBefore = statisticalPopulation()
        var births = 0L; var deaths = 0L; var moved = 0L
        val events = mutableListOf<PopEventRecord>()
        repeat(days) {
            currentDay++
            for (u in units) {
                val r = PopRng(popMixSeed(worldSeed, u.id.toLong(), currentDay))
                val pop = u.population.toDouble()
                if (pop <= 0) continue
                val pressure = u.pressure
                val birthMul = clamp(1.26 - 0.38 * pressure, 0.45, 1.18) *
                    (if (u.birthDipYearsLeft > 0) 0.72 else 1.0) *
                    (0.84 + 0.28 * u.stability)
                val deathMul = (1.0 + max(0.0, pressure - 1.0) * 1.6 +
                    max(0.0, 0.9 - u.foodRatio) * 1.4 + (1.0 - u.stability) * 0.35)
                val b = (pop * u.fertilityRate * birthMul / 365.0 * r.range(0.92, 1.08)).roundToLong()
                val d = (pop * u.mortalityRate * deathMul / 365.0 * r.range(0.92, 1.08)).roundToLong()
                births += b; deaths += d
                u.addCohort(AgeCohort.CHILD, b)
                // 死亡按年龄组死亡权重分摊（幼、老最高）
                val weights = doubleArrayOf(
                    u.childPop * 2.2, u.youthPop * 0.55, u.adultPop * 0.9, u.elderPop * 4.5,
                )
                val deathParts = allocateExact(d, weights)
                AgeCohort.values().forEachIndexed { i, c -> u.addCohort(c, -deathParts[i]) }
                // 老化流转
                val toYouth = (u.childPop / (AgeCohort.CHILD.spanYears * 365)).roundToLong()
                val toAdult = (u.youthPop / (AgeCohort.YOUTH.spanYears * 365)).roundToLong()
                val toElder = (u.adultPop / (AgeCohort.ADULT.spanYears * 365)).roundToLong()
                u.addCohort(AgeCohort.CHILD, -toYouth); u.addCohort(AgeCohort.YOUTH, toYouth - toAdult)
                u.addCohort(AgeCohort.ADULT, toAdult - toElder); u.addCohort(AgeCohort.ELDER, toElder)
                if (allowRandomEvents) rollRandomEvent(u, r)?.let { ev ->
                    events += ev; deaths += ev.deaths; moved += ev.displaced
                }
            }
            moved += migrateOneDay()
            if (currentDay % 30L == 0L) units.forEach { it.recomputeEconomy() }
        }
        units.forEach { it.recomputeEconomy() }
        val deltas = units.mapIndexed { i, u -> UnitDelta(u.id, u.name, before[i], u.population) }
            .sortedByDescending { kotlin.math.abs(it.delta) }
        return SettlementReport(days, statBefore, statisticalPopulation(), births, deaths, moved, events, deltas)
    }

    /**
     * 年结算：丰歉抽签 + 365 日推进 + 承载力漂移（垦荒/退化）+ 冲击恢复。
     */
    fun settleYear(allowRandomEvents: Boolean = true): SettlementReport {
        for (u in units) {
            val r = PopRng(popMixSeed(worldSeed, u.id.toLong(), 777_000L + currentYear))
            u.harvestMul = clamp(r.range(0.82, 1.16) + (u.landFertility - 1.0) * 0.06, 0.6, 1.3)
            u.recomputeEconomy()
        }
        val report = settleDays(365, allowRandomEvents)
        for (u in units) {
            val r = PopRng(popMixSeed(worldSeed, u.id.toLong(), 888_000L + currentYear))
            // 承载力漂移：安定且人多则垦荒扩容，超载则地力退化
            val drift = when {
                u.pressure > 1.12 -> r.range(-0.012, -0.002)
                u.pressure > 0.85 && u.stability > 0.5 -> r.range(0.001, 0.008)
                else -> r.range(-0.001, 0.003)
            }
            u.baseCapacity = max(1L, (u.baseCapacity * (1.0 + drift)).roundToLong())
            u.stability = clamp(u.stability + r.range(-0.02, 0.025) -
                max(0.0, u.pressure - 1.05) * 0.05, 0.05, 0.97)
            if (u.shockYearsLeft > 0) {
                u.shockYearsLeft--
                u.shockGrainMul += (1.0 - u.shockGrainMul) * 0.45
                u.shockCapacityMul += (1.0 - u.shockCapacityMul) * 0.35
                if (u.shockYearsLeft == 0) { u.shockGrainMul = 1.0; u.shockCapacityMul = 1.0 }
            }
            if (u.birthDipYearsLeft > 0) u.birthDipYearsLeft--
            u.recomputeEconomy()
        }
        return report
    }

    /** 迁徙一日：超载/动荡处外流，宽裕安定处吸纳，总量守恒。返回迁徙人数。 */
    private fun migrateOneDay(): Long {
        val outflows = LongArray(units.size)
        var pool = 0L
        for (u in units) {
            val push = max(0.0, u.pressure - 1.02) * 0.00022 +
                max(0.0, 0.38 - u.stability) * 0.00012 +
                max(0.0, 0.92 - u.foodRatio) * 0.00018
            if (push > 0) {
                val out = min(u.population / 50, (u.population * min(push, 0.0006)).roundToLong())
                outflows[u.id] = out; pool += out
            }
        }
        if (pool <= 0) return 0
        val destinations = units.filter { outflows[it.id] == 0L && it.pressure < 0.98 }
            .ifEmpty { unownedRegions.ifEmpty { return 0 } }
        val weights = destinations.map {
            max(1.0, (it.carryingCapacity - it.population).toDouble()) * (0.4 + it.stability)
        }
        val wSum = weights.sum()
        var distributed = 0L
        destinations.forEachIndexed { i, dest ->
            val share = if (i == destinations.lastIndex) pool - distributed
            else (pool * weights[i] / wSum).roundToLong()
            distributed += share
            addMigrants(dest, share)
        }
        for (u in units) if (outflows[u.id] > 0) removeMigrants(u, outflows[u.id])
        return pool
    }

    /** 迁入者以青壮为主。 */
    private fun addMigrants(u: NationPopulation, n: Long) {
        if (n <= 0) return
        u.addCohort(AgeCohort.CHILD, (n * 0.18).roundToLong())
        u.addCohort(AgeCohort.YOUTH, (n * 0.42).roundToLong())
        u.addCohort(AgeCohort.ADULT, (n * 0.32).roundToLong())
        u.addCohort(AgeCohort.ELDER, n - (n * 0.18).roundToLong() -
            (n * 0.42).roundToLong() - (n * 0.32).roundToLong())
    }

    private fun removeMigrants(u: NationPopulation, n: Long) {
        if (n <= 0) return
        u.addCohort(AgeCohort.CHILD, -(n * 0.18).roundToLong())
        u.addCohort(AgeCohort.YOUTH, -(n * 0.42).roundToLong())
        u.addCohort(AgeCohort.ADULT, -(n * 0.32).roundToLong())
        u.addCohort(AgeCohort.ELDER, -(n - (n * 0.18).roundToLong() -
            (n * 0.42).roundToLong() - (n * 0.32).roundToLong()))
    }

    private fun rollRandomEvent(u: NationPopulation, r: PopRng): PopEventRecord? {
        // 年概率折日：缺粮/超载→灾荒，城镇稠密→瘟疫，动荡→战争，余为水旱/丰年
        val famineP = (0.012 + max(0.0, 0.95 - u.foodRatio) * 0.25 +
            max(0.0, u.pressure - 1.0) * 0.10 - u.granaryYears * 0.02).coerceIn(0.002, 0.30)
        val plagueP = 0.008 + u.urbanRatio * 0.05
        val warP = if (u.isUnowned) 0.02 else (0.01 + max(0.0, 0.45 - u.stability) * 0.12)
        val roll = r.nextDouble()
        val kind = when {
            roll < famineP / 365 -> PopEventKind.FAMINE
            roll < (famineP + plagueP) / 365 -> PopEventKind.PLAGUE
            roll < (famineP + plagueP + warP) / 365 -> PopEventKind.WAR
            roll < (famineP + plagueP + warP + 0.03) / 365 ->
                if (r.chance(0.5)) PopEventKind.FLOOD else PopEventKind.DROUGHT
            roll < (famineP + plagueP + warP + 0.03 + 0.05) / 365 -> PopEventKind.BUMPER_HARVEST
            else -> return null
        }
        return applyEvent(u.id, kind, severity = clamp(r.range(0.25, 1.0), 0.05, 1.0))
    }

    /**
     * 施加冲击事件（也可由剧情/极端事件系统直接调用）：
     * 真扣人口、流民迁往他处、粮产与承载力数年受压、安定下降、出生率下挫。
     */
    fun applyEvent(unitId: Int, kind: PopEventKind, severity: Double): PopEventRecord {
        require(severity in 0.0..1.0)
        val u = units[unitId]
        val pop = u.population
        if (kind == PopEventKind.BUMPER_HARVEST) {
            u.harvestMul = clamp(u.harvestMul + 0.18 * severity, 0.6, 1.45)
            u.granaryYears = clamp(u.granaryYears + 0.5 * severity, 0.0, 2.5)
            u.stability = clamp(u.stability + 0.04 * severity, 0.05, 0.97)
            u.recomputeEconomy()
            return PopEventRecord(currentDay, u.id, u.name, kind, severity, 0, 0,
                "${u.name}丰年，粮产升至${u.grainOutputShi}石")
        }
        val deathFrac = when (kind) {
            PopEventKind.FAMINE -> 0.008 + 0.085 * severity * severity
            PopEventKind.WAR -> 0.004 + 0.045 * severity
            PopEventKind.PLAGUE -> 0.008 + 0.11 * severity * severity
            PopEventKind.FLOOD -> 0.002 + 0.02 * severity
            PopEventKind.DROUGHT -> 0.003 + 0.03 * severity * severity
            PopEventKind.BUMPER_HARVEST -> 0.0
        }
        val displaceFrac = when (kind) {
            PopEventKind.FAMINE -> 0.02 + 0.10 * severity
            PopEventKind.WAR -> 0.02 + 0.12 * severity
            PopEventKind.FLOOD -> 0.01 + 0.06 * severity
            else -> 0.005 * severity
        }
        val deaths = min(pop / 2, (pop * deathFrac).roundToLong())
        val displaced = min(pop / 3, (pop * displaceFrac).roundToLong())
        // 死亡按年龄权重扣，流民按青壮为主迁出并落入宽裕单位（守恒）
        val weights = doubleArrayOf(u.childPop * 2.0, u.youthPop * 0.7, u.adultPop * 0.9, u.elderPop * 3.5)
        val deathParts = allocateExact(deaths, weights)
        AgeCohort.values().forEachIndexed { i, c -> u.addCohort(c, -deathParts[i]) }
        if (displaced > 0) {
            removeMigrants(u, displaced)
            val dests = units.filter { it.id != u.id && it.pressure < 1.0 }
                .sortedByDescending { it.carryingCapacity - it.population }.take(8)
                .ifEmpty { unownedRegions.filter { it.id != u.id }.take(4) }
            if (dests.isNotEmpty()) {
                var left = displaced
                dests.forEachIndexed { i, d ->
                    val share = if (i == dests.lastIndex) left else displaced / dests.size
                    left -= share; addMigrants(d, share); d.recomputeEconomy()
                }
            } else addMigrants(u, displaced) // 无处可去则留在原地
        }
        val grainHit = when (kind) {
            PopEventKind.FAMINE, PopEventKind.DROUGHT -> 0.55
            PopEventKind.FLOOD -> 0.40; PopEventKind.WAR -> 0.35
            PopEventKind.PLAGUE -> 0.18; PopEventKind.BUMPER_HARVEST -> 0.0
        }
        val capacityHit = when (kind) {
            PopEventKind.WAR -> 0.16; PopEventKind.FAMINE -> 0.10
            PopEventKind.PLAGUE -> 0.06; PopEventKind.FLOOD -> 0.08
            PopEventKind.DROUGHT -> 0.05; PopEventKind.BUMPER_HARVEST -> 0.0
        }
        u.shockGrainMul = min(u.shockGrainMul, 1.0 - grainHit * severity)
        u.shockCapacityMul = min(u.shockCapacityMul, 1.0 - capacityHit * severity)
        u.shockYearsLeft = max(u.shockYearsLeft, 2 + (severity * 3).toInt())
        u.birthDipYearsLeft = max(u.birthDipYearsLeft, 1 + (severity * 2).toInt())
        u.granaryYears = clamp(u.granaryYears - severity * 0.8, 0.0, 2.5)
        u.stability = clamp(u.stability - severity * 0.18, 0.05, 0.97)
        u.recomputeEconomy()
        return PopEventRecord(currentDay, u.id, u.name, kind, severity, deaths, displaced,
            "${u.name}${kind.label}（烈度${"%.2f".format(severity)}）：死$deaths 人、流民$displaced 人，" +
                "粮产压至${u.grainOutputShi}石、承载力${u.carryingCapacity}")
    }

    // ------------------------------------------------------------ 实例化 / 回收 / 晋升

    fun personIdFor(unitId: Int, slot: Long): Long =
        popMixSeed(worldSeed, unitId.toLong() * 1_000_003L, slot) and Long.MAX_VALUE

    /**
     * 玩家接触统计人口 → 即时实例化个体。
     * 同 (unitId, slot) 恒为同一人：种子生成姓名/职业/家庭/性格；
     * 若曾回收留痕，再遇时恢复原身份与关系/记忆。统计层同步扣 1。
     */
    fun instantiate(
        unitId: Int, slot: Long, occupationHint: OccupationGroup? = null,
    ): InstantiatedPerson {
        val pid = personIdFor(unitId, slot)
        active[pid]?.let { return it }
        keyNpcs[pid]?.let { return it }
        check(active.size < PopulationConstants.ACTIVE_INSTANTIATED_CAP) {
            "在场实例化已达上限 ${PopulationConstants.ACTIVE_INSTANTIATED_CAP}，须先回收或晋升"
        }
        val u = units[unitId]
        check(u.population > 0) { "${u.name}统计人口已空，无人可实例化" }
        val trace = traces[pid]
        val person = if (trace != null) trace.snapshot.copy(
            memorySummary = trace.snapshot.memorySummary.toMutableList(),
        ) else generatePerson(u, slot, pid, occupationHint)
        u.addCohort(person.cohort, -1)
        u.recomputeEconomy()
        person.encounters++
        active[pid] = person
        return person
    }

    fun instantiateBatch(unitId: Int, count: Int, startSlot: Long = 0): List<InstantiatedPerson> =
        (0 until count).map { instantiate(unitId, startSlot + it) }

    private fun generatePerson(
        u: NationPopulation, slot: Long, pid: Long, hint: OccupationGroup?,
    ): InstantiatedPerson {
        val r = PopRng(pid)
        // 年龄按该国年龄组份额抽，职业按职业份额抽（与统计结构一致）
        val cohortRoll = r.nextDouble()
        var acc = 0.0; var cohort = AgeCohort.ADULT
        for (c in AgeCohort.values()) { acc += u.cohortShare(c); if (cohortRoll < acc) { cohort = c; break } }
        // 有职业提示 = 接触的是成年从业者（如进铁匠铺遇到的必是铁匠）
        val age = if (hint != null) r.rangeInt(18, 55) else when (cohort) {
            AgeCohort.CHILD -> r.rangeInt(5, 14)
            AgeCohort.YOUTH -> r.rangeInt(15, 34)
            AgeCohort.ADULT -> r.rangeInt(35, 59)
            AgeCohort.ELDER -> r.rangeInt(60, 92)
        }
        val isMale = r.chance(0.505)
        val occupation = when {
            hint != null && age >= 15 -> hint
            age < 15 -> if (r.chance(0.25)) OccupationGroup.SCHOLAR_OFFICIAL else OccupationGroup.OTHER
            else -> {
                var roll = r.nextDouble(); var picked = OccupationGroup.FARMER
                for (g in OccupationGroup.values()) {
                    roll -= u.occupationShare(g)
                    if (roll <= 0) { picked = g; break }
                }
                if (picked == OccupationGroup.OTHER) OccupationGroup.LABORER else picked
            }
        }
        val surname = r.pick(SURNAMES)
        val given = if (isMale) r.pick(GIVEN_MALE) else r.pick(GIVEN_FEMALE)
        val name = surname + given
        val courtesy = if (age >= 20 && (occupation == OccupationGroup.SCHOLAR_OFFICIAL || r.chance(0.12)))
            r.pick(COURTESY) else null
        // 家庭：户内成员种子生成（配偶/子女/父母），关系边由此成立
        val family = mutableListOf<FamilyMember>()
        val hasSpouse = age in 18..70 && r.chance(0.72)
        if (hasSpouse) family += FamilyMember(
            r.pick(SURNAMES) + r.pick(if (isMale) GIVEN_FEMALE else GIVEN_MALE),
            if (isMale) "妻" else "夫",
            clamp((age + r.rangeInt(-5, 5)).toDouble(), 16.0, 90.0).toInt(),
            if (r.chance(0.7)) "农户" else occupation.label,
        )
        val children = when {
            age < 20 -> 0; age < 35 -> r.rangeInt(0, 3)
            age < 60 -> r.rangeInt(1, 5); else -> r.rangeInt(0, 4)
        }
        repeat(children) {
            val childAge = clamp((age - r.rangeInt(19, 34)).toDouble(), 0.0, 60.0).toInt()
            family += FamilyMember(
                surname + r.pick(if (r.chance(0.5)) GIVEN_MALE else GIVEN_FEMALE),
                if (r.chance(0.5)) "子" else "女", childAge,
                if (childAge < 15) "无业老幼" else occupation.label,
            )
        }
        if (age < 55 && r.chance(0.55)) family += FamilyMember(
            surname + r.pick(GIVEN_MALE), "父", age + r.rangeInt(22, 32), "农户")
        if (age < 55 && r.chance(0.6)) family += FamilyMember(
            r.pick(SURNAMES) + r.pick(GIVEN_FEMALE), "母", age + r.rangeInt(20, 30), "农户")
        val personality = Personality(
            r.rangeInt(5, 95), r.rangeInt(5, 95), r.rangeInt(5, 95), r.rangeInt(5, 95))
        val wealth = when (occupation) {
            OccupationGroup.MERCHANT -> r.rangeInt(2, 5)
            OccupationGroup.SCHOLAR_OFFICIAL, OccupationGroup.CULTIVATOR -> r.rangeInt(2, 4)
            OccupationGroup.FARMER, OccupationGroup.ARTISAN -> r.rangeInt(1, 3)
            else -> r.rangeInt(1, 2)
        }
        val realm = when {
            occupation == OccupationGroup.CULTIVATOR ->
                if (r.chance(0.12)) "筑基" else "炼气"
            r.chance(0.001) -> "炼气（隐修）"
            else -> "凡人"
        }
        return InstantiatedPerson(
            personId = pid, unitId = u.id, unitName = u.name, slot = slot,
            name = name, courtesyName = courtesy, isMale = isMale, age = age,
            occupation = occupation, householdSize = family.size + 1, family = family,
            personality = personality, wealthTier = wealth,
            health = clamp(r.range(45.0, 100.0) - max(0, age - 55) * 0.7, 15.0, 100.0).toInt(),
            realm = realm,
        )
    }

    /** 是否值得晋升关键 NPC：关系深、旧怨重、记忆重要或多次相遇。 */
    fun shouldPromote(person: InstantiatedPerson, importance: Int = 0): Boolean =
        kotlin.math.abs(person.favorToPlayer) >= 60 || person.trustToPlayer >= 60 ||
            person.grudgeToPlayer >= 50 || person.encounters >= 8 || importance >= 30 ||
            person.memorySummary.size >= 6

    /**
     * 离开回收：个体回归统计层（+1），痕迹保留关系/记忆摘要；
     * 已晋升者不回归统计（留在详细层）。died=true 时不回归（总人口真减 1）。
     */
    fun recycle(
        personId: Long,
        favorDelta: Int = 0, trustDelta: Int = 0, grudgeDelta: Int = 0,
        memoryNote: String? = null, importance: Int = 0, died: Boolean = false,
    ): RecycleResult {
        val person = active.remove(personId) ?: keyNpcs[personId]
            ?: return RecycleResult(personId, false, traces.containsKey(personId), false,
                "此人不在场，无需回收")
        person.favorToPlayer = (person.favorToPlayer + favorDelta).coerceIn(-100, 100)
        person.trustToPlayer = (person.trustToPlayer + trustDelta).coerceIn(-100, 100)
        person.grudgeToPlayer = (person.grudgeToPlayer + grudgeDelta).coerceIn(0, 100)
        if (memoryNote != null) {
            person.memorySummary += memoryNote
            while (person.memorySummary.size > PopulationConstants.MEMORY_SUMMARY_CAP)
                person.memorySummary.removeAt(0)
        }
        val promoted = keyNpcs.containsKey(personId)
        val trace = traces.getOrPut(personId) {
            PersonTrace(personId, person.unitId, person.slot, person, currentDay)
        }
        trace.lastSeenDay = currentDay
        trace.importance += importance
        trace.promotedToKeyNpc = promoted
        trimTraces()
        val returned = !promoted && !died
        if (returned) {
            val u = units[person.unitId]
            u.addCohort(person.cohort, 1)
            u.recomputeEconomy()
        }
        return RecycleResult(
            personId, returned, traceKept = true,
            suggestPromotion = !promoted && shouldPromote(person, trace.importance),
            message = when {
                died -> "${person.name}已故，不回归统计层，痕迹保留"
                promoted -> "${person.name}为关键NPC，留在详细层，关系/记忆已更新"
                else -> "${person.name}已回收进${person.unitName}统计层，痕迹保留（相遇${person.encounters}次）"
            },
        )
    }

    /**
     * 晋升关键 NPC 名额接口：占 20,000 名额之一，转入详细层逐人模拟，
     * 不再回归统计。在场者直接晋升；已回收者凭痕迹重新抽出再晋升。
     */
    fun promoteToKeyNpc(personId: Long, reason: String): PromotionResult {
        if (keyNpcs.containsKey(personId)) return PromotionResult(
            true, personId, keyNpcs.size, PopulationConstants.KEY_NPC_CAP, "已是关键NPC")
        if (keyNpcs.size >= PopulationConstants.KEY_NPC_CAP) return PromotionResult(
            false, personId, keyNpcs.size, PopulationConstants.KEY_NPC_CAP,
            "关键NPC名额已满（${PopulationConstants.KEY_NPC_CAP}），须先淘汰低重要性者")
        val person = active.remove(personId) ?: run {
            val trace = traces[personId] ?: return PromotionResult(
                false, personId, keyNpcs.size, PopulationConstants.KEY_NPC_CAP,
                "无此人痕迹，无法晋升（须先接触实例化）")
            val u = units[trace.unitId]
            if (u.population <= 0) return PromotionResult(
                false, personId, keyNpcs.size, PopulationConstants.KEY_NPC_CAP, "原统计单位已无人")
            u.addCohort(trace.snapshot.cohort, -1); u.recomputeEconomy()
            trace.snapshot
        }
        keyNpcs[personId] = person
        traces.getOrPut(personId) {
            PersonTrace(personId, person.unitId, person.slot, person, currentDay)
        }.apply { promotedToKeyNpc = true; promotionReason = reason; lastSeenDay = currentDay }
        return PromotionResult(true, personId, keyNpcs.size, PopulationConstants.KEY_NPC_CAP,
            "${person.name}晋升关键NPC（$reason），名额 ${keyNpcs.size}/${PopulationConstants.KEY_NPC_CAP}")
    }

    fun keyNpc(personId: Long): InstantiatedPerson? = keyNpcs[personId]
    fun traceOf(personId: Long): PersonTrace? = traces[personId]

    private fun trimTraces() {
        if (traces.size <= PopulationConstants.TRACE_CAP) return
        val it = traces.entries.iterator()
        while (traces.size > PopulationConstants.TRACE_CAP && it.hasNext()) {
            val e = it.next()
            if (!e.value.promotedToKeyNpc) it.remove()
        }
    }

    companion object {
        private val NAME_CHARS = "云澜沧玄青赤白金玉天玄黄地日月星辰山川河海风雷雨雪松柏梅兰竹菊龙凤虎豹麟龟鹤鹿雁燕莺蝶花叶林森岩峰岭谷原野泽湖江淮汉唐宋明周秦楚燕赵魏韩齐鲁晋郑卫陈蔡曹许徐沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜".toList()
        private val UNOWNED_SUFFIX = listOf("原", "泽", "岭", "漠", "林", "野", "滩", "坳")
        private val SURNAMES = listOf(
            "王", "李", "张", "刘", "陈", "杨", "黄", "赵", "周", "吴", "徐", "孙", "胡", "朱", "高",
            "林", "何", "郭", "马", "罗", "梁", "宋", "郑", "谢", "韩", "唐", "冯", "于", "董", "萧",
            "程", "曹", "袁", "邓", "许", "傅", "沈", "曾", "彭", "吕", "苏", "卢", "蒋", "蔡", "贾",
            "丁", "魏", "薛", "叶", "阎", "余", "潘", "杜", "戴", "夏", "钟", "汪", "田", "任", "姜")
        private val GIVEN_MALE = listOf(
            "大牛", "二柱", "铁柱", "石头", "阿福", "长生", "有财", "满仓", "来福", "根生",
            "文远", "子谦", "明轩", "承业", "守拙", "怀瑾", "景行", "思齐", "弘毅", "致远",
            "青山", "松涛", "鹤鸣", "长风", "听澜", "临渊", "望舒", "既白", "未央", "长安",
            "三郎", "五郎", "狗剩", "栓子", "虎子", "豹子", "阿强", "阿勇", "阿杰", "阿明")
        private val GIVEN_FEMALE = listOf(
            "阿梅", "小丽", "春花", "秋菊", "冬梅", "夏荷", "秀英", "玉兰", "桂香", "桃花",
            "清婉", "若兰", "语嫣", "灵犀", "映雪", "听雨", "采薇", "扶摇", "长乐", "未晞",
            "阿珍", "阿珠", "阿玉", "阿翠", "阿红", "阿芬", "阿娟", "阿燕", "阿霞", "阿云")
        private val COURTESY = listOf(
            "子安", "伯言", "仲谋", "叔达", "季常", "明德", "怀远", "守约", "景明", "清源",
            "听松", "望云", "归朴", "抱朴", "守一", "行简", "思退", "知止", "乐天", "无咎")
    }
}

// ---------------------------------------------------------------- 分档成本

data class PopulationCostEstimate(
    val detailedCount: Int,
    val instantiatedCount: Int,
    val statisticalUnits: Int,
    val opsPerDay: Long,
    val opsPerYear: Long,
    val boundaryLines: List<String>,
)

/**
 * 模拟分档成本：几十亿人口只花百余统计单位的钱，
 * 预算全给 20,000 关键 NPC 与在场个体。ops 为粗粒度运算计数（相对量级）。
 */
object PopulationCostModel {
    const val OPS_KEY_NPC_PER_DAY = 120L // 逐人：作息/关系衰减/记忆/生死
    const val OPS_INSTANTIATED_PER_DAY = 24L * 40L // 在场逐时辰互动结算
    const val OPS_STATISTICAL_UNIT_PER_DAY = 260L // 年龄组+迁徙+事件抽签（经济月摊）
    const val OPS_STATISTICAL_UNIT_PER_YEAR_EXTRA = 900L // 丰歉/承载漂移/冲击恢复

    fun tierFor(isKeyNpc: Boolean, isInstantiated: Boolean, isUnownedUnit: Boolean): SimTier = when {
        isKeyNpc -> SimTier.KEY_DETAILED
        isInstantiated -> SimTier.INSTANTIATED
        isUnownedUnit -> SimTier.STATISTICAL_UNOWNED
        else -> SimTier.STATISTICAL_NATION
    }

    fun estimate(
        world: TextPopulationWorld,
        detailedCount: Int = PopulationConstants.KEY_NPC_CAP,
    ): PopulationCostEstimate {
        val units = world.units.size
        val perDay = detailedCount * OPS_KEY_NPC_PER_DAY +
            world.activeInstantiatedCount * OPS_INSTANTIATED_PER_DAY +
            units * OPS_STATISTICAL_UNIT_PER_DAY
        val perYear = perDay * 365 + units * OPS_STATISTICAL_UNIT_PER_YEAR_EXTRA
        return PopulationCostEstimate(
            detailedCount = detailedCount,
            instantiatedCount = world.activeInstantiatedCount,
            statisticalUnits = units,
            opsPerDay = perDay,
            opsPerYear = perYear,
            boundaryLines = SimTier.values().map { "${it.label}：${it.rule}" } + listOf(
                "边界：接触→实例化（统计-1）；离开→回收留痕（统计+1）；关系/记忆达标→晋升关键NPC（占20,000名额，不回归统计）",
                "统计层 ${world.totalPopulation()} 人只占 $units 个单位，逐人建对象为零",
            ),
        )
    }
}
