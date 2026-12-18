package com.wanshi.game.world

/**
 * PG0–PG3 统一入口：一个区块的完整程序化内容 + 内容摘要。
 * 渲染/玩法层只消费这里与各层纯函数，不再自带随机。
 */
object ProceduralWorld {

    data class ChunkWorld(
        val seed: Long,
        val coord: ChunkCoord,
        val schemaVersion: Int,
        val terrain: MacroTerrain.ChunkTerrain,
        val ecology: EcologyResources.ChunkEcology,
        val settlements: List<RoadsSettlements.Settlement>, // 中心落在本区块
        val roads: List<RoadsSettlements.Road>, // 折线穿过本区块（外扩 128m）
        val digest: String,
    )

    fun generateChunk(seed: Long, coord: ChunkCoord): ChunkWorld {
        val terrain = MacroTerrain.chunkTerrain(seed, coord)
        val ecology = EcologyResources.chunkEcology(seed, coord)
        val settlements = RoadsSettlements.settlementsInRegion(seed, coord.region)
            .filter { chunkOf(it.x, it.z) == coord }
        val roads = RoadsSettlements.roadsInRegion(seed, coord.region).filter { road ->
            road.points.any { p ->
                p.x >= coord.originX - 128.0 && p.x < coord.originX + WorldSchema.CHUNK_M + 128.0 &&
                    p.z >= coord.originZ - 128.0 && p.z < coord.originZ + WorldSchema.CHUNK_M + 128.0
            }
        }
        // 摘要只吃量化后的稳定字段：浮点末位差异不换摘要，内容真变必换。
        fun q(v: Double): Long = Math.round(v * 100.0)
        val sb = StringBuilder()
        sb.append("v").append(WorldSchema.VERSION).append('|').append(seed).append('|')
            .append(coord.cx).append(',').append(coord.cz).append('|')
            .append(q(terrain.minElevM)).append(',').append(q(terrain.maxElevM)).append(',')
            .append(q(terrain.meanElevM)).append(',').append(q(terrain.waterFraction)).append(',')
            .append(terrain.riverCells).append('|')
        for ((b, c) in terrain.biomeCounts) sb.append(b.ordinal).append(':').append(c).append(';')
        sb.append('|')
        for (n in ecology.nodes) {
            sb.append(n.id).append(':').append(n.kind.ordinal).append(':')
                .append(n.amount).append(':').append(n.quality).append(';')
        }
        sb.append('|')
        for (s in settlements) sb.append(s.id).append(':').append(s.population).append(';')
        sb.append('|')
        for (r in roads) sb.append(r.id).append(':').append(q(r.lengthM)).append(';')
        return ChunkWorld(
            seed, coord, WorldSchema.VERSION, terrain, ecology, settlements, roads,
            WorldSchema.digest(sb.toString()),
        )
    }

    /** 区域摘要：16×16 区块摘要再摘要，策划/QA 一行对账整区是否漂移。 */
    fun regionDigest(seed: Long, region: RegionCoord): String {
        val sb = StringBuilder()
        for (cz in 0 until WorldSchema.REGION_CHUNKS) {
            for (cx in 0 until WorldSchema.REGION_CHUNKS) {
                val coord = ChunkCoord(
                    region.rx * WorldSchema.REGION_CHUNKS + cx,
                    region.rz * WorldSchema.REGION_CHUNKS + cz,
                )
                sb.append(generateChunk(seed, coord).digest).append(';')
            }
        }
        return WorldSchema.digest(sb.toString())
    }
}
