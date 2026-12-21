package com.wanshi.game.render3d

import com.wanshi.game.SettlementBlueprint
import com.wanshi.game.SettlementPlanV1
import com.wanshi.game.world.TerrainMeshGen
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * P0 真3D主画面: 运行时程序化生成村落 GLB (建筑/道路/河流/田地/集市/树/远山),
 * 交 Filament GPU 渲染, 替换手绘 Canvas 主画面。
 * 二进制资产不入仓也能云端打包: 源码即资产, 固定种子可复现。
 * 形制照美术圣经: 白灰泥/青砖/黛瓦/茅草/原木/台基石色板, 层高门高真实比例,
 * 贫富分层 (富户青砖瓦房大院 / 殷实灰泥瓦房 / 贫户茅草夯土 / 赤贫棚屋),
 * 坐北朝南临街, 祠堂北中轴, 河在村南, 田近河, 集市临主街。
 * 纯 Kotlin 无 Android 依赖, 可 kotlinc 直测。
 */
object VillageMesh {

    // ---- 世界坐标映射: 玩家/NPC 的归一化坐标 <-> 村落米制坐标 ----
    // 大地图口径 (2026-12-17 用户判定: 街道不可能挤一堆): 村落跨度约150x126m,
    // 户距约20m (旧版富户房宽10.8m户距仅10m几乎贴墙), 主街11m宽, 院落有空地。
    const val WORLD_W = 150f
    const val WORLD_D = 126f
    const val MAIN_STREET_WIDTH_M = 11f
    const val AVENUE_WIDTH_M = 9f
    const val LOT_SPACING_M = 20f
    fun worldX(nx: Float) = (nx - 0.5f) * WORLD_W
    fun worldZ(ny: Float) = (ny - 0.77f) * WORLD_D
    fun normX(wx: Float) = wx / WORLD_W + 0.5f
    fun normY(wz: Float) = wz / WORLD_D + 0.77f

    /** 独立建筑部件: 遮挡时整栋换半透明版, 相机防穿墙用其 AABB。 */
    data class BuildingPart(
        val id: Int, val cx: Float, val cz: Float,
        val halfW: Float, val halfD: Float, val heightM: Float,
        val opaque: ByteArray, val faded: ByteArray, val triangles: Int
    )
    data class VillageParts(val base: ByteArray, val buildings: List<BuildingPart>, val layout: Layout,
                            /** D5 风吹植被层（草/花/芦苇分相位桶 ≤4 份 GLB），控制器逐帧摆动。 */
                            val vegetationLayers: List<ByteArray> = emptyList(),
                            /** 民居灯火登记 (line-light): 与 house() 同坐标同形制,
                             *  控制器接 NightGlow 发光层+点光池, 夜里房子不再黑剪影。 */
                            val glowSources: List<NightGlow.GlowSource> = emptyList(),
                            /** building-0033: 每栋民居规格 (与 house() 同源),
                             *  供 Interior 碰撞/室内判定接线; 此前 spec 只在
                             *  house() 内部用完即弃, 碰撞无从调用。 */
                            val houseSpecs: List<Interior.HouseSpec> = emptyList(),
                            /** building-fix-1422: 实心实体碰撞盒 (店面/摊台/
                             *  井台/牌坊柱/城门石墩), 与 houseSpecs 同源登记。 */
                            val solidBoxes: List<Interior.SolidBox> = emptyList())

    /** building-0033: 最近一次 buildVillageParts 的民居规格缓存。
     *  MainActivity 位移结算只有归一化坐标, 拿不到 VillageParts;
     *  场景构建后由此读同一份 spec 做墙体碰撞 (单村单场景口径,
     *  换村重建即覆盖; 未构建时为空=不阻挡, 不锁死出生点)。 */
    @Volatile var lastHouseSpecs: List<Interior.HouseSpec> = emptyList()
        private set

    /** building-fix-1422: 最近一次构建的实心碰撞盒缓存, 与
     *  lastHouseSpecs 同生命周期 (换村重建覆盖, 未构建为空不阻挡)。 */
    @Volatile var lastSolidBoxes: List<Interior.SolidBox> = emptyList()
        private set

    /** 贫富档 -> (面宽m, 进深m, 层高m) 单一真值: house() 几何、
     *  BuildingPart 遮挡 AABB、Interior 碰撞 spec 共用, 禁各写一份。
     *  层高钳 2.6-3.4m (赤贫原 2.2m 破下限, coerce 后 2.6m)。 */
    fun houseDims(wealth: Int): Triple<Float, Float, Float> =
        HouseDims.of(wealth) // 单一真值 HouseDims (NightGlow.kt 顶层), 禁抄表

    /** 出檐深按档 (贫0.45/中0.6/富0.9m): 此前全档写死屋面
     *  w+1.1/d+1.3 = 出檐0.55/0.65m, 贫富檐口无分层。 */
    fun eaveM(wealth: Int): Float = when (wealth) {
        3 -> 0.9f; 2 -> 0.6f; 1 -> 0.5f; else -> 0.45f
    }

    /** 屋面坡度照单 (策划 24-38°): 贫富分档与 MainScenePlan.building
     *  slope 同口径 (富32/殷实30/贫28/赤贫26), 祠堂34 为村内最高,
     *  私塾医馆30/铁匠28。旧版 rise=d*0.42 全档约34° 无分层。 */
    fun tierSlopeDeg(wealth: Int, kind: String = "住宅"): Float = when (kind) {
        "ancestral_hall" -> 34f
        "school", "clinic" -> 30f
        "smithy" -> 28f
        else -> when (wealth) { 3 -> 32f; 2 -> 30f; 1 -> 28f; else -> 26f }
    }

    /** 公共建筑形制: (足迹宽比, 足迹深比, 层高m, wealth档, 门宽m)。
     *  图纸 Facility w/d 是地块 (含院落), 建筑本体按比收分留院/廊;
     *  层高钳 2.6-3.4、门宽双扇 1.8-2.2 (民居 1.06)。旧版私塾/
     *  医馆/铁匠一律 wealth2 民居 9.0x5.8m, 与图纸 14x10/12x9 无关。 */
    fun publicDims(kind: String): FloatArray = when (kind) {
        "ancestral_hall" -> floatArrayOf(0.72f, 0.64f, 3.4f, 3f, 2.2f)
        "school", "clinic" -> floatArrayOf(0.86f, 0.80f, 3.2f, 2f, 1.8f)
        "smithy" -> floatArrayOf(0.86f, 0.80f, 3.0f, 2f, 1.8f)
        else -> floatArrayOf(0.86f, 0.80f, 3.0f, 2f, 1.8f)
    }

    data class Layout(
        val houses: Int, val stalls: Int, val trees: Int,
        val triangles: Int, val bytes: Int,
        val spanXM: Float = WORLD_W, val spanZM: Float = WORLD_D,
        val mainStreetWidthM: Float = MAIN_STREET_WIDTH_M,
        val lotSpacingM: Float = LOT_SPACING_M,
        /** 一条街密度: 参数化店面数 + 街面小物件(货架/招牌/绿植/桌椅/货箱)计数。 */
        val shopfronts: Int = 0, val densityProps: Int = 0,
        /** D5 植被分层计数（草簇/花丛/芦苇/灌木；树见 trees）。 */
        val vegGrass: Int = 0, val vegFlowers: Int = 0,
        val vegReeds: Int = 0, val vegShrubs: Int = 0
    )

    // 色板单一真值 WanshiPalette（sRGB 登记，输出 linear 顶点色）
    private fun c(hex: Int): FloatArray = WanshiPalette.linear(hex)
    private val PLASTER = c(WanshiPalette.PLASTER); private val RAMMED = c(WanshiPalette.RAMMED)
    private val PLASTER_WARM = c(WanshiPalette.PLASTER_WARM)
    private val RAMMED_DARK = c(WanshiPalette.RAMMED_DARK)
    private val BRICK = c(WanshiPalette.BRICK); private val BRICK_DARK = c(WanshiPalette.BRICK_DARK)
    private val TILE = c(WanshiPalette.TILE); private val TILE_LIGHT = c(WanshiPalette.TILE_LIGHT)
    private val THATCH = c(WanshiPalette.THATCH); private val THATCH_OLD = c(WanshiPalette.THATCH_OLD)
    private val WOOD = c(WanshiPalette.WOOD)
    private val DARKWOOD = c(WanshiPalette.DARKWOOD); private val VERMILION = c(WanshiPalette.CINNABAR)
    private val STONE = c(WanshiPalette.STONE); private val ROAD = c(WanshiPalette.ROAD)
    private val GRASS = c(WanshiPalette.GRASS_SUMMER); private val LEAF = c(WanshiPalette.LEAF)
    private val TRUNK = c(WanshiPalette.TRUNK); private val RIVER = c(WanshiPalette.RIVER)
    private val SNOW = c(WanshiPalette.SNOW)
    private val FIELD_A = c(WanshiPalette.FIELD_A)
    private val FIELD_B = c(WanshiPalette.FIELD_B); private val DARK = c(WanshiPalette.INK)
    private val SKIN = c(WanshiPalette.SKIN); private val GOLD = c(WanshiPalette.GOLD)

    private fun mix(a: FloatArray, b: FloatArray, t: Float) =
        floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
    private fun shade(a: FloatArray, f: Float) =
        floatArrayOf((a[0] * f).coerceAtMost(1f), (a[1] * f).coerceAtMost(1f), (a[2] * f).coerceAtMost(1f))

    /** 网格累加器: 位置/法线/顶点色/UV/索引, 单材质单 primitive = 1 draw。
     *  UV 指向 PbrAtlas 图集格（按顶点色归类材料），纹理提供肌理/法线/粗糙度，
     *  顶点色提供色相——白模纯色由此变 PBR 材质面。 */
    class Mesh {
        val pos = ArrayList<Float>(); val nor = ArrayList<Float>()
        val col = ArrayList<Float>(); val idx = ArrayList<Int>()
        val uv = ArrayList<Float>(); val tile = ArrayList<Int>()
        /** >=0 时整网格强制材料格（人物衣料等，避免袍色误归类成瓦/水）。 */
        var forceTile: Int = -1
        /** 大面细分开关（天空穹顶等巨型几何关，避免三角爆炸）。 */
        var subdivide: Boolean = true
        val triangles get() = idx.size / 3

        private fun proj(x: Float, y: Float, z: Float, n: FloatArray): Pair<Float, Float> {
            val ax = kotlin.math.abs(n[0]); val ay = kotlin.math.abs(n[1]); val az = kotlin.math.abs(n[2])
            return when {
                ay >= ax && ay >= az -> x to z
                ax >= az -> z to y
                else -> x to y
            }
        }
        private fun v(x: Float, y: Float, z: Float, n: FloatArray, color: FloatArray): Int {
            pos.add(x); pos.add(y); pos.add(z)
            nor.add(n[0]); nor.add(n[1]); nor.add(n[2])
            col.add(color[0]); col.add(color[1]); col.add(color[2]); col.add(1f)
            val t = if (forceTile >= 0) forceTile else PbrAtlas.tileForColor(color)
            tile.add(t)
            val (pu, pv) = proj(x, y, z, n)
            val rep = PbrAtlas.repeatM(t)
            val (au, av) = PbrAtlas.atlasUv(t,
                pu / rep - kotlin.math.floor(pu / rep), pv / rep - kotlin.math.floor(pv / rep))
            uv.add(au); uv.add(av)
            return pos.size / 3 - 1
        }
        private fun quad(a: Int, b: Int, cc: Int, d: Int) {
            // 格内 UV 按四边形自身尺寸重算（图集不能跨格平铺，靠细分守纹理尺度；
            // 超格部分钳制不渗入相邻材料格）
            val ids = intArrayOf(a, b, cc, d)
            val t = tile[a]; val rep = PbrAtlas.repeatM(t)
            val n = floatArrayOf(nor[a * 3], nor[a * 3 + 1], nor[a * 3 + 2])
            val pts = ids.map { proj(pos[it * 3], pos[it * 3 + 1], pos[it * 3 + 2], n) }
            // 世界相位：以世界坐标/rep 的整数格为原点，砖缝/瓦垄跨细分格、
            // 跨墙面对齐；旧版每 quad 从 0 重起，相邻格图案跳变出接缝。
            // quad 跨格界时尾部钳制（图集不能 wrap），靠下方细分封顶把
            // 格边长压到约 rep，钳制带 <1 格。
            val baseU = kotlin.math.floor(pts.minOf { it.first } / rep)
            val baseV = kotlin.math.floor(pts.minOf { it.second } / rep)
            for (i in ids.indices) {
                val (au, av) = PbrAtlas.atlasUv(t,
                    (pts[i].first / rep - baseU).coerceIn(0f, 1f),
                    (pts[i].second / rep - baseV).coerceIn(0f, 1f))
                uv[ids[i] * 2] = au; uv[ids[i] * 2 + 1] = av
            }
            idx.add(a); idx.add(b); idx.add(cc); idx.add(a); idx.add(cc); idx.add(d)
        }
        private fun rotY(x: Float, z: Float, yaw: Float): Pair<Float, Float> {
            val co = cos(yaw); val si = sin(yaw)
            return (x * co + z * si) to (-x * si + z * co)
        }

        /** 轴对齐/绕Y旋转盒体, 中心+尺寸。 */
        fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float,
                color: FloatArray, yaw: Float = 0f) {
            val hx = sx / 2; val hy = sy / 2; val hz = sz / 2
            // 6 面: 法线, 4 角 (局部)
            val faces = arrayOf(
                Triple(floatArrayOf(0f, 1f, 0f), arrayOf(-hx to -hz, -hx to hz, hx to hz, hx to -hz), hy),
                Triple(floatArrayOf(0f, -1f, 0f), arrayOf(-hx to hz, -hx to -hz, hx to -hz, hx to hz), -hy),
                Triple(floatArrayOf(0f, 0f, 1f), arrayOf(-hx to -hy, hx to -hy, hx to hy, -hx to hy), hz),
                Triple(floatArrayOf(0f, 0f, -1f), arrayOf(hx to -hy, -hx to -hy, -hx to hy, hx to hy), -hz),
                Triple(floatArrayOf(1f, 0f, 0f), arrayOf(hz to -hy, -hz to -hy, -hz to hy, hz to hy), hx),
                Triple(floatArrayOf(-1f, 0f, 0f), arrayOf(-hz to -hy, hz to -hy, hz to hy, -hz to hy), -hx)
            )
            val tileId = if (forceTile >= 0) forceTile else PbrAtlas.tileForColor(color)
            // 不可见面剔除（LOD 原则，docs/LOD_GEOMETRY_POLICY.md）：接地盒体
            // 底面埋在地面下永不可见，不发射（大面细分时底面也不再跟随细分）；
            // 悬空盒（桥面/桌板/檐口）底面可见，保留。优化砍看不见的，不削轮廓。
            val grounded = cy - hy <= 0.06f
            for ((n, corners, off) in faces) {
                if (grounded && n[1] == -1f) continue
                val (nx, nz) = rotY(n[0], n[2], yaw)
                val normal = floatArrayOf(nx, n[1], nz)
                fun vert(a: Float, b: Float): Int {
                    val lx: Float; val ly: Float; val lz: Float
                    when {
                        n[1] != 0f -> { lx = a; ly = off; lz = b }
                        n[2] != 0f -> { lx = a; ly = b; lz = off }
                        else -> { lx = off; ly = b; lz = a }
                    }
                    val (rx, rz) = rotY(lx, lz, yaw)
                    return v(cx + rx, cy + ly, cz + rz, normal, color)
                }
                // 大面按纹理重复尺寸细分（墙面砖纹/灰泥尺度真实），小物件不细分守三角预算
                val du = kotlin.math.abs(corners[1].first - corners[0].first) +
                    kotlin.math.abs(corners[3].first - corners[0].first)
                val dv = kotlin.math.abs(corners[1].second - corners[0].second) +
                    kotlin.math.abs(corners[3].second - corners[0].second)
                val nu = if (subdivide && du > 2.2f && du * dv > 4f) PbrAtlas.segments(du, tileId, 8) else 1
                val nv = if (subdivide && dv > 2.2f && du * dv > 4f) PbrAtlas.segments(dv, tileId, 6) else 1
                fun bilin(su: Float, sv: Float): Pair<Float, Float> {
                    val top = (corners[0].first + (corners[1].first - corners[0].first) * su) to
                        (corners[0].second + (corners[1].second - corners[0].second) * su)
                    val bot = (corners[3].first + (corners[2].first - corners[3].first) * su) to
                        (corners[3].second + (corners[2].second - corners[3].second) * su)
                    return (top.first + (bot.first - top.first) * sv) to
                        (top.second + (bot.second - top.second) * sv)
                }
                for (j in 0 until nv) for (i in 0 until nu) {
                    val s0 = i.toFloat() / nu; val s1 = (i + 1).toFloat() / nu
                    val t0 = j.toFloat() / nv; val t1 = (j + 1).toFloat() / nv
                    val p00 = bilin(s0, t0); val p10 = bilin(s1, t0)
                    val p11 = bilin(s1, t1); val p01 = bilin(s0, t1)
                    quad(vert(p00.first, p00.second), vert(p10.first, p10.second),
                        vert(p11.first, p11.second), vert(p01.first, p01.second))
                }
            }
        }

        /** 双坡屋顶棱柱: 屋脊沿局部 X, 檐口在 cy, 脊高 rise, 出檐 overhang。 */
        fun roof(cx: Float, cy: Float, cz: Float, width: Float, depth: Float, rise: Float,
                 color: FloatArray, yaw: Float = 0f, gable: FloatArray = color) {
            val hw = width / 2; val hd = depth / 2
            fun p(lx: Float, ly: Float, lz: Float, n: FloatArray, colr: FloatArray): Int {
                val (rx, rz) = rotY(lx, lz, yaw)
                val (nx, nz) = rotY(n[0], n[2], yaw)
                return v(cx + rx, cy + ly, cz + rz, floatArrayOf(nx, n[1], nz), colr)
            }
            val slopeLen = sqrt(hd * hd + rise * rise)
            val nS = floatArrayOf(0f, hd / slopeLen, rise / slopeLen)   // 南坡
            val nN = floatArrayOf(0f, hd / slopeLen, -rise / slopeLen)  // 北坡
            // 南坡 / 北坡（沿屋宽细分，瓦纹尺度真实不拉伸）
            val roofTile = if (forceTile >= 0) forceTile else PbrAtlas.tileForColor(color)
            val roofSeg = PbrAtlas.segments(width, roofTile, 10)
            // 坡向同细分：旧版整坡一格，坡长约 3.5m 对瓦 rep 1.8m 钳制拉伸近 2 倍
            val slopeSeg = PbrAtlas.segments(slopeLen, roofTile, 3)
            for (i in 0 until roofSeg) {
                val x0 = -hw + width * i / roofSeg; val x1 = -hw + width * (i + 1) / roofSeg
                for (j in 0 until slopeSeg) {
                    val f0 = j.toFloat() / slopeSeg; val f1 = (j + 1).toFloat() / slopeSeg
                    // f=0 檐口 -> 1 屋脊，南坡 z=hd*(1-f), y=rise*f（北坡 z 取负）
                    quad(p(x0, rise * f0, hd * (1f - f0), nS, shade(color, 1f + 0.06f * f0)),
                         p(x1, rise * f0, hd * (1f - f0), nS, shade(color, 1f + 0.06f * f0)),
                         p(x1, rise * f1, hd * (1f - f1), nS, shade(color, 1f + 0.06f * f1)),
                         p(x0, rise * f1, hd * (1f - f1), nS, shade(color, 1f + 0.06f * f1)))
                    quad(p(x1, rise * f0, -hd * (1f - f0), nN, shade(color, 0.92f + 0.06f * f0)),
                         p(x0, rise * f0, -hd * (1f - f0), nN, shade(color, 0.92f + 0.06f * f0)),
                         p(x0, rise * f1, -hd * (1f - f1), nN, shade(color, 0.92f + 0.06f * f1)),
                         p(x1, rise * f1, -hd * (1f - f1), nN, shade(color, 0.92f + 0.06f * f1)))
                }
            }
            // 瓦垄: 沿坡面纵向凸垄条 (参考图黛瓦一道道瓦垄), 明暗交替读出瓦面肌理
            if (width > 2.2f) {
                var rx0 = -hw + 0.18f; var ribI = 0
                while (rx0 < hw - 0.2f) {
                    val rx1 = minOf(rx0 + 0.14f, hw - 0.1f)
                    val rib = shade(color, if (ribI % 2 == 0) 0.90f else 1.05f)
                    quad(p(rx0, 0.035f, hd * 0.995f, nS, rib), p(rx1, 0.035f, hd * 0.995f, nS, rib),
                         p(rx1, rise + 0.035f, 0.04f, nS, shade(rib, 1.05f)), p(rx0, rise + 0.035f, 0.04f, nS, shade(rib, 1.05f)))
                    quad(p(rx1, 0.035f, -hd * 0.995f, nN, shade(rib, 0.94f)), p(rx0, 0.035f, -hd * 0.995f, nN, shade(rib, 0.94f)),
                         p(rx0, rise + 0.035f, -0.04f, nN, rib), p(rx1, rise + 0.035f, -0.04f, nN, rib))
                    rx0 += 0.30f; ribI++
                }
                // 檐口瓦当收边 (南北檐一条深色边)
                for (sz in listOf(hd, -hd)) {
                    val (ex, ez) = rotY(0f, sz, yaw)
                    box(cx + ex, cy + 0.02f, cz + ez, width, 0.13f, 0.2f, shade(color, 0.72f), yaw)
                }
            }
            // 飞檐翘角: 四角逐级上翘 + 脊头鸱吻
            for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
                for (s in 0 until 3) {
                    val (fx, fz) = rotY(sx * (hw - 0.28f + s * 0.17f), sz * (hd - 0.1f + s * 0.05f), yaw)
                    box(cx + fx, cy + 0.1f + s * 0.15f, cz + fz,
                        0.62f - s * 0.13f, 0.13f, 0.5f - s * 0.08f, shade(color, 0.85f + s * 0.07f), yaw)
                }
            }
            for (sx in listOf(-1f, 1f)) {
                val (fx, fz) = rotY(sx * hw * 0.97f, 0f, yaw)
                box(cx + fx, cy + rise + 0.3f, cz + fz, 0.3f, 0.52f, 0.42f, shade(color, 0.8f), yaw)
            }
            // 山墙三角 (东/西)
            val nE = floatArrayOf(1f, 0f, 0f); val nW = floatArrayOf(-1f, 0f, 0f)
            val e1 = p(hw, 0f, hd, nE, gable); val e2 = p(hw, 0f, -hd, nE, gable); val e3 = p(hw, rise, 0f, nE, gable)
            idx.add(e1); idx.add(e2); idx.add(e3)
            val w1 = p(-hw, 0f, -hd, nW, gable); val w2 = p(-hw, 0f, hd, nW, gable); val w3 = p(-hw, rise, 0f, nW, gable)
            idx.add(w1); idx.add(w2); idx.add(w3)
            // 正脊
            box(cx, cy + rise + 0.07f, cz, width * 0.96f, 0.14f, 0.34f, shade(color, 0.85f), yaw)
        }

        fun cylinder(cx: Float, cy: Float, cz: Float, rTop: Float, rBot: Float, h: Float,
                     color: FloatArray, seg: Int = 8) {
            for (i in 0 until seg) {
                val a0 = (i.toFloat() / seg) * 6.28318f; val a1 = ((i + 1).toFloat() / seg) * 6.28318f
                val n0 = floatArrayOf(sin(a0), 0f, cos(a0)); val n1 = floatArrayOf(sin(a1), 0f, cos(a1))
                val b0 = v(cx + sin(a0) * rBot, cy, cz + cos(a0) * rBot, n0, color)
                val b1 = v(cx + sin(a1) * rBot, cy, cz + cos(a1) * rBot, n1, color)
                val t1 = v(cx + sin(a1) * rTop, cy + h, cz + cos(a1) * rTop, n1, shade(color, 1.05f))
                val t0 = v(cx + sin(a0) * rTop, cy + h, cz + cos(a0) * rTop, n0, shade(color, 1.05f))
                quad(b0, b1, t1, t0)
            }
            // 顶盖
            val center = v(cx, cy + h, cz, floatArrayOf(0f, 1f, 0f), shade(color, 1.08f))
            for (i in 0 until seg) {
                val a0 = (i.toFloat() / seg) * 6.28318f; val a1 = ((i + 1).toFloat() / seg) * 6.28318f
                val p0 = v(cx + sin(a0) * rTop, cy + h, cz + cos(a0) * rTop, floatArrayOf(0f, 1f, 0f), shade(color, 1.08f))
                val p1 = v(cx + sin(a1) * rTop, cy + h, cz + cos(a1) * rTop, floatArrayOf(0f, 1f, 0f), shade(color, 1.08f))
                idx.add(center); idx.add(p1); idx.add(p0)
            }
        }


        /** 两点间斜圆柱 (树枝分叉/布匹横卷): 旧版枝条全竖直圆柱, 剪影成棒棒糖。 */
        fun cylinderBetween(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
                            r0: Float, r1: Float, color: FloatArray, seg: Int = 6) {
            val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.001f)
            val ax = dx / len; val ay = dy / len; val az = dz / len
            // 与轴不平行的参考向量求正交基
            val rx = if (kotlin.math.abs(ay) < 0.9f) 0f else 1f
            val ry = if (kotlin.math.abs(ay) < 0.9f) 1f else 0f
            var ux = ry * az - 0f * ay; var uy = 0f * ax - rx * az; var uz = rx * ay - ry * ax
            val ul = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(0.001f)
            ux /= ul; uy /= ul; uz /= ul
            val vx = ay * uz - az * uy; val vy = az * ux - ax * uz; val vz = ax * uy - ay * ux
            val ring0 = ArrayList<Int>(); val ring1 = ArrayList<Int>()
            for (i in 0 until seg) {
                val a = i.toFloat() / seg * 6.28318f
                val nx = ux * cos(a) + vx * sin(a)
                val ny = uy * cos(a) + vy * sin(a)
                val nz = uz * cos(a) + vz * sin(a)
                val n = floatArrayOf(nx, ny, nz)
                ring0.add(v(x0 + nx * r0, y0 + ny * r0, z0 + nz * r0, n, color))
                ring1.add(v(x1 + nx * r1, y1 + ny * r1, z1 + nz * r1, n, shade(color, 1.05f)))
            }
            for (i in 0 until seg) {
                val j = (i + 1) % seg
                quad(ring0[i], ring0[j], ring1[j], ring1[i])
            }
        }

        fun cone(cx: Float, cy: Float, cz: Float, r: Float, h: Float, color: FloatArray, seg: Int = 8) =
            cylinder(cx, cy, cz, 0.02f, r, h, color, seg)

        /**
         * 远山山脊: 分段起伏脊线+前后坡面, 不是圆锥体。
         * 2026-12-17真机判定远山一排灰锥子; 山须有脊线起伏/坡面明暗/大气透视色。
         * heights 为各分段脊高(米), 调用方给确定性伪随机起伏。
         */
        fun ridge(cx: Float, cz: Float, width: Float, depth: Float,
                  heights: FloatArray, color: FloatArray, yaw: Float = 0f) {
            val n = heights.size - 1
            if (n < 1) return
            fun p(lx: Float, ly: Float, lz: Float, normal: FloatArray, colr: FloatArray): Int {
                val (rx, rz) = rotY(lx, lz, yaw)
                val (nx, nz) = rotY(normal[0], normal[2], yaw)
                return v(cx + rx, ly, cz + rz, floatArrayOf(nx, normal[1], nz), colr)
            }
            val ln = sqrt(0.45f * 0.45f + 0.89f * 0.89f)   // 归一化: 原 (0,0.45,0.89) 长仅 0.99729
            val nFront = floatArrayOf(0f, 0.45f / ln, 0.89f / ln)
            val nBack = floatArrayOf(0f, 0.45f / ln, -0.89f / ln)
            for (i in 0 until n) {
                val x0 = -width / 2 + width * i / n
                val x1 = -width / 2 + width * (i + 1) / n
                val h0 = heights[i]; val h1 = heights[i + 1]
                val f = if (i % 2 == 0) 1f else 0.9f
                // 前坡(朝村): 脊线到山脚
                // 山脚雾色 (大气透视) -> 脊顶受光, 夜里也不是纯黑剪影
                val fog = mix(color, c(0x8FA8BC), 0.55f)
                quad(p(x0, 0f, depth / 2, nFront, shade(fog, f)),
                     p(x1, 0f, depth / 2, nFront, shade(fog, f)),
                     p(x1, h1, 0f, nFront, shade(color, 1.12f * f)),
                     p(x0, h0, 0f, nFront, shade(color, 1.12f * f)))
                // 后坡
                quad(p(x1, 0f, -depth / 2, nBack, shade(color, 0.7f * f)),
                     p(x0, 0f, -depth / 2, nBack, shade(color, 0.7f * f)),
                     p(x0, h0, 0f, nBack, shade(color, 0.92f * f)),
                     p(x1, h1, 0f, nBack, shade(color, 0.92f * f)))
                // 脊顶积雪窄带
                quad(p(x0, h0 - 1.6f, depth * 0.07f, nFront, shade(SNOW, 0.96f)),
                     p(x1, h1 - 1.6f, depth * 0.07f, nFront, shade(SNOW, 0.96f)),
                     p(x1, h1, 0f, nFront, SNOW), p(x0, h0, 0f, nFront, SNOW))
            }
        }

        fun sphere(cx: Float, cy: Float, cz: Float, r: Float, color: FloatArray, seg: Int = 8, rings: Int = 5, scaleY: Float = 1f, scaleX: Float = 1f) {
            fun sp(phi: Float, a: Float): Int {
                val nx = sin(phi) * sin(a); val ny = cos(phi); val nz = sin(phi) * cos(a)
                // 法线不随 scaleX 修正 (faceWidth 0.85-1.20 偏差小, 验收看光影)
                return v(cx + nx * r * scaleX, cy + ny * r * scaleY, cz + nz * r, floatArrayOf(nx, ny, nz), color)
            }
            for (j in 0 until rings) {
                val phi0 = (j.toFloat() / rings) * 3.14159f; val phi1 = ((j + 1).toFloat() / rings) * 3.14159f
                for (i in 0 until seg) {
                    val a0 = (i.toFloat() / seg) * 6.28318f; val a1 = ((i + 1).toFloat() / seg) * 6.28318f
                    when (j) {
                        // 顶极点: 该圈 seg 个顶点坐标全同, 原四边形成对退化(每段1个零面积三角)。
                        // 改成极点单顶点扇, 三角数与原来相同但无零面积面。
                        0 -> {
                            val apex = v(cx, cy + r * scaleY, cz, floatArrayOf(0f, 1f, 0f), color)
                            idx.add(apex); idx.add(sp(phi1, a0)); idx.add(sp(phi1, a1))
                        }
                        rings - 1 -> {
                            val apex = v(cx, cy - r * scaleY, cz, floatArrayOf(0f, -1f, 0f), color)
                            idx.add(sp(phi0, a0)); idx.add(apex); idx.add(sp(phi0, a1))
                        }
                        else -> quad(sp(phi0, a0), sp(phi1, a0), sp(phi1, a1), sp(phi0, a1))
                    }
                }
            }
        }

        /**
         * 水平面片(大地/道路/河流/田地/院落): 只画顶面一个 quad。
         * 旧版用厚 0.06 的盒子实现, 底面+四侧面永久看不见却整屏 overdraw
         * (大地 560x460 底面 257600 m² 白画一层, 豆包审查实测)。
         * 顶面高度保持 cy+0.03 与旧盒子顶面一致, 分层防 z-fighting 不变;
         * 材质 doubleSided, 低角度/俯视都可见。河床/地基边缘不依赖侧面。
         */
        fun plane(cx: Float, cy: Float, cz: Float, sx: Float, sz: Float, color: FloatArray, yaw: Float = 0f) {
            val hx = sx / 2; val hz = sz / 2; val ty = cy + 0.03f
            val n = floatArrayOf(0f, 1f, 0f)
            fun p(lx: Float, lz: Float): Int {
                val (rx, rz) = rotY(lx, lz, yaw)
                return v(cx + rx, ty, cz + rz, n, color)
            }
            // 按纹理重复尺寸细分（石板路/草地/田垄尺度真实）；总格数封顶守三角预算，
            // 超大地面格子自动放大（肌理变粗但不拉伸成一整张贴图）
            val tileId = if (forceTile >= 0) forceTile else PbrAtlas.tileForColor(color)
            var nx = if (subdivide) PbrAtlas.segments(sx, tileId, 48) else 1
            var nz = if (subdivide) PbrAtlas.segments(sz, tileId, 48) else 1
            // 旧封顶 28 格：24x22m 草地块每格约 6m 对 rep 3.0m 拉伸 2 倍、
            // 196m 主街每格数十米纹理全糊。封顶 192 格（384 三角/面）守预算，
            // 超大面格子仍放大但密度下限抬高约 2.6 倍，三角增量待单测预算门禁核。
            while (nx * nz > 192) { if (nx >= nz) nx-- else nz-- }
            for (j in 0 until nz) for (i in 0 until nx) {
                val x0 = -hx + sx * i / nx; val x1 = -hx + sx * (i + 1) / nx
                val z0 = -hz + sz * j / nz; val z1 = -hz + sz * (j + 1) / nz
                quad(p(x0, z0), p(x0, z1), p(x1, z1), p(x1, z0))
            }
        }

        /**
         * 草叶单三角（D5 植被工具）：根部双点+叶尖，lean 为叶尖水平偏移
         * （静止倾斜+风向），材质 doubleSided 双面可见，1 面/叶守三角预算。
         */
        /** 索引网格整块灌入（地形高度场）：transform(x,y,z)->新y，颜色已线性。 */
        fun addRaw(positions: FloatArray, normals: FloatArray, colors: FloatArray,
                   indices: IntArray, transformY: (Float, Float, Float) -> Float) {
            val base = pos.size / 3
            for (i in 0 until positions.size / 3) {
                val x = positions[i * 3]; val y = positions[i * 3 + 1]; val z = positions[i * 3 + 2]
                v(x, transformY(x, y, z),
                  z, floatArrayOf(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2]),
                  floatArrayOf(colors[i * 3], colors[i * 3 + 1], colors[i * 3 + 2]))
            }
            for (ix in indices) idx.add(base + ix)
        }

        fun blade(cx: Float, cz: Float, h: Float, w: Float, yaw: Float,
                  leanX: Float, leanZ: Float, color: FloatArray) {
            val px = cos(yaw) * w / 2; val pz = -sin(yaw) * w / 2
            val nl = sqrt(1f + 0.35f * 0.35f)
            val n = floatArrayOf(sin(yaw) / nl, 0.35f / nl, cos(yaw) / nl)
            val a = v(cx - px, 0.02f, cz - pz, n, shade(color, 0.82f))
            val b = v(cx + px, 0.02f, cz + pz, n, shade(color, 0.82f))
            val t = v(cx + leanX, h, cz + leanZ, n, shade(color, 1.08f))
            idx.add(a); idx.add(b); idx.add(t)
        }
    }


    /** 线17地形接线：MacroTerrain 高度场真进渲染。村域椭圆(150x120m)内压平
     *  守建筑/街道/河道既有 y 口径，村外 smoothstep 渐入起伏，远山真地形
     *  不再靠 ridge 剪影独撑。biome 色为 sRGB 近似，平方转 linear 与色板同域。 */
    private fun addTerrain(m: Mesh, seed: Int, winter: Boolean) {
        val hf = TerrainMeshGen.heightfield(seed.toLong(), 0.0, 0.0,
            sizeM = 1024.0, stepM = 16.0, reliefScale = 0.35)
        val cols = FloatArray(hf.colors.size)
        for (i in hf.colors.indices) {
            // hf.colors 为 sRGB 0..1，精确 EOTF（旧平方近似暗部偏暗、与色板口径不一）
            var cLin = WanshiPalette.srgbToLinear(hf.colors[i].coerceIn(0f, 1f))
            if (winter) cLin += (SNOW[i % 3] - cLin) * 0.55f
            cols[i] = cLin
        }
        m.addRaw(hf.positions, hf.normals, cols, hf.indices) { x, y, z ->
            val r = sqrt((x / 150f) * (x / 150f) + (z / 120f) * (z / 120f))
            var t = ((r - 1f) / 1.2f).coerceIn(0f, 1f); t = t * t * (3f - 2f * t)
            (-0.08f + y * t).coerceIn(-6f, 120f)
        }
    }

    private fun hash(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }

    /** 一户民居: wealth 0赤贫 1贫 2殷实 3富; facingSouth 朝向。 */
    private fun house(m: Mesh, cx: Float, cz: Float, yaw: Float, wealth: Int, seed: Int, winter: Boolean,
                      kind: String = "住宅", footW: Float = 0f, footD: Float = 0f,
                      floorH: Float = 0f, doorW: Float = Interior.DOOR_W): Interior.HouseSpec {
        // 贫富材质四档一眼分层 (与 MainScenePlan wallMaterial 同口径:
        // 富 brick/殷实 plaster/贫 rammed/赤贫 rammed 旧): 旧版 3/2 同
        // PLASTER、1/0 同 RAMMED, 屋面 3/2 同 TILE、1/0 同 THATCH,
        // 实际只有两档, 与文件头注释"富青砖/殷实灰泥/贫茅草夯土/
        // 赤贫棚屋"不符。纹理格随色相走 PbrAtlas.tileForColor:
        // 青砖->BRICK格/灰泥->PLASTER格/夯土->RAMMED格/茅草->THATCH格。
        val wall = when (kind) {
            "ancestral_hall", "smithy" -> BRICK_DARK
            "school" -> PLASTER
            "clinic" -> PLASTER_WARM
            else -> when (wealth) {
                3 -> BRICK; 2 -> PLASTER_WARM; 1 -> RAMMED; else -> RAMMED_DARK }
        }
        val roofCol0 = when {
            kind != "住宅" -> if (kind == "smithy") shade(TILE, 0.82f) else TILE
            wealth == 3 -> TILE_LIGHT; wealth == 2 -> TILE
            wealth == 1 -> THATCH; else -> THATCH_OLD
        }
        val roofCol = if (winter) mix(roofCol0, SNOW, 0.12f) else roofCol0
        val dims = houseDims(wealth)
        val w = if (footW > 0f) footW else dims.first
        val d = if (footD > 0f) footD else dims.second
        val dimsWallH = if (floorH > 0f) floorH else dims.third
        // fix-1404 钳制照单: 层高2.6-3.4m(赤贫2.2曾破下限) / 门高1.9-2.2m /
        // 屋面坡度24-38deg(按实际渲染屋面半深(d+1.3)/2计, tan24=0.4452 tan38=0.7813)。
        // 三钳联动保证门楣 wallH-doorH >= 2.6-2.2 = 0.4m > 0, 永不负高。
        val wallH = dimsWallH.coerceIn(2.6f, 3.4f)
        val doorH = Interior.DOOR_H.coerceIn(1.9f, 2.2f)
        // boundary-fix B3: d<-1.3 时 roofHalf<0 使坡度钳制 min>max 空区间
        // 闪退；d=NaN/Inf 时 NaN 穿过 coerceIn 进网格顶点。roofHalf 钳非负
        // 且非有限回 0，rise 输入非有限回 0（此时 rise=0 平顶，不崩不 NaN）。
        // 正常四档 d=3.6/4.6/5.8/7.0 数值与修前逐位相同。
        val roofHalf = ((d + 2 * eaveM(wealth)) / 2).takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
        // 坡度照单: rise=roofHalf*tan(tierSlopeDeg), 再钳 24-38° 双保险
        val tanSlope = kotlin.math.tan(Math.toRadians(tierSlopeDeg(wealth, kind).toDouble())).toFloat()
        val rise = (roofHalf * tanSlope).takeIf { it.isFinite() }
            ?.coerceIn(roofHalf * 0.4452f, roofHalf * 0.7813f) ?: 0f
        fun L(lx: Float, lz: Float): Pair<Float, Float> {
            val co = cos(yaw); val si = sin(yaw)
            return (cx + lx * co + lz * si) to (cz - lx * si + lz * co)
        }
        fun bx(lx: Float, cy: Float, lz: Float, sx: Float, sy: Float, sz: Float, col: FloatArray) {
            val (x, z) = L(lx, lz); m.box(x, cy, z, sx, sy, sz, col, yaw)
        }
        // line-interior: 贴墙带四面分段, 南面留门洞贯通 (整块 box 横过门洞堵腿)
        fun band(cy: Float, sy: Float, col: FloatArray) {
            val bt = 0.12f; val seg = (w - doorW) / 2
            bx(0f, cy, -d / 2 - 0.01f, w + 0.08f, sy, bt, col)
            bx(-w / 2 - 0.01f, cy, 0f, bt, sy, d + 0.08f, col)
            bx(w / 2 + 0.01f, cy, 0f, bt, sy, d + 0.08f, col)
            bx(-(doorW / 2 + seg / 2), cy, d / 2 + 0.01f, seg, sy, bt, col)
            bx(doorW / 2 + seg / 2, cy, d / 2 + 0.01f, seg, sy, bt, col)
        }
        // 台基双层 + 墙体 + 青砖墙裙(富/殷实, 参考图灰砖裙+白灰墙)
        bx(0f, 0.12f, 0f, w + 1.15f, 0.24f, d + 1.15f, shade(STONE, 0.9f))
        bx(0f, 0.3f, 0f, w + 0.8f, 0.24f, d + 0.8f, STONE)
        // line-interior: 分段墙真留门洞, 屋内有空间可进 (旧实心墙进不去)
        val wt = Interior.WALL_T; val wcy = 0.36f + wallH / 2
        bx(0f, wcy, -d / 2 + wt / 2, w, wallH, wt, wall)                       // 北墙
        bx(-w / 2 + wt / 2, wcy, 0f, wt, wallH, d, wall)                       // 西墙
        bx(w / 2 - wt / 2, wcy, 0f, wt, wallH, d, wall)                        // 东墙
        val segW = (w - doorW) / 2
        bx(-(doorW / 2 + segW / 2), wcy, d / 2 - wt / 2, segW, wallH, wt, wall)
        bx(doorW / 2 + segW / 2, wcy, d / 2 - wt / 2, segW, wallH, wt, wall)
        bx(0f, 0.36f + doorH + (wallH - doorH) / 2, d / 2 - wt / 2,
            doorW, wallH - doorH, wt, wall)                          // 门楣(钳制门高)
        bx(0f, Interior.FLOOR_Y + 0.02f, 0f, w - wt, 0.04f, d - wt, shade(WOOD, 0.85f))
        val spec = Interior.HouseSpec(cx, cz, yaw, w, d, wallH, wealth, kind, doorW)
        for (f in Interior.furniture(spec))
            bx(f.lx, Interior.FLOOR_Y + f.sy / 2, f.lz, f.sx, f.sy, f.sz,
                if (f.kind == "草席" || f.kind == "屏风") shade(WOOD, 1.1f) else DARKWOOD)
        if (wealth >= 2) {
            // 墙裙与墙体拉开: 青砖墙配深砖裙, 灰泥墙配青砖裙
            band(0.75f, 0.8f, if (wall === BRICK || wall === BRICK_DARK) shade(BRICK_DARK, 0.82f) else BRICK)
            // 墙裙砖缝: 南面横缝两道+竖缝, 读出青砖肌理
            for (gy in listOf(0.58f, 0.92f)) for (sx in listOf(-1f, 1f))
                bx(sx * (doorW / 2 + segW / 2), gy, d / 2 + 0.045f, segW, 0.035f, 0.03f, shade(BRICK, 0.72f))
            var gx = -w / 2 + 0.45f
            while (gx < w / 2 - 0.2f) {
                if (kotlin.math.abs(gx) > doorW / 2 + 0.1f)
                    bx(gx, 0.75f, d / 2 + 0.045f, 0.035f, 0.78f, 0.03f, shade(BRICK, 0.78f))
                gx += 0.62f
            }
            band(1.17f, 0.07f, shade(STONE, 1.05f)) // 裙顶压线
        } else {
            band(0.62f, 0.52f, shade(RAMMED, 0.82f)) // 夯土墙脚
        }
        // 檐柱廊 (南面, 富/殷实): 柱+额枋
        if (wealth >= 2) {
            val cols = maxOf(if (wealth == 3) 5 else 4, (w / 3.0f).toInt() + 1).coerceAtMost(9)
            for (i in 0 until cols) {
                val lx = -w / 2 + 0.6f + i * (w - 1.2f) / (cols - 1)
                bx(lx, 0.36f + wallH / 2, d / 2 + 0.55f, 0.24f, wallH, 0.24f, WOOD)
                bx(lx, 0.45f, d / 2 + 0.55f, 0.42f, 0.18f, 0.42f, STONE)
                // 柱头斗拱: 十字叠枋
                bx(lx, 0.36f + wallH - 0.34f, d / 2 + 0.55f, 0.52f, 0.16f, 0.3f, DARKWOOD)
                bx(lx, 0.36f + wallH - 0.2f, d / 2 + 0.55f, 0.3f, 0.14f, 0.56f, WOOD)
            }
            bx(0f, 0.36f + wallH - 0.15f, d / 2 + 0.55f, w, 0.3f, 0.24f, DARKWOOD)
            bx(0f, 0.36f + wallH - 0.52f, d / 2 + 0.55f, w - 0.4f, 0.1f, 0.14f, WOOD) // 雀替下枋
        }
        // 檐下红灯笼 (参考图: 柱间悬挂, 有绳有盖有穗, 不悬空乱飘)
        val lanternXs = if (wealth >= 2) listOf(-w * 0.32f, w * 0.32f) else listOf(w * 0.3f)
        for (lx in lanternXs) {
            val lz = if (wealth >= 2) d / 2 + 0.55f else d / 2 + 0.42f
            val topY = 0.36f + wallH - 0.3f
            bx(lx, topY - 0.14f, lz, 0.035f, 0.28f, 0.035f, DARK)
            bx(lx, topY - 0.3f, lz, 0.3f, 0.07f, 0.3f, DARKWOOD)
            val (px, pz) = L(lx, lz)
            m.sphere(px, topY - 0.56f, pz, 0.24f, c(0xFF7A4D), 9, 6)
            bx(lx, topY - 0.82f, lz, 0.26f, 0.06f, 0.26f, DARKWOOD)
            bx(lx, topY - 0.96f, lz, 0.05f, 0.22f, 0.05f, c(0xD8B878))
        }
        // 槅扇门 (南面中央, 门高1.92, 参考图木棂格双扇) + 门框 + 三级台阶
        // line-interior: 门扇内开贴西墙内侧, 不再贴墙堵门洞 (首版常开, 开合动画下一刀)
        bx(-doorW / 2 + 0.06f, 0.36f + doorH / 2, d / 2 - doorW / 2,
            0.08f, doorH, doorW, shade(WOOD, 0.72f))
        bx(-doorW / 2 + 0.12f, 1.72f, d / 2 - doorW / 2,
            0.04f, 0.95f, 0.92f, c(0xD9C9A8)) // 门扇纸面
        bx(-doorW / 2 - 0.07f, 0.36f + doorH / 2, d / 2 + 0.07f, 0.14f, doorH + 0.08f, 0.14f, WOOD)
        bx(doorW / 2 + 0.07f, 0.36f + doorH / 2, d / 2 + 0.07f, 0.14f, doorH + 0.08f, 0.14f, WOOD)
        bx(0f, 0.36f + doorH + 0.1f, d / 2 + 0.07f, doorW + 0.3f, 0.16f, 0.15f, WOOD)
        bx(0f, 0.3f, d / 2 + 0.62f, doorW + 0.64f, 0.14f, 0.55f, STONE)
        bx(0f, 0.18f, d / 2 + 0.92f, doorW + 0.84f, 0.13f, 0.55f, shade(STONE, 0.94f))
        bx(0f, 0.07f, d / 2 + 1.22f, doorW + 1.04f, 0.12f, 0.55f, shade(STONE, 0.88f))
        // 槅扇窗 (南面两侧, 纸面+密棂格+窗台, 参考图)
        val wins = if (wealth >= 2) listOf(-w * 0.32f, w * 0.32f) else listOf(-w * 0.28f)
        for (wx in wins) {
            bx(wx, 1.78f, d / 2 + 0.04f, 1.24f, 1.16f, 0.08f, c(0xD9C9A8))
            for (dx in listOf(-0.45f, -0.22f, 0f, 0.22f, 0.45f))
                bx(wx + dx, 1.78f, d / 2 + 0.1f, 0.045f, 1.2f, 0.04f, DARKWOOD)
            for (dy in listOf(1.36f, 1.64f, 1.92f, 2.2f))
                bx(wx, dy, d / 2 + 0.1f, 1.3f, 0.045f, 0.04f, DARKWOOD)
            bx(wx, 1.16f, d / 2 + 0.1f, 1.42f, 0.09f, 0.2f, STONE) // 窗台
        }
        // 侧/背面细节 (building-land-1222: 旧版只有南面有门窗, 绕到侧背是光墙,
        // 第三人称镜头绕行必穿帮): 东西侧窗+北面窗+转角石+檐下阴影+墙脚风化
        if (wealth >= 1) for (sx in listOf(-1f, 1f)) {
            bx(sx * (w / 2 + 0.04f), 1.78f, 0f, 0.08f, 1.0f, 0.95f, c(0xD9C9A8))
            for (dz in listOf(-0.24f, 0f, 0.24f))
                bx(sx * (w / 2 + 0.1f), 1.78f, dz, 0.04f, 1.04f, 0.045f, DARKWOOD)
            for (dy in listOf(1.52f, 1.78f, 2.04f))
                bx(sx * (w / 2 + 0.1f), dy, 0f, 0.04f, 0.045f, 1.0f, DARKWOOD)
            bx(sx * (w / 2 + 0.1f), 1.24f, 0f, 0.2f, 0.09f, 1.12f, STONE) // 侧窗台
        }
        val backWins = if (wealth >= 2) listOf(-w * 0.3f, w * 0.3f) else listOf(0f)
        for (wx in backWins) {
            bx(wx, 1.82f, -d / 2 - 0.04f, 0.9f, 0.9f, 0.08f, c(0xD9C9A8))
            for (dx in listOf(-0.22f, 0f, 0.22f))
                bx(wx + dx, 1.82f, -d / 2 - 0.1f, 0.045f, 0.94f, 0.04f, DARKWOOD)
            bx(wx, 1.82f, -d / 2 - 0.1f, 0.94f, 0.045f, 0.04f, DARKWOOD)
            bx(wx, 1.32f, -d / 2 - 0.1f, 1.06f, 0.09f, 0.2f, STONE)
        }
        if (wealth >= 2) for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f))
            for (qi in 0 until 3) // 转角石: 三层错缝石块, 墙角不再是刀切直角
                bx(sx * (w / 2 - 0.02f), 0.62f + qi * 0.52f, sz * (d / 2 - 0.02f),
                    if (qi % 2 == 0) 0.52f else 0.36f, 0.46f,
                    if (qi % 2 == 0) 0.36f else 0.52f, shade(STONE, 0.92f + qi * 0.05f))
        // 檐下阴影带 (南/北): 墙顶压暗一圈, 屋檐与墙面分界读得出来
        bx(0f, 0.36f + wallH - 0.09f, d / 2 + 0.02f, w, 0.18f, 0.05f, shade(wall, 0.8f))
        bx(0f, 0.36f + wallH - 0.09f, -d / 2 - 0.02f, w, 0.18f, 0.05f, shade(wall, 0.8f))
        // 墙脚风化/溅泥带: 近地 0.3m 压暗, 雨水溅痕不靠贴图猜
        band(0.51f, 0.3f, shade(wall, 0.86f))
        // 屋前灌木 (第一张图标准: 茂密层叠叶团, 不挡门)
        if (wealth >= 1) {
            val (b1x, b1z) = L(-w / 2 - 0.5f, d / 2 + 0.9f)
            bush(m, b1x, b1z, seed + 41, 1.15f, winter)
            val (b2x, b2z) = L(w / 2 + 0.45f, d / 2 + 0.75f)
            bush(m, b2x, b2z, seed + 42, 0.9f, winter)
        }
        // 公共建筑功能识别: 横匾 + 行业幌子 (AncientDetail 口径),
        // 旧版私塾/医馆/铁匠与民居同貌无牌无幌, 分不清哪栋是哪栋。
        if (kind != "住宅") {
            val signY = 0.36f + wallH - 0.62f
            bx(0f, signY, d / 2 + 0.66f, 2.4f, 0.62f, 0.1f, DARKWOOD)
            bx(0f, signY, d / 2 + 0.72f, 2.2f, 0.46f, 0.04f, c(0xE8D8A8))
            for (i in 0 until 3)
                bx(-0.62f + i * 0.62f, signY, d / 2 + 0.75f, 0.34f, 0.32f, 0.03f, DARK)
            val bx0 = doorW / 2 + 1.15f // 幌杆立门侧, 不挡门洞
            bx(bx0, 1.55f, d / 2 + 0.95f, 0.09f, 3.1f, 0.09f, DARKWOOD)
            bx(bx0 - 0.32f, 2.98f, d / 2 + 0.95f, 0.72f, 0.08f, 0.08f, DARKWOOD)
            when (kind) {
                "clinic" -> { // 药葫芦幌: 双球
                    val (px, pz) = L(bx0 - 0.58f, d / 2 + 0.95f)
                    m.sphere(px, 2.62f, pz, 0.17f, c(0xC8A84A), 8, 6)
                    m.sphere(px, 2.28f, pz, 0.25f, c(0xB08D3A), 8, 6)
                }
                "smithy" -> { // 铁锤幌: 柄+锤头
                    bx(bx0 - 0.58f, 2.55f, d / 2 + 0.95f, 0.07f, 0.72f, 0.07f, WOOD)
                    bx(bx0 - 0.58f, 2.86f, d / 2 + 0.95f, 0.42f, 0.2f, 0.2f, c(0x4A4A52))
                }
                "school" -> { // 书幌: 书册盒+页边
                    bx(bx0 - 0.58f, 2.52f, d / 2 + 0.95f, 0.5f, 0.68f, 0.12f, c(0x5A6E8A))
                    bx(bx0 - 0.58f, 2.52f, d / 2 + 1.02f, 0.42f, 0.58f, 0.03f, c(0xF0E6D2))
                }
                else -> bx(bx0 - 0.58f, 2.52f, d / 2 + 0.95f, 0.44f, 0.6f, 0.06f, VERMILION)
            }
        }
        // 屋顶 (出檐) + 脊头
        val (rx, rz) = L(0f, 0f)
        m.roof(rx, 0.36f + wallH, rz, w + 2 * eaveM(wealth), d + 2 * eaveM(wealth), rise, roofCol, yaw, wall)
        // 烟囱 (贫/殷实炊烟口) / 富户院墙+门楼
        if (wealth in 1..2) bx(w * 0.3f, 0.36f + wallH + rise * 0.75f, -d * 0.18f, 0.4f, 0.9f, 0.4f, BRICK)
        if (wealth == 3) {
            val yw = w + 5f; val yd = d + 6f; val yh = 2.0f
            // building-0033: 南院墙在院门处真留洞 (此前整墙横过+院门实心盒,
            // 富户院子进不去); 门洞宽1.8m 与门楼同位, 门扇内开贴墙。
            val gateX = w * 0.38f; val gateHalf = 0.9f
            val segL = (gateX - gateHalf) + yw / 2; val segR = yw / 2 - (gateX + gateHalf)
            bx(-yw / 2 + segL / 2, yh / 2, d / 2 + 5.6f, segL, yh, 0.3f, PLASTER)
            bx(yw / 2 - segR / 2, yh / 2, d / 2 + 5.6f, segR, yh, 0.3f, PLASTER)
            bx(-yw / 2, yh / 2, 1.5f, 0.3f, yh, yd, PLASTER)
            bx(yw / 2, yh / 2, 1.5f, 0.3f, yh, yd, PLASTER)
            bx(0f, yh + 0.12f, d / 2 + 5.6f, yw, 0.24f, 0.55f, TILE)     // 墙帽
            bx(gateX - gateHalf + 0.04f, 1.15f, d / 2 + 5.6f - gateHalf,
                0.08f, 2.3f, 1.8f, VERMILION) // 院门扇内开, 不堵门洞
            val (gx, gz) = L(w * 0.38f, d / 2 + 5.6f)
            // fix-1404: 门楼坡度 atan(0.7/0.8)=41.2deg 破38上限, 钳 rise<=0.8*tan38=0.625
            m.roof(gx, 2.35f, gz, 3.0f, 1.6f, 0.625f, TILE, yaw, PLASTER)  // 门楼
        }
        if (wealth == 1) { // 篱笆小院: 正对房门留1.0m豁口+两侧回折
            for (i in 0..8) {
                val fx = -w / 2 - 1f + i * (w + 2f) / 8
                if (kotlin.math.abs(fx) < 0.55f) continue
                bx(fx, 0.5f, d / 2 + 2.6f, 0.09f, 1.0f, 0.09f, WOOD)
            }
            bx(-(0.5f + (w / 2 + 0.5f) / 2), 0.85f, d / 2 + 2.6f, w / 2 + 0.5f, 0.07f, 0.07f, WOOD)
            bx(0.5f + (w / 2 + 0.5f) / 2, 0.85f, d / 2 + 2.6f, w / 2 + 0.5f, 0.07f, 0.07f, WOOD)
            for (sx in listOf(-1f, 1f))
                bx(sx * (w / 2 + 1f), 0.85f, d / 2 + 1.3f, 0.07f, 0.07f, 2.6f, WOOD)
        }
        // 柴堆/水缸 (生活气)
        if (hash(seed, 7) < 0.7f) bx(-w / 2 - 0.8f, 0.45f, d * 0.2f, 1.2f, 0.9f, 0.8f, shade(WOOD, 0.9f))
        if (hash(seed, 8) < 0.6f) {
            val (px, pz) = L(w / 2 + 0.7f, d / 2 - 0.4f)
            m.cylinder(px, 0f, pz, 0.42f, 0.34f, 0.75f, shade(BRICK, 0.8f), 8)
        }
        return spec
    }

    /** 灌木: 委托 D5 植被工具分层叶团（季节色板），屋前/路边共用同一生成器。 */
    private fun bush(m: Mesh, cx: Float, cz: Float, seed: Int, scale: Float, winter: Boolean) {
        VegetationGen.emitShrub(m, cx, cz, seed, scale,
            VegetationGen.paletteFor(
                if (winter) VegetationGen.Season.WINTER else VegetationGen.Season.SUMMER, winter))
    }

    /** 城门楼 (参考图: 石城台拱门 + 红柱栏杆 + 槅扇 + 飞檐大屋顶), 立于南北大道村口。 */
    private fun gateTower(m: Mesh, cx: Float, cz: Float, winter: Boolean) {
        val roofCol = if (winter) mix(TILE, SNOW, 0.42f) else TILE
        // 城台: 两侧石墩 + 拱券 + 台面
        m.box(cx - 3.1f, 1.7f, cz, 3.0f, 3.4f, 4.6f, STONE)
        m.box(cx + 3.1f, 1.7f, cz, 3.0f, 3.4f, 4.6f, STONE)
        for (i in 0 until 7) { // 拱券石逐块
            val a = 3.14159f * i / 6f
            m.box(cx + cos(a) * 1.85f, 2.15f + sin(a) * 1.35f, cz, 0.85f, 0.62f, 4.65f, shade(STONE, 0.92f + (i % 2) * 0.1f))
        }
        m.box(cx, 3.72f, cz, 9.4f, 0.5f, 5.1f, shade(STONE, 1.04f))
        m.box(cx, 4.02f, cz, 9.0f, 0.16f, 4.8f, shade(BRICK, 0.9f))
        // 台面栏杆 (南北两面石栏+望柱)
        for (sz in listOf(-2.28f, 2.28f)) {
            m.box(cx, 4.78f, cz + sz, 8.8f, 0.14f, 0.18f, STONE)
            m.box(cx, 4.32f, cz + sz, 8.8f, 0.12f, 0.16f, shade(STONE, 0.94f))
            var bx0 = -4.2f
            while (bx0 <= 4.25f) { m.box(cx + bx0, 4.55f, cz + sz, 0.14f, 0.55f, 0.14f, STONE); bx0 += 0.7f }
        }
        // 门楼: 红柱 + 槅扇墙面 + 额枋
        m.box(cx, 5.45f, cz, 7.4f, 2.7f, 3.4f, PLASTER)
        for (px in listOf(-3.5f, -1.75f, 0f, 1.75f, 3.5f)) {
            m.box(cx + px, 5.5f, cz + 1.78f, 0.3f, 2.9f, 0.3f, VERMILION)
            m.box(cx + px, 5.5f, cz - 1.78f, 0.3f, 2.9f, 0.3f, VERMILION)
            m.box(cx + px, 6.82f, cz + 1.78f, 0.62f, 0.2f, 0.4f, DARKWOOD) // 斗拱
        }
        for (wx in listOf(-2.6f, 2.6f)) for (sz in listOf(1.74f, -1.74f)) {
            m.box(cx + wx, 5.65f, cz + sz, 1.35f, 1.5f, 0.08f, c(0xFFD9A0))
            for (dx in listOf(-0.44f, -0.15f, 0.15f, 0.44f))
                m.box(cx + wx + dx, 5.65f, cz + sz + if (sz > 0) 0.05f else -0.05f, 0.05f, 1.54f, 0.04f, VERMILION)
            for (dy in listOf(5.22f, 5.65f, 6.08f))
                m.box(cx + wx, dy, cz + sz + if (sz > 0) 0.05f else -0.05f, 1.42f, 0.05f, 0.04f, VERMILION)
        }
        m.box(cx, 5.35f, cz + 1.74f, 1.5f, 2.3f, 0.1f, DARKWOOD) // 中门
        m.box(cx, 6.98f, cz + 1.78f, 7.8f, 0.34f, 0.3f, VERMILION)
        m.box(cx, 6.98f, cz - 1.78f, 7.8f, 0.34f, 0.3f, VERMILION)
        // 飞檐大屋顶 (roof 内含瓦垄/翘角/鸱吻) + 檐下灯笼
        m.roof(cx, 7.15f, cz, 9.8f, 5.6f, 2.15f, roofCol, 0f, PLASTER)
        for (lx in listOf(-2.6f, 2.6f)) {
            m.box(cx + lx, 6.72f, cz + 2.05f, 0.035f, 0.3f, 0.035f, DARK)
            m.sphere(cx + lx, 6.34f, cz + 2.05f, 0.27f, c(0xFF7A4D), 9, 6)
            m.box(cx + lx, 6.02f, cz + 2.05f, 0.05f, 0.24f, 0.05f, GOLD)
        }
        // 两侧翼墙
        m.box(cx - 6.3f, 1.15f, cz, 3.4f, 2.3f, 0.45f, PLASTER)
        m.box(cx + 6.3f, 1.15f, cz, 3.4f, 2.3f, 0.45f, PLASTER)
        m.box(cx - 6.3f, 2.42f, cz, 3.6f, 0.24f, 0.75f, roofCol)
        m.box(cx + 6.3f, 2.42f, cz, 3.6f, 0.24f, 0.75f, roofCol)
    }

    private fun stall(m: Mesh, cx: Float, cz: Float, yaw: Float, seed: Int, winter: Boolean) {
        fun L(lx: Float, lz: Float): Pair<Float, Float> {
            val co = cos(yaw); val si = sin(yaw)
            return (cx + lx * co + lz * si) to (cz - lx * si + lz * co)
        }
        fun bx(lx: Float, cy: Float, lz: Float, sx: Float, sy: Float, sz: Float, col: FloatArray) {
            val (x, z) = L(lx, lz); m.box(x, cy, z, sx, sy, sz, col, yaw)
        }
        bx(0f, 0.55f, 0f, 2.6f, 1.1f, 1.2f, WOOD)               // 摊台
        bx(0f, 1.16f, 0f, 2.7f, 0.1f, 1.3f, DARKWOOD)
        for (sx in listOf(-1.25f, 1.25f)) for (sz in listOf(-0.75f, 0.75f))
            bx(sx, 1.25f, sz, 0.12f, 2.5f, 0.12f, WOOD)          // 棚柱
        val awning = listOf(c(0x8A5A3A), c(0x5A6E7E), c(0xB03A2E), c(0x6FA843))[(hash(seed, 3) * 4).toInt().coerceIn(0, 3)]
        val (ax, az) = L(0f, 0f)
        m.roof(ax, 2.5f, az, 3.3f, 2.2f, 0.55f, if (winter) mix(awning, SNOW, 0.4f) else awning, yaw, awning)
        bx(0f, 2.38f, 1.08f, 3.3f, 0.26f, 0.04f, shade(awning, 0.82f)) // 布棚前檐垂边
        // 货物形态: 果蔬堆(球)/陶坛(罐身+口沿)/布匹横卷/竹筐, 不再全是方块
        for (i in 0 until 4) {
            val gx = -0.95f + i * 0.63f
            val (px, pz) = L(gx, 0f)
            when ((hash(seed, 20 + i) * 4).toInt().coerceIn(0, 3)) {
                0 -> { // 果蔬堆: 筐 + 三层果球
                    m.cylinder(px, 1.21f, pz, 0.3f, 0.24f, 0.24f, c(0xB09A68), 9)
                    val fruit = listOf(c(0xD86A3A), c(0xB03A2E), c(0xE8B84A))[(hash(seed, 30 + i) * 3).toInt().coerceIn(0, 2)]
                    for (k in 0 until 5) {
                        val a = k * 1.256f
                        m.sphere(px + sin(a) * 0.16f, 1.5f, pz + cos(a) * 0.16f, 0.11f, fruit, 6, 4)
                    }
                    m.sphere(px, 1.62f, pz, 0.12f, shade(fruit, 1.08f), 6, 4)
                }
                1 -> { // 陶坛: 鼓腹 + 窄口 + 红布封口
                    m.sphere(px, 1.45f, pz, 0.27f, c(0x8A5A44), 8, 5, scaleY = 0.92f)
                    m.cylinder(px, 1.66f, pz, 0.13f, 0.16f, 0.12f, c(0x7A4E3A), 9)
                    m.cylinder(px, 1.78f, pz, 0.15f, 0.15f, 0.05f, VERMILION, 9)
                }
                2 -> { // 布匹横卷: 两卷叠放
                    val cloth = listOf(c(0x5A6E8A), c(0xB03A2E), c(0xF0E6D2), c(0x6FA843))[(hash(seed, 40 + i) * 4).toInt().coerceIn(0, 3)]
                    val (x0, z0) = L(gx - 0.26f, -0.12f); val (x1, z1) = L(gx + 0.26f, -0.12f)
                    m.cylinderBetween(x0, 1.36f, z0, x1, 1.36f, z1, 0.13f, 0.13f, cloth, 8)
                    val (x2, z2) = L(gx - 0.26f, 0.16f); val (x3, z3) = L(gx + 0.26f, 0.16f)
                    m.cylinderBetween(x2, 1.36f, z2, x3, 1.36f, z3, 0.13f, 0.13f, shade(cloth, 0.88f), 8)
                    m.cylinderBetween(x0, 1.58f, z0, x1, 1.58f, z1, 0.11f, 0.11f, shade(cloth, 1.06f), 8)
                }
                else -> { // 粮袋: 圆鼓袋身 + 扎口
                    m.sphere(px, 1.42f, pz, 0.28f, c(0xC8B088), 8, 5, scaleY = 0.85f)
                    m.cylinder(px, 1.64f, pz, 0.09f, 0.13f, 0.14f, c(0xB08D57), 8)
                }
            }
        }
        // 摊旁酒坛 + 挂牌 + 棚角灯笼 (夜里与点光源同位)
        val (jx, jz) = L(1.7f, 0.5f)
        m.sphere(jx, 0.42f, jz, 0.42f, shade(c(0x8A5A44), 0.9f), 9, 6, scaleY = 0.95f)
        m.cylinder(jx, 0.78f, jz, 0.18f, 0.22f, 0.16f, c(0x7A4E3A), 9)
        bx(-1.45f, 2.05f, 0.82f, 0.34f, 0.72f, 0.05f, DARKWOOD) // 招牌
        bx(-1.45f, 2.05f, 0.86f, 0.24f, 0.6f, 0.02f, c(0xE8D8A8))
        val (lx2, lz2) = L(1.3f, 0.8f)
        m.box(lx2, 2.42f, lz2, 0.03f, 0.22f, 0.03f, DARK)
        m.sphere(lx2, 2.18f, lz2, 0.19f, c(0xFF7A4D), 7, 5, scaleY = 0.88f)
    }


    /**
     * 一条街密度模块库 (2026-12-18 对标等距经营游戏): 摊位/货架/招牌/绿植
     * 参数化预制件, kind 换色换货出新店 (药铺/面摊/茶棚/杂货/铁匠/客栈/布庄/花摊)。
     * 全部写入基础层同一 Mesh = 静态合并单 draw, 重复物件同材质顶点色,
     * 不新增 DrawCall; 返回小物件计数供 Layout 密度验收, 禁止手搓单件。
     */
    private fun shopfront(m: Mesh, cx: Float, cz: Float, yaw: Float, seed: Int,
                          winter: Boolean, kind: Int): Int {
        fun L(lx: Float, lz: Float): Pair<Float, Float> {
            val co = cos(yaw); val si = sin(yaw)
            return (cx + lx * co + lz * si) to (cz - lx * si + lz * co)
        }
        fun bx(lx: Float, cy: Float, lz: Float, sx: Float, sy: Float, sz: Float, col: FloatArray) {
            val (x, z) = L(lx, lz); m.box(x, cy, z, sx, sy, sz, col, yaw)
        }
        var props = 0
        val accents = listOf(c(0x3E7A5A), c(0xB03A2E), c(0x8A6A3A), c(0x5A6E8A),
            c(0x4A4A52), c(0x9E3B32), c(0x7A5A8A), c(0xC96A8A))
        val accent = accents[kind % accents.size]
        val goodsCols = listOf(c(0xD86A3A), c(0x6FA843), c(0xE8B84A), c(0xB03A2E),
            c(0xF0E6D2), c(0x5A8A9A), c(0xC98A4A), c(0x8FB84E))
        // 柜台 + 台面
        bx(0f, 0.52f, 0.9f, 4.6f, 1.04f, 0.95f, WOOD); props++
        bx(0f, 1.09f, 0.9f, 4.8f, 0.1f, 1.1f, DARKWOOD)
        bx(0f, 0.52f, 1.39f, 4.6f, 0.72f, 0.04f, shade(accent, 0.9f)) // 柜台前饰面
        // 三层货架 (背墙): 立柱+层板+满货小件, 货品按 kind 换色序
        for (sx in listOf(-2.2f, -0.75f, 0.75f, 2.2f)) bx(sx, 1.25f, -0.55f, 0.12f, 2.5f, 0.5f, DARKWOOD)
        for (tier in 0 until 3) {
            val y = 0.55f + tier * 0.72f
            bx(0f, y, -0.55f, 4.6f, 0.08f, 0.55f, WOOD); props++
            for (i in 0 until 7) {
                val gx = -1.95f + i * 0.65f
                val col = goodsCols[(kind + tier * 3 + i) % goodsCols.size]
                when ((seed + tier + i) % 3) {
                    0 -> bx(gx, y + 0.24f, -0.55f, 0.42f, 0.4f, 0.4f, col) // 货箱/药匣
                    1 -> { val (px, pz) = L(gx, -0.55f)
                        m.cylinder(px, y + 0.04f, pz, 0.16f, 0.19f, 0.42f, col, 8) } // 陶罐
                    else -> bx(gx, y + 0.2f, -0.55f, 0.36f, 0.32f, 0.44f, shade(col, 1.06f)) // 布匹/书册
                }
                props++
            }
        }
        // 横招牌: 牌面 + 字形竖笔 (远看可读色块, 不冒充真字) + 两侧灯笼
        bx(0f, 2.92f, 0.55f, 3.6f, 0.62f, 0.1f, DARKWOOD); props++
        bx(0f, 2.92f, 0.62f, 3.4f, 0.46f, 0.04f, accent)
        for (i in 0 until 4) {
            bx(-1.2f + i * 0.8f, 2.92f, 0.66f, 0.34f, 0.34f, 0.03f, c(0xFFF2CC)); props++
        }
        for (sx in listOf(-2.35f, 2.35f)) {
            bx(sx, 1.55f, 0.55f, 0.14f, 3.1f, 0.14f, VERMILION) // 店柱
            val (px, pz) = L(sx, 0.85f)
            m.box(px, 2.62f, pz, 0.03f, 0.24f, 0.03f, DARK)
            m.sphere(px, 2.36f, pz, 0.2f, c(0xFF7A4D), 7, 5, scaleY = 0.88f); props++
        }
        // 布棚斜檐
        val (ax, az) = L(0f, 0.35f)
        m.roof(ax, 3.28f, az, 5.4f, 2.6f, 0.62f, if (winter) mix(accent, SNOW, 0.4f) else accent, yaw, accent)
        // 门前绿植花箱: 箱体+灌木球+花点 (一花一草分层, 冬季覆雪)
        for (sx in listOf(-2.7f, 2.7f)) {
            bx(sx, 0.3f, 1.55f, 1.15f, 0.6f, 0.62f, shade(BRICK, 0.95f)); props++
            val (px, pz) = L(sx, 1.55f)
            val leaf = if (winter) mix(LEAF, SNOW, 0.45f) else LEAF
            m.sphere(px, 0.82f, pz, 0.52f, leaf, 6, 4, scaleY = 0.72f)
            m.sphere(px - 0.34f, 0.72f, pz + 0.12f, 0.36f, shade(leaf, 1.1f), 6, 4, scaleY = 0.75f)
            m.sphere(px + 0.34f, 0.72f, pz - 0.1f, 0.36f, shade(leaf, 0.92f), 6, 4, scaleY = 0.75f)
            props += 3
            if (!winter) for (f in 0 until 5) {
                val a = f * 1.256f + hash(seed, f) * 0.6f
                m.sphere(px + sin(a) * 0.42f, 1.02f, pz + cos(a) * 0.3f, 0.09f,
                    listOf(c(0xE87A9A), c(0xF2C14E), c(0xE85A4A))[f % 3], 5, 3)
                props++
            }
        }
        // 桌椅组 + 货箱堆 + 酒坛 (街面生活气, 不挡通道: 全在店前 2.6m 内)
        bx(-1.55f, 0.74f, 2.35f, 1.1f, 0.08f, 1.1f, shade(WOOD, 1.05f)); props++
        for (dx in listOf(-0.44f, 0.44f)) for (dz in listOf(-0.44f, 0.44f))
            bx(-1.55f + dx, 0.36f, 2.35f + dz, 0.1f, 0.72f, 0.1f, DARKWOOD)
        for (dx in listOf(-2.45f, -0.65f)) {
            bx(dx, 0.46f, 2.35f, 0.42f, 0.08f, 0.42f, WOOD); props++ // 方凳
            bx(dx, 0.22f, 2.35f, 0.34f, 0.44f, 0.34f, DARKWOOD)
        }
        val (tx, tz) = L(-1.55f, 2.35f)
        m.cylinder(tx, 0.78f, tz, 0.14f, 0.17f, 0.24f, c(0x8A5A44), 8); props++ // 桌上茶壶坛
        for (i in 0 until 3) {
            bx(1.85f + (i % 2) * 0.72f, 0.34f + (i / 2) * 0.68f, 2.3f,
                0.66f, 0.66f, 0.66f, shade(c(0xB09A68), 0.92f + i * 0.07f)); props++
        }
        val (jx, jz) = L(2.95f, 2.35f)
        m.sphere(jx, 0.44f, jz, 0.44f, shade(c(0x8A5A44), 0.92f), 8, 6, scaleY = 0.95f); props++
        m.cylinder(jx, 0.82f, jz, 0.19f, 0.23f, 0.16f, c(0x7A4E3A), 8)
        return props
    }

    // 三角警戒线: 全村静态 <=120000 只作回归警戒 (VillageMeshTest/StreetDensityTest),
    // 不是美术质量上限 (2026-12-18 分层几何原则, docs/LOD_GEOMETRY_POLICY.md):
    // 超线先查重复几何/不可见面/远景冗余/overdraw 与 LOD 分层, 禁止削平近景模型。
    // 一条街密度靠小物件数量与实例化, 近景物件结构细节保留。
    /**
     * 街道细节层 (building-land-1222): 旧版主街是整条色带平面+两条车辙带,
     * 俯视读成奶黄条纹 (模拟器判读)。本层加: 横向石板拼缝(2.7m)/路缘分段缝/
     * 两侧排水明沟+盖板石(避南北大道口)/种子磨损斑。全部贴地平面与矮盒,
     * 不挡通行不改路网; 三角增量约 2k/条街, 守 120k 警戒线。
     */
    private fun streetDetail(m: Mesh, x0: Float, x1: Float, streetZ: Float,
                             roadCol: FloatArray, winter: Boolean, seed: Int) {
        val joint = shade(roadCol, 0.76f)
        var jx = x0 + 1.35f
        while (jx < x1) { // 横向拼缝
            m.plane(jx, 0.068f, streetZ, 0.09f, 9.4f, joint)
            for (sz in listOf(-5.85f, 5.85f)) // 路缘分段缝
                m.plane(jx, 0.072f, streetZ + sz, 0.07f, 0.55f, shade(STONE, 0.72f))
            jx += 2.7f
        }
        for (sz in listOf(-6.45f, 6.45f)) { // 排水明沟: 暗沟底 + 盖板石分段
            m.plane((x0 + x1) / 2, 0.058f, streetZ + sz, x1 - x0, 0.5f, shade(STONE, 0.55f))
            var cx = x0 + 1.5f; var ci = 0
            while (cx < x1 - 0.7f) {
                if (kotlin.math.abs(cx) > 6.5f) // 大道口留空不断路
                    m.box(cx, 0.075f, streetZ + sz, 1.45f, 0.07f, 0.62f,
                        shade(STONE, if (ci % 2 == 0) 0.96f else 0.88f))
                cx += 3.0f; ci++
            }
        }
        for (i in 0 until 24) { // 磨损/修补斑: 种子定点, 同种子同街面
            val px = x0 + hash(seed, 7100 + i) * (x1 - x0)
            val pz = streetZ + (hash(seed, 7200 + i) - 0.5f) * 8.4f
            if (kotlin.math.abs(px) < 5.5f) continue
            m.plane(px, 0.064f, pz, 1.6f + hash(seed, 7300 + i) * 2.2f,
                1.1f + hash(seed, 7400 + i) * 1.4f,
                shade(roadCol, if (winter) 1.02f else 0.9f + hash(seed, 7500 + i) * 0.14f))
        }
    }

    /** 街边花坛绿植带: 石缘+土+灌木+花点, 沿街重复实例化式摆布。 */
    private fun planterStrip(m: Mesh, cx: Float, cz: Float, seed: Int, winter: Boolean): Int {
        m.box(cx, 0.22f, cz, 3.4f, 0.44f, 0.95f, STONE)
        m.box(cx, 0.46f, cz, 3.2f, 0.08f, 0.78f, c(0x5C4430))
        var props = 1
        val leaf = if (winter) mix(LEAF, SNOW, 0.45f) else LEAF
        for (i in 0 until 4) {
            val px = cx - 1.25f + i * 0.83f
            m.sphere(px, 0.78f, cz, 0.46f, shade(leaf, 0.9f + hash(seed, i) * 0.25f), 6, 4, scaleY = 0.78f)
            props++
            if (!winter) for (f in 0 until 3) {
                m.sphere(px + (hash(seed, 10 + i * 3 + f) - 0.5f) * 0.6f, 1.08f,
                    cz + (hash(seed, 20 + i * 3 + f) - 0.5f) * 0.5f, 0.085f,
                    listOf(c(0xE87A9A), c(0xF2C14E), c(0xFFFFFF))[(i + f) % 3], 5, 3)
                props++
            }
        }
        return props
    }

    /** 兼容旧调用: 只回基础层 GLB + 全村布局统计。新主画面用 buildVillageParts。 */
    fun buildVillage(seed: Int, winter: Boolean): Pair<ByteArray, Layout> {
        val parts = buildVillageParts(seed, winter)
        return parts.base to parts.layout
    }

    /**
     * 生成村落部件: 基础层(大地/街道/河流/田地/集市/树/远山)1份 +
     * 每栋建筑独立1份(不透明+半透明双版)。遮挡建筑半透明、相机防穿墙靠此拆分;
     * 总 draw 约 1+16+人数, 仍低于 batches 50 预算。
     */
    fun buildVillageParts(seed: Int, winter: Boolean): VillageParts =
        buildVillageParts(seed,
            if (winter) VegetationGen.Season.WINTER else VegetationGen.Season.SUMMER, winter)

    /** 季节版：植被按四季变色（春花/夏绿/秋金/冬雪），snowCover 为非冬季节降雪覆雪。 */
    fun buildVillageParts(seed: Int, season: VegetationGen.Season,
                          snowCover: Boolean,
                          feed: PlantFeed.Feed? = null): VillageParts {
        val winter = snowCover || season == VegetationGen.Season.WINTER
        val m = Mesh()
        val buildings = ArrayList<BuildingPart>()
        val glow = ArrayList<NightGlow.GlowSource>()
        fun regGlow(cx: Float, cz: Float, yaw: Float, wealth: Int, seed: Int,
                    footW: Float = 0f, footD: Float = 0f, floorH: Float = 0f) {
            glow += NightGlow.houseSources(glow.size, glow.size, cx, cz, yaw, wealth, seed,
                footW, footD, floorH)
        }
        // 公共灯笼登记 (L17 三表删): 与灯笼壳几何同位同源生成, 禁硬编码坐标表。
        fun regLantern(x: Float, y: Float, z: Float) {
            glow += NightGlow.GlowSource(glow.size, x, y, z,
                NightGlow.GlowKind.LANTERN, seed = glow.size)
        }
        fun regShopLanterns(cx: Float, cz: Float, yaw: Float) {
            for (sx in listOf(-2.35f, 2.35f)) { // shopfront L(sx,0.85) y2.36 灯笼壳
                val co = cos(yaw); val si = sin(yaw)
                regLantern(cx + sx * co + 0.85f * si, 2.36f, cz - sx * si + 0.85f * co)
            }
        }
        fun regStallLantern(cx: Float, cz: Float, yaw: Float) {
            val co = cos(yaw); val si = sin(yaw) // stall L(1.3,0.8) y2.18 棚角灯笼壳
            regLantern(cx + 1.3f * co + 0.8f * si, 2.18f, cz - 1.3f * si + 0.8f * co)
        }
        val houseSpecs = ArrayList<Interior.HouseSpec>()
        // building-fix-1422: 实心实体碰撞登记 (与几何同位同源, 禁另抄坐标表)
        val solidBoxes = ArrayList<Interior.SolidBox>()
        fun regSolid(cx: Float, cz: Float, yaw: Float, halfW: Float, halfD: Float, kind: String) {
            solidBoxes.add(Interior.SolidBox(cx, cz, yaw, halfW, halfD, kind))
        }
        fun regSolidLocal(cx: Float, cz: Float, yaw: Float, lx: Float, lz: Float,
                          halfW: Float, halfD: Float, kind: String) {
            val co = cos(yaw); val si = sin(yaw)
            regSolid(cx + lx * co + lz * si, cz - lx * si + lz * co, yaw, halfW, halfD, kind)
        }
        fun regShopSolids(cx: Float, cz: Float, yaw: Float) {
            // shopfront 柜台(lz0.9)+货架(lz-0.55)连成实心块, 店前桌椅另盒;
            // 柜台前 lz>1.45 仍可站立交易, 不封街。
            regSolidLocal(cx, cz, yaw, 0f, 0.2f, 2.45f, 1.25f, "shopfront")
            regSolidLocal(cx, cz, yaw, -1.55f, 2.35f, 0.6f, 0.6f, "shop-table")
            regSolidLocal(cx, cz, yaw, 2.2f, 2.35f, 0.85f, 0.55f, "shop-crates")
        }
        fun regGateSolids(cx: Float, cz: Float) {
            // gateTower 石墩/翼墙实心, 中央拱门通道 (|x|<1.6) 放行
            regSolid(cx - 3.1f, cz, 0f, 1.5f, 2.3f, "gate-pier")
            regSolid(cx + 3.1f, cz, 0f, 1.5f, 2.3f, "gate-pier")
            regSolid(cx - 6.3f, cz, 0f, 1.7f, 0.25f, "gate-wing")
            regSolid(cx + 6.3f, cz, 0f, 1.7f, 0.25f, "gate-wing")
        }
        fun addBuilding(cx: Float, cz: Float, halfW: Float, halfD: Float, heightM: Float,
                        build: (Mesh) -> Any) {
            val bm = Mesh(); val built = build(bm)
            if (built is Interior.HouseSpec) houseSpecs.add(built)
            buildings.add(BuildingPart(buildings.size, cx, cz, halfW, halfD, heightM,
                toGlb(bm), toGlb(bm, alpha = 0.32f), bm.triangles))
        }
        val ground = if (winter) mix(GRASS, SNOW, 0.62f) else GRASS
        // 大地 + 远山山脊(非锥体) + 大气透视: 近脊深青灰, 远脊淡蓝灰
        addTerrain(m, seed, winter) // 线17: 真高度场替代平面大地
        // 草地色调分层: 确定性色块拼贴打破整块灰板感 (村域内, 避开街道河道)
        for (gx in -5..5) for (gz in -3..3) {
            val px = gx * 26f + (hash(seed, 3000 + gx * 31 + gz) - 0.5f) * 8f
            val pz = gz * 24f + (hash(seed, 3100 + gx * 31 + gz) - 0.5f) * 8f
            if (kotlin.math.abs(pz) < 9f || kotlin.math.abs(px) < 8f) continue
            if (pz in 44f..64f) continue
            val tone = 0.9f + hash(seed, 3200 + gx * 31 + gz) * 0.22f
            val patch = if (winter) shade(ground, tone) else mix(shade(GRASS, tone), c(0x8FB84E), hash(seed, 3300 + gx + gz) * 0.35f)
            m.plane(px, -0.045f, pz, 24f, 22f, patch)
        }
        fun ridgeHeights(base: Float, amp: Float, k0: Int): FloatArray =
            FloatArray(25) { i ->
                val edge = kotlin.math.min(i, 24 - i) / 6f
                (base + amp * (0.35f + hash(seed, k0 + i) * 0.65f)) *
                    (0.25f + 0.75f * edge.coerceAtMost(1f))
            }
        val nearMtn = mix(c(0x4E6A5E), SNOW, if (winter) 0.32f else 0.1f)
        val farMtn = mix(c(0x7E94A4), SNOW, if (winter) 0.42f else 0.2f)
        m.ridge(0f, -205f, 560f, 90f, ridgeHeights(26f, 30f, 100), farMtn)
        m.ridge(-40f, -168f, 520f, 70f, ridgeHeights(18f, 24f, 200), nearMtn)
        m.ridge(30f, 198f, 540f, 80f, ridgeHeights(20f, 24f, 300), farMtn)
        m.ridge(-235f, 0f, 460f, 75f, ridgeHeights(18f, 22f, 400), nearMtn, yaw = 1.5708f)
        m.ridge(235f, -20f, 460f, 75f, ridgeHeights(18f, 22f, 500), farMtn, yaw = 1.5708f)
        // 山脚雾带: 淡蓝灰长条衔接远山与平原
        val mist = mix(c(0xA8BCC8), SNOW, if (winter) 0.4f else 0.15f)
        m.plane(0f, 0.012f, -150f, 520f, 26f, mist)
        m.plane(0f, 0.012f, 168f, 520f, 24f, mist)
        // 主街 (东西) + 南北大道 + 石板路质感条
        val roadCol = if (winter) mix(ROAD, SNOW, 0.35f) else ROAD
        m.plane(0f, 0.02f, 0f, 196f, MAIN_STREET_WIDTH_M, roadCol)
        m.plane(0f, 0.025f, 10f, AVENUE_WIDTH_M, 128f, roadCol)
        // 巷道网格: 东西后巷 + 南北支巷, 大地图不是一条街挤满
        m.plane(0f, 0.018f, -38f, 170f, 5f, shade(roadCol, 0.96f))
        m.plane(-38f, 0.018f, 0f, 4.6f, 84f, shade(roadCol, 0.96f))
        m.plane(38f, 0.018f, 0f, 4.6f, 84f, shade(roadCol, 0.96f))
        for (i in -13..13) m.plane(i * 7.2f, 0.055f, 0f, 6f, 9.4f, shade(roadCol, if (i % 2 == 0) 1.05f else 0.97f))
        // 路缘石条 + 街面车辙暗带, 街道边缘不再生硬切块
        m.plane(0f, 0.065f, -5.85f, 196f, 0.55f, shade(STONE, 0.94f))
        m.plane(0f, 0.065f, 5.85f, 196f, 0.55f, shade(STONE, 0.94f))
        m.plane(0f, 0.06f, -1.9f, 196f, 0.7f, shade(roadCol, 0.88f))
        m.plane(0f, 0.06f, 1.9f, 196f, 0.7f, shade(roadCol, 0.88f))
        streetDetail(m, -98f, 98f, 0f, roadCol, winter, seed)
        // 河流 (村南) + 石拱桥
        m.plane(0f, 0.0f, 54f, 320f, 13f, if (winter) mix(RIVER, SNOW, 0.4f) else RIVER)
        m.plane(0f, 0.04f, 46.9f, 320f, 1.2f, STONE)
        m.plane(0f, 0.04f, 61.1f, 320f, 1.2f, STONE)
        for (i in 0 until 9) { // 桥面弧
            val t = i / 8f; val bz = 45f + t * 18f
            val by = 0.35f + sin(t * 3.14159f) * 1.5f
            m.box(0f, by, bz, 6.4f, 0.32f, 2.5f, STONE)
            m.box(-3.0f, by + 0.5f, bz, 0.24f, 0.75f, 2.3f, shade(STONE, 0.92f))
            m.box(3.0f, by + 0.5f, bz, 0.24f, 0.75f, 2.3f, shade(STONE, 0.92f))
        }
        // 田地 (河南岸 + 村西): 田块+田埂+作物行
        var fi = 0
        for (row in 0 until 2) for (colI in 0 until 6) {
            val fx = -90f + colI * 36f; val fz = 80f + row * 26f
            val fc = if (winter) mix(FIELD_B, SNOW, 0.55f) else if ((row + colI) % 2 == 0) FIELD_A else FIELD_B
            m.plane(fx, 0.03f, fz, 33f, 23f, fc)
            // 田埂: 四边土埂条, 田块边缘有过渡不生硬
            val ridgeCol = shade(c(0x8A7A52), if (winter) 1.15f else 1f)
            m.box(fx, 0.09f, fz - 11.4f, 33f, 0.18f, 0.7f, ridgeCol)
            m.box(fx, 0.09f, fz + 11.4f, 33f, 0.18f, 0.7f, ridgeCol)
            m.box(fx - 16.4f, 0.09f, fz, 0.7f, 0.18f, 23f, ridgeCol)
            m.box(fx + 16.4f, 0.09f, fz, 0.7f, 0.18f, 23f, ridgeCol)
            if (!winter) for (r in 0 until 6)
                m.plane(fx, 0.09f, fz - 9f + r * 3.6f, 31f, 0.9f, shade(FIELD_A, 0.82f))
            fi++
        }
        for (row in 0 until 3) {
            val fz = -42f + row * 28f
            m.plane(-104f, 0.03f, fz, 34f, 24f, if (winter) mix(FIELD_B, SNOW, 0.55f) else FIELD_A)
            m.plane(104f, 0.03f, fz, 34f, 24f, if (winter) mix(FIELD_B, SNOW, 0.55f) else FIELD_B)
        }
        // 祠堂 (北中轴高地) + 广场 + 牌坊
        m.plane(0f, 0.06f, -42f, 40f, 18f, shade(STONE, 1.05f))
        // 祠堂按公共形制 (图纸地块 22x14 同口径), 登记碰撞 spec
        run {
            val pd = publicDims("ancestral_hall")
            val fw = 22f * pd[0]; val fd = 14f * pd[1]
            addBuilding(0f, -56f, fw / 2 + eaveM(3), fd / 2 + eaveM(3),
                0.36f + pd[2] + (fd / 2 + eaveM(3)) * 0.675f) {
                house(it, 0f, -56f, 0f, 3, seed + 999, winter, "ancestral_hall", fw, fd, pd[2], pd[4])
            }
            regGlow(0f, -56f, 0f, 3, seed + 999, fw, fd, pd[2])
        }
        m.box(-6f, 2.6f, -31f, 0.5f, 5.2f, 0.5f, VERMILION)
        m.box(6f, 2.6f, -31f, 0.5f, 5.2f, 0.5f, VERMILION)
        regSolid(-6f, -31f, 0f, 0.28f, 0.28f, "paifang-pillar")
        regSolid(6f, -31f, 0f, 0.28f, 0.28f, "paifang-pillar")
        m.box(0f, 5.1f, -31f, 14.5f, 0.5f, 0.6f, DARKWOOD)
        m.roof(0f, 5.45f, -31f, 15.5f, 1.9f, 0.70f, if (winter) mix(TILE, SNOW, 0.45f) else TILE, 0f, PLASTER)
        // 民居两排临主街: 北排坐北朝南(yaw0门朝南), 南排门朝北(yaw PI)
        var houses = 1
        val northX = listOf(-66f, -46f, -25f, 25f, 46f, 66f)
        val southX = listOf(-58f, -38f, -18f, 19f, 39f, 59f)
        val yardCol = if (winter) mix(ROAD, SNOW, 0.42f) else mix(ROAD, GRASS, 0.35f)
        val wealthN = listOf(1, 2, 3, 3, 2, 1); val wealthS = listOf(0, 1, 2, 2, 1, 0)
        northX.forEachIndexed { i, hx ->
            m.plane(hx, 0.035f, -21f, 17.5f, 16f, yardCol) // 院落空地(晒场/菜畦留白)
            addBuilding(hx, -24f, houseDims(wealthN[i]).first / 2 + eaveM(wealthN[i]), houseDims(wealthN[i]).second / 2 + eaveM(wealthN[i]), 0.36f + houseDims(wealthN[i]).third + 2.4f) { house(it, hx, -24f, 0f, wealthN[i], seed + i * 17, winter) }; regGlow(hx, -24f, 0f, wealthN[i], seed + i * 17); houses++
            m.plane(hx, 0.04f, -9.5f, 3f, 9f, roadCol) // 门前石板路连街
        }
        southX.forEachIndexed { i, hx ->
            m.plane(hx, 0.035f, 23f, 17.5f, 16f, yardCol)
            addBuilding(hx, 26f, houseDims(wealthS[i]).first / 2 + eaveM(wealthS[i]), houseDims(wealthS[i]).second / 2 + eaveM(wealthS[i]), 0.36f + houseDims(wealthS[i]).third + 2.4f) { house(it, hx, 26f, 3.14159f, wealthS[i], seed + 300 + i * 19, winter) }; regGlow(hx, 26f, 3.14159f, wealthS[i], seed + 300 + i * 19); houses++
            m.plane(hx, 0.04f, 10.5f, 3f, 9f, roadCol)
        }
        // 村边赤贫棚屋 + 井台大树
        addBuilding(-84f, 17f, houseDims(0).first / 2 + eaveM(0), houseDims(0).second / 2 + eaveM(0), 0.36f + houseDims(0).third + 1.6f) { house(it, -84f, 17f, 0.4f, 0, seed + 777, winter) }; regGlow(-84f, 17f, 0.4f, 0, seed + 777); houses++
        addBuilding(85f, -17f, houseDims(0).first / 2 + eaveM(0), houseDims(0).second / 2 + eaveM(0), 0.36f + houseDims(0).third + 1.6f) { house(it, 85f, -17f, -0.3f, 0, seed + 778, winter) }; regGlow(85f, -17f, -0.3f, 0, seed + 778); houses++
        m.plane(-13f, 0.04f, 11f, 9f, 8f, shade(STONE, 1.03f)) // 井台空地
        m.cylinder(-13f, 0f, 11f, 0.9f, 1.0f, 0.95f, STONE, 10) // 井
        m.cylinder(-13f, 0.8f, 11f, 0.72f, 0.72f, 0.12f, DARK, 10)
        regSolid(-13f, 11f, 0f, 0.95f, 0.95f, "well")
        // 城门楼: 南北大道村口 (桥北), 大道穿拱门入村
        addBuilding(0f, 38f, 6.5f, 3.2f, 9.4f) { gateTower(it, 0f, 38f, winter) }
        regGateSolids(0f, 38f)
        // 集市 (主街东段两侧摊位) —— 周掌柜所在集市实体
        var stalls = 0
        m.plane(50f, 0.032f, 0f, 66f, 25f, yardCol) // 集市广场空地, 摊位不挤街道
        for (tx in 0 until 11) for (tz in 0 until 4) // 广场石板拼缝色差
            m.plane(20f + tx * 6f, 0.045f, -9.4f + tz * 6.25f, 5.7f, 5.95f,
                shade(yardCol, if ((tx + tz) % 2 == 0) 1.04f else 0.96f))
        for (i in 0 until 5) {
            stall(m, 28f + i * 10.5f, -9f, 0f, seed + 500 + i, winter); regStallLantern(28f + i * 10.5f, -9f, 0f); regSolid(28f + i * 10.5f, -9f, 0f, 1.35f, 0.65f, "stall"); stalls++
            stall(m, 33f + i * 10.5f, 9f, 3.14159f, seed + 600 + i, winter); regStallLantern(33f + i * 10.5f, 9f, 3.14159f); regSolid(33f + i * 10.5f, 9f, 3.14159f, 1.35f, 0.65f, "stall"); stalls++
        }
        // 一条街做满: 西段主街两侧 8 家参数化店面 (药铺/面摊/茶棚/杂货/
        // 铁匠/客栈/布庄/花摊), 店前货架招牌绿植桌椅货箱全满, 通道留中街。
        var shopfronts = 0; var densityProps = 0
        val shopKinds = listOf(0, 1, 2, 3, 4, 5, 6, 7)
        for (i in 0 until 4) {
            densityProps += shopfront(m, -64f + i * 15f, -10.5f, 0f, seed + 2000 + i, winter, shopKinds[i])
            regShopLanterns(-64f + i * 15f, -10.5f, 0f); regShopSolids(-64f + i * 15f, -10.5f, 0f); shopfronts++
            densityProps += shopfront(m, -56f + i * 15f, 10.5f, 3.14159f, seed + 2100 + i, winter, shopKinds[i + 4])
            regShopLanterns(-56f + i * 15f, 10.5f, 3.14159f); regShopSolids(-56f + i * 15f, 10.5f, 3.14159f); shopfronts++
        }
        // 街边花坛绿植带: 主街两侧每 11m 一段 (避开南北大道与集市摊位区)
        for (i in -7..7) {
            if (i == 0) continue
            val px = i * 11f + 3f
            if (px > 18f) continue // 东段集市已有摊位密度
            densityProps += planterStrip(m, px, -6.9f, seed + 2200 + i, winter)
            if (kotlin.math.abs(px + 13f) > 6f) // 避井台
                densityProps += planterStrip(m, px + 5f, 6.9f, seed + 2300 + i, winter)
        }
        // 灯笼杆 (主街, 落地杆不悬空)
        for (i in -4..4) {
            if (i == 0) continue
            val lx = i * 17f
            m.cylinder(lx, 0f, -6.8f, 0.07f, 0.09f, 3.6f, DARKWOOD, 6)
            m.box(lx, 3.35f, -6.35f, 0.09f, 0.09f, 0.9f, DARKWOOD)
            m.sphere(lx, 3.02f, -5.98f, 0.27f, c(0xFF7A4D), 7, 4); regLantern(lx, 3.02f, -5.98f)
        }
        // 街道杂物/家具物件: 货车/木桶/竹筐/柴堆/水缸/长凳/石磨 (细节落地)
        for (i in 0 until 14) {
            val cx2 = -78f + hash(seed, 9000 + i) * 156f
            val cz2 = if (i % 2 == 0) -7.6f else 7.6f
            if (kotlin.math.abs(cx2) < 7f) continue
            when (i % 5) {
                0 -> { // 木桶双联
                    m.cylinder(cx2, 0f, cz2, 0.34f, 0.30f, 0.72f, WOOD, 10)
                    m.cylinder(cx2, 0.3f, cz2, 0.355f, 0.355f, 0.07f, DARKWOOD, 10)
                    m.cylinder(cx2 + 0.75f, 0f, cz2 + 0.2f, 0.30f, 0.27f, 0.62f, shade(WOOD, 0.92f), 10)
                }
                1 -> { // 竹筐 + 菜蔬
                    m.cylinder(cx2, 0f, cz2, 0.46f, 0.36f, 0.42f, c(0xB09A68), 10)
                    m.sphere(cx2, 0.48f, cz2, 0.36f, c(0x6FA843), 7, 5, scaleY = 0.55f)
                }
                2 -> { // 柴堆: 横木叠放
                    for (r in 0 until 3) for (k in 0 until 3 - r)
                        m.cylinderBetween(cx2 - 0.7f, 0.16f + r * 0.27f, cz2 + (k - 1) * 0.3f + r * 0.14f,
                            cx2 + 0.7f, 0.16f + r * 0.27f, cz2 + (k - 1) * 0.3f + r * 0.14f,
                            0.13f, 0.13f, shade(TRUNK, 0.95f + r * 0.06f), 7)
                }
                3 -> { // 水缸
                    m.sphere(cx2, 0.42f, cz2, 0.46f, shade(BRICK, 0.92f), 9, 6, scaleY = 0.9f)
                    m.cylinder(cx2, 0.8f, cz2, 0.34f, 0.34f, 0.06f, c(0x4E96A8), 10)
                }
                else -> { // 长凳 + 方桌
                    m.box(cx2, 0.46f, cz2, 1.7f, 0.09f, 0.42f, WOOD)
                    m.box(cx2 - 0.7f, 0.22f, cz2, 0.12f, 0.44f, 0.36f, DARKWOOD)
                    m.box(cx2 + 0.7f, 0.22f, cz2, 0.12f, 0.44f, 0.36f, DARKWOOD)
                    m.box(cx2 + 1.6f, 0.74f, cz2, 1.05f, 0.08f, 1.05f, shade(WOOD, 1.05f))
                    for (dx in listOf(-0.42f, 0.42f)) for (dz in listOf(-0.42f, 0.42f))
                        m.box(cx2 + 1.6f + dx, 0.36f, cz2 + dz, 0.1f, 0.72f, 0.1f, DARKWOOD)
                }
            }
        }
        // 独轮货车 (集市口): 车板+大轮+货箱+推把
        run {
            val cx2 = 16f; val cz2 = -7.8f
            m.box(cx2, 0.78f, cz2, 2.3f, 0.12f, 1.25f, WOOD)
            m.cylinderBetween(cx2, 0.12f, cz2 - 0.09f, cx2, 0.12f, cz2 + 0.09f, 0.55f, 0.55f, DARKWOOD, 12)
            m.box(cx2 - 0.5f, 1.18f, cz2, 1.1f, 0.68f, 1.0f, c(0xB09A68))
            m.sphere(cx2 + 0.62f, 1.12f, cz2, 0.42f, c(0xC8B088), 8, 6, scaleY = 0.8f)
            m.cylinderBetween(cx2 - 1.1f, 0.78f, cz2 - 0.45f, cx2 - 2.1f, 0.35f, cz2 - 0.55f, 0.05f, 0.05f, WOOD, 6)
            m.cylinderBetween(cx2 - 1.1f, 0.78f, cz2 + 0.45f, cx2 - 2.1f, 0.35f, cz2 + 0.55f, 0.05f, 0.05f, WOOD, 6)
        }
        // D5 植被工具散布: 草簇/花丛/芦苇/灌木/树木分层, 密度按地貌分区
        // (林地/河岸/路边/院落/田埂/空地) x 湿度(距河) x 季节, 排除街道/
        // 店面/摊位/民居/祠堂/城门/井台/桥面, 不挡门不压房不堵村口。
        // 树/灌木静态合并进基础层(+0 draw), 草/花/芦苇分4桶风吹层(+<=4)。
        val vegZones = listOf(
            VegetationGen.Zone(VegetationGen.ZoneKind.FOREST, 0f, -71f, 105f, 14f, density = 1.25f),
            VegetationGen.Zone(VegetationGen.ZoneKind.RIVERBANK, 0f, 43.5f, 105f, 3.0f),
            VegetationGen.Zone(VegetationGen.ZoneKind.ROADSIDE, 0f, -8.8f, 95f, 1.7f),
            VegetationGen.Zone(VegetationGen.ZoneKind.ROADSIDE, 0f, 8.8f, 95f, 1.7f),
            VegetationGen.Zone(VegetationGen.ZoneKind.YARD, 0f, -16.5f, 82f, 3.2f),
            VegetationGen.Zone(VegetationGen.ZoneKind.YARD, 0f, 17.5f, 82f, 3.5f),
            VegetationGen.Zone(VegetationGen.ZoneKind.FIELD_EDGE, 0f, 66f, 100f, 2.6f),
            VegetationGen.Zone(VegetationGen.ZoneKind.OPEN, -90f, -2f, 13f, 36f),
            VegetationGen.Zone(VegetationGen.ZoneKind.OPEN, 90f, -2f, 13f, 36f)
        )
        val vegExclusions = ArrayList<VegetationGen.Exclusion>()
        vegExclusions.add(VegetationGen.Exclusion(0f, 0f, 5.5f, 66f))      // 南北大道
        vegExclusions.add(VegetationGen.Exclusion(50f, 0f, 34f, 12.5f))    // 集市摊位区
        vegExclusions.add(VegetationGen.Exclusion(-42f, -10.5f, 30f, 3.6f)) // 北排店面
        vegExclusions.add(VegetationGen.Exclusion(-34f, 10.5f, 30f, 3.6f))  // 南排店面
        vegExclusions.add(VegetationGen.Exclusion(0f, -49f, 21f, 16f))     // 祠堂+广场
        vegExclusions.add(VegetationGen.Exclusion(0f, 38f, 8.5f, 4.5f))    // 城门楼
        vegExclusions.add(VegetationGen.Exclusion(-13f, 11f, 5.5f, 5f))    // 井台
        vegExclusions.add(VegetationGen.Exclusion(0f, 54f, 5f, 10f))       // 石拱桥
        for (hx in northX) vegExclusions.add(VegetationGen.Exclusion(hx, -24f, 7.5f, 6.5f))
        for (hx in southX) vegExclusions.add(VegetationGen.Exclusion(hx, 26f, 7.5f, 6.5f))
        val vegPal = VegetationGen.paletteFor(season, snowCover)
        // 场景逻辑登记（v14）：路网有来去/渠沿田边/灌木只在边界，
        // 遮荫+湿度+踩踏三因子决定草密度草高与物种落点（SceneLogic）。
        val ecology = SceneLogic.Ecology(
            paths = listOf(
                SceneLogic.PathSeg(-98f, 0f, 98f, 0f, width = 9.4f),      // 主街
                SceneLogic.PathSeg(0f, -66f, 0f, 44f, width = 5.5f),      // 南北大道
                SceneLogic.PathSeg(0f, 44f, 0f, 52f, width = 5.5f, muddy = true), // 近河低洼泥泞段
                SceneLogic.PathSeg(24f, 8f, 24f, 68f, width = 2.2f)       // 支路过渠进田
            ),
            canals = listOf(
                SceneLogic.CanalSeg(-100f, 62.5f, 100f, 62.5f)            // 田边水渠
            ),
            boundaries = listOf(
                SceneLogic.BoundarySeg(-100f, 66f, 100f, 66f),            // 田埂
                SceneLogic.BoundarySeg(-105f, -57f, 105f, -57f),          // 林缘
                SceneLogic.BoundarySeg(-82f, -13.3f, 82f, -13.3f),        // 北院墙根
                SceneLogic.BoundarySeg(-82f, 14f, 82f, 14f)               // 南院墙根
            ))
        val veg = VegetationGen.scatter(seed, vegZones, vegExclusions, season,
            riverZ = 54f, ecology = ecology)
        val vegStaticBefore = m.triangles
        VegetationGen.emitStatic(m, veg, vegPal, season, feed)
        // 石板只铺过渠三块+泥泞段步幅交错，其余踩实土路（v14 踩踏逻辑）
        for (slab in SceneLogic.slabs(ecology, seed)) {
            m.box(slab.x, 0.045f, slab.z, 0.62f * slab.scale, 0.09f,
                0.48f * slab.scale, shade(STONE, 0.92f), yaw = slab.yaw)
        }
        val vegWindMeshes = VegetationGen.emitWindLayers(veg, vegPal)
        val vegLayers = vegWindMeshes.map { toGlb(it) }
        val vegStats = VegetationGen.stats(veg,
            m.triangles - vegStaticBefore, vegWindMeshes.sumOf { it.triangles })
        val trees = vegStats.trees
        val glb = toGlb(m)
        val totalTris = m.triangles + buildings.sumOf { it.triangles } +
            vegStats.windTriangles
        val totalBytes = glb.size + buildings.sumOf { it.opaque.size } +
            vegLayers.sumOf { it.size }
        return VillageParts(glb, buildings,
            Layout(houses, stalls, trees, totalTris, totalBytes,
                shopfronts = shopfronts, densityProps = densityProps,
                vegGrass = vegStats.grass, vegFlowers = vegStats.flowers,
                vegReeds = vegStats.reeds, vegShrubs = vegStats.shrubs),
            vegetationLayers = vegLayers, glowSources = glow,
            houseSpecs = houseSpecs, solidBoxes = solidBoxes).also {
            lastHouseSpecs = it.houseSpecs; lastSolidBoxes = it.solidBoxes }
    }

    /** 兼容旧调用: 图纸版只回基础层 GLB + 布局统计。 */
    fun buildVillage(plan: SettlementPlanV1, winter: Boolean): Pair<ByteArray, Layout> {
        val parts = buildVillageParts(plan, winter)
        return parts.base to parts.layout
    }

    /**
     * SettlementPlanV1 图纸消费（生产方式整改 P4）：建筑/道路/公共/生产/水系/
     * 植被全部按图纸米制坐标落位（x 东、z=-y 南），不再硬编码户位。
     * 入口先全量校验（临街/路网连通/入户路/建筑压路/比例/收入带），
     * 带病图纸直接抛错，禁止把生成器缺陷画进世界。真实米制 1m=1m 不硬缩；
     * 超出 150x126 归一化世界时由 alignmentReport 报告，几何仍按真实尺度。
     */
    fun buildVillageParts(plan: SettlementPlanV1, winter: Boolean): VillageParts =
        buildVillageParts(plan,
            if (winter) VegetationGen.Season.WINTER else VegetationGen.Season.SUMMER, winter)

    fun buildVillageParts(plan: SettlementPlanV1, season: VegetationGen.Season,
                          snowCover: Boolean,
                          feed: PlantFeed.Feed? = null): VillageParts {
        val winter = snowCover || season == VegetationGen.Season.WINTER
        val errors = SettlementBlueprint.validate(plan)
        require(errors.isEmpty()) {
            "SettlementPlanV1 图纸校验失败(${errors.size}项): ${errors.take(8).joinToString("; ")}"
        }
        val seed = plan.seed
        val layout = SettlementBlueprint.layout(plan) // identity 真实米制
        val m = Mesh()
        val buildings = ArrayList<BuildingPart>()
        val glow = ArrayList<NightGlow.GlowSource>()
        fun regGlow(cx: Float, cz: Float, yaw: Float, wealth: Int, seed: Int,
                    footW: Float = 0f, footD: Float = 0f, floorH: Float = 0f) {
            glow += NightGlow.houseSources(glow.size, glow.size, cx, cz, yaw, wealth, seed,
                footW, footD, floorH)
        }
        // 公共灯笼登记 (L17 三表删): 与灯笼壳几何同位同源生成, 禁硬编码坐标表。
        fun regLantern(x: Float, y: Float, z: Float) {
            glow += NightGlow.GlowSource(glow.size, x, y, z,
                NightGlow.GlowKind.LANTERN, seed = glow.size)
        }
        fun regShopLanterns(cx: Float, cz: Float, yaw: Float) {
            for (sx in listOf(-2.35f, 2.35f)) { // shopfront L(sx,0.85) y2.36 灯笼壳
                val co = cos(yaw); val si = sin(yaw)
                regLantern(cx + sx * co + 0.85f * si, 2.36f, cz - sx * si + 0.85f * co)
            }
        }
        fun regStallLantern(cx: Float, cz: Float, yaw: Float) {
            val co = cos(yaw); val si = sin(yaw) // stall L(1.3,0.8) y2.18 棚角灯笼壳
            regLantern(cx + 1.3f * co + 0.8f * si, 2.18f, cz - 1.3f * si + 0.8f * co)
        }
        val houseSpecs = ArrayList<Interior.HouseSpec>()
        // building-fix-1422: 实心实体碰撞登记 (与几何同位同源, 禁另抄坐标表)
        val solidBoxes = ArrayList<Interior.SolidBox>()
        fun regSolid(cx: Float, cz: Float, yaw: Float, halfW: Float, halfD: Float, kind: String) {
            solidBoxes.add(Interior.SolidBox(cx, cz, yaw, halfW, halfD, kind))
        }
        fun regSolidLocal(cx: Float, cz: Float, yaw: Float, lx: Float, lz: Float,
                          halfW: Float, halfD: Float, kind: String) {
            val co = cos(yaw); val si = sin(yaw)
            regSolid(cx + lx * co + lz * si, cz - lx * si + lz * co, yaw, halfW, halfD, kind)
        }
        fun regShopSolids(cx: Float, cz: Float, yaw: Float) {
            // shopfront 柜台(lz0.9)+货架(lz-0.55)连成实心块, 店前桌椅另盒;
            // 柜台前 lz>1.45 仍可站立交易, 不封街。
            regSolidLocal(cx, cz, yaw, 0f, 0.2f, 2.45f, 1.25f, "shopfront")
            regSolidLocal(cx, cz, yaw, -1.55f, 2.35f, 0.6f, 0.6f, "shop-table")
            regSolidLocal(cx, cz, yaw, 2.2f, 2.35f, 0.85f, 0.55f, "shop-crates")
        }
        fun regGateSolids(cx: Float, cz: Float) {
            // gateTower 石墩/翼墙实心, 中央拱门通道 (|x|<1.6) 放行
            regSolid(cx - 3.1f, cz, 0f, 1.5f, 2.3f, "gate-pier")
            regSolid(cx + 3.1f, cz, 0f, 1.5f, 2.3f, "gate-pier")
            regSolid(cx - 6.3f, cz, 0f, 1.7f, 0.25f, "gate-wing")
            regSolid(cx + 6.3f, cz, 0f, 1.7f, 0.25f, "gate-wing")
        }
        fun addBuilding(cx: Float, cz: Float, halfW: Float, halfD: Float, heightM: Float,
                        build: (Mesh) -> Any) {
            val bm = Mesh(); val built = build(bm)
            if (built is Interior.HouseSpec) houseSpecs.add(built)
            buildings.add(BuildingPart(buildings.size, cx, cz, halfW, halfD, heightM,
                toGlb(bm), toGlb(bm, alpha = 0.32f), bm.triangles))
        }
        val ground = if (winter) mix(GRASS, SNOW, 0.62f) else GRASS
        val roadCol = if (winter) mix(ROAD, SNOW, 0.35f) else ROAD
        val yardCol = if (winter) mix(ROAD, SNOW, 0.42f) else mix(ROAD, GRASS, 0.35f)
        // 大地 + 远山（与种子版同基底，图纸只定聚落布局）
        addTerrain(m, seed, winter) // 线17: 真高度场替代平面大地
        fun ridgeHeights(base: Float, amp: Float, k0: Int): FloatArray =
            FloatArray(25) { i ->
                val edge = kotlin.math.min(i, 24 - i) / 6f
                (base + amp * (0.35f + hash(seed, k0 + i) * 0.65f)) *
                    (0.25f + 0.75f * edge.coerceAtMost(1f))
            }
        val nearMtn = mix(c(0x4E6A5E), SNOW, if (winter) 0.32f else 0.1f)
        val farMtn = mix(c(0x7E94A4), SNOW, if (winter) 0.42f else 0.2f)
        m.ridge(0f, -205f, 560f, 90f, ridgeHeights(26f, 30f, 100), farMtn)
        m.ridge(-40f, -168f, 520f, 70f, ridgeHeights(18f, 24f, 200), nearMtn)
        m.ridge(30f, 198f, 540f, 80f, ridgeHeights(20f, 24f, 300), farMtn)
        m.ridge(-235f, 0f, 460f, 75f, ridgeHeights(18f, 22f, 400), nearMtn, yaw = 1.5708f)
        m.ridge(235f, -20f, 460f, 75f, ridgeHeights(18f, 22f, 500), farMtn, yaw = 1.5708f)
        // 草地色调分层 + 山脚雾带（与种子版同基底，避开图纸街道/河道）
        val riverZ0 = layout.water.riverZ.toFloat()
        for (gx in -5..5) for (gz in -3..3) {
            val px = gx * 26f + (hash(seed, 3000 + gx * 31 + gz) - 0.5f) * 8f
            val pz = gz * 24f + (hash(seed, 3100 + gx * 31 + gz) - 0.5f) * 8f
            if (kotlin.math.abs(pz) < 9f || kotlin.math.abs(px) < 8f) continue
            if (kotlin.math.abs(pz - riverZ0) < 12f) continue
            val tone = 0.9f + hash(seed, 3200 + gx * 31 + gz) * 0.22f
            val patch = if (winter) shade(ground, tone)
                else mix(shade(GRASS, tone), FIELD_A, hash(seed, 3300 + gx + gz) * 0.35f)
            m.plane(px, -0.045f, pz, 24f, 22f, patch)
        }
        val mist = mix(c(0xA8BCC8), SNOW, if (winter) 0.4f else 0.15f)
        m.plane(0f, 0.012f, -150f, 520f, 26f, mist)
        m.plane(0f, 0.012f, 168f, 520f, 24f, mist)
        // 道路：按图纸折线逐段落面（段长/朝向由图纸点位算，不硬编码街位）
        for (road in layout.roads) {
            for (k in 0 until road.pointsXZ.size - 1) {
                val (ax, az) = road.pointsXZ[k]; val (bx, bz) = road.pointsXZ[k + 1]
                val dx = (bx - ax).toFloat(); val dz = (bz - az).toFloat()
                val len = sqrt(dx * dx + dz * dz)
                if (len < 0.01f) continue
                val yaw = kotlin.math.atan2(dz, dx)
                m.plane(((ax + bx) / 2).toFloat(), 0.02f, ((az + bz) / 2).toFloat(),
                    len + road.widthM.toFloat() * 0.5f, road.widthM.toFloat(), roadCol, yaw = -yaw)
            }
        }
        // 一条街密度（图纸主街驱动）：石板拼缝/路缘石/车辙 + 西段 8 家
        // 参数化店面 + 花坛绿植带 + 灯笼杆 + 街面物件 + 独轮货车。
        // 切图纸不丢街面密度；东段留给图纸集市，通道留中街。
        var shopfronts = 0; var densityProps = 0
        val mainRoad = layout.roads.firstOrNull { it.id == "main_street" }
        if (mainRoad != null && mainRoad.pointsXZ.size >= 2) {
            val (ax, az) = mainRoad.pointsXZ.first()
            val (bx, bz) = mainRoad.pointsXZ.last()
            if (kotlin.math.abs(bz - az) < 0.01 && bx - ax >= 120.0) {
                val streetZ = az.toFloat()
                val x0 = ax.toFloat(); val x1 = bx.toFloat()
                for (i in -13..13) {
                    val sx = i * 7.2f
                    if (sx < x0 + 4f || sx > x1 - 4f) continue
                    m.plane(sx, 0.055f, streetZ, 6f, 9.4f,
                        shade(roadCol, if (i % 2 == 0) 1.05f else 0.97f))
                }
                m.plane((x0 + x1) / 2, 0.065f, streetZ - 5.85f, x1 - x0, 0.55f, shade(STONE, 0.94f))
                m.plane((x0 + x1) / 2, 0.065f, streetZ + 5.85f, x1 - x0, 0.55f, shade(STONE, 0.94f))
                m.plane((x0 + x1) / 2, 0.06f, streetZ - 1.9f, x1 - x0, 0.7f, shade(roadCol, 0.88f))
                m.plane((x0 + x1) / 2, 0.06f, streetZ + 1.9f, x1 - x0, 0.7f, shade(roadCol, 0.88f))
                streetDetail(m, x0, x1, streetZ, roadCol, winter, seed)
                val shopKinds = listOf(0, 1, 2, 3, 4, 5, 6, 7)
                for (i in 0 until 4) {
                    densityProps += shopfront(m, -64f + i * 15f, streetZ - 10.5f, 0f,
                        seed + 2000 + i, winter, shopKinds[i])
                    regShopLanterns(-64f + i * 15f, streetZ - 10.5f, 0f)
                    regShopSolids(-64f + i * 15f, streetZ - 10.5f, 0f); shopfronts++
                    densityProps += shopfront(m, -56f + i * 15f, streetZ + 10.5f, 3.14159f,
                        seed + 2100 + i, winter, shopKinds[i + 4])
                    regShopLanterns(-56f + i * 15f, streetZ + 10.5f, 3.14159f)
                    regShopSolids(-56f + i * 15f, streetZ + 10.5f, 3.14159f); shopfronts++
                }
                for (i in -4..4) {
                    if (i == 0) continue
                    val lx = i * 17f
                    m.cylinder(lx, 0f, streetZ - 6.8f, 0.07f, 0.09f, 3.6f, DARKWOOD, 6)
                    m.box(lx, 3.35f, streetZ - 6.35f, 0.09f, 0.09f, 0.9f, DARKWOOD)
                    m.sphere(lx, 3.02f, streetZ - 5.98f, 0.27f, c(0xFF7A4D), 7, 4)
                    regLantern(lx, 3.02f, streetZ - 5.98f)
                    densityProps++
                }
                // 街面物件：木桶/竹筐/柴堆/水缸/长凳方桌（避集市与大道）
                for (i in 0 until 8) {
                    val cx2 = -78f + hash(seed, 9000 + i) * 92f
                    val cz2 = streetZ + if (i % 2 == 0) -7.6f else 7.6f
                    if (kotlin.math.abs(cx2) < 7f) continue
                    when (i % 5) {
                        0 -> {
                            m.cylinder(cx2, 0f, cz2, 0.34f, 0.30f, 0.72f, WOOD, 10)
                            m.cylinder(cx2, 0.3f, cz2, 0.355f, 0.355f, 0.07f, DARKWOOD, 10)
                            m.cylinder(cx2 + 0.75f, 0f, cz2 + 0.2f, 0.30f, 0.27f, 0.62f, shade(WOOD, 0.92f), 10)
                        }
                        1 -> {
                            m.cylinder(cx2, 0f, cz2, 0.46f, 0.36f, 0.42f, THATCH, 10)
                            m.sphere(cx2, 0.48f, cz2, 0.36f, GRASS, 7, 5, scaleY = 0.55f)
                        }
                        2 -> for (r in 0 until 3) for (k in 0 until 3 - r)
                            m.cylinderBetween(cx2 - 0.7f, 0.16f + r * 0.27f, cz2 + (k - 1) * 0.3f + r * 0.14f,
                                cx2 + 0.7f, 0.16f + r * 0.27f, cz2 + (k - 1) * 0.3f + r * 0.14f,
                                0.13f, 0.13f, shade(TRUNK, 0.95f + r * 0.06f), 7)
                        3 -> {
                            m.sphere(cx2, 0.42f, cz2, 0.46f, shade(BRICK, 0.92f), 9, 6, scaleY = 0.9f)
                            m.cylinder(cx2, 0.8f, cz2, 0.34f, 0.34f, 0.06f, RIVER, 10)
                        }
                        else -> {
                            m.box(cx2, 0.46f, cz2, 1.7f, 0.09f, 0.42f, WOOD)
                            m.box(cx2 - 0.7f, 0.22f, cz2, 0.12f, 0.44f, 0.36f, DARKWOOD)
                            m.box(cx2 + 0.7f, 0.22f, cz2, 0.12f, 0.44f, 0.36f, DARKWOOD)
                            m.box(cx2 + 1.6f, 0.74f, cz2, 1.05f, 0.08f, 1.05f, shade(WOOD, 1.05f))
                        }
                    }
                    densityProps++
                }
                // 独轮货车（集市口西侧）
                run {
                    val cx2 = 16f; val cz2 = streetZ - 7.8f
                    m.box(cx2, 0.78f, cz2, 2.3f, 0.12f, 1.25f, WOOD)
                    m.cylinderBetween(cx2, 0.12f, cz2 - 0.09f, cx2, 0.12f, cz2 + 0.09f, 0.55f, 0.55f, DARKWOOD, 12)
                    m.box(cx2 - 0.5f, 1.18f, cz2, 1.1f, 0.68f, 1.0f, THATCH)
                    m.sphere(cx2 + 0.62f, 1.12f, cz2, 0.42f, c(0xC8B088), 8, 6, scaleY = 0.8f)
                    densityProps++
                }
            }
        }
        // 河流：图纸 river_y/width（z=-river_y，村南）
        val riverZ = layout.water.riverZ.toFloat(); val riverW = layout.water.widthM.toFloat()
        m.plane(0f, 0.0f, riverZ, 340f, riverW, if (winter) mix(RIVER, SNOW, 0.4f) else RIVER)
        m.plane(0f, 0.04f, riverZ - riverW / 2 - 0.6f, 340f, 1.2f, STONE)
        m.plane(0f, 0.04f, riverZ + riverW / 2 + 0.6f, 340f, 1.2f, STONE)
        // 生产设施：田地按图纸落面 + 田埂四边 + 作物行（不生硬切块）
        for ((i, f) in layout.productionFacilities.withIndex()) {
            val fc = if (winter) mix(FIELD_B, SNOW, 0.55f)
                     else if (i % 2 == 0) FIELD_A else FIELD_B
            val fx = f.worldX.toFloat(); val fz = f.worldZ.toFloat()
            val fw = f.widthM.toFloat(); val fd = f.depthM.toFloat()
            m.plane(fx, 0.03f, fz, fw, fd, fc)
            val ridgeCol = shade(c(0x8A7A52), if (winter) 1.15f else 1f)
            m.box(fx, 0.09f, fz - fd / 2 + 0.35f, fw, 0.18f, 0.7f, ridgeCol)
            m.box(fx, 0.09f, fz + fd / 2 - 0.35f, fw, 0.18f, 0.7f, ridgeCol)
            m.box(fx - fw / 2 + 0.35f, 0.09f, fz, 0.7f, 0.18f, fd, ridgeCol)
            m.box(fx + fw / 2 - 0.35f, 0.09f, fz, 0.7f, 0.18f, fd, ridgeCol)
            if (!winter) {
                var ry = fz - fd / 2 + 2.4f
                while (ry < fz + fd / 2 - 1.5f) {
                    m.plane(fx, 0.09f, ry, fw - 3f, 0.9f, shade(FIELD_A, 0.82f))
                    ry += 3.6f
                }
            }
        }
        // 公共设施：祠堂独立建筑部件（遮挡半透明），广场/集市落面+摊位，井/牌坊/桥实体
        var houses = 0; var stalls = 0
        for (pub in layout.publicBuildings) {
            val cx = pub.worldX.toFloat(); val cz = pub.worldZ.toFloat()
            when (pub.kind) {
                "ancestral_hall" -> {
                    m.plane(cx, 0.06f, cz + 14f, 40f, 18f, shade(STONE, 1.05f))
                    // 足迹照图纸地块收分 (旧版 wealth3 民居 10.8x7 塞进
                    // 22x14 地块, AABB 按地块与实体对不上); spec 登记碰撞。
                    val pd = publicDims(pub.kind)
                    val fw = pub.halfWidthM.toFloat() * 2 * pd[0]
                    val fd = pub.halfDepthM.toFloat() * 2 * pd[1]
                    addBuilding(cx, cz, fw / 2 + eaveM(3), fd / 2 + eaveM(3),
                        0.36f + pd[2] + (fd / 2 + eaveM(3)) * 0.675f) {
                        house(it, cx, cz, 0f, 3, seed + 999, winter, pub.kind, fw, fd, pd[2], pd[4])
                    }
                    regGlow(cx, cz, 0f, 3, seed + 999, fw, fd, pd[2]); houses++
                }
                "plaza" -> m.plane(cx, 0.05f, cz, pub.halfWidthM.toFloat() * 2,
                    pub.halfDepthM.toFloat() * 2, shade(STONE, 1.03f))
                "market" -> {
                    m.plane(cx, 0.045f, cz, pub.halfWidthM.toFloat() * 2,
                        pub.halfDepthM.toFloat() * 2, yardCol)
                    val n = maxOf(2, (pub.halfWidthM / 5).toInt())
                    for (i in 0 until n) {
                        val sx = cx - pub.halfWidthM.toFloat() + 5f + i * 10f
                        stall(m, sx, cz - 3f, 0f, seed + 500 + i, winter)
                        regStallLantern(sx, cz - 3f, 0f)
                        regSolid(sx, cz - 3f, 0f, 1.35f, 0.65f, "stall"); stalls++
                        stall(m, sx + 4f, cz + 4f, 3.14159f, seed + 600 + i, winter)
                        regStallLantern(sx + 4f, cz + 4f, 3.14159f)
                        regSolid(sx + 4f, cz + 4f, 3.14159f, 1.35f, 0.65f, "stall"); stalls++
                    }
                }
                "well" -> {
                    m.plane(cx, 0.04f, cz, 9f, 8f, shade(STONE, 1.03f))
                    m.cylinder(cx, 0f, cz, 0.9f, 1.0f, 0.95f, STONE, 10)
                    m.cylinder(cx, 0.8f, cz, 0.72f, 0.72f, 0.12f, DARK, 10)
                    regSolid(cx, cz, 0f, 0.95f, 0.95f, "well")
                }
                "paifang" -> {
                    m.box(cx - 5f, 2.6f, cz, 0.5f, 5.2f, 0.5f, VERMILION)
                    m.box(cx + 5f, 2.6f, cz, 0.5f, 5.2f, 0.5f, VERMILION)
                    regSolid(cx - 5f, cz, 0f, 0.28f, 0.28f, "paifang-pillar")
                    regSolid(cx + 5f, cz, 0f, 0.28f, 0.28f, "paifang-pillar")
                    m.box(cx, 5.1f, cz, 12.5f, 0.5f, 0.6f, DARKWOOD)
                    m.roof(cx, 5.45f, cz, 13.5f, 1.9f, 0.70f,
                        if (winter) mix(TILE, SNOW, 0.45f) else TILE, 0f, PLASTER)
                }
                "bridge" -> for (i in 0 until 9) {
                    val t = i / 8f; val bz = cz - 8f + t * 16f
                    val by = 0.35f + sin(t * 3.14159f) * 1.5f
                    m.box(cx, by, bz, 6.4f, 0.32f, 2.2f, STONE)
                    m.box(cx - 3.0f, by + 0.5f, bz, 0.24f, 0.75f, 2.1f, shade(STONE, 0.92f))
                    m.box(cx + 3.0f, by + 0.5f, bz, 0.24f, 0.75f, 2.1f, shade(STONE, 0.92f))
                }
                "gate_tower" -> {
                    addBuilding(cx, cz, pub.halfWidthM.toFloat(), pub.halfDepthM.toFloat(),
                        9.4f) { gateTower(it, cx, cz, winter) }
                    regGateSolids(cx, cz); houses++
                }
                // 私塾/医馆/铁匠铺等公共建筑 (building-fix-1422 根因修复):
                // 旧版 house(m,...) 直落基础层且返回值 HouseSpec 被丢弃,
                // houseSpecs 无登记 -> Interior 碰撞永不命中, 整栋穿墙;
                // 且一律 wealth2 民居形制/家具、无牌匾幌子、门向写死朝南
                // (铁匠铺在村南门背街)。现走 addBuilding 独立部件:
                // spec 登记碰撞+门洞、遮挡淡出、足迹照图纸、门朝主街。
                else -> {
                    val pd = publicDims(pub.kind)
                    val fw = pub.halfWidthM.toFloat() * 2 * pd[0]
                    val fd = pub.halfDepthM.toFloat() * 2 * pd[1]
                    val wealth = pd[3].toInt()
                    val doorYaw = if (cz > 0f) 3.14159f else 0f // 村南门朝北临街
                    val tanS = kotlin.math.tan(
                        Math.toRadians(tierSlopeDeg(wealth, pub.kind).toDouble())).toFloat()
                    addBuilding(cx, cz, fw / 2 + eaveM(wealth), fd / 2 + eaveM(wealth),
                        0.36f + pd[2] + (fd / 2 + eaveM(wealth)) * tanS) {
                        house(it, cx, cz, doorYaw, wealth, seed + 700 + houses, winter,
                            pub.kind, fw, fd, pd[2], pd[4])
                    }
                    regGlow(cx, cz, doorYaw, wealth, seed + 700 + houses, fw, fd, pd[2])
                    houses++
                }
            }
        }
        // 住宅：逐户按图纸坐标/家境/朝向落位，院落面+入户石板路连入口
        for ((i, p) in plan.plots.withIndex()) {
            val place = layout.houses[i]
            val cx = place.worldX.toFloat(); val cz = place.worldZ.toFloat()
            m.plane(cx, 0.035f, cz, p.building.frontWidthM.toFloat() + 6f,
                p.building.depthM.toFloat() + 6f, yardCol)
            // 门朝入口/街道：入口在户北侧（南排临街）时门朝北，
            // 否则按图纸 facing 门朝南；不出现背街开门。
            val doorYaw = if (p.entranceYM > p.yM) 3.14159f else place.yawRad.toFloat()
            // building-0033: 遮挡 AABB 按 house() 实际几何 (houseDims),
            // 不按图纸 frontWidth/depth (两者不一致时淡出范围对不上实体)。
            addBuilding(cx, cz,
                houseDims(place.wealthCode).first / 2 + eaveM(place.wealthCode),
                houseDims(place.wealthCode).second / 2 + eaveM(place.wealthCode),
                place.heightM.toFloat()) {
                house(it, cx, cz, doorYaw, place.wealthCode, seed + i * 17, winter)
            }
            regGlow(cx, cz, doorYaw, place.wealthCode, seed + i * 17); houses++
            val ex = p.entranceXM.toFloat(); val ez = (-p.entranceYM).toFloat()
            val dx = ex - cx; val dz = ez - cz; val len = sqrt(dx * dx + dz * dz)
            if (len > 0.5f) m.plane((cx + ex) / 2, 0.04f, (cz + ez) / 2, len, 2.4f,
                roadCol, yaw = -kotlin.math.atan2(dz, dx))
        }
        // 植被：图纸绿植位经 D5 工具展开为丛（树/竹/灌木+草簇花丛环），
        // 种类/高度照图纸，季节变色与风吹层同种子场景口径。
        val vegPal = VegetationGen.paletteFor(season, snowCover)
        val veg = ArrayList<VegetationGen.Placement>()
        for ((i, v) in layout.vegetation.withIndex()) {
            val vx = v.worldX.toFloat(); val vz = v.worldZ.toFloat()
            val (kind, species, scale) = when (v.kind) {
                "shrub", "planter" -> Triple(VegetationGen.Kind.SHRUB,
                    VegetationGen.Species.BROADLEAF, 1.1f)
                "bamboo" -> Triple(VegetationGen.Kind.TREE,
                    VegetationGen.Species.BAMBOO, 0.85f)
                "willow" -> Triple(VegetationGen.Kind.TREE,
                    VegetationGen.Species.WILLOW,
                    (v.heightM / 6.0).toFloat().coerceIn(0.7f, 1.6f))
                "pine" -> Triple(VegetationGen.Kind.TREE,
                    VegetationGen.Species.PINE,
                    (v.heightM / 6.0).toFloat().coerceIn(0.7f, 1.6f))
                else -> Triple(VegetationGen.Kind.TREE,
                    VegetationGen.Species.BROADLEAF,
                    (v.heightM / 6.0).toFloat().coerceIn(0.7f, 1.6f))
            }
            veg.addAll(VegetationGen.clusterAround(seed + 800 + i * 13, vx, vz,
                kind, species, season, scale))
        }
        val vegStaticBefore = m.triangles
        VegetationGen.emitStatic(m, veg, vegPal, season, feed)
        val vegWindMeshes = VegetationGen.emitWindLayers(veg, vegPal)
        val vegLayers = vegWindMeshes.map { toGlb(it) }
        val vegStats = VegetationGen.stats(veg,
            m.triangles - vegStaticBefore, vegWindMeshes.sumOf { it.triangles })
        val trees = vegStats.trees
        val glb = toGlb(m)
        val totalTris = m.triangles + buildings.sumOf { it.triangles } +
            vegStats.windTriangles
        val totalBytes = glb.size + buildings.sumOf { it.opaque.size } +
            vegLayers.sumOf { it.size }
        return VillageParts(glb, buildings,
            Layout(houses, stalls, trees, totalTris, totalBytes,
                shopfronts = shopfronts, densityProps = densityProps,
                vegGrass = vegStats.grass, vegFlowers = vegStats.flowers,
                vegReeds = vegStats.reeds, vegShrubs = vegStats.shrubs),
            vegetationLayers = vegLayers, glowSources = glow,
            houseSpecs = houseSpecs, solidBoxes = solidBoxes).also {
            lastHouseSpecs = it.houseSpecs; lastSolidBoxes = it.solidBoxes }
    }

    /** 人物 GLB: 袍身/头/发/臂/腿/腰带/帽, 身高约1.7m*heightScale。 */
    fun buildPerson(robeArgb: Long, trimArgb: Long, hat: String, heightScale: Float,
                    isPlayer: Boolean, highlighted: Boolean = false): ByteArray {
        val m = Mesh(); m.forceTile = PbrAtlas.CLOTH
        val robe = c((robeArgb and 0xFFFFFF).toInt()); val trim = c((trimArgb and 0xFFFFFF).toInt())
        val s = heightScale
        // 腿 + 鞋
        m.box(-0.13f * s, 0.32f * s, 0f, 0.17f * s, 0.64f * s, 0.2f * s, shade(robe, 0.82f))
        m.box(0.13f * s, 0.32f * s, 0f, 0.17f * s, 0.64f * s, 0.2f * s, shade(robe, 0.82f))
        m.box(-0.13f * s, 0.05f * s, 0.06f, 0.18f * s, 0.1f * s, 0.3f * s, DARK)
        m.box(0.13f * s, 0.05f * s, 0.06f, 0.18f * s, 0.1f * s, 0.3f * s, DARK)
        // 袍身 (上窄下宽) + 腰带 + 衣领
        m.cylinder(0f, 0.55f * s, 0f, 0.24f * s, 0.38f * s, 0.85f * s, robe, 10)
        m.cylinder(0f, 1.02f * s, 0f, 0.27f * s, 0.29f * s, 0.13f * s, trim, 10)
        m.box(0f, 1.42f * s, 0.16f * s, 0.3f * s, 0.2f * s, 0.1f * s, trim)
        // 臂 (垂袖)
        m.box(-0.36f * s, 1.08f * s, 0f, 0.15f * s, 0.62f * s, 0.17f * s, shade(robe, 0.94f))
        m.box(0.36f * s, 1.08f * s, 0f, 0.15f * s, 0.62f * s, 0.17f * s, shade(robe, 0.94f))
        m.sphere(-0.36f * s, 0.74f * s, 0f, 0.085f * s, SKIN, 6, 4)
        m.sphere(0.36f * s, 0.74f * s, 0f, 0.085f * s, SKIN, 6, 4)
        // 头 + 发髻
        m.sphere(0f, 1.58f * s, 0f, 0.165f * s, SKIN, 9, 6)
        m.sphere(0f, 1.66f * s, -0.03f, 0.17f * s, DARK, 9, 5)
        m.sphere(0f, 1.80f * s, -0.05f, 0.085f * s, DARK, 7, 5)
        when (hat) {
            "斗笠" -> m.cone(0f, 1.68f * s, 0f, 0.34f * s, 0.16f * s, THATCH, 10)
            "官帽" -> m.box(0f, 1.78f * s, 0f, 0.34f * s, 0.2f * s, 0.3f * s, DARK)
            "儒巾" -> m.box(0f, 1.76f * s, 0f, 0.28f * s, 0.16f * s, 0.28f * s, shade(robe, 0.7f))
            "幞头" -> m.box(0f, 1.74f * s, 0f, 0.3f * s, 0.14f * s, 0.3f * s, DARK)
        }
        if (isPlayer || highlighted) {
            // 角色描边高亮替代: 地面光圈 + 头顶菱形标记 + 细光柱, 遮挡/人群中一眼定位。
            // 玩家金色, 选中目标朱砂色。真描边需后处理, 此标记在低多边形下更可读。
            val mark = if (isPlayer) GOLD else VERMILION
            m.cylinder(0f, 0.02f, 0f, 0.62f, 0.62f, 0.06f, mark, 20)
            m.cylinder(0f, 0.05f, 0f, 0.46f, 0.46f, 0.035f, shade(GRASS, 1.15f), 20)
            m.box(0f, 2.25f * s, 0f, 0.3f, 0.42f, 0.3f, mark, 0.785f) // 头顶菱形
            m.box(0f, 2.25f * s, 0f, 0.16f, 0.58f, 0.16f, shade(mark, 1.2f), 0.785f)
            if (highlighted) m.cylinder(0f, 2.5f * s, 0f, 0.045f, 0.045f, 5.5f, mark, 6) // 目标光柱
        }
        return toGlb(m)
    }


    /** 人物分部件: 躯干/左臂/右臂/左腿/右腿, 各部件原点=关节枢轴(肩/髋/腰),
     *  控制器逐帧绕枢轴摆动=真步态, 不再整块木头人漂移。顺序固定。 */
    fun buildPersonParts(robeArgb: Long, trimArgb: Long, hat: String, heightScale: Float,
                         isPlayer: Boolean, highlighted: Boolean = false,
                         bodyWidth: Float = 1f, stoop: Float = 0f,
                         hairArgb: Long = 0xFF1E1E24, female: Boolean = false,
                         variantSeed: Int = 0, weapon: Boolean = false,
                         skinArgb: Long = 0xFFE8C39A, faceWidth: Float = 1f,
                         eyeSpacing: Float = 1f, noseSize: Float = 1f,
                         hairStyle: Int = 0, robeShade: Float = 1f,
                         beard: Boolean = false): List<ByteArray> {
        // 人物多样性 (真机判定一个模子): 体宽/佝偻/发色/男女/发型/衣纹按身份
        // char-genes: 袍明暗线性乘 robeShade (trim 不乘保身份色), 肤色走现有 c()
        val robe = shade(c((robeArgb and 0xFFFFFF).toInt()), robeShade.coerceIn(0.82f, 1.18f))
        val trim = c((trimArgb and 0xFFFFFF).toInt())
        val hair = c((hairArgb and 0xFFFFFF).toInt())
        val skin = c((skinArgb and 0xFFFFFF).toInt())
        val s = heightScale; val w = bodyWidth.coerceIn(0.75f, 1.45f)
        val fw = faceWidth.coerceIn(0.85f, 1.20f)
        val leanZ = stoop * 0.34f * s // 佝偻前倾 (老人)
        val torso = Mesh(); torso.forceTile = PbrAtlas.CLOTH // 枢轴腰(0,0.95s,0)
        // 袍身: 女裙摆/书生长衫拖地/农夫短打, 宽窄随体型
        val robeLen = when { female -> 0.92f; hat == "儒巾" || hat == "道髻" -> 0.9f; hat == "斗笠" -> 0.72f; else -> 0.85f }
        torso.cylinder(0f, 0.45f * s - robeLen * s, leanZ * 0.4f,
            0.24f * s * w, (if (female) 0.44f else 0.38f) * s * w, robeLen * s, robe, 10)
        torso.cylinder(0f, 0.07f * s, leanZ * 0.7f, 0.27f * s * w, 0.29f * s * w, 0.13f * s, trim, 10) // 腰带
        // 衣纹: 交领双襟 + 前襟竖条 + 下摆边 (身份色差一眼可辨)
        torso.box(-0.09f * s * w, 0.42f * s, 0.20f * s + leanZ * 0.8f, 0.07f * s, 0.34f * s, 0.05f, trim)
        torso.box(0.09f * s * w, 0.42f * s, 0.20f * s + leanZ * 0.8f, 0.07f * s, 0.34f * s, 0.05f, shade(trim, 0.85f))
        torso.box(0f, 0.47f * s, 0.16f * s + leanZ, 0.3f * s * w, 0.2f * s, 0.1f * s, trim) // 衣领
        torso.cylinder(0f, 0.45f * s - robeLen * s, leanZ * 0.4f,
            (if (female) 0.45f else 0.39f) * s * w, (if (female) 0.45f else 0.39f) * s * w,
            0.07f * s, shade(trim, 0.9f), 10) // 下摆边
        if (hat == "幞头") torso.box(0f, 0.18f * s, 0.24f * s * w, 0.4f * s * w, 0.5f * s, 0.05f, c(0xF0E6D2)) // 商贩围裙
        if (hat == "束发") torso.box(0f, 0.35f * s, -0.26f * s * w, 0.09f * s, 0.85f * s, 0.05f, shade(trim, 0.8f)) // 江湖客背剑
        if (hat == "道髻") torso.box(0.16f * s * w, 0.05f * s, 0.2f * s, 0.08f * s, 0.42f * s, 0.04f, trim) // 修士飘带
        // 头 + 发型 (男女老少分明)
        val hy = 0.63f * s; val hz = leanZ
        torso.sphere(0f, hy, hz, 0.165f * s, skin, 9, 6, scaleX = fw)
        // 五官并入 torso 网格不加 draw; 坐标按头球 r=0.165s 推算, 未渲染验证
        val eyeX = 0.059f * s * eyeSpacing.coerceIn(0.8f, 1.3f) * fw
        for (sd in floatArrayOf(-1f, 1f)) {
            torso.sphere(sd * eyeX, hy + 0.02f * s, hz + 0.145f * s, 0.016f * s, DARK, 6, 4)
            torso.box(sd * eyeX, hy + 0.055f * s, hz + 0.148f * s,
                0.045f * s, 0.010f * s, 0.012f * s, hair)
        }
        torso.box(0f, hy - 0.035f * s, hz + 0.155f * s,
            0.030f * s * noseSize, 0.055f * s * noseSize, 0.035f * s, shade(skin, 0.9f))
        if (beard && !female && hat != "白发" && hat != "光头")
            torso.box(0f, hy - 0.17f * s, hz + 0.10f * s, 0.15f * s * fw, 0.20f * s, 0.07f * s, hair)
        when {
            hat == "光头" -> { /* 僧人光头 */ }
            female || hat == "发髻" -> {
                torso.sphere(0f, hy + 0.05f * s, hz - 0.04f, 0.175f * s, hair, 9, 6, scaleY = 0.92f, scaleX = fw)
                torso.sphere(0f, hy + 0.20f * s, hz - 0.08f, 0.10f * s, hair, 8, 6) // 发髻
                torso.box(0.14f * s, hy + 0.22f * s, hz - 0.08f, 0.22f * s, 0.03f * s, 0.03f * s, GOLD) // 簪
                torso.box(-0.17f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s, 0.34f * s, 0.09f * s, hair) // 垂发
                torso.box(0.17f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s, 0.34f * s, 0.09f * s, hair)
            }
            hat == "总角" -> {
                torso.sphere(0f, hy + 0.06f * s, hz - 0.03f, 0.17f * s, hair, 9, 5, scaleX = fw)
                torso.sphere(-0.14f * s, hy + 0.18f * s, hz, 0.075f * s, hair, 7, 5) // 双总角
                torso.sphere(0.14f * s, hy + 0.18f * s, hz, 0.075f * s, hair, 7, 5)
            }
            hat == "白发" -> {
                torso.sphere(0f, hy + 0.06f * s, hz - 0.03f, 0.175f * s, hair, 9, 6, scaleX = fw)
                torso.sphere(0f, hy + 0.20f * s, hz - 0.05f, 0.085f * s, hair, 7, 5)
                torso.box(0f, hy - 0.24f * s, hz + 0.13f * s, 0.16f * s, 0.34f * s, 0.07f * s, hair) // 白须
            }
            else -> when (hairStyle) {
                // hat 强制项 (光头/总角/白发/女性发髻) 已在上层优先, 此处为帽下底发
                3 -> { /* genes 光头: 无底发 */ }
                4 -> {
                    torso.sphere(0f, hy + 0.06f * s, hz - 0.03f, 0.17f * s, hair, 9, 5, scaleX = fw)
                    torso.sphere(-0.14f * s, hy + 0.18f * s, hz, 0.075f * s, hair, 7, 5)
                    torso.sphere(0.14f * s, hy + 0.18f * s, hz, 0.075f * s, hair, 7, 5)
                }
                2 -> {
                    torso.sphere(0f, hy + 0.05f * s, hz - 0.04f, 0.175f * s, hair, 9, 6, scaleY = 0.92f, scaleX = fw)
                    torso.box(-0.17f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s, 0.34f * s, 0.09f * s, hair)
                    torso.box(0.17f * s, hy - 0.12f * s, hz - 0.05f, 0.07f * s, 0.34f * s, 0.09f * s, hair)
                }
                1 -> {
                    torso.sphere(0f, hy + 0.08f * s, hz - 0.03f, 0.17f * s, hair, 9, 5, scaleX = fw)
                    torso.sphere(0f, hy + 0.22f * s, hz - 0.05f, 0.085f * s, hair, 7, 5)
                    torso.box(0f, hy - 0.05f * s, hz - 0.19f * s, 0.09f * s, 0.5f * s, 0.07f * s, hair)
                }
                else -> {
                    torso.sphere(0f, hy + 0.08f * s, hz - 0.03f, 0.17f * s, hair, 9, 5, scaleX = fw)
                    torso.sphere(0f, hy + 0.22f * s, hz - 0.05f, 0.085f * s, hair, 7, 5)
                    if (hat == "道髻") torso.box(0f, hy + 0.24f * s, hz - 0.05f, 0.26f * s, 0.03f * s, 0.03f * s, DARKWOOD)
                    if (hat == "束发") torso.box(0f, hy - 0.05f * s, hz - 0.19f * s, 0.09f * s, 0.5f * s, 0.07f * s, hair)
                }
            }
        }
        when (hat) {
            "斗笠" -> torso.cone(0f, hy + 0.10f * s, hz, 0.34f * s, 0.16f * s, THATCH, 10)
            "官帽" -> {
                torso.box(0f, hy + 0.20f * s, hz, 0.34f * s, 0.2f * s, 0.3f * s, DARK)
                torso.box(-0.30f * s, hy + 0.16f * s, hz, 0.28f * s, 0.05f * s, 0.12f * s, DARK) // 帽翅
                torso.box(0.30f * s, hy + 0.16f * s, hz, 0.28f * s, 0.05f * s, 0.12f * s, DARK)
            }
            "儒巾" -> torso.box(0f, hy + 0.18f * s, hz, 0.28f * s, 0.16f * s, 0.28f * s, shade(robe, 0.7f))
            "幞头" -> {
                torso.box(0f, hy + 0.16f * s, hz, 0.3f * s, 0.14f * s, 0.3f * s, DARK)
                torso.box(-0.10f * s, hy + 0.02f * s, hz - 0.18f * s, 0.08f * s, 0.3f * s, 0.04f, DARK)
                torso.box(0.10f * s, hy + 0.02f * s, hz - 0.18f * s, 0.08f * s, 0.3f * s, 0.04f, DARK)
            }
        }
        if (isPlayer || highlighted) {
            val mark = if (isPlayer) GOLD else VERMILION
            torso.cylinder(0f, -0.93f, 0f, 0.62f, 0.62f, 0.06f, mark, 20)
            torso.cylinder(0f, -0.90f, 0f, 0.46f, 0.46f, 0.035f, shade(GRASS, 1.15f), 20)
            torso.box(0f, 1.30f * s, 0f, 0.3f, 0.42f, 0.3f, mark, 0.785f)
            torso.box(0f, 1.30f * s, 0f, 0.16f, 0.58f, 0.16f, shade(mark, 1.2f), 0.785f)
            if (highlighted) torso.cylinder(0f, 1.55f * s, 0f, 0.045f, 0.045f, 5.5f, mark, 6)
        }
        fun arm(withWeapon: Boolean = false): Mesh { val m = Mesh(); m.forceTile = PbrAtlas.CLOTH // 枢轴肩, 袖宽随身份 (修士宽袖/农夫窄袖)
            val sleeve = when (hat) { "道髻", "儒巾" -> 0.21f; "斗笠" -> 0.12f; else -> 0.15f } * s * w
            m.box(0f, -0.30f * s, 0f, sleeve, 0.62f * s, sleeve + 0.02f * s, shade(robe, 0.94f))
            m.cylinder(0f, -0.58f * s, 0f, sleeve * 0.62f, sleeve * 0.62f, 0.09f * s, trim, 8) // 袖口边
            m.sphere(0f, -0.68f * s, 0f, 0.085f * s, skin, 6, 4)
            if (withWeapon) { // 武器在手: 剑柄+护手+剑身随右臂挥砍
                m.box(0f, -0.78f * s, 0.05f, 0.05f * s, 0.22f * s, 0.05f * s, DARKWOOD)
                m.box(0f, -0.90f * s, 0.05f, 0.20f * s, 0.04f * s, 0.07f * s, GOLD)
                m.box(0f, -1.32f * s, 0.05f, 0.035f * s, 0.82f * s, 0.10f * s, c(0xC8D2DA))
            }
            return m }
        fun leg(): Mesh { val m = Mesh(); m.forceTile = PbrAtlas.CLOTH // 枢轴髋
            m.box(0f, -0.32f * s, 0f, 0.17f * s * w, 0.64f * s, 0.2f * s, shade(robe, 0.82f))
            if (hat == "斗笠") m.cylinder(0f, -0.52f * s, 0f, 0.11f * s, 0.11f * s, 0.2f * s, c(0xF0E6D2), 8) // 农夫绑腿
            m.box(0f, -0.59f * s, 0.06f, 0.18f * s, 0.1f * s, 0.3f * s, DARK); return m }
        return listOf(torso, arm(), arm(weapon), leg(), leg()).map { toGlb(it, detail = false) }
    }

    /**
     * 妖兽分部件真3D网格 (fix-1404): 与 buildPersonParts 同契约——每部件
     * 独立 GLB、原点=关节枢轴, 控制器逐帧绕枢轴摆动。朝向 +Z 为前
     * (与人物鞋尖/衣领同口径, heading=atan2(vx,vz)), 地面 y=0, 米制。
     * 禁纸片/立牌: 躯干/头/四肢/翼/蛇节均为有厚度的盒/球/锥/斜柱实体,
     * 同场景同光照 (太阳/月光/IBL/灯笼) 下与人物建筑一起受光投影。
     * pivots[i] = [px,py,pz, 相位, 摆幅, 常量俯仰, 轴]:
     *   轴0=绕X摆(腿/臂) 1=绕Z滚(翼) 2=绕Y扭(蛇节)
     *   3=头(俯仰+headDip) 4=灵光环(地面缩放脉冲, 恒为最后一部件)
     * 境界只露气势不露名: 体型=scale(物种×境界×品阶×年龄, 上层已算),
     * 灵光强度=auraIntensity, 化形 form 直立人形, 高灵光生背刺/多尾。
     * 未知 herdId 走通用四足 (不崩/不隐形, 与 Canvas else 分支同口径)。
     */
    data class BeastParts(val glbs: List<ByteArray>, val pivots: List<FloatArray>)

    fun buildBeastParts(herdId: String, form: String, scale: Float,
                        auraArgb: Long, auraIntensity: Float,
                        withJuvenile: Boolean = false): BeastParts {
        if (herdId in setOf("chicken", "hen", "rooster", "dog", "pig"))
            return DomesticAnimalMesh.build(
                if (herdId == "chicken") "hen" else herdId,
                herdId.hashCode(), scale)
        val sc = scale.coerceIn(0.35f, 2.6f) // 境界体型钳制: 防巨兽穿墙/幼兽隐形
        val aura = c((auraArgb and 0xFFFFFF).toInt())
        val inten = auraIntensity.coerceIn(0f, 1f)
        val body = when (herdId) {
            "wolf" -> c(0x606874); "fox" -> c(0xC46034)
            "snake" -> c(0x3A6058); "ape" -> c(0x7A5E42)
            "eagle" -> c(0x54483C); "turtle" -> c(0x4E6854)
            else -> c(0x6E685C)
        }
        val cream = c(0xEEE4D6)
        val parts = ArrayList<Triple<Mesh, FloatArray, Float>>()
        fun part(px: Float, py: Float, pz: Float, phase: Float, amp: Float,
                 constPitch: Float, axis: Float, alpha: Float = 1f,
                 build: (Mesh) -> Unit) {
            val m = Mesh(); m.forceTile = PbrAtlas.GENERIC // 兽毛/甲壳肌理, 非衣料格
            build(m)
            parts.add(Triple(m, floatArrayOf(px, py, pz, phase, amp, constPitch, axis), alpha))
        }
        fun leg(x: Float, y: Float, z: Float, len: Float, thick: Float,
                phase: Float, amp: Float, col: FloatArray) =
            part(x, y, z, phase, amp, 0f, 0f) { m ->
                m.box(0f, -len / 2, 0f, thick, len, thick * 1.15f, col)
                m.box(0f, -len + 0.03f * sc, 0.05f * sc, thick, 0.07f * sc,
                    thick * 1.9f, shade(col, 0.78f)) // 爪掌向前
            }
        fun eyes(m: Mesh, dx: Float, y: Float, z: Float, r: Float) {
            // 瞳中灵光: 夜里靠此与灵光环辨兽, 不新增光源 (光照预算守恒)
            m.sphere(-dx, y, z, r, shade(aura, 1.15f), 6, 4)
            m.sphere(dx, y, z, r, shade(aura, 1.15f), 6, 4)
        }
        when {
            form == "化形" -> {
                // 化形境成年直立人形: 袍身+头+袖, 兽耳保留与凡人一眼分开
                part(0f, 0.95f * sc, 0f, 0f, 0.03f, 0f, 0f) { m ->
                    m.cylinder(0f, -0.80f * sc, 0f, 0.24f * sc, 0.38f * sc,
                        0.85f * sc, shade(body, 1.08f), 10)
                    m.cylinder(0f, 0.02f * sc, 0f, 0.27f * sc, 0.29f * sc,
                        0.12f * sc, aura, 10) // 灵光腰带
                    m.sphere(0f, 0.63f * sc, 0f, 0.165f * sc, SKIN, 9, 6)
                    m.sphere(0f, 0.71f * sc, -0.04f * sc, 0.17f * sc,
                        shade(body, 0.8f), 9, 5, scaleY = 0.92f)
                    for (sd in listOf(-1f, 1f))
                        m.cone(sd * 0.11f * sc, 0.80f * sc, 0f, 0.06f * sc,
                            0.20f * sc, shade(body, 0.9f), 6) // 兽耳
                    eyes(m, 0.06f * sc, 0.65f * sc, 0.15f * sc, 0.022f * sc)
                }
                for (sd in listOf(-1f, 1f)) {
                    part(sd * 0.36f * sc, 1.38f * sc, 0f,
                        if (sd < 0) 3.14159f else 0f, 0.45f, 0f, 0f) { m ->
                        m.box(0f, -0.30f * sc, 0f, 0.17f * sc, 0.62f * sc,
                            0.19f * sc, shade(body, 1.0f)) // 广袖
                        m.sphere(0f, -0.66f * sc, 0f, 0.08f * sc, SKIN, 6, 4)
                    }
                    leg(sd * 0.13f * sc, 0.64f * sc, 0f, 0.64f * sc, 0.16f * sc,
                        if (sd < 0) 0f else 3.14159f, 0.5f, shade(body, 0.85f))
                }
            }
            herdId == "eagle" -> {
                part(0f, 0f, 0f, 0f, 0.04f, 0f, 0f) { m ->
                    m.sphere(0f, 0f, 0f, 0.30f * sc, body, 9, 6, scaleY = 0.78f)
                    m.sphere(0f, -0.10f * sc, 0.10f * sc, 0.24f * sc, cream, 8, 5,
                        scaleY = 0.7f) // 白腹
                    m.sphere(0f, 0.14f * sc, 0.40f * sc, 0.17f * sc,
                        shade(body, 1.1f), 8, 6)
                    m.cylinderBetween(0f, 0.10f * sc, 0.52f * sc,
                        0f, 0.02f * sc, 0.78f * sc, 0.07f * sc, 0.01f,
                        c(0xD8A03C), 6) // 钩喙
                    m.box(0f, -0.02f * sc, -0.48f * sc, 0.38f * sc, 0.05f * sc,
                        0.36f * sc, shade(body, 0.85f)) // 尾羽扇
                    eyes(m, 0.10f * sc, 0.20f * sc, 0.52f * sc, 0.035f * sc)
                }
                for (sd in listOf(-1f, 1f)) // 双翼绕Z扇动, 左右摆幅反号同相
                    part(sd * 0.18f * sc, 0.10f * sc, 0f, 0f, sd * 0.55f, 0f, 1f) { m ->
                        m.box(sd * 0.55f * sc, 0f, -0.04f * sc, 1.05f * sc,
                            0.05f * sc, 0.44f * sc, shade(body, 0.92f))
                        m.box(sd * 1.22f * sc, 0f, -0.14f * sc, 0.52f * sc,
                            0.04f * sc, 0.30f * sc, shade(body, 0.8f)) // 翼尖
                    }
            }
            herdId == "snake" -> {
                for (k in 0 until 5) { // 五节蛇行, 相位逐节滞后
                    val u = k / 4f
                    val r = (0.21f - 0.05f * u) * sc
                    part(0f, r * 0.85f, (-0.85f + u * 1.6f) * sc,
                        k * 1.1f, 0.38f, 0f, 2f) { m ->
                        m.sphere(0f, 0f, 0f, r, shade(body, 0.88f + u * 0.3f),
                            8, 5, scaleY = 0.82f)
                        if (k == 4) { // 蛇头: 瞳灵光+信子
                            eyes(m, 0.09f * sc, 0.07f * sc, 0.13f * sc, 0.04f * sc)
                            m.box(0f, -0.03f * sc, 0.26f * sc, 0.03f * sc,
                                0.02f * sc, 0.16f * sc, c(0xB03A2E))
                        }
                    }
                }
            }
            herdId == "turtle" -> {
                part(0f, 0f, 0f, 0f, 0.015f, 0f, 0f) { m ->
                    m.cylinder(0f, 0.12f * sc, 0f, 0.60f * sc, 0.66f * sc,
                        0.18f * sc, shade(body, 0.85f), 12) // 甲缘
                    m.sphere(0f, 0.30f * sc, 0f, 0.58f * sc, body, 12, 6,
                        scaleY = 0.55f) // 甲壳穹顶
                    for (k in -1..1) // 甲纹脊
                        m.box(k * 0.28f * sc, 0.60f * sc, 0f, 0.07f * sc,
                            0.06f * sc, 0.72f * sc, shade(body, 0.68f))
                    m.box(0f, 0.60f * sc, 0f, 0.80f * sc, 0.06f * sc,
                        0.07f * sc, shade(body, 0.68f))
                }
                part(0f, 0.30f * sc, 0.56f * sc, 0f, 0.10f, 0f, 3f) { m ->
                    m.cylinderBetween(0f, 0f, 0f, 0f, 0.02f * sc, 0.22f * sc,
                        0.10f * sc, 0.12f * sc, shade(body, 1.12f), 7) // 颈
                    m.sphere(0f, 0.04f * sc, 0.30f * sc, 0.16f * sc,
                        shade(body, 1.15f), 8, 6)
                    eyes(m, 0.08f * sc, 0.10f * sc, 0.42f * sc, 0.032f * sc)
                }
                for ((lx, lz, ph) in listOf(
                    Triple(-0.44f, 0.38f, 0f), Triple(0.44f, 0.38f, 3.14159f),
                    Triple(-0.44f, -0.38f, 3.14159f), Triple(0.44f, -0.38f, 0f)))
                    leg(lx * sc, 0.24f * sc, lz * sc, 0.24f * sc, 0.17f * sc,
                        ph, 0.20f, shade(body, 0.8f))
            }
            herdId == "ape" -> {
                part(0f, 0.72f * sc, 0f, 0f, 0.03f, 0.10f, 0f) { m ->
                    m.cylinder(0f, -0.30f * sc, 0f, 0.30f * sc, 0.36f * sc,
                        0.72f * sc, body, 10) // 直立躯干
                    m.box(0f, 0.34f * sc, -0.24f * sc, 0.44f * sc, 0.30f * sc,
                        0.14f * sc, c(0xC49E54)) // 金背
                    m.sphere(0f, 0.62f * sc, 0.06f * sc, 0.21f * sc,
                        shade(body, 1.12f), 9, 6)
                    m.box(0f, 0.68f * sc, 0.22f * sc, 0.30f * sc, 0.09f * sc,
                        0.12f * sc, shade(body, 0.82f)) // 眉骨
                    eyes(m, 0.08f * sc, 0.62f * sc, 0.25f * sc, 0.034f * sc)
                    if (withJuvenile) { // 育幼幼崽贴身
                        m.sphere(0.42f * sc, -0.45f * sc, 0.18f * sc,
                            0.17f * sc, shade(body, 1.16f), 7, 5)
                        m.sphere(0.42f * sc, -0.22f * sc, 0.30f * sc,
                            0.11f * sc, shade(body, 1.2f), 7, 5)
                    }
                }
                for (sd in listOf(-1f, 1f)) {
                    part(sd * 0.36f * sc, 1.24f * sc, 0f,
                        if (sd < 0) 3.14159f else 0f, 0.48f, 0f, 0f) { m ->
                        m.box(0f, -0.56f * sc, 0f, 0.17f * sc, 1.16f * sc,
                            0.19f * sc, shade(body, 0.92f)) // 长臂垂地
                        m.sphere(0f, -1.16f * sc, 0.03f * sc, 0.11f * sc,
                            shade(body, 0.85f), 7, 5)
                    }
                    leg(sd * 0.17f * sc, 0.58f * sc, 0f, 0.58f * sc, 0.19f * sc,
                        if (sd < 0) 0f else 3.14159f, 0.48f, shade(body, 0.85f))
                }
            }
            else -> { // wolf / fox / 未知物种通用四足
                val fox = herdId == "fox"
                part(0f, 0f, 0f, 0f, 0.025f, 0f, 0f) { m ->
                    m.box(0f, 0.62f * sc, 0f, 0.40f * sc, 0.44f * sc,
                        1.02f * sc, body) // 躯干
                    m.sphere(0f, 0.64f * sc, 0.38f * sc, 0.27f * sc,
                        shade(body, 1.05f), 9, 6) // 胸
                    m.sphere(0f, 0.64f * sc, -0.40f * sc, 0.26f * sc,
                        shade(body, 0.96f), 9, 6) // 臀
                    if (fox) m.box(0f, 0.44f * sc, 0.02f * sc, 0.34f * sc,
                        0.18f * sc, 0.86f * sc, cream) // 赤狐白腹
                    if (inten > 0.6f) for (k in 0 until 4) // 高境界背刺鬃
                        m.cone(0f, 0.82f * sc, (0.34f - k * 0.24f) * sc,
                            0.07f * sc, 0.22f * sc, shade(aura, 0.9f), 5)
                    // 尾: 狐蓬松上扬、狼下垂; 高灵光狐生多尾 (境界形态)
                    val tails = if (fox && inten > 0.75f) 3 else 1
                    for (ti in 0 until tails) {
                        val off = (ti - (tails - 1) / 2f) * 0.16f * sc
                        if (fox) {
                            m.cylinderBetween(off * 0.4f, 0.72f * sc, -0.50f * sc,
                                off, 1.08f * sc, -0.96f * sc, 0.13f * sc,
                                0.07f * sc, shade(body, 0.94f), 7)
                            m.sphere(off, 1.10f * sc, -0.98f * sc, 0.09f * sc,
                                cream, 7, 5)
                        } else m.cylinderBetween(0f, 0.70f * sc, -0.50f * sc,
                            0f, 0.36f * sc, -0.94f * sc, 0.085f * sc,
                            0.04f * sc, shade(body, 0.9f), 7)
                    }
                    if (withJuvenile) {
                        m.box(0.46f * sc, 0.34f * sc, 0.10f * sc, 0.24f * sc,
                            0.26f * sc, 0.52f * sc, shade(body, 1.15f))
                        m.sphere(0.46f * sc, 0.50f * sc, 0.44f * sc,
                            0.14f * sc, shade(body, 1.18f), 7, 5)
                    }
                }
                part(0f, 0.78f * sc, 0.52f * sc, 0f, 0.08f, 0f, 3f) { m ->
                    m.box(0f, 0.08f * sc, 0.14f * sc, 0.34f * sc, 0.32f * sc,
                        0.36f * sc, shade(body, 1.07f)) // 头
                    m.box(0f, -0.01f * sc, 0.44f * sc, 0.20f * sc, 0.18f * sc,
                        0.28f * sc, shade(body, 0.96f)) // 吻
                    m.box(0f, 0.03f * sc, 0.59f * sc, 0.10f * sc, 0.08f * sc,
                        0.05f * sc, DARK) // 鼻
                    for (sd in listOf(-1f, 1f)) // 竖耳
                        m.cone(sd * 0.11f * sc, 0.24f * sc, 0.04f * sc,
                            0.085f * sc, 0.26f * sc, shade(body, 0.88f), 6)
                    eyes(m, 0.11f * sc, 0.14f * sc, 0.31f * sc, 0.036f * sc)
                }
                // 对角步态: 左前+右后同相, 右前+左后反相
                for ((lx, lz, ph) in listOf(
                    Triple(-0.15f, 0.36f, 0f), Triple(0.15f, 0.36f, 3.14159f),
                    Triple(-0.15f, -0.36f, 3.14159f), Triple(0.15f, -0.36f, 0f)))
                    leg(lx * sc, 0.52f * sc, lz * sc, 0.52f * sc, 0.13f * sc,
                        ph, 0.55f, shade(body, 0.82f))
            }
        }
        // 属性灵光环 (恒最后一部件): 地面薄环, 强度随境界品阶; 半透明
        // 不投阴影 (控制器按轴4识别), 夜里与月光/灯笼同场不自发光冒充光源。
        part(0f, 0f, 0f, 0f, 0f, 0f, 4f,
            alpha = (0.10f + 0.28f * inten).coerceAtMost(0.42f)) { m ->
            m.cylinder(0f, 0.015f, 0f, 0.68f * sc, 0.68f * sc, 0.035f, aura, 20)
            m.cylinder(0f, 0.02f, 0f, 0.50f * sc, 0.50f * sc, 0.03f,
                shade(aura, 1.2f), 20)
        }
        return BeastParts(
            parts.map { toGlb(it.first, alpha = it.third, detail = false) },
            parts.map { it.second })
    }

    /**
     * 天空穹顶 GLB (以原点为中心, 控制器随玩家平移): 渐变天幕带 +
     * 太阳圆盘/光晕 + 月亮 + 星星 + 云团。旧版只有单色 Skybox 死灰。
     * 半径 620m 在远裁剪内 (满配1500/流畅档亦>620)。
     */
    fun buildSky(hourFloat: Float, weather: Int, seed: Int): ByteArray {
        val m = Mesh(); m.subdivide = false
        val sky = SkyWeather.sky(hourFloat, weather)
        val R = 620f
        // 渐变天幕: 5 条纬度带, 地平线色 -> 天顶色 (内表面 doubleSided)
        val bands = 6
        for (b in 0 until bands) {
            val t0 = b.toFloat() / bands; val t1 = (b + 1).toFloat() / bands
            val y0 = -30f + t0 * 430f; val y1 = -30f + t1 * 430f
            val r0 = kotlin.math.sqrt((R * R - y0 * y0).coerceAtLeast(1f))
            val r1 = kotlin.math.sqrt((R * R - y1 * y1).coerceAtLeast(1f))
            val col = mix(sky.horizon, sky.zenith, (t0 + t1) / 2f)
            val seg = 24
            for (i in 0 until seg) {
                val a0 = i.toFloat() / seg * 6.28318f; val a1 = (i + 1).toFloat() / seg * 6.28318f
                // 用 box 薄片拼带 (Mesh 无通用 quad 入口, 薄盒双面可见)
                val mx = (sin(a0) + sin(a1)) / 2f; val mz = (cos(a0) + cos(a1)) / 2f
                val rr = (r0 + r1) / 2f
                m.box(mx * rr, (y0 + y1) / 2f, mz * rr, 2f * 3.14159f * rr / seg + 2f,
                    (y1 - y0) + 2f, 1f, col, yaw = a0 + 3.14159f / seg)
            }
        }
        // 太阳圆盘 + 双层光晕 (位置与方向光同源)
        if (sky.sunVisible) {
            val d = SkyWeather.sunDir(hourFloat)
            val sx = d[0] * 560f; val sy = d[1] * 560f; val sz = d[2] * 560f
            val dusk = hourFloat < 7.5f || hourFloat > 16.5f
            m.sphere(sx, sy, sz, 52f, if (dusk) c(0xFFB060) else c(0xFFE8B0), 12, 8, scaleY = 1f)
            m.sphere(sx, sy, sz, 34f, c(0xFFF6D8), 12, 8)
        }
        // 月亮: 银盘 + 暗斑
        if (sky.moonVisible) {
            val d = SkyWeather.moonDir(hourFloat)
            val mx = d[0] * 560f; val my = d[1] * 560f; val mz = d[2] * 560f
            m.sphere(mx, my, mz, 30f, c(0xE8ECF2), 12, 8)
            m.sphere(mx + 9f, my + 6f, mz - 24f, 7f, c(0xC4CAD4), 8, 6)
            m.sphere(mx - 11f, my - 8f, mz - 25f, 5f, c(0xC4CAD4), 8, 6)
        }
        // 星星: 确定性散布上半球小亮点
        if (sky.starsVisible) {
            for (i in 0 until 220) {
                val a = hash(seed, 5000 + i) * 6.28318f
                val elev = 0.18f + hash(seed, 5100 + i) * 0.8f
                val rr = 580f * kotlin.math.sqrt(1f - elev * elev)
                val bright = 0.65f + hash(seed, 5200 + i) * 0.35f
                m.sphere(sin(a) * rr, elev * 580f, cos(a) * rr,
                    1.1f + hash(seed, 5300 + i) * 1.6f,
                    floatArrayOf(bright, bright, bright * 0.96f), 5, 4)
            }
        }
        // 云团: 扁椭球簇, 阴雨更厚更灰
        val cloudN = (6 + sky.cloudCover * 16).toInt()
        val cloudCol = when {
            weather >= 2 -> c(0x6E7680)
            weather == 1 -> c(0xA8AEB6)
            hourFloat !in 6f..18.5f -> c(0x2A3242)
            hourFloat < 7.5f || hourFloat > 16.5f -> c(0xF2C4A0)
            else -> c(0xF4F6F8)
        }
        for (i in 0 until cloudN) {
            val a = hash(seed, 6000 + i) * 6.28318f
            val dist = 260f + hash(seed, 6100 + i) * 300f
            val cx = sin(a) * dist; val cz = cos(a) * dist
            val cy = 150f + hash(seed, 6200 + i) * 110f
            val base = 26f + hash(seed, 6300 + i) * 30f
            for (k in 0 until 4) {
                m.sphere(cx + (hash(seed, 6400 + i * 4 + k) - 0.5f) * base * 1.7f,
                    cy + (hash(seed, 6500 + i * 4 + k) - 0.5f) * 9f,
                    cz + (hash(seed, 6600 + i * 4 + k) - 0.5f) * base * 0.8f,
                    base * (0.55f + hash(seed, 6700 + i * 4 + k) * 0.5f),
                    shade(cloudCol, 0.92f + hash(seed, 6800 + i * 4 + k) * 0.12f),
                    9, 6, scaleY = 0.34f)
            }
        }
        return toGlb(m, detail = false)
    }

    /**
     * 降水粒子层 GLB (原点周围 70x32x70m): 雨丝斜线/雪花小球。
     * 控制器整层循环下落+随玩家平移, 不逐帧重建。
     */
    fun buildPrecipitation(weather: Int, seed: Int): ByteArray? {
        if (weather != 2 && weather != 3) return null
        val m = Mesh()
        val n = if (weather == 2) 420 else 320
        for (i in 0 until n) {
            val x = (hash(seed, 7000 + i) - 0.5f) * 70f
            val y = hash(seed, 7100 + i) * 32f
            val z = (hash(seed, 7200 + i) - 0.5f) * 70f
            if (weather == 2) {
                m.cylinderBetween(x, y, z, x + 0.14f, y + 0.85f, z,
                    0.012f, 0.012f, c(0xAFC8DC), 4)
            } else {
                m.sphere(x, y, z, 0.05f + hash(seed, 7300 + i) * 0.05f, c(0xFFFFFF), 6, 5)
            }
        }
        return toGlb(m, alpha = if (weather == 2) 0.75f else 0.95f, detail = false)
    }

    /** 雾层 GLB: 低空半透明雾片簇 (雾天/雨天), 控制器随玩家平移。 */
    fun buildFogLayer(seed: Int): ByteArray {
        val m = Mesh()
        for (i in 0 until 26) {
            val a = hash(seed, 8000 + i) * 6.28318f
            val dist = 14f + hash(seed, 8100 + i) * 55f
            m.sphere(sin(a) * dist, 1.2f + hash(seed, 8200 + i) * 2.4f, cos(a) * dist,
                7f + hash(seed, 8300 + i) * 9f, c(0xC8D2DA), 9, 6, scaleY = 0.22f)
        }
        return toGlb(m, alpha = 0.34f, detail = false)
    }

    /**
     * Mesh -> GLB 二进制（单 mesh 单 primitive）。
     * detail=true（默认）：PBR 材质——baseColorTexture（图集明度肌理，
     * 与 COLOR_0 顶点色相乘）+ normalTexture + metallicRoughnessTexture
     * （G=粗糙度/B=金属度），三图内嵌 BIN 块，Filament ResourceLoader 直接加载。
     * detail=false（天空/雾/降水）：纯顶点色，不挂纹理。
     * accessor 顺序保持 POSITION/NORMAL/COLOR_0/indices 在前（旧解析器兼容），
     * TEXCOORD_0 与图片 bufferView 追加在后。
     */
    fun toGlb(m: Mesh, alpha: Float = 1f, detail: Boolean = true): ByteArray {
        val vCount = m.pos.size / 3
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until vCount) {
            minX = minOf(minX, m.pos[i * 3]); maxX = maxOf(maxX, m.pos[i * 3])
            minY = minOf(minY, m.pos[i * 3 + 1]); maxY = maxOf(maxY, m.pos[i * 3 + 1])
            minZ = minOf(minZ, m.pos[i * 3 + 2]); maxZ = maxOf(maxZ, m.pos[i * 3 + 2])
        }
        if (vCount == 0) { minX = 0f; minY = 0f; minZ = 0f; maxX = 0f; maxY = 0f; maxZ = 0f }
        val bin = ByteArrayOutputStream()
        fun putFloats(list: List<Float>) {
            val bb = ByteBuffer.allocate(list.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            list.forEach { bb.putFloat(it) }; bin.write(bb.array())
        }
        fun pad4() { while (bin.size() % 4 != 0) bin.write(0) }
        val posOff = 0; putFloats(m.pos)
        val norOff = bin.size(); putFloats(m.nor)
        val colOff = bin.size(); putFloats(m.col)
        val idxOff = bin.size()
        val ib = ByteBuffer.allocate(m.idx.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        m.idx.forEach { ib.putInt(it) }; bin.write(ib.array())
        val uvOff = bin.size(); putFloats(m.uv)
        // 内嵌 PBR 图集三图（字节全进程复用，见 PbrAtlas）
        val imgOff = IntArray(3); val imgLen = IntArray(3)
        if (detail) {
            val imgs = arrayOf(PbrAtlas.albedoPng, PbrAtlas.metallicRoughnessPng, PbrAtlas.normalPng)
            for (i in imgs.indices) {
                pad4(); imgOff[i] = bin.size(); imgLen[i] = imgs[i].size; bin.write(imgs[i])
            }
        }
        val binBytes = bin.toByteArray()
        val material = if (detail) {
            "{\"name\":\"wanshi-pbr-atlas\",\"pbrMetallicRoughness\":{" +
            "\"baseColorFactor\":[1,1,1,$alpha],\"baseColorTexture\":{\"index\":0}," +
            "\"metallicRoughnessTexture\":{\"index\":1}," +
            "\"metallicFactor\":0,\"roughnessFactor\":1}," +
            "\"normalTexture\":{\"index\":2,\"scale\":1}," +
            "\"doubleSided\":true${if (alpha < 1f) ",\"alphaMode\":\"BLEND\"" else ""}}"
        } else {
            "{\"pbrMetallicRoughness\":{\"baseColorFactor\":[1,1,1,$alpha]," +
            "\"metallicFactor\":0,\"roughnessFactor\":0.9},\"doubleSided\":true" +
            "${if (alpha < 1f) ",\"alphaMode\":\"BLEND\"" else ""}}"
        }
        val texJson = if (detail) {
            ",\"samplers\":[{\"magFilter\":9729,\"minFilter\":9987,\"wrapS\":33071,\"wrapT\":33071}]," +
            "\"images\":[{\"bufferView\":5,\"mimeType\":\"image/png\",\"name\":\"pbr-albedo\"}" +
            ",{\"bufferView\":6,\"mimeType\":\"image/png\",\"name\":\"pbr-metallic-roughness\"}" +
            ",{\"bufferView\":7,\"mimeType\":\"image/png\",\"name\":\"pbr-normal\"}]," +
            "\"textures\":[{\"sampler\":0,\"source\":0},{\"sampler\":0,\"source\":1},{\"sampler\":0,\"source\":2}]"
        } else ""
        val imgViews = if (detail) {
            ",{\"buffer\":0,\"byteOffset\":${imgOff[0]},\"byteLength\":${imgLen[0]}}" +
            ",{\"buffer\":0,\"byteOffset\":${imgOff[1]},\"byteLength\":${imgLen[1]}}" +
            ",{\"buffer\":0,\"byteOffset\":${imgOff[2]},\"byteLength\":${imgLen[2]}}"
        } else ""
        val json = "{\"asset\":{\"version\":\"2.0\",\"generator\":\"wanshi-village-procedural\"}," +
            "\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0,\"name\":\"village\"}]," +
            "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"NORMAL\":1,\"COLOR_0\":2,\"TEXCOORD_0\":4},\"indices\":3,\"material\":0}]}]," +
            "\"materials\":[$material]," +
            "\"accessors\":[" +
            "{\"bufferView\":0,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC3\",\"min\":[$minX,$minY,$minZ],\"max\":[$maxX,$maxY,$maxZ]}," +
            "{\"bufferView\":1,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC3\"}," +
            "{\"bufferView\":2,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC4\"}," +
            "{\"bufferView\":3,\"componentType\":5125,\"count\":${m.idx.size},\"type\":\"SCALAR\"}," +
            "{\"bufferView\":4,\"componentType\":5126,\"count\":$vCount,\"type\":\"VEC2\"}]," +
            "\"bufferViews\":[" +
            "{\"buffer\":0,\"byteOffset\":$posOff,\"byteLength\":${m.pos.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$norOff,\"byteLength\":${m.nor.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$colOff,\"byteLength\":${m.col.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$idxOff,\"byteLength\":${m.idx.size * 4}}," +
            "{\"buffer\":0,\"byteOffset\":$uvOff,\"byteLength\":${m.uv.size * 4}}" +
            imgViews + "]," +
            "\"buffers\":[{\"byteLength\":${binBytes.size}}]" + texJson + "}"
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - jsonBytes.size % 4) % 4
        val binPad = (4 - binBytes.size % 4) % 4
        val total = 12 + 8 + jsonBytes.size + jsonPad + 8 + binBytes.size + binPad
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(total) // glTF magic
        out.putInt(jsonBytes.size + jsonPad); out.putInt(0x4E4F534A) // JSON
        out.put(jsonBytes); repeat(jsonPad) { out.put(0x20) }
        out.putInt(binBytes.size + binPad); out.putInt(0x004E4942) // BIN
        out.put(binBytes); repeat(binPad) { out.put(0) }
        return out.array()
    }

}
