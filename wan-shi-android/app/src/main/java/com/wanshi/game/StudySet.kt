package com.wanshi.game

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
* 可交互书房切片纯逻辑 (2026-12-20 用户拍板: 别光成 PPT, 要真做进去)。
* 抽屉真拉开有内容物/可锁可撬留痕; 茶壶真水量倾倒洒凉; 《本草纲目》
* 真读 (简体原文+白话+解锁, 内容与 book-content.json 同源); 家具可移动
* 摆放合法性; 破坏分级中间态; 落灰累积与打扫。状态 encode/decode 进存档。
* 渲染层只读 [Snapshot], 本对象不依赖 Android, 单测全覆盖。
*/
object StudySet {
const val DRAWER_MAX_OPEN_M = 0.38f
const val DRAWER_COUNT = 4
const val DRAWER_CAPACITY = 6
const val TEAPOT_CAPACITY_ML = 450f // 满壶正好三杯
const val CUP_CAPACITY_ML = 150f
const val CUP_COUNT = 3
const val ROOM_TEMP_C = 20f
const val POUR_MIN_TILT_DEG = 25f // 倾斜不足不出水
const val POUR_MAX_ML_PER_SEC = 60f

/** 书页内容: 与 ~/workspace/your_files/greenware-test/book-content.json 同源,
* 游戏内书本一律简体楷体竖排从右往左读、原文无标点、页底白话横排带标点 (用户拍板)。 */
data class BookPage(val page: Int, val entry: String, val text: String,
val plain: String, val game: String)
val BOOK_TITLE = "本草纲目"
val BOOK_PAGES = listOf(
BookPage(1, "人参",
"人参味甘微寒主补五脏安精神定魂魄止惊悸除邪气明目开心益智久服轻身延年生山谷",
"白话：人参大补元气，安神定惊，久服强身。山里阴湿处生长，采时留小苗。",
"读完解锁：辨识人参、采药成功率+10%"),
BookPage(2, "黄芪",
"黄芪味甘微温主痈疽久败疮排脓止痛大风癞疾五痔鼠瘘补虚小儿百病",
"白话：黄芪补气排脓，治久疮不愈，体虚的人常用它补身。",
"读完解锁：黄芪补气汤配方"),
BookPage(3, "当归",
"当归味甘温主咳逆上气温疟寒热妇人漏下绝子诸恶疮疡金疮煮饮之",
"白话：当归补血活血，治咳喘、月经不调和跌打损伤。",
"读完解锁：当归活血散配方"),
BookPage(4, "甘草",
"甘草味甘平主五脏六腑寒热邪气坚筋骨长肌肉倍力金疮肿解毒久服轻身延年",
"白话：甘草调和百药，解毒止痛，几乎每张方子都少不了它。",
"读完解锁：甘草解毒、调和诸药")
)

enum class DamageGrade { INTACT, CRACKED, CHIPPED, BROKEN}

/** 材质强度表: 瓷<木<砖<石<精钢<阵法加固, 耐久上限即强度。 */
val MATERIAL_DURABILITY = mapOf(
"瓷" to 30, "木" to 80, "砖" to 160, "石" to 260, "精钢" to 600, "阵法" to 2000)

class Drawer(
var openM: Float = 0f,
var targetOpenM: Float = 0f,
var locked: Boolean = false,
var pryMarks: Int = 0,
val contents: MutableList<String> = mutableListOf()
)

class State {
val drawers: List<Drawer> = listOf(
Drawer(contents = mutableListOf("铜钱五十文", "家书一封")),
Drawer(contents = mutableListOf("黄芪三钱", "甘草二钱")),
Drawer(locked = true, contents = mutableListOf("铜钥匙", "地契一张")),
Drawer(contents = mutableListOf("毛笔一支", "墨锭一块"))
)
var teapotMl: Float = TEAPOT_CAPACITY_ML
var teapotTempC: Float = 85f
val cupMl: FloatArray = FloatArray(CUP_COUNT)
var spillMl: Float = 0f
var bookPage: Int = 0 // 已读页数 0..BOOK_PAGES.size
var bookOpen: Boolean = false
var knowledge: Int = 0
val unlocked: MutableSet<String> = mutableSetOf()
var chairDx: Float = 0f
var chairDz: Float = 0f
var chairYaw: Float = 0f
var dust: Float = 0f // 0..1 灰膜
val durability: MutableMap<String, Int> = mutableMapOf(
"茶壶" to 30, "茶杯" to 30, "书桌" to 80, "圈椅" to 80, "花瓶" to 30)
val durabilityMax: MutableMap<String, Int> = durability.toMutableMap()
var owner: String = "读书人"
}

data class Result(val ok: Boolean, val text: String)

/** 渲染快照: 控制器逐帧读, 不回写逻辑状态。 */
data class Snapshot(
val drawerOpenM: List<Float>,
val teapotTiltDeg: Float,
val bookOpen01: Float,
val bookPage: Int,
val chairDx: Float, val chairDz: Float, val chairYaw: Float,
val dust: Float,
val cupMl: List<Float>
)

fun snapshot(s: State, teapotTiltDeg: Float = 0f): Snapshot = Snapshot(
drawerOpenM = s.drawers.map { it.openM},
teapotTiltDeg = teapotTiltDeg,
bookOpen01 = if (s.bookOpen) 1f else 0f,
bookPage = s.bookPage,
chairDx = s.chairDx, chairDz = s.chairDz, chairYaw = s.chairYaw,
dust = s.dust,
cupMl = s.cupMl.toList()
)

// ---- 抽屉 ----
/** 拉/关抽屉: 锁着且无钥匙拉不开; force=撬锁, 出声留痕 pryMarks+1。 */
fun toggleDrawer(s: State, idx: Int, hasKey: Boolean = false,
force: Boolean = false): Result {
val d = s.drawers.getOrNull(idx)?: return Result(false, "没有这个抽屉。")
if (d.targetOpenM > 0.01f) { // 关
if (d.contents.size > DRAWER_CAPACITY)
return Result(false, "抽屉塞太满，关不上，先拿出些东西。")
d.targetOpenM = 0f
return Result(true, "你把抽屉推了回去。")
}
if (d.locked &&!hasKey) {
if (!force) return Result(false, "抽屉锁着，拉不开。")
d.pryMarks++
d.locked = false
d.targetOpenM = DRAWER_MAX_OPEN_M
return Result(true, "你撬开了抽屉锁，木头上留下撬痕，主人回来准能发现。")
}
if (d.locked && hasKey) d.locked = false
d.targetOpenM = DRAWER_MAX_OPEN_M
val inside = if (d.contents.isEmpty()) "里面空着"
else "里面有：" + d.contents.joinToString("、")
return Result(true, "你拉开抽屉，$inside。")
}

/** 抽屉滑动动画推进: 0.5m/s 拉速, 不瞬移。 */
fun tickDrawers(s: State, dtSec: Float) {
for (d in s.drawers) {
val step = 0.5f * dtSec
d.openM = when {
d.openM < d.targetOpenM -> min(d.targetOpenM, d.openM + step)
d.openM > d.targetOpenM -> max(d.targetOpenM, d.openM - step)
else -> d.openM
}.coerceIn(0f, DRAWER_MAX_OPEN_M)
}
}

fun takeFromDrawer(s: State, idx: Int, item: String): Result {
val d = s.drawers.getOrNull(idx)?: return Result(false, "没有这个抽屉。")
if (d.openM < 0.2f) return Result(false, "抽屉没拉开够，够不着。")
if (!d.contents.remove(item)) return Result(false, "抽屉里没有$item。")
return Result(true, "你从抽屉里取出$item。")
}

fun putIntoDrawer(s: State, idx: Int, item: String): Result {
val d = s.drawers.getOrNull(idx)?: return Result(false, "没有这个抽屉。")
if (d.openM < 0.2f) return Result(false, "抽屉没拉开够，放不进去。")
if (d.contents.size >= DRAWER_CAPACITY + 2)
return Result(false, "抽屉实在塞不下了。")
d.contents.add(item)
return if (d.contents.size > DRAWER_CAPACITY)
Result(true, "你把${item}硬塞进抽屉，抽屉怕是关不上了。")
else Result(true, "你把${item}放进抽屉。")
}

// ---- 茶壶倒水 ----
/** 倾倒: 倾斜角决定流速; 杯满溢出算洒; 空壶倒不出。返回实际入杯 ml。 */
fun pour(s: State, cupIdx: Int, tiltDeg: Float, seconds: Float): Result {
if (cupIdx!in 0 until CUP_COUNT) return Result(false, "没有这个茶杯。")
if (s.teapotMl <= 0.5f) return Result(false, "茶壶空了，倒不出水，得去井边灌。")
if (tiltDeg < POUR_MIN_TILT_DEG)
return Result(false, "壶嘴抬得不够高，水出不来。")
val flow = min(POUR_MAX_ML_PER_SEC, (tiltDeg - POUR_MIN_TILT_DEG) * 1.5f)
val want = flow * seconds.coerceAtLeast(0f)
val poured = min(s.teapotMl, want)
s.teapotMl -= poured
val space = CUP_CAPACITY_ML - s.cupMl[cupIdx]
val intoCup = min(space.coerceAtLeast(0f), poured)
s.cupMl[cupIdx] += intoCup
val spilled = poured - intoCup
s.spillMl += spilled
val hot = when {
s.teapotTempC >= 70f -> "热气腾腾"
s.teapotTempC >= 45f -> "温热"
else -> "已经凉了"
}
return Result(true, buildString {
append("你提壶倒茶，入杯 ${intoCup.toInt()} 毫升，$hot。")
if (spilled > 1f) append("杯满溢出，洒了 ${spilled.toInt()} 毫升在桌上。")
append("壶里还剩 ${s.teapotMl.toInt()} 毫升。")
})
}

fun refillTeapot(s: State): Result {
s.teapotMl = TEAPOT_CAPACITY_ML
s.teapotTempC = ROOM_TEMP_C
return Result(true, "你在井边把茶壶灌满，凉水，得烧。")
}

fun heatTeapot(s: State): Result {
if (s.teapotMl <= 0.5f) return Result(false, "空壶上灶要烧干，先灌水。")
s.teapotTempC = 95f
return Result(true, "灶上水开，壶嘴冒汽，茶烧好了。")
}

/** 冷却: 向室温指数衰减, 半衰期约 25 分钟。 */
fun tickCooling(s: State, minutes: Float) {
val k = exp(-minutes.coerceAtLeast(0f) / 36.0).toFloat()
s.teapotTempC = ROOM_TEMP_C + (s.teapotTempC - ROOM_TEMP_C) * k
}

/** 喝茶: 热茶回精力满额, 凉茶减半。返回精力恢复量。 */
fun drinkTea(s: State, cupIdx: Int): Pair<Result, Int> {
if (cupIdx!in 0 until CUP_COUNT || s.cupMl[cupIdx] < 10f)
return Result(false, "杯里没茶。") to 0
val ml = s.cupMl[cupIdx]
s.cupMl[cupIdx] = 0f
val base = (ml / CUP_CAPACITY_ML * 10f).toInt().coerceAtLeast(1)
val gain = if (s.teapotTempC >= 45f) base else max(1, base / 2)
return Result(true, "你喝下${if (s.teapotTempC >= 45f) "热" else "凉"}茶，精力+$gain。") to gain
}

// ---- 读书 ----
/** 翻开读下一页: 返回条目+简体原文+白话+解锁; 读完合上。 */
fun readNextPage(s: State): Result {
if (s.bookPage >= BOOK_PAGES.size) {
s.bookOpen = false
return Result(true, "《$BOOK_TITLE》四页都读完了，你合上书。")
}
s.bookOpen = true
val page = BOOK_PAGES[s.bookPage]
s.bookPage++
s.knowledge += 2
val firstUnlock = s.unlocked.add(page.entry)
return Result(true, buildString {
append("你翻开《$BOOK_TITLE》第${page.page}页【${page.entry}】：")
append(page.text)
append(page.plain)
if (firstUnlock) append(page.game).append("。")
append("学识+2（现${s.knowledge}）。")
})
}

// ---- 移动摆放 ----
// 书房局部坐标: 房间 x[-2.2,2.2] z[-1.7,1.7], 书桌占 x[-0.64,1.14] z[-0.8,0.1]
fun canPlace(x: Float, z: Float, radius: Float = 0.35f): Boolean {
if (x - radius < -2.2f || x + radius > 2.2f) return false
if (z - radius < -1.7f || z + radius > 1.7f) return false
val inDesk = x + radius > -0.64f && x - radius < 1.14f &&
z + radius > -0.8f && z - radius < 0.1f
return!inDesk
}

/** 搬椅子: 合法才落位, 返回体力消耗; 摆好后位置进存档。 */
fun moveChair(s: State, dx: Float, dz: Float, yaw: Float): Pair<Result, Int> {
val cx = -1.05f + dx; val cz = 0.45f + dz
if (!canPlace(cx, cz))
return Result(false, "那里摆不下圈椅，不是撞墙就是顶着书桌。") to 0
val dist = kotlin.math.sqrt(
(dx - s.chairDx) * (dx - s.chairDx) + (dz - s.chairDz) * (dz - s.chairDz))
s.chairDx = dx; s.chairDz = dz; s.chairYaw = yaw
val cost = max(1, (dist * 4f).toInt())
return Result(true, "你把圈椅搬到新位置，木腿在地砖上蹭出声。") to cost
}

// ---- 破坏 ----
fun damageGrade(s: State, item: String): DamageGrade {
val cur = s.durability[item]?: return DamageGrade.INTACT
val maxV = (s.durabilityMax[item]?: cur).coerceAtLeast(1)
val ratio = cur.toFloat() / maxV
return when {
cur <= 0 -> DamageGrade.BROKEN
ratio < 0.35f -> DamageGrade.CHIPPED
ratio < 0.75f -> DamageGrade.CRACKED
else -> DamageGrade.INTACT
}
}

/** 砸/劈: 耐久扣减, 中间态裂纹→缺口→碎; 碎了留碎片可捡。 */
fun damage(s: State, item: String, amount: Int): Result {
val cur = s.durability[item]?: return Result(false, "这里没有$item。")
if (cur <= 0) return Result(false, "${item}已经碎了，只剩一地碎片。")
val after = max(0, cur - amount.coerceAtLeast(0))
s.durability[item] = after
val grade = damageGrade(s, item)
return Result(true, when (grade) {
DamageGrade.BROKEN -> "${item}碎了，碎片滚了一地，捡起来还能用，主人准要追究。"
DamageGrade.CHIPPED -> "${item}磕出缺口，还能凑合用，修要找木匠花钱。"
DamageGrade.CRACKED -> "${item}裂了道纹，再砸就要碎。"
DamageGrade.INTACT -> "${item}晃了晃，没大碍。"
})
}

fun repair(s: State, item: String): Result {
val maxV = s.durabilityMax[item]?: return Result(false, "这里没有$item。")
if ((s.durability[item]?: 0) >= maxV) return Result(false, "${item}好好的，不用修。")
s.durability[item] = maxV
return Result(true, "木匠把${item}修好了，花了工钱。")
}

// ---- 落灰与打扫 ----
/** 灰尘累积: 无人住更快, 开窗临街更快; 满 1 为厚灰。 */
fun tickDust(s: State, days: Float, occupied: Boolean, windowOpen: Boolean) {
var rate = 0.02f
if (!occupied) rate *= 2.5f
if (windowOpen) rate *= 1.8f
s.dust = (s.dust + rate * days.coerceAtLeast(0f)).coerceIn(0f, 1f)
}

fun dustText(s: State): String = when {
s.dust < 0.15f -> "桌面干净"
s.dust < 0.4f -> "桌面蒙了层薄灰"
s.dust < 0.7f -> "灰厚得能写字，书页开始虫蛀"
else -> "厚灰蛛网，摸一把满手黑，没人打扫很久了"
}

fun clean(s: State, effort: Float = 1f): Result {
val before = s.dust
s.dust = max(0f, s.dust - 0.5f * effort.coerceAtLeast(0f))
s.spillMl = 0f
return Result(true,
if (before < 0.05f) "本来就干净，抹布过一遍更亮堂。"
else "你扫地抹桌，灰清了大半（${(before * 100).toInt()}%→${(s.dust * 100).toInt()}%），洒的水也擦干了。")
}

// ---- 存档序列化 ----
fun encode(s: State): String = buildString {
append("v1")
s.drawers.forEachIndexed { i, d ->
append(";d$i=${d.openM},${d.targetOpenM},${if (d.locked) 1 else 0},${d.pryMarks}," +
d.contents.joinToString("+"))
}
append(";pot=${s.teapotMl},${s.teapotTempC}")
append(";cup=" + s.cupMl.joinToString(","))
append(";spill=${s.spillMl}")
append(";book=${s.bookPage},${if (s.bookOpen) 1 else 0},${s.knowledge}," +
s.unlocked.joinToString("+"))
append(";chair=${s.chairDx},${s.chairDz},${s.chairYaw}")
append(";dust=${s.dust}")
append(";dur=" + s.durability.entries.joinToString("+") { "${it.key}:${it.value}"})
append(";owner=${s.owner}")
}

fun decode(text: String?): State {
val s = State()
if (text.isNullOrBlank()) return s
for (part in text.split(";")) {
val kv = part.split("=", limit = 2)
if (kv.size < 2) continue
val v = kv[1]
try {
when {
kv[0].startsWith("d") && kv[0].length == 2 -> {
val idx = kv[0][1].digitToIntOrNull()?: continue
val d = s.drawers.getOrNull(idx)?: continue
val f = v.split(",", limit = 5)
d.openM = f.getOrNull(0)?.toFloatOrNull()?: 0f
d.targetOpenM = f.getOrNull(1)?.toFloatOrNull()?: 0f
d.locked = f.getOrNull(2) == "1"
d.pryMarks = f.getOrNull(3)?.toIntOrNull()?: 0
d.contents.clear()
f.getOrNull(4)?.takeIf { it.isNotEmpty()}
?.split("+")?.let { d.contents.addAll(it)}
}
kv[0] == "pot" -> {
val f = v.split(",")
s.teapotMl = f.getOrNull(0)?.toFloatOrNull()?: s.teapotMl
s.teapotTempC = f.getOrNull(1)?.toFloatOrNull()?: s.teapotTempC
}
kv[0] == "cup" -> v.split(",").forEachIndexed { i, x ->
if (i < CUP_COUNT) s.cupMl[i] = x.toFloatOrNull()?: 0f
}
kv[0] == "spill" -> s.spillMl = v.toFloatOrNull()?: 0f
kv[0] == "book" -> {
val f = v.split(",", limit = 4)
s.bookPage = (f.getOrNull(0)?.toIntOrNull()?: 0)
.coerceIn(0, BOOK_PAGES.size)
s.bookOpen = f.getOrNull(1) == "1"
s.knowledge = f.getOrNull(2)?.toIntOrNull()?: 0
f.getOrNull(3)?.takeIf { it.isNotEmpty()}
?.split("+")?.let { s.unlocked.addAll(it)}
}
kv[0] == "chair" -> {
val f = v.split(",")
s.chairDx = f.getOrNull(0)?.toFloatOrNull()?: 0f
s.chairDz = f.getOrNull(1)?.toFloatOrNull()?: 0f
s.chairYaw = f.getOrNull(2)?.toFloatOrNull()?: 0f
}
kv[0] == "dust" -> s.dust = (v.toFloatOrNull()?: 0f).coerceIn(0f, 1f)
kv[0] == "dur" -> v.split("+").forEach { e ->
val p = e.split(":")
if (p.size == 2) p[1].toIntOrNull()?.let { s.durability[p[0]] = it}
}
kv[0] == "owner" -> s.owner = v
}
} catch (_: Exception) { /* 坏字段跳过, 不拖死存档 */}
}
return s
}
}
