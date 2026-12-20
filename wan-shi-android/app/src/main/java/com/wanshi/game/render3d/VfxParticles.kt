package com.wanshi.game.render3d

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 真3D粒子特效 (line-vfx, 2026-12-19): 各灵根招式 / 阵法 / 妖兽化 /
 * 法则禁术 / 受伤血液, 接 Filament 同场景。
 *
 * 与既有 wanshi-vfx-ingame 序列帧线 (VfxSequence 公告板图集, 未进快照)
 * 的分工: 本线粒子是真三维几何——每颗粒子一个八面体碎片 (6 顶点
 * 8 三角), 同一发射器全部粒子合并为单 primitive, 12 个相位节点
 * (phase-0..11) 共用一个 GLB 资产, 控制器逐帧只切可见层 + 根变换,
 * 不逐帧 create/destroy native 资产 (F6/F7 泄漏史)。无纸片/公告板/
 * 背景图: 绕到侧面看仍是立体碎片云, 不是一张面片。
 *
 * 夜里可见: 材质 emissiveFactor = 本套颜色 x Kind.emissive (glTF
 * emissive 不乘顶点色, 故颜色写进 emissiveFactor, 顶点色只做明暗
 * 变化), 不依赖太阳/月光/灯笼; 血液 emissive 压到 0.28 防夜里
 * 发光假血, 其余 1.4~2.2 保证无光处可辨。混合如实: alphaMode=BLEND
 * 近似辉光, 非真 Additive (需自定义 filamat, 本管线暂无), 亮背景
 * 下会被 alpha 压暗, 真机判定为准。
 *
 * 帧预算: 每发射器 1 可见相位 = 1 draw; 并发上限按画质档
 * (流畅2/均衡4/高6/满配8), 粒子数按档缩放 (0.35/0.6/1.0/1.4),
 * 低配先砍粒子数与并发, 不砍玩家本人特效 (玩家优先占槽)。
 *
 * 纯 Kotlin 无 Android 依赖, 可 kotlinc 直测 (映射/相位/位置确定性/
 * GLB 结构/预算边界)。
 */
object VfxParticles {

    /** 粒子运动族: 32 种灵根属性归入 6 族, 颜色逐属性区分。 */
    enum class Motion { RISE, FALL, ORBIT, SWIRL, GROUND, PULSE }

    /**
     * @param loop true 循环 (修炼/阵法), false 一次性播完自毁 (妖兽化/
     *   法则禁术/血液), 由 phaseAt 返回 -1 通知控制器回收槽位。
     * @param anchorYM 发射器锚点离地高 (米): 阵法/法则贴地, 其余在
     *   躯干高; 控制器加 Actor.altM。
     * @param emissive 自发光倍率 (夜里可见的唯一保障, 见类注释)。
     */
    enum class Kind(val label: String, val loop: Boolean, val durationSec: Float,
                    val anchorYM: Float, val emissive: Float, val radiusM: Float,
                    val baseParticles: Int) {
        ELEMENTAL("灵根招式", true, 1.2f, 1.1f, 1.6f, 1.1f, 48),
        FORMATION("阵法", true, 2.4f, 0.06f, 1.4f, 2.3f, 72),
        BEAST_TRANSFORM("妖兽化", false, 1.8f, 1.0f, 1.8f, 1.6f, 64),
        LAW_FORBIDDEN("法则禁术", false, 2.6f, 0.06f, 2.2f, 3.2f, 96),
        BLOOD("受伤血液", false, 0.9f, 1.15f, 0.28f, 0.55f, 36),
        // 御剑遁光尾迹 (vfx-0022): loop 相位内粒子自剑头向 -x 拖尾,
        // 发射器本体由 Village3DScene 按 swordTrailAt 逐帧平移 (15 m/s),
        // anchorYM=0, 高度走 ParticleCue.altM (22 m)。筑基判据, 非境界文字。
        SWORD_TRAIL("御剑尾迹", true, 0.8f, 0f, 2.0f, 8.0f, 72)
    }

    data class ElementSpec(val element: String, val r: Float, val g: Float,
                           val b: Float, val motion: Motion)

    // hex 为 sRGB 登记色，emissiveFactor/COLOR_0 按线性解释，须过 EOTF
    // （旧版 /255 直写与旧 VillageMesh.c() 同病，招式色发灰）。
    private fun spec(element: String, hex: Int, motion: Motion): ElementSpec {
        val lin = WanshiPalette.linear(hex)
        return ElementSpec(element, lin[0], lin[1], lin[2], motion)
    }

    /**
     * 灵根属性全表: 与 Cultivation.ROOT_ELEMENTS 同口径 (设定原文
     * 五行 + 变异 27 种), 单测逐项核对无遗漏。颜色为招式辨识色,
     * 不是参数表摆设——buildGlb 的 emissiveFactor 与顶点色真取此表。
     */
    val ELEMENTS: Map<String, ElementSpec> = listOf(
        spec("金", 0xF2C84B, Motion.ORBIT), spec("木", 0x4E9A3E, Motion.GROUND),
        spec("水", 0x3E7FC8, Motion.FALL), spec("火", 0xE85A2A, Motion.RISE),
        spec("土", 0xB08D57, Motion.GROUND), spec("风", 0x9AD8C8, Motion.SWIRL),
        spec("雷", 0x8A6FF2, Motion.PULSE), spec("冰", 0xBFE8F2, Motion.FALL),
        spec("光", 0xFFF2C8, Motion.RISE), spec("暗", 0x4A3A6E, Motion.PULSE),
        spec("毒", 0x6EB83E, Motion.SWIRL), spec("血", 0xA81E2E, Motion.PULSE),
        spec("魂", 0xC8D8E8, Motion.SWIRL), spec("阴", 0x5A6E8A, Motion.PULSE),
        spec("阳", 0xFFB84B, Motion.RISE), spec("星", 0xD8E2FF, Motion.ORBIT),
        spec("空", 0xA8B8C8, Motion.PULSE), spec("时", 0xE8D8A8, Motion.ORBIT),
        spec("幻", 0xE89AD8, Motion.SWIRL), spec("音", 0x7AC8E8, Motion.PULSE),
        spec("磁", 0x8A9AB8, Motion.ORBIT), spec("生", 0x8AE89A, Motion.GROUND),
        spec("死", 0x6E6E72, Motion.PULSE), spec("梦", 0xB89AE8, Motion.SWIRL),
        spec("重", 0x8A6E4B, Motion.GROUND), spec("虚", 0xC8C8D8, Motion.PULSE),
        spec("因果", 0xD8B878, Motion.ORBIT), spec("轮回", 0x9A7AC8, Motion.ORBIT),
        spec("造化", 0x7AE8C8, Motion.SWIRL), spec("混沌", 0x7A6E8A, Motion.PULSE),
        spec("鸿蒙", 0xE8C87A, Motion.RISE), spec("虚无", 0x3A3A44, Motion.PULSE)
    ).associateBy { it.element }

    /** 未知/空属性回退金 (凡人 NPC 攻击不至于无色); 调用方应传真灵根。 */
    fun specFor(element: String): ElementSpec =
        ELEMENTS[element] ?: ELEMENTS.getValue("金")

    /** NPC 无灵根数据时的确定性五行 (只给修士/僧人用, 见 Village3DScene)。 */
    fun elementForSeed(seed: Int): String =
        listOf("金", "木", "水", "火", "土")[(seed and Int.MAX_VALUE) % 5]

    /** 非灵根套的固定色 (阵法青金 / 妖兽化琥珀绿 / 法则紫白 / 血暗红)。 */
    fun kindRgb(kind: Kind, element: String): FloatArray = when (kind) {
        Kind.ELEMENTAL -> specFor(element).let { floatArrayOf(it.r, it.g, it.b) }
        Kind.FORMATION -> floatArrayOf(0.35f, 0.95f, 0.80f)
        Kind.BEAST_TRANSFORM -> floatArrayOf(0.95f, 0.62f, 0.25f)
        Kind.LAW_FORBIDDEN -> floatArrayOf(0.78f, 0.62f, 1.0f)
        Kind.BLOOD -> floatArrayOf(0.55f, 0.06f, 0.09f)
        Kind.SWORD_TRAIL -> floatArrayOf(0.72f, 0.92f, 0.88f) // 遁光青白, 同 IsoScene 旧色
    }

    const val PHASES = 12

    /** 并发发射器上限 (每槽 1 draw): 低配先砍并发, 玩家优先占槽。 */
    fun maxConcurrent(tier: QualityTier): Int = when (tier) {
        QualityTier.LOW -> 2; QualityTier.MEDIUM -> 4
        QualityTier.HIGH -> 6; QualityTier.ULTRA -> 8
    }

    /** 单发射器粒子数按档缩放; 下限 8 防低配砍成看不见。 */
    fun particleCount(kind: Kind, tier: QualityTier): Int {
        val scale = when (tier) {
            QualityTier.LOW -> 0.35f; QualityTier.MEDIUM -> 0.6f
            QualityTier.HIGH -> 1.0f; QualityTier.ULTRA -> 1.4f
        }
        return (kind.baseParticles * scale).toInt().coerceAtLeast(8)
    }

    /** 同屏可见三角上限 (每发射器 1 相位 x 粒子 x 8 三角), 帧预算口径。 */
    fun visibleTriangleCap(tier: QualityTier): Int =
        maxConcurrent(tier) * particleCount(Kind.LAW_FORBIDDEN, tier) * 8

    /**
     * elapsed 秒 -> 相位号 0..PHASES-1; 一次性套播完返回 -1 (回收)。
     * 循环套 elapsed<0 (时钟未到) 返回 0; 一次性套返回 -1 不预播。
     */
    fun phaseAt(kind: Kind, elapsedSec: Float): Int {
        if (elapsedSec < 0f) return if (kind.loop) 0 else -1
        val f = floor(elapsedSec / kind.durationSec * PHASES).toInt()
        return if (kind.loop) f % PHASES else if (f >= PHASES) -1 else f
    }

    /**
     * 动作 -> 粒子套 (触发条件唯一口径):
     * - 受伤 (hurt 独立标记, 不用 ACTION_HURT——病卧 LIE 也映射 HURT,
     *   躺着养病的人喷血是假) -> 血液, 与攻击可叠加;
     * - 攻击/修炼 -> 本人灵根招式粒子; 玩家修炼再加脚下阵法
     *   (NPC 修炼只给灵根粒子, 防满村阵法抢并发槽);
     * - 妖兽化/法则禁术无日常动作触发, 只走控制器 particleCues
     *   显式触发 (战斗/突破系统喂入), 不在此臆造。
     */
    fun kindsForActor(action: Int, hurt: Boolean, isPlayer: Boolean): List<Kind> {
        val out = ArrayList<Kind>(2)
        if (hurt) out.add(Kind.BLOOD)
        when (action) {
            GaitPose.ACTION_ATTACK -> out.add(Kind.ELEMENTAL)
            GaitPose.ACTION_CULTIVATE -> {
                out.add(Kind.ELEMENTAL)
                if (isPlayer) out.add(Kind.FORMATION)
            }
        }
        return out
    }

    // 御剑过境节律 (vfx-0022): 每 24 s 一趟, 每趟 6 s 横穿玩家上空
    // 90 m (15 m/s), 其余 18 s 无 cue (槽位回收, 不常驻占 draw)。
    const val SWORD_PERIOD_SEC = 24f
    const val SWORD_PASS_SEC = 6f
    const val SWORD_ALT_M = 22f
    const val SWORD_HALF_SPAN_M = 45f
    const val SWORD_LANE_Z_M = -18f // 玩家北侧 18 m 航道, 仰望可入画

    /** 本趟起始场景时钟 (cue startT 必须逐帧稳定, 否则控制器槽 key
     *  每帧变 -> GLB 每帧重建; 同趟恒定, 跨趟才换槽)。 */
    fun swordPassStart(tSec: Float): Float =
        floor(tSec / SWORD_PERIOD_SEC) * SWORD_PERIOD_SEC

    /** tSec 时刻剑头世界坐标 [x, z, altM]; 不在过境窗口返回 null。
     *  x: playerX-45 -> playerX+45 线性; z/alt 恒定。纯函数可单测。 */
    fun swordTrailAt(tSec: Float, playerX: Float, playerZ: Float): FloatArray? {
        val u = (tSec - swordPassStart(tSec)) / SWORD_PASS_SEC
        if (u < 0f || u >= 1f) return null
        return floatArrayOf(
            playerX - SWORD_HALF_SPAN_M + u * 2f * SWORD_HALF_SPAN_M,
            playerZ + SWORD_LANE_Z_M, SWORD_ALT_M)
    }

    private fun hash01(seed: Int, i: Int, salt: Int): Float {
        var h = seed * 374761393 + i * 668265263 + salt * 2246822519L.toInt()
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }

    /**
     * 第 phase 相位的粒子中心 (相对发射器锚点, 米), 扁平 xyz 数组。
     * 确定性: 同 (kind, element, phase, count, seed) 恒同结果, 单测
     * 与真机同口径。循环套用 life=frac(u+phase/PHASES) 使粒子跨
     * 相位连续走完一生再重生, 不整云跳变; 一次性套 life=phase 进度。
     */
    fun positions(kind: Kind, element: String, phase: Int, count: Int,
                  seed: Int): FloatArray {
        val p = phase.coerceIn(0, PHASES - 1).toFloat() / PHASES
        val out = FloatArray(count * 3)
        val motion = specFor(element).motion
        for (i in 0 until count) {
            val u = hash01(seed, i, 1); val v = hash01(seed, i, 2)
            val w = hash01(seed, i, 3)
            val life = if (kind.loop) (u + p) % 1f else p
            var x = 0f; var y = 0f; var z = 0f
            when (kind) {
                Kind.ELEMENTAL -> {
                    val ang = (u * 2f + when (motion) {
                        Motion.ORBIT -> p * 2f; Motion.SWIRL -> life * 4f
                        Motion.RISE, Motion.FALL -> life * 1.5f
                        else -> p
                    }) * PI.toFloat()
                    val r = kind.radiusM * when (motion) {
                        Motion.RISE, Motion.FALL -> 1f - life * 0.5f
                        Motion.ORBIT -> 0.75f + 0.25f * sin((v + p) * 2f * PI.toFloat())
                        Motion.SWIRL -> 0.25f + 0.75f * life
                        Motion.GROUND -> 0.4f + 0.6f * v
                        Motion.PULSE -> sin(life * PI.toFloat())
                    }
                    x = cos(ang) * r; z = sin(ang) * r
                    y = when (motion) {
                        Motion.RISE -> -0.9f + life * 2.0f
                        Motion.FALL -> 1.1f - life * 2.0f
                        Motion.ORBIT -> sin((w + p) * 2f * PI.toFloat()) * 0.55f
                        Motion.SWIRL -> -0.9f + life * 1.8f
                        Motion.GROUND -> -1.02f + 0.3f * sin(life * PI.toFloat())
                        Motion.PULSE -> cos(u * 2f * PI.toFloat()) * 0.65f *
                            sin(life * PI.toFloat())
                    }
                }
                Kind.FORMATION -> {
                    val ring = i % 3
                    val ringR = floatArrayOf(0.85f, 1.55f, 2.3f)[ring]
                    val dir = if (ring == 1) -1f else 1f
                    val ang = (i.toFloat() / count * 2f + dir * p) * PI.toFloat()
                    x = cos(ang) * ringR; z = sin(ang) * ringR
                    y = 0.04f + 0.07f * sin((u + p * 2f) * 2f * PI.toFloat())
                }
                Kind.BEAST_TRANSFORM -> {
                    val ang = (u * 2f + life * 1.5f) * PI.toFloat()
                    val r = kind.radiusM * life * (0.45f + 0.75f * v)
                    x = cos(ang) * r; z = sin(ang) * r
                    y = -0.7f + sin(life * PI.toFloat()) * (0.8f + 1.1f * w) -
                        life * 0.3f
                }
                Kind.LAW_FORBIDDEN -> {
                    if (i % 4 == 0) {
                        val ringY = if (i % 8 == 0) 1.2f else 3.4f
                        val dir = if (i % 8 == 0) 1f else -1f
                        val ang = (u * 2f + dir * p * 2f) * PI.toFloat()
                        x = cos(ang) * kind.radiusM * 0.8f
                        z = sin(ang) * kind.radiusM * 0.8f; y = ringY
                    } else {
                        val ang = (u * 2f + life * 3f) * PI.toFloat()
                        val r = kind.radiusM * 0.45f * (1f - life * 0.55f)
                        x = cos(ang) * r; z = sin(ang) * r; y = life * 5.6f
                    }
                }
                Kind.BLOOD -> {
                    val t = life
                    x = (u - 0.5f) * 1.7f * t
                    z = (v - 0.5f) * 1.7f * t
                    y = (0.9f + 0.9f * w) * t - 2.4f * t * t
                }
                Kind.SWORD_TRAIL -> {
                    // 尾长 8 m: life 0=剑头, 1=尾端; 横向散布随 life 收窄
                    // (头宽 0.5 m -> 尾宽 0.1 m), 纵向抖动 +-0.15 m。
                    x = -life * kind.radiusM
                    val spread = 0.5f - 0.4f * life
                    z = (v - 0.5f) * spread
                    y = (w - 0.5f) * 0.3f * (1f - life * 0.6f)
                }
            }
            out[i * 3] = x; out[i * 3 + 1] = y; out[i * 3 + 2] = z
        }
        return out
    }

    /** 粒子碎片半径 (米): 阵法符碎片/法则碎片大, 血滴小而拉长。 */
    fun shardRadius(kind: Kind, i: Int): Float = when (kind) {
        Kind.FORMATION -> if (i % 8 == 0) 0.13f else 0.05f
        Kind.LAW_FORBIDDEN -> 0.075f
        Kind.BLOOD -> 0.032f
        Kind.BEAST_TRANSFORM -> 0.065f
        Kind.ELEMENTAL -> 0.055f
        Kind.SWORD_TRAIL -> 0.09f // 22 m 高空远看, 小于此不可辨
    }

    /**
     * 单套 GLB: PHASES 个相位节点 (phase-i), 每节点一个合并
     * 八面体粒子网格 (count 颗 x 6 顶点 8 三角), 共用一个
     * emissive BLEND 材质。控制器按相位切 layer mask, 任一时刻
     * 只有一相位可见 = 1 draw。顶点色 alpha 随粒子一生淡入淡出
     * (血液只淡出), 与 emissive 相乘观感由真机判定。
     */
    fun buildGlb(kind: Kind, element: String, count: Int, seed: Int): ByteArray {
        val rgb = kindRgb(kind, element)
        val bin = java.io.ByteArrayOutputStream()
        fun putFloats(a: FloatArray) {
            val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            a.forEach { bb.putFloat(it) }; bin.write(bb.array())
        }
        fun putInts(a: IntArray) {
            val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            a.forEach { bb.putInt(it) }; bin.write(bb.array())
        }
        val views = ArrayList<String>(); val accessors = ArrayList<String>()
        val meshes = ArrayList<String>(); val nodes = ArrayList<String>()
        for (phase in 0 until PHASES) {
            val centers = positions(kind, element, phase, count, seed)
            val pos = FloatArray(count * 18); val nor = FloatArray(count * 18)
            val col = FloatArray(count * 24); val idx = IntArray(count * 24)
            val p = phase.toFloat() / PHASES
            for (i in 0 until count) {
                val cx = centers[i * 3]; val cy = centers[i * 3 + 1]
                val cz = centers[i * 3 + 2]
                val r = shardRadius(kind, i)
                val elong = if (kind == Kind.BLOOD) 1.9f else 1.35f
                val verts = floatArrayOf(
                    r, 0f, 0f, -r, 0f, 0f, 0f, r * elong, 0f,
                    0f, -r * elong, 0f, 0f, 0f, r, 0f, 0f, -r)
                val u = hash01(seed, i, 1)
                val life = if (kind.loop) (u + p) % 1f else p
                val alpha = if (kind == Kind.BLOOD) 0.92f * (1f - life * 0.45f)
                    else (0.25f + 0.75f * sin(life * PI.toFloat())).coerceIn(0f, 1f)
                val shade = 0.75f + 0.45f * hash01(seed, i, 4)
                for (vi in 0 until 6) {
                    val o = (i * 6 + vi) * 3
                    pos[o] = cx + verts[vi * 3]
                    pos[o + 1] = cy + verts[vi * 3 + 1]
                    pos[o + 2] = cz + verts[vi * 3 + 2]
                    val nl = sqrt(verts[vi * 3] * verts[vi * 3] +
                        verts[vi * 3 + 1] * verts[vi * 3 + 1] +
                        verts[vi * 3 + 2] * verts[vi * 3 + 2])
                        .coerceAtLeast(1e-6f)
                    nor[o] = verts[vi * 3] / nl
                    nor[o + 1] = verts[vi * 3 + 1] / nl
                    nor[o + 2] = verts[vi * 3 + 2] / nl
                    val co = (i * 6 + vi) * 4
                    col[co] = (rgb[0] * shade).coerceAtMost(1f)
                    col[co + 1] = (rgb[1] * shade).coerceAtMost(1f)
                    col[co + 2] = (rgb[2] * shade).coerceAtMost(1f)
                    col[co + 3] = alpha
                }
                val faces = intArrayOf(
                    2, 4, 0, 2, 0, 5, 2, 5, 1, 2, 1, 4,
                    3, 0, 4, 3, 5, 0, 3, 1, 5, 3, 4, 1)
                for (fi in faces.indices) idx[i * 24 + fi] = i * 6 + faces[fi]
            }
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
            var minZ = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (vi in 0 until count * 6) {
                minX = minOf(minX, pos[vi * 3]); maxX = maxOf(maxX, pos[vi * 3])
                minY = minOf(minY, pos[vi * 3 + 1]); maxY = maxOf(maxY, pos[vi * 3 + 1])
                minZ = minOf(minZ, pos[vi * 3 + 2]); maxZ = maxOf(maxZ, pos[vi * 3 + 2])
            }
            val base = phase * 4
            val posOff = bin.size(); putFloats(pos)
            val norOff = bin.size(); putFloats(nor)
            val colOff = bin.size(); putFloats(col)
            val idxOff = bin.size(); putInts(idx)
            views.add("{\"buffer\":0,\"byteOffset\":$posOff,\"byteLength\":${pos.size * 4}}")
            views.add("{\"buffer\":0,\"byteOffset\":$norOff,\"byteLength\":${nor.size * 4}}")
            views.add("{\"buffer\":0,\"byteOffset\":$colOff,\"byteLength\":${col.size * 4}}")
            views.add("{\"buffer\":0,\"byteOffset\":$idxOff,\"byteLength\":${idx.size * 4}}")
            accessors.add("{\"bufferView\":$base,\"componentType\":5126," +
                "\"count\":${count * 6},\"type\":\"VEC3\"," +
                "\"min\":[$minX,$minY,$minZ],\"max\":[$maxX,$maxY,$maxZ]}")
            accessors.add("{\"bufferView\":${base + 1},\"componentType\":5126," +
                "\"count\":${count * 6},\"type\":\"VEC3\"}")
            accessors.add("{\"bufferView\":${base + 2},\"componentType\":5126," +
                "\"count\":${count * 6},\"type\":\"VEC4\"}")
            accessors.add("{\"bufferView\":${base + 3},\"componentType\":5125," +
                "\"count\":${idx.size},\"type\":\"SCALAR\"}")
            meshes.add("{\"primitives\":[{\"attributes\":{\"POSITION\":$base," +
                "\"NORMAL\":${base + 1},\"COLOR_0\":${base + 2}}," +
                "\"indices\":${base + 3},\"material\":0}]}")
            nodes.add("{\"mesh\":$phase,\"name\":\"phase-$phase\"}")
        }
        val binBytes = bin.toByteArray()
        val e = kind.emissive
        val material = "{\"name\":\"wanshi-vfx-particles\"," +
            "\"pbrMetallicRoughness\":{\"baseColorFactor\":[1,1,1,1]," +
            "\"metallicFactor\":0,\"roughnessFactor\":0.6}," +
            "\"emissiveFactor\":[${rgb[0] * e},${rgb[1] * e},${rgb[2] * e}]," +
            "\"alphaMode\":\"BLEND\",\"doubleSided\":true}"
        val children = (0 until PHASES).joinToString(",") { "${it + 1}" }
        val json = "{\"asset\":{\"version\":\"2.0\"," +
            "\"generator\":\"wanshi-vfx-particles\"}," +
            "\"scene\":0,\"scenes\":[{\"nodes\":[0]}]," +
            "\"nodes\":[{\"name\":\"vfx-root\",\"children\":[$children]}," +
            nodes.joinToString(",") + "]," +
            "\"meshes\":[" + meshes.joinToString(",") + "]," +
            "\"materials\":[$material]," +
            "\"accessors\":[" + accessors.joinToString(",") + "]," +
            "\"bufferViews\":[" + views.joinToString(",") + "]," +
            "\"buffers\":[{\"byteLength\":${binBytes.size}}]}"
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - jsonBytes.size % 4) % 4
        val binPad = (4 - binBytes.size % 4) % 4
        val total = 12 + 8 + jsonBytes.size + jsonPad + 8 + binBytes.size + binPad
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(total)
        out.putInt(jsonBytes.size + jsonPad); out.putInt(0x4E4F534A)
        out.put(jsonBytes); repeat(jsonPad) { out.put(0x20) }
        out.putInt(binBytes.size + binPad); out.putInt(0x004E4942)
        out.put(binBytes); repeat(binPad) { out.put(0) }
        return out.array()
    }

    /** 资产内总三角 (12 相位全算, 显存口径); 可见三角见 visibleTriangleCap。 */
    fun assetTriangles(count: Int): Int = count * 8 * PHASES

    init {
        check(ELEMENTS.size == 32) { "灵根属性表应 32 种, 实际 ${ELEMENTS.size}" }
        check(abs(Kind.BLOOD.emissive) < Kind.ELEMENTAL.emissive)
    }
}
