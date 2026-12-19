package com.wanshi.game.render3d

/**
 * Filament 主画面真实 draw 资产计数（2026-12-18 巡检审计整改）。
 *
 * 此前 HUD 批数读 Canvas IsoDrawStats.lastFrameBatches：Filament 成功时
 * 该值不更新（陈旧/0），红线又写死 50 不随画质档位预算（流畅50/均衡80/
 * 高110/满配160），导致满配机批数显示与变红口径全错，沿用的 202 也是
 * 2026-12-16 旧估算而非当前实测。
 *
 * 现在控制器每帧发布场景内实际资产数（基础层 + 建筑 + 演员部件，
 * 与 QualityProfile.estimatedBatches 同口径）与本档预算；HUD 只在
 * 数据新鲜（2 秒内）时采用，Filament 失败回退 Canvas 时自动过期，
 * HUD 改读 Canvas 批数与 50 预算，不冒充 3D 数据。
 */
object RenderDrawStats {
    @Volatile var batches: Int = 0
    @Volatile var budget: Int = 50
    @Volatile var updatedAtMs: Long = 0L
    /** diag 实测保留基线 (base+veg+buildings+actorsParts+sky, 不含
     *  glow/vfx/beast); -1=未知 (村落未加载), beastCap 动态封顶读它。 */
    @Volatile var reservedBatches: Int = -1
    /** 批0告警(场景消失嫌疑): 控制器置位,HUD/反馈须显式提示不静默。 */
    @Volatile var batchZeroAlarm: Boolean = false

    fun publish(batches: Int, budget: Int, nowMs: Long, reservedBatches: Int = -1) {
        this.batches = batches.coerceAtLeast(0)
        this.budget = budget.coerceAtLeast(1)
        this.updatedAtMs = nowMs
        this.reservedBatches = reservedBatches
    }

    /** 新鲜则返回 (批数, 预算)，过期/从未发布返回 null。纯逻辑，可单测。 */
    fun fresh(nowMs: Long, maxAgeMs: Long = 2_000L): Pair<Int, Int>? =
        if (updatedAtMs > 0L && nowMs - updatedAtMs in 0..maxAgeMs) batches to budget else null

    /** 新鲜且已知则返回保留基线, 否则 null (调用方回退 reservedEstimate)。 */
    fun freshReserved(nowMs: Long, maxAgeMs: Long = 2_000L): Int? =
        if (reservedBatches >= 0 && updatedAtMs > 0L &&
            nowMs - updatedAtMs in 0..maxAgeMs) reservedBatches else null

    fun reset() {
        batches = 0; budget = 50; updatedAtMs = 0L; batchZeroAlarm = false
        reservedBatches = -1
    }
}
