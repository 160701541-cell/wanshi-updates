package com.wanshi.game.world

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * PG1 宏观地形 + 水文。
 *
 * 高程/湿度/温度是世界坐标的纯函数（值噪声 fBm，整数格点哈希），所以任意
 * 区块边界两侧采样天然严丝合缝，不需要接缝修补。水文在区域宏观格（64m）
 * 上做 D8 汇流：每格流向最低邻格，汇流量沿下游单调累积，超阈值成河，
 * 洼地汇流成湖。区域外扩 1 格光环算流向，跨区河流在边界处不断头（下游
 * 指向邻区格子，邻区以同一高程函数接续）。
 */
object MacroTerrain {

    enum class Biome(val label: String) {
        WATER("水域"), BEACH("滩涂"), WETLAND("湿地"), PLAINS("平原"),
        GRASSLAND("草原"), FOREST("林地"), BAMBOO("竹林"), HILLS("丘陵"),
        MOUNTAIN("山地"), SNOW("雪峰"), DESERT("荒漠"),
    }

    const val SEA_LEVEL_M = 0.0
    /** 汇流格数阈值：≥此值成河（64m 格，40 格≈上游汇水 16 公顷量级起河）。 */
    const val RIVER_FLOW_CELLS = 70
    const val LAKE_FLOW_CELLS = 25

    // ---- 值噪声 fBm：格点哈希 + smoothstep 双线性，输出约 [-1,1] ----
    private fun lattice(seed: Long, layer: WorldSchema.Layer, ix: Long, iz: Long): Double =
        WorldSchema.hash01(seed, layer, ix, iz) * 2.0 - 1.0

    private fun valueNoise(seed: Long, layer: WorldSchema.Layer, x: Double, z: Double, wavelengthM: Double): Double {
        val gx = x / wavelengthM
        val gz = z / wavelengthM
        val ix = Math.floor(gx).toLong()
        val iz = Math.floor(gz).toLong()
        val fx = gx - ix
        val fz = gz - iz
        val sx = fx * fx * (3 - 2 * fx)
        val sz = fz * fz * (3 - 2 * fz)
        val a = lattice(seed, layer, ix, iz)
        val b = lattice(seed, layer, ix + 1, iz)
        val c = lattice(seed, layer, ix, iz + 1)
        val d = lattice(seed, layer, ix + 1, iz + 1)
        return (a + (b - a) * sx) + ((c + (d - c) * sx) - (a + (b - a) * sx)) * sz
    }

    private fun fbm(seed: Long, layer: WorldSchema.Layer, x: Double, z: Double): Double {
        // 大陆架→山系→丘陵→细节；振幅归一，相关性靠分层盐隔离（湿度另层）。
        var sum = 0.0
        var amp = 1.0
        var wave = 8192.0
        var norm = 0.0
        repeat(5) {
            sum += amp * valueNoise(seed, layer, x, z, wave)
            norm += amp
            amp *= 0.5
            wave *= 0.5
        }
        return sum / norm
    }

    /** 高程（米）。负=水下。平原宽、山地陡：正侧平方放大，负侧浅海盆。 */
    fun elevationAt(seed: Long, x: Double, z: Double): Double {
        val n = fbm(seed, WorldSchema.Layer.TERRAIN, x, z)
        val ridge = 1.0 - abs(valueNoise(seed, WorldSchema.Layer.TERRAIN, x + 31337.0, z - 17171.0, 3072.0))
        return if (n < 0) 22.0 + n * 170.0
        else 22.0 + n * 110.0 + n * n * ridge * ridge * 1500.0
    }

    /** 湿度 [0,1]：独立噪声层 + 近海增湿。 */
    fun moistureAt(seed: Long, x: Double, z: Double): Double =
        moistureFrom(seed, x, z, elevationAt(seed, x, z))

    internal fun moistureFrom(seed: Long, x: Double, z: Double, elev: Double): Double {
        val n = fbm(seed, WorldSchema.Layer.MOISTURE, x, z) // [-1,1]
        val coastal = if (elev < 40.0) 0.18 else 0.0
        val alpineDry = if (elev > 700.0) -0.15 else 0.0
        return (0.5 + n * 0.42 + coastal + alpineDry).coerceIn(0.0, 1.0)
    }

    /** 气温（℃）：纬度（z 向北变冷）+ 海拔直减率 6.5℃/km。 */
    fun temperatureAt(seed: Long, x: Double, z: Double): Double {
        val latCooling = abs(z) / 1000.0 * 0.55 // 每北/南 1km 降 0.55℃（游戏尺度压缩）
        val lapse = max(0.0, elevationAt(seed, x, z)) * 0.0065
        return 26.0 - latCooling - lapse
    }

    /** 坡度（rise/run，0=平，1=45°），32m 步长中心差分。 */
    fun slopeAt(seed: Long, x: Double, z: Double): Double {
        val d = 32.0
        val dx = (elevationAt(seed, x + d, z) - elevationAt(seed, x - d, z)) / (2 * d)
        val dz = (elevationAt(seed, x, z + d) - elevationAt(seed, x, z - d)) / (2 * d)
        return sqrt(dx * dx + dz * dz)
    }

    fun biomeAt(seed: Long, x: Double, z: Double): Biome {
        val elev = elevationAt(seed, x, z)
        if (elev < SEA_LEVEL_M) return Biome.WATER
        val temp = temperatureAt(seed, x, z)
        val moist = moistureAt(seed, x, z)
        val slope = slopeAt(seed, x, z)
        return when {
            elev < 2.5 -> Biome.BEACH
            temp < 0.0 && elev > 500.0 -> Biome.SNOW
            elev > 750.0 -> Biome.MOUNTAIN
            elev > 380.0 || slope > 0.55 -> Biome.HILLS
            moist > 0.78 && elev < 30.0 && slope < 0.08 -> Biome.WETLAND
            moist < 0.24 && temp > 18.0 -> Biome.DESERT
            moist > 0.66 && temp in 14.0..27.0 && elev < 260.0 -> Biome.BAMBOO
            moist > 0.52 -> Biome.FOREST
            moist < 0.36 -> Biome.GRASSLAND
            else -> Biome.PLAINS
        }
    }

    fun isWater(seed: Long, x: Double, z: Double): Boolean = elevationAt(seed, x, z) < SEA_LEVEL_M

    /** 肥力 [0,1]：低平湿润近水最高，陡坡/高山/荒漠趋零。聚落与农田共用。 */
    fun fertilityAt(seed: Long, x: Double, z: Double): Double {
        val elev = elevationAt(seed, x, z)
        return fertilityFrom(seed, x, z, elev, slopeAt(seed, x, z))
    }

    internal fun fertilityFrom(seed: Long, x: Double, z: Double, elev: Double, slope: Double): Double {
        if (elev < 1.0) return 0.0
        val moist = moistureFrom(seed, x, z, elev)
        val elevFactor = (1.0 - max(0.0, elev - 120.0) / 600.0).coerceIn(0.0, 1.0)
        val slopeFactor = (1.0 - slope / 0.45).coerceIn(0.0, 1.0)
        val moistFactor = 1.0 - abs(moist - 0.58) * 1.5
        return (elevFactor * slopeFactor * max(0.0, moistFactor)).coerceIn(0.0, 1.0)
    }

    // ---- 水文：区域宏观格 D8 汇流 ----
    data class MacroCell(
        val gx: Int, val gz: Int, // 全球宏观格坐标（64m）
        val centerX: Double, val centerZ: Double,
        val elevationM: Double,
        val flowToGx: Int, val flowToGz: Int, // ==自身 表示洼地/出海口
        val flowCells: Int, // 上游汇流格数（含自身）
        val isRiver: Boolean,
        val isLake: Boolean,
    ) {
        val isSink: Boolean get() = flowToGx == gx && flowToGz == gz
    }

    // 纯函数结果缓存：只加速，不改变结果；上限 8 区防内存涨。
    private val cache = object : LinkedHashMap<Pair<Long, RegionCoord>, List<MacroCell>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<Long, RegionCoord>, List<MacroCell>>) = size > 8
    }

    /** 区域内 64×64 宏观格（含水文）。光环 1 格参与流向判定但不返回。 */
    @Synchronized
    fun macroGrid(seed: Long, region: RegionCoord): List<MacroCell> {
        cache[seed to region]?.let { return it }
        val n = WorldSchema.MACRO_CELLS_PER_REGION
        val halo = n + 2
        val baseGx = region.rx * n - 1
        val baseGz = region.rz * n - 1
        val elev = DoubleArray(halo * halo)
        for (j in 0 until halo) for (i in 0 until halo) {
            val cx = (baseGx + i + 0.5) * WorldSchema.MACRO_CELL_M
            val cz = (baseGz + j + 0.5) * WorldSchema.MACRO_CELL_M
            elev[j * halo + i] = elevationAt(seed, cx, cz)
        }
        // D8：流向最低邻格（严格更低）；无更低者为洼地/海面。
        val flowTo = IntArray(halo * halo) { it }
        val dirs = arrayOf(-1 to -1, 0 to -1, 1 to -1, -1 to 0, 1 to 0, -1 to 1, 0 to 1, 1 to 1)
        for (j in 0 until halo) for (i in 0 until halo) {
            val idx = j * halo + i
            var best = idx
            var bestElev = elev[idx]
            for ((di, dj) in dirs) {
                val ni = i + di; val nj = j + dj
                if (ni !in 0 until halo || nj !in 0 until halo) continue
                val nIdx = nj * halo + ni
                // 斜向距离更远：以落差/距离比选最陡，避免斜向偏袒。
                val drop = (elev[idx] - elev[nIdx]) / if (di != 0 && dj != 0) 1.4142 else 1.0
                val bestDrop = (elev[idx] - bestElev) / if (best == idx) 1.0 else 1.0
                if (elev[nIdx] < elev[idx] && drop > bestDrop) { best = nIdx; bestElev = elev[nIdx] }
            }
            flowTo[idx] = best
        }
        // 按高程降序累积汇流：上游必高于下游，一遍完成、无环（严格下降）。
        val flow = IntArray(halo * halo) { 1 }
        val order = (0 until halo * halo).sortedByDescending { elev[it] }
        for (idx in order) {
            val to = flowTo[idx]
            if (to != idx) flow[to] += flow[idx]
        }
        val cells = ArrayList<MacroCell>(n * n)
        for (j in 1..n) for (i in 1..n) {
            val idx = j * halo + i
            val to = flowTo[idx]
            val gx = baseGx + i; val gz = baseGz + j
            val sink = to == idx
            cells += MacroCell(
                gx = gx, gz = gz,
                centerX = (gx + 0.5) * WorldSchema.MACRO_CELL_M,
                centerZ = (gz + 0.5) * WorldSchema.MACRO_CELL_M,
                elevationM = elev[idx],
                flowToGx = baseGx + (to % halo), flowToGz = baseGz + (to / halo),
                flowCells = flow[idx],
                isRiver = flow[idx] >= RIVER_FLOW_CELLS && elev[idx] >= SEA_LEVEL_M,
                isLake = sink && flow[idx] >= LAKE_FLOW_CELLS && elev[idx] >= SEA_LEVEL_M,
            )
        }
        cache[seed to region] = cells
        return cells
    }

    fun macroCellAt(seed: Long, x: Double, z: Double): MacroCell {
        val gx = Math.floor(x / WorldSchema.MACRO_CELL_M).toInt()
        val gz = Math.floor(z / WorldSchema.MACRO_CELL_M).toInt()
        val region = regionOf(x, z)
        val n = WorldSchema.MACRO_CELLS_PER_REGION
        val lx = gx - region.rx * n
        val lz = gz - region.rz * n
        return macroGrid(seed, region)[lz * n + lx]
    }

    fun isRiverAt(seed: Long, x: Double, z: Double): Boolean = macroCellAt(seed, x, z).isRiver

    /** 大河/水面（需桥，区别于可涉水小溪）：水面、湖、汇流≥180 格的河段。 */
    fun isMajorWaterAt(seed: Long, x: Double, z: Double): Boolean {
        if (isWater(seed, x, z)) return true
        val cell = macroCellAt(seed, x, z)
        return cell.isLake || (cell.isRiver && cell.flowCells >= 180)
    }
    fun isLakeAt(seed: Long, x: Double, z: Double): Boolean = macroCellAt(seed, x, z).isLake

    /** 到最近水面/河道的近似距离（米）：宏观格环形搜索，上限 1024m，超限返回上限。 */
    fun waterDistanceM(seed: Long, x: Double, z: Double): Double {
        if (isWater(seed, x, z) || isRiverAt(seed, x, z)) return 0.0
        val step = WorldSchema.MACRO_CELL_M.toDouble()
        for (ring in 1..16) {
            val r = ring * step
            for (k in 0 until 8) {
                val ang = k * Math.PI / 4.0
                val sx = x + kotlin.math.cos(ang) * r
                val sz = z + kotlin.math.sin(ang) * r
                if (isWater(seed, sx, sz) || isRiverAt(seed, sx, sz)) return r
            }
        }
        return 1024.0
    }

    /** 区块地形摘要：17×17 采样（16m 步），边界点与邻区块共享同一世界坐标。 */
    data class ChunkTerrain(
        val coord: ChunkCoord,
        val minElevM: Double, val maxElevM: Double, val meanElevM: Double,
        val waterFraction: Double,
        val biomeCounts: Map<Biome, Int>,
        val riverCells: Int,
        val borderElevations: List<Double>, // 四边采样（上/右/下/左各 17），接缝对账用
    )

    fun chunkTerrain(seed: Long, coord: ChunkCoord): ChunkTerrain {
        val steps = 16
        var minE = Double.MAX_VALUE; var maxE = -Double.MAX_VALUE; var sum = 0.0; var water = 0
        val biomes = mutableMapOf<Biome, Int>()
        val border = ArrayList<Double>(68)
        for (j in 0..steps) for (i in 0..steps) {
            val x = coord.originX + i * (WorldSchema.CHUNK_M / steps).toDouble()
            val z = coord.originZ + j * (WorldSchema.CHUNK_M / steps).toDouble()
            val e = elevationAt(seed, x, z)
            minE = min(minE, e); maxE = max(maxE, e); sum += e
            if (e < SEA_LEVEL_M) water++
            val b = biomeAt(seed, x, z)
            biomes[b] = (biomes[b] ?: 0) + 1
            if (j == 0 || i == steps || j == steps || i == 0) border += e
        }
        val total = (steps + 1) * (steps + 1)
        val rivers = macroGrid(seed, coord.region).count {
            it.isRiver && chunkOf(it.centerX, it.centerZ) == coord
        }
        return ChunkTerrain(
            coord, minE, maxE, sum / total, water.toDouble() / total,
            biomes.toSortedMap(compareBy { it.ordinal }), rivers, border,
        )
    }
}
