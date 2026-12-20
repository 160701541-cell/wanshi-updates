package com.wanshi.game

import kotlin.random.Random

/**
* P4.34 资源、怪物与百州世界。
*
* 世界规模（用户拍板）：本界为百州小世界，开局约 100 个国家与
* 大量无主之地并存；随发展国家分裂/新建/合并/消亡，可增至
* 数百。现有可达区域只是近处数州的郡县，远州统计模拟、
* 近州详细模拟，玩家眼界与实力解锁更多州与国家图鉴。
* 地理气候多样：平原/丘陵/山地/高原/沙漠/极寒/草原/雨林/
* 海岛/沼泽/火山/雪原，影响物产、生存与势力形态。
*
* 资源实体：矿脉（勘探/开采/枯竭/争夺/势力控制）、灵植
* （生长周期/采摘/培育/守护兽）、怪物 Boss（区域/秘境/世界，
* 掉落/刷新/组队讨伐/影响区域安危）。
*
* 跨界贸易接口：本界没有或极稀缺的资源，只能花大代价向
* 大世界势力商会购买/兑换（价格数倍、境界与关系门槛、
* 灵石与以物易物结算、跨界事件风险），为大世界扩展预留
* 数据结构（[CrossWorldMerchant]/[CrossWorldGoods]）。
*/
object Resources {

// ---------- 矿脉 ----------
data class MineDef(
val id: String, val name: String, val location: String,
val item: String, val grade: String, val reserve: Int,
val controller: String, val yieldPerDay: Int, val power: Int
)

val MINES = listOf(
MineDef("iron_liuxi", "柳溪铁矿", "山林", "铁矿石", "凡品", 900, "青河县衙", 3, 30),
MineDef("copper_qinghe", "青河铜矿", "青河县", "铜矿石", "良品", 700, "青河县衙", 2, 45),
MineDef("iron_border", "北境铁矿", "北境边塞", "铁矿石", "良品", 1600, "北境汗国", 4, 70),
MineDef("gold_linjiang", "临江金矿", "临江府", "金矿石", "珍品", 420, "临江府衙", 1, 90),
MineDef("silver_border", "雪原银矿", "北境边塞", "银矿石", "珍品", 520, "北境汗国", 1, 80),
MineDef("jade_mountain", "山中玉矿", "山中古观", "玉石原料", "珍品", 380, "无主", 1, 40),
MineDef("spirit_fair", "坊市灵石矿", "修仙坊市", "下品灵石", "灵品", 260, "青云宗", 1, 160),
MineDef("spirit_valley", "药谷灵脉", "南疆药谷", "下品灵石", "灵品", 340, "南诏", 1, 130),
MineDef("xuantie_forest", "密林玄铁矿", "山林", "玄铁", "灵品", 120, "妖族", 1, 150),
MineDef("hansui_border", "极寒寒髓矿", "北境边塞", "寒髓玉", "灵品", 90, "无主", 1, 120)
)

data class MineState(
val def: MineDef, var reserve: Int, var controller: String,
var discovered: Boolean
) {
val exhausted: Boolean get() = reserve <= 0
}

fun mines(state: GameState): List<MineState> {
ensure(state)
return MINES.map { def ->
val p = state.mineStates.firstOrNull { it.startsWith(def.id + "|")}
?.split("|")?: emptyList()
MineState(
def,
// 守恒门禁（mine增量）：储量钳制[0,初始储量]；字段存在但损坏
// fail-closed记0不回满，字段缺失（新矿/旧档）才用初始值。
p.getOrNull(1)?.let { it.toIntOrNull()?.coerceIn(0, def.reserve) ?: 0 }
?: def.reserve,
p.getOrNull(2)?.takeIf { it.isNotBlank()}?: def.controller,
p.getOrNull(3) == "1"
)
}
}

private fun saveMine(state: GameState, mine: MineState) {
val encoded = listOf(
mine.def.id, mine.reserve.coerceAtLeast(0).toString(),
mine.controller, if (mine.discovered) "1" else "0"
).joinToString("|")
val idx = state.mineStates.indexOfFirst { it.startsWith(mine.def.id + "|")}
if (idx >= 0) state.mineStates[idx] = encoded else state.mineStates.add(encoded)
}


/**
 * 储量守恒的唯一结算口径（preland-1443，line-mine 增量 rebase 到
 * line-resource 底座）：gross=min(请求量,储量)，tax 从 gross 内分，
 * net=gross-tax，储量只按 gross 扣。
 * 恒等式：reserveBefore-reserveAfter == gross == tax+net。
 * 调用方分账：tax 入集市（上限60，满仓部分退开采者，见 mineCommand），
 * 故实际恒等式为 gross == 入囊量 + 入市税量，两边都不蒸发不双记。
 * 例：储量900请求采100、矿税50% -> gross100 tax50 net50 余800。
 */
data class MineExtraction(
    val gross: Int, val tax: Int, val net: Int, val reserveAfter: Int
)

fun extractMine(reserve: Int, requestedGross: Int, taxRatePermille: Int): MineExtraction {
    val before = reserve.coerceAtLeast(0)
    val gross = requestedGross.coerceIn(0, before)
    val rate = taxRatePermille.coerceIn(0, 1000)
    var tax = gross * rate / 1000
    // 税不得吃光整批（gross=1 时开采者至少得1），税额仍计入 gross 扣储量。
    if (gross > 0) tax = tax.coerceAtMost(gross - 1)
    return MineExtraction(gross, tax, gross - tax, before - gross)
}

/**
 * 中品灵石折算成本：动态读 Money 口径，不写死数值。
 * 快照实查 Money.spiritStoneValueInLow 中品=1000（非 line-resource
 * README 所称已统一 x100），故此处=1000；line-resource 写死的 100
 * 会形成采100换中品再按1000兑现的套利口，本增量予以替换。
 * 将来全局统一 x100 时本值自动跟随，无需再改。现有灵石矿储量
 * 260/340<1000，中品实际不产出——旧白送掩盖的数值矛盾如实暴露，
 * 须扩储量或统一汇率后才恢复产出，不靠白送维持。
 */
val MID_SPIRIT_STONE_RESERVE_COST: Int =
    Money.spiritStoneValueInLow.getValue("中品灵石").toInt()

/** 灵脉再生周期（天）：仅灵石矿/灵脉涵养再生，金属矿地质储量不再生。 */
const val SPIRIT_REGEN_PERIOD_DAYS = 30L

/**
 * 矿洞真3D入口锚点契约（line-mine 增量）：渲染层据此落矿洞实体。
 * 坐标为地点局部米制（x东、north北、height高程，渲染 z=-north）。
 * 本表只是锚点数据，VillageMesh/Filament 尚未消费，未进包前不算
 * 矿洞建成，禁止拿本表或二维图冒充真3D矿洞。
 */
data class MineEntranceAnchor(
    val mineId: String, val location: String,
    val xM: Double, val northM: Double, val heightM: Double,
    val facingDeg: Double, val tunnelDepthM: Double,
    val portalWidthM: Double = 2.4, val portalHeightM: Double = 2.6,
    val supportSpacingM: Double = 1.8, val interactRadiusM: Double = 3.0
)

val MINE_ENTRANCE_ANCHORS = listOf(
    MineEntranceAnchor("iron_liuxi", "山林", -38.0, 42.0, 6.0, 135.0, 60.0),
    MineEntranceAnchor("copper_qinghe", "青河县", -64.0, -18.0, 3.0, 90.0, 55.0),
    MineEntranceAnchor("iron_border", "北境边塞", -70.0, 30.0, 8.0, 120.0, 80.0),
    MineEntranceAnchor("gold_linjiang", "临江府", 58.0, -44.0, 4.0, 270.0, 70.0),
    MineEntranceAnchor("silver_border", "北境边塞", 40.0, 85.0, 10.0, 200.0, 75.0),
    MineEntranceAnchor("jade_mountain", "山中古观", -30.0, 66.0, 14.0, 160.0, 45.0),
    MineEntranceAnchor("spirit_fair", "修仙坊市", 72.0, 38.0, 5.0, 240.0, 50.0),
    MineEntranceAnchor("spirit_valley", "南疆药谷", -52.0, 58.0, 7.0, 140.0, 50.0),
    MineEntranceAnchor("xuantie_forest", "山林", 55.0, 78.0, 9.0, 210.0, 90.0),
    MineEntranceAnchor("hansui_border", "北境边塞", 95.0, -35.0, 6.0, 300.0, 65.0)
)

/** 锚点状态供渲染层分型：未勘探不显形、可开采显矿洞、枯竭显废洞（不消失）。 */
fun mineAnchorState(state: GameState, anchor: MineEntranceAnchor): String {
    val mine = mines(state).firstOrNull { it.def.id == anchor.mineId }
        ?: return "未勘探"
    return when {
        !mine.discovered -> "未勘探"
        mine.exhausted -> "枯竭废洞"
        else -> "可开采"
    }
}

/**
 * 矿脉生成约束（resource-patch-0022）：纯校验，不读地形、不改状态。
 * 阈值承 dispatch-2355/2358：距聚落中心 >=80m、不在河/路 10m 内、
 * 坡度 15..45 度（太缓无矿壁、太陡不可达）。调用方须传地形实测距离；
 * 现有 10 锚点为手置局部坐标、原点是否聚落中心未核实，不回溯套用。
 * 返回违规清单，空=可生成；NaN/负数 fail-closed 记违规。
 * 新种子矿生成器必须先过此门禁再落点，禁止绕过直写 MINES。
 */
fun minePlacementViolations(
    distToSettlementM: Double, distToRiverM: Double,
    distToRoadM: Double, slopeDeg: Double
): List<String> {
    val v = mutableListOf<String>()
    if (!(distToSettlementM >= 80.0)) v += "距聚落" + distToSettlementM + "m<80m"
    if (!(distToRiverM >= 10.0)) v += "距河" + distToRiverM + "m<10m"
    if (!(distToRoadM >= 10.0)) v += "距路" + distToRoadM + "m<10m"
    if (!(slopeDeg in 15.0..45.0)) v += "坡度" + slopeDeg + "度不在15..45"
    return v
}

/**
 * 矿脉规模匹配（resource-patch-0022）：品阶决定日产与可采寿命
 * （寿命=储量/日产，游戏日）。凡/良走量、珍/灵走稀缺，防新矿
 * 储量日产乱配（如灵品日产 5 份冲垮灵石锚、凡品寿命 10 日即枯竭）。
 * 区间含现有 10 矿实测并留余量；灵石计价锚（Money x100）不在此碰。
 */
fun mineScaleViolations(def: MineDef): List<String> {
    val (yieldRange, lifeRange) = when (def.grade) {
        "凡品", "良品" -> (2..5) to (150..700)
        "珍品" -> (1..2) to (200..700)
        "灵品" -> (1..1) to (60..450)
        else -> return listOf("未知品阶" + def.grade)
    }
    val v = mutableListOf<String>()
    if (def.yieldPerDay !in yieldRange) {
        v += def.grade + "日产" + def.yieldPerDay + "份不在" + yieldRange
    }
    if (def.reserve <= 0) {
        v += "储量" + def.reserve + "份<=0"
    } else if (def.yieldPerDay > 0) {
        val lifeDays = def.reserve / def.yieldPerDay
        if (lifeDays !in lifeRange) {
            v += def.grade + "可采寿命" + lifeDays + "日不在" + lifeRange
        }
    }
    return v
}

// ---------- 灵植 ----------
data class PlantDef(
val id: String, val name: String, val location: String,
val item: String, val grade: String, val cycleDays: Int,
val guardian: String, val guardianPower: Int
)

val PLANTS = listOf(
PlantDef("lingzhi", "千年灵芝", "山林", "灵芝", "珍品", 90, "守芝灵猿", 60),
PlantDef("renshen", "百年老参", "南疆药谷", "人参", "珍品", 120, "守参毒蟒", 80),
PlantDef("heshouwu", "何首乌藤", "山林", "何首乌", "良品", 60, "林间野猪王", 35),
PlantDef("lingcao", "低阶灵草圃", "修仙坊市", "低阶灵草", "灵品", 45, "坊市巡守", 70),
PlantDef("ninglu", "凝露花", "南疆药谷", "凝露花", "灵品", 75, "守花蝶妖", 95),
PlantDef("chiyang", "赤阳参", "山中古观", "赤阳参", "灵品", 180, "守参火狐", 140),
PlantDef("xuelian", "雪莲", "北境边塞", "凝露花", "灵品", 150, "雪原巨狼", 120),
PlantDef("longxian", "龙涎草", "东海渔港", "低阶灵草", "灵品", 100, "潮汐小蛟", 110)
)

data class PlantState(
val def: PlantDef, var growth: Int, var guardianAlive: Boolean,
var cultivated: Int
) {
val mature: Boolean get() = growth >= 100
}

fun plants(state: GameState): List<PlantState> {
ensure(state)
return PLANTS.map { def ->
val p = state.plantStates.firstOrNull { it.startsWith(def.id + "|")}
?.split("|")?: emptyList()
PlantState(
def,
(p.getOrNull(1)?.toIntOrNull()?: 55).coerceIn(0, 100),
p.getOrNull(2)!= "0",
(p.getOrNull(3)?.toIntOrNull()?: 0).coerceIn(0, 5)
)
}
}

private fun savePlant(state: GameState, plant: PlantState) {
val encoded = listOf(
plant.def.id, plant.growth.coerceIn(0, 100).toString(),
if (plant.guardianAlive) "1" else "0",
plant.cultivated.coerceIn(0, 5).toString()
).joinToString("|")
val idx = state.plantStates.indexOfFirst { it.startsWith(plant.def.id + "|")}
if (idx >= 0) state.plantStates[idx] = encoded else state.plantStates.add(encoded)
}

// ---------- Boss ----------
data class BossDef(
val id: String, val name: String, val kind: String,
val location: String, val realm: String, val grade: String,
val power: Int, val respawnDays: Int, val drops: List<String>,
val silver: Int
)

val BOSSES = listOf(
BossDef("bear_king", "黑风熊王", "区域Boss", "山林", "聚灵", "珍品", 70, 14,
listOf("兽皮", "兽骨", "妖丹"), 120),
BossDef("wolf_king", "雪原巨狼王", "区域Boss", "北境边塞", "凝丹", "珍品", 130, 21,
listOf("兽皮", "妖丹", "寒髓玉"), 300),
BossDef("spider_queen", "瘴毒蛛后", "区域Boss", "南疆药谷", "凝丹", "珍品", 125, 21,
listOf("人参", "妖丹", "凝露花"), 280),
BossDef("tide_dragon", "潮汐蛟", "区域Boss", "东海渔港", "化形", "灵品", 190, 30,
listOf("珍珠", "妖丹", "下品灵石"), 600),
BossDef("tomb_general", "古战场亡将", "秘境Boss", "山中古观", "化形", "灵品", 210, 45,
listOf("玄铁", "星纹砂", "中品灵石"), 800),
BossDef("herb_beast", "灵药谷守药兽", "秘境Boss", "南疆药谷", "凝丹", "灵品", 160, 35,
listOf("赤阳参", "灵芝", "妖丹"), 500),
BossDef("mine_devourer", "噬矿地龙", "区域Boss", "青河县", "凝丹", "珍品", 145, 28,
listOf("金矿石", "玄铁", "妖丹"), 450),
BossDef("thunder_dragon", "九天雷蛟", "世界Boss", "临江府", "妖婴", "棱彩", 420, 90,
listOf("中品灵石", "星纹砂", "灵兽内丹"), 3000),
BossDef("chaos_beast", "混沌兽王", "世界Boss", "修仙坊市", "妖尊", "棱彩", 650, 180,
listOf("上品灵石", "灵兽内丹", "星纹砂"), 8000)
)

data class BossState(
val def: BossDef, var alive: Boolean, var respawnDay: Long,
var kills: Int, var threat: Int
)

fun bosses(state: GameState): List<BossState> {
ensure(state)
return BOSSES.map { def ->
val p = state.bossStates.firstOrNull { it.startsWith(def.id + "|")}
?.split("|")?: emptyList()
BossState(
def, p.getOrNull(1)!= "0",
p.getOrNull(2)?.toLongOrNull()?: -1,
p.getOrNull(3)?.toIntOrNull()?: 0,
(p.getOrNull(4)?.toIntOrNull()?: 20).coerceIn(0, 100)
)
}
}

private fun saveBoss(state: GameState, boss: BossState) {
val encoded = listOf(
boss.def.id, if (boss.alive) "1" else "0",
boss.respawnDay.toString(), boss.kills.toString(),
boss.threat.coerceIn(0, 100).toString()
).joinToString("|")
val idx = state.bossStates.indexOfFirst { it.startsWith(boss.def.id + "|")}
if (idx >= 0) state.bossStates[idx] = encoded else state.bossStates.add(encoded)
}

// ---------- 百州与国家 ----------
val GEOGRAPHIES = listOf(
"平原", "丘陵", "山地", "高原", "沙漠", "极寒雪原",
"草原", "雨林", "海岛", "沼泽", "火山地带", "河谷"
)
val CLIMATES = listOf(
"温润", "干旱", "严寒", "湿热", "四季分明", "终年多雨", "昼夜温差大"
)
val SPECIALTIES = listOf(
"粮食", "铁矿", "铜矿", "金矿", "灵石矿", "药材", "灵植", "马匹",
"皮货", "珍珠", "盐铁", "丝绸", "茶叶", "木材", "妖兽材料", "海产"
)

data class Province(
val index: Int, val name: String, val geography: String,
val climate: String, val specialty: String, val unclaimed: Int
)

private val PROVINCE_HEADS = listOf(
"云", "沧", "澜", "岳", "岚", "朔", "漠", "泽", "澜", "衡",
"荆", "扬", "雍", "梁", "兖", "青", "徐", "冀", "幽", "并",
"益", "交", "广", "宁", "肃", "凉", "秦", "陇", "河", "江",
"淮", "汉", "湘", "赣", "闽", "越", "吴", "楚", "蜀", "滇",
"黔", "桂", "琼", "辽", "燕", "赵", "魏", "韩", "齐", "鲁"
)

/** 百州：确定性生成，近州详细、远州统计。 */
val PROVINCES: List<Province> = (0 until 100).map { i ->
val rng = Random(9100 + i * 37)
Province(
i,
PROVINCE_HEADS[i % PROVINCE_HEADS.size] +
listOf("州", "原", "泽", "岭", "海", "漠", "川", "郡")[i / 50 + (i % 3)] +
if (i >= 50) "外" else "",
GEOGRAPHIES[rng.nextInt(GEOGRAPHIES.size)],
CLIMATES[rng.nextInt(CLIMATES.size)],
SPECIALTIES[rng.nextInt(SPECIALTIES.size)],
15 + rng.nextInt(60)
)
}

val REGIMES = listOf(
"君主集权", "部族联盟", "宗门共治", "商会自治", "军阀割据",
"城邦议会", "神权祭司", "贵族分封", "修士治国", "游牧汗国"
)
val COUNTRY_TIERS = listOf("大国", "王国", "小国", "城邦", "部落")

data class CountryState(
val id: String, var name: String, var tier: String,
var province: Int, var regime: String, var prosperity: Int,
var security: Int, var power: Int, var alive: Boolean,
var relation: Int
)

private fun generatedCountry(i: Int): CountryState {
val rng = Random(42000 + i * 131)
val tier = when {
i < 6 -> "大国"; i < 26 -> "王国"; i < 62 -> "小国"
i < 84 -> "城邦"; else -> "部落"
}
val suffix = when (tier) {
"大国" -> listOf("帝国", "皇朝", "大国")[rng.nextInt(3)]
"王国" -> "王国"; "小国" -> "国"; "城邦" -> "城邦"; else -> "部落"
}
return CountryState(
"c$i",
PROVINCE_HEADS[rng.nextInt(PROVINCE_HEADS.size)] +
listOf("安", "宁", "昭", "晟", "澜", "朔", "岳", "泽", "衡", "沧")[rng.nextInt(10)] + suffix,
tier, rng.nextInt(100), REGIMES[rng.nextInt(REGIMES.size)],
25 + rng.nextInt(65), 20 + rng.nextInt(70),
when (tier) {
"大国" -> 700 + rng.nextInt(500); "王国" -> 350 + rng.nextInt(350)
"小国" -> 150 + rng.nextInt(200); "城邦" -> 70 + rng.nextInt(120)
else -> 40 + rng.nextInt(90)
},
true, rng.nextInt(-30, 31)
)
}

/** 开局约100国：5个近处详细种子 + 95个远处统计国家。 */
fun countries(state: GameState): List<CountryState> {
ensure(state)
return state.worldCountries.mapNotNull { raw ->
val p = raw.split("|")
if (p.size < 10) null else CountryState(
p[0], p[1], p[2], p[3].toIntOrNull()?: 0, p[4],
p[5].toIntOrNull()?: 50, p[6].toIntOrNull()?: 50,
p[7].toIntOrNull()?: 100, p[8] == "1",
p[9].toIntOrNull()?: 0
)
}
}

private fun saveCountries(state: GameState, list: List<CountryState>) {
state.worldCountries.clear()
list.forEach { c ->
state.worldCountries.add(listOf(
c.id, c.name, c.tier, c.province.toString(), c.regime,
c.prosperity.coerceIn(0, 100).toString(),
c.security.coerceIn(0, 100).toString(),
c.power.coerceAtLeast(0).toString(),
if (c.alive) "1" else "0",
c.relation.coerceIn(-100, 100).toString()
).joinToString("|"))
}
}

fun ensure(state: GameState) {
MINES.forEach { def ->
if (mineScaleViolations(def).isNotEmpty()) return@forEach
if (state.mineStates.none { it.startsWith(def.id + "|") }) {
saveMine(state, MineState(def, def.reserve, def.controller, false))
}
}
if (state.plantStates.isEmpty()) {
PLANTS.forEachIndexed { i, def ->
savePlant(state, PlantState(def, 35 + (i * 17) % 60, true, 0))
}
}
if (state.bossStates.isEmpty()) {
BOSSES.forEach { saveBoss(state, BossState(it, true, -1, 0, 20))}
}
if (state.worldCountries.isEmpty()) {
val seeds = Nations.SEEDS.mapIndexed { i, seed ->
CountryState(
"seed_" + seed.id, seed.name,
if (i == 0) "大国" else "王国", i, seed.regime,
seed.prosperity, seed.security, 900 - i * 120, true, 0
)
}
saveCountries(state, seeds + (0 until 95).map { generatedCountry(it)})
}
}

// ---------- 跨界贸易接口 ----------
data class CrossWorldMerchant(
val id: String, val name: String, val faction: String,
val minRealm: Int, val markup: Int, val note: String
)

val CROSS_MERCHANTS = listOf(
CrossWorldMerchant("tianji", "天机商会", "大世界·天机阁", 2, 4,
"跨界商队经传送阵往来，只认灵石与稀有材料"),
CrossWorldMerchant("wanjie", "万界楼", "大世界·万界盟", 3, 6,
"什么都卖，什么都收，价高但货真"),
CrossWorldMerchant("xinghai", "星海商队", "大世界·星海族", 4, 8,
"星海航线商队，带来本界绝无之物")
)

/** 本界没有/极稀缺、须向大世界购买的资源。C5：灵石价按下品计且须使最低商会成交价（HEAD 商会 markup 最低 4，成交=表价*4/4）>= Money 当量：上品成交 20000>=当量10000、极品 2000000>=1000000，拆卖倍率<=0.5。 */
val CROSS_GOODS = listOf(
Triple("上品灵石", 20000, "本界矿脉几乎不出"),
Triple("极品灵石", 2000000, "本界绝无，渡劫至宝"),
Triple("星纹砂", 800, "星陨地才有，本界极稀"),
Triple("寒髓玉", 600, "极寒矿脉偶得"),
Triple("赤阳参", 900, "秘境偶得，跨界常备"),
Triple("灵兽内丹", 1500, "高阶灵兽本界罕见")
)

fun isResourceCommand(input: String): Boolean =
listOf(
"矿脉", "勘探", "开采", "采矿", "挖矿", "争夺矿", "占领矿",
"灵植", "采摘", "培育灵", "守护兽", "Boss", "boss", "怪物",
"讨伐", "组队讨伐", "世界Boss", "百州", "国家图鉴", "无主之地",
"世界地图", "跨界", "大世界商", "万界楼", "天机商会"
).any { input.contains(it)}

private fun playerPower(state: GameState, team: Boolean): Int {
var power = 20 + state.cultivation / 8 + state.martialPower / 6 +
state.bodyPower / 6 + state.realmBreakthroughs * 45 +
state.artifactTier.coerceAtLeast(0) * 18 + state.guardCount * 9 +
if (state.petBeast.isNotBlank()) state.petBond / 3 else 0
if (team) {
power += state.armyUnits.size * 14 +
if (state.sectId.isNotBlank() || state.fiveSectId.isNotBlank()) 45 else 0 +
state.guardCount * 6
}
return power
}

private fun addItem(state: GameState, item: String, amount: Int) {
if (amount > 0) {
val current = (state.inventory[item]?: 0).coerceAtLeast(0)
state.inventory[item] =
(current.toLong() + amount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
}

/** 集市单品库存上限：满仓时产出留在源头（矿脉储量/植株），不凭空消失也不无限堆积。 */
const val MARKET_STOCK_CAP = 60

/** 向集市入账，返回实际入账量（受上限约束，余量由调用方留在源头）。 */
private fun addToMarket(state: GameState, item: String, amount: Int): Int {
if (amount <= 0) return 0
val current = (state.marketStock[item]?: 0).coerceAtLeast(0)
val added = minOf(amount, (MARKET_STOCK_CAP - current).coerceAtLeast(0))
if (added > 0) state.marketStock[item] = current + added
return added
}

fun command(state: GameState, input: String, seed: Int): ActionOutcome {
ensure(state)
val rng = Random(seed + 3407)
return when {
input.contains("跨界") || input.contains("大世界商") ||
input.contains("万界楼") || input.contains("天机商会") ->
crossWorld(state, input, rng)
input.contains("百州") || input.contains("国家图鉴") ||
input.contains("无主之地") || input.contains("世界地图") ->
worldOverview(state, input)
input.contains("讨伐") || input.contains("Boss") ||
input.contains("boss") || input.contains("怪物") ->
bossCommand(state, input, rng)
input.contains("灵植") || input.contains("采摘") ||
input.contains("培育灵") || input.contains("守护兽") ->
plantCommand(state, input, rng)
else -> mineCommand(state, input, rng)
}
}

private fun mineCommand(state: GameState, input: String, rng: Random): ActionOutcome {
val local = mines(state).filter { it.def.location == state.location}
if (input.contains("矿脉") &&!input.contains("勘探") &&
!input.contains("开采") &&!input.contains("争夺") &&!input.contains("占领")) {
val known = mines(state).filter { it.discovered}
val text = buildString {
append("近处详细、远处统计。已勘探矿脉：\n")
if (known.isEmpty()) append("尚无。前往山林、北境边塞、修仙坊市等地输入「勘探矿脉」。\n")
known.forEach {
append("·").append(it.def.name).append("（").append(it.def.location)
.append("·").append(it.def.grade).append("·产").append(it.def.item)
.append("）储量").append(it.reserve).append("，控制：")
.append(it.controller).append("\n")
}
append("百州矿脉星罗棋布，势力争夺不断；无主矿脉是崛起机会。")
}
return ActionOutcome(text, 10, true)
}
if (local.isEmpty()) {
return ActionOutcome(
"此地无已知矿脉。铁铜金矿多在山林、青河县、北境边塞、临江府；" +
"灵石矿在修仙坊市与南疆药谷。", 0, false)
}
if (input.contains("勘探")) {
var found = 0
local.forEach {
if (!it.discovered && rng.nextInt(100) < 55 + state.herbalism / 4 +
state.realmBreakthroughs * 8) {
it.discovered = true; saveMine(state, it); found++
}
}
val names = local.filter { it.discovered}.joinToString("、") {
it.def.name + "（产" + it.def.item + "·储量" + it.reserve +
"·" + it.controller + "控制）"
}
return ActionOutcome(
if (found > 0) "勘探有所得：$names。输入「开采矿脉」开采、「争夺矿脉」夺取控制权。"
else if (names.isNotBlank()) "此地矿脉已明：$names。"
else "勘探半日未寻到矿眼，提升药学/境界或换地再试。",
120, found > 0 || names.isNotBlank(), -14)
}
val mine = local.firstOrNull { it.discovered}
?: return ActionOutcome("尚未勘探到矿眼，先输入「勘探矿脉」。", 10, false)
if (input.contains("争夺") || input.contains("占领")) {
if (mine.controller == "玩家势力") {
return ActionOutcome(mine.def.name + "已在你控制之下，每日产出入账。", 10, true)
}
val power = playerPower(state, team = true)
return if (power + rng.nextInt(40) >= mine.def.power) {
val old = mine.controller
mine.controller = "玩家势力"; saveMine(state, mine)
state.hazardSectWar = (state.hazardSectWar + 4).coerceAtMost(100)
state.journal.add(0, "夺下" + mine.def.name + "，原控制方：" + old)
ActionOutcome(
"一番争夺，你夺下" + mine.def.name + "（原属" + old +
"）。矿脉每日产出归你，但原主与邻近势力不会善罢甘休，宗门大战隐患上升。",
240, true, -30)
} else {
state.health = (state.health - 12).coerceAtLeast(1) // 争夺失败负伤退走保命, 不变相判死(同Combat败退铁律)
ActionOutcome(
"争夺" + mine.def.name + "失败，对方守卫森严（需战力约" +
mine.def.power + "，你约" + power + "）。你负伤退走，招兵买马/提升境界再来。",
240, false, -30)
}
}
// 开采
if (mine.exhausted) {
return ActionOutcome(mine.def.name + "储量枯竭，需等新矿眼发现或去他处。", 30, false)
}
if (state.stamina < 20) return ActionOutcome("体力不足，先休息再开采。", 0, false)
// 唯一口径 extractMine（mine增量）+ 税入市上限60（resource底座）：
 // gross == 入囊 + 入市税；集市满仓的税额退开采者，不蒸发不双记。
val foreign = mine.controller != "玩家势力" && mine.controller != "无主"
val ex = extractMine(
    mine.reserve, mine.def.yieldPerDay + rng.nextInt(2),
    if (foreign) 500 else 0
)
if (ex.gross <= 0) {
    return ActionOutcome(mine.def.name + "储量枯竭，需等新矿眼发现或去他处。", 30, false)
}
val taxToMarket = addToMarket(state, mine.def.item, ex.tax)
val yield = ex.net + (ex.tax - taxToMarket)
var note = if (taxToMarket > 0) {
    "（" + mine.controller + "抽走" + taxToMarket + "份矿税入市，夺下矿脉可全得）"
} else ""
mine.reserve = ex.reserveAfter
addItem(state, mine.def.item, yield)
// 富矿意外：中品按 Money 现行口径折储量（见 MID_SPIRIT_STONE_RESERVE_COST），
// 储量不足不产出；禁止写死100与 Money 的1000形成套利。
if (mine.def.item == "下品灵石" &&
    mine.reserve >= MID_SPIRIT_STONE_RESERVE_COST && rng.nextInt(100) < 6) {
    mine.reserve -= MID_SPIRIT_STONE_RESERVE_COST
    addItem(state, "中品灵石", 1)
    note += "，深处采到一枚中品灵石（折耗储量" +
        MID_SPIRIT_STONE_RESERVE_COST + "）！"
}
saveMine(state, mine)
return ActionOutcome(
"开采" + mine.def.name + "，得" + mine.def.item + "×" + yield + note +
"。储量余" + mine.reserve + if (mine.exhausted) "，矿脉枯竭。" else "。",
180, true, -22)
}

private fun plantCommand(state: GameState, input: String, rng: Random): ActionOutcome {
val local = plants(state).filter { it.def.location == state.location}
if (input.contains("灵植") &&!input.contains("采摘") &&!input.contains("培育")) {
val text = buildString {
append("灵芝、人参等按生长周期成熟，守护兽守药，采摘有险、培育可加速。\n")
plants(state).filter { it.def.location == state.location}
.forEach {
append("·").append(it.def.name).append("（").append(it.def.grade)
.append("）生长").append(it.growth).append("%")
.append(if (it.mature) "·已成熟" else "·未熟")
.append("，守护：").append(it.def.guardian)
.append(if (it.guardianAlive) "" else "（已除）").append("\n")
}
if (local.isEmpty()) append("此地无灵植。山林有灵芝何首乌，南疆药谷有人参凝露花，北境有雪莲。")
}
return ActionOutcome(text, 10, true)
}
val plant = local.firstOrNull { input.contains(it.def.name) || input.contains(it.def.item)}
?: local.firstOrNull()
?: return ActionOutcome("此地无灵植可采。去山林、南疆药谷、北境边塞等地。", 10, false)
if (input.contains("培育")) {
if (state.silver < 30) return ActionOutcome("培育需30两银置办灵土药液，银两不足。", 10, false)
state.silver -= 30
plant.cultivated = (plant.cultivated + 1).coerceAtMost(5)
plant.growth = (plant.growth + 12 + state.herbalism / 10).coerceAtMost(100)
savePlant(state, plant)
return ActionOutcome(
"你以灵土药液培育" + plant.def.name + "，生长至" + plant.growth +
"%（培育等级" + plant.cultivated + "，周期缩短）。", 120, true, -12)
}
// 采摘：守护兽拦截
if (plant.guardianAlive) {
val power = playerPower(state, team = false)
if (power + rng.nextInt(35) < plant.def.guardianPower) {
state.health = (state.health - 10).coerceAtLeast(1) // 守护兽不敌被逼退保命, 不变相判死(同Combat败退铁律)
return ActionOutcome(
plant.def.guardian + "守在" + plant.def.name + "旁，你不敌被逼退负伤" +
"（需战力约" + plant.def.guardianPower + "，你约" + power + "）。",
90, false, -18)
}
plant.guardianAlive = false
addItem(state, "妖丹", 1)
}
if (!plant.mature) {
val partial = if (plant.growth >= 70) 1 else 0
if (partial > 0) {
addItem(state, plant.def.item, 1)
plant.growth = 20; savePlant(state, plant)
return ActionOutcome(
plant.def.name + "未完全成熟，强采得" + plant.def.item +
"×1，药性打折，植株需重新生长。等成熟（100%）采摘最佳。",
90, true, -14)
}
savePlant(state, plant)
return ActionOutcome(
plant.def.name + "生长仅" + plant.growth + "%，现在采摘等于毁药。培育或等它成熟。",
30, false)
}
val amount = 1 + plant.cultivated / 2 + if (rng.nextInt(100) < 25) 1 else 0
addItem(state, plant.def.item, amount)
plant.growth = 10; savePlant(state, plant)
state.herbalism += 1
return ActionOutcome(
"采得成熟" + plant.def.name + "，得" + plant.def.item + "×" + amount +
"。植株留根，约" + plant.def.cycleDays + "日后再生，守护兽亦会重新聚来。",
120, true, -16)
}

private fun bossCommand(state: GameState, input: String, rng: Random): ActionOutcome {
val team = input.contains("组队")
if (!input.contains("讨伐")) {
val visible = bosses(state).filter {
it.def.kind!= "世界Boss" || state.realmBreakthroughs >= 2
}
val text = buildString {
append("区域/秘境/世界三级，刷新有期，威胁区域安危。\n")
visible.forEach {
append("·").append(it.def.name).append("（").append(it.def.kind)
.append("·").append(it.def.location).append("·").append(it.def.realm)
.append("·").append(it.def.grade).append("）")
.append(if (it.alive) "威胁" + it.threat else "已讨伐，待刷新")
.append("，掉落：").append(it.def.drops.joinToString("/")).append("\n")
}
if (state.realmBreakthroughs < 2) append("世界Boss气息太盛，筑基后方能感知。")
append("\n前往其地输入「讨伐」或「组队讨伐」（护卫/军队/宗门助战）。")
}
return ActionOutcome(text, 10, true)
}
val boss = bosses(state).firstOrNull {
it.def.location == state.location && it.alive &&
(input.contains(it.def.name) || true)
}?: return ActionOutcome(
"此地无存活Boss。看「怪物」谱系前往其栖息地，或等刷新。", 10, false)
if (boss.def.kind == "世界Boss" &&!team) {
return ActionOutcome(
boss.def.name + "是世界Boss，单人讨伐等于送死。带护卫军队输入「组队讨伐」。", 10, false)
}
val power = playerPower(state, team)
val roll = power + rng.nextInt(60) - boss.def.power
return if (roll >= 0) {
boss.alive = false; boss.kills++
boss.respawnDay = Relationships.absoluteDay(state) + boss.def.respawnDays
boss.threat = 0; saveBoss(state, boss)
boss.def.drops.forEach { addItem(state, it, 1)}
state.silver += boss.def.silver
state.combatWins++
state.townSecurity = (state.townSecurity + 6).coerceAtMost(100)
state.hazardForest = (state.hazardForest - 6).coerceAtLeast(0)
state.reputation = (state.reputation + 4).coerceAtMost(100)
state.journal.add(0, "斩" + boss.def.name + "于" + boss.def.location)
ActionOutcome(
(if (team) "组队" else "") + "讨伐" + boss.def.name + "成功！" +
"掉落" + boss.def.drops.joinToString("、") + "，银两+" + boss.def.silver +
"，区域安危回升，名声远播。约" + boss.def.respawnDays + "日后或有新王聚生。",
240, true, -35)
} else {
state.health = (state.health - 18).coerceAtLeast(1) // 败退负伤逃回保命, 不变相判死(同Combat败退铁律)
state.combatLosses++
boss.threat = (boss.threat + 5).coerceAtMost(100); saveBoss(state, boss)
ActionOutcome(
"讨伐" + boss.def.name + "败退（需战力约" + boss.def.power +
"，你" + (if (team) "队伍" else "") + "约" + power +
"）。你负伤逃回，它愈发凶狂。提升境界、法宝、护卫军队再来。",
240, false, -35)
}
}

private fun worldOverview(state: GameState, input: String): ActionOutcome {
val list = countries(state).filter { it.alive}
val horizon = when {
state.realmBreakthroughs >= 4 -> 100
state.realmBreakthroughs >= 3 -> 60
state.realmBreakthroughs >= 2 -> 35
state.realmBreakthroughs >= 1 -> 18
else -> 8
}
val unclaimedTotal = PROVINCES.sumOf { it.unclaimed}
val text = buildString {
append("本界百州，开局约100国，现存").append(list.size)
.append("国（大国").append(list.count { it.tier == "大国"})
.append("、王国").append(list.count { it.tier == "王国"})
.append("、小国").append(list.count { it.tier == "小国"})
.append("、城邦").append(list.count { it.tier == "城邦"})
.append("、部落").append(list.count { it.tier == "部落"})
.append("），无主之地约占").append(unclaimedTotal / 100)
.append("%。地图分层：县→州→百州→大世界。\n")
append("你的眼界可知").append(horizon).append("州。近州详细、远州统计。\n")
PROVINCES.take(minOf(horizon, 12)).forEach {
append("·").append(it.name).append("：").append(it.geography)
.append("/").append(it.climate).append("，特产").append(it.specialty)
.append("，无主地").append(it.unclaimed).append("%\n")
}
append("国家图鉴（眼界内）：\n")
list.sortedByDescending { it.power}.take(minOf(horizon, 15)).forEach {
append("·").append(it.name).append("（").append(it.tier).append("·")
.append(it.regime).append("·").append(PROVINCES[it.province].name)
.append("）繁荣").append(it.prosperity).append(" 治安")
.append(it.security).append(" 国力").append(it.power).append("\n")
}
append("各国自主发展、扩张争夺无主地、分裂新建消亡；玩家可占地建村建国、投靠、贸易、趁乱崛起，机会窗口随演进变化。")
}
return ActionOutcome(text, 15, true)
}

private fun crossWorld(state: GameState, input: String, rng: Random): ActionOutcome {
val merchant = CROSS_MERCHANTS.firstOrNull { input.contains(it.name)}
?: CROSS_MERCHANTS.first()
val goods = CROSS_GOODS.firstOrNull { input.contains(it.first)}
if (goods == null) {
val text = buildString {
append("本界是百州小世界，有些资源本界没有或极稀缺，")
.append("只能花大代价向大世界势力购买/兑换。\n")
CROSS_MERCHANTS.forEach {
append("·").append(it.name).append("（").append(it.faction)
.append("）需境界层级").append(it.minRealm)
.append("，价格约本界").append(it.markup).append("倍。")
.append(it.note).append("\n")
}
append("稀缺货单（下品灵石结算，可用稀有材料以物易物抵价）：\n")
CROSS_GOODS.forEach {
append("·").append(it.first).append(" 约")
.append(it.second * merchant.markup / 4).append("下品灵石（")
.append(it.third).append("）\n")
}
append("输入如「跨界购买上品灵石」。跨界交易有风险：商队遇袭、传送波动、强买强卖。")
}
return ActionOutcome(text, 15, true)
}
if (state.realmBreakthroughs < merchant.minRealm) {
return ActionOutcome(
merchant.name + "看都不看你一眼：境界层级需" + merchant.minRealm +
"（你" + state.realmBreakthroughs + "）。大世界势力只与强者或大势力交易，" +
"先提升境界或借宗门/国家关系引荐。", 15, false)
}
if (state.location!= "修仙坊市" && state.location!= "临江府") {
return ActionOutcome(
"跨界商队只在修仙坊市与临江府的传送阵停靠，先前往该地。", 10, false)
}
val price = goods.second * merchant.markup / 4
val stones = state.inventory["下品灵石"]?: 0
// C5 以物易物只收灵石计价材料：星纹砂跨界价 800 下品同单位可抵；
// 妖丹240/玄铁450 是目录银价，按下品抵价放大 100000 倍，禁止入表。
val barterItems = listOf("星纹砂" to 800)
var barterValue = 0
val used = mutableListOf<Pair<String, Int>>()
if (stones < price) {
for ((item, value) in barterItems) {
var have = state.inventory[item]?: 0
while (have > 0 && stones + barterValue < price) {
have--; barterValue += value
val idx = used.indexOfFirst { it.first == item}
if (idx >= 0) used[idx] = item to used[idx].second + 1
else used.add(item to 1)
}
}
}
if (stones + barterValue < price) {
return ActionOutcome(
goods.first + "需约" + price + "下品灵石（你有" + stones +
"，可抵价材料约" + barterValue + "）。本界没有的东西，代价就是大。" +
"攒灵石、备星纹砂再来。", 15, false)
}
// 跨界事件风险
if (rng.nextInt(100) < 12) {
return ActionOutcome(
"传送阵波动，跨界商队迟迟未至，交易取消，灵石未扣。改日再来。", 60, false)
}
val payStones = minOf(stones, price)
state.inventory["下品灵石"] = stones - payStones
used.forEach {
state.inventory[it.first] = (state.inventory[it.first]?: 0) - it.second
}
// 以物易物不可分割造成的溢付由商会以下品灵石找零，不销毁价值。
val change = if (used.isNotEmpty()) stones + barterValue - price else 0
if (change > 0) addItem(state, "下品灵石", change)
addItem(state, goods.first, 1)
state.journal.add(0, "向" + merchant.name + "购得" + goods.first)
return ActionOutcome(
"经传送阵与" + merchant.name + "成交：得" + goods.first + "×1，付下品灵石" +
payStones + (if (used.isNotEmpty()) "，以物易物抵" +
used.joinToString("、") { it.first + "×" + it.second} +
(if (change > 0) "，商会找零下品灵石" + change else "") else "") +
"。大世界势力记下了你的名字，关系是后续跨界的门票。",
120, true, -10)
}

/** 每日结算：矿脉开采消耗/价格、灵植生长、Boss威胁刷新、国家演化。 */
fun settleDay(state: GameState): List<String> {
ensure(state)
val today = Relationships.absoluteDay(state)
if (state.resourceDay == today) return emptyList()
val first = state.resourceDay < 0
val from = state.resourceDay
state.resourceDay = today
if (first || today < from) return emptyList()
// 跨多日一次推进（闭关/快进）逐日补结，上限 60 日与 SiteCapacity 一致；
// 同日重复调用由 resourceDay 守卫拦截，不双倍入账。
val notes = mutableListOf<String>()
val elapsed = minOf(today - from, 60L)
for (offset in 1..elapsed) {
settleOneDay(state, from + offset, notes)
}
return notes
}

private fun settleOneDay(state: GameState, today: Long, notes: MutableList<String>) {
val rng = Random(today * 7919 + 34)

// 矿脉：势力开采消耗，枯竭推高物价；无主矿偶被势力占据
mines(state).forEach { mine ->
// 灵脉再生（mine增量）：跨30天周期涵养+1封顶初始储量，再生日不开采；
// settleOneDay 逐日补结，故以 today 周期边界判定，跳天逐日经过不漏不重。
// 金属/玉石/玄铁/寒髓为地质储量，枯竭不再生（转废洞+涨价）。
if (mine.def.item == "下品灵石" &&
    today / SPIRIT_REGEN_PERIOD_DAYS > (today - 1) / SPIRIT_REGEN_PERIOD_DAYS &&
    mine.reserve < mine.def.reserve) {
mine.reserve = (mine.reserve + 1).coerceAtMost(mine.def.reserve)
saveMine(state, mine)
notes.add("" + mine.def.name + "灵脉涵养，储量回升至" + mine.reserve + "。")
} else if (!mine.exhausted && mine.controller!= "无主") {
// 日产守恒（resource底座语义，改走 extractMine 唯一口径）：
// 请求量先受去向容量约束（玩家入囊不限、NPC入市上限60），
// 故 gross==produced，满仓部分留在储量里不烧掉。
val room = if (mine.controller == "玩家势力") mine.def.yieldPerDay
else (MARKET_STOCK_CAP - (state.marketStock[mine.def.item] ?: 0)
    .coerceAtLeast(0)).coerceAtLeast(0)
val ex = extractMine(mine.reserve, minOf(mine.def.yieldPerDay, room), 0)
val produced = if (mine.controller == "玩家势力") {
addItem(state, mine.def.item, ex.net); ex.net
} else addToMarket(state, mine.def.item, ex.net)
mine.reserve = ex.reserveAfter
if (mine.exhausted && produced > 0) {
notes.add("" + mine.def.name + "储量枯竭，" +
mine.def.item + "市价上涨，势力转而争夺他矿。")
val price = state.marketPrices[mine.def.item]?: 10
state.marketPrices[mine.def.item] = (price * 13 / 10).coerceAtLeast(price + 1)
}
saveMine(state, mine)
} else if (mine.controller == "无主" && rng.nextInt(100) < 2) {
mine.controller = listOf("青云宗", "临江府衙", "江湖门派", "妖族")[rng.nextInt(4)]
saveMine(state, mine)
notes.add("无主的" + mine.def.name + "被" + mine.controller +
"占据，机会窗口关闭一处。")
}
}

// 灵植生长（季节修正）与守护兽回聚
val season = Seasons.of(state).season
plants(state).forEach { plant ->
val growthRate = (100 / plant.def.cycleDays).coerceAtLeast(1) +
plant.cultivated + if (season == Seasons.Season.SPRING || season == Seasons.Season.SUMMER) 1 else 0
plant.growth = (plant.growth + growthRate).coerceAtMost(100)
if (!plant.guardianAlive && plant.growth >= 80 && rng.nextInt(100) < 20) {
plant.guardianAlive = true
notes.add("" + plant.def.name + "将熟，" + plant.def.guardian + "重新聚来守药。")
}
// NPC 与玩家同规则：守护兽在场不得采；成熟灵植可能被采药人采走入市，
// 植株留根重新生长，玩家不再独占永熟灵植。
if (plant.mature && !plant.guardianAlive && rng.nextInt(100) < 12 &&
addToMarket(state, plant.def.item, 1) > 0) {
plant.growth = 30
notes.add("采药人采走了成熟的" + plant.def.name + "入市，植株留根再生。")
}
savePlant(state, plant)
}

// Boss 威胁与刷新
bosses(state).forEach { boss ->
if (boss.alive) {
boss.threat = (boss.threat + 1).coerceAtMost(100)
if (boss.threat >= 80 && rng.nextInt(100) < 25) {
state.townSecurity = (state.townSecurity - 2).coerceAtLeast(0)
state.hazardForest = (state.hazardForest + 2).coerceAtMost(100)
notes.add("" + boss.def.name + "肆虐" + boss.def.location +
"周边，商路受阻，物价与隐患上升，急需讨伐。")
}
saveBoss(state, boss)
} else if (boss.respawnDay in 0..today) {
boss.alive = true; boss.threat = 30; boss.respawnDay = -1
saveBoss(state, boss)
notes.add("" + boss.def.location + "又有" + boss.def.name +
"聚生，区域安危再受威胁。")
}
}

// 国家演化：发展/扩张无主地/分裂/新建/合并/消亡（统计模拟）
val list = countries(state).toMutableList()
var changed = false
list.filter { it.alive}.forEach { c ->
val drift = rng.nextInt(-2, 4)
c.prosperity = (c.prosperity + drift).coerceIn(5, 100)
c.security = (c.security + rng.nextInt(-2, 3)).coerceIn(5, 100)
c.power = (c.power + drift * 3 + rng.nextInt(-4, 7)).coerceAtLeast(10)
changed = true
}
// 每月量级事件：以日概率折算
if (rng.nextInt(100) < 3) {
val alive = list.filter { it.alive}
when (rng.nextInt(4)) {
0 -> { // 分裂
val big = alive.filter { it.power > 500}.randomOrNull(rng)
if (big!= null && list.size < 600) {
big.power = big.power * 2 / 3
val child = generatedCountry(list.size + rng.nextInt(1000))
.copy(name = big.name.dropLast(2) + "新国", tier = "小国",
province = big.province, power = big.power / 2)
list.add(child)
notes.add("" + big.name + "内乱分裂，" + child.name +
"自立，列国增至" + list.count { it.alive} + "。")
}
}
1 -> { // 新建：无主地建国
if (list.size < 600) {
val c = generatedCountry(list.size + rng.nextInt(1000))
list.add(c)
notes.add("" + PROVINCES[c.province].name + "无主之地有豪强建" +
c.name + "（" + c.tier + "·" + c.regime + "），机会与纷争并起。")
}
}
2 -> { // 消亡/合并
val weak = alive.filter { it.power < 80}.randomOrNull(rng)
if (weak!= null && alive.size > 60) {
weak.alive = false
notes.add("" + weak.name + "国力衰微，被邻国吞并消亡。")
}
}
else -> { // 扩张争夺无主地
val expander = alive.randomOrNull(rng)
if (expander!= null) {
expander.power += 15
notes.add("" + expander.name + "向" +
PROVINCES[expander.province].name + "无主之地扩张，国力上升。")
}
}
}
changed = true
}
if (changed) saveCountries(state, list)
}

fun summary(state: GameState): String {
ensure(state)
val alive = countries(state).count { it.alive}
val knownMines = mines(state).count { it.discovered}
val mature = plants(state).count { it.mature}
val threats = bosses(state).count { it.alive && it.threat >= 60}
return "百州" + alive + "国·已勘矿脉" + knownMines +
"·成熟灵植" + mature + "·高威胁Boss" + threats
}
}
