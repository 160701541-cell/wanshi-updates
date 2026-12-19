package com.wanshi.game

/**
* 转世重生体系（用户 2026-12-16 拍板）。
*
* 入世路径四分，记忆是分水岭：
* 1) 新开局（fresh）：全新角色，没有前世记忆、没有因果账，
* 世界亦是新世界。玩家知道一切，角色什么都不知道。
* 2) 魂穿·投胎（soul_rebirth）：神魂投胎转世，保留前世记忆，
* 但婴儿之身承载不了——童年快进蒙太奇到少年，记忆随成长
* 渐醒（觉醒度随龄爬升，成年全醒）。出身/出生地随机或
* 花继承点选，资产不继承，恩怨只在心里。
* 3) 魂穿·夺舍寄宿（soul_possession）：神魂占他人躯壳，继承
* 宿主身份/户籍/家产/社会关系（旁人认的是这张脸），记忆
* 近乎全醒；代价是神魂排斥——躯壳本能抗拒，排斥过高损
* 气血、露破绽，须「稳固神魂」调息压制，随时间磨合消退。
* 神魂越强（前世境界越高）排斥越低；凡人神魂夺舍九死一生。
* 4) 身穿（body_cross）：整个人原样穿越到此界，身体/武道/
* 记忆全保留；但无身份无户籍、语言习俗陌生、银钱不通，
* 巡丁盘查、言语不通处处碰壁，须学本地话、办户籍立足。
* 后代承继（heir）是血脉续玩而非转世，见 Succession，保留。
*
* 前世记忆条目四类，真切影响玩法：
* - 识人（person）：故人亲疏怨恨记得，开局态度已定，「认人」可查。
* - 功法（technique）：修炼事半功倍，「重修<功法>」免学费重拾。
* - 地点（place）：故地熟路，赶路省时。
* - 恩怨（favor/grudge）：因果账本跨世，报恩报仇有门。
* 记忆强度 × 觉醒度 = 实际生效强度；未醒的记忆只是梦影。
*/
object Reincarnation {
enum class Path(val id: String, val label: String, val description: String) {
FRESH("fresh", "新开局",
"全新角色，无前世记忆、无因果，世界亦新。"),
HEIR("heir", "后代承继",
"血脉续玩：后代承继家业与因果，非转世。"),
SOUL_REBIRTH("soul_rebirth", "魂穿·投胎",
"投胎转世保留记忆，童年渐醒；出身随机，资产不继承。"),
SOUL_POSSESSION("soul_possession", "魂穿·夺舍寄宿",
"占他人躯壳，继承身份家产关系；神魂排斥须压制磨合。"),
BODY_CROSS("body_cross", "身穿",
"整个人原样穿越，身体记忆全留；无户籍、言语不通。")
}

fun pathOf(state: GameState): Path =
Path.values().firstOrNull { it.id == state.rebirthPath}?: Path.FRESH

/** 前世记忆条目：kind|subject|detail|strength(0..100)。 */
data class Memory(
val kind: String, val subject: String,
val detail: String, val strength: Int
) {
fun encode(): String = listOf(
kind, subject.replace("|", "·"), detail.replace("|", "·"),
strength.coerceIn(0, 100).toString()
).joinToString("|")

fun kindLabel(): String = when (kind) {
"person" -> "识人"; "technique" -> "功法"
"place" -> "地点"; "favor" -> "恩情"; "grudge" -> "仇怨"
else -> kind
}
}

fun memories(state: GameState): List<Memory> =
state.pastLifeMemories.mapNotNull { raw ->
val p = raw.split("|")
if (p.size < 4) null
else Memory(p[0], p[1], p[2], p[3].toIntOrNull()?: 0)
}

/** 实际生效强度：记忆强度 × 觉醒度，未醒只是梦影。 */
fun effective(state: GameState, memory: Memory): Int =
memory.strength * state.memoryAwakening.coerceIn(0, 100) / 100

fun memoryOf(state: GameState, kind: String, subject: String): Memory? =
memories(state).firstOrNull { it.kind == kind && it.subject == subject}

/**
* 收割前世记忆：故人（亲疏/怨恨最深者）、所修功法、常驻
* 故地、恩怨账本净额。强度随羁绊深浅，封顶 24 条。
*/
fun harvestMemories(previous: GameState): List<Memory> {
Relationships.ensure(previous)
val out = mutableListOf<Memory>()
previous.people
.map { person ->
val rel = Relationships.ofPerson(previous, person)
Triple(person, rel, kotlin.math.abs(rel.closeness) + rel.resentment)
}
.filter { it.third >= 15}
.sortedByDescending { it.third}
.take(6)
.forEach { (person, rel, weight) ->
out.add(Memory("person", person.name,
"前世" + person.occupation + "，亲近" + rel.closeness +
"、怨恨" + rel.resentment + "。" + person.lastMemory,
(30 + weight).coerceAtMost(100)))
}
previous.techniques.mapNotNull { Techniques.defOf(it)}
.take(6)
.forEach { def ->
out.add(Memory("technique", def.name,
"前世所修" + def.school + "功法，口诀心法犹记于心。",
if (def.id == previous.activeTechnique) 90 else 65))
}
out.add(Memory("place", previous.location,
"前世常驻之地，街巷道路历历在目。", 80))
previous.territories.take(3).forEach { raw ->
val name = raw.substringBefore("~").substringBefore("|")
if (name.isNotBlank() && name!= previous.location) {
out.add(Memory("place", name, "前世经营过的领地。", 70))
}
}
previous.people.forEach { person ->
val balance = HumanNature.balanceWith(previous, person.id)
when {
balance >= 20 -> out.add(Memory("favor", person.name,
"前世受其恩惠/施恩未了，净额" + balance + "。",
(40 + balance).coerceAtMost(100)))
balance <= -20 -> out.add(Memory("grudge", person.name,
"前世恩怨未了，净额" + balance + "，此仇此恨记得。",
(40 - balance).coerceAtMost(100)))
}
}
Succession.revengeMark(previous)?.let {
out.add(Memory("grudge", "血仇", it, 95))
}
return out.distinctBy { it.kind + "|" + it.subject}.take(24)
}

/** 功法记忆修炼加成：觉醒过半且记得功法，事半功倍 +15%。 */
fun memoryGainPercent(state: GameState): Int {
if (state.memoryAwakening < 50) return 100
val remembered = memories(state).any {
it.kind == "technique" && effective(state, it) >= 30
}
return if (remembered) 115 else 100
}

/** 地点记忆：去故地赶路省时至多三成，随觉醒度缩放。 */
fun familiarRouteMinutes(state: GameState, destination: String, base: Int): Int {
val memory = memoryOf(state, "place", destination)?: return base
val eff = effective(state, memory)
if (eff < 20) return base
val discount = eff * 30 / 100
return (base * (100 - discount) / 100).coerceAtLeast(5)
}

fun summary(state: GameState): String {
val path = pathOf(state)
if (path == Path.FRESH || state.pastLifeMemories.isEmpty()) {
return "入世路径：" + path.label + "。此身无前世记忆，" +
"一切从头认识这个世界。"
}
val awakened = memories(state).filter { effective(state, it) >= 20}
val sb = StringBuilder()
sb.append("入世路径：").append(path.label)
.append(" · 记忆觉醒").append(state.memoryAwakening).append("%")
if (state.soulRejection > 0) {
sb.append(" · 神魂排斥").append(state.soulRejection)
.append("（「稳固神魂」可压制）")
}
if (!state.identityRegistered) {
sb.append(" · 无户籍（「办理户籍」可立足）")
}
if (state.languageFamiliarity < 100) {
sb.append(" · 本地话熟悉").append(state.languageFamiliarity)
.append("%（「学本地话」精进）")
}
sb.append("\n已醒记忆").append(awakened.size).append("/")
.append(memories(state).size).append("条：")
awakened.take(12).forEach { memory ->
sb.append("\n")
.append(memory.subject).append("——").append(memory.detail)
}
if (awakened.size < memories(state).size) {
sb.append("\n其余记忆尚在梦影之中，随成长/磨合渐醒。")
}
return sb.toString()
}

fun isReincarnationCommand(input: String): Boolean =
listOf("前世记忆", "回忆前世", "前世故人", "认人", "重修",
"稳固神魂", "调息神魂", "学本地话", "办理户籍", "入世路径")
.any { input.contains(it)}

fun command(state: GameState, input: String): ActionOutcome = when {
input.contains("稳固神魂") || input.contains("调息神魂") ->
stabilizeSoul(state)
input.contains("学本地话") -> learnLanguage(state)
input.contains("办理户籍") -> registerIdentity(state)
input.contains("重修") -> relearnTechnique(state, input)
input.contains("认人") || input.contains("前世故人") ->
recognize(state, input)
else -> ActionOutcome(summary(state), 0, true)
}

private fun recognize(state: GameState, input: String): ActionOutcome {
val person = state.people.firstOrNull { input.contains(it.name)}
?: return ActionOutcome(
"你要认谁？如「认人周掌柜」。前世故人名单见「前世记忆」。",
0, false)
val memory = memoryOf(state, "person", person.name)
?: memoryOf(state, "grudge", person.name)
?: memoryOf(state, "favor", person.name)
?: return ActionOutcome(
person.name + "此人，你前世未曾深交，记忆里没有他。",
0, true)
val eff = effective(state, memory)
return if (eff < 20) {
ActionOutcome("看着" + person.name + "，只觉似曾相识，" +
"细节却在梦影里抓不住（记忆未醒）。", 10, true, -2)
} else {
ActionOutcome("你认出了" + person.name + "：" + memory.detail +
"（记忆强度" + eff + "）他却不认得今世的你。",
10, true, -2)
}
}

private fun relearnTechnique(state: GameState, input: String): ActionOutcome {
val memory = memories(state).firstOrNull {
it.kind == "technique" && input.contains(it.subject)
}?: return ActionOutcome(
"你前世记得的功法见「前世记忆」，如「重修引气诀」。",
0, false)
val def = Techniques.TECHNIQUES.firstOrNull { it.name == memory.subject}
?: return ActionOutcome("此功法今世无从重拾。", 0, false)
if (def.id in state.techniques) {
return ActionOutcome("你已重拾「" + def.name + "」，无需再修。", 0, false)
}
if (effective(state, memory) < 30) {
return ActionOutcome("「" + def.name + "」的口诀还在梦影里，" +
"记忆觉醒不足，强行重修恐走火入魔。", 0, false)
}
// 前世记忆免学费、免前置功法，但境界门槛仍在。
if (Cultivation.realmIndex(state) < def.minRealmIndex) {
return ActionOutcome("「" + def.name + "」口诀记得真切，" +
"但今世境界未到，强修无益。", 0, false)
}
state.techniques.add(def.id)
if (state.activeTechnique.isBlank()) state.activeTechnique = def.id
state.journal.add(0, "重修前世功法「" + def.name + "」，口诀如昨。")
return ActionOutcome("你默诵前世口诀，重拾「" + def.name +
"」，省了拜师学费与前置功夫。", 240, true, -15)
}

private fun stabilizeSoul(state: GameState): ActionOutcome {
if (state.soulRejection <= 0) {
return ActionOutcome("神魂与躯壳并无排斥，无需稳固。", 0, false)
}
val relief = 8 + Cultivation.realmIndex(state) * 4
state.soulRejection = (state.soulRejection - relief).coerceAtLeast(0)
state.memoryAwakening = (state.memoryAwakening + 2).coerceAtMost(100)
return ActionOutcome("你闭目调息，压下躯壳本能的抗拒，" +
"神魂排斥降至" + state.soulRejection + "。", 120, true, -12)
}

private fun learnLanguage(state: GameState): ActionOutcome {
if (state.languageFamiliarity >= 100) {
return ActionOutcome("本地话你已说得溜熟。", 0, false)
}
val gain = 6 + state.literacy / 20
state.languageFamiliarity =
(state.languageFamiliarity + gain).coerceAtMost(100)
return ActionOutcome("你跟着街坊学本地话、问风俗，熟悉度升至" +
state.languageFamiliarity + "%。", 120, true, -10)
}

private fun registerIdentity(state: GameState): ActionOutcome {
if (state.identityRegistered) {
return ActionOutcome("你本就有户籍在册。", 0, false)
}
if (state.languageFamiliarity < 40) {
return ActionOutcome("言语不通，衙门书吏听不懂你的来历。" +
"先「学本地话」到四成再来。", 0, false)
}
val cost = 30
if (state.silver < cost) {
return ActionOutcome("办理户籍路引需银" + cost +
"两打点，你囊中不足。", 0, false)
}
state.silver -= cost
state.identityRegistered = true
state.journal.add(0, "在衙门办下户籍路引，自此是本地在册之人。")
return ActionOutcome("你编了个来历、使了银钱，办下户籍路引（耗银" +
cost + "两）。自此盘查无碍，可置产应考。", 240, true, -15)
}

/**
* 每日结算：投胎记忆随龄渐醒；夺舍排斥磨合消退、过高反噬；
* 身穿语言耳濡目染、无户籍在城里遭盘查。每日只跑一次。
*/
fun settleDay(state: GameState, crossedYear: Boolean): List<String> {
if (state.dead) return emptyList()
val today = Relationships.absoluteDay(state)
if (state.rebirthSettleDay == today) return emptyList()
state.rebirthSettleDay = today
val entries = mutableListOf<String>()
when (pathOf(state)) {
Path.SOUL_REBIRTH -> {
// 记忆渐醒：少年快、成年全醒。
val target = when {
state.age >= 20 -> 100
state.age >= 16 -> 80 + (state.age - 16) * 5
state.age >= 12 -> 55 + (state.age - 12) * 6
else -> 20 + state.age * 3
}.coerceAtMost(100)
if (state.memoryAwakening < target) {
val before = state.memoryAwakening
state.memoryAwakening =
minOf(target, state.memoryAwakening + if (crossedYear) 9 else 1)
if (before < 50 && state.memoryAwakening >= 50) {
entries.add("前世记忆大半苏醒：故人功法故地，渐渐都想起来了。")
}
if (state.memoryAwakening >= 100 && before < 100) {
entries.add("前世记忆全然苏醒，你清楚记得自己是谁、从何而来。")
}
}
}
Path.SOUL_POSSESSION -> {
if (state.soulRejection > 0) {
// 磨合消退：每月约降 3 点。
if (today % 10L == 0L) {
state.soulRejection =
(state.soulRejection - 1).coerceAtLeast(0)
}
if (state.soulRejection >= 85) {
state.health = (state.health - 3).coerceAtLeast(1)
entries.add("神魂排斥剧烈，躯壳痉挛抗拒，气血受损。" +
"须尽快「稳固神魂」。")
} else if (state.soulRejection >= 65 && today % 7L == 0L) {
entries.add("夜里躯壳原主的残念翻涌，你言行偶露破绽，" +
"旁人看你的眼神多了几分狐疑。")
state.reputation = (state.reputation - 1).coerceAtLeast(0)
}
if (state.soulRejection == 0) {
entries.add("神魂与躯壳彻底磨合，再无排斥，" +
"这具身体自此真正是你的。")
}
}
if (state.memoryAwakening < 100 && today % 30L == 0L) {
state.memoryAwakening =
(state.memoryAwakening + 1).coerceAtMost(100)
}
}
Path.BODY_CROSS -> {
if (state.languageFamiliarity < 100 && today % 7L == 0L) {
state.languageFamiliarity =
(state.languageFamiliarity + 1).coerceAtMost(100)
}
if (!state.identityRegistered &&
state.location in listOf("青河县", "临江府", "修仙坊市") &&
today % 14L == 0L
) {
val fine = minOf(state.silver.coerceAtLeast(0), 5).coerceAtLeast(0)
state.silver -= fine
entries.add("巡丁盘查路引，你无户籍在册，" +
if (fine > 0) "被罚银" + fine + "两才脱身。"
else "好一番盘问才脱身。早办户籍为妙。")
}
}
else -> Unit
}
return entries
}

/**
* 转世入世结算（死亡后）：世界延续、世数+1、记忆收割，
* 按路径改写身份与代价。HEIR 走 Succession 血脉承继；
* FRESH 不走这里（新开局由调用方全新构造）。
* 返回结算文案。
*/
fun startNextLife(previous: GameState, fresh: GameState, path: Path): String {
require(path!= Path.FRESH) { "新开局不走转世结算"}
if (path == Path.HEIR) {
val text = Succession.settleDeath(previous, fresh)
fresh.dead = false
fresh.deathSummary = ""
if (fresh.health < 50) fresh.health = 50
if (fresh.stamina < 40) fresh.stamina = 40
fresh.playerIllness = 0
fresh.injuryLevel = 0
fresh.rebirthPath = Path.HEIR.id
fresh.pastLifeMemories.clear()
fresh.memoryAwakening = 0
fresh.soulRejection = 0
fresh.identityRegistered = true
fresh.languageFamiliarity = 100
fresh.hostIdentity = ""
return text
}
Succession.carryWorld(previous, fresh)
fresh.lifeNumber = previous.lifeNumber + 1
fresh.pastLifeSummary = previous.deathSummary.ifBlank {
Lifespan.lifeSummary(previous, "寿终")
}
fresh.karmaMarks.clear()
fresh.karmaMarks.addAll(previous.karmaMarks)
Succession.revengeMark(previous)?.let {
if (it!in fresh.karmaMarks) fresh.karmaMarks.add(it)
}
fresh.gameMode = previous.gameMode
HumanNature.carryToNextLife(previous, fresh, false)
// 前世记忆收割入魂。
val harvested = harvestMemories(previous)
fresh.pastLifeMemories.clear()
fresh.pastLifeMemories.addAll(harvested.map { it.encode()})
fresh.spouseName = ""
fresh.children.clear()
fresh.playerFactionId = ""
val seed = ((previous.name.hashCode() * 31 +
previous.lifeNumber * 101 + previous.year) % 997 + 997) % 997
val text = when (path) {
Path.SOUL_REBIRTH -> startSoulRebirth(previous, fresh, seed)
Path.SOUL_POSSESSION -> startPossession(previous, fresh, seed)
Path.BODY_CROSS -> startBodyCross(previous, fresh, seed)
else -> error("unreachable")
}
applyMemoryAttitudes(fresh)
fresh.dead = false
fresh.deathSummary = ""
if (fresh.health < 50) fresh.health = 50
if (fresh.stamina < 40) fresh.stamina = 40
fresh.playerIllness = 0
fresh.injuryLevel = 0
fresh.journal.add(0, text)
return text
}

/** 记忆影响开局态度：故人亲疏/恩怨先入为主（对方并不知情）。 */
private fun applyMemoryAttitudes(fresh: GameState) {
Relationships.ensure(fresh)
fresh.people.forEach { person ->
val personMemory = memoryOf(fresh, "person", person.name)
val grudge = memoryOf(fresh, "grudge", person.name)
val favor = memoryOf(fresh, "favor", person.name)
var closeness = 0
var resentment = 0
if (personMemory!= null) {
val eff = effective(fresh, personMemory)
closeness += eff / 12
}
if (favor!= null) closeness += effective(fresh, favor) / 10
if (grudge!= null) resentment += effective(fresh, grudge) / 8
if (closeness!= 0 || resentment!= 0) {
Relationships.changePerson(
fresh, person,
closenessDelta = closeness.coerceAtMost(12),
resentmentDelta = resentment.coerceAtMost(15)
)
}
}
}

private fun startSoulRebirth(
previous: GameState, fresh: GameState, seed: Int
): String {
fresh.rebirthPath = Path.SOUL_REBIRTH.id
fresh.location = Succession.BIRTHPLACES[seed % Succession.BIRTHPLACES.size]
fresh.background =
Succession.ORIGINS[seed / Succession.BIRTHPLACES.size % Succession.ORIGINS.size]
// 投胎：婴儿出生，童年快进蒙太奇到少年，记忆渐醒中。
fresh.age = 12
fresh.silver = 20
fresh.health = 85
fresh.stamina = 80
fresh.literacy = minOf(fresh.literacy, 15)
fresh.cultivation = 0
fresh.realmBreakthroughs = 0
fresh.techniques.clear()
fresh.activeTechnique = ""
fresh.memoryAwakening = 55
fresh.soulRejection = 0
fresh.identityRegistered = true
fresh.languageFamiliarity = 100
fresh.hostIdentity = ""
LifeBackgrounds.ensure(fresh)
return "魂穿投胎：第" + fresh.lifeNumber + "世，你投胎生于" +
fresh.location + "（" + fresh.background + "）。自幼便做些" +
"不属于自己的梦，十二岁这年，前世记忆渐渐苏醒大半——" +
"故人、功法、故地、恩怨，都还在。资产未随魂来，" +
"一切从头挣，但你知道该往哪里走。「前世记忆」可查。"
}

private fun startPossession(
previous: GameState, fresh: GameState, seed: Int
): String {
fresh.rebirthPath = Path.SOUL_POSSESSION.id
// 宿主：前世常驻地附近刚断气/重病的躯壳，确定性选取。
val candidates = previous.people.filter { it.location == previous.location}
.ifEmpty { previous.people }
// 无宿主（people 为空的异常档）不得除零崩溃卡死：降级投胎入世。
if (candidates.isEmpty()) return startSoulRebirth(previous, fresh, seed)
val host = candidates[seed % candidates.size]
fresh.name = host.name
fresh.age = 18 + seed % 28
fresh.background = host.occupation + "（夺舍寄宿）"
fresh.location = host.location
fresh.silver = host.wealth.coerceIn(10, 2000)
fresh.health = 60
fresh.stamina = 55
fresh.cultivation = 0
fresh.realmBreakthroughs = 0
fresh.techniques.clear()
fresh.activeTechnique = ""
fresh.hostIdentity = host.name + "·" + host.occupation
fresh.identityRegistered = true
fresh.languageFamiliarity = 100
fresh.memoryAwakening = 85
// 神魂排斥：前世境界越高神魂越强，排斥越低；凡人夺舍最凶险。
val soulStrength = Cultivation.realmIndex(previous) * 12 +
minOf(previous.age / 4, 20)
fresh.soulRejection = (85 - soulStrength).coerceIn(25, 85)
// 继承宿主社会关系：旁人认这张脸，同地之人先有亲近底子。
Relationships.ensure(fresh)
fresh.people.forEach { person ->
if (person.id == host.id) {
person.lastMemory = "（躯壳原主，神魂已散）"
} else if (person.location == host.location) {
Relationships.changePerson(fresh, person, closenessDelta = 15)
}
}
LifeBackgrounds.ensure(fresh)
return "魂穿夺舍：第" + fresh.lifeNumber + "世，你的神魂占了" +
host.name + "（" + host.occupation + "，" + fresh.age +
"岁）的躯壳。户籍家产社会关系一并继承，旁人只认这张脸；" +
"前世记忆近乎全醒。代价是神魂排斥" + fresh.soulRejection +
"——躯壳本能抗拒，须「稳固神魂」压制磨合，" +
"排斥过高会损气血、露破绽。宿主的家人故旧，也成了你的。"
}

private fun startBodyCross(
previous: GameState, fresh: GameState, seed: Int
): String {
fresh.rebirthPath = Path.BODY_CROSS.id
// 身穿：整个人原样穿越，身体/武道/记忆全保留。
fresh.name = previous.name
fresh.age = previous.age.coerceIn(16, 60)
fresh.background = "身穿异客（无户籍）"
fresh.location = Succession.BIRTHPLACES[seed % Succession.BIRTHPLACES.size]
fresh.health = previous.health.coerceIn(50, 100)
fresh.stamina = previous.stamina.coerceIn(40, 100)
fresh.literacy = previous.literacy
fresh.herbalism = previous.herbalism
fresh.martialPower = previous.martialPower
fresh.martialBreakthroughs = previous.martialBreakthroughs
fresh.bodyPower = previous.bodyPower
fresh.bodyBreakthroughs = previous.bodyBreakthroughs
// 此界灵气规则不同，修为散去大半，功法口诀记得可重修。
fresh.cultivation = previous.cultivation / 4
fresh.realmBreakthroughs = Cultivation.derivedRealmIndex(fresh.cultivation)
fresh.techniques.clear()
fresh.activeTechnique = ""
fresh.silver = 0
fresh.inventory.clear()
fresh.inventory["粗布衣衫"] = 1
fresh.family.clear()
fresh.childhood.clear()
fresh.memoryAwakening = 100
fresh.soulRejection = 0
fresh.identityRegistered = false
fresh.languageFamiliarity = 25
fresh.hostIdentity = ""
return "身穿：第" + fresh.lifeNumber + "世，你整个人原样坠入" +
fresh.location + "附近。身体、武道、记忆全在，修为却因" +
"此界灵气规则散去大半；银钱不通、身无户籍、言语只通" +
"二成半，风俗礼法一概陌生。先「学本地话」、攒钱" +
"「办理户籍」，才能在此界立足。"
}
}
