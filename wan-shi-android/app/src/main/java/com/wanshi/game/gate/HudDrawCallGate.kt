package com.wanshi.game.gate

// HUD DrawCall 口径门 stage（纯状态机，未合入主源）
// 治根因类：HUD 每元素一 draw 批数 79-112 超 50 预算、口径不清（静态/动态混算）、
// 降档先砍关键控件（帧率/触摸/摇杆/技能）而留装饰、NaN/负数污染统计。
// 口径：同 atlas+同材质+同混合模式的静态元素合 1 批；动态文本每字体页 1 批；
// 每独立纹理/遮罩/裁剪区各 +1；不可见/零面积不计。预算 50，超限按优先级降档：
// 装饰(0)先隐 -> 次要信息(1)合并刷新 -> 重要(2)只降刷新率 -> 关键(3)永不隐藏。
enum class HudPriority { DECOR, SECONDARY, IMPORTANT, CRITICAL }
data class HudElement(
    val id: String, val atlas: String, val material: String, val blend: String,
    val dynamicText: Boolean = false, val fontPage: String = "",
    val independentTexture: Boolean = false, val mask: Boolean = false, val clip: Boolean = false,
    val visible: Boolean = true, val areaPx: Double = 100.0,
    val priority: HudPriority = HudPriority.SECONDARY
)
data class HudVerdict(
    val batches: Int, val budget: Int, val overBy: Int,
    val hiddenIds: List<String>, val mergedGroups: Int, val reason: String
)
object HudDrawCallGate {
    const val BUDGET = 50
    fun countBatches(elements: List<HudElement>): Int {
        val live = elements.filter { it.visible && it.areaPx > 0.0 && it.areaPx.isFinite() }
        val staticGroups = live.filter { !it.dynamicText && !it.independentTexture }
            .map { Triple(it.atlas, it.material, it.blend) }.toSet().size
        val textGroups = live.filter { it.dynamicText }
            .map { it.fontPage.ifEmpty { "default" } }.toSet().size
        val independent = live.count { it.independentTexture && !it.dynamicText }
        val extra = live.count { it.mask } + live.count { it.clip }
        return staticGroups + textGroups + independent + extra
    }
    fun evaluate(elements: List<HudElement>, budget: Int = BUDGET): HudVerdict {
        require(budget > 0) { "budget must be positive" }
        // 非法元素具名拒绝统计：NaN/负面积不计入（countBatches 已过滤），重复 id 只算首个
        val dedup = elements.distinctBy { it.id }
        val batches = countBatches(dedup)
        if (batches <= budget) return HudVerdict(batches, budget, 0, emptyList(),
            dedup.filter { it.visible }.size - batches.coerceAtLeast(0), "within budget")
        // 超限降档：依次隐藏 DECOR、SECONDARY 直到达标；IMPORTANT/CRITICAL 永不隐藏
        var current = dedup
        val hidden = mutableListOf<String>()
        for (tier in listOf(HudPriority.DECOR, HudPriority.SECONDARY)) {
            if (countBatches(current) <= budget) break
            // 先隐独立纹理/带遮罩的（每隐一个真省批），同批组内元素隐藏不省批排后面
            val candidates = current.filter { it.priority == tier && it.visible }
                .sortedByDescending { (if (it.independentTexture) 2 else 0) + (if (it.mask) 1 else 0) + (if (it.clip) 1 else 0) }
            for (c in candidates) {
                if (countBatches(current) <= budget) break
                current = current.map { if (it.id == c.id) it.copy(visible = false) else it }
                hidden += c.id
            }
        }
        val after = countBatches(current)
        val reason = when {
            after <= budget -> "degraded to budget by hiding ${hidden.size} low-priority"
            else -> "still over by ${after - budget}: critical/important alone exceed budget, must merge atlases (hard conflict, do not hide critical)"
        }
        return HudVerdict(after, budget, (after - budget).coerceAtLeast(0), hidden,
            current.filter { it.visible }.size - after.coerceAtLeast(0), reason)
    }
    // 帧率/触摸反馈/摇杆/技能键为 CRITICAL：降档后必须仍可见
    fun criticalSurvive(elements: List<HudElement>, verdict: HudVerdict): Boolean =
        elements.filter { it.priority == HudPriority.CRITICAL && it.visible }
            .none { it.id in verdict.hiddenIds }
}
