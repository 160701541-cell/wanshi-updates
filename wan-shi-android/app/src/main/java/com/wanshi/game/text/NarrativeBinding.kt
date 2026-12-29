package com.wanshi.game.text

import kotlin.math.abs

/**
 * 叙事与在场 NPC 强绑定（batch9，纯 Kotlin，无 Android 依赖）。
 *
 * 根治「故事和游戏各走各的」：叙事生成不是先写好一段故事再把名字填进去，
 * 而是先组装叙事上下文——在场 NPC 名单/关系账/记忆锚点/地点/时辰天气/
 * 世界事件/玩家轨迹——故事主角只能从在场 NPC 里选，台词与事件必须与
 * 在场人咬合，后果必须落到具体人的账本。校验门禁在呈现前拦截：
 * 提及人物不在场且无关系链 → 打回；后果无具体落账人 → 打回。
 *
 * 与既有层关系（整合批接线，本文件不改宿主）：
 * - 关系账字段与 TextLedger.RelationLedger 同口径（好感-100..100/旧怨0..100/信任0..100）；
 * - ink 变量经 NarrativeContext.inkVars() 注入 InkSession.syncVars，
 *   变量名与 InkHost.SCRIPT_VARS 对齐（npc_name/favor/grudge/trust），
 *   新增 present_* / anchor_* / world_event 须先登记进 SCRIPT_VARS 再注入；
 * - 机会牌权重经 cardBindingBonus 与 TextCards.weightOf 叠加，
 *   模板标签含「人物:<职业>」且在场有该职业时加权，牌面主角=在场人。
 */

// ---------- 上下文输入：宿主从引擎状态映射，不依赖 GameState ----------

/** 在场 NPC 快照：叙事只能用这里有的人，编造人物在门禁层被拦。 */
data class PresentNpc(
    val name: String,
    val occupation: String,          // 农民/商贩/衙役/织户…与台词库职业维度同口径
    val personality: String,         // 爽利/木讷/刻薄/忧心…改权重不改规则
    val favor: Int,                  // 好感 -100..100（TextLedger 同口径）
    val grudge: Int,                 // 旧怨 0..100
    val trust: Int,                  // 信任 0..100
    val anchors: List<String> = emptyList(),  // 记忆锚点：共同经历/旧物/承诺，只写认识层级够得着的
    val knownDepth: Int = 0,         // 认识层级 0生人 1点头 2熟人 3知己（ordinary-lives 四层门禁）
    val livelihood: String = "",     // 生计现状：六亩佃田/织机养婆婆儿子…台词咬合点
    val kinNames: List<String> = emptyList(), // 关系链：亲属/师徒/仇家真名，叙事提及须经此链
) {
    init {
        require(name.isNotBlank() && occupation.isNotBlank()) { "在场NPC须有真名真职业" }
        require(favor in -100..100 && grudge in 0..100 && trust in 0..100) { "关系账越界：$name" }
        require(knownDepth in 0..3) { "认识层级须 0..3" }
    }
    /** 与玩家的情感张力：好感绝对值+旧怨+信任，主角选择与事件权重共用。 */
    val tension: Int get() = abs(favor) + grudge + trust
}

/** 世界事件引用：大势/隐患/流言，叙事必须把它落到在场人身上，不许悬空播报。 */
data class WorldEventRef(
    val title: String,               // 如 盐价涨至120文/商队三天不到/旱了九天
    val affectedOccupations: Set<String> = emptySet(), // 受冲击职业，决定谁先开口
    val hazardTag: String = "",      // 如 隐患:饥荒，与机会牌标签同口径
)

/** 玩家轨迹：无绝对主线，轨迹只决定叙事相关性，不锁方向。 */
data class PlayerTrack(
    val track: String,               // 农人/商人/修士/仕途…11轨迹之一
    val recentDeeds: List<String> = emptyList(), // 近期事迹，NPC 台词须能提及
)

/** 叙事上下文：一次叙事生成的全部输入，缺在场人则不生成（宁可明示无人）。 */
data class NarrativeContext(
    val location: String,
    val hour: Int,                   // 0..23
    val weather: String,
    val season: String = "",
    val present: List<PresentNpc>,
    val worldEvent: WorldEventRef? = null,
    val player: PlayerTrack,
    val day: Int = 0,
) {
    init {
        require(hour in 0..23) { "时辰小时须 0..23" }
        require(present.isNotEmpty()) { "无在场NPC不生成叙事：故事必须有人" }
        require(present.map { it.name }.distinct().size == present.size) { "在场名单重名" }
    }
    val presentNames: Set<String> get() = present.map { it.name }.toSet()
    /** 关系链可达人名：在场人 + 其亲属师徒仇家，叙事提及的合法边界。 */
    val reachableNames: Set<String> get() = presentNames + present.flatMap { it.kinNames }
}

// ---------- 组装器：选主角、绑事件、产叙事骨架 ----------

/** 一次叙事的绑定结果：主角/配角/咬合点/后果落账人，全部可核验。 */
data class BoundNarrative(
    val protagonist: PresentNpc,
    val supporting: List<PresentNpc>,
    val hook: String,                       // 咬合点：世界事件×主角生计/旧账/锚点
    val lines: List<String>,                // 叙事行（场景/台词/事件已分离标注）
    val consequences: List<Consequence>,    // 后果必须落具体人账本
    val mentionedNames: Set<String>,        // 正文提及人名，门禁核对
)

data class Consequence(
    val npcName: String,             // 落账人真名，禁止「众人」「百姓」悬空
    val favorDelta: Int = 0,
    val grudgeDelta: Int = 0,
    val trustDelta: Int = 0,
    val reason: String,
)

object NarrativeAssembler {

    /**
     * 主角选择：只能从在场人选。评分=情感张力 + 世界事件冲击职业命中
     * + 记忆锚点数 + 认识层级；同分按名单序（种子确定性由宿主排序保证）。
     * 换在场名单 → 主角与故事随之变，这是强绑定的验收点。
     */
    fun selectProtagonist(ctx: NarrativeContext): PresentNpc =
        ctx.present.maxByOrNull { npc ->
            npc.tension +
                (if (ctx.worldEvent != null && npc.occupation in ctx.worldEvent.affectedOccupations) 60 else 0) +
                npc.anchors.size * 15 +
                npc.knownDepth * 10
        }!!

    /** 咬合点：世界事件落到主角生计/旧账/锚点上，无事件则落到关系账。 */
    fun hookOf(ctx: NarrativeContext, hero: PresentNpc): String {
        val ev = ctx.worldEvent
        return when {
            ev != null && hero.occupation in ev.affectedOccupations ->
                "「${ev.title}」先砸到${hero.name}头上——${hero.livelihood.ifBlank { hero.occupation + "的生计" }}首当其冲"
            ev != null ->
                "「${ev.title}」的消息传到${ctx.location}，${hero.name}是头一个跟你提起的人"
            hero.grudge >= 50 -> "${hero.name}与你的旧怨（${hero.grudge}）还没算清，今日撞见，躲不开"
            hero.anchors.isNotEmpty() -> "你想起${hero.anchors.first()}——那是与${hero.name}之间的事"
            else -> "${hero.name}正在${ctx.location}忙${hero.occupation}的活计，抬头看见了你"
        }
    }

    /**
     * 组装叙事骨架：场景行（地点时辰天气）/事件行（世界事件落人）/
     * 台词行（主角按关系档开口，提及玩家近期事迹与锚点）/配角反应行。
     * 文本层最终由预写库五维组合填充，本骨架保证人、事、账三绑定。
     */
    fun assemble(ctx: NarrativeContext): BoundNarrative {
        val hero = selectProtagonist(ctx)
        val supporting = ctx.present.filter { it.name != hero.name }
            .sortedByDescending { it.tension }.take(2)
        val hook = hookOf(ctx, hero)
        val lines = mutableListOf<String>()
        lines += "【场景】${ctx.location}，${hourLabel(ctx.hour)}，${ctx.weather}" +
            (if (ctx.season.isNotBlank()) "，${ctx.season}" else "") +
            "。在场：${ctx.present.joinToString("、") { it.name + "（" + it.occupation + "）" }}。"
        lines += "【事件】$hook。"
        lines += "【台词】${hero.name}：${openingLine(ctx, hero)}"
        supporting.forEach { npc ->
            lines += "【台词】${npc.name}：${reactionLine(ctx, npc, hero)}"
        }
        val consequences = consequencesOf(ctx, hero, supporting)
        val mentioned = ctx.reachableNames.filter { name -> lines.any { name in it } }.toSet()
        return BoundNarrative(hero, supporting, hook, lines, consequences, mentioned)
    }

    /** 主角开场白：关系档决定语气，锚点/旧账/玩家事迹至少咬合一项。 */
    fun openingLine(ctx: NarrativeContext, hero: PresentNpc): String {
        val deed = ctx.player.recentDeeds.firstOrNull()
        return when {
            hero.grudge >= 50 -> "「你还敢来${ctx.location}？咱俩的账，我可一笔没忘。」"
            hero.favor >= 50 && hero.anchors.isNotEmpty() ->
                "「来了？${hero.anchors.first()}，我到现在还记得。坐下说。」"
            hero.favor >= 20 && deed != null ->
                "「听说你${deed}，镇上都传开了。${ctx.worldEvent?.title ?: "近来可好"}？」"
            hero.knownDepth == 0 -> "「这位客官面生，头回来${ctx.location}？」"
            else -> "「${ctx.weather}天还往外跑。${hero.livelihood.ifBlank { "手头活计" }}正忙着呢，有话直说。」"
        }
    }

    /** 配角反应：必须与主角或事件相关，不许各说各话。 */
    fun reactionLine(ctx: NarrativeContext, npc: PresentNpc, hero: PresentNpc): String =
        when {
            ctx.worldEvent != null && npc.occupation in ctx.worldEvent.affectedOccupations ->
                "「${hero.name}说得对，${ctx.worldEvent.title}，我这${npc.occupation}也跟着遭殃。」"
            npc.name in hero.kinNames -> "「${hero.name}的事，就是我们家的事。」"
            npc.grudge >= 50 -> "「哼，${hero.name}，你也有今天。」"
            else -> "「${hero.name}，你先说，我听着。」"
        }

    /** 后果落账：主角必落一笔，配角被事件冲击者各落一笔，禁止悬空。 */
    fun consequencesOf(
        ctx: NarrativeContext, hero: PresentNpc, supporting: List<PresentNpc>,
    ): List<Consequence> = buildList {
        add(Consequence(hero.name, favorDelta = 2, trustDelta = 1,
            reason = "在${ctx.location}当面谈及${ctx.worldEvent?.title ?: "近况"}"))
        supporting.filter {
            ctx.worldEvent != null && it.occupation in ctx.worldEvent.affectedOccupations
        }.forEach {
            add(Consequence(it.name, favorDelta = 1,
                reason = "同受「${ctx.worldEvent!!.title}」冲击，彼此照应"))
        }
    }

    fun hourLabel(hour: Int): String = when (hour) {
        in 5..7 -> "清晨"; in 8..11 -> "上午"; in 12..13 -> "正午"
        in 14..17 -> "下午"; in 18..20 -> "黄昏"; else -> "夜里"
    }
}

// ---------- ink 变量注入：真名真关系，不注入占位符 ----------

/**
 * ink 变量表：npc_name/favor/grudge/trust 与 InkHost.SCRIPT_VARS 对齐；
 * present_names/anchor/world_event/track 为新增变量，整合批须先登记
 * 进 SCRIPT_VARS 再 syncVars，未登记变量注入会被宿主跳过并留痕。
 */
fun NarrativeContext.inkVars(hero: PresentNpc = NarrativeAssembler.selectProtagonist(this)):
    Map<String, Any> = mapOf(
    "npc_name" to hero.name,
    "npc_occupation" to hero.occupation,
    "favor" to hero.favor,
    "grudge" to hero.grudge,
    "trust" to hero.trust,
    "present_names" to present.joinToString("、") { it.name },
    "present_count" to present.size,
    "anchor" to (hero.anchors.firstOrNull() ?: ""),
    "known_depth" to hero.knownDepth,
    "location" to location,
    "hour" to hour,
    "weather" to weather,
    "world_event" to (worldEvent?.title ?: ""),
    "player_track" to player.track,
)

// ---------- 机会牌绑定：牌面主角必须是在场人 ----------

/**
 * 机会牌绑定加权：模板标签含「人物:<职业>」且在场有该职业 → +40；
 * 含「关系:旧怨」且在场有人旧怨≥50 → +40；含「关系:亲近」且在场
 * 有人好感≥50 → +40。与 TextCards.weightOf 叠加后抽牌，
 * 抽中牌的叙事主角由 selectProtagonist 在在场人中定，不另编人物。
 */
fun cardBindingBonus(templateTags: Set<String>, ctx: NarrativeContext): Int {
    var bonus = 0
    templateTags.filter { it.startsWith("人物:") }.forEach { tag ->
        if (ctx.present.any { it.occupation == tag.removePrefix("人物:") }) bonus += 40
    }
    if ("关系:旧怨" in templateTags && ctx.present.any { it.grudge >= 50 }) bonus += 40
    if ("关系:亲近" in templateTags && ctx.present.any { it.favor >= 50 }) bonus += 40
    return bonus
}

// ---------- 校验门禁：呈现前拦截，故事与游戏脱节即打回 ----------

data class GateResult(val passed: Boolean, val violations: List<String>)

object NarrativeGate {

    /**
     * 门禁四条：
     * 1) 主角必须在场；
     * 2) 正文提及人名必须在场或在关系链内（亲属/师徒/仇家），
     *    提及名单外人物且无关系链 → 打回（编造人物/故事悬空）；
     * 3) 后果必须落具体在场人账本，落账人不在场 → 打回；
     * 4) 有世界事件时叙事必须提及事件或受冲击在场人，事件悬空播报 → 打回。
     * knownNames 为宿主已知的全部具名 NPC 名单，用于扫描正文提及；
     * 不在 knownNames 内的普通词不误报。
     */
    fun validate(
        ctx: NarrativeContext,
        narrative: BoundNarrative,
        knownNames: Set<String>,
    ): GateResult {
        val violations = mutableListOf<String>()
        if (narrative.protagonist.name !in ctx.presentNames)
            violations += "主角${narrative.protagonist.name}不在场"
        val text = narrative.lines.joinToString("\n")
        knownNames.filter { it in text && it !in ctx.reachableNames }.forEach {
            violations += "提及人物「$it」不在场且无关系链"
        }
        if (narrative.consequences.isEmpty())
            violations += "后果悬空：无落账人"
        narrative.consequences.filter { it.npcName !in ctx.presentNames }.forEach {
            violations += "后果落账人「${it.npcName}」不在场"
        }
        val ev = ctx.worldEvent
        if (ev != null && ev.title !in text &&
            ctx.present.none { it.occupation in ev.affectedOccupations && it.name in text }
        ) violations += "世界事件「${ev.title}」悬空：未落到在场人"
        return GateResult(violations.isEmpty(), violations)
    }
}
