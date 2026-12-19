package com.wanshi.game

import kotlin.random.Random

/**
* P4.30 事件池 + 经营产业 + 自由行动兜底（用户强调）。
*
* 不是时间问题，是玩法本身：想在游戏里做什么都可以。
* - 事件池：按行为/身份/地点/势力触发后果事件，数据表驱动
* （触发条件/权重/后果链/冷却），自由但不可能安然无恙。
* - 经营链：摆摊自卖→租商铺→开酒楼→自建产业，雇人/进货/
* 定价/声誉/同行竞争/官府税费/地痞保护费/火灾盗窃事件。
* 营生百业：农工商医匠渔猎镖局当铺钱庄等职业链与产业升级。
* - 自由行动：文本指令广覆盖现实行为；解析不到的给世界内
* 合理回应与相近可执行选项。填 API 时模型在引擎框架内
* 判定（事实门控/资产守恒/因果记账，见 NpcApi），未填用
* 规则解析+事件池兜底。任何想做的事，世界都有回应、
* 有代价、有后果。
*/
object EventPool {

data class EventDef(
val id: String, val title: String, val weight: Int,
val cooldownDays: Long,
val condition: (GameState) -> Boolean,
val apply: (GameState, Random) -> String
)

val EVENTS: List<EventDef> = listOf(
EventDef("extortion", "地痞收保护费", 10, 20,
{ it.businessTier >= 1}) { s, rng ->
val fee = 10 + s.businessTier * 15
if (s.silver >= fee && rng.nextBoolean()) {
s.silver -= fee
"地痞上门收保护费，你破财免灾，交了" + fee + "两。生意人的无奈。"
} else {
s.businessReputation = (s.businessReputation - 5).coerceAtLeast(0)
"地痞上门闹事，你硬气拒绝，铺面被砸了些物件，声誉受损。"
}
},
EventDef("fire", "铺面走水", 3, 90,
{ it.businessTier >= 2}) { s, _ ->
val loss = minOf(s.silver.coerceAtLeast(0), 80 + s.businessTier * 60).coerceAtLeast(0)
s.silver -= loss
s.businessReputation = (s.businessReputation - 8).coerceAtLeast(0)
"夜里铺面走水，伙计们拼命扑救，仍损失银" + loss + "两。经营有风险，防火要趁早。"
},
EventDef("theft_shop", "店铺遭窃", 6, 30,
{ it.businessTier >= 1}) { s, _ ->
val loss = minOf(s.silver.coerceAtLeast(0), 30 + s.businessTier * 20).coerceAtLeast(0)
s.silver -= loss
"店铺遭窃，账房发现少了" + loss + "两。报官无果，只能加强夜巡。"
},
EventDef("rival", "同行竞争", 8, 25,
{ it.businessTier >= 1}) { s, rng ->
if (rng.nextBoolean()) {
s.businessReputation = (s.businessReputation + 4).coerceAtMost(100)
"同行打价格战，你靠口碑稳住客源，声誉反而涨了。"
} else {
val loss = minOf(s.silver.coerceAtLeast(0), 40).coerceAtLeast(0)
s.silver -= loss
"同行恶意压价抢客，你被迫跟进，少赚了" + loss + "两。"
}
},
EventDef("tax_inspect", "官府查税", 6, 40,
{ it.businessTier >= 2}) { s, _ ->
val tax = 20 + s.businessTier * 25
if (s.silver >= tax) {
s.silver -= tax
"官府查税，你账目清楚，补缴税银" + tax + "两，平安过关。"
} else {
s.taxDebt += tax
s.factionStanding["官府"] = ((s.factionStanding["官府"]?: 0) - 10)
"官府查税，你银钱不足，欠税" + tax + "两，官府态度转冷。"
}
},
EventDef("revenge", "仇家寻仇", 8, 15,
{ it.notoriety >= 40}) { s, rng ->
if (Cultivation.realmIndex(s) >= 2 || rng.nextBoolean()) {
"仇家寻仇上门，被你击退。江湖恩怨，何时了结。"
} else {
s.health = (s.health - 12).coerceAtLeast(0)
"仇家寻仇，你负伤脱身，气血-12。作恶的账，迟早有人来收。"
}
},
EventDef("good_deed", "善名远播", 8, 20,
{ it.reputation >= 70}) { s, _ ->
s.karma += 5
"你的善名传开，常有乡邻送来谢礼与消息。福报渐积，因果+5。"
},
EventDef("fortune_tip", "机缘线索", 4, 60,
{ it.karma >= 20}) { s, _ ->
s.cultivation += 5
"偶遇高人指点一句，你豁然开朗，修为+5。善因得善果。"
},
EventDef("illness_wave", "时疫传闻", 4, 60,
{ true}) { s, _ ->
if (s.herbalism >= 5) {
s.reputation = (s.reputation + 3).coerceAtMost(100)
"邻镇传时疫，你懂药理，帮乡邻配了防疫汤药，名声+3。"
} else {
s.health = (s.health - 5).coerceAtLeast(0)
"邻镇传时疫，你也染了风寒，气血-5。世道无常。"
}
},
EventDef("merchant_caravan", "商队过境", 7, 18,
{ it.location in listOf("柳溪镇", "青河县", "临江府")}) { s, _ ->
val gain = 15 + s.businessTier * 10
s.silver += gain
"大商队过境，镇上热闹非凡，你顺手做了笔小买卖，赚银" + gain + "两。"
}
)

/** 每日事件池结算：按条件/权重/冷却抽取至多一个事件。 */
fun settleDay(state: GameState): List<String> {
val today = Relationships.absoluteDay(state)
val eligible = EVENTS.filter {
it.condition(state) &&
today - (state.eventCooldowns[it.id]?: Long.MIN_VALUE / 2) >= it.cooldownDays
}
if (eligible.isEmpty()) return emptyList()
val rng = Random(today * 271L + state.lifeNumber)
if (rng.nextDouble() > 0.35) return emptyList() // 不是每天都有事
val total = eligible.sumOf { it.weight}
var roll = rng.nextInt(total)
var chosen = eligible.last()
for (event in eligible) {
if (roll < event.weight) { chosen = event; break}
roll -= event.weight
}
state.eventCooldowns[chosen.id] = today
return listOf("\u3010事件·" + chosen.title + "\u3011" + chosen.apply(state, rng))
}
}

/** 经营产业：摆摊→商铺→酒楼→自建产业，营生百业皆可入行。 */
object Business {

val TIERS = listOf("无产业", "摆摊自卖", "租商铺", "开酒楼", "自建产业")
val UPGRADE_COST = listOf(0, 50, 300, 1000, 3000)

/** 营生百业职业链（入行类型，经营方式各异但同框架）。 */
val TRADES = listOf(
"酒楼", "商铺", "医馆", "铁匠铺", "渔行", "猎行", "镖局",
"当铺", "钱庄", "药铺", "布庄", "粮行", "茶楼", "客栈"
)

fun isBusinessCommand(input: String): Boolean =
listOf("摆摊", "开店", "租商铺", "开酒楼", "经营", "雇人", "进货",
"定价", "升级产业", "自建产业", "产业").any { input.contains(it)} ||
TRADES.any { input.contains("开" + it)}

fun command(state: GameState, input: String, seed: Int): ActionOutcome {
val rng = Random(seed * 13L + 3)
return when {
input.contains("雇人") -> {
if (state.businessTier < 2) return ActionOutcome(
"摆摊小本经营还雇不起人，先租下商铺再说。", 0, false)
val wage = 30
if (state.silver < wage) return ActionOutcome(
"雇人需预付工钱" + wage + "两，你只有" + state.silver + "两。", 0, false)
state.silver -= wage
state.employees += 1
val loyaltyNote = HumanNature.onHire(state, seed)
ActionOutcome("雇了一名伙计（现有" + state.employees +
"人），工钱每日结算。" + loyaltyNote, 60, true)
}
input.contains("进货") -> {
if (state.businessTier < 1) return ActionOutcome(
"你还没有产业，先摆摊或开店。", 0, false)
val cost = 40 + state.businessTier * 40
if (state.silver < cost) return ActionOutcome(
"进货需银" + cost + "两，你只有" + state.silver + "两。", 0, false)
state.silver -= cost
state.businessReputation =
(state.businessReputation + 3).coerceAtMost(100)
ActionOutcome("进了一批新货，花银" + cost + "两，货架充实，声誉+3。", 120, true)
}
input.contains("定价") -> {
if (state.businessTier < 1) return ActionOutcome(
"你还没有产业，先摆摊或开店。", 0, false)
val up = input.contains("涨") || input.contains("高")
state.businessReputation = (state.businessReputation +
if (up) -4 else 4).coerceIn(0, 100)
ActionOutcome(
if (up) "你提高了定价，利润涨了，客人却少了，声誉-4。"
else "你薄利多销，客人络绎不绝，声誉+4。", 30, true)
}
else -> upgrade(state, input, rng)
}
}

private fun upgrade(state: GameState, input: String, rng: Random): ActionOutcome {
if (state.businessTier >= 4) return ActionOutcome(
"你的产业已是自建规模（" + state.businessType +
"），再往上是商会与领地之事。", 0, false)
val next = state.businessTier + 1
val cost = UPGRADE_COST[next]
if (state.silver < cost) return ActionOutcome(
"升级到「" + TIERS[next] + "」需银" + cost + "两，你只有" +
state.silver + "两。先攒本钱，或摆摊慢慢来。", 0, false)
state.silver -= cost
state.businessTier = next
val trade = TRADES.firstOrNull { input.contains(it)}
if (trade!= null) state.businessType = trade
if (state.businessType.isBlank()) state.businessType = "商铺"
return ActionOutcome(
"产业升级：「" + TIERS[next] + "」（" + state.businessType +
"），花银" + cost + "两。雇人、进货、定价、声誉，" +
"同行竞争与官府税费都会找上门——经营自由，风险自担。", 240, true)
}

/** 每日经营结算：营收-工钱-税费，声誉影响客流。 */
fun settleDay(state: GameState): List<String> {
if (state.businessTier < 1) return emptyList()
val today = Relationships.absoluteDay(state)
if (state.businessDay == today) return emptyList()
val days = if (state.businessDay < 0) 1
else (today - state.businessDay).coerceIn(1, 30)
state.businessDay = today
val rng = Random(today * 97L + state.businessTier)
val base = listOf(0, 8, 25, 60, 140)[state.businessTier]
val revenue = (base * (0.6 + state.businessReputation / 100.0) *
(1 + state.employees * 0.15) * days).toInt() +
rng.nextInt(0, base / 2 + 1)
val wages = (state.employees * 3 * days).toInt()
val tax = if (state.businessTier >= 2) (revenue * 0.08).toInt() else 0
val net = revenue - wages - tax
state.silver = (state.silver + net).coerceAtLeast(0)
return if (days >= 7 || net!= 0) listOf(
"\u3010经营结算\u3011" + TIERS[state.businessTier] + "（" + state.businessType +
"）营收" + revenue + "两，工钱" + wages + "两，税费" + tax +
"两，净" + (if (net >= 0) "+" else "") + net + "两。"
) else emptyList()
}

fun summary(state: GameState): String =
if (state.businessTier < 1) "产业：无（可摆摊起步，营生百业皆可入行）"
else "产业：" + TIERS[state.businessTier] + "（" + state.businessType +
"）· 声誉" + state.businessReputation + " · 伙计" + state.employees + "人"
}

/**
* 自由行动兜底：解析不到的指令也给世界内合理回应与相近
* 可执行选项，有代价有后果，绝不虚构成功、绝不装聋作哑。
* 填 API 时由模型在引擎框架内判定意图（NpcApi 事实门控），
* 未填时走本规则解析+事件池。
*/
object FreeAction {

private data class Intent(
val keywords: List<String>, val category: String,
val response: (GameState) -> String, val suggestions: List<String>
)

private val INTENTS = listOf(
Intent(listOf("种田", "耕种", "种地", "收割", "播种"), "营生",
{ "你在田里忙活了半日，汗水滴进泥土。农事看天吃饭，收成要等时令。"},
listOf("去镇外田地", "采药", "赶集")),
Intent(listOf("钓鱼", "捕鱼", "打渔"), "营生",
{ "你在溪边垂钓，半日得几尾小鱼，够一顿鲜汤。"},
listOf("去溪边", "狩猎", "赶集")),
Intent(listOf("写诗", "作画", "弹琴", "下棋", "书法"), "日常",
{ "你沉浸在自己的雅趣里，心境平和。乱世之中，片刻安宁亦是福分。"},
listOf("读书", "探望家人", "去书斋")),
Intent(listOf("喝酒", "饮酒", "醉"), "日常",
{ "几杯浊酒下肚，愁绪稍解。酒能解忧，也能误事。"},
listOf("去集市", "探望家人", "休息")),
Intent(listOf("拜佛", "上香", "祈福", "求签"), "社交",
{ "你在土地庙上了柱香，默默许愿。心诚则灵，日子还得自己过。"},
listOf("探望家人", "赶集", "读书")),
Intent(listOf("闯荡", "游历", "远行", "出门"), "探索",
{ "世界很大，路在脚下。先想好去哪、带多少盘缠、路上靠什么防身。"},
listOf("去青河县", "去临江府", "雇护卫")),
Intent(listOf("报仇", "复仇", "寻仇"), "后果",
{ "仇恨记在心里。报仇要实力、要时机，鲁莽送命不叫报仇。"},
listOf("习武", "修炼", "买情报")),
Intent(listOf("结婚", "娶妻", "嫁人", "成亲"), "社交",
{ "成家是人生大事，要有意中人、要备聘礼、要父母之命媒妁之言。"},
listOf("探望家人", "赶集", "读书")),
Intent(listOf("当官", "做官", "入仕"), "仕途",
{ "入仕正途是科举；捐官买爵是歪路，官府与士林都看不起。"},
listOf("参加科举", "读书", "去青河县")),
Intent(listOf("造反", "起义", "称王", "称帝"), "后果",
{ "这话可不能乱说。没有兵马钱粮人心，造反就是送死；" +
"真有那一天，国运衰微、民怨沸腾时，自有风云际会。"},
listOf("征兵", "建村", "修炼"))
)

fun fallback(state: GameState, input: String, seed: Int): ActionOutcome {
val intent = INTENTS.firstOrNull { i ->
i.keywords.any { input.contains(it)}
}
if (intent!= null) {
// 有代价：耗时耗体力；有后果：记入纪事由事件池后续发酵。
state.stamina = (state.stamina - 3).coerceAtLeast(0)
return ActionOutcome(
intent.response(state) + "\n（相近可执行：" +
intent.suggestions.joinToString("、") + "）",
60, true, -3
)
}
// 完全解析不到：世界内回应 + 相近选项，不虚构成功。
val world = Origins.currentWorld(state)
val suggestions = Origins.primaryActions(state).map { it.command}
return ActionOutcome(
"「" + input + "」暂无门路。可做的是：" + suggestions.take(4).joinToString("、") + "。填自己的大模型 API 后可自由对话与下令。",
0, false
)
}
}
