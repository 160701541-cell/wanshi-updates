package com.wanshi.game

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
* 生态生长体系（用户拍板：树木动物人都有成长寿命，程序化不是摆放，
* 世界本身就会生成）。
*
* 原理：一切生命与聚落都不是预先摆好的槽位，而是种子场函数的涌现——
* 1) 环境场：气候（温度/湿度）+ 地形噪声（海拔）+ 水源距离（河道）+
* 土壤肥力，全部由 worldSeed+地点 确定性算出，同种子同世界。
* 2) 植被：候选种子点按物种生态位（温度/湿度/海拔适宜度）决定长不长、
* 长什么；每株有出生日、寿命、生长曲线，幼苗→生长→成熟→衰老→
* 枯立木→倒伏，子代在母株附近散布接续（世代演替）。时间推进，
* 树真的长大、老死、换代；不适宜处寸草不生，适宜处自成林。
* 3) 动物：种群按月模拟（40 年窗口）——植被生物量定食草兽容纳量，
* 食草兽定捕食者容纳量（食物链），季节改容纳量，候鸟迁徙、
* 低种群靠邻近迁入恢复（不凭空刷怪）。个体有年龄与体型成长。
* 4) 人聚落：宅基按临水/肥田/平坦/避洪适宜度排序涌现，立足
* 由最适宜处开始，人口按土地承载力 logistic 增长、旱涝周期兴衰，
* 边际宅基在衰退期废弃成荒宅；聚落周边植被被开垦抑制（清林成田），
* 野兽避人——人、兽、林互相塑造，不是各摆各的。
*
* 纯函数 (worldSeed, location, absoluteDay) → 状态：无新增存档字段，
* 旧档直接生效；同一天同结果，跨年可见生长与演替。UI 只按参数绘制。
* 坐标与 IsoScene 等距世界一致：x 东 / y 南，场景约 0..18。
*/
object Ecology {

// ---------- 环境场 ----------

data class Climate(val temp: Float, val moisture: Float, val seasonality: Float)

/** 地点气候：地名定性 + 种子微扰（同地点不同世界略有差异）。 */
fun climateOf(location: String, worldSeed: Int): Climate {
fun h(k: Int) = SceneDynamics.hash01(worldSeed xor location.hashCode() * 31 + k * 8191)
val base = when {
location.contains("北境") || location.contains("边塞") -> Climate(0.18f, 0.38f, 0.9f)
location.contains("南疆") || location.contains("药谷") -> Climate(0.82f, 0.88f, 0.35f)
location.contains("东海") || location.contains("渔港") -> Climate(0.62f, 0.80f, 0.5f)
location.contains("山林") || location.contains("古观") -> Climate(0.48f, 0.72f, 0.6f)
location.contains("溪") || location.contains("临江") -> Climate(0.58f, 0.78f, 0.55f)
location.contains("田地") -> Climate(0.60f, 0.66f, 0.65f)
else -> Climate(0.58f, 0.62f, 0.6f)
}
return Climate(
(base.temp + (h(1) - 0.5f) * 0.10f).coerceIn(0f, 1f),
(base.moisture + (h(2) - 0.5f) * 0.12f).coerceIn(0f, 1f),
base.seasonality
)
}

/** 值噪声（格点哈希双线性平滑），生态分布的连续场而非随机撒点。 */
fun noise(seed: Int, x: Float, y: Float): Float {
val xi = kotlin.math.floor(x).toInt(); val yi = kotlin.math.floor(y).toInt()
val xf = x - xi; val yf = y - yi
fun s(t: Float) = t * t * (3f - 2f * t)
fun lat(i: Int, j: Int) = SceneDynamics.hash01(seed + i * 374761393 + j * 668265263)
val a = lat(xi, yi); val b = lat(xi + 1, yi)
val c = lat(xi, yi + 1); val d = lat(xi + 1, yi + 1)
val u = s(xf); val v = s(yf)
return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v
}

fun fbm(seed: Int, x: Float, y: Float): Float =
noise(seed, x, y) * 0.55f + noise(seed + 101, x * 2.1f, y * 2.1f) * 0.30f +
noise(seed + 202, x * 4.3f, y * 4.3f) * 0.15f

data class Field(
val elevation: Float, val moisture: Float, val fertility: Float,
val waterDist: Float, val temp: Float
)

/** 河道中心线与 IsoScene 一致：x - y ≈ 5（弯曲近似）。 */
fun waterDist(x: Float, y: Float): Float =
abs((x - y) - (5f + 0.7f * sin((x + y) * 0.175f))) / sqrt(2f)

fun fieldAt(location: String, worldSeed: Int, x: Float, y: Float): Field {
val cl = climateOf(location, worldSeed)
val seed = worldSeed xor location.hashCode() * 131
val elev = fbm(seed, x * 0.14f, y * 0.14f)
val wd = waterDist(x, y)
val nearWater = exp(-wd * 0.55f)
val moist = (cl.moisture * 0.62f + nearWater * 0.45f +
fbm(seed + 7, x * 0.2f, y * 0.2f) * 0.25f - elev * 0.28f).coerceIn(0f, 1f)
val fert = (moist * 0.55f + (1f - elev) * 0.30f +
fbm(seed + 13, x * 0.3f, y * 0.3f) * 0.30f - 0.12f).coerceIn(0f, 1f)
val temp = (cl.temp - elev * 0.35f).coerceIn(0f, 1f)
return Field(elev, moist, fert, wd, temp)
}

/** 多年旱涝周期（约 17 年）：容纳量与聚落兴衰的慢变量。 */
fun climateOsc(worldSeed: Int, absoluteDay: Long): Float {
val phase = SceneDynamics.hash01(worldSeed + 4242) * 6.283f
return sin(absoluteDay / 360f / 17f * 6.283f + phase) // -1 旱.. 1 润
}

// ---------- 植被：生长、寿命、世代演替 ----------

enum class PlantKind(val label: String) {
PINE("松"), OAK("栎"), BAMBOO("竹"), PEACH("桃"), WILLOW("柳"), SHRUB("灌木草药")
}

data class SpeciesDef(
val kind: PlantKind, val optTemp: Float, val optMoist: Float,
val maxHeight: Float, val lifespanYears: Float, val growthYears: Float,
val canopyArgb: Long, val evergreen: Boolean
)

val SPECIES = listOf(
SpeciesDef(PlantKind.PINE, 0.38f, 0.45f, 2.6f, 220f, 45f, 0xFF2E6A4EL, true),
SpeciesDef(PlantKind.OAK, 0.58f, 0.60f, 2.2f, 160f, 35f, 0xFF4A8A4AL, false),
SpeciesDef(PlantKind.BAMBOO, 0.72f, 0.82f, 2.0f, 28f, 4f, 0xFF5AA86AL, true),
SpeciesDef(PlantKind.PEACH, 0.66f, 0.62f, 1.5f, 45f, 9f, 0xFFB87A9AL, false),
SpeciesDef(PlantKind.WILLOW, 0.60f, 0.92f, 1.9f, 70f, 14f, 0xFF7AB87AL, false),
SpeciesDef(PlantKind.SHRUB, 0.58f, 0.58f, 0.7f, 18f, 3f, 0xFF6A9A52L, false)
)

enum class Stage(val label: String) {
SPROUT("幼苗"), GROWING("生长"), MATURE("成熟"), OLD("衰老"), DEAD("枯立木")
}

data class Plant(
val seed: Int, val x: Float, val y: Float, val def: SpeciesDef,
val ageYears: Float, val lifespanYears: Float, val height: Float,
val stage: Stage, val vigor: Float, val generation: Int
)

/** 物种适宜度：生态位高斯匹配 × 土壤。0 处绝不生长。 */
fun suitability(def: SpeciesDef, f: Field): Float {
fun gauss(v: Float, opt: Float, width: Float): Float {
val d = (v - opt) / width; return exp(-d * d)
}
return (gauss(f.temp, def.optTemp, 0.34f) * gauss(f.moisture, def.optMoist, 0.36f) *
(0.35f + f.fertility * 0.85f)).coerceIn(0f, 1f)
}

private fun pickSpecies(f: Field, r: Float): Pair<SpeciesDef, Float> {
val weights = SPECIES.map { suitability(it, f)}
val total = weights.sum()
if (total <= 0.001f) return SPECIES.last() to 0f
var acc = r * total
for (i in SPECIES.indices) {
acc -= weights[i]
if (acc <= 0f) return SPECIES[i] to weights[i]
}
return SPECIES.last() to weights.last()
}

/**
* 一片土地上此刻活着的植物：候选种子点逐代演替到 absoluteDay。
* clearing = 聚落宅基（开垦抑制：宅基内不长树，近旁只留灌木）。
*/
fun plants(
location: String, worldSeed: Int, absoluteDay: Long,
clearing: List<Plot> = emptyList(), maxPlants: Int = 90
): List<Plant> {
val seedBase = worldSeed xor location.hashCode() * 977
val forestBias = when {
location.contains("山林") || location.contains("古观") || location.contains("药谷") -> 1.25f
location.contains("集市") || location.contains("县") || location.contains("府") -> 0.45f
location.contains("田地") -> 0.55f
else -> 0.85f
}
val out = mutableListOf<Plant>()
val step = 1.15f
var gx = 0.4f
while (gx < 18f) {
var gy = 0.4f
while (gy < 18f) {
val slotSeed = seedBase + (gx * 10).toInt() * 100003 + (gy * 10).toInt() * 9176
fun h(k: Int) = SceneDynamics.hash01(slotSeed + k * 131)
var px = gx + (h(1) - 0.5f) * step
var py = gy + (h(2) - 0.5f) * step
// 世代演替：从 260 年前逐代走到今天
var birthDay = -360L * 260 + (h(3) * 360 * 60).toLong()
var gen = 0
while (gen < 80) {
val gSeed = slotSeed + gen * 7919
fun gh(k: Int) = SceneDynamics.hash01(gSeed + k * 31337)
val f = fieldAt(location, worldSeed, px, py)
val (def, suit) = pickSpecies(f, gh(1))
val lifespan = def.lifespanYears * (0.65f + gh(2) * 0.7f)
val lifeDays = (lifespan * 360).toLong()
val deadDays = 360L * 3 // 枯立木站立三年
val densityGate = gh(3) < suit * forestBias
val cleared = clearing.any {
px in (it.x - 0.2f)..(it.x + it.dx + 0.2f) &&
py in (it.y - 0.2f)..(it.y + it.dy + 0.2f)
}
when {
absoluteDay < birthDay -> break // 尚未萌发（代际间隙）
absoluteDay < birthDay + lifeDays + deadDays -> {
if (densityGate &&!cleared && f.waterDist > 0.35f) {
val age = (absoluteDay - birthDay) / 360f
val dead = age > lifespan
val vigor = (0.45f + suit * 0.75f).coerceIn(0.3f, 1.15f)
val growth = 1f - exp(-age / max(1f, def.growthYears) * 2.2f)
val stage = when {
dead -> Stage.DEAD
age < def.growthYears * 0.12f -> Stage.SPROUT
age < def.growthYears -> Stage.GROWING
age > lifespan * 0.82f -> Stage.OLD
else -> Stage.MATURE
}
out += Plant(
gSeed, px, py, def, age, lifespan,
def.maxHeight * growth * vigor, stage, vigor, gen
)
}
break
}
else -> {
// 倒伏后子代散布：适宜处间隙短，不适宜处长期荒芜
val gapYears = if (densityGate) 0.5f + gh(4) * 4f else 6f + gh(4) * 18f
birthDay += lifeDays + deadDays + (gapYears * 360).toLong()
px = (px + (gh(5) - 0.5f) * 1.1f).coerceIn(0.2f, 17.8f)
py = (py + (gh(6) - 0.5f) * 1.1f).coerceIn(0.2f, 17.8f)
gen++
}
}
}
gy += step
}
gx += step
}
        // 性能上限：保留年龄结构（幼苗/枯立木先留，其余按高度），
        // 否则只剩大树、看不见生老更替
        if (out.size <= maxPlants) return out
        val youngAndDead = out.filter { it.stage == Stage.SPROUT || it.stage == Stage.DEAD }
            .sortedBy { it.seed }.take(maxPlants / 4)
        val rest = (out - youngAndDead.toSet()).sortedByDescending { it.height }
            .take(maxPlants - youngAndDead.size)
        return youngAndDead + rest
}

/** 植被生物量（食草兽食物）：成熟株贡献大，枯木不计。 */
fun biomass(plants: List<Plant>): Float =
plants.filter { it.stage!= Stage.DEAD}.sumOf { (it.height * it.vigor).toDouble()}.toFloat()

// ---------- 动物：种群、食物链、迁徙 ----------

enum class Trophic { HERBIVORE, PREDATOR, OMNIVORE, AQUATIC, AVIAN}

data class AnimalDef(
val id: String, val label: String, val trophic: Trophic,
val baseK: Float, val growthRate: Float, val lifespanYears: Float,
val migratory: Boolean, val optMoist: Float, val bodyArgb: Long
)

val ANIMALS = listOf(
AnimalDef("rabbit", "野兔", Trophic.HERBIVORE, 220f, 0.55f, 7f, false, 0.55f, 0xFFB8A48AL),
AnimalDef("deer", "麋鹿", Trophic.HERBIVORE, 70f, 0.30f, 16f, false, 0.65f, 0xFF9A6E4AL),
AnimalDef("boar", "野猪", Trophic.OMNIVORE, 55f, 0.38f, 12f, false, 0.70f, 0xFF5E4A3AL),
AnimalDef("fox", "赤狐", Trophic.PREDATOR, 26f, 0.32f, 9f, false, 0.55f, 0xFFC46A34L),
AnimalDef("wolf", "苍狼", Trophic.PREDATOR, 16f, 0.26f, 13f, false, 0.45f, 0xFF7A7E86L),
AnimalDef("fish", "溪鱼", Trophic.AQUATIC, 400f, 0.70f, 5f, false, 0.95f, 0xFF6A9AB8L),
AnimalDef("crane", "候鸟", Trophic.AVIAN, 90f, 0.34f, 18f, true, 0.80f, 0xFFE4E0D4L)
)

data class AnimalPop(
val def: AnimalDef, val count: Float, val capacity: Float,
/** 在场比例（候鸟季节迁徙；其余恒 1）。 */
val presentRatio: Float, val trendPerYear: Float
) {
val present: Float get() = count * presentRatio
}

/** 区域植被承载（采样环境场，不依赖具体株）：食草兽容纳量根基。 */
fun forageIndex(location: String, worldSeed: Int): Float {
var sum = 0f; var n = 0
var x = 1f
while (x < 18f) {
var y = 1f
while (y < 18f) {
val f = fieldAt(location, worldSeed, x, y)
sum += f.fertility * (0.4f + f.moisture * 0.6f); n++
y += 2.4f
}
x += 2.4f
}
return (sum / max(1, n)).coerceIn(0.05f, 1f)
}

/**
* 种群月模拟（往前 40 年窗口，种子定初值）：食物链耦合的
* logistic 增长 + 捕食 + 季节容纳量 + 旱涝周期 + 迁入恢复。
* 同 (种子,地点,日期) 必同结果；跨年可见涨落而非恒定刷怪。
*/
fun animalPops(location: String, worldSeed: Int, absoluteDay: Long): List<AnimalPop> {
val forage = forageIndex(location, worldSeed)
val cl = climateOf(location, worldSeed)
val months = 40 * 12
val startDay = absoluteDay - months * 30L
val n = FloatArray(ANIMALS.size) { i ->
ANIMALS[i].baseK * forage * (0.3f + SceneDynamics.hash01(worldSeed + i * 7717) * 0.5f)
}
var yearAgo = n.copyOf()
for (m in 0 until months) {
val day = startDay + m * 30L
val monthOfYear = ((day / 30) % 12 + 12) % 12 // 0=正月
val seasonF = 1f + cl.seasonality * 0.35f * sin((monthOfYear - 2) / 12f * 6.283f)
val osc = 1f + climateOsc(worldSeed, day) * 0.22f
if (m == months - 12) yearAgo = n.copyOf()
val herbivores = n[0] + n[1] * 2.2f + n[2] * 1.6f // 折算猎物当量
val predators = n[3] + n[4] * 1.8f
for (i in ANIMALS.indices) {
val def = ANIMALS[i]
val k = when (def.trophic) {
Trophic.HERBIVORE, Trophic.OMNIVORE ->
def.baseK * forage * seasonF * osc
Trophic.PREDATOR ->
def.baseK * (herbivores / (herbivores + 90f)) * 1.15f * osc
Trophic.AQUATIC -> def.baseK * cl.moisture * osc
Trophic.AVIAN -> def.baseK * (0.4f + cl.moisture * 0.6f) * osc
}.coerceAtLeast(0.5f)
var dn = def.growthRate / 12f * n[i] * (1f - n[i] / k)
if (def.trophic == Trophic.HERBIVORE || def.trophic == Trophic.OMNIVORE) {
// 捕食压力：捕食者多则食草兽被压制（食物链下行控制）
dn -= n[i] * 0.012f * predators / (predators + 8f) *
if (def.id == "boar") 0.4f else 1f
}
n[i] = (n[i] + dn).coerceAtLeast(0f)
// 迁入：栖息地尚可时邻近种群渗入，绝迹可恢复但缓慢
if (n[i] < k * 0.08f && k > 4f) n[i] += k * 0.004f
}
}
val monthOfYear = ((absoluteDay / 30) % 12 + 12) % 12
return ANIMALS.mapIndexed { i, def ->
val present = if (!def.migratory) 1f else {
// 候鸟：春来秋去，冬夏不在场（南北迁徙）
val v = sin((monthOfYear - 1) / 12f * 6.283f)
(0.5f + v * 0.62f).coerceIn(0.04f, 1f)
}
AnimalPop(def, n[i], def.baseK * forage, present, n[i] - yearAgo[i])
}
}

data class AnimalAgent(
val def: AnimalDef, val seed: Int, val x: Float, val y: Float,
val ageYears: Float, val scale: Float
)

/** 在场个体：栖息地适宜处出现，年龄定体型（幼崽小、壮年大、老兽衰）。 */
fun animalAgents(
location: String, worldSeed: Int, absoluteDay: Long,
pops: List<AnimalPop> = animalPops(location, worldSeed, absoluteDay),
maxAgents: Int = 14
): List<AnimalAgent> {
val out = mutableListOf<AnimalAgent>()
for (pop in pops) {
if (pop.present < 1.5f) continue
val want = min(4, max(1, (pop.present / 28f).toInt()))
var placed = 0; var tries = 0
while (placed < want && tries < 40 && out.size < maxAgents) {
val seed = worldSeed xor location.hashCode() * 31 +
pop.def.id.hashCode() * 131 + tries * 104729 +
(absoluteDay / 360).toInt() * 17 // 逐年换一批个体（生老更替）
fun h(k: Int) = SceneDynamics.hash01(seed + k * 8191)
tries++
val x = 0.6f + h(1) * 16.8f; val y = 0.6f + h(2) * 16.8f
val f = fieldAt(location, worldSeed, x, y)
val habitatOk = when (pop.def.trophic) {
Trophic.AQUATIC -> f.waterDist < 0.55f
Trophic.AVIAN -> f.waterDist < 2.6f || f.moisture > 0.6f
Trophic.PREDATOR -> f.waterDist > 0.8f // 避人近水聚落
else -> f.waterDist > 0.45f && f.fertility > 0.28f
}
if (!habitatOk) continue
val age = pop.def.lifespanYears * (0.08f + h(3) * 0.85f)
val scale = (1f - exp(-age / max(1f, pop.def.lifespanYears * 0.22f))) *
if (age > pop.def.lifespanYears * 0.85f) 0.88f else 1f
out += AnimalAgent(pop.def, seed, x, y, age, scale.coerceIn(0.25f, 1f))
placed++
}
}
return out
}

// ---------- 人聚落：依资源水源地形涌现 ----------

data class Plot(
val seed: Int, val x: Float, val y: Float, val dx: Float, val dy: Float,
val suitability: Float, val foundedDay: Long, val households: Int,
val prosperity: Int, val wear: Float, val abandoned: Boolean, val style: String
)

data class Settlement(
val plots: List<Plot>, val population: Int, val capacity: Int,
val foundedDay: Long, val prosperity: Int
)

/** 宅基适宜度：临水不临洪、肥田、平坦。聚落从最高分处长出来。 */
fun plotSuitability(f: Field): Float {
val waterScore = exp(-abs(f.waterDist - 1.6f) * 0.55f) // 近水 1.6 格最佳
val flat = 1f - abs(f.elevation - 0.42f) * 1.5f
return (waterScore * 0.42f + f.fertility * 0.38f + flat.coerceIn(0f, 1f) * 0.20f)
.coerceIn(0f, 1f)
}

/**
* 聚落涌现：候选宅基按适宜度排序，首户在最适宜处立足，
* 人口按土地承载力增长后逐块扩建；旱周期人口回落，
* 边际宅基先废弃。baseProsperity 来自既有繁荣度系统（城镇等级）。
*/
fun settlement(
location: String, worldSeed: Int, absoluteDay: Long, baseProsperity: Int
): Settlement {
val forage = forageIndex(location, worldSeed)
val townBias = when {
location.contains("县") || location.contains("府") || location.contains("集市") -> 1.6f
location.contains("镇") || location.contains("港") || location.contains("边塞") -> 1.15f
location.contains("山林") || location.contains("古观") || location.contains("溪边") -> 0.30f
location.contains("田地") -> 0.45f
else -> 0.85f
}
val capacity = max(12, (forage * 900f * townBias).toInt())
val foundedDay = -360L * (60 + (SceneDynamics.hash01(worldSeed + location.hashCode()) * 160).toInt())
val ageYears = max(0f, (absoluteDay - foundedDay) / 360f)
val osc = 1f + climateOsc(worldSeed, absoluteDay) * 0.18f
// 人口 logistic：立足时一户，趋近承载力；城镇等级抬高实际人口
val growth = 1f / (1f + exp(-(ageYears - 55f) / 26f))
val population = max(4, (capacity * growth * osc *
(0.45f + baseProsperity / 100f * 0.85f)).toInt())
val householdsTotal = max(1, population / 5)

data class Cand(val x: Float, val y: Float, val suit: Float, val seed: Int)
val cands = mutableListOf<Cand>()
var gx = 1.6f
while (gx < 16.5f) {
var gy = 1.6f
while (gy < 16.5f) {
val seed = worldSeed xor location.hashCode() * 57 +
(gx * 10).toInt() * 100003 + (gy * 10).toInt() * 9176
fun h(k: Int) = SceneDynamics.hash01(seed + k * 131)
val x = gx + (h(1) - 0.5f) * 1.2f
val y = gy + (h(2) - 0.5f) * 1.2f
val f = fieldAt(location, worldSeed, x, y)
val onRoad = y in 9.5f..11.5f || (x in 5.4f..7.6f && y >= 3.5f)
                if (f.waterDist > 0.9f && !onRoad) cands += Cand(x, y, plotSuitability(f), seed)
gy += 2.9f
}
gx += 2.9f
}
val ranked = cands.sortedByDescending { it.suit}
// 每块宅基容纳户数随繁荣度；需要的块数由人口决定（涌现而非摆满）
val perPlot = max(2, baseProsperity / 14)
val needed = min(ranked.size, max(1, (householdsTotal + perPlot - 1) / perPlot))
val plots = ranked.take(min(needed + 2, 9)).mapIndexed { idx, c ->
fun h(k: Int) = SceneDynamics.hash01(c.seed + k * 31337)
val plotFounded = foundedDay + (idx * idx * 360L * 2) + (h(1) * 360 * 6).toLong()
val plotAge = max(0f, (absoluteDay - plotFounded) / 360f)
val abandoned = idx >= needed ||
(osc < 0.88f && c.suit < 0.42f && plotAge > 30f)
val households = if (abandoned) 0 else min(perPlot,
max(1, householdsTotal - idx * perPlot))
val prosperity = (baseProsperity * (0.55f + c.suit * 0.7f) +
(if (idx == 0) 12f else 0f)).toInt().coerceIn(5, 100)
Plot(
seed = c.seed, x = c.x, y = c.y,
dx = 1.7f + h(2) * 0.9f + prosperity / 100f * 0.5f,
dy = 1.4f + h(3) * 0.7f,
suitability = c.suit, foundedDay = plotFounded,
households = households, prosperity = prosperity,
wear = if (abandoned) 0.85f
else (plotAge / 90f * (1.2f - prosperity / 100f)).coerceIn(0.03f, 0.8f),
abandoned = abandoned,
style = when {
idx == 0 && baseProsperity >= 55 -> "temple"
prosperity >= 58 -> "shop"
else -> "house"
}
)
}.filter { absoluteDay >= it.foundedDay}
return Settlement(plots, population, capacity, foundedDay,
(baseProsperity * osc).toInt().coerceIn(0, 100))
}

// ---------- 汇总（指令/纪事用） ----------

fun summary(state: GameState): String {
val seed = WorldGen.worldSeed(state.name + state.lifeNumber)
val day = Relationships.absoluteDay(state)
val settle = settlement(state.location, seed, day,
Crowd.prosperity(state.location, 12, false))
val flora = plants(state.location, seed, day, settle.plots)
val byKind = flora.filter { it.stage!= Stage.DEAD}
.groupingBy { it.def.kind.label}.eachCount()
.entries.sortedByDescending { it.value}
.joinToString("、") { it.key + it.value + "株"}
val sprouts = flora.count { it.stage == Stage.SPROUT}
val dead = flora.count { it.stage == Stage.DEAD}
val fauna = animalPops(state.location, seed, day)
.filter { it.present >= 1.5f}
.joinToString("、") {
it.def.label + "约" + it.present.toInt() +
if (it.trendPerYear > 2f) "（渐增）" else if (it.trendPerYear < -2f) "（渐减）" else ""
}
val ageYears = max(0L, (day - settle.foundedDay) / 360)
return "【生态】" + state.location + "聚落始于约" + ageYears + "年前，今约" +
settle.population + "人（土地可养约" + settle.capacity + "人），宅基" +
settle.plots.count {!it.abandoned} + "处" +
(if (settle.plots.any { it.abandoned}) "、荒宅" +
settle.plots.count { it.abandoned} + "处" else "") +
"。林木：" + (if (byKind.isBlank()) "稀疏" else byKind) +
"，幼苗" + sprouts + "、枯立木" + dead + "（生老更替）。野兽：" +
(if (fauna.isBlank()) "踪迹罕见" else fauna) + "。"
}

fun isEcologyCommand(input: String): Boolean =
input.contains("生态") || input.contains("查看林木") || input.contains("野兽踪迹")
}
