package com.wanshi.game

import kotlin.math.floor
import kotlin.math.hypot

/**
 * v0.4.1 活动空间 + 区块流式（用户追加：出不了村/远处预加载/最好不要淘汰）。
 * - 世界坐标米制，128m 区块，种子生成（地形/河/路/聚落由种子连续派生）。
 * - 预加载三环 LOD：近景全精度 / 中景简化 / 远景剪影；预加载半径随速度
 *   扩大（策划速度视觉规格：加载半径 = 220 + 速度×22 米），按移动方向预测预取。
 * - 走过的世界永不淘汰：内存只留近景（LRU 上限），远处区块以种子+delta
 *   落盘持久缓存，回来读盘恢复原样（含破坏/修建改动），不重新生成不丢失。
 */
object WorldStream {
    const val CHUNK_M = 128.0

    data class ChunkCoord(val cx: Int, val cy: Int) {
        fun key(seed: Int) = "$seed:$cx,$cy"
    }

    enum class Lod { FULL, MID, SILHOUETTE, NONE }

    fun chunkOf(xM: Double, yM: Double) = ChunkCoord(
        floor(xM / CHUNK_M).toInt(), floor(yM / CHUNK_M).toInt())

    /** 策划加载半径：220 + 速度×22（御剑高速预加载环自动扩大）。 */
    fun preloadRadiusM(speedMs: Double): Double = 220.0 + speedMs.coerceAtLeast(0.0) * 22.0

    fun lodFor(distM: Double, speedMs: Double): Lod {
        val r = preloadRadiusM(speedMs)
        return when {
            distM <= r * 0.35 -> Lod.FULL
            distM <= r * 0.70 -> Lod.MID
            distM <= r -> Lod.SILHOUETTE
            else -> Lod.NONE
        }
    }

    /**
     * 预测预取集合：当前位置预加载环 + 沿速度方向前探（速度越快探得越远），
     * 后台线程按此集合异步生成，主线程只贴已就绪区块，无白屏无弹出。
     */
    fun prefetchSet(xM: Double, yM: Double, vxMs: Double, vyMs: Double): Set<ChunkCoord> {
        val speed = hypot(vxMs, vyMs)
        val r = preloadRadiusM(speed)
        // 前探中心：未来 6 秒位置（高速御剑提前备好前方区块）
        val px = xM + vxMs * 6.0; val py = yM + vyMs * 6.0
        val out = HashSet<ChunkCoord>()
        val c0 = chunkOf(px - r, py - r); val c1 = chunkOf(px + r, py + r)
        for (cx in c0.cx..c1.cx) for (cy in c0.cy..c1.cy) {
            val centerX = (cx + 0.5) * CHUNK_M; val centerY = (cy + 0.5) * CHUNK_M
            if (hypot(centerX - px, centerY - py) <= r + CHUNK_M * 0.71)
                out += ChunkCoord(cx, cy)
        }
        return out
    }

    /**
     * 区块 delta 持久层：只存与种子生成不同的改动（破坏/修建/残骸），
     * 编码为紧凑字符串落盘；永不淘汰玩家足迹，磁盘上限只提示不删。
     */
    class DeltaStore {
        private val deltas = HashMap<String, MutableMap<String, String>>()
        val visitedChunks: Set<String> get() = deltas.keys
        fun record(chunkKey: String, entityId: String, change: String) {
            deltas.getOrPut(chunkKey) { HashMap() }[entityId] = change
        }
        fun changes(chunkKey: String): Map<String, String> =
            deltas[chunkKey]?.toMap() ?: emptyMap()
        private val encoder = java.util.Base64.getUrlEncoder().withoutPadding()
        private val decoder = java.util.Base64.getUrlDecoder()

        private fun pack(value: String): String =
            encoder.encodeToString(value.toByteArray(Charsets.UTF_8))

        private fun unpack(value: String): String =
            String(decoder.decode(value), Charsets.UTF_8)

        /**
         * v1 length-independent record format. URL-safe Base64 makes tabs/newlines,
         * separators, equals signs and arbitrary Unicode unambiguous.
         * Stable sorting keeps save diffs reproducible.
         */
        fun encode(): String = buildString {
            append("wsd1")
            for ((chunk, entities) in deltas.toSortedMap()) {
                for ((entity, change) in entities.toSortedMap()) {
                    append('\n').append(pack(chunk)).append('\t')
                        .append(pack(entity)).append('\t').append(pack(change))
                }
            }
        }

        enum class DecodeResult { EMPTY, V1, LEGACY_V0, INVALID }

        /**
         * Decode transactionally: malformed/unknown version data never partially replaces
         * the currently loaded world deltas. V1 rows are strict; legacy v0 remains readable.
         */
        fun decode(text: String): DecodeResult {
            if (text.isBlank()) {
                deltas.clear()
                return DecodeResult.EMPTY
            }
            val lines = text.lineSequence().toList()
            val decoded = HashMap<String, MutableMap<String, String>>()
            when (lines.firstOrNull()) {
                "wsd1" -> {
                    for (line in lines.drop(1)) {
                        if (line.isBlank()) continue
                        val fields = line.split('\t')
                        if (fields.size != 3) return DecodeResult.INVALID
                        val row = runCatching {
                            Triple(unpack(fields[0]), unpack(fields[1]), unpack(fields[2]))
                        }.getOrNull() ?: return DecodeResult.INVALID
                        if (row.first.isBlank() || row.second.isBlank()) return DecodeResult.INVALID
                        decoded.getOrPut(row.first) { HashMap() }[row.second] = row.third
                    }
                    deltas.clear()
                    deltas.putAll(decoded)
                    return DecodeResult.V1
                }
                null -> return DecodeResult.EMPTY
                else -> {
                    // A version-looking header must not be mistaken for a legacy chunk key.
                    if (lines.first().matches(Regex("wsd\\d+"))) return DecodeResult.INVALID
                    for (line in lines) {
                        if (line.isBlank()) continue
                        val parts = line.split("|", limit = 2)
                        val chunk = parts[0]
                        if (chunk.isBlank()) return DecodeResult.INVALID
                        val changes = HashMap<String, String>()
                        val rest = parts.getOrElse(1) { "" }
                        if (rest.isNotEmpty()) for (pair in rest.split(";")) {
                            val i = pair.indexOf('=')
                            if (i > 0) changes[pair.substring(0, i)] = pair.substring(i + 1)
                        }
                        decoded[chunk] = changes
                    }
                    deltas.clear()
                    deltas.putAll(decoded)
                    return DecodeResult.LEGACY_V0
                }
            }
        }
        /** 缓存体积统计（字节，UTF-8 估算）。 */
        fun sizeBytes(): Int = encode().toByteArray(Charsets.UTF_8).size
    }

    /** 内存近景缓存：只淘汰内存副本，磁盘 delta 永不淘汰。 */
    class MemoryCache<T>(private val cap: Int = 64) {
        private val map = LinkedHashMap<String, T>(cap, 0.75f, true)
        var hits = 0; var misses = 0
        fun get(key: String): T? {
            val v = map[key]
            if (v != null) hits++ else misses++
            return v
        }
        fun put(key: String, value: T) {
            map[key] = value
            while (map.size > cap) map.remove(map.keys.first())
        }
        fun hitRate(): Double = if (hits + misses == 0) 1.0
            else hits.toDouble() / (hits + misses)
        val size: Int get() = map.size
    }
}
