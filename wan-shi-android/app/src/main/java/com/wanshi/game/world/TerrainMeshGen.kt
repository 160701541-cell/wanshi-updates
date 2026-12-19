package com.wanshi.game.world

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 施工线21：地形/河流/道路真几何生成（纯函数，无渲染依赖）。
 *
 * 根因（2026-12-19 核 main 968abce）：MacroTerrain（高程/水文 D8 汇流）与
 * RoadsSettlements（MST 道路网）逻辑层已存在，但 render3d/ui 对二者零引用；
 * VillageMesh 地面是 y=-0.08 的 560×460 平面、河是直条平面、路是直尺平面，
 * 所以玩家看到的永远是平地+直河+直路，宏观世界写了没接线。
 *
 * 本文件把逻辑层真值转成可直接上传 GPU 的网格数据：
 *  - heightfield：按 MacroTerrain.elevationAt 采样高度场，顶点色按 biome+
 *    坡度岩壁混合，法线由高度函数中心差分（与采样同源，接缝天然一致）；
 *  - riverRibbon：按 macroGrid 汇流格中心→下游中心连带，带宽随汇流量生长，
 *    河道跟地形走弯，不再是直条；
 *  - roadRibbon：按 RoadsSettlements.Road 折线贴地铺带（y=地表+0.05），
 *    路宽取 RoadClass.widthM，桥段由 hasBridge 标色区分供渲染层换桥面材质。
 *
 * 坐标：世界米制，y 为相对基准高程的起伏（baseElev=中心高程），村落建成区
 * 保持近零起伏、远山抬升，避免整村漂浮/沉降。reliefScale 默认 1.0 真比例，
 * 低配可降采样步长而非砍起伏（用户铁律：不拿低配预算砍画质）。
 */
object TerrainMeshGen {

    /** 网格数据：positions xyz / normals xyz / colors rgb（0..1）/ indices。 */
    data class MeshData(
        val positions: FloatArray,
        val normals: FloatArray,
        val colors: FloatArray,
        val indices: IntArray,
    ) {
        val vertexCount: Int get() = positions.size / 3
        val triangleCount: Int get() = indices.size / 3
    }

    // 江南色板（与 ART_BIBLE 粉墙黛瓦同源的自然色，非灰黑）：rgb 0..1
    private fun biomeColor(b: MacroTerrain.Biome): FloatArray = when (b) {
        MacroTerrain.Biome.WATER -> floatArrayOf(0.16f, 0.38f, 0.52f)
        MacroTerrain.Biome.BEACH -> floatArrayOf(0.82f, 0.74f, 0.55f)
        MacroTerrain.Biome.WETLAND -> floatArrayOf(0.38f, 0.55f, 0.38f)
        MacroTerrain.Biome.PLAINS -> floatArrayOf(0.45f, 0.62f, 0.32f)
        MacroTerrain.Biome.GRASSLAND -> floatArrayOf(0.58f, 0.66f, 0.34f)
        MacroTerrain.Biome.FOREST -> floatArrayOf(0.24f, 0.46f, 0.26f)
        MacroTerrain.Biome.BAMBOO -> floatArrayOf(0.30f, 0.58f, 0.34f)
        MacroTerrain.Biome.HILLS -> floatArrayOf(0.48f, 0.55f, 0.34f)
        MacroTerrain.Biome.MOUNTAIN -> floatArrayOf(0.52f, 0.50f, 0.48f)
        MacroTerrain.Biome.SNOW -> floatArrayOf(0.93f, 0.95f, 0.97f)
        MacroTerrain.Biome.DESERT -> floatArrayOf(0.80f, 0.68f, 0.44f)
    }

    private val ROCK = floatArrayOf(0.46f, 0.43f, 0.40f)
    private val RIVER = floatArrayOf(0.18f, 0.42f, 0.58f)
    private val ROAD_DIRT = floatArrayOf(0.62f, 0.54f, 0.40f)
    private val BRIDGE_DECK = floatArrayOf(0.55f, 0.44f, 0.32f)

    /** 相对起伏高（米）：真高程差×reliefScale，钳制防极端山体穿天。 */
    fun reliefY(seed: Long, x: Double, z: Double, baseElevM: Double, reliefScale: Double = 1.0): Double {
        val d = (MacroTerrain.elevationAt(seed, x, z) - baseElevM) * reliefScale
        return d.coerceIn(-60.0, 900.0)
    }

    /**
     * 高度场地形网格：以 (centerX,centerZ) 为中心、sizeM 见方、stepM 步长。
     * 顶点 (n+1)²，n=sizeM/stepM 取整。确定性：同 seed 同参数逐字节一致。
     */
    fun heightfield(
        seed: Long, centerX: Double, centerZ: Double,
        sizeM: Double = 1024.0, stepM: Double = 16.0, reliefScale: Double = 1.0,
    ): MeshData {
        require(sizeM > 0 && stepM > 0 && stepM <= sizeM) { "size/step 非法" }
        val n = max(1, (sizeM / stepM).toInt())
        val verts = n + 1
        val baseElev = MacroTerrain.elevationAt(seed, centerX, centerZ)
        val pos = FloatArray(verts * verts * 3)
        val nor = FloatArray(verts * verts * 3)
        val col = FloatArray(verts * verts * 3)
        val half = n * stepM / 2.0
        for (j in 0 until verts) for (i in 0 until verts) {
            val x = centerX - half + i * stepM
            val z = centerZ - half + j * stepM
            val idx = j * verts + i
            val y = reliefY(seed, x, z, baseElev, reliefScale)
            pos[idx * 3] = x.toFloat(); pos[idx * 3 + 1] = y.toFloat(); pos[idx * 3 + 2] = z.toFloat()
            // 法线：高度函数中心差分（步长同采样，接缝与邻块一致）
            val dx = (reliefY(seed, x + stepM, z, baseElev, reliefScale) -
                reliefY(seed, x - stepM, z, baseElev, reliefScale)) / (2 * stepM)
            val dz = (reliefY(seed, x, z + stepM, baseElev, reliefScale) -
                reliefY(seed, x, z - stepM, baseElev, reliefScale)) / (2 * stepM)
            val inv = 1.0 / sqrt(dx * dx + 1.0 + dz * dz)
            nor[idx * 3] = (-dx * inv).toFloat(); nor[idx * 3 + 1] = inv.toFloat(); nor[idx * 3 + 2] = (-dz * inv).toFloat()
            // 顶点色：biome 基色，坡度>0.45 向岩壁色混合（陡坡露岩，常识）
            val slope = MacroTerrain.slopeAt(seed, x, z)
            val base = biomeColor(MacroTerrain.biomeAt(seed, x, z))
            val rockMix = ((slope - 0.45) / 0.55).coerceIn(0.0, 1.0).toFloat()
            for (c in 0..2) col[idx * 3 + c] = base[c] + (ROCK[c] - base[c]) * rockMix
        }
        val idxArr = IntArray(n * n * 6)
        var k = 0
        for (j in 0 until n) for (i in 0 until n) {
            val a = j * verts + i; val b = a + 1; val c = a + verts; val d = c + 1
            idxArr[k++] = a; idxArr[k++] = c; idxArr[k++] = b
            idxArr[k++] = b; idxArr[k++] = c; idxArr[k++] = d
        }
        return MeshData(pos, nor, col, idxArr)
    }

    /** 河宽（米）：汇流格数开方生长，小溪 3m 起、大河封顶 42m。 */
    fun riverWidthM(flowCells: Int): Double =
        (3.0 + sqrt(max(0, flowCells - MacroTerrain.RIVER_FLOW_CELLS).toDouble()) * 1.6)
            .coerceIn(3.0, 42.0)

    /**
     * 河道带：区域内每个 isRiver 宏观格向下游格中心连一段带，
     * 带面贴地表下沉 0.35m（河床低于两岸），法线朝上。
     * 跨区下游格坐标由 macroGrid 光环给出，边界不断头。
     */
    fun riverRibbon(seed: Long, region: RegionCoord, baseElevM: Double, reliefScale: Double = 1.0): MeshData {
        val cells = MacroTerrain.macroGrid(seed, region).filter { it.isRiver && !it.isSink }
        val pos = FloatArray(cells.size * 4 * 3)
        val nor = FloatArray(cells.size * 4 * 3)
        val col = FloatArray(cells.size * 4 * 3)
        val idxArr = IntArray(cells.size * 6)
        cells.forEachIndexed { s, cell ->
            val x0 = cell.centerX; val z0 = cell.centerZ
            val x1 = (cell.flowToGx + 0.5) * WorldSchema.MACRO_CELL_M
            val z1 = (cell.flowToGz + 0.5) * WorldSchema.MACRO_CELL_M
            val len = max(1.0, sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0)))
            val px = -(z1 - z0) / len; val pz = (x1 - x0) / len // 垂直方向
            val hw = riverWidthM(cell.flowCells) / 2.0
            val y0 = reliefY(seed, x0, z0, baseElevM, reliefScale) - 0.35
            val y1 = reliefY(seed, x1, z1, baseElevM, reliefScale) - 0.35
            val corners = arrayOf(
                doubleArrayOf(x0 - px * hw, y0, z0 - pz * hw),
                doubleArrayOf(x0 + px * hw, y0, z0 + pz * hw),
                doubleArrayOf(x1 - px * hw, y1, z1 - pz * hw),
                doubleArrayOf(x1 + px * hw, y1, z1 + pz * hw),
            )
            for (v in 0..3) {
                val vi = s * 4 + v
                pos[vi * 3] = corners[v][0].toFloat()
                pos[vi * 3 + 1] = corners[v][1].toFloat()
                pos[vi * 3 + 2] = corners[v][2].toFloat()
                nor[vi * 3 + 1] = 1f
                for (c in 0..2) col[vi * 3 + c] = RIVER[c]
            }
            val a = s * 4
            idxArr[s * 6] = a; idxArr[s * 6 + 1] = a + 2; idxArr[s * 6 + 2] = a + 1
            idxArr[s * 6 + 3] = a + 1; idxArr[s * 6 + 4] = a + 2; idxArr[s * 6 + 5] = a + 3
        }
        return MeshData(pos, nor, col, idxArr)
    }

    /**
     * 道路带：折线逐段贴地（y=地表+0.05 防 z-fight），宽=RoadClass.widthM。
     * hasBridge 的路整段用桥面色标示，渲染层据此换桥面/栏杆材质。
     */
    fun roadRibbon(
        seed: Long, roads: List<RoadsSettlements.Road>,
        baseElevM: Double, reliefScale: Double = 1.0,
    ): MeshData {
        val segCount = roads.sumOf { max(0, it.points.size - 1) }
        val pos = FloatArray(segCount * 4 * 3)
        val nor = FloatArray(segCount * 4 * 3)
        val col = FloatArray(segCount * 4 * 3)
        val idxArr = IntArray(segCount * 6)
        var s = 0
        for (road in roads) {
            val hw = road.roadClass.widthM / 2.0
            val color = if (road.hasBridge) BRIDGE_DECK else ROAD_DIRT
            for (i in 0 until road.points.size - 1) {
                val p0 = road.points[i]; val p1 = road.points[i + 1]
                val len = max(1.0, sqrt((p1.x - p0.x) * (p1.x - p0.x) + (p1.z - p0.z) * (p1.z - p0.z)))
                val px = -(p1.z - p0.z) / len; val pz = (p1.x - p0.x) / len
                val y0 = reliefY(seed, p0.x, p0.z, baseElevM, reliefScale) + 0.05
                val y1 = reliefY(seed, p1.x, p1.z, baseElevM, reliefScale) + 0.05
                val corners = arrayOf(
                    doubleArrayOf(p0.x - px * hw, y0, p0.z - pz * hw),
                    doubleArrayOf(p0.x + px * hw, y0, p0.z + pz * hw),
                    doubleArrayOf(p1.x - px * hw, y1, p1.z - pz * hw),
                    doubleArrayOf(p1.x + px * hw, y1, p1.z + pz * hw),
                )
                for (v in 0..3) {
                    val vi = s * 4 + v
                    pos[vi * 3] = corners[v][0].toFloat()
                    pos[vi * 3 + 1] = corners[v][1].toFloat()
                    pos[vi * 3 + 2] = corners[v][2].toFloat()
                    nor[vi * 3 + 1] = 1f
                    for (c in 0..2) col[vi * 3 + c] = color[c]
                }
                val a = s * 4
                idxArr[s * 6] = a; idxArr[s * 6 + 1] = a + 2; idxArr[s * 6 + 2] = a + 1
                idxArr[s * 6 + 3] = a + 1; idxArr[s * 6 + 4] = a + 2; idxArr[s * 6 + 5] = a + 3
                s++
            }
        }
        return MeshData(pos, nor, col, idxArr)
    }

    /** 起伏幅度（米）：验收用——平地冒充地形时此值为 0，门禁直接判红。 */
    fun reliefRangeM(mesh: MeshData): Double {
        if (mesh.vertexCount == 0) return 0.0
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        var i = 1
        while (i < mesh.positions.size) {
            val y = mesh.positions[i]
            if (y < lo) lo = y
            if (y > hi) hi = y
            i += 3
        }
        return (hi - lo).toDouble()
    }

    /** 索引合法性自检：全部落在 [0,vertexCount)，渲染层上传前调用。 */
    fun indicesValid(mesh: MeshData): Boolean =
        mesh.indices.all { it in 0 until mesh.vertexCount } &&
            mesh.normals.size == mesh.positions.size &&
            mesh.colors.size == mesh.positions.size

    /** 建议采样步长：近景 8m、远景 32m（降步长不砍起伏）。 */
    fun stepForDistanceM(distanceM: Double): Double = when {
        distanceM < 300.0 -> 8.0
        distanceM < 1200.0 -> 16.0
        else -> 32.0
    }

    internal fun clamp01(v: Double): Double = min(1.0, max(0.0, v))
}
