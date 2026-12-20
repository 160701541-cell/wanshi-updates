package com.wanshi.game.render3d

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 场景逻辑生成器规则（2026-12-20，地面近景 v14 用户判定「就行」后落成规则）。
 *
 * v14 的因果链：路有来去（村口→林缘缺口、支路过渠进田）、田—埂—渠关系、
 * 石板只铺过渠与泥泞段、植物按生态位（蕨/蘑菇/落叶在树下，花在阳光空地，
 * 灌木只在边界，芦苇只在渠边）、泥斑只在低洼。随机撒取消，全部由
 * 遮荫 + 湿度 + 踩踏三因子决定草密度/草高/材质与物种落点。
 *
 * 本文件是纯规则层（无 Android 依赖，kotlinc 可直测）：调用方（VillageMesh）
 * 按真实场景坐标登记路网/水渠/边界线，[VegetationGen.scatter] 消费三因子，
 * 石板与落叶由 [slabs] / [litterUnder] 给出落点、VillageMesh 发射几何。
 * 风格色板见 greenware-test/万世美术风格圣经-要点.md（橄榄灰绿/赭土/青灰）。
 */
object SceneLogic {

    /** 路段：折线的一段，width 为路宽（米），muddy=低洼泥泞段（铺石板）。 */
    data class PathSeg(val x0: Float, val z0: Float, val x1: Float, val z1: Float,
                       val width: Float = 2.2f, val muddy: Boolean = false)

    /** 水渠段：沿田边挖深引水，渠边湿泥+芦苇，支路过渠铺石板。 */
    data class CanalSeg(val x0: Float, val z0: Float, val x1: Float, val z1: Float)

    /** 边界线：田埂/田角/林缘/院墙根——灌木只长边界，空地中央不长。 */
    data class BoundarySeg(val x0: Float, val z0: Float, val x1: Float, val z1: Float)

    /** 一处场景的逻辑登记：路网 + 水渠 + 边界。空登记=旧行为（无因子修正）。 */
    data class Ecology(
        val paths: List<PathSeg> = emptyList(),
        val canals: List<CanalSeg> = emptyList(),
        val boundaries: List<BoundarySeg> = emptyList()
    ) {
        val isEmpty get() = paths.isEmpty() && canals.isEmpty() && boundaries.isEmpty()
    }

    /** 树冠遮荫源：已落树的冠幅半径（米），由散布器树层先行产出。 */
    data class Canopy(val x: Float, val z: Float, val radius: Float)

    fun distToSeg(px: Float, pz: Float, x0: Float, z0: Float,
                  x1: Float, z1: Float): Float {
        val dx = x1 - x0; val dz = z1 - z0
        val len2 = dx * dx + dz * dz
        val t = if (len2 <= 0f) 0f else
            (((px - x0) * dx + (pz - z0) * dz) / len2).coerceIn(0f, 1f)
        val ex = px - (x0 + dx * t); val ez = pz - (z0 + dz * t)
        return sqrt(ex * ex + ez * ez)
    }

    /** 踩踏因子 0..1：路心=1（踩秃），路边耐踩踏矮草，离路 1.8 倍路宽外=0。 */
    fun tramplingAt(x: Float, z: Float, eco: Ecology): Float {
        var best = 0f
        for (p in eco.paths) {
            val d = distToSeg(x, z, p.x0, p.z0, p.x1, p.z1)
            val reach = p.width * 1.8f
            if (d < reach) best = max(best, 1f - d / reach)
        }
        return best
    }

    /** 渠边湿度增益 0..1：贴渠=1，8 米外衰减到近 0（芦苇/阔叶只长渠边）。 */
    fun canalMoistureAt(x: Float, z: Float, eco: Ecology): Float {
        var best = 0f
        for (c in eco.canals) {
            val d = distToSeg(x, z, c.x0, c.z0, c.x1, c.z1)
            best = max(best, exp(-d / 3.2f))
        }
        return best.coerceIn(0f, 1f)
    }

    fun distToCanal(x: Float, z: Float, eco: Ecology): Float =
        eco.canals.minOfOrNull { distToSeg(x, z, it.x0, it.z0, it.x1, it.z1) }
            ?: Float.MAX_VALUE

    fun distToBoundary(x: Float, z: Float, eco: Ecology): Float =
        eco.boundaries.minOfOrNull { distToSeg(x, z, it.x0, it.z0, it.x1, it.z1) }
            ?: Float.MAX_VALUE

    /** 遮荫因子 0..1：冠下中心最深，冠缘外衰减（蕨/落叶在内，花在外）。 */
    fun shadeAt(x: Float, z: Float, canopies: List<Canopy>): Float {
        var best = 0f
        for (c in canopies) {
            val dx = x - c.x; val dz = z - c.z
            val d = sqrt(dx * dx + dz * dz)
            val reach = c.radius * 1.35f
            if (d < reach) best = max(best, (1f - d / reach) * 0.92f)
        }
        return best.coerceIn(0f, 1f)
    }

    // ---- 三因子 → 物种密度/形态修正（乘在 VegetationGen.densityAt 之上） ----

    /** 草：踩踏重→稀疏（路心踩秃），遮荫中→略稀，湿度高→茂盛。 */
    fun grassFactor(shade: Float, moisture: Float, trample: Float): Float =
        ((1f - trample * 0.92f) * (1f - shade * 0.38f) *
            (0.72f + 0.45f * moisture)).coerceIn(0f, 1.3f)

    /** 草高：路边耐踩踏矮草，渠边/湿地高草，树荫下徒长略高。 */
    fun grassHeightScale(shade: Float, moisture: Float, trample: Float): Float =
        ((1f - trample * 0.62f) * (0.82f + 0.38f * moisture) *
            (1f + shade * 0.18f)).coerceIn(0.3f, 1.45f)

    /** 花：只在阳光空地与向阳田埂，树荫/田里/路心无花。 */
    fun flowerFactor(shade: Float, trample: Float): Float =
        ((1f - shade * 1.25f).coerceAtLeast(0f) * (1f - trample * 0.85f))
            .coerceIn(0f, 1f)

    /** 蕨：喜阴湿，树冠下+渠边才长，阳光空地基本不长。 */
    fun fernFactor(shade: Float, moisture: Float, trample: Float): Float =
        ((0.12f + shade * 1.15f) * (0.45f + 0.75f * moisture) *
            (1f - trample * 0.8f)).coerceIn(0f, 1.3f)

    /** 灌木：只在边界（田角/埂头/渠岸/林缘/院墙根），空地中央不长。 */
    fun shrubFactor(boundaryDist: Float, trample: Float): Float {
        val near = exp(-boundaryDist / 2.6f)
        return ((0.06f + near * 1.05f) * (1f - trample * 0.85f)).coerceIn(0f, 1.2f)
    }

    /** 芦苇：只在渠边/河岸湿泥带，离水越远越稀。 */
    fun reedFactor(canalDist: Float, moisture: Float): Float =
        (exp(-canalDist / 2.4f) * (0.35f + 0.85f * moisture)).coerceIn(0f, 1.2f)

    // ---- 石板踩踏逻辑：只铺两处，其余是踩实的土路 ----

    data class Slab(val x: Float, val z: Float, val yaw: Float, val scale: Float)

    /**
     * 石板落点：①支路过渠处三块（岸→水→埂，沿路向等距）；
     * ②泥泞路段按步幅 0.75m 交错铺（左右脚错开），不整路满铺。
     */
    fun slabs(eco: Ecology, seed: Int): List<Slab> {
        val out = ArrayList<Slab>()
        fun hash(k: Int): Float {
            var h = seed * 374761393 + k * 668265263
            h = (h xor (h shr 13)) * 1274126177
            return ((h xor (h shr 16)) and 0xFFFF) / 65535f
        }
        var key = 0
        // ① 过渠：路段与渠段求交，交点沿路向 -0.8/0/+0.8 三块
        for (p in eco.paths) for (c in eco.canals) {
            val hit = segIntersect(p.x0, p.z0, p.x1, p.z1,
                c.x0, c.z0, c.x1, c.z1) ?: continue
            val dx = p.x1 - p.x0; val dz = p.z1 - p.z0
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
            val ux = dx / len; val uz = dz / len
            val yaw = kotlin.math.atan2(ux, uz)
            for (off in listOf(-0.85f, 0f, 0.85f)) {
                key++
                out.add(Slab(hit.first + ux * off + (hash(key) - 0.5f) * 0.14f,
                    hit.second + uz * off + (hash(key + 500) - 0.5f) * 0.14f,
                    yaw + (hash(key + 900) - 0.5f) * 0.22f,
                    0.9f + hash(key + 1300) * 0.3f))
            }
        }
        // ② 泥泞段：步幅交错，路心左右错开如脚印
        for (p in eco.paths) {
            if (!p.muddy) continue
            val dx = p.x1 - p.x0; val dz = p.z1 - p.z0
            val len = sqrt(dx * dx + dz * dz)
            if (len < 0.8f) continue
            val ux = dx / len; val uz = dz / len
            val yaw = kotlin.math.atan2(ux, uz)
            var s = 0.4f; var step = 0
            while (s < len - 0.2f) {
                key++; step++
                val side = if (step % 2 == 0) 0.24f else -0.24f
                out.add(Slab(p.x0 + ux * s - uz * side + (hash(key) - 0.5f) * 0.1f,
                    p.z0 + uz * s + ux * side + (hash(key + 500) - 0.5f) * 0.1f,
                    yaw + (hash(key + 900) - 0.5f) * 0.3f,
                    0.85f + hash(key + 1300) * 0.35f))
                s += 0.75f
            }
        }
        return out
    }

    private fun segIntersect(x0: Float, z0: Float, x1: Float, z1: Float,
                             x2: Float, z2: Float, x3: Float, z3: Float):
            Pair<Float, Float>? {
        val d = (x1 - x0) * (z3 - z2) - (z1 - z0) * (x3 - x2)
        if (abs(d) < 1e-6f) return null
        val t = ((x2 - x0) * (z3 - z2) - (z2 - z0) * (x3 - x2)) / d
        val u = ((x2 - x0) * (z1 - z0) - (z2 - z0) * (x1 - x0)) / d
        if (t !in 0f..1f || u !in 0f..1f) return null
        return (x0 + (x1 - x0) * t) to (z0 + (z1 - z0) * t)
    }

    // ---- 落叶/枯枝：只在树冠下，风吹向一侧成漂移 ----

    data class Litter(val x: Float, val z: Float, val yaw: Float, val scale: Float)

    /** 每棵树冠下 5 片落叶盘落点，偏向东南（风漂移线方向）集中。 */
    fun litterUnder(canopies: List<Canopy>, seed: Int): List<Litter> {
        val out = ArrayList<Litter>()
        for ((ci, c) in canopies.withIndex()) {
            for (i in 0 until 5) {
                val k = ci * 131 + i * 17
                var h = seed * 374761393 + k * 668265263
                h = (h xor (h shr 13)) * 1274126177
                val r1 = ((h xor (h shr 16)) and 0xFFFF) / 65535f
                val a = r1 * 6.28318f
                // 半径偏冠缘+东南偏移：落叶不在树干正下方堆，在冠缘与下风侧
                val r = c.radius * (0.45f + r1 * 0.55f)
                out.add(Litter(
                    c.x + kotlin.math.sin(a) * r + c.radius * 0.22f,
                    c.z + kotlin.math.cos(a) * r + c.radius * 0.18f,
                    a, 0.7f + r1 * 0.7f))
            }
        }
        return out
    }

    /** 冠幅半径估算：与 TreeGrowth 冠层量级对齐（阔叶~2.2m×scale）。 */
    fun canopyRadius(scale: Float): Float = min(3.4f, max(1.2f, 2.2f * scale))
}
