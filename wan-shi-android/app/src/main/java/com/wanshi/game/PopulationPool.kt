package com.wanshi.game

import kotlin.random.Random

/**
* P4.28 NPC 人口池（用户补充）：世界每天有人诞生死去，
* 大多数普通人只是一串数字（人口统计），但其中会诞生
* 大小人物——有名字、天赋、命运的具名 NPC 从人口池中
* 涌现，玩家在世界中会遇到他们；人物也会凋零（老死/
* 战死/隐退），回到数字池。麻雀虽小，五脏俱全。
*
* 机制：
* - 人口池：各地区人口数，每日出生/死亡/迁移确定性结算，
* 繁荣（治安）高则净增长，灾荒战争则锐减。
* - 涌现：按地区人口与繁荣概率，从数字中生成具名人物
* （天才/枭雄/名医/巨贾/剑客/才子…），带身份天赋经历，
* 进入 NPC 系统（state.people）可交互对话。
* - 凋零：涌现人物有命运年限，到期老死/战死/隐退，
* 移出 NPC 系统，人口池 +1（或战死不回），入纪事。
* - 天下人物谱：按眼界解锁可见——凡人只知本地人物，
* 入门知势力人物，筑基以上见天下谱。
*/
object PopulationPool {

/** 地区基础人口（开局统计）。 */
val BASE_POPULATION: Map<String, Int> = linkedMapOf(
"柳溪镇" to 3200,
"青河县" to 18000,
"临江府" to 65000,
"修仙坊市" to 4500,
"北境边塞" to 9000,
"南疆药谷" to 2600,
"东海渔港" to 12000,
"山林" to 300
)

data class Archetype(
val kind: String, val occupation: String,
val talent: String, val wealthRange: IntRange, val goal: String
)

val ARCHETYPES: List<Archetype> = listOf(
Archetype("修行天才", "修士", "灵气亲和", 800..6000, "冲击更高境界，名震宗门"),
Archetype("江湖枭雄", "江湖人", "剑心通明", 500..5000, "一统本地江湖，创立自己的势力"),
Archetype("一代名医", "医者", "药理通达", 600..4000, "著书立说，救治天下疑难杂症"),
Archetype("巨贾大商", "商贩", "经商天才", 3000..20000, "垄断一条商路，富甲一方"),
Archetype("少年剑客", "剑客", "天生神力", 100..900, "挑战各派高手，扬名江湖"),
Archetype("寒门才子", "读书人", "过目不忘", 50..600, "科举高中，入朝为官造福一方"),
Archetype("隐世高人", "隐士", "福星高照", 1000..8000, "游戏人间，寻有缘人传衣钵"),
Archetype("当朝皇帝", "皇帝", "福星高照", 50000..200000, "君临天下，制衡朝堂与宗门"),
        Archetype("藩王", "王爷", "经商天才", 20000..80000, "经营封地，伺机而动"),
        Archetype("内阁重臣", "尚书", "过目不忘", 5000..30000, "辅佐君王，青史留名"),
        Archetype("边军悍将", "边军守卒", "天生神力", 200..1500, "守土开疆，封侯拜将")
)

private val SURNAMES = listOf(
"沈", "顾", "林", "苏", "陆", "江", "白", "云", "萧", "叶",
"楚", "秦", "韩", "赵", "钱", "孙", "李", "周", "吴", "郑"
)
private val GIVEN = listOf(
"知远", "清和", "照野", "晚棠", "行舟", "长风", "明月", "听雪",
"望舒", "归尘", "无咎", "扶摇", "临渊", "抱朴", "守拙", "怀瑾",
"握瑜", "星河", "沧海", "青冥", "玄机", "灵犀", "忘忧", "长生"
)

fun ensure(state: GameState) {
for ((region, base) in BASE_POPULATION) {
if ((state.populationPool[region]?: 0) <= 0) {
state.populationPool[region] = base
}
}
}

fun totalPopulation(state: GameState): Long {
ensure(state)
return state.populationPool.values.sumOf { it.toLong().coerceAtLeast(0L) }
}

data class EmergentRecord(
val id: String, val name: String, val kind: String,
val region: String, val bornDay: Long, val fateYears: Int
) {
fun encode(): String =
listOf(id, name, kind, region, bornDay.toString(), fateYears.toString())
.joinToString("|")
}

fun decodeRecord(raw: String): EmergentRecord? {
val parts = raw.split("|")
if (parts.size < 6) return null
return EmergentRecord(
parts[0], parts[1], parts[2], parts[3],
parts[4].toLongOrNull()?: return null,
parts[5].toIntOrNull()?: return null
)
}

fun records(state: GameState): List<EmergentRecord> =
state.emergentNpcs.mapNotNull { decodeRecord(it)}

/**
* 每日结算：人口出生/死亡/迁移 + 人物涌现与凋零。
* 确定性（种子=绝对日），同日重复调用不重复结算。
* 返回纪事消息（涌现/凋零大事）。
*/
fun settleDay(state: GameState): List<String> {
ensure(state)
val today = Relationships.absoluteDay(state)
if (state.populationDay == today) return emptyList()
val messages = mutableListOf<String>()
val days = if (state.populationDay < 0) 1
else (today - state.populationDay).coerceIn(1, 90)
state.populationDay = today
val rng = Random(today * 7919 + state.lifeNumber)
val prosperity = state.townSecurity // 0..100 治安近似繁荣
val disaster = state.hazardFamine >= 80 || state.warUntilDay >= today

// 人口统计：出生/死亡/迁移（数字层）。
for (region in BASE_POPULATION.keys) {
val pop = state.populationPool[region]?: continue
val birthRate = 0.00035 + prosperity * 0.000002
val deathRate = if (disaster) 0.0012 else 0.00030
val births = (pop * birthRate * days).toInt() +
if (rng.nextDouble() < pop * birthRate * days % 1) 1 else 0
val deaths = (pop * deathRate * days).toInt()
// 迁移：向繁荣地区净流入的简化——大城吸小镇。
val migration = when {
region == "临江府" || region == "青河县" -> (pop * 0.00008 * days).toInt()
region == "柳溪镇" || region == "山林" -> -(pop * 0.00005 * days).toInt()
else -> 0
}
// 1547 人口解码未钳:满额区净增回绕为负、coerceAtLeast(50)
// 把整区人口一夜打成50。Long增减+饱和MAX,正常域恒等。
state.populationPool[region] =
(pop.toLong() + births - deaths + migration)
.coerceIn(50L, Int.MAX_VALUE.toLong()).toInt()
}

// 凋零：命运年限到期，老死/战死/隐退回数字池。
val alive = mutableListOf<EmergentRecord>()
for (record in records(state)) {
val ageDays = today - record.bornDay
if (ageDays >= record.fateYears * 360L) {
state.people.removeAll { it.id == record.id}
val fate = when (rng.nextInt(3)) {
0 -> "寿终正寝，乡里为其送行"
1 -> if (disaster) "战死于乱局，名字刻上忠烈碑" else "急病而逝，令人惋惜"
else -> "功成身退，隐入山林不知所踪"
}
if (!fate.contains("战死")) {
state.populationPool[record.region] =
((state.populationPool[record.region]?: 0).toLong() + 1)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
messages += "\u3010人物凋零\u3011" + record.kind + "「" + record.name +
"」（" + record.region + "）" + fate + "。"
} else {
alive += record
}
}
state.emergentNpcs.clear()
state.emergentNpcs.addAll(alive.map { it.encode()})

// 涌现：人口越多、越繁荣，越易诞生大小人物。
// 期望：全世界约每 20~40 天涌现一位具名人物。
val emergeChance = (0.02 + prosperity * 0.0004) * days
if (alive.size < 24 && rng.nextDouble() < emergeChance) {
val region = pickRegion(state, rng)
val archetype = ARCHETYPES[rng.nextInt(ARCHETYPES.size)]
val name = SURNAMES[rng.nextInt(SURNAMES.size)] +
GIVEN[rng.nextInt(GIVEN.size)]
if (state.people.none { it.name == name}) {
val id = "emergent_" + today + "_" + rng.nextInt(100000)
val wealth = rng.nextInt(
archetype.wealthRange.first, archetype.wealthRange.last + 1
)
state.people += PersonState(
id = id, name = name, occupation = archetype.occupation,
location = region, wealth = wealth, goal = archetype.goal,
lastMemory = "初出茅庐，名声渐起"
)
val record = EmergentRecord(
id, name, archetype.kind, region, today,
fateYears = rng.nextInt(15, 61)
)
state.emergentNpcs += record.encode()
// 从数字池中走出：人口 -1（成为具名人物）。
state.populationPool[region] =
((state.populationPool[region]?: 1) - 1).coerceAtLeast(50)
messages += "\u3010人物涌现\u3011" + region + "出了一位" + archetype.kind +
"「" + name + "」（天赋：" + archetype.talent + "），" +
archetype.goal + "。你或许会在" + region + "遇见他。"
}
}
return messages
}

private fun pickRegion(state: GameState, rng: Random): String {
// 1527 人口解码未钳:两区各15亿时Int sumOf回绕为负、
// coerceAtLeast(1)后roll恒0,涌现恒落首区与人口无关。
// Long求和+负钳0;总量未超Int上限走旧nextInt保种子序列恒等。
val entries = BASE_POPULATION.keys.map {
it to (state.populationPool[it]?: 0).coerceAtLeast(0).toLong()
}
val total = entries.sumOf { it.second}.coerceAtLeast(1L)
var roll = if (total <= Int.MAX_VALUE) rng.nextInt(total.toInt()).toLong()
else rng.nextLong(total)
for ((region, pop) in entries) {
if (roll < pop) return region
roll -= pop
}
return entries.last().first
}

/**
* 天下人物谱：眼界解锁可见。凡人只知本地涌现人物，
* 入门知势力相关，筑基以上见天下谱。
*/
fun chronicleOfFigures(state: GameState): List<String> {
ensure(state)
val level = HorizonUi.tierLevel(state)
val all = records(state)
val visible = when {
level >= 2 -> all
level >= 1 -> all.filter { it.region == state.location || it.kind.contains("宗")}
else -> all.filter { it.region == state.location}
}
val head = when {
level >= 2 -> "天下人物谱（天下人口约 " + totalPopulation(state) + "）"
level >= 1 -> "势力人物谱（眼界所及）"
else -> "乡里人物（凡人只知本地）"
}
if (visible.isEmpty()) {
return listOf(head, "暂无涌现的具名人物——芸芸众生，皆是数字，静待风云。")
}
return listOf(head) + visible.map {
"· " + it.kind + "「" + it.name + "」— " + it.region +
"（涌现于第" + (it.bornDay / 360 + 1) + "年）"
}
}

fun summary(state: GameState): String {
ensure(state)
return "天下人口约 " + totalPopulation(state) + " · 涌现人物 " +
records(state).size + " 位 · 本地人口 " +
(state.populationPool[state.location]?: 0)
}
}
