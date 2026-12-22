package com.wanshi.game

import kotlin.math.abs

/**
* 人性因果系统：千人千面，恩怨记账，报应不爽。
*
* 性格欲望参数（0..100）：贪婪/知足/恩义/记仇/野心/色欲/忠诚/诚信。
* 由 NPC 稳定 ID 确定性派生（同人同性、跨存档不变）+ 职业偏置，
* 特殊人物/测试可经 [setTraits] 覆盖并入存档。性格不是标签：
* 它驱动交易定价（贪婪掌柜坑人、恩人给折扣）、救人后果
* （重恩义者报恩、白眼狼恩将仇报）、雇人忠诚（偷窃/护主）、
* 婚姻（色欲高忠诚低者背叛、忠诚知足者家和万事兴）、
* 势力兴衰（野心贪婪的当权者推高国运或祸乱）。
*
* 因果账本：谁对谁做了什么全记录（[LedgerEntry]），可追溯查询
* （指令「因果账本」「看人品+人名」），恩仇有净额结算，
* 跨世保留——后代承继家业也承继恩仇，绝代转世账本成传说。
* magnitude 带符号：正=施恩，负=加害。净额为正表示对方欠你。
*/
object HumanNature {

data class Traits(
val greed: Int, // 贪婪
val contentment: Int, // 知足
val gratitude: Int, // 恩义（知恩图报）
val grudging: Int, // 记仇
val ambition: Int, // 野心
val lust: Int, // 色欲
val loyalty: Int, // 忠诚
val honesty: Int // 诚信
) {
fun encode(): String = listOf(
greed, contentment, gratitude, grudging,
ambition, lust, loyalty, honesty
).joinToString(",")

/** 人品定性：千奇百怪先给个说法，数值才是真驱动。 */
fun archetype(): String = when {
greed >= 70 && loyalty <= 35 -> "吃着碗里看着锅里"
greed >= 75 && honesty <= 35 -> "见利忘义"
greed >= 70 -> "贪得无厌"
gratitude >= 70 && loyalty >= 60 -> "重情重义"
contentment >= 70 && greed <= 35 -> "知足常乐"
grudging >= 75 -> "睚眦必报"
ambition >= 75 -> "野心勃勃"
lust >= 75 && loyalty <= 40 -> "风流多情"
honesty >= 70 && greed <= 45 -> "老实本分"
loyalty >= 75 -> "忠心耿耿"
else -> "寻常百姓"
}

fun summary(): String =
archetype() + "（贪婪" + greed + "·知足" + contentment +
"·恩义" + gratitude + "·记仇" + grudging + "·野心" + ambition +
"·色欲" + lust + "·忠诚" + loyalty + "·诚信" + honesty + "）"

companion object {
fun decode(encoded: String?): Traits? {
val parts = encoded?.split(",")?.map { it.trim().toIntOrNull()}
?: return null
if (parts.size!= 8 || parts.any { it == null}) return null
val v = parts.filterNotNull().map { it.coerceIn(0, 100)}
return Traits(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7])
}
}
}

/** 确定性派生：同 ID 同性格，职业只做偏置不决定命运。 */
fun derive(id: String, occupation: String = ""): Traits {
fun roll(salt: Int): Int {
var h = id.hashCode() * 31 + salt * 2654435761L.toInt()
h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
return 15 + ((h % 66) + 66) % 66 // 15..80
}
var greed = roll(1); var contentment = roll(2); var gratitude = roll(3)
var grudging = roll(4); var ambition = roll(5); var lust = roll(6)
var loyalty = roll(7); var honesty = roll(8)
when (occupation) {
"商贩", "县城商贩", "府城商贩", "边塞商贩", "渔港商贩", "修士商贩" -> {
greed += 12; ambition += 8; contentment -= 8
}
"医者", "药谷医者", "药农" -> { gratitude += 10; honesty += 8; greed -= 8}
"农户", "渔户", "猎户", "采药人" -> { contentment += 10; ambition -= 10}
"读书人" -> { ambition += 10; honesty += 6; lust -= 5}
"修士", "化形妖修" -> { ambition += 15; contentment -= 10; grudging += 5}
"边军守卒" -> { loyalty += 15; honesty += 5}
"工匠", "船老大" -> { honesty += 8; loyalty += 5}
}
fun c(v: Int) = v.coerceIn(0, 100)
return Traits(
c(greed), c(contentment), c(gratitude), c(grudging),
c(ambition), c(lust), c(loyalty), c(honesty)
)
}

fun traitsOf(state: GameState, person: PersonState): Traits =
Traits.decode(state.npcTraits[person.id])
?: derive(person.id, person.occupation)

fun traitsOfName(state: GameState, key: String): Traits =
Traits.decode(state.npcTraits[key])?: derive(key)

fun setTraits(state: GameState, id: String, traits: Traits) {
state.npcTraits[id] = traits.encode()
}

// ---- 因果账本 ---------------------------------------------------

data class LedgerEntry(
val day: Long, val life: Int,
val actorId: String, val actorName: String,
val targetId: String, val targetName: String,
val kind: String, val magnitude: Int,
val note: String, var settled: Boolean = false
) {
fun encode(): String = listOf(
day.toString(), life.toString(), actorId, actorName,
targetId, targetName, kind, magnitude.toString(), note,
if (settled) "1" else "0"
).joinToString(SEP) { escape(it)}

fun text(): String =
"第" + life + "世·" + actorName + "→" + targetName + "「" + kind +
(if (magnitude >= 0) " 恩+" else " 仇") + magnitude + "」" + note +
if (settled) "（已了）" else "（未了）"

companion object {
fun decode(encoded: String): LedgerEntry? {
val f = encoded.split(SEP).map { unescape(it)}
if (f.size < 10) return null
return LedgerEntry(
day = f[0].toLongOrNull()?: return null,
life = f[1].toIntOrNull()?: 1,
actorId = f[2], actorName = f[3],
targetId = f[4], targetName = f[5],
kind = f[6], magnitude = f[7].toIntOrNull()?: return null,
note = f[8], settled = f[9] == "1"
)
}
}
}

private const val SEP = "\u001F"
private const val LEDGER_CAP = 400

fun entries(state: GameState): MutableList<LedgerEntry> =
state.karmaLedger.mapNotNull { LedgerEntry.decode(it)}.toMutableList()

private fun saveEntries(state: GameState, list: List<LedgerEntry>) {
val trimmed = if (list.size > LEDGER_CAP)
list.filter {!it.settled} + list.filter { it.settled}
.takeLast((LEDGER_CAP - list.count {!it.settled}).coerceAtLeast(0))
else list
state.karmaLedger.clear()
state.karmaLedger.addAll(trimmed.map { it.encode()})
}

/** 记一笔因果。magnitude 正=施恩、负=加害，绝对值即分量。 */
fun record(
state: GameState, actorId: String, actorName: String,
targetId: String, targetName: String,
kind: String, magnitude: Int, note: String, settled: Boolean = false
): LedgerEntry {
val entry = LedgerEntry(
Relationships.absoluteDay(state), state.lifeNumber,
actorId, actorName, targetId, targetName,
kind, magnitude.coerceIn(-200, 200), note, settled
)
val list = entries(state)
list.add(entry)
saveEntries(state, list)
return entry
}

fun recordFromPlayer(
state: GameState, person: PersonState,
kind: String, magnitude: Int, note: String
): LedgerEntry = record(
state, Relationships.PLAYER_ID, state.name,
person.id, person.name, kind, magnitude, note
)

fun recordToPlayer(
state: GameState, person: PersonState,
kind: String, magnitude: Int, note: String, settled: Boolean = true
): LedgerEntry = record(
state, person.id, person.name,
Relationships.PLAYER_ID, state.name, kind, magnitude, note, settled
)

/**
* 与某 NPC 的因果净额：正=他欠你的恩，负=你欠他的（他记你的仇）。
* 救命+50、他报恩+30 后净额剩 20；他坑你-20 则净额+20（他欠你一个交代）。
*/
fun balanceWith(state: GameState, npcId: String): Int {
var net = 0
for (e in entries(state)) {
if (e.actorId == Relationships.PLAYER_ID && e.targetId == npcId) net += e.magnitude
if (e.actorId == npcId && e.targetId == Relationships.PLAYER_ID) net -= e.magnitude
}
return net
}

fun ledgerText(state: GameState, limit: Int = 12): String {
val list = entries(state)
if (list.isEmpty()) return "因果账本空空如也——你还没和谁结下恩怨。救人、赠礼、作恶、被坑，都会记在这里。"
val recent = list.takeLast(limit).reversed()
val unsettled = list.count {!it.settled}
return "共" + list.size + "笔，未了" + unsettled + "笔。\n" +
recent.joinToString("\n") { it.text()}
}

// ---- 交易：贪婪坑人，恩人让利 -----------------------------------

/**
* 商家性格与因果对价格的影响（百分比）。
* 买入：贪婪不诚信者抬价，欠你恩情者让利；卖出反之。
* 上限保证买低卖高刷钱环不存在（卖价基数仅市价六成）。
*/
fun pricePercent(state: GameState, merchant: PersonState, buying: Boolean): Int {
val t = traitsOf(state, merchant)
val balance = balanceWith(state, merchant.id)
val trust = Relationships.ofPerson(state, merchant).trust
return if (buying) {
((t.greed - 55) / 3 + (50 - t.honesty) / 4 - balance / 8 - trust / 12)
.coerceIn(-25, 35)
} else {
(-(t.greed - 55) / 3 + (t.honesty - 50) / 5 + balance / 8 + trust / 15)
.coerceIn(-30, 20)
}
}

fun adjustPrice(state: GameState, merchant: PersonState, buying: Boolean, base: Int): Int {
val pct = pricePercent(state, merchant, buying)
return PriceGuard.scalePercent(base, 100 + pct)
}

// ---- 指令：看人品 / 因果账本 / 救助接济 --------------------------

fun isHumanNatureCommand(input: String): Boolean =
input.contains("因果账本") || input.contains("查因果") ||
input.startsWith("看人品") || input.startsWith("救助") ||
input.startsWith("接济") || input.startsWith("施舍")

fun command(state: GameState, input: String): ActionOutcome {
if (input.contains("因果账本") || input.contains("查因果")) {
return ActionOutcome(ledgerText(state), 5, true)
}
val person = state.people
.filter { input.contains(it.name)}
.maxByOrNull { it.name.length}
?: return ActionOutcome(
"你要对谁？写清名字，如「看人品周掌柜」「救助赵伯」。在场的人：" +
state.people.filter { it.location == state.location}
.joinToString("、") { it.name}.ifBlank { "（无人）"},
0, false
)
if (input.startsWith("看人品")) {
val t = traitsOf(state, person)
val balance = balanceWith(state, person.id)
val balanceText = when {
balance > 0 -> "他欠你恩情" + balance + "分"
balance < 0 -> "你欠他" + (-balance) + "分，他心里记着"
else -> "与你恩怨两清"
}
return ActionOutcome(
person.name + "（" + person.occupation + "）人品：" + t.summary() +
"。" + balanceText + "。人品是天性，怎么对你还要看你怎么对他。",
5, true, -1
)
}
// 救助/接济/施舍：花银子结善缘——是福是祸看对方人品。
if (person.location!= state.location) {
return ActionOutcome(
person.name + "现在在" + person.location + "，不在你所在的" +
state.location + "。救人也得人在眼前。", 0, false
)
}
val cost = when {
input.startsWith("救助") -> 30
input.startsWith("接济") -> 15
else -> 5
}
if (state.silver < cost) {
return ActionOutcome(
"救助需银" + cost + "两，你只有" + state.silver + "两。心有余而力不足。",
0, false
)
}
state.silver -= cost
// 1563:救助入受助者wealth饱和不回绕(合1021/1039/1555/1559
// 口径),cost固定5/15/30但wealth解码无钳:近MAX旧+=cost
// 翻负,受助者反成负翁且报恩gift=wealth/4随之归零。改
// Long加钳MAX,负wealth不钳0,扣银/文案/因果账逐字不变
// (饱和余数无账另刀)。
person.wealth = (person.wealth.toLong() + cost)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
val kind = if (input.startsWith("救助")) "救命之恩" else "接济之恩"
val magnitude = cost + 20
recordFromPlayer(state, person, kind, magnitude,
"你花银" + cost + "两" + (if (kind == "救命之恩") "救他于危难" else "接济他的难处"))
Relationships.changePerson(
state, person, closenessDelta = 6, trustDelta = 4
)
state.karma += 2
state.reputation = (state.reputation + 1).coerceAtMost(100)
NpcMemories.remember(person, "在我最难的时候帮过我", state.dateText(), state.location)
val t = traitsOf(state, person)
val hint = when {
t.gratitude >= 65 -> person.name + "眼眶发红，攥着你的手半天说不出话——这份恩，他记下了。"
t.greed >= 70 && t.gratitude <= 35 ->
person.name + "接过银子，眼睛却还往你钱袋上瞟。救人救出祸还是福，难说。"
else -> person.name + "连声道谢，把这份情记在了心里。"
}
return ActionOutcome(
"你花银" + cost + "两" + (if (kind == "救命之恩") "救下" else "接济了") +
person.name + "。" + hint + "（因果账本已记" + kind + "+" + magnitude + "）",
30, true, -3
)
}

// ---- 每日结算：报恩 / 恩将仇报 / 记仇报复 / 雇人 / 婚姻 / 势力 ----

private fun roll(entry: LedgerEntry, salt: Int): Int {
var h = (entry.actorId + entry.targetId + entry.kind).hashCode() * 31 +
entry.day.toInt() * 131 + salt * 17
h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
return ((h % 31) + 31) % 31 - 15 // -15..15
}

/**
* 每日因果结算（同日重复调用只跑一次）。返回纪事条目。
* 恩：满 3 日后按恩义/忠诚/贪婪判定报恩、无声或恩将仇报；
* 仇：满 5 日后记仇者报复，豁达者放下；
* 月结：伙计忠诚、配偶忠贞、国运兴衰。
*/
fun settleDay(state: GameState): List<String> {
val today = Relationships.absoluteDay(state)
if (state.karmaSettleDay == today) return emptyList()
val firstRun = state.karmaSettleDay < 0
val previousDay = state.karmaSettleDay
state.karmaSettleDay = today
if (firstRun || state.dead) return emptyList()
val out = mutableListOf<String>()
val list = entries(state)
var changed = false
for (entry in list.toList()) {
if (entry.settled) continue
val age = today - entry.day
// 你施的恩，到了见人品的时候。
if (entry.actorId == Relationships.PLAYER_ID && entry.magnitude > 0 && age >= 3) {
val person = state.people.firstOrNull { it.id == entry.targetId}?: continue
val t = traitsOf(state, person)
val score = t.gratitude * 7 / 10 + t.loyalty * 3 / 10 -
t.greed * 4 / 10 + roll(entry, 1)
entry.settled = true; changed = true
when {
score >= 42 -> {
val gift = minOf(person.wealth / 4, entry.magnitude)
.coerceAtLeast(0)
person.wealth -= gift
state.silver += gift
Relationships.changePerson(
state, person, closenessDelta = 8, trustDelta = 6
)
list.add(LedgerEntry(
today, state.lifeNumber, person.id, person.name,
Relationships.PLAYER_ID, state.name, "报恩",
entry.magnitude * 4 / 5,
person.name + "登门报恩，送来银" + gift + "两", true
))
out.add("「报恩」" + person.name + "登门道谢：「当日之恩，没齿难忘。」" +
"送来银" + gift + "两，往后有事尽管开口。")
}
score <= 8 && t.greed >= 60 -> {
val stolen = minOf(state.silver.coerceAtLeast(0), entry.magnitude / 2 + 5).coerceAtLeast(0)
state.silver -= stolen
// 1567:恩将仇报卷银入卷银者wealth饱和不回绕(合1021/1039/
// 1555/1559/1563口径),stolen=min(现银,magnitude/2+5)>=0
// 但wealth解码无钳:近MAX旧+=stolen翻负,卷银者反成负翁
// 且后续报恩gift=wealth/4随之归零。改Long加钳MAX,负
// wealth不钳0,扣银/文案/因果账逐字不变(饱和余数无账另刀)。
person.wealth = (person.wealth.toLong() + stolen)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
state.reputation = (state.reputation - 3).coerceAtLeast(0)
Relationships.changePerson(
state, person, closenessDelta = -10, resentmentDelta = 10
)
list.add(LedgerEntry(
today, state.lifeNumber, person.id, person.name,
Relationships.PLAYER_ID, state.name, "恩将仇报",
-entry.magnitude / 2,
"你救了他，他却趁你不备卷走银" + stolen + "两，还四处编排你", true
))
out.add("「恩将仇报」农夫与蛇——你当日帮过的" + person.name +
"竟趁你不备卷走银" + stolen + "两，还四处编排你的不是。" +
"救人之前，先看人品。")
}
else -> {
Relationships.changePerson(state, person, closenessDelta = 2)
out.add(person.name + "托人捎了句谢，恩情算是记下了，只是无力回报。")
}
}
}
// 你结的仇，记仇的人不会忘。
if (entry.actorId == Relationships.PLAYER_ID && entry.magnitude < 0 && age >= 5) {
val person = state.people.firstOrNull { it.id == entry.targetId}?: continue
val t = traitsOf(state, person)
entry.settled = true; changed = true
if (t.grudging >= 60) {
val loss = minOf(state.silver.coerceAtLeast(0), abs(entry.magnitude) / 2 + 5).coerceAtLeast(0)
state.silver -= loss
state.reputation = (state.reputation - 4).coerceAtLeast(0)
Relationships.changePerson(
state, person, resentmentDelta = 8
)
list.add(LedgerEntry(
today, state.lifeNumber, person.id, person.name,
Relationships.PLAYER_ID, state.name, "报复",
entry.magnitude / 2,
person.name + "寻机报复，你损失银" + loss + "两、名声受损", true
))
out.add("「报复」" + person.name + "是睚眦必报的性子——你当日结的仇，他寻机报了回来，" +
"你损失银" + loss + "两，名声也受了损。")
} else {
Relationships.changePerson(state, person, resentmentDelta = -6)
out.add(person.name + "终究是豁达之人，当日的过节，他放下了。")
}
}
}
if (changed) saveEntries(state, list)
// 月结：伙计、配偶、国运。
if (today / 30L > previousDay / 30L) {
out.addAll(settleEmployees(state, today))
out.addAll(settleSpouse(state, today))
out.addAll(settleRealm(state, today))
}
return out
}

/** 伙计忠诚：忠心护主，奸猾偷窃。雇人时定忠诚，月结见分晓。 */
fun onHire(state: GameState, seed: Int): String {
val loyalty = 20 + ((seed * 37 + state.employees * 91) % 71 + 71) % 71
val n = state.employees.coerceAtLeast(1)
state.employeeLoyalty =
((state.employeeLoyalty * (n - 1)) + loyalty) / n
return when {
loyalty >= 70 -> "新伙计看着忠厚老实，眼里有活。"
loyalty <= 35 -> "新伙计眼珠子滴溜乱转，你心里有点打鼓——用人不疑，疑人不用？"
else -> "新伙计手脚麻利，先干着看。"
}
}

private fun settleEmployees(state: GameState, today: Long): List<String> {
if (state.employees <= 0) return emptyList()
return when {
state.employeeLoyalty <= 35 -> {
val stolen = minOf(state.silver.coerceAtLeast(0), 10 + state.employees * 8).coerceAtLeast(0)
state.silver -= stolen
state.businessReputation =
(state.businessReputation - 4).coerceAtLeast(0)
record(state, "employees", "伙计", Relationships.PLAYER_ID,
state.name, "伙计偷窃", -20,
"伙计手脚不干净，账房少了银" + stolen + "两", settled = true)
listOf("「伙计偷窃」账房对不上账，少了银" + stolen +
"两。伙计忠诚只有" + state.employeeLoyalty +
"——雇人之前，先掂量人品。")
}
state.employeeLoyalty >= 72 -> {
state.businessReputation =
(state.businessReputation + 3).coerceAtMost(100)
listOf("伙计们忠心耿耿，夜里还主动守铺，客人夸你会用人。产业声誉+3。")
}
else -> emptyList()
}
}

/** 配偶忠贞：色欲高忠诚低者生异心，忠诚知足者家和万事兴。 */
private fun settleSpouse(state: GameState, today: Long): List<String> {
if (state.spouseName.isBlank()) return emptyList()
val t = traitsOfName(state, "spouse:" + state.spouseName)
val lastBetrayal = entries(state)
.filter { it.kind == "婚姻背叛"}.maxOfOrNull { it.day}?: -10000
return when {
t.lust >= 70 && t.loyalty <= 35 && today - lastBetrayal >= 180 -> {
state.reputation = (state.reputation - 6).coerceAtLeast(0)
record(state, "spouse", state.spouseName,
Relationships.PLAYER_ID, state.name, "婚姻背叛", -60,
state.spouseName + "与人有了私情，风言风语传遍街坊", settled = true)
listOf("「婚姻背叛」风言风语传进你耳朵：" + state.spouseName +
"与人走得太近了。吃着碗里看着锅里——名声受损，家宅不宁。" +
"（其人品：" + t.archetype() + "）")
}
t.loyalty >= 72 && t.contentment >= 55 -> {
val gain = 5 + state.businessTier * 5
state.silver += gain
listOf("家和万事兴：" + state.spouseName +
"把家里打理得井井有条，还攒下银" + gain + "两。")
}
else -> emptyList()
}
}

/** 当权者人性推国运：野心能兴邦，贪婪能亡国。 */
private fun settleRealm(state: GameState, today: Long): List<String> {
val ruler = derive("ruler:" + state.dynastyName + ":" + state.dynastyFoundedYear)
val drift = when {
ruler.greed >= 70 && ruler.honesty <= 35 -> -2
ruler.ambition >= 65 && ruler.loyalty >= 50 -> 2
ruler.contentment >= 65 -> 1
else -> 0
}
if (drift == 0) return emptyList()
val before = state.nationalFortune
state.nationalFortune = (state.nationalFortune + drift).coerceIn(0, 100)
if (drift < 0) state.hazardCoup = (state.hazardCoup + 2).coerceAtMost(100)
return if (today % 360L == 0L && state.nationalFortune!= before) {
listOf(
if (drift < 0) "朝堂之上贪墨成风，国运" + before + "→" +
state.nationalFortune + "，民间怨声渐起。"
else "君臣有为，国运" + before + "→" + state.nationalFortune +
"，天下气象一新。"
)
} else emptyList()
}

// ---- 跨世：恩仇随血脉走 ------------------------------------------

/**
* 死亡承继时调用：账本与性格覆盖整体带入新世；
* 后代承继时，NPC 对先人的恩仇折算进与后代的初始关系
* （恩人的孩子受优待，仇家的孩子被记恨）。绝代则只留传说。
*/
fun carryToNextLife(previous: GameState, fresh: GameState, heir: Boolean) {
fresh.karmaLedger.clear()
fresh.karmaLedger.addAll(previous.karmaLedger)
fresh.npcTraits.clear()
fresh.npcTraits.putAll(previous.npcTraits)
fresh.employeeLoyalty = previous.employeeLoyalty
if (!heir) return
Relationships.ensure(fresh)
for (person in fresh.people) {
val balance = balanceWith(previous, person.id)
if (balance == 0) continue
val rel = Relationships.ofPerson(fresh, person)
if (balance > 0) {
rel.apply(
closenessDelta = (balance / 5).coerceAtMost(20),
trustDelta = (balance / 8).coerceAtMost(12)
)
} else {
rel.apply(
closenessDelta = (balance / 5).coerceAtLeast(-20),
resentmentDelta = (-balance / 4).coerceAtMost(25)
)
}
person.affinity = rel.closeness
}
}

private fun escape(value: String): String = value
.replace("\\", "\\\\").replace(SEP, "\\u001F").replace("\n", "\\n")

private fun unescape(value: String): String {
if (!value.contains('\\')) return value
val out = StringBuilder(value.length)
var i = 0
while (i < value.length) {
val c = value[i]
if (c == '\\' && i + 1 < value.length) {
when {
value[i + 1] == '\\' -> { out.append('\\'); i += 2}
value[i + 1] == 'n' -> { out.append('\n'); i += 2}
value.startsWith("\\u001F", i) -> { out.append(SEP); i += 6}
else -> { out.append(c); i += 1}
}
} else { out.append(c); i += 1}
}
return out.toString()
}
}
