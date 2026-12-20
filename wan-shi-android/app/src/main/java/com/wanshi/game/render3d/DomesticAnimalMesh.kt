package com.wanshi.game.render3d

import kotlin.math.sin

/**
 * 家畜真3D分部件网格 (2026-12-20 用户判定人物动物不合格后施工):
 * 此前村里只有妖兽 (狼/狐/蛇/猿/鹰/龟盒子拼), 鸡狗猪等家畜在
 * 3D 主画面根本不存在 (只活在台词里)。本文件补三类村落家畜:
 * 母鸡/公鸡、土狗、黑猪, 与 buildBeastParts 同契约——每部件独立
 * GLB、原点=关节枢轴、pivots[i]=[px,py,pz,相位,摆幅,常量俯仰,轴],
 * 轴0绕X摆(腿) 1绕Z滚(翅) 2绕Y扭(尾巴摇) 3头(俯仰+headDip
 * 啄食/低头) 4地面接触影(恒最后一部件, 半透明不投阴影, 与妖兽
 * 灵光环同槽位, 控制器 syncBeasts 无需改即可驱动)。
 * 朝向 +Z 为前, 地面 y=0, 米制真实比例: 母鸡高0.38m/土狗肩高
 * 0.45m/黑猪肩高0.62m (scale=1)。形体用斜圆柱/椭球/锥分层羽片
 * 拼出轮廓, 非单盒: 鸡有冠/肉垂/喙/颈羽/翼羽三层/尾羽扇/爪趾,
 * 狗有垂耳/吻/胸毛/卷尾, 猪有拱嘴盘/垂耳/鬃毛/卷尾。
 * 纯 Kotlin 无 Android 依赖, 可单测。接线: VillageMesh.buildBeastParts
 * 对 herdId=chicken/rooster/dog/pig 转调本文件 (串行窗口接线,
 * 未接线前不算进包)。
 */
object DomesticAnimalMesh {

    private fun c(hex: Int): FloatArray = WanshiPalette.linear(hex)
    private fun shade(a: FloatArray, f: Float) =
        floatArrayOf((a[0] * f).coerceAtMost(1f), (a[1] * f).coerceAtMost(1f),
            (a[2] * f).coerceAtMost(1f))

    /** 个体花色档案: seed 确定性派生毛色/斑纹, 同窝鸡狗猪不一个模子。 */
    data class Coat(val body: Int, val belly: Int, val accent: Int, val patch: Boolean)

    private fun hash01(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    fun coat(kind: String, seed: Int): Coat {
        val r = hash01(seed, 7)
        return when (kind) {
            "rooster" -> when {
                r < 0.4f -> Coat(0x8A4A2A, 0x5C3420, 0x2E4A4A, false) // 红羽绿尾
                r < 0.7f -> Coat(0x3A3A40, 0x2A2A30, 0x7A8A4A, false) // 黑羽
                else -> Coat(0xD8CDB8, 0xB8A888, 0x8A4A2A, true)     // 白羽
            }
            "dog" -> when {
                r < 0.35f -> Coat(0xC8A468, 0xE4D4B0, 0x8A6A42, false) // 黄狗
                r < 0.6f -> Coat(0x3C3833, 0x6E6258, 0x2A2622, false)  // 黑狗
                r < 0.85f -> Coat(0xE0D8C8, 0xF0E8D8, 0x8A6A42, true)  // 白狗黄斑
                else -> Coat(0x7A5A42, 0xC8B090, 0x4A3828, true)       // 花狗
            }
            "pig" -> when {
                r < 0.55f -> Coat(0x4A423E, 0x6E625C, 0x332C28, false) // 黑猪
                r < 0.85f -> Coat(0xD8B8A8, 0xEAD2C4, 0xB89080, true)  // 粉猪花斑
                else -> Coat(0x8A7A6E, 0xB8A696, 0x5C4E44, true)       // 灰花猪
            }
            else -> when { // hen 母鸡
                r < 0.45f -> Coat(0xA87A4E, 0xC8A878, 0x7A5636, true)  // 麻母鸡
                r < 0.75f -> Coat(0xE4DCC8, 0xF2ECDC, 0xB8A888, false) // 白母鸡
                else -> Coat(0x4A4038, 0x6E5E50, 0x332A24, false)      // 黑母鸡
            }
        }
    }

    fun isDomestic(herdId: String): Boolean =
        herdId == "chicken" || herdId == "rooster" || herdId == "dog" || herdId == "pig"

    /**
     * 构建家畜部件。kind=chicken/rooster/dog/pig, seed 决定花色,
     * scale 体型倍率 (幼崽0.5/成年1)。返回与 BeastParts 同型。
     */
    fun build(kind: String, seed: Int, scale: Float = 1f): VillageMesh.BeastParts {
        val sc = scale.coerceIn(0.3f, 1.6f)
        val coat = coat(kind, seed)
        val body = c(coat.body); val belly = c(coat.belly); val accent = c(coat.accent)
        val parts = ArrayList<Triple<VillageMesh.Mesh, FloatArray, Float>>()
        fun part(px: Float, py: Float, pz: Float, phase: Float, amp: Float,
                 constPitch: Float, axis: Float, alpha: Float = 1f,
                 build: (VillageMesh.Mesh) -> Unit) {
            val m = VillageMesh.Mesh(); m.forceTile = PbrAtlas.GENERIC
            build(m)
            parts.add(Triple(m, floatArrayOf(px, py, pz, phase, amp, constPitch, axis), alpha))
        }
        fun eyes(m: VillageMesh.Mesh, dx: Float, y: Float, z: Float, r: Float) {
            m.sphere(-dx, y, z, r, c(0x1A1612), 6, 4)
            m.sphere(dx, y, z, r, c(0x1A1612), 6, 4)
        }
        fun leg4(x: Float, y: Float, z: Float, len: Float, thick: Float,
                 phase: Float, col: FloatArray) =
            part(x, y, z, phase, 0.5f, 0f, 0f) { m ->
                // 上粗下细两段腿 + 爪掌, 非直筒盒
                m.cylinderBetween(0f, 0f, 0f, 0f, -len * 0.55f, 0.01f * sc,
                    thick, thick * 0.72f, col, 7)
                m.cylinderBetween(0f, -len * 0.55f, 0.01f * sc, 0f, -len, 0.02f * sc,
                    thick * 0.72f, thick * 0.55f, shade(col, 0.92f), 7)
                m.box(0f, -len + 0.025f * sc, 0.05f * sc, thick * 1.15f,
                    0.05f * sc, thick * 2.1f, shade(col, 0.8f))
            }

        when (kind) {
            "dog" -> {
                part(0f, 0f, 0f, 0f, 0.02f, 0f, 0f) { m -> // 躯干
                    m.sphere(0f, 0.40f * sc, 0.02f * sc, 0.21f * sc, body, 10, 7, scaleY = 0.92f)
                    m.sphere(0f, 0.42f * sc, 0.20f * sc, 0.185f * sc, shade(body, 1.04f), 10, 7) // 胸
                    m.sphere(0f, 0.42f * sc, -0.20f * sc, 0.19f * sc, shade(body, 0.97f), 10, 7) // 臀
                    m.sphere(0f, 0.32f * sc, 0.04f * sc, 0.18f * sc, belly, 9, 6, scaleY = 0.8f) // 腹
                    if (coat.patch) m.sphere(0.13f * sc, 0.48f * sc, -0.08f * sc,
                        0.13f * sc, accent, 8, 6, scaleY = 0.7f) // 背斑
                    m.cylinderBetween(0f, 0.46f * sc, 0.30f * sc, 0f, 0.56f * sc, 0.42f * sc,
                        0.13f * sc, 0.11f * sc, shade(body, 1.02f), 8) // 颈
                }
                part(0f, 0.56f * sc, 0.42f * sc, 0f, 0.07f, 0f, 3f) { m -> // 头
                    m.sphere(0f, 0.05f * sc, 0.05f * sc, 0.125f * sc, shade(body, 1.05f), 10, 7)
                    m.cylinderBetween(0f, 0.01f * sc, 0.12f * sc, 0f, -0.01f * sc, 0.28f * sc,
                        0.075f * sc, 0.05f * sc, belly, 8) // 吻
                    m.sphere(0f, 0f, 0.30f * sc, 0.035f * sc, c(0x241E1A), 7, 5) // 鼻
                    for (sd in listOf(-1f, 1f)) { // 垂耳
                        m.cylinderBetween(sd * 0.09f * sc, 0.14f * sc, 0.02f * sc,
                            sd * 0.15f * sc, -0.06f * sc, -0.02f * sc,
                            0.055f * sc, 0.035f * sc, accent, 7)
                        if (coat.patch && sd > 0) m.sphere(sd * 0.07f * sc, 0.09f * sc,
                            0.10f * sc, 0.07f * sc, accent, 7, 5, scaleY = 0.8f) // 眼斑
                    }
                    eyes(m, 0.065f * sc, 0.09f * sc, 0.15f * sc, 0.022f * sc)
                }
                part(0f, 0.50f * sc, -0.36f * sc, 0f, 0.55f, 0f, 2f) { m -> // 卷尾摇摆
                    m.cylinderBetween(0f, 0f, 0f, 0f, 0.16f * sc, -0.14f * sc,
                        0.04f * sc, 0.03f * sc, shade(body, 1.02f), 7)
                    m.cylinderBetween(0f, 0.16f * sc, -0.14f * sc, 0f, 0.24f * sc, -0.05f * sc,
                        0.03f * sc, 0.018f * sc, belly, 7) // 尾尖白
                }
                for ((lx, lz, ph) in listOf(
                    Triple(-0.11f, 0.20f, 0f), Triple(0.11f, 0.20f, 3.14159f),
                    Triple(-0.11f, -0.22f, 3.14159f), Triple(0.11f, -0.22f, 0f)))
                    leg4(lx * sc, 0.34f * sc, lz * sc, 0.34f * sc, 0.045f * sc, ph,
                        shade(body, 0.94f))
            }
            "pig" -> {
                part(0f, 0f, 0f, 0f, 0.015f, 0f, 0f) { m -> // 躯干: 圆滚长身
                    m.sphere(0f, 0.42f * sc, 0f, 0.30f * sc, body, 11, 8, scaleY = 0.95f)
                    m.sphere(0f, 0.44f * sc, 0.24f * sc, 0.27f * sc, shade(body, 1.03f), 11, 8)
                    m.sphere(0f, 0.44f * sc, -0.26f * sc, 0.28f * sc, shade(body, 0.98f), 11, 8)
                    m.sphere(0f, 0.30f * sc, 0f, 0.27f * sc, belly, 10, 7, scaleY = 0.82f) // 垂腹
                    if (coat.patch) {
                        m.sphere(0.20f * sc, 0.52f * sc, -0.10f * sc, 0.17f * sc, accent, 8, 6, scaleY = 0.75f)
                        m.sphere(-0.18f * sc, 0.46f * sc, 0.22f * sc, 0.13f * sc, accent, 8, 6, scaleY = 0.75f)
                    }
                    for (k in 0 until 6) // 背鬃
                        m.cone(0f, 0.70f * sc, (0.30f - k * 0.13f) * sc,
                            0.035f * sc, 0.09f * sc, accent, 5)
                }
                part(0f, 0.46f * sc, 0.44f * sc, 0f, 0.06f, 0.12f, 3f) { m -> // 头低拱
                    m.sphere(0f, 0f, 0.04f * sc, 0.19f * sc, shade(body, 1.04f), 10, 7, scaleY = 0.92f)
                    m.cylinderBetween(0f, -0.05f * sc, 0.16f * sc, 0f, -0.07f * sc, 0.30f * sc,
                        0.11f * sc, 0.095f * sc, belly, 9) // 拱嘴
                    m.cylinder(0f, -0.07f * sc, 0.30f * sc, 0.085f * sc, 0.085f * sc,
                        0.001f, shade(belly, 0.9f), 10) // 鼻盘(薄)
                    for (sd in listOf(-1f, 1f)) {
                        m.sphere(sd * 0.035f * sc, -0.07f * sc, 0.32f * sc,
                            0.018f * sc, c(0x3A2E2A), 6, 4) // 鼻孔
                        m.cylinderBetween(sd * 0.13f * sc, 0.14f * sc, 0f,
                            sd * 0.22f * sc, 0.02f * sc, 0.06f * sc,
                            0.075f * sc, 0.04f * sc, accent, 7) // 垂耳
                    }
                    eyes(m, 0.10f * sc, 0.06f * sc, 0.16f * sc, 0.024f * sc)
                }
                part(0f, 0.52f * sc, -0.50f * sc, 0f, 0.7f, 0f, 2f) { m -> // 卷尾
                    m.cylinderBetween(0f, 0f, 0f, 0.03f * sc, 0.07f * sc, -0.07f * sc,
                        0.022f * sc, 0.016f * sc, belly, 6)
                    m.cylinderBetween(0.03f * sc, 0.07f * sc, -0.07f * sc,
                        -0.02f * sc, 0.12f * sc, -0.03f * sc, 0.016f * sc, 0.01f * sc, belly, 6)
                }
                for ((lx, lz, ph) in listOf(
                    Triple(-0.16f, 0.26f, 0f), Triple(0.16f, 0.26f, 3.14159f),
                    Triple(-0.16f, -0.28f, 3.14159f), Triple(0.16f, -0.28f, 0f)))
                    leg4(lx * sc, 0.28f * sc, lz * sc, 0.28f * sc, 0.055f * sc, ph,
                        shade(body, 0.9f))
            }
            else -> { // chicken / rooster
                val rooster = kind == "rooster"
                val comb = c(0xB03A2E); val beak = c(0xD8A03C); val legC = c(0xC8A04A)
                part(0f, 0f, 0f, 0f, 0.03f, -0.18f, 0f) { m -> // 躯干前倾
                    m.sphere(0f, 0.24f * sc, -0.02f * sc, 0.145f * sc, body, 10, 7, scaleY = 0.95f)
                    m.sphere(0f, 0.22f * sc, 0.10f * sc, 0.125f * sc, belly, 9, 6) // 胸
                    m.sphere(0f, 0.27f * sc, -0.13f * sc, 0.12f * sc, shade(body, 0.95f), 9, 6) // 臀
                    if (coat.patch) for (k in 0 until 5) // 麻斑羽点
                        m.sphere((hash01(seed, 20 + k) - 0.5f) * 0.16f * sc,
                            (0.28f + hash01(seed, 30 + k) * 0.06f) * sc,
                            (-0.10f + hash01(seed, 40 + k) * 0.16f) * sc,
                            0.035f * sc, accent, 6, 4, scaleY = 0.6f)
                    // 尾羽扇: 公鸡长镰羽上翘, 母鸡短扇
                    val tailN = if (rooster) 5 else 4
                    for (k in 0 until tailN) {
                        val off = (k - (tailN - 1) / 2f) * 0.045f * sc
                        val len = (if (rooster) 0.34f else 0.18f) * sc
                        m.cylinderBetween(off * 0.5f, 0.30f * sc, -0.20f * sc,
                            off, (0.30f + len * 0.75f) * sc, (-0.20f - len * 0.8f) * sc,
                            0.028f * sc, 0.012f * sc,
                            if (rooster) accent else shade(body, 0.88f), 6)
                    }
                }
                for (sd in listOf(-1f, 1f)) // 双翼三层羽片绕Z微扇
                    part(sd * 0.11f * sc, 0.28f * sc, 0.02f * sc, 0f, sd * 0.12f, 0f, 1f) { m ->
                        for (k in 0 until 3)
                            m.cylinderBetween(0f, -k * 0.035f * sc, (0.06f - k * 0.05f) * sc,
                                sd * 0.03f * sc, (-0.05f - k * 0.04f) * sc,
                                (-0.14f - k * 0.03f) * sc,
                                0.045f * sc, 0.02f * sc, shade(body, 0.92f - k * 0.06f), 6)
                    }
                part(0f, 0.32f * sc, 0.14f * sc, 0f, 0.10f, 0f, 3f) { m -> // 颈+头啄食
                    m.cylinderBetween(0f, -0.06f * sc, -0.02f * sc, 0f, 0.06f * sc, 0.03f * sc,
                        0.055f * sc, 0.045f * sc, if (rooster) accent else shade(body, 1.05f), 8)
                    m.sphere(0f, 0.10f * sc, 0.05f * sc, 0.062f * sc, shade(body, 1.06f), 9, 6)
                    m.cylinderBetween(0f, 0.09f * sc, 0.10f * sc, 0f, 0.075f * sc, 0.19f * sc,
                        0.028f * sc, 0.004f, beak, 6) // 喙
                    val combN = if (rooster) 4 else 3
                    for (k in 0 until combN) // 鸡冠锯齿
                        m.sphere(0f, (0.155f + (if (k % 2 == 0) 0.02f else 0f)) * sc,
                            (0.01f + k * 0.035f) * sc,
                            (if (rooster) 0.032f else 0.024f) * sc, comb, 6, 4)
                    m.sphere(0f, 0.035f * sc, 0.10f * sc,
                        (if (rooster) 0.035f else 0.026f) * sc, comb, 6, 4, scaleY = 1.3f) // 肉垂
                    eyes(m, 0.045f * sc, 0.115f * sc, 0.09f * sc, 0.014f * sc)
                }
                for ((lx, ph) in listOf(-0.055f to 0f, 0.055f to 3.14159f))
                    part(lx * sc, 0.16f * sc, 0.02f * sc, ph, 0.55f, 0f, 0f) { m ->
                        m.cylinderBetween(0f, 0f, 0f, 0f, -0.15f * sc, 0.01f * sc,
                            0.016f * sc, 0.012f * sc, legC, 6)
                        for (t in -1..1) // 三趾
                            m.cylinderBetween(0f, -0.155f * sc, 0.01f * sc,
                                t * 0.035f * sc, -0.16f * sc, 0.075f * sc,
                                0.009f * sc, 0.004f, legC, 5)
                    }
            }
        }
        // 地面接触影: 恒最后一部件 (控制器按轴4贴地脉冲/不投阴影)
        val shadowR = when (kind) { "pig" -> 0.52f; "dog" -> 0.42f; else -> 0.24f } * sc
        part(0f, 0f, 0f, 0f, 0f, 0f, 4f, alpha = 0.22f) { m ->
            m.cylinder(0f, 0.008f, 0f, shadowR, shadowR, 0.012f, c(0x2A2620), 18)
        }
        return VillageMesh.BeastParts(
            parts.map { VillageMesh.toGlb(it.first, alpha = it.third, detail = false) },
            parts.map { it.second })
    }

    /** 啄食/低头相位: 周期性低头 (headDip 0..1), 鸡啄米/狗嗅地/猪拱食同源。 */
    fun headDip(kind: String, tSec: Float, seed: Int): Float {
        val period = when (kind) { "chicken", "rooster" -> 2.4f; "pig" -> 4.5f; else -> 5.5f }
        val ph = ((tSec / period) + hash01(seed, 3)) % 1f
        return when {
            ph < 0.18f -> sin(ph / 0.18f * 1.5708f)          // 低头
            ph < 0.55f -> 1f - 0.12f * sin((ph - 0.18f) * 40f) // 啄/拱小抖
            ph < 0.72f -> 1f - (ph - 0.55f) / 0.17f           // 抬头
            else -> 0f
        }.coerceIn(0f, 1f)
    }
}
