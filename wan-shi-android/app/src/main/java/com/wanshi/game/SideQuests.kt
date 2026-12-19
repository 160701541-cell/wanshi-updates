package com.wanshi.game

import kotlin.random.Random

/**
* 支线委托：主线之外 NPC 按自己营生缺口发布的采买委托。
* 规则对称——报酬从委托人自己的 wealth 里扣，付不起就不发；
* 物品真从背包扣除，过期失信扣关系。委托按天确定性刷新，
* 同一 NPC 同日同一单，不靠随机刷钱。
*/
object SideQuests {
const val MAX_ACTIVE = 3
const val DEADLINE_DAYS = 3L

data class Offer(
val npcId: String, val npcName: String, val item: String,
val qty: Int, val reward: Int, val reason: String
)

data class Active(
val npcId: String, val item: String, val qty: Int,
val reward: Int, val deadlineDay: Long
) {
fun encode(): String =
listOf(npcId, item, qty, reward, deadlineDay).joinToString("|")
}

/** 职业 -> (缺的物品, 委托缘由)。物品均在 ItemCatalog 有行、可真获得。 */
private val needs: Map<String, Pair<String, String>> = mapOf(
"医者" to ("常见草药" to "医馆草药见底，急需补货"),
"药农" to ("止血草" to "药圃缺一味止血草配药"),
"药谷医者" to ("常见草药" to "百草堂要补一批常见草药"),
"采药人" to ("干枣" to "想备些干枣作药引"),
"工匠" to ("木料" to "手头活计缺木料"),
"商贩" to ("粗茶" to "摊上粗茶卖完了，要补货"),
"县城商贩" to ("糙米" to "粮行要收一批糙米"),
"府城商贩" to ("蜂蜜" to "府城大户订了蜂蜜，货不够"),
"边塞商贩" to ("粗糖" to "边塞缺糖，想收一批粗糖"),
"渔港商贩" to ("干鱼" to "鱼行要收干鱼备货"),
"农户" to ("鸡蛋" to "家里要备些鸡蛋待客"),
"渔户" to ("粗粮饼" to "出船要带干粮，粗粮饼不够"),
"猎户" to ("食盐" to "腌猎物缺食盐"),
"读书人" to ("清茶" to "夜读想备一壶清茶"),
"修士" to ("蜂蜜" to "炼丹辅材缺蜂蜜"),
"修士商贩" to ("止血草" to "坊市止血草走俏，要补货")
)

fun isSideQuestCommand(input: String): Boolean =
listOf("查看委托", "委托榜", "接委托", "接受委托", "交付委托", "交委托", "放弃委托")
.any { input.contains(it)}

/** 今日在场 NPC 的委托单：确定性种子，报酬不超委托人四分之一家产。 */
fun offers(state: GameState): List<Offer> {
val today = Relationships.absoluteDay(state)
val activeNpc = actives(state).map { it.npcId}.toSet()
return state.people
.filter { it.location == state.location && it.id!in activeNpc}
.mapNotNull { npc ->
val (item, reason) = needs[npc.occupation]?: return@mapNotNull null
val rng = Random(today * 7919L + npc.id.hashCode())
if (rng.nextInt(100) >= 70) return@mapNotNull null
val qty = rng.nextInt(2, 6)
val unit = ItemCatalog.all.firstOrNull { it.name == item}?.basePrice?: 3
val reward = (unit * qty * 3 / 2).coerceAtLeast(2)
if (npc.wealth < reward * 2) return@mapNotNull null
Offer(npc.id, npc.name, item, qty, reward, reason)
}
}

fun actives(state: GameState): List<Active> =
state.sideQuests.mapNotNull { raw ->
val p = raw.split("|")
if (p.size < 5) null else Active(
p[0], p[1], p[2].toIntOrNull()?: return@mapNotNull null,
p[3].toIntOrNull()?: return@mapNotNull null,
p[4].toLongOrNull()?: return@mapNotNull null
)
}

/** 过期结算：失信扣关系并移除，返回提示（无过期为空串）。 */
fun expire(state: GameState): String {
val today = Relationships.absoluteDay(state)
val expired = actives(state).filter { today > it.deadlineDay}
if (expired.isEmpty()) return ""
state.sideQuests.removeAll(expired.map { it.encode()}.toSet())
return expired.joinToString("；") { q ->
val npc = state.people.firstOrNull { it.id == q.npcId}
if (npc!= null) Relationships.changePerson(
state, npc, closenessDelta = -3, trustDelta = -4
)
"委托逾期未交，${npc?.name?: "委托人"}对你失望（${q.item}×${q.qty}）"
}
}

fun command(state: GameState, input: String): ActionOutcome {
val expiredNote = expire(state)
val prefix = if (expiredNote.isBlank()) "" else expiredNote + "\n"
return when {
input.contains("放弃委托") -> abandon(state, input, prefix)
input.contains("交付委托") || input.contains("交委托") ->
deliver(state, input, prefix)
input.contains("接委托") || input.contains("接受委托") ->
accept(state, input, prefix)
else -> board(state, prefix)
}
}

private fun board(state: GameState, prefix: String): ActionOutcome {
val active = actives(state)
val today = Relationships.absoluteDay(state)
val sb = StringBuilder(prefix)
if (active.isNotEmpty()) {
sb.append("\n")
active.forEach { q ->
val npc = state.people.firstOrNull { it.id == q.npcId}
val have = state.inventory[q.item]?: 0
sb.append("· ${npc?.name?: q.npcId}：${q.item} $have/${q.qty}" +
"，报酬 ${q.reward} 两，剩 ${q.deadlineDay - today} 天" +
if (have >= q.qty) "（可交付）" else "")
sb.append("\n")
}
}
val offers = offers(state)
if (offers.isEmpty()) {
sb.append("此处今日没有新委托。换个地方、或明日再来看看。")
} else {
sb.append("（说「接委托 人名」接取）\n")
offers.forEach { o ->
sb.append("· ${o.npcName}：${o.reason}，需 ${o.item}×${o.qty}，" +
"报酬 ${o.reward} 两，${DEADLINE_DAYS} 天内交付\n")
}
}
return ActionOutcome(sb.toString().trimEnd(), 0, true)
}

private fun accept(state: GameState, input: String, prefix: String): ActionOutcome {
if (actives(state).size >= MAX_ACTIVE)
return ActionOutcome(prefix + "你手头已有 $MAX_ACTIVE 件委托，先交付或放弃再接新的。", 0, false)
val offers = offers(state)
val offer = offers.firstOrNull { input.contains(it.npcName)}
?: offers.singleOrNull()
?: return ActionOutcome(
prefix + if (offers.isEmpty()) "此处今日没有可接的委托。"
else "有多件委托，说清接谁的：" + offers.joinToString("、") { it.npcName},
0, false
)
val deadline = Relationships.absoluteDay(state) + DEADLINE_DAYS
state.sideQuests.add(
Active(offer.npcId, offer.item, offer.qty, offer.reward, deadline).encode()
)
state.journal.add(0, "委托·接下${offer.npcName}的委托：${offer.item}×${offer.qty}，报酬 ${offer.reward} 两。")
return ActionOutcome(
prefix + "你接下了${offer.npcName}的委托：${offer.reason}。" +
"备齐 ${offer.item}×${offer.qty} 后回到${state.location}找他交付（说「交付委托」），" +
"${DEADLINE_DAYS} 天内有效，逾期失信。",
5, true
)
}

private fun deliver(state: GameState, input: String, prefix: String): ActionOutcome {
val active = actives(state)
if (active.isEmpty())
return ActionOutcome(prefix + "你手头没有已接的委托。先说「查看委托」看看。", 0, false)
val quest = active.firstOrNull { q ->
state.people.firstOrNull { it.id == q.npcId}?.name
?.let { input.contains(it)} == true
}?: active.singleOrNull()
?: return ActionOutcome(prefix + "有多件委托，说清交付谁的。", 0, false)
val npc = state.people.firstOrNull { it.id == quest.npcId}
?: return ActionOutcome(prefix + "委托人已不在世，这件委托作罢。", 0, false)
if (npc.location!= state.location)
return ActionOutcome(
prefix + "${npc.name}现在不在此处（在${npc.location}），去那里找他交付。", 0, false
)
val have = state.inventory[quest.item]?: 0
if (have < quest.qty)
return ActionOutcome(
prefix + "${quest.item}还差 ${quest.qty - have} 份（现有 $have/${quest.qty}），备齐再来。", 0, false
)
if (npc.wealth < quest.reward)
return ActionOutcome(
prefix + "${npc.name}一时拿不出 ${quest.reward} 两报酬，改日再来交付。", 0, false
)
val left = have - quest.qty
if (left <= 0) state.inventory.remove(quest.item)
else state.inventory[quest.item] = left
npc.wealth -= quest.reward
state.silver += quest.reward
state.sideQuests.remove(quest.encode())
state.reputation = (state.reputation + 1).coerceIn(0, 100)
Relationships.changePerson(state, npc, closenessDelta = 4, trustDelta = 3)
NpcMemories.remember(npc, "替我办成了委托（${quest.item}）", state.dateText(), state.location)
state.journal.add(0, "委托·交付${npc.name}：${quest.item}×${quest.qty}，得报酬 ${quest.reward} 两。")
return ActionOutcome(
prefix + "你把 ${quest.item}×${quest.qty} 交给${npc.name}，他当面点清，" +
"付你 ${quest.reward} 两报酬，连声道谢。你们的关系更近了。",
10, true
)
}

private fun abandon(state: GameState, input: String, prefix: String): ActionOutcome {
val active = actives(state)
val quest = active.firstOrNull { q ->
state.people.firstOrNull { it.id == q.npcId}?.name
?.let { input.contains(it)} == true
}?: active.singleOrNull()
?: return ActionOutcome(prefix + "没有可放弃的委托（或有多件，说清放弃谁的）。", 0, false)
val npc = state.people.firstOrNull { it.id == quest.npcId}
state.sideQuests.remove(quest.encode())
if (npc!= null) Relationships.changePerson(state, npc, trustDelta = -2)
return ActionOutcome(
prefix + "你放弃了${npc?.name?: "委托人"}的委托（${quest.item}×${quest.qty}）。" +
"答应的事没办成，对方多少有些失望。",
0, true
)
}
}
