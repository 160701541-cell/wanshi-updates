package com.wanshi.game.text

import kotlin.random.Random

/**
 * 机会牌（纯 Kotlin）：每时辰抽 3 选 1。
 * 权重按地点/时辰/天气/隐患/关系匹配模板触发标签；种子确定性（同种子同牌面）；
 * 同一手牌内不重复。情境选项生成 ≤6（模板选项 + 通用情境选项，去重截断）。
 * 详细层（首批 17 地点/玩家所在州）逐人抽牌；统计层远州只出大势纪事牌。
 */

/** 抽牌情境：宿主从引擎状态映射，不依赖 GameState。 */
data class CardContext(
    val location: String,
    val region: String = "",
    val hour: Int,                 // 0..23
    val weather: String,           // 晴/雨/雾/雪/阴 等
    val season: String = "",
    val hazardTags: Set<String> = emptySet(),   // 如 隐患:饥荒
    val relationTags: Set<String> = emptySet(), // 如 关系:旧怨
    val extraTags: Set<String> = emptySet(),
    val day: Int = 0,
    /** true=详细层逐人；false=统计层（远州，只抽大势纪事）。 */
    val detailedLayer: Boolean = true,
) {
    init { require(hour in 0..23) { "时辰小时须 0..23" } }

    val timeTag: String
        get() = when (hour) {
            in 5..7 -> "时辰:晨"
            in 8..11 -> "时辰:上午"
            in 12..13 -> "时辰:午"
            in 14..17 -> "时辰:下午"
            in 18..20 -> "时辰:暮"
            else -> "时辰:夜"
        }

    /** 情境标签集，与模板 triggerTags 求交计权重。 */
    val tags: Set<String>
        get() = buildSet {
            add("地点:$location")
            if (region.isNotBlank()) add("州:$region")
            add(timeTag)
            add("天气:$weather")
            if (season.isNotBlank()) add("季节:$season")
            addAll(hazardTags); addAll(relationTags); addAll(extraTags)
            // 通用地点类：聚落/集市/山林等由宿主以 extraTags 标注，此处不臆测。
        }
}

/** 一张机会牌：模板 + 本手权重（可核验为何抽到）。 */
data class OpportunityCard(
    val template: EventTemplate,
    val weight: Int,
    val matchedTags: Set<String>,
) {
    val title: String get() = template.title
    val tier: EventTier get() = template.tier
}

object TextCards {
    const val HAND_SIZE = 3
    const val MAX_OPTIONS = 6

    /**
     * 权重：基础 1（人人有机会）+ 每命中一标签 +10；隐患/关系标签命中额外 +15
     * （隐患征兆与旧怨优先浮现）；大势层在统计层 +20、详细层无隐患命中时 -0（不压制）；
     * 本地模板在非本地情境（标签无地点命中且 scope=LOCAL）权重归零不入池。
     */
    fun weightOf(template: EventTemplate, ctx: CardContext): Pair<Int, Set<String>> {
        val matched = template.triggerTags.intersect(ctx.tags)
        if (template.scope == EventScope.LOCAL &&
            template.triggerTags.any { it.startsWith("地点:") } &&
            matched.none { it.startsWith("地点:") }
        ) return 0 to matched
        var w = 1 + matched.size * 10
        w += matched.count { it.startsWith("隐患:") || it.startsWith("关系:") } * 15
        if (!ctx.detailedLayer && template.tier == EventTier.GRAND) w += 20
        return w to matched
    }

    /** 候选池：详细层=139 模板（+框架大势双层项）；统计层=大势纪事（极端6+框架统计/双层）。 */
    fun pool(ctx: CardContext): List<EventTemplate> =
        if (ctx.detailedLayer) {
            TextEventRegistry.all +
                TextEventRegistry.grandFramework.filter {
                    it.deliveryLayer == DeliveryLayer.BOTH || it.deliveryLayer == DeliveryLayer.DETAILED
                }
        } else {
            (TextEventRegistry.all + TextEventRegistry.grandFramework).filter {
                it.tier == EventTier.GRAND &&
                    (it.deliveryLayer == DeliveryLayer.STATISTICAL || it.deliveryLayer == DeliveryLayer.BOTH)
            }
        }

    /**
     * 抽 [count] 张不重复机会牌（默认 3 选 1）。
     * 种子确定性：seed 相同且情境相同 → 牌面完全相同；加权无放回抽样。
     */
    fun draw(ctx: CardContext, seed: Long, count: Int = HAND_SIZE): List<OpportunityCard> {
        require(count >= 1) { "抽牌数须 ≥1" }
        val scored = pool(ctx).mapNotNull { t ->
            val (w, matched) = weightOf(t, ctx)
            if (w > 0) OpportunityCard(t, w, matched) else null
        }
        require(scored.size >= count) { "候选池不足 $count 张（实 ${scored.size}）" }
        val rng = Random(seed)
        val remaining = scored.toMutableList()
        val hand = mutableListOf<OpportunityCard>()
        repeat(count) {
            val total = remaining.sumOf { it.weight }
            var roll = rng.nextInt(total)
            val picked = remaining.first { card ->
                roll -= card.weight
                roll < 0
            }
            hand += picked
            remaining.remove(picked) // 无放回：同手不重复
        }
        return hand
    }

    /** 每时辰种子：世界种子⊕天⊕时辰⊕地点，保证同存档复现、不同时辰换牌。 */
    fun seedFor(worldSeed: Long, day: Int, hour: Int, location: String): Long =
        worldSeed xor (day.toLong() * 1_000_003L) xor (hour.toLong() * 97L) xor
            location.hashCode().toLong()

    /**
     * 情境选项生成 ≤6：模板自带选项优先，其后补通用情境选项
     * （打听/休息/离开此地），按指令或标签去重，截断至 6。
     * 通用选项全是真指令；离开=去{location} 需宿主填目标地点。
     */
    fun optionsFor(card: OpportunityCard, ctx: CardContext): List<EventOption> {
        val generic = buildList {
            add(EventOption.open("打听消息", "打听消息"))
            if (ctx.hour >= 21 || ctx.hour < 5) add(EventOption.open("夜深休息", "休息"))
            else add(EventOption.open("稍作休息", "休息"))
            add(EventOption.open("离开此地", "去{location}"))
        }
        val seen = mutableSetOf<String>()
        return (card.template.options + generic)
            .filter { opt -> seen.add(opt.command ?: ("unavailable:" + opt.label)) }
            .take(MAX_OPTIONS)
    }
}
