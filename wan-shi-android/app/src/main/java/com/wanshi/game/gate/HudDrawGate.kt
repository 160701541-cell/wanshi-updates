package com.wanshi.game.gate

// HUD DrawCall 口径门 stage（纯逻辑，未合入主源）
// 队列3) HUD DrawCall 口径修复编译验证。根因类：HUD 每元素一 draw、隐藏/屏外仍提交、
// 同元素一帧重复提交、气泡无上限，口径不统一导致 batches 超预算 50 还查不出谁超。
// 口径：静态框体按图集页合并=每页1 draw；文字按字体图集=每页1；图标按图集页1；
// 进度条实例化=1；小地图=1；气泡每可见条1且上限8；动态数值文字并入文字批不单开。
object HudDrawGate {
    const val TOTAL_BUDGET = 50      // 全帧 batches 预算（技能铁律）
    const val HUD_BUDGET = 16        // HUD 子预算，余量留 3D 场景
    const val MAX_BUBBLES = 8
    const val MAX_ATLAS_PAGES = 4

    enum class Kind { STATIC_FRAME, TEXT, ICON, PROGRESS, MINIMAP, BUBBLE, DYNAMIC }
    data class Elem(val id: String, val kind: Kind, val atlasPage: Int = 0,
                    val visible: Boolean = true, val onScreen: Boolean = true,
                    val submitted: Boolean = true)
    data class Report(val ok: Boolean, val hudDraws: Int, val totalDraws: Int,
                      val byKind: Map<Kind, Int>, val errors: List<String>)

    fun evaluate(elems: List<Elem>, sceneDraws: Int): Report {
        val e = mutableListOf<String>()
        if (sceneDraws < 0) e += "SCENE_NEG:$sceneDraws"
        val seen = HashSet<String>()
        for (el in elems) {
            if (el.id.isBlank()) e += "BLANK_ID"
            if (!seen.add(el.id)) e += "DUP_SUBMIT:${el.id}"          // 同元素一帧重复提交
            if (el.submitted && !el.visible) e += "HIDDEN_DRAWN:${el.id}"
            if (el.submitted && !el.onScreen) e += "OFFSCREEN_DRAWN:${el.id}"
            if (el.atlasPage !in 0 until MAX_ATLAS_PAGES) e += "ATLAS_PAGE:${el.id}:${el.atlasPage}"
        }
        val live = elems.filter { it.submitted && it.visible && it.onScreen }
        val byKind = mutableMapOf<Kind, Int>()
        fun batched(kind: Kind): Int = live.filter { it.kind == kind }.map { it.atlasPage }.distinct().size
        byKind[Kind.STATIC_FRAME] = batched(Kind.STATIC_FRAME)
        byKind[Kind.TEXT] = batched(Kind.TEXT)
        byKind[Kind.ICON] = batched(Kind.ICON)
        // 动态数值必须并入文字批：单独 DYNAMIC 提交即口径违规（每元素一 draw 的源头）
        val dyn = live.count { it.kind == Kind.DYNAMIC }
        if (dyn > 0) e += "DYNAMIC_UNBATCHED:$dyn"
        byKind[Kind.DYNAMIC] = dyn
        byKind[Kind.PROGRESS] = if (live.any { it.kind == Kind.PROGRESS }) 1 else 0
        byKind[Kind.MINIMAP] = if (live.any { it.kind == Kind.MINIMAP }) 1 else 0
        val bubbles = live.count { it.kind == Kind.BUBBLE }
        if (bubbles > MAX_BUBBLES) e += "BUBBLE_OVER:$bubbles>$MAX_BUBBLES"
        byKind[Kind.BUBBLE] = bubbles
        val hud = byKind.values.sum()
        if (hud > HUD_BUDGET) e += "HUD_OVER:$hud>$HUD_BUDGET"
        val total = hud + maxOf(0, sceneDraws)
        if (total > TOTAL_BUDGET) e += "TOTAL_OVER:$total>$TOTAL_BUDGET"
        return Report(e.isEmpty(), hud, total, byKind, e)
    }

    // 帧统计口径：报 p95 不报平均（平均掩盖尖峰），样本<30 不许宣称达标
    fun p95(samples: List<Int>): Int? {
        if (samples.size < 30 || samples.any { it < 0 }) return null
        val s = samples.sorted()
        return s[minOf(s.size - 1, (s.size * 95 + 99) / 100 - 1)]
    }
}
