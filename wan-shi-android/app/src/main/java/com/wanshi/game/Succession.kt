package com.wanshi.game

/**
* P4.23 死亡/轮回改造（用户拍板，覆盖笼统轮回）。
*
* 玩家死亡后两种情况：
* 1) 有后代存活：由上一档后代继承续玩——后代身份/地点/
* 家产继承（遗产上限+遗产税，与 P4.10 遗嘱衔接），保留
* 报仇等因果线索（仇家标记跨世）。想报仇最好留后代。
* 2) 绝代（无后代或后代被屠杀殆尽）：只能创，
* 出生地随机（可能离前世十万八千里也可能挨得很近），
* 出身随机；世界状态延续同一世界（势力/国家/领地/隐患
* 不重置），纪事保留前世传说；新档无直接资产继承，
* 仇家因果只作传说线索。后代被杀光就没招，纯随机。
* 单机/联机一致，联机世界状态延续（服务器世界不因个人
* 死亡重置）。
*/
object Succession {
data class Child(
val name: String, var age: Int, var alive: Boolean,
val rootGrade: Int = 3, val rootElement: String = "木"
) {
fun encode(): String = listOf(
name, age.toString(), if (alive) "1" else "0",
rootGrade.toString(), rootElement
).joinToString("~")
val rootText: String
get() = Cultivation.ROOT_GRADES[rootGrade.coerceIn(0, 13)] +
"·" + rootElement + "属性"
}

/**
* 灵根遗传（用户补充）：父母都有灵根，下一代大概率也有
* （概率更高）——修仙者不找凡人结婚的原因之一，为了培育
* 下一代。品阶按稀有度衰减：普通品阶概率大，越稀有越
* 低；双亲高品提升后代高品概率但仍衰减，单亲/凡人配偶
* 显著降低。roll 0..999 确定性。
*/
fun inheritGrade(parentA: Int, parentB: Int, roll: Int): Int {
val avg = (parentA + parentB) / 2
val bothRooted = parentA >= 3 && parentB >= 3
val shift = when {
bothRooted -> (avg - 3) * 60 + 80
parentA >= 3 || parentB >= 3 -> -60
else -> -160
}
val r = (roll + shift).coerceIn(0, 999)
val raw = when (r) {
in 0..29 -> 0; in 30..89 -> 1; in 90..269 -> 2
in 270..569 -> 3; in 570..799 -> 4; in 800..919 -> 5
in 920..969 -> 6; in 970..989 -> 7; in 990..994 -> 8
in 995..997 -> 9; 998 -> 10; else -> 11
}
// 稀有度衰减上限：后代至多高双亲最高两阶，异变极小概率再高一阶。
val cap = maxOf(parentA, parentB) + if (roll >= 995) 3 else 2
return minOf(raw, cap).coerceIn(0, 13)
}

/** 属性遗传倾向 + 变异小概率。 */
fun inheritElement(elementA: String, elementB: String, roll: Int): String =
when {
roll % 100 < 45 -> elementA
roll % 100 < 85 -> elementB
roll % 100 < 97 -> listOf("金", "木", "水", "火", "土")[roll % 5]
else -> listOf("风", "雷", "冰")[roll % 3]
}

fun spouseRootGrade(spouseName: String): Int =
Cultivation.spiritRoot(GameState(name = spouseName)).gradeIndex

fun children(state: GameState): MutableList<Child> =
state.children.mapNotNull { raw ->
val p = raw.split("~")
if (p.size < 3) null
else Child(p[0], p[1].toIntOrNull() ?: 0, p[2] == "1",
p.getOrNull(3)?.toIntOrNull() ?: 3, p.getOrNull(4) ?: "木")
}.toMutableList()

private fun saveChildren(state: GameState, list: List<Child>) {
state.children.clear()
state.children.addAll(list.map { it.encode()})
}

fun livingChildren(state: GameState): List<Child> =
children(state).filter { it.alive}

fun summary(state: GameState): String {
val spouse = state.spouseName.ifBlank { "未婚"}
val kids = children(state)
val kidText = if (kids.isEmpty()) "无后代（绝代风险：死后只能新档随机出生）"
else kids.joinToString("、") {
it.name + it.age + "岁·" + it.rootText +
if (it.alive) "" else "（已故）"
}
return "配偶：" + spouse + " · 后代：" + kidText +
"。用法：「成婚<人名>」「添丁」「后代」。" +
"有后代死后继承续玩，绝代只能新档随机出生。"
}

fun isSuccessionCommand(input: String): Boolean =
input.contains("成婚") || input.contains("添丁") ||
input.contains("后代") || input.contains("生育")

fun command(state: GameState, input: String): ActionOutcome = when {
input.contains("成婚") -> marry(state, input)
input.contains("添丁") || input.contains("生育") -> bearChild(state)
else -> ActionOutcome(summary(state), 0, true)
}

fun marry(state: GameState, input: String): ActionOutcome {
if (state.spouseName.isNotBlank()) {
return ActionOutcome("你已与" + state.spouseName + "成婚。", 0, false)
}
if (state.age < 16) {
return ActionOutcome("年未及冠笄，成婚尚早。", 0, false)
}
val person = state.people.firstOrNull { input.contains(it.name)}
?: return ActionOutcome(
"成婚需指明对象，如「成婚林婶」。须关系亲近。", 0, false)
Relationships.ensure(state)
val rel = Relationships.ofPerson(state, person)
// 择偶偏好：修士倾向找修士/灵根者培育下一代。
val playerGrade = Cultivation.spiritRoot(state).gradeIndex
val spouseGrade = spouseRootGrade(person.name)
val bothRooted = playerGrade >= 3 && spouseGrade >= 3
val threshold = if (bothRooted) 40 else 50
if (rel.closeness < threshold || rel.resentment >= 30) {
return ActionOutcome(
person.name + "与你关系未到谈婚论嫁（亲近需50且无怨）。",
0, false
)
}
val cost = 100
if (state.silver < cost) {
return ActionOutcome("成婚聘礼酒席需银" + cost + "两。", 0, false)
}
state.silver -= cost
state.spouseName = person.name
state.journal.add(0, "与" + person.name + "成婚，喜结连理。")
trimJournal(state)
return ActionOutcome(
"你与" + person.name + "成婚（耗银" + cost +
"两）。此后可「添丁」育后代，死后由后代继承续玩。",
480, true, -20
)
}

fun bearChild(state: GameState): ActionOutcome {
if (state.spouseName.isBlank()) {
return ActionOutcome("未婚无后代。先「成婚<人名>」。", 0, false)
}
if (state.age > 55) {
return ActionOutcome("年事已高，添丁不易。", 0, false)
}
if (state.childYear == state.year) {
return ActionOutcome("今年已添丁，调养身子，明年再议。", 0, false)
}
state.childYear = state.year
val list = children(state)
val names = listOf("承业", "继宗", "守拙", "怀瑾", "望舒", "长安")
val childName = state.name.take(1) +
names[(list.size + state.year) % names.size]
val playerRoot = Cultivation.spiritRoot(state)
val spouseRoot = Cultivation.spiritRoot(GameState(name = state.spouseName))
val roll = ((childName.hashCode() + state.year * 131) % 1000 + 1000) % 1000
val grade = inheritGrade(playerRoot.gradeIndex, spouseRoot.gradeIndex, roll)
val element = inheritElement(playerRoot.element, spouseRoot.element, roll / 7 + 13)
list.add(Child(childName, 0, true, grade, element))
saveChildren(state, list)
state.journal.add(0, "添丁：" + childName + "出生，满月酒席。")
trimJournal(state)
return ActionOutcome(
"你与" + state.spouseName + "添丁，" + childName +
"出生（灵根" + Cultivation.ROOT_GRADES[grade] + "·" + element +
"属性，遗传自双亲）。后代存活则死后继承续玩、报仇有门。",
360, true, -20
)
}

/** 后代年度成长与存活判定（疾病/战乱/屠杀风险）。 */
fun settleYear(state: GameState): List<String> {
val list = children(state)
if (list.isEmpty()) return emptyList()
val entries = mutableListOf<String>()
list.forEach { child ->
if (!child.alive) return@forEach
child.age += 1
val seed = (child.name.hashCode() + state.year * 17) % 1000
val roll = ((seed % 1000) + 1000) % 1000
val danger = when {
state.hazardWar >= 90 -> 12
state.hazardCult >= 90 -> 10
state.hazardFamine >= 90 -> 8
else -> 1
}
if (roll < danger) {
child.alive = false
entries.add("后代" + child.name + "不幸夭折/遇害，年仅" +
child.age + "岁。")
}
}
saveChildren(state, list)
return entries
}

/** 仇家因果标记：怨恨最高者跨世保留线索。 */
fun revengeMark(previous: GameState): String? {
Relationships.ensure(previous)
val enemy = previous.relationships.values
.maxByOrNull { it.resentment}?: return null
if (enemy.resentment < 40) return null
val name = previous.people.firstOrNull { it.id == enemy.toId}
?.name?: enemy.toId
return "血仇未报：" + name + "（怨恨" + enemy.resentment + "）"
}

/** 世界状态延续：同一世界不因个人死亡重置。 */
fun carryWorld(previous: GameState, fresh: GameState) {
fresh.year = previous.year; fresh.month = previous.month
fresh.day = previous.day; fresh.hour = previous.hour
fresh.minute = previous.minute
fresh.diplomacyScores.clear()
fresh.diplomacyScores.putAll(previous.diplomacyScores)
fresh.diplomacyStatus.clear()
fresh.diplomacyStatus.putAll(previous.diplomacyStatus)
fresh.customFactions.clear()
fresh.customFactions.addAll(previous.customFactions)
fresh.dynastyName = previous.dynastyName
fresh.dynastyFoundedYear = previous.dynastyFoundedYear
fresh.nationalFortune = previous.nationalFortune
fresh.nationStates.clear()
fresh.nationStates.addAll(previous.nationStates)
fresh.territories.clear()
fresh.territories.addAll(previous.territories)
fresh.hazardFamine = previous.hazardFamine
fresh.hazardCult = previous.hazardCult
fresh.hazardForest = previous.hazardForest
fresh.hazardWar = previous.hazardWar
fresh.hazardSectWar = previous.hazardSectWar
fresh.hazardCoup = previous.hazardCoup
fresh.townSecurity = previous.townSecurity
fresh.factionStanding.clear()
fresh.factionStanding.putAll(previous.factionStanding)
fresh.beastHerds.clear()
fresh.beastHerds.putAll(previous.beastHerds)
}

val BIRTHPLACES = listOf(
"柳溪镇", "青河县", "临江府", "北境边塞", "南疆药谷", "东海渔港"
)
val ORIGINS = listOf(
"农户人家", "行商之家", "读书人家", "猎户之家", "落魄修士旁支"
)

/**
* 死亡后结算分支。返回文案。fresh 为新状态模板，
* 本函数按后代/绝代改写身份与继承。
*/
fun settleDeath(previous: GameState, fresh: GameState): String {
carryWorld(previous, fresh)
fresh.lifeNumber = previous.lifeNumber + 1
fresh.pastLifeSummary = previous.deathSummary.ifBlank {
Lifespan.lifeSummary(previous, "寿终")
}
fresh.karmaMarks.clear()
fresh.karmaMarks.addAll(previous.karmaMarks)
revengeMark(previous)?.let {
if (it!in fresh.karmaMarks) fresh.karmaMarks.add(it)
}
fresh.gameMode = previous.gameMode
val heir = livingChildren(previous)
.maxByOrNull { it.age}
HumanNature.carryToNextLife(previous, fresh, heir != null)
return if (heir!= null) {
// 后代继承续玩：身份/地点/家产（上限+遗产税）。
fresh.name = heir.name
fresh.age = heir.age.coerceAtLeast(12)
fresh.location = previous.location
fresh.background = previous.background
val gross = previous.silver.coerceIn(0, Civics.ESTATE_CAP)
val tax = gross * Civics.ESTATE_TAX_PERCENT / 100
fresh.silver = gross - tax + 30
fresh.playerFactionId = previous.playerFactionId
fresh.spouseName = ""
fresh.children.clear()
// 其余存活后代转为家人线索保留在纪事。
val siblings = livingChildren(previous)
.filter { it.name!= heir.name}
.joinToString("、") { it.name}
fresh.journal.add(0,
"继承续玩：你以" + heir.name + "（" + fresh.age +
"岁）身份承继家业，遗产" + gross + "两征税" + tax +
"两后到手。" +
if (siblings.isNotBlank()) "手足：" + siblings + "。" else "" +
(revengeMark(previous)?.let { "因果线索保留——" + it + "，报仇有门。"}?: ""))
"后代继承：" + heir.name + "承继家业续玩。"
} else {
// 绝代新档：出生地/出身纯随机，世界延续，无直接继承。
val seed = (previous.name.hashCode() * 31 +
previous.lifeNumber * 101 + previous.year) % 997
val roll = ((seed % 997) + 997) % 997
fresh.location = BIRTHPLACES[roll % BIRTHPLACES.size]
fresh.background = ORIGINS[roll / BIRTHPLACES.size % ORIGINS.size]
fresh.age = 16
fresh.silver = 30
fresh.playerFactionId = ""
fresh.spouseName = ""
fresh.children.clear()
fresh.journal.add(0,
"绝代新档：前世无后代存活，血脉断绝。新档随机出生于" +
fresh.location + "（" + fresh.background +
"），可能离前世十万八千里。世界仍是同一世界，" +
"前世只成传说：" + fresh.pastLifeSummary +
(revengeMark(previous)?.let {
"传说中留一笔因果——" + it + "，但新档无直接继承。"
}?: ""))
"绝代新档：随机出生于" + fresh.location + "。"
}
}

private fun trimJournal(state: GameState) {
while (state.journal.size > 200) {
state.journal.removeAt(state.journal.lastIndex)
}
}
}
