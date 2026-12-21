package com.wanshi.game.render3d

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 夜晚灯火施工 (黑板: 夜晚缺光源 / 无可见灯火)。
 *
 * 现状缺陷 (968abce 实查):
 * 1. NightLightPool 的 emissive 回调在控制器传空实现 `{ _, _ -> }`,
 *    灯笼/窗纸是静态合并网格里的普通顶点色 (0xFF7A4D / 0xD9C9A8),
 *    无自发光材质层 -> 点光预算外 (12/8/4 盏、20m 内) 的灯全是暗红球,
 *    远看村子夜里没有灯火, bloom 也没有 HDR 亮源可触发。
 * 2. LightSource.Kind.WINDOW / HEARTH 定义了却从未登记: 旧登记
 *    只有主街/店面/集市 20 盏硬编码灯笼 (L17 已删三表, 改同源登记), 民居檐下灯笼与窗光全缺,
 *    夜里房子是黑剪影。
 * 3. 池每 250ms 用 LightManager.Builder 重建全部槽位组件, 且闪烁只在
 *    重分配时采样 (4Hz 混叠); 多盏近距叠加无总量守恒, 与 GI 预算表
 *    "一盏灯笼地面照度"口径脱节。
 *
 * 本文件是纯逻辑 + GLB 生成 (无 Android/Filament 依赖, kotlinc 可直测):
 * - GlowKind 为灯火参数单一真值 (池与发光层共用, 删池内嵌套枚举);
 * - litFactor: 灯笼通宵 / 窗光按户作息熄灯 / 灶火饭点峰值+余烬,
 *   确定性种子, 同存档同夜景, 不随机跳变;
 * - rank: 近距优先 + 滞回 + 同户去重 + 叠加守恒缩放, 输出每槽强度,
 *   控制器只做 setIntensity/setPosition, 不再重建组件;
 * - buildGlowGlb: 独立发光层 (灯笼芯球 + 窗纸面 + 灶口), unlit +
 *   emissiveFactor>1 触发 bloom, 与点光预算无关, 70m 外仍可见灯火;
 *   仅在 lit 集合变化 (0.25 游戏小时桶) 时重建, 几何 < 3k 三角。
 * - houseSources: 与 VillageMesh.house() 同公式推导檐下灯笼/窗位,
 *   坐标单一真值在 house() 形制表, 改形制须同步此处 (测试守偏移)。
 */
/** 民居形制单一真值 (面宽m, 进深m, 层高m): VillageMesh.house() 几何/
 *  AABB/Interior spec 与 NightGlow 灯位共用, 两处 houseDims 只委托禁抄表。
 *  放本文件顶层: VillageMesh 本已依赖 NightGlow.GlowSource, 反向委托会成环
 *  且破 NightGlow 纯逻辑 kotlinc 直测。层高钳 2.6-3.4m (赤贫原 2.2 破下限)。 */
object HouseDims {
    fun of(wealth: Int): Triple<Float, Float, Float> = when (wealth) {
        3 -> Triple(10.8f, 7.0f, 3.2f)
        2 -> Triple(9.0f, 5.8f, 3.0f)
        1 -> Triple(6.5f, 4.6f, 2.6f)
        else -> Triple(4.2f, 3.6f, 2.6f)
    }
}

object NightGlow {

    enum class GlowKind(
        val r: Float, val g: Float, val b: Float,
        val candela: Float, val falloff: Float,
        val emissive: Float, val flickerAmp: Float
    ) {
        // cd 口径与 GlobalIllumination.lanternCd 夜锚 8000 同量级,
        // 单盏略低, 靠 rank 叠加守恒防多盏叠爆 (见 overlapScale)。
        LANTERN(1f, 0.706f, 0.361f, 3400f, 15f, 1.3f, 0.06f), // #FFB45C ~2700K
        WINDOW(1f, 0.788f, 0.475f, 1900f, 11f, 1.15f, 0f),      // #FFC978 整屋一盏
        HEARTH(1f, 0.478f, 0.2f, 4200f, 16f, 1.5f, 0.12f),     // #FF7A33
        // 玩家随身火把/灯笼: 离村 >26m 时唯一近身真点光 (黑板#3残缺)。
        // 5200cd/16m 弱于檐灯, 只照脚下路与近身人物, 不抢村落灯火层级。
        TORCH(1f, 0.62f, 0.28f, 2800f, 13f, 1.35f, 0.10f)
    }

    /** 随身光源: id=-1/houseId=-2 不与建筑源冲突, rank 恒占 1 槽。 */
    fun playerTorch(x: Float, altM: Float, z: Float): GlowSource =
        GlowSource(-1, x, altM + 1.4f, z, GlowKind.TORCH, houseId = -2, seed = -1)

    /** yaw: 窗纸面朝向 (弧度, 与建筑 yaw 同口径); seed: 作息种子。 */
    data class GlowSource(
        val id: Int, val x: Float, val y: Float, val z: Float,
        val kind: GlowKind, val houseId: Int = -1,
        val yaw: Float = 0f, val seed: Int = 0
    )

    private fun hash01(seed: Int, k: Int): Float {
        var h = seed * 374761393 + k * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFF) / 65535f
    }

    private fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x)
    }

    /** 区间 [a,b] 内 1, 边缘 ramp 小时平滑进出; 跨午夜区间 a>b 处理。 */
    private fun window(h: Float, a: Float, b: Float, ramp: Float): Float {
        val hh = ((h % 24f) + 24f) % 24f
        fun distTo(x: Float): Float {
            var d = kotlin.math.abs(hh - x); if (d > 12f) d = 24f - d; return d
        }
        val inside = if (a <= b) hh in a..b else hh >= a || hh <= b
        if (inside) {
            val edge = minOf(distTo(a), distTo(b))
            return smooth(edge / ramp)
        }
        return 0f
    }

    /**
     * 该光源在 hourFloat 的点亮因子 0..1。
     * 灯笼: 17:30-18:30 渐亮, 通宵, 5:00-6:00 熄 (与 GI duskFactor 同相位)。
     * 窗光: 17:45 亮, 按户熄灯 21:30-0:30 分布 (seed), 15% 户 4:30 早起复亮;
     *       深夜只剩零星窗 = 活世界作息, 不是全村整夜通明。
     * 灶火: 晚饭 17:00-19:30 / 早饭 5:30-7:00 峰值, 夜里余烬 0.22。
     */
    fun litFactor(hourFloat: Float, s: GlowSource): Float {
        val h = ((hourFloat % 24f) + 24f) % 24f
        return when (s.kind) {
            GlowKind.LANTERN, GlowKind.TORCH -> window(h, 17.5f, 6f, 1f)
            GlowKind.WINDOW -> {
                val bed = 21.5f + hash01(s.seed, 11) * 3f          // 21.5..24.5
                val bedH = if (bed >= 24f) bed - 24f else bed
                val evening = window(h, 17.75f, bedH, 0.35f)
                val early = if (hash01(s.seed, 12) < 0.15f)
                    window(h, 4.5f, 6.25f, 0.3f) else 0f
                maxOf(evening, early)
            }
            GlowKind.HEARTH -> {
                val supper = window(h, 17f, 19.5f, 0.4f)
                val breakfast = window(h, 5.5f, 7f, 0.35f)
                val ember = window(h, 19.5f, 5.5f, 0.5f) * 0.22f
                maxOf(supper, breakfast, ember)
            }
        }
    }

    /** 全村窗光点亮率 (验收口径: 20 时 >0.8, 2 时 <0.25, 正午 0)。 */
    fun windowLitFraction(hourFloat: Float, seeds: IntRange = 0..199): Float {
        if (seeds.isEmpty()) return 0f
        var sum = 0f
        for (seed in seeds) sum += litFactor(
            hourFloat, GlowSource(seed, 0f, 0f, 0f, GlowKind.WINDOW, seed = seed))
        return sum / (seeds.last - seeds.first + 1)
    }

    /** 火光微闪: 双正弦叠加, 幅度由 kind 封顶, 确定性无随机。 */
    fun flicker(nowMs: Long, s: GlowSource): Float {
        if (s.kind.flickerAmp == 0f) return 1f
        val t = nowMs / 1000f
        val v = sin(t * 7.3f + s.id * 1.7f) * 0.6f + sin(t * 13.1f + s.id * 0.9f) * 0.4f
        return 1f + s.kind.flickerAmp * v
    }

    data class Assignment(val source: GlowSource, val intensityCd: Float)

    /**
     * 点光槽位分配 (纯逻辑, 控制器逐帧调用只改强度/位置):
     * - 只收 litFactor>0.02 且距相机 <26m (falloff 20m + 滞回带);
     * - 排序: 距离 - 已占槽滞回 2m - kind 优先 (灶/灯笼先于窗);
     * - 同户最多 2 槽 (檐灯+窗), 防一户吃光预算;
     * - 叠加守恒: 12m 内每多一盏已选光, 强度 /sqrt(1+n),
     *   地面总照度不随灯密度线性爆 (GI 预算按一盏折算)。
     */
    fun rank(
        sources: List<GlowSource>, camX: Float, camZ: Float,
        hourFloat: Float, budget: Int, prevAssignedIds: Set<Int>, nowMs: Long
    ): List<Assignment> {
        if (budget <= 0) return emptyList()
        val cand = sources.mapNotNull { s ->
            val lit = litFactor(hourFloat, s)
            if (lit <= 0.02f) return@mapNotNull null
            val d = hypot(s.x - camX, s.z - camZ)
            if (d >= 26f) return@mapNotNull null
            Triple(s, d, lit)
        }.sortedBy { (s, d, _) ->
            // 随身光恒优先: 玩家脚下先有光, 其余槽再分给近距建筑灯。
            (if (s.kind == GlowKind.TORCH) -1000f else d) -
                (if (s.id in prevAssignedIds) 2f else 0f) -
                (if (s.kind == GlowKind.WINDOW) 0f else 1.5f)
        }
        val picked = ArrayList<Triple<GlowSource, Float, Float>>()
        val perHouse = HashMap<Int, Int>()
        for (c in cand) {
            if (picked.size >= budget) break
            val hid = c.first.houseId
            if (hid >= 0 && (perHouse[hid] ?: 0) >= 2) continue
            picked.add(c)
            if (hid >= 0) perHouse[hid] = (perHouse[hid] ?: 0) + 1
        }
        return picked.map { (s, _, lit) ->
            val neighbours = picked.count { (o, _, _) ->
                o.id != s.id && hypot(o.x - s.x, o.z - s.z) < 12f
            }
            val overlapScale = 1f / sqrt(1f + neighbours)
            Assignment(s, s.kind.candela * lit * flicker(nowMs, s) * overlapScale)
        }
    }

    /** 发光层重建桶: 0.25 游戏小时一桶, lit 集合只在桶界变化时重建 GLB。 */
    fun glowBucket(hourFloat: Float): Int {
        val h = ((hourFloat % 24f) + 24f) % 24f
        return (h * 4f).toInt().coerceIn(0, 95)
    }

    // ---------- 民居灯火登记 (与 VillageMesh.house 同形制公式) ----------

    /** wealth 0..3 形制表: 单一真值 HouseDims (本文件顶层), 此处只委托。
     *  housedims-dual-0117: 旧抄本赤贫层高 2.2m 与 house() 钳后实际
     *  2.6m 差 0.4m, 赤贫檐灯低挂 0.4m; 委托后与灯笼壳同高。 */
    fun houseDims(wealth: Int): Triple<Float, Float, Float> =
        HouseDims.of(wealth)

    /**
     * 一户的灯火源: 檐下灯笼 (wealth>=2 双盏, 否则单盏, 位置与 house()
     * 灯笼球心 topY-0.56 同位) + 整屋窗光一盏 (南面窗纸中心外 0.35m,
     * 点光在墙外照院落/门前路, 不埋进墙体) + 灶火 (屋侧, wealth>=1)。
     * id 由调用方按序分配 (startId 起), houseId 供 rank 同户去重。
     */
    fun houseSources(
        startId: Int, houseId: Int, cx: Float, cz: Float,
        yaw: Float, wealth: Int, seed: Int,
        footW: Float = 0f, footD: Float = 0f, floorH: Float = 0f
    ): List<GlowSource> {
        // 公共建筑足迹大于民居形制表: 传实际 w/d/wallH, 灯笼/窗光
        // 落在真实檐口外, 不埋进墙里 (building-fix-1422)。
        val dims = houseDims(wealth)
        val w = if (footW > 0f) footW else dims.first
        val d = if (footD > 0f) footD else dims.second
        val wallH = if (floorH > 0f) floorH else dims.third
        val co = cos(yaw); val si = sin(yaw)
        fun L(lx: Float, lz: Float): Pair<Float, Float> =
            (cx + lx * co + lz * si) to (cz - lx * si + lz * co)
        val out = ArrayList<GlowSource>()
        var id = startId
        val lanternXs = if (wealth >= 2) listOf(-w * 0.32f, w * 0.32f) else listOf(w * 0.3f)
        val topY = 0.36f + wallH - 0.3f
        for (lx in lanternXs) {
            val lz = if (wealth >= 2) d / 2 + 0.55f else d / 2 + 0.42f
            val (x, z) = L(lx, lz)
            out.add(GlowSource(id++, x, topY - 0.56f, z, GlowKind.LANTERN, houseId, yaw, seed))
        }
        val (wx, wz) = L(0f, d / 2 + 0.35f)
        out.add(GlowSource(id++, wx, 1.78f, wz, GlowKind.WINDOW, houseId, yaw, seed))
        if (wealth >= 1) {
            val (hx, hz) = L(w / 2 + 0.5f, -d * 0.2f)
            out.add(GlowSource(id++, hx, 0.9f, hz, GlowKind.HEARTH, houseId, yaw, seed))
        }
        return out
    }

    // ---------- 发光层 GLB (灯笼芯/窗纸/灶口, unlit + emissive) ----------

    /**
     * 生成发光层 GLB: 只含当前 lit>0.05 的源。
     * 灯笼/灶火 = 小球 (r=0.105/0.085, 近距 dist/7 钳张角, 48m 外摘除),
     * 窗光 = 窗纸面 (1.1x1.0m, 贴南墙外 0.06m, doubleSided)。
     * 两材质: 灯火 emissiveFactor [1.30,0.66,0.20] / 窗纸 [1.15,0.72,0.30] (fix-0827 降过曝保橙),
     * baseColorFactor 黑 + KHR_materials_unlit, 亮度不随环境光消失,
     * >1 分量进 bloom (高档) 形成灯晕; 低档无 bloom 仍是亮面。
     * 返回 null = 无灯亮 (白天), 控制器摘除资产省 draw。
     */
    fun buildGlowGlb(sources: List<GlowSource>, hourFloat: Float,
                     camX: Float = Float.NaN, camZ: Float = Float.NaN): ByteArray? {
        // 距离门 (fix-0827): 48m 外辉光摘除; 近距按 dist/7 缩芯钳张角,
        // 防灯笼贴近相机时 r=0.20 芯球+bloom 涨成悬空粉白大光球。
        fun distOf(s: GlowSource): Float =
            if (camX.isNaN()) 12f else hypot(s.x - camX, s.z - camZ)
        val lit = sources.filter { litFactor(hourFloat, it) > 0.05f && distOf(it) <= 48f }
        if (lit.isEmpty()) return null
        // 两组几何: 0=球体(灯笼/灶), 1=窗纸面
        val pos = Array(2) { ArrayList<Float>() }
        val nor = Array(2) { ArrayList<Float>() }
        val idx = Array(2) { ArrayList<Int>() }
        fun vert(g: Int, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Int {
            pos[g].add(x); pos[g].add(y); pos[g].add(z)
            nor[g].add(nx); nor[g].add(ny); nor[g].add(nz)
            return pos[g].size / 3 - 1
        }
        for (s in lit) {
            val f = litFactor(hourFloat, s)
            when (s.kind) {
                GlowKind.WINDOW -> {
                    val co = cos(s.yaw); val si = sin(s.yaw)
                    // 窗纸面中心在源位向屋内退 0.29m (源在墙外 0.35, 纸面贴墙外 0.06)
                    val cx = s.x - si * 0.29f; val cz = s.z - co * 0.29f
                    val hw = 0.55f * (0.4f + 0.6f * f); val hh = 0.5f
                    val corners = listOf(-hw to -hh, hw to -hh, hw to hh, -hw to hh)
                    val ids = corners.map { (lx, ly) ->
                        vert(1, cx + lx * co, s.y + ly, cz - lx * si, si, 0f, co)
                    }
                    idx[1].addAll(listOf(ids[0], ids[1], ids[2], ids[0], ids[2], ids[3]))
                }
                else -> {
                    val dist = distOf(s)
                    val nearClamp = (dist / 7f).coerceIn(0.30f, 1f)
                    val farFade = if (dist > 25f) maxOf(0.62f, 25f / dist) else 1f
                    val r = (if (s.kind == GlowKind.HEARTH) 0.085f else 0.105f) *
                        (0.55f + 0.45f * f) * nearClamp * farFade
                    val segU = 8; val segV = 5
                    val grid = Array(segV + 1) { IntArray(segU + 1) }
                    for (j in 0..segV) {
                        val phi = PI * j / segV
                        for (i in 0..segU) {
                            val th = 2 * PI * i / segU
                            val nx = (sin(phi) * cos(th)).toFloat()
                            val ny = cos(phi).toFloat()
                            val nz = (sin(phi) * sin(th)).toFloat()
                            grid[j][i] = vert(0, s.x + nx * r, s.y + ny * r * 0.88f,
                                s.z + nz * r, nx, ny, nz)
                        }
                    }
                    for (j in 0 until segV) for (i in 0 until segU) {
                        val a = grid[j][i]; val b = grid[j][i + 1]
                        val c = grid[j + 1][i + 1]; val d = grid[j + 1][i]
                        idx[0].addAll(listOf(a, b, c, a, c, d))
                    }
                }
            }
        }
        return packGlb(pos, nor, idx)
    }

    private fun packGlb(
        pos: Array<ArrayList<Float>>, nor: Array<ArrayList<Float>>,
        idx: Array<ArrayList<Int>>
    ): ByteArray {
        val bin = ByteArrayOutputStream()
        fun pad4() { while (bin.size() % 4 != 0) bin.write(0) }
        val views = StringBuilder(); val accessors = StringBuilder()
        val prims = StringBuilder()
        var viewId = 0; var accId = 0
        for (g in 0..1) {
            if (idx[g].isEmpty()) continue
            val vCount = pos[g].size / 3
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (i in 0 until vCount) {
                minX = minOf(minX, pos[g][i * 3]); maxX = maxOf(maxX, pos[g][i * 3])
                minY = minOf(minY, pos[g][i * 3 + 1]); maxY = maxOf(maxY, pos[g][i * 3 + 1])
                minZ = minOf(minZ, pos[g][i * 3 + 2]); maxZ = maxOf(maxZ, pos[g][i * 3 + 2])
            }
            pad4(); val posOff = bin.size()
            val pb = ByteBuffer.allocate(pos[g].size * 4).order(ByteOrder.LITTLE_ENDIAN)
            pos[g].forEach { pb.putFloat(it) }; bin.write(pb.array())
            pad4(); val norOff = bin.size()
            val nb = ByteBuffer.allocate(nor[g].size * 4).order(ByteOrder.LITTLE_ENDIAN)
            nor[g].forEach { nb.putFloat(it) }; bin.write(nb.array())
            pad4(); val idxOff = bin.size()
            val ib = ByteBuffer.allocate(idx[g].size * 4).order(ByteOrder.LITTLE_ENDIAN)
            idx[g].forEach { ib.putInt(it) }; bin.write(ib.array())
            if (views.isNotEmpty()) views.append(',')
            views.append("{\"buffer\":0,\"byteOffset\":$posOff,\"byteLength\":${pos[g].size * 4}},")
            views.append("{\"buffer\":0,\"byteOffset\":$norOff,\"byteLength\":${nor[g].size * 4}},")
            views.append("{\"buffer\":0,\"byteOffset\":$idxOff,\"byteLength\":${idx[g].size * 4}}")
            if (accessors.isNotEmpty()) accessors.append(',')
            accessors.append("{\"bufferView\":$viewId,\"componentType\":5126,\"count\":$vCount," +
                "\"type\":\"VEC3\",\"min\":[$minX,$minY,$minZ],\"max\":[$maxX,$maxY,$maxZ]},")
            accessors.append("{\"bufferView\":${viewId + 1},\"componentType\":5126," +
                "\"count\":$vCount,\"type\":\"VEC3\"},")
            accessors.append("{\"bufferView\":${viewId + 2},\"componentType\":5125," +
                "\"count\":${idx[g].size},\"type\":\"SCALAR\"}")
            if (prims.isNotEmpty()) prims.append(',')
            prims.append("{\"attributes\":{\"POSITION\":$accId,\"NORMAL\":${accId + 1}}," +
                "\"indices\":${accId + 2},\"material\":$g}")
            viewId += 3; accId += 3
        }
        val binBytes = bin.toByteArray()
        val materials =
            "{\"name\":\"night-lantern-glow\",\"pbrMetallicRoughness\":" +
            "{\"baseColorFactor\":[0,0,0,1],\"metallicFactor\":0,\"roughnessFactor\":1}," +
            "\"emissiveFactor\":[1.30,0.66,0.20],\"doubleSided\":true," +
            "\"extensions\":{\"KHR_materials_unlit\":{}}}," +
            "{\"name\":\"night-window-glow\",\"pbrMetallicRoughness\":" +
            "{\"baseColorFactor\":[0,0,0,1],\"metallicFactor\":0,\"roughnessFactor\":1}," +
            "\"emissiveFactor\":[1.15,0.72,0.30],\"doubleSided\":true," +
            "\"extensions\":{\"KHR_materials_unlit\":{}}}"
        val json = "{\"asset\":{\"version\":\"2.0\",\"generator\":\"wanshi-night-glow\"}," +
            "\"extensionsUsed\":[\"KHR_materials_unlit\"]," +
            "\"scene\":0,\"scenes\":[{\"nodes\":[0]}]," +
            "\"nodes\":[{\"mesh\":0,\"name\":\"night-glow\"}]," +
            "\"meshes\":[{\"primitives\":[$prims]}]," +
            "\"materials\":[$materials]," +
            "\"accessors\":[$accessors],\"bufferViews\":[$views]," +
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

    /** 发光层重建键: 0.25 游戏小时桶 + 源数, lit 集合不变不重建。 */
    fun glowKey(hourFloat: Float, sourceCount: Int,
                playerX: Float = 0f, playerZ: Float = 0f): String =
        "${(hourFloat * 4).toInt()}/$sourceCount/${(playerX / 8f).toInt()}/${(playerZ / 8f).toInt()}"
}
