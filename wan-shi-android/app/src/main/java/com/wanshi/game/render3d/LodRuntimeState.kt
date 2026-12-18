package com.wanshi.game.render3d

/**
 * 渲染线程专用的逐实体 LOD 状态跟踪器。
 *
 * LodPolicy 负责无状态阈值；本类保存每个稳定实体 ID 的当前层级，
 * 使 4m 迟滞跨帧生效，避免实体在边界附近来回切网格。
 * 向近处移动时立即升级；远离时越过当前层级边界 + hysteresisM 才降级。
 *
 * 仅管理层级状态，不创建/销毁 Filament 资源，也不改变世界权威状态。
 * 调用方应在实体卸载/村落替换时 forget/clear。
 */
class LodRuntimeState(
    private val category: LodPolicy.Category,
    private val hysteresisM: Float = DEFAULT_HYSTERESIS_M
) {
    private val currentByEntity = HashMap<Int, LodPolicy.Tier>()

    init {
        require(hysteresisM.isFinite() && hysteresisM >= 0f) {
            "hysteresisM must be finite and >= 0"
        }
    }

    /** 返回本帧层级并保存状态；distanceM 必须是非负、有限的米制距离。 */
    fun update(entityId: Int, distanceM: Float): LodPolicy.Tier {
        require(distanceM.isFinite() && distanceM >= 0f) {
            "distanceM must be finite and >= 0"
        }
        val next = LodPolicy.tierFor(
            category = category,
            distanceM = distanceM,
            current = currentByEntity[entityId],
            hysteresisM = hysteresisM
        )
        currentByEntity[entityId] = next
        return next
    }

    fun current(entityId: Int): LodPolicy.Tier? = currentByEntity[entityId]

    /** 实体离开当前场景时清除，防止 ID 复用继承旧层级。 */
    fun forget(entityId: Int) {
        currentByEntity.remove(entityId)
    }

    /** 村落整体替换/渲染器 teardown 时调用。 */
    fun clear() {
        currentByEntity.clear()
    }

    val trackedCount: Int
        get() = currentByEntity.size

    companion object {
        const val DEFAULT_HYSTERESIS_M = 4f
    }
}
