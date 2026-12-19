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
        LANTERN(1f, .706f, .361f, 7200f, 20f, 2.2f, .06f), // cd口径与GI lanternCd对齐(旧18cd在56000lux太阳下不可见) #FFB45C ~2700K
        WINDOW (1f, .788f, .475f, 4000f, 14f, 1.6f, 0f),     // #FFC978，整屋一盏
        HEARTH (1f, .478f, .2f,   8800f, 22f, 2.8f, .12f)     // #FF7A33
    }
}

class NightLightPool(private val engine: Engine, private val scene: Scene, budget: Int) {
    private val slots = IntArray(budget) { EntityManager.get().create() }
    val slotCount: Int get() = slots.size
    init {
        // 槽位组件只建一次 (line-light): 旧版每 250ms Builder 重建全部槽位,
        // 闪烁 4Hz 采样混叠 + native 组件 churn。现只 setPosition/Color/
        // Intensity/Falloff, 闪烁由 NightGlow.rank 逐帧给强度。
        slots.forEach { e ->
            scene.addEntity(e)
            LightManager.Builder(LightManager.Type.POINT).intensity(0f)
                .castShadows(false).build(engine, e)
        }
    }

    /** 吃 NightGlow.rank 分配 (已含 lit/闪烁/叠加守恒), 空槽熄灭。 */
    fun updateGlow(assignments: List<NightGlow.Assignment>) {
        val lm = engine.lightManager
        slots.forEachIndexed { i, e ->
            val inst = lm.getInstance(e); if (inst == 0) return@forEachIndexed
            val a = assignments.getOrNull(i)
            if (a == null) { lm.setIntensity(inst, 0f); return@forEachIndexed }
            val s = a.source
            lm.setPosition(inst, s.x, s.y, s.z)
            lm.setColor(inst, s.kind.r, s.kind.g, s.kind.b)
            lm.setFalloff(inst, s.kind.falloff)
            lm.setIntensity(inst, a.intensityCd)
        }
    }

    /** 旧登记口径兼容 (LightSource 调用方过渡期), 新代码走 updateGlow。 */
    fun update(nowMs: Long, camX: Float, camZ: Float, nightFactor: Float,
               sources: List<LightSource>, onEmissive: (Int, Float) -> Unit) {
        val glow = sources.map {
            NightGlow.GlowSource(it.id, it.x, it.y, it.z,
                NightGlow.GlowKind.valueOf(it.kind.name), it.houseId, seed = it.id)
        }
        // nightFactor 折进 hour 口径近似: 深夜 0 时 lit=1, 白天 12 时 lit=0
        val hour = if (nightFactor > 0.01f) 0f else 12f
        updateGlow(NightGlow.rank(glow, camX, camZ, hour, slots.size, emptySet(), nowMs))
        for (s in sources) onEmissive(s.id, s.kind.emissive * nightFactor)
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
