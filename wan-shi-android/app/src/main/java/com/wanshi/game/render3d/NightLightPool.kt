// 黑板15条移植组2：夜光颜色纹理参数之夜光池（色板43色/材质12种见 docs/BLACKBOARD_PORT.md）。
package com.wanshi.game.render3d // 已接线 VillageFilamentController 夜光登记（2026-12-18）
import com.google.android.filament.*
import kotlin.math.*

/**
 * 黑板组2 夜光池：灯笼/窗光/灶火共用点光池 + 月光方向光。
 * 预算：high 12 / mid 8 / low 4 盏真点光；其余只 emissive(+远距熄)。
 * 点光不投阴影（仅太阳/月亮方向光投），整屋窗光共用 1 盏。
 * 参数源：spec.json nightLights，改参数先改 spec 再同步此处。
 */
data class LightSource(val id: Int, val x: Float, val y: Float, val z: Float,
    val kind: Kind, val houseId: Int = -1) {
    enum class Kind(val r: Float, val g: Float, val b: Float,
        val candela: Float, val falloff: Float, val emissive: Float, val flicker: Float) {
        LANTERN(1f, .706f, .361f, 7200f, 20f, 2.2f, .06f) // cd口径与GI lanternCd对齐(旧18cd在56000lux太阳下不可见),   // #FFB45C ~2700K
        WINDOW (1f, .788f, .475f, 4000f, 14f, 1.6f, 0f),     // #FFC978，整屋一盏
        HEARTH (1f, .478f, .2f,   8800f, 22f, 2.8f, .12f)     // #FF7A33
    }
}

class NightLightPool(private val engine: Engine, private val scene: Scene, budget: Int) {
    private val slots = IntArray(budget) { EntityManager.get().create() }
    private val assigned = IntArray(budget) { -1 }
    private var lastAssignMs = 0L
    init { slots.forEach { scene.addEntity(it) } } // 实体常驻，只改参数，避免增删抖动

    /** 每帧调用；内部 4Hz 重分配，带 2m 滞回防灯光跳变。onEmissive 回调设置材质 emissive 强度。 */
    fun update(nowMs: Long, camX: Float, camZ: Float, nightFactor: Float,
               sources: List<LightSource>, onEmissive: (Int, Float) -> Unit) {
        // emissive 分层：<35m 全亮，35-70m 渐隐，>70m 熄（轮廓靠月光）
        for (s in sources) {
            val d = hypot(s.x - camX, s.z - camZ)
            val tier = when { d < 35f -> 1f; d < 70f -> 1f - (d - 35f) / 35f; else -> 0f }
            onEmissive(s.id, s.kind.emissive * nightFactor * tier)
        }
        if (nowMs - lastAssignMs < 250 || nightFactor <= 0.01f) {
            if (nightFactor <= 0.01f) assigned.fill(-1).also { rebuild(sources, 0f, nowMs) }
            return
        }
        lastAssignMs = nowMs
        val ranked = sources.map { it to hypot(it.x - camX, it.z - camZ) }
            .filter { it.second < 20f }                       // 18m + 2m 滞回
            .sortedBy { it.second - if (it.first.id in assigned) 2f else 0f }
            .take(slots.size)
        assigned.fill(-1); ranked.forEachIndexed { i, (s, _) -> assigned[i] = s.id }
        rebuild(sources, nightFactor, nowMs)
    }

    private fun rebuild(sources: List<LightSource>, nightFactor: Float, nowMs: Long) {
        val byId = sources.associateBy { it.id }
        slots.forEachIndexed { i, e ->
            val s = byId[assigned[i]]
            if (s == null || nightFactor <= 0f) {
                LightManager.Builder(LightManager.Type.POINT).intensity(0f).build(engine, e); return@forEachIndexed
            }
            val flick = 1f + s.kind.flicker * sin(nowMs * 0.044f + s.id * 1.7f) // ~7Hz 微闪
            LightManager.Builder(LightManager.Type.POINT)
                .color(s.kind.r, s.kind.g, s.kind.b)
                .intensity(s.kind.candela * nightFactor * flick)
                .falloff(s.kind.falloff)
                .position(s.x, s.y, s.z)
                .castShadows(false)
                .build(engine, e)
        }
    }
    fun destroy() { slots.forEach { scene.removeEntity(it); engine.destroyEntity(it); EntityManager.get().destroy(it) } }
}

/** 月光：游戏化 1200 lux（真实 0.1-0.3 不可玩），银蓝 #B9CBE8，唯一夜阴影光。 */
fun buildMoon(engine: Engine, scene: Scene, dirX: Float, dirY: Float, dirZ: Float): Int {
    val e = EntityManager.get().create()
    LightManager.Builder(LightManager.Type.DIRECTIONAL)
        .color(.725f, .796f, .91f).intensity(1200f)
        .direction(dirX, dirY, dirZ).castShadows(true).build(engine, e)
    scene.addEntity(e); return e
}
// 昼夜过渡：按 spec.json schedule 在 sunLux/moonLux/lanternOn/EV100 间插值，
// 相机曝光随 EV 走（Filament Camera.setExposure），禁止只压亮度不改曝光（灰黑根源之一）。
// 材质：albedo=sRGB，normal/ORM=Linear(Non-Color)；ORM: R=AO G=roughness B=metallic，
// glTF metallicRoughness 需拆 G/B 通道或在 .mat 中采样 ORM，勿把 ORM 直接当 MR 贴图。
