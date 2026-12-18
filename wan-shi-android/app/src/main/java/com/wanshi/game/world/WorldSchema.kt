package com.wanshi.game.world

import kotlin.math.floor

/**
 * PG0 程序化世界 schema：种子 / 坐标 / 区块 / 分层子种子。
 *
 * 铁律（确定性）：
 *  - 世界只由 (worldSeed, 世界坐标) 决定，与生成顺序、调用次数、缓存无关；
 *  - 不用全局 Random、不用 String.hashCode 派生地形（旧 WorldGen 的地点字符串
 *    哈希只服务单村场景，大世界一律走本 schema）；
 *  - PRNG 与哈希算法自有实现并钉死测试向量，升级 Kotlin/JVM 不换世界；
 *  - 每层（地形/水文/生态/资源/聚落/道路）独立子种子：加一层装饰不重排其他层。
 *
 * 尺度：1 单位 = 1 米。区块 256m（流式加载单位），区域 4096m = 16×16 区块
 * （宏观地形/水文/聚落图单位），宏观格 64m（水文汇流单位）。
 */
object WorldSchema {
    const val VERSION = 1
    const val CHUNK_M = 256
    const val REGION_CHUNKS = 16
    const val REGION_M = CHUNK_M * REGION_CHUNKS // 4096
    const val MACRO_CELL_M = 64
    const val MACRO_CELLS_PER_REGION = REGION_M / MACRO_CELL_M // 64

    enum class Layer(val salt: Long) {
        TERRAIN(0x243F6A8885A308D3L),
        MOISTURE(0x13198A2E03707344L),
        HYDRO(0xA4093822299F31D0uL.toLong()),
        ECOLOGY(0x082EFA98EC4E6C89L),
        RESOURCE(0x452821E638D01377L),
        SETTLEMENT(0xBE5466CF34E90C6CuL.toLong()),
        ROAD(0xC0AC29B7C97C50DDuL.toLong()),
        NAME(0x3F84D5B5B5470917L),
    }

    /** SplitMix64：序列自有，跨版本不变。首值由单测钉死。 */
    class SplitMix64(seed: Long) {
        private var state: Long = seed
        fun nextLong(): Long {
            state += GOLDEN
            return mix64(state)
        }
        /** [0, bound) 无模偏。 */
        fun nextInt(bound: Int): Int {
            require(bound > 0)
            val limit = Long.MAX_VALUE - (Long.MAX_VALUE % bound)
            while (true) {
                val v = nextLong() ushr 1
                if (v < limit) return (v % bound).toInt()
            }
        }
        fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / (1L shl 53).toDouble()
        companion object { const val GOLDEN: Long = -7046029254386353131L } // 0x9E3779B97F4A7C15
    }

    fun mix64(z0: Long): Long {
        var z = z0
        z = (z xor (z ushr 30)) * -4658895280553007687L // 0xBF58476D1CE4E5B9
        z = (z xor (z ushr 27)) * -7723592293110705685L // 0x94D049BB133111EB
        return z xor (z ushr 31)
    }

    /** (seed, layer, 整数坐标…) → 稳定哈希。坐标先乘大质数再 mix，避免相邻格相关。 */
    fun hash(seed: Long, layer: Layer, a: Long, b: Long, c: Long = 0L): Long {
        var h = mix64(seed xor layer.salt)
        h = mix64(h xor (a * -7046029254386353131L))
        h = mix64(h xor (b * -4658895280553007687L))
        if (c != 0L) h = mix64(h xor (c * -7723592293110705685L))
        return h
    }

    /** [0,1) 稳定小数，53 位精度。 */
    fun hash01(seed: Long, layer: Layer, a: Long, b: Long, c: Long = 0L): Double =
        (hash(seed, layer, a, b, c) ushr 11).toDouble() / (1L shl 53).toDouble()

    fun subSeed(seed: Long, layer: Layer, a: Long, b: Long): Long = hash(seed, layer, a, b)

    /** FNV-1a 64 内容摘要（hex），给区块/区域做确定性对账与存档校验。 */
    fun digest(text: String): String {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (ch in text) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        return java.lang.Long.toUnsignedString(h, 16).padStart(16, '0')
    }
}

data class ChunkCoord(val cx: Int, val cz: Int) {
    val originX: Double get() = cx.toDouble() * WorldSchema.CHUNK_M
    val originZ: Double get() = cz.toDouble() * WorldSchema.CHUNK_M
    val centerX: Double get() = originX + WorldSchema.CHUNK_M / 2.0
    val centerZ: Double get() = originZ + WorldSchema.CHUNK_M / 2.0
    val region: RegionCoord get() = RegionCoord(
        Math.floorDiv(cx, WorldSchema.REGION_CHUNKS),
        Math.floorDiv(cz, WorldSchema.REGION_CHUNKS),
    )
    fun neighbors(): List<ChunkCoord> = listOf(
        ChunkCoord(cx + 1, cz), ChunkCoord(cx - 1, cz),
        ChunkCoord(cx, cz + 1), ChunkCoord(cx, cz - 1),
    )
    override fun toString(): String = "chunk($cx,$cz)"
}

data class RegionCoord(val rx: Int, val rz: Int) {
    val originX: Double get() = rx.toDouble() * WorldSchema.REGION_M
    val originZ: Double get() = rz.toDouble() * WorldSchema.REGION_M
    val centerX: Double get() = originX + WorldSchema.REGION_M / 2.0
    val centerZ: Double get() = originZ + WorldSchema.REGION_M / 2.0
    override fun toString(): String = "region($rx,$rz)"
}

data class WorldPoint(val x: Double, val z: Double) {
    val chunk: ChunkCoord get() = chunkOf(x, z)
    val region: RegionCoord get() = regionOf(x, z)
}

/** 世界坐标 → 区块。负坐标用 floor 语义：(-1,-1) 属 chunk(-1,-1) 不是 (0,0)。 */
fun chunkOf(x: Double, z: Double): ChunkCoord = ChunkCoord(
    floor(x / WorldSchema.CHUNK_M).toInt(),
    floor(z / WorldSchema.CHUNK_M).toInt(),
)

fun regionOf(x: Double, z: Double): RegionCoord = RegionCoord(
    floor(x / WorldSchema.REGION_M).toInt(),
    floor(z / WorldSchema.REGION_M).toInt(),
)
