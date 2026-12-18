package com.wanshi.game.world

/**
 * PG2 生态与资源节点。
 *
 * 每区块 8×8 抖动格（32m）：每格由 (seed, 格坐标) 独立哈希决定有无/种类，
 * 不依赖遍历顺序——先生成哪块、跳过哪块，结果都一样。种类由生境适宜度
 * 加权：鱼只在水里、矿只在山里、竹只在湿润低地、树不下水不上陡崖。
 * 节点带存量与再生天数，供采集/狩猎/渔猎系统消费（引擎结算，不在此扣减）。
 */
object EcologyResources {

    enum class ResourceKind(val label: String, val respawnDays: Int) {
        TREE("林木", 180), BAMBOO("竹林", 60), HERB("药材", 30),
        GAME("猎物", 14), FISH("渔获", 7), ORE("矿脉", 3650),
        CLAY("陶土", 365), REED("芦苇", 45),
    }

    data class ResourceNode(
        val id: String, // 全局稳定：res:<gx>:<gz>，存档只记 id + 已采量
        val kind: ResourceKind,
        val x: Double, val z: Double,
        val amount: Int, // 初始存量（株/尾/筐，种类语义见 label）
        val quality: Int, // 1..5
        val respawnDays: Int,
    )

    const val CELL_M = 32
    const val CELLS_PER_CHUNK = WorldSchema.CHUNK_M / CELL_M // 8

    /** 植被覆盖度 [0,1]：湿度×温度×坡度，水面/雪峰/荒漠趋零。 */
    fun vegetationAt(seed: Long, x: Double, z: Double): Double {
        val biome = MacroTerrain.biomeAt(seed, x, z)
        val base = when (biome) {
            MacroTerrain.Biome.WATER -> 0.0
            MacroTerrain.Biome.SNOW, MacroTerrain.Biome.DESERT -> 0.03
            MacroTerrain.Biome.BEACH -> 0.08
            MacroTerrain.Biome.MOUNTAIN -> 0.18
            MacroTerrain.Biome.GRASSLAND -> 0.45
            MacroTerrain.Biome.PLAINS -> 0.55
            MacroTerrain.Biome.HILLS -> 0.62
            MacroTerrain.Biome.WETLAND -> 0.7
            MacroTerrain.Biome.FOREST -> 0.9
            MacroTerrain.Biome.BAMBOO -> 0.95
        }
        val slopePenalty = (1.0 - MacroTerrain.slopeAt(seed, x, z) / 0.9).coerceIn(0.15, 1.0)
        return (base * slopePenalty).coerceIn(0.0, 1.0)
    }

    /** 各资源在该点的适宜权重（0=绝不出现）。顺序固定，权重表即生态规则。 */
    fun weightsAt(seed: Long, x: Double, z: Double): Map<ResourceKind, Double> {
        val elev = MacroTerrain.elevationAt(seed, x, z)
        val slope = MacroTerrain.slopeAt(seed, x, z)
        val moist = MacroTerrain.moistureAt(seed, x, z)
        val temp = MacroTerrain.temperatureAt(seed, x, z)
        val biome = MacroTerrain.biomeAt(seed, x, z)
        val river = MacroTerrain.isRiverAt(seed, x, z)
        val lake = MacroTerrain.isLakeAt(seed, x, z)
        val w = linkedMapOf<ResourceKind, Double>()
        w[ResourceKind.FISH] = when {
            elev < 0.0 -> 1.0
            river || lake -> 0.9
            else -> 0.0
        }
        w[ResourceKind.REED] = if (biome == MacroTerrain.Biome.WETLAND || (elev in 0.0..3.0 && moist > 0.6)) 0.8 else 0.0
        w[ResourceKind.CLAY] = if (elev in 0.5..25.0 && slope < 0.12 && moist > 0.45) 0.35 else 0.0
        w[ResourceKind.ORE] = when {
            elev > 650.0 -> 0.85
            elev > 380.0 && slope > 0.3 -> 0.55
            elev > 220.0 && slope > 0.5 -> 0.25
            else -> 0.0
        }
        val landOk = elev >= 1.0 && slope < 0.65
        w[ResourceKind.TREE] = if (landOk) vegetationAt(seed, x, z) * 1.1 else 0.0
        w[ResourceKind.BAMBOO] = if (biome == MacroTerrain.Biome.BAMBOO) 0.9 else 0.0
        w[ResourceKind.HERB] = if (landOk && moist > 0.42 && temp > 2.0) 0.32 + moist * 0.25 else 0.0
        w[ResourceKind.GAME] = if (landOk && vegetationAt(seed, x, z) > 0.3) 0.4 else 0.0
        return w
    }

    /** 单个资源格（全球格坐标）→ 节点或 null。纯函数，顺序无关。 */
    fun nodeAtCell(seed: Long, gx: Int, gz: Int): ResourceNode? {
        val layer = WorldSchema.Layer.RESOURCE
        // 格内抖动位置先定，适宜度按真实落点算（不拿格心冒充）。
        val jx = WorldSchema.hash01(seed, layer, gx.toLong(), gz.toLong(), 1)
        val jz = WorldSchema.hash01(seed, layer, gx.toLong(), gz.toLong(), 2)
        val x = (gx + 0.15 + jx * 0.7) * CELL_M
        val z = (gz + 0.15 + jz * 0.7) * CELL_M
        val weights = weightsAt(seed, x, z)
        val total = weights.values.sum()
        if (total <= 0.0) return null
        // 出现率随总适宜度：沃土密、绝地稀；上限封顶防节点爆炸。
        val density = (total * 0.17).coerceIn(0.0, 0.45)
        if (WorldSchema.hash01(seed, layer, gx.toLong(), gz.toLong(), 3) >= density) return null
        var roll = WorldSchema.hash01(seed, layer, gx.toLong(), gz.toLong(), 4) * total
        var kind = ResourceKind.TREE
        for ((k, weight) in weights) {
            if (weight <= 0.0) continue
            roll -= weight
            if (roll <= 0.0) { kind = k; break }
            kind = k
        }
        val qRoll = WorldSchema.hash01(seed, layer, gx.toLong(), gz.toLong(), 5)
        val quality = when {
            qRoll > 0.97 -> 5; qRoll > 0.88 -> 4; qRoll > 0.65 -> 3; qRoll > 0.32 -> 2; else -> 1
        }
        val amount = when (kind) {
            ResourceKind.TREE -> 6 + (qRoll * 30).toInt()
            ResourceKind.BAMBOO -> 20 + (qRoll * 80).toInt()
            ResourceKind.HERB -> 2 + (qRoll * 9).toInt()
            ResourceKind.GAME -> 1 + (qRoll * 6).toInt()
            ResourceKind.FISH -> 8 + (qRoll * 40).toInt()
            ResourceKind.ORE -> 40 + (qRoll * 400).toInt()
            ResourceKind.CLAY -> 15 + (qRoll * 60).toInt()
            ResourceKind.REED -> 10 + (qRoll * 40).toInt()
        }
        return ResourceNode(
            id = "res:$gx:$gz", kind = kind, x = x, z = z,
            amount = amount, quality = quality, respawnDays = kind.respawnDays,
        )
    }

    fun nodesInChunk(seed: Long, coord: ChunkCoord): List<ResourceNode> {
        val out = ArrayList<ResourceNode>()
        val gx0 = coord.cx * CELLS_PER_CHUNK
        val gz0 = coord.cz * CELLS_PER_CHUNK
        for (gz in gz0 until gz0 + CELLS_PER_CHUNK) {
            for (gx in gx0 until gx0 + CELLS_PER_CHUNK) {
                nodeAtCell(seed, gx, gz)?.let { out += it }
            }
        }
        return out
    }

    /** 区块生态摘要：节点数/种类分布/平均植被，供 QA 与策划对账。 */
    data class ChunkEcology(
        val coord: ChunkCoord,
        val nodes: List<ResourceNode>,
        val kindCounts: Map<ResourceKind, Int>,
        val meanVegetation: Double,
    )

    fun chunkEcology(seed: Long, coord: ChunkCoord): ChunkEcology {
        val nodes = nodesInChunk(seed, coord)
        var veg = 0.0
        for (j in 0 until 4) for (i in 0 until 4) {
            veg += vegetationAt(
                seed,
                coord.originX + (i + 0.5) * 64.0,
                coord.originZ + (j + 0.5) * 64.0,
            )
        }
        return ChunkEcology(
            coord, nodes,
            nodes.groupingBy { it.kind }.eachCount().toSortedMap(compareBy { it.ordinal }),
            veg / 16.0,
        )
    }
}
