package com.wanshi.game.render3d

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 序列帧特效进游戏 (2026-12-18 用户判定: 静态图看不出来, 要放进游戏里面).
 *
 * 四套凡人风原创特效语言 (青金灵光/符纹/飞剑流光/雷法电弧, 不复制动漫原片帧):
 * 引气入体 / 法宝飞剑 / 雷法 / 阵法. 每套 16 帧 4x4 图集 15fps.
 *
 * 进包方式与 PbrAtlas 同口径: 源码即资产. 图集在运行时由纯 Kotlin 程序化
 * 生成 RGBA PNG (确定性种子, 改参数重跑), 不带二进制资产入仓, 不手搓单帧.
 * GLB 单资产含 16 个帧节点 (共用一张图集纹理), 控制器逐帧只切帧节点
 * 可见层 + 根节点变换 (位置/朝向/环绕), 不逐帧 create/destroy native 资产
 * (F6/F7 泄漏史: native 资源只涨不落是闪退/场景消失根因之一).
 *
 * 混合如实: glTF alphaMode=BLEND + emissiveTexture 自发光近似加色辉光,
 * 不是真 Additive (真加色需自定义 filamat 材质, 本管线暂无); 暗处接近
 * 加色, 亮背景下辉光会被 alpha 压暗, 真机判定为准.
 *
 * 纯 Kotlin 无 Android 依赖, 可 kotlinc 直测 (帧号/UV/GLB 结构/图集非空).
 */
object VfxSequence {

    enum class Kind(val label: String, val loop: Boolean,
                    val widthM: Float, val heightM: Float,
                    val groundPlane: Boolean, val anchorYM: Float) {
        QI_ABSORB("引气入体", true, 3.0f, 3.0f, false, 1.05f),
        FLYING_SWORD("法宝飞剑", true, 2.2f, 2.2f, false, 1.35f),
        LIGHTNING("雷法", false, 3.4f, 7.0f, false, 0f),
        FORMATION("阵法", true, 4.6f, 4.6f, true, 0.03f)
    }

    const val FRAMES = 16
    const val COLS = 4
    const val ROWS = 4
    const val FPS = 15f
    const val FRAME_PX = 192
    const val ATLAS_PX = FRAME_PX * COLS // 768

    /** 并发特效上限 (玩家优先): 每槽 1 资产 1 可见帧 = 1 draw, 守 batches 预算. */
    const val MAX_CONCURRENT = 6

    /**
     * 动作 -> 特效映射 (人物动作同场景合演的唯一口径):
     * 打坐修炼 = 引气入体灵气涡旋, 攻击挥砍 = 飞剑环绕护体.
     * 阵法只留粒子 FORMATION (VfxParticles), 序列帧禁再喂: 本映射
     * 不再产出 FORMATION, 控制器对显式 FORMATION cue 亦硬过滤.
     * 雷法显式触发走控制器 Frame.vfxCues (技能系统喂入), 不在此臆造.
     */
    fun kindsForAction(action: Int, isPlayer: Boolean): List<Kind> = when (action) {
        GaitPose.ACTION_CULTIVATE -> listOf(Kind.QI_ABSORB)
        GaitPose.ACTION_ATTACK -> listOf(Kind.FLYING_SWORD)
        else -> emptyList()
    }

    /** elapsed 秒 -> 帧号; 循环套取模, 一次性套 (雷法) 播完返回 -1. */
    fun frameAt(kind: Kind, elapsedSec: Float): Int {
        if (elapsedSec < 0f) return if (kind.loop) 0 else -1
        val f = floor(elapsedSec * FPS).toInt()
        return if (kind.loop) f % FRAMES else if (f >= FRAMES) -1 else f
    }

    fun durationSec(kind: Kind): Float = FRAMES / FPS

    /** 帧在图集中的 UV 矩形 [u0,v0,u1,v1], v 自上而下 (glTF UV 原点左上). */
    fun uvRect(frame: Int): FloatArray {
        val f = frame.coerceIn(0, FRAMES - 1)
        val col = f % COLS; val row = f / COLS
        return floatArrayOf(
            col.toFloat() / COLS, row.toFloat() / ROWS,
            (col + 1).toFloat() / COLS, (row + 1).toFloat() / ROWS)
    }

    /** 公告板朝向: 竖直四边形法线 +Z 转向相机 (与 GaitPose.rootMat 同口径). */
    fun billboardYaw(x: Float, z: Float, camX: Float, camZ: Float): Float =
        atan2(camX - x, camZ - z)

    // ---------------------------------------------------------------- 图集生成

    private val atlasCache = HashMap<Kind, ByteArray>()

    /** 图集 PNG (缓存): 首次生成约百万像素解析式求值, 控制器后台预热, 不堵渲染帧. */
    fun atlasPng(kind: Kind): ByteArray = synchronized(atlasCache) {
        atlasCache.getOrPut(kind) { encodePngRgba(renderAtlas(kind), ATLAS_PX, ATLAS_PX) }
    }

    fun atlasReady(kind: Kind): Boolean = synchronized(atlasCache) { kind in atlasCache }

    /** 原始 RGBA 像素 (行优先, 自上而下), 供测试核非空/帧间差异. */
    fun renderAtlas(kind: Kind): ByteArray {
        val px = ByteArray(ATLAS_PX * ATLAS_PX * 4)
        for (frame in 0 until FRAMES) {
            val col = frame % COLS; val row = frame / COLS
            val p = frame.toFloat() / FRAMES
            for (fy in 0 until FRAME_PX) {
                val v = (fy + 0.5f) / FRAME_PX
                val y = (0.5f - v) * 2f
                var o = ((row * FRAME_PX + fy) * ATLAS_PX + col * FRAME_PX) * 4
                for (fx in 0 until FRAME_PX) {
                    val u = (fx + 0.5f) / FRAME_PX
                    val x = (u - 0.5f) * 2f
                    val rgba = shade(kind, x, y, p, frame)
                    px[o] = (rgba[0].coerceIn(0f, 1f) * 255f).toInt().toByte()
                    px[o + 1] = (rgba[1].coerceIn(0f, 1f) * 255f).toInt().toByte()
                    px[o + 2] = (rgba[2].coerceIn(0f, 1f) * 255f).toInt().toByte()
                    px[o + 3] = (rgba[3].coerceIn(0f, 1f) * 255f).toInt().toByte()
                    o += 4
                }
            }
        }
        return px
    }

    private fun hash01(a: Int, b: Int): Float {
        var h = a * 374761393 + b * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }

    /** 单像素着色: 返回 [r,g,b,a] 辉光预乘近似 (rgb 随 glow, a=clamp(glow)). */
    private fun shade(kind: Kind, x: Float, y: Float, p: Float, frame: Int): FloatArray =
        when (kind) {
            Kind.QI_ABSORB -> shadeQi(x, y, p)
            Kind.FLYING_SWORD -> shadeSword(x, y, p)
            Kind.LIGHTNING -> shadeLightning(x, y, p, frame)
            Kind.FORMATION -> shadeFormation(x, y, p)
        }

    private fun glowOut(glow: Float, r: Float, g: Float, b: Float): FloatArray {
        val a = glow.coerceIn(0f, 1f)
        val s = min(glow, 1.25f)
        return floatArrayOf(r * s, g * s, b * s, a)
    }

    /** 引气入体: 三臂青金灵气涡旋汇入丹田核心 + 脚下符纹环 + 上升灵光柱. */
    private fun shadeQi(x: Float, y: Float, p: Float): FloatArray {
        val r = sqrt(x * x + y * y)
        val ang = atan2(y, x)
        // 三臂旋臂: 相位随半径扭转成涡旋, 随 p 旋转整圈无缝循环
        val arm = max(sin(3f * ang - r * 6.5f + p * 6f * PI.toFloat()), 0f)
        val vortex = arm * arm * exp(-r * 1.9f) * 1.2f
        val core = exp(-r * r * 9f) * (0.85f + 0.3f * sin(p * 2f * PI.toFloat()))
        val ring = exp(-abs(r - 0.84f) * 26f) *
            (0.45f + 0.4f * max(sin(12f * ang + p * 2f * PI.toFloat()), 0f))
        val pillar = exp(-x * x * 22f) * exp(-max(y, 0f) * 1.1f) * 0.35f *
            (0.7f + 0.3f * sin(y * 9f - p * 4f * PI.toFloat()))
        // 极坐标格点灵光粒子: 随 p 向内汇聚 (半径相位平移)
        val cellA = floor((ang + PI.toFloat()) / (2f * PI.toFloat()) * 36f).toInt()
        val cellR = floor(r * 7f + p * 3f).toInt()
        val spark = if (hash01(cellA, cellR) > 0.86f && r in 0.15f..0.95f)
            exp(-abs(r * 7f + p * 3f - floor(r * 7f + p * 3f) - 0.5f) * 6f) * 0.8f else 0f
        val glow = vortex + core + ring + pillar + spark
        // 青 (外) -> 金 (核心) 渐变
        val t = exp(-r * 2.6f)
        return glowOut(glow,
            0.35f + 0.65f * t, 0.90f - 0.10f * t, 0.86f - 0.51f * t)
    }

    /** 法宝飞剑: 实体剑身 (刃/格/柄/红穗) + 流光拖尾 + 速度线, 剑身随 p 前冲脉动. */
    private fun shadeSword(x: Float, y: Float, p: Float): FloatArray {
        // 剑轴斜置 24 度, 剑尖朝右上; 局部坐标 s 沿轴 (-1 柄端 .. 1 尖), d 垂距
        val ca = cos(0.42f); val sa = sin(0.42f)
        val surge = sin(p * 2f * PI.toFloat()) * 0.10f
        val s = x * ca + y * sa - surge
        val d = -x * sa + y * ca
        // 剑刃: s in [-0.05, 0.92] 渐窄至尖
        val bladeHalf = 0.095f * (1f - max(s - 0.35f, 0f) / 0.62f).coerceIn(0.08f, 1f)
        val blade = if (s in -0.05f..0.98f) exp(-abs(d) / max(bladeHalf, 0.006f) * 1.35f) else 0f
        val ridge = if (s in -0.05f..0.98f) exp(-abs(d) * 55f) * 0.9f else 0f
        // 剑格横挡 + 缠柄 + 剑首
        val guard = exp(-abs(s + 0.10f) * 26f) * exp(-abs(d) * 4.5f)
        val grip = if (s in -0.46f..-0.14f) exp(-abs(d) * 17f) *
            (0.75f + 0.25f * sin(s * 90f)) else 0f
        val pommel = exp(-((s + 0.48f) * (s + 0.48f) + d * d) * 220f)
        // 红穗: 柄端下垂两缕
        val tassel = exp(-abs(d + 0.10f + (s + 0.48f) * 0.55f) * 30f) *
            if (s in -0.85f..-0.48f) 0.8f else 0f
        // 流光拖尾: 剑后方渐淡光带 + 分层速度线
        val trailLen = 0.75f + 0.25f * sin(p * 2f * PI.toFloat() + 1.2f)
        val trail = if (s < -0.05f) exp(-abs(d) * 6f) *
            exp(-(-s) / trailLen * 2.4f) * 0.85f else 0f
        val lines = exp(-abs(abs(d) - 0.16f) * 40f) *
            if (s in -0.95f..0.1f) 0.35f * (0.6f + 0.4f * sin(s * 22f - p * 8f * PI.toFloat())) else 0f
        val glow = blade * 1.1f + ridge + guard * 0.9f + grip * 0.7f +
            pommel + trail + lines + tassel * 0.7f
        // 刃口青白 / 拖尾青金 / 红穗单独染红
        val red = tassel * 0.7f
        val base = glowOut(glow, 0.55f, 0.92f, 0.95f)
        base[0] = min(base[0] + red * 0.95f, 1f)
        base[1] = max(base[1] - red * 0.55f, 0f)
        base[2] = max(base[2] - red * 0.55f, 0f)
        return base
    }

    /** 雷法: 蓄雷 -> 天雷劈落 (主弧+分支) -> 地面冲击环, 一次性包络不循环. */
    private fun shadeLightning(x: Float, y: Float, p: Float, frame: Int): FloatArray {
        // 包络: 0-0.22 蓄势渐亮, 0.22-0.72 劈落闪烁, 之后衰减
        val env = when {
            p < 0.22f -> 0.25f + p / 0.22f * 0.75f
            p < 0.72f -> 0.85f + 0.35f * hash01(frame, 7)
            else -> max(1f - (p - 0.72f) / 0.28f, 0f)
        }
        // 主弧中心线: 分段折线抖动 (每帧不同 = 电弧跳动), 自上 (y=1) 劈至地面 (y=-1)
        // 节点间平滑插值中心线: 分段常数会把电弧切成错位方块 (首版实测)
        val fy = ((1f - y) / 2f * 6f).coerceIn(0f, 5.999f)
        val seg = floor(fy).toInt(); val segT = fy - seg
        fun nodeCx(i: Int) = (hash01(frame * 31 + i, 3) - 0.5f) * 0.36f *
            (0.30f + 0.70f * i / 6f)
        val cx = nodeCx(seg) + (nodeCx(seg + 1) - nodeCx(seg)) *
            (segT * segT * (3f - 2f * segT))
        val bolt = exp(-abs(x - cx) * 30f) * 1.25f + exp(-abs(x - cx) * 8f) * 0.55f
        // 三条分支电弧: 自主弧中段斜出
        var branch = 0f
        for (b in 0..2) {
            val y0 = 0.55f - b * 0.42f
            val dir = if (b % 2 == 0) 1f else -1f
            val bx = cx + dir * max(y0 - y, 0f) * (0.85f + b * 0.22f)
            if (y < y0 && y > y0 - 0.55f)
                branch += exp(-abs(x - bx) * 34f) * 0.75f *
                    (1f - (y0 - y) / 0.55f)
        }
        // 雷云辉光 (顶部) + 落点冲击环 (底部随 p 扩散)
        val cloud = exp(-((y - 0.92f) * (y - 0.92f)) * 14f) * exp(-x * x * 2.2f) * 0.8f
        val impactR = 0.15f + p * 0.75f
        val impact = if (y < -0.72f) exp(-abs(abs(x) - impactR) * 16f) *
            exp(-abs(y + 0.92f) * 9f) * p else 0f
        val glow = (bolt + branch + cloud + impact) * env
        // 紫白电光, 核心近白
        val t = min(bolt * env, 1f)
        return glowOut(glow, 0.62f + 0.38f * t, 0.68f + 0.32f * t, 1f)
    }

    /** 阵法: 八卦爻 + 四层符纹环反转 + 阵眼光柱, 地面平面俯视展开. */
    private fun shadeFormation(x: Float, y: Float, p: Float): FloatArray {
        val r = sqrt(x * x + y * y)
        if (r > 1f) return floatArrayOf(0f, 0f, 0f, 0f)
        // 8 重对称旋转一格无缝循环; 内外环反向
        val ang = atan2(y, x) + p * 2f * PI.toFloat() / 8f
        val angRev = atan2(y, x) - p * 2f * PI.toFloat() / 8f
        fun ring(rr: Float, w: Float) = exp(-abs(r - rr) * w)
        val rings = ring(0.96f, 42f) + ring(0.78f, 42f) * 0.85f +
            ring(0.52f, 42f) * 0.85f + ring(0.30f, 42f) * 0.7f
        // 符纹刻度: 环带内角向断续
        val ticks = exp(-abs(r - 0.87f) * 15f) *
            max(sin(24f * angRev), 0f).let { it * it } +
            exp(-abs(r - 0.65f) * 15f) * max(sin(16f * ang), 0f).let { it * it }
        // 八卦爻: 8 扇区 x 3 爻线, 断爻按扇区位模式缺口
        val sector = floor((ang + PI.toFloat()) / (2f * PI.toFloat()) * 8f).toInt()
            .coerceIn(0, 7)
        var trigram = 0f
        for (line in 0..2) {
            val rr = 0.36f + line * 0.055f
            val broken = ((sector shr line) and 1) == 0
            val frac = ((ang + PI.toFloat()) / (2f * PI.toFloat()) * 8f) % 1f
            val gap = if (broken && frac in 0.42f..0.58f) 0f else 1f
            trigram += ring(rr, 60f) * gap * 0.9f
        }
        val core = exp(-r * r * 26f) * (0.9f + 0.35f * sin(p * 2f * PI.toFloat()))
        val spokes = exp(-abs(sin(4f * ang)) * 14f) *
            if (r in 0.52f..0.96f) 0.35f else 0f
        val glow = rings + ticks + trigram + core + spokes
        // 金环青纹: 环/爻偏金, 刻度偏青
        val goldT = min(rings + trigram, 1f)
        return glowOut(glow,
            0.40f + 0.60f * goldT, 0.88f - 0.06f * goldT, 0.82f - 0.47f * goldT)
    }

    // ---------------------------------------------------------------- PNG 编码

    /** RGBA PNG (color type 6), 与 PbrAtlas.encodePng 同口径自研编码. */
    fun encodePngRgba(rgba: ByteArray, w: Int, h: Int): ByteArray {
        require(rgba.size == w * h * 4) { "rgba size ${rgba.size} != $w*$h*4" }
        val raw = ByteArrayOutputStream()
        for (row in 0 until h) {
            raw.write(0) // filter none
            raw.write(rgba, row * w * 4, w * 4)
        }
        val def = Deflater(3)
        def.setInput(raw.toByteArray()); def.finish()
        val comp = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!def.finished()) {
            val n = def.deflate(buf); if (n > 0) comp.write(buf, 0, n)
        }
        def.end()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
        fun chunk(type: String, data: ByteArray) {
            val len = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
                .putInt(data.size).array()
            out.write(len)
            val typeBytes = type.toByteArray(Charsets.US_ASCII)
            out.write(typeBytes); out.write(data)
            val crc = CRC32(); crc.update(typeBytes); crc.update(data)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN)
                .putInt(crc.value.toInt()).array())
        }
        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN)
        ihdr.putInt(w); ihdr.putInt(h)
        ihdr.put(8); ihdr.put(6); ihdr.put(0); ihdr.put(0); ihdr.put(0)
        chunk("IHDR", ihdr.array())
        chunk("IDAT", comp.toByteArray())
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- GLB 构建

    /**
     * 单资产 GLB: 根节点 + 16 帧节点 (各一四边形, UV 指向图集对应格),
     * 共用一张图集纹理与一个自发光 BLEND 材质 = 每帧 1 draw.
     * 竖直套 (引气/飞剑/雷法) 四边形在 XY 平面法线 +Z, 控制器公告板转向;
     * 阵法四边形在 XZ 地面平面法线 +Y. 原点在锚点 (引气/飞剑居中, 雷法在地面).
     */
    fun buildGlb(kind: Kind): ByteArray {
        val png = atlasPng(kind)
        val hw = kind.widthM / 2f
        val pos = ArrayList<Float>(); val nor = ArrayList<Float>()
        val uv = ArrayList<Float>(); val idx = ArrayList<Int>()
        for (frame in 0 until FRAMES) {
            val base = frame * 4
            val (u0, v0, u1, v1) = uvRect(frame).let {
                listOf(it[0], it[1], it[2], it[3])
            }
            // 内缩半像素防图集格间渗色
            val inset = 0.5f / ATLAS_PX
            val corners: Array<FloatArray>
            val uvs: Array<FloatArray>
            if (kind.groundPlane) {
                val hd = kind.heightM / 2f
                corners = arrayOf(
                    floatArrayOf(-hw, 0f, -hd), floatArrayOf(hw, 0f, -hd),
                    floatArrayOf(hw, 0f, hd), floatArrayOf(-hw, 0f, hd))
                uvs = arrayOf(
                    floatArrayOf(u0 + inset, v0 + inset), floatArrayOf(u1 - inset, v0 + inset),
                    floatArrayOf(u1 - inset, v1 - inset), floatArrayOf(u0 + inset, v1 - inset))
                repeat(4) { nor.add(0f); nor.add(1f); nor.add(0f) }
            } else {
                val yBot = if (kind == Kind.LIGHTNING) 0f else -kind.heightM / 2f
                val yTop = yBot + kind.heightM
                corners = arrayOf(
                    floatArrayOf(-hw, yBot, 0f), floatArrayOf(hw, yBot, 0f),
                    floatArrayOf(hw, yTop, 0f), floatArrayOf(-hw, yTop, 0f))
                // 底边对应图集格底 (v1), 顶边对应格顶 (v0): 画面不上下颠倒
                uvs = arrayOf(
                    floatArrayOf(u0 + inset, v1 - inset), floatArrayOf(u1 - inset, v1 - inset),
                    floatArrayOf(u1 - inset, v0 + inset), floatArrayOf(u0 + inset, v0 + inset))
                repeat(4) { nor.add(0f); nor.add(0f); nor.add(1f) }
            }
            for (c in corners) { pos.add(c[0]); pos.add(c[1]); pos.add(c[2]) }
            for (t in uvs) { uv.add(t[0]); uv.add(t[1]) }
            idx.add(base); idx.add(base + 1); idx.add(base + 2)
            idx.add(base); idx.add(base + 2); idx.add(base + 3)
        }
        val bin = ByteArrayOutputStream()
        fun putFloats(list: List<Float>) {
            val bb = ByteBuffer.allocate(list.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            list.forEach { bb.putFloat(it) }; bin.write(bb.array())
        }
        fun pad4() { while (bin.size() % 4 != 0) bin.write(0) }
        val posOff = 0; putFloats(pos)
        val norOff = bin.size(); putFloats(nor)
        val uvOff = bin.size(); putFloats(uv)
        val idxOff = bin.size()
        val ib = ByteBuffer.allocate(idx.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        idx.forEach { ib.putInt(it) }; bin.write(ib.array())
        pad4(); val imgOff = bin.size(); bin.write(png)
        val binBytes = bin.toByteArray()
        val vCount = pos.size / 3
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until vCount) {
            minX = min(minX, pos[i * 3]); maxX = max(maxX, pos[i * 3])
            minY = min(minY, pos[i * 3 + 1]); maxY = max(maxY, pos[i * 3 + 1])
            minZ = min(minZ, pos[i * 3 + 2]); maxZ = max(maxZ, pos[i * 3 + 2])
        }
        // 每帧一 mesh 一 primitive (索引段切分), 节点 1..16 挂根节点 0
        val meshes = (0 until FRAMES).joinToString(",") { f ->
            "{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1," +
                "\"TEXCOORD_0\":2},\"indices\":${3 + f},\"material\":0}]}"
        }
        val nodes = "{\"name\":\"vfx-${kind.name.lowercase()}\",\"children\":[" +
            (1..FRAMES).joinToString(",") + "]}" +
            (0 until FRAMES).joinToString("") { f ->
                ",{\"mesh\":$f,\"name\":\"frame-$f\"}"
            }
        val idxAccessors = (0 until FRAMES).joinToString(",") { f ->
            ",{\"bufferView\":3,\"byteOffset\":${f * 24},\"componentType\":5125," +
                "\"count\":6,\"type\":\"SCALAR\"}"
        }
        val json = "{\"asset\":{\"version\":\"2.0\",\"generator\":\"wanshi-vfx-sequence\"}," +
            "\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[$nodes]," +
            "\"meshes\":[$meshes]," +
            "\"materials\":[{\"name\":\"vfx-glow\",\"pbrMetallicRoughness\":{" +
            "\"baseColorFactor\":[0,0,0,1],\"baseColorTexture\":{\"index\":0}," +
            "\"metallicFactor\":0,\"roughnessFactor\":1}," +
            "\"emissiveFactor\":[1.5,1.5,1.5],\"emissiveTexture\":{\"index\":0}," +
            "\"alphaMode\":\"BLEND\",\"doubleSided\":true}]," +
            "\"accessors\":[" +
            "{\"bufferView\":0,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC3\"," +
            "\"min\":[$minX,$minY,$minZ],\"max\":[$maxX,$maxY,$maxZ]}," +
            "{\"bufferView\":1,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC3\"}," +
            "{\"bufferView\":2,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC2\"}" +
            idxAccessors + "]," +
            "\"bufferViews\":[" +
            "{\"buffer\":0,\"byteOffset\":$posOff,\"byteLength\":${pos.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$norOff,\"byteLength\":${nor.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$uvOff,\"byteLength\":${uv.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$idxOff,\"byteLength\":${idx.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$imgOff,\"byteLength\":${png.size}}]," +
            "\"buffers\":[{\"byteLength\":${binBytes.size}}]," +
            "\"samplers\":[{\"magFilter\":9729,\"minFilter\":9729," +
            "\"wrapS\":33071,\"wrapT\":33071}]," +
            "\"images\":[{\"bufferView\":4,\"mimeType\":\"image/png\"," +
            "\"name\":\"vfx-${kind.name.lowercase()}-atlas\"}]," +
            "\"textures\":[{\"sampler\":0,\"source\":0}]}"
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
}
