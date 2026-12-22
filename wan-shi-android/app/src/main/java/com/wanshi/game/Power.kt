package com.wanshi.game

import kotlin.random.Random

/**
* P4.32 权力系统：夺权多路径 + 政律颁布（用户授权自我迭代）。
*
* 皇帝不止科举一条路：
* - 起义：朱元璋式布衣起兵，招兵占城，割据建国称帝；
* - 自立为王：有领地军队者割据称王，不受朝廷节制；
* - 夺嫡政变：李世民式玄武门，皇室/王府出身夺嫡；
* - 谋权篡位：权臣宫变（Court 已有强行篡位，此处补权臣路线）；
* - 垂帘听政：女性角色外戚/太后路线（慈禧式听政、武则天式称帝）；
* - 禅让：民心极高、国运衰微，旧帝禅让；
* - 拥立傀儡：摄政者拥立幼主，挟天子令诸侯，不称帝亦掌天下。
* 每条路有门槛、代价、失败后果（悬赏/重伤/恶名/业力），因果记账。
*
* 政律颁布：掌权者（摄政/皇帝/垂帘/傀儡之主/割据王）可颁布政令，
* 税制/科举/禁武/崇道/灭佛/开海/均田/盐铁等，影响国运、治安、
* 民心（名声）、派系与势力格局；政令有持续效果与派系反弹，
* 不是按钮按完就没事。
*/
object Power {

val PATHS = listOf(
"起义：布衣招兵占城（需名声或乱世国运<55，银钱招兵）→割据→建国称帝",
"自立为王：有领地+军队，割据称王，不受朝廷节制",
"夺嫡：皇室宗亲/王府子弟，玄武门式政变夺嫡",
"篡位：权臣（尚书以上）宫变夺权，成败一线",
"垂帘：女性角色入宫/外戚路线，太后听政→武则天式称帝",
"禅让：民心≥85且国运<30，旧帝禅让，名正言顺",
"拥立傀儡：摄政者拥立幼主，挟天子令诸侯"
)

fun isPowerCommand(input: String): Boolean =
listOf(
"起义", "造反", "招兵买马", "攻城", "占城", "建国", "自立为王",
"割据", "夺嫡", "玄武门", "政变", "垂帘", "听政", "入宫",
"禅让", "拥立", "傀儡", "颁布", "政令", "新政", "废除政令",
"夺权", "我是女子", "我是男子", "定性别"
).any { input.contains(it)}

fun isRuler(state: GameState): Boolean =
state.courtRank >= 7 || state.powerPath in listOf("傀儡", "垂帘", "割据")

fun command(state: GameState, input: String, seed: Int): ActionOutcome {
val rng = Random(seed * 31L + 11)
return when {
input.contains("我是女子") || input.contains("定性别女") -> {
state.gender = "女"
ActionOutcome("此世你为女子。世道对女子多有束缚，" +
"但垂帘听政、武则天式称帝之路，皆为你敞开。", 0, true)
}
input.contains("我是男子") || input.contains("定性别男") -> {
state.gender = "男"
ActionOutcome("此世你为男子。", 0, true)
}
input.contains("颁布") || input.contains("政令") ||
input.contains("新政") || input.contains("废除政令") ->
decree(state, input)
input.contains("招兵买马") -> recruitRebels(state)
input.contains("攻城") || input.contains("占城") -> takeCity(state, rng)
input.contains("建国") -> foundNation(state)
input.contains("起义") || input.contains("造反") -> riseUp(state)
input.contains("自立为王") || input.contains("割据") -> secede(state)
input.contains("夺嫡") || input.contains("玄武门") ||
input.contains("政变") -> coup(state, rng)
input.contains("入宫") -> enterPalace(state)
input.contains("垂帘") || input.contains("听政") -> regency(state, rng)
input.contains("禅让") -> abdication(state)
input.contains("拥立") || input.contains("傀儡") -> puppet(state)
else -> ActionOutcome(
"夺权之路：\n" + PATHS.joinToString("\n") +
"\n当前：" + Court.rankLabel(state) +
(if (state.powerPath.isNotBlank())
" · 路线" else "") +
(if (state.rebelCities > 0)
" · 义军据城" + state.rebelCities + "座" else ""),
0, true)
}
}

// ---- 起义：朱元璋式 ----

private fun riseUp(state: GameState): ActionOutcome {
if (state.courtRank >= 8) return ActionOutcome("你已是皇帝，何须起义。", 0, false)
if (state.powerPath == "起义") return ActionOutcome(
"义军已起，据城" + state.rebelCities + "座。" +
"「招兵买马」扩军，「攻城」夺地，据三城可「建国」称帝。", 0, true)
if (state.nationalFortune >= 55 && state.reputation < 60)
return ActionOutcome(
"天下尚安（国运" + state.nationalFortune + "），民心未乱，" +
"此时起义是送死。等国运衰微、民怨沸腾，或先积攒名声≥60。",
0, false)
state.powerPath = "起义"
// 1611:起义恶名入账饱和不回绕(合1607口径),
// 脏档notoriety解码仅钳>=0近MAX旧+=30翻负,悬赏/
// 围剿/招揽阈值判定全错位。改Long加钳MAX,负值不
// 钳0,路线/悬赏单/文案逐字不变。
state.notoriety = (state.notoriety.toLong() + 30)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
state.bountyOrders += Consequences.Bounty(
"官府", 2000, "谋反起义", Relationships.absoluteDay(state)).encode()
return ActionOutcome(
"你揭竿而起，杀官开仓，流民景从！朝廷悬赏2000两。" +
"朱元璋起于布衣，靠的是一城一地打出来——招兵买马，攻城略地。",
240, true)
}

private fun recruitRebels(state: GameState): ActionOutcome {
if (state.powerPath!= "起义") return ActionOutcome(
"无义军可招。先「起义」，或走征兵（军团系统）。", 0, false)
if (state.silver < 200) return ActionOutcome(
"招兵需银钱200两犒军安家（现有" + state.silver + "）。", 0, false)
state.silver -= 200
state.grainStock += 50
state.merit += 20
return ActionOutcome(
"义军扩编，粮草+50，军势日盛。攻城夺地，以战养战。", 180, true)
}

private fun takeCity(state: GameState, rng: Random): ActionOutcome {
if (state.powerPath!= "起义") return ActionOutcome(
"攻城需先起义举旗。", 0, false)
val strength = state.grainStock + state.merit + state.reputation +
state.armyUnits.size * 40
val need = 120 + state.rebelCities * 120
if (strength < need) {
state.health = (state.health - 15).coerceAtLeast(0)
return ActionOutcome(
"攻城失利，义军折损，你负伤突围（气血-15）。" +
"军势" + strength + "/" + need + "，先招兵积粮再战。", 240, false)
}
state.rebelCities += 1
state.grainStock = (state.grainStock - 40).coerceAtLeast(0)
val loot = rng.nextInt(300, 801)
state.silver += loot
state.nationalFortune = (state.nationalFortune - 8).coerceAtLeast(0)
return ActionOutcome(
"义军攻克一城！开仓放粮，民心归附，缴获" + loot + "两。" +
"据城" + state.rebelCities + "座" +
if (state.rebelCities >= 3) "，已可「建国」称帝！"
else "，据三城可建国。", 300, true)
}

private fun foundNation(state: GameState): ActionOutcome {
if (state.powerPath!= "起义" || state.rebelCities < 3)
return ActionOutcome(
"建国需起义据城≥3（当前" + state.rebelCities + "）。", 0, false)
state.courtRank = 8
state.dynastyName = "大明" // 布衣开国，借朱元璋之号，立国号大明
state.dynastyFoundedYear = state.year
state.nationalFortune = 75
state.reputation = (state.reputation + 20).coerceAtMost(100)
return ActionOutcome(
"你据三城之地，筑坛祭天，建国称帝，国号大明！" +
"布衣而有天下，朱元璋之后，又一人。颁布政令，治理新朝吧。",
300, true)
}

// ---- 自立为王：割据 ----

private fun secede(state: GameState): ActionOutcome {
if (state.courtRank >= 8) return ActionOutcome("你已是皇帝。", 0, false)
if (state.territories.isEmpty() || state.armyUnits.isEmpty())
return ActionOutcome(
"割据需有领地与军队（领地" + state.territories.size +
"、军团" + state.armyUnits.size + "）。无地无兵，称王是笑话。",
0, false)
state.powerPath = "割据"
if (state.courtRank < 6) state.courtRank = 6
// 1615:割据恶名入账饱和不回绕(合1611口径),
// 脏档notoriety解码仅钳>=0近MAX旧+=20翻负,悬赏/
// 围剿/招揽阈值判定全错位。改Long加钳MAX,负值不
// 钳0,路线/悬赏单/文案逐字不变。
state.notoriety = (state.notoriety.toLong() + 20)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
state.bountyOrders += Consequences.Bounty(
"官府", 3000, "割据叛逆", Relationships.absoluteDay(state)).encode()
return ActionOutcome(
"你据地自立为王，不奉朝廷诏令！朝廷悬赏3000两，讨伐军迟早来。" +
"守住基业，或更进一步——称帝建国。", 240, true)
}

// ---- 夺嫡政变：李世民式 ----

private fun coup(state: GameState, rng: Random): ActionOutcome {
val royal = state.background in listOf("皇室宗亲", "王府子弟")
if (!royal && state.courtRank < 6) return ActionOutcome(
"夺嫡是皇家事：需皇室宗亲/王府子弟出身，或已封王。" +
"白身政变，禁军都进不去。", 0, false)
if (state.courtRank >= 8) return ActionOutcome("你已是皇帝。", 0, false)
val support = state.merit / 4 + state.reputation +
state.armyUnits.size * 25 +
(state.factionStanding["勋贵"]?: 0)
val chance = (0.25 + support / 400.0).coerceIn(0.1, 0.85)
return if (rng.nextDouble() < chance) {
state.courtRank = 8
state.powerPath = "政变"
state.dynastyFoundedYear = state.year
// 1619:政变成功恶名入账饱和不回绕(合1615口径),
// 脏档notoriety解码仅钳>=0近MAX旧+=25翻负,悬赏/
// 围剿/招揽阈值判定全错位。改Long加钳MAX,负值不
// 钳0,路线/文案逐字不变。
state.notoriety = (state.notoriety.toLong() + 25)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
ActionOutcome(
"玄武门之变！你伏兵宫门，诛太子、逼父皇退位，登基称帝。" +
"李世民之后，史书又添一笔——功过，后人评说。", 300, true)
} else {
state.health = (state.health - 35).coerceAtLeast(0)
// 1623:政变失败恶名入账饱和不回绕(合1619口径),
// 脏档notoriety解码仅钳>=0近MAX旧+=50翻负,悬赏/
// 围剿/招揽阈值判定全错位。改Long加钳MAX,负值不
// 钳0,健康/悬赏单/文案逐字不变。
state.notoriety = (state.notoriety.toLong() + 50)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
state.bountyOrders += Consequences.Bounty(
"官府", 5000, "夺嫡谋反", Relationships.absoluteDay(state)).encode()
ActionOutcome(
"政变败露，伏兵被反包围，你重伤逃出京城（气血-35），" +
"天下悬赏5000两。夺嫡失败者，史书只记一个「逆」字。",
300, false)
}
}

// ---- 垂帘听政：慈禧/武则天路线（女性角色） ----

private fun enterPalace(state: GameState): ActionOutcome {
if (state.gender!= "女") return ActionOutcome(
"入宫为妃是女子之路。先「我是女子」定此世性别，" +
"或走科举/起义等其他夺权路径。", 0, false)
if (state.powerPath == "垂帘") return ActionOutcome(
"你已在宫中。" + if (state.courtRank >= 7)
"垂帘听政，大权在握，可「颁布政令」，或更进一步称帝。"
else "积攒宫中势力与名声，待幼主登基，垂帘听政。", 0, true)
state.powerPath = "垂帘"
state.factionStanding["外戚"] =
((state.factionStanding["外戚"]?: 0) + 20).coerceAtMost(100)
return ActionOutcome(
"你入宫为妃，步步为营。宫墙之内没有刀光，只有笑里藏刀。" +
"外戚势力+20。待时机成熟，垂帘听政——慈禧走过的路，武则天走得更远。",
240, true)
}

private fun regency(state: GameState, rng: Random): ActionOutcome {
if (state.gender!= "女" || state.powerPath!= "垂帘")
return ActionOutcome("垂帘听政需女性角色先「入宫」。", 0, false)
if (state.courtRank >= 8) return ActionOutcome("你已称帝。", 0, false)
if (state.courtRank < 7) {
val support = (state.factionStanding["外戚"]?: 0) + state.reputation
if (support < 80 || state.nationalFortune >= 60)
return ActionOutcome(
"垂帘时机未到：需外戚势力+名声≥80（当前" + support +
"）且国运<60（当前" + state.nationalFortune +
"，幼主登基之时）。宫中经营，急不得。", 0, false)
state.courtRank = 7
return ActionOutcome(
"幼主登基，你以太后之尊垂帘听政，奏折先过你的手。" +
"慈禧之路已成——再进一步，便是武则天的路：称帝。",
300, true)
}
// 已垂帘：称帝（武则天式）或继续听政积累。
if (state.reputation < 75) return ActionOutcome(
"称帝需民心名声≥75（当前" + state.reputation +
"）。女子称帝，天下侧目，没有民心托底，必生大乱。", 0, false)
return if (rng.nextDouble() < 0.7) {
state.courtRank = 8
state.dynastyName = "大周"
state.dynastyFoundedYear = state.year
state.nationalFortune = 78
ActionOutcome(
"你改唐为周，登基称帝，国号大周！武则天之后，又一位女帝。" +
"无字碑立于朝堂，功过任人评说。", 300, true)
} else {
// 1627:垂帘称帝失败恶名入账饱和不回绕(合1623口径),
// 脏档notoriety解码仅钳>=0近MAX旧+=30翻负,悬赏/
// 围剿/招揽阈值判定全错位。改Long加钳MAX,负值不
// 钳0,称帝成功率/文案逐字不变。
state.notoriety = (state.notoriety.toLong() + 30)
.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
ActionOutcome(
"称帝之议激起宗室哗变，你暂退一步，继续垂帘听政，" +
"徐徐图之。", 300, false)
}
}

// ---- 禅让 / 拥立傀儡 ----

private fun abdication(state: GameState): ActionOutcome {
if (state.courtRank >= 8) return ActionOutcome("你已是皇帝。", 0, false)
if (state.reputation < 85 || state.nationalFortune >= 30)
return ActionOutcome(
"禅让需民心≥85（当前" + state.reputation + "）且国运<30（当前" +
state.nationalFortune + "）。民心未归，旧帝不会让贤。",
0, false)
state.courtRank = 8
state.powerPath = "禅让"
state.dynastyName = "新朝"
state.dynastyFoundedYear = state.year
state.nationalFortune = 85
return ActionOutcome(
"旧帝自知天命已移，筑坛禅让于你。名正言顺，四海归心，" +
"这是所有称帝之路里最干净的一条。", 300, true)
}

private fun puppet(state: GameState): ActionOutcome {
if (state.courtRank < 7) return ActionOutcome(
"拥立傀儡需先摄政掌权（当前" + Court.rankLabel(state) + "）。",
0, false)
if (state.courtRank >= 8) return ActionOutcome("你已是皇帝。", 0, false)
state.powerPath = "傀儡"
return ActionOutcome(
"你拥立幼主登基，自己摄政辅国，挟天子以令诸侯。" +
"不称帝而掌天下，曹操走过的路。政令皆出你手。",
240, true)
}

// ---- 政律颁布 ----

data class Decree(
val id: String, val name: String, val desc: String,
val fortune: Int, val security: Int, val reputation: Int,
val faction: String, val factionDelta: Int
)

val DECREES = listOf(
Decree("light_tax", "轻徭薄赋", "减税安民，国库虽空民心归", 6, 2, 8, "清流", 10),
Decree("heavy_tax", "加征赋税", "充盈国库，民怨暗生", -4, -3, -8, "勋贵", 5),
Decree("exam_expand", "扩大科举", "寒门入仕，士心归附", 5, 1, 6, "清流", 12),
Decree("ban_martial", "禁武令", "收缴民间兵器，江湖震动", 0, 8, -4, "江湖", -20),
Decree("honor_dao", "崇道", "尊道教为国教，宗门受益", 2, 0, 0, "宗门派", 15),
Decree("suppress_buddha", "灭佛", "拆寺收田充国库，佛门反弹", 4, -4, -6, "佛门", -30),
Decree("open_sea", "开海禁", "开海通商，商贾云集", 7, -1, 4, "商会", 15),
Decree("close_sea", "海禁", "闭关锁国，海疆安靖商路断", -3, 4, -2, "商会", -15),
Decree("equal_land", "均田令", "抑兼并分田地，豪强反扑", 6, -2, 10, "勋贵", -15),
Decree("salt_iron", "盐铁官营", "盐铁专营充国库，私盐猖獗", 5, -2, -3, "商会", -10),
Decree("military_colony", "屯田戍边", "军屯自给，边防稳固", 4, 6, 2, "勋贵", 8),
Decree("amnesty", "大赦天下", "赦免罪囚，民心大悦治安承压", 3, -5, 10, "清流", 5)
)

fun decree(state: GameState, input: String): ActionOutcome {
if (!isRuler(state)) return ActionOutcome(
"颁布政令需掌权：摄政/皇帝/垂帘听政/拥立傀儡/割据称王。" +
"当前" + Court.rankLabel(state) + "，政令出不了你的书房。\n" +
DECREES.joinToString("；") { it.name}, 0, false)
val today = Relationships.absoluteDay(state)
if (input.contains("废除")) {
val target = DECREES.firstOrNull {
input.contains(it.name) && it.id in state.policies
}?: return ActionOutcome(
"现行政令：" + activePolicyNames(state) + "。废除哪条？", 0, false)
state.policies.remove(target.id)
state.reputation = (state.reputation - 3).coerceIn(0, 100)
return ActionOutcome(
"废除「" + target.name + "」。朝令夕改，派系各有算盘，名声-3。",
120, true)
}
val target = DECREES.firstOrNull { input.contains(it.name)}
?: return ActionOutcome(
"可颁布政令：" + DECREES.joinToString("；") {
it.name + "（" + it.desc + "）"
} + "\n现行：" + activePolicyNames(state), 0, true)
if (target.id in state.policies) return ActionOutcome(
"「" + target.name + "」已在施行。", 0, false)
if (state.policyDay == today) return ActionOutcome(
"今日已颁一令，朝堂需要消化，明日再议。", 0, false)
state.policyDay = today
state.policies += target.id
state.nationalFortune =
(state.nationalFortune + target.fortune).coerceIn(0, 100)
state.townSecurity =
(state.townSecurity + target.security).coerceIn(0, 100)
state.reputation =
(state.reputation + target.reputation).coerceIn(0, 100)
state.factionStanding[target.faction] =
((state.factionStanding[target.faction]?: 0) +
target.factionDelta).coerceIn(-100, 100)
return ActionOutcome(
"颁布政令「" + target.name + "」：" + target.desc + "。" +
"国运" + signed(target.fortune) + "，治安" +
signed(target.security) + "，民心" + signed(target.reputation) +
"，" + target.faction + signed(target.factionDelta) +
"。政令持续生效，派系博弈才刚开始。", 180, true)
}

private fun signed(v: Int): String = if (v >= 0) "+$v" else "$v"

fun activePolicyNames(state: GameState): String =
if (state.policies.isEmpty()) "无"
else state.policies.mapNotNull { id ->
DECREES.firstOrNull { it.id == id}?.name
}.joinToString("、")

/** 政令持续效果：每日结算（国运微调、税收）。 */
fun settleDay(state: GameState): List<String> {
if (state.policies.isEmpty() ||!isRuler(state)) return emptyList()
val today = Relationships.absoluteDay(state)
if (state.policyDay == today) return emptyList()
// 每30日结算一次政令红利/代价，避免刷屏。
if (today % 30L!= 0L) return emptyList()
var tax = 0
if ("heavy_tax" in state.policies) tax += 200
if ("salt_iron" in state.policies) tax += 150
if ("open_sea" in state.policies) tax += 120
if ("light_tax" in state.policies) tax -= 50
if (tax!= 0) state.silver = (state.silver + tax).coerceAtLeast(0)
return if (tax!= 0) listOf(
"政令月结：国库" + signed(tax) + "两（现行：" +
activePolicyNames(state) + "）。")
else emptyList()
}

fun summary(state: GameState): String =
"权力：" + Court.rankLabel(state) +
(if (state.powerPath.isNotBlank()) " · 路线" else "") +
(if (state.rebelCities > 0) " · 义军据城" + state.rebelCities else "") +
" · 现行政令：" + activePolicyNames(state)
}
