package com.wanshi.game

/**
 * 全程序化生成（用户愿景：建筑人物所有东西不固定，像我的世界
 * 那样程序化生成）：建筑按参数生成（户型/层数/材质/新旧/贫富）、
 * 小人按基因参数生成（相貌/体型/服饰）、地形植被矿脉全种子生成。
 * 同种子同世界（可复现验收），不同种子全不同（每个存档世界独一无二）。
 * 纯逻辑可单测，UI 只按参数绘制。
 */
object WorldGen {

    /** 世界种子：由存档世界标识派生；同世界恒定，换世界全不同。 */
    fun worldSeed(worldId: String): Int = worldId.hashCode() * 2654435761L.toInt()


    /**
     * Versioned seed API for newly-created worlds. Existing saves must keep using
     * worldSeed()/legacy location.hashCode() paths until their generation version
     * is explicitly migrated; changing those inputs would reshuffle old worlds.
     */
    fun worldSeedV2(worldId: String): Int =
        ProceduralWorldData.WorldSeed.fromWorldId("wanshi-world-v2:$worldId").value

    /** Domain-separated seed for new procedural subsystems; stable across runtimes. */
    fun domainSeedV2(worldId: String, domain: String, index: Int = 0): Int =
        ProceduralWorldData.WorldSeed.fromWorldId("wanshi-world-v2:$worldId")
            .derive(domain, index)

    data class Building(
        val seed: Int,
        val x: Float, val width: Float, val height: Float,
        val floors: Int,
        /** 墙材质：0 土坯 1 青砖 2 白墙 3 木构 4 石砌 */
        val wallMaterial: Int,
        val wallArgb: Long,
        /** 屋顶：0 茅草 1 瓦顶 2 重檐 3 平顶晒台 */
        val roofType: Int,
        val roofArgb: Long,
        /** 新旧 0 新 .. 1 破败（裂纹/褪色/歪斜）。 */
        val wear: Float,
        /** 贫富 0 贫寒 .. 1 富贵（灯笼/雕饰/窗格密度）。 */
        val wealth: Float,
        val windows: Int,
        val lanterns: Int,
        val hasSignboard: Boolean,
        val lean: Float
    )

    private val WALL_COLORS = listOf(
        0xFFC9B088L, 0xFF8A94A0L, 0xFFE4DCC8L, 0xFF9A7A56L, 0xFF9A9A94L)
    private val ROOF_COLORS = listOf(
        0xFFB89A5AL, 0xFF3A4550L, 0xFF2E3E4EL, 0xFF8A7A62L)

    /**
     * 一条街的建筑群：地点+世界种子决定户型层数材质新旧贫富，
     * 繁荣度决定富贵与层数上限。坐标归一化，x 依次排布。
     */
    fun buildings(location: String, worldSeed: Int, prosperity: Int, count: Int): List<Building> {
        val base = worldSeed xor (location.hashCode() * 9176)
        val list = mutableListOf<Building>()
        var x = -0.02f
        for (i in 0 until count) {
            val seed = base + i * 104729
            fun h(k: Int) = SceneDynamics.hash01(seed + k * 131)
            val wealth = (prosperity / 100f * 0.65f + h(1) * 0.45f).coerceIn(0f, 1f)
            val floors = when {
                prosperity >= 80 && h(2) < 0.35f -> 3
                prosperity >= 45 && h(2) < 0.55f -> 2
                else -> 1
            }
            val wallMat = when {
                wealth > 0.75f -> if (h(3) < 0.5f) 2 else 1
                wealth > 0.45f -> (h(3) * 3).toInt() + 1
                else -> if (h(3) < 0.6f) 0 else 3
            }.coerceIn(0, 4)
            val roofType = when {
                wealth > 0.8f && floors >= 2 -> 2
                wealth < 0.25f -> 0
                h(4) < 0.12f -> 3
                else -> 1
            }
            val width = 0.12f + h(5) * 0.10f + wealth * 0.03f
            list += Building(
                seed = seed, x = x, width = width,
                height = 0.13f + floors * 0.075f + h(6) * 0.05f,
                floors = floors, wallMaterial = wallMat,
                wallArgb = WALL_COLORS[wallMat],
                roofType = roofType, roofArgb = ROOF_COLORS[roofType],
                wear = (h(7) * 0.8f + (1f - wealth) * 0.25f).coerceIn(0f, 1f),
                wealth = wealth,
                windows = floors * (1 + (h(8) * 3).toInt()),
                lanterns = if (wealth > 0.35f) 1 + (h(9) * 2).toInt() else 0,
                hasSignboard = prosperity >= 55 && h(10) < 0.5f,
                lean = (h(11) - 0.5f) * 0.02f * (0.3f + h(7))
            )
            x += width * (0.92f + h(12) * 0.25f)
            if (x > 1.05f) break
        }
        return list
    }

    /** 小人基因：相貌/体型/服饰参数，种子恒定外观。 */
    data class Genes(
        val skinArgb: Long,
        val faceWidth: Float,
        val eyeSpacing: Float,
        val noseSize: Float,
        val heightScale: Float,
        val bodyWidth: Float,
        /** 发型：0 发髻 1 束发 2 披发 3 光头 4 双髻 */
        val hairStyle: Int,
        val hairArgb: Long,
        /** 袍色偏移（同身份不同人色差）与纹样 0 素 1 条纹 2 云纹点 */
        val robeShade: Float,
        val robePattern: Int,
        val beard: Boolean
    )

    private val SKIN_TONES = listOf(
        0xFFF2D4B0L, 0xFFE8C39AL, 0xFFD8A878L, 0xFFC48E5EL, 0xFFA87444L)
    private val HAIR_COLORS = listOf(
        0xFF1E1E24L, 0xFF2E2118L, 0xFF3A2E22L, 0xFF14100CL)

    fun genes(seed: Int, stage: Crowd.LifeStage): Genes {
        fun h(k: Int) = SceneDynamics.hash01(seed + k * 31337)
        return Genes(
            skinArgb = SKIN_TONES[(h(1) * SKIN_TONES.size).toInt().coerceIn(0, SKIN_TONES.size - 1)],
            faceWidth = 0.85f + h(2) * 0.35f,
            eyeSpacing = 0.8f + h(3) * 0.5f,
            noseSize = 0.7f + h(4) * 0.7f,
            heightScale = 0.92f + h(5) * 0.16f,
            bodyWidth = 0.78f + h(6) * 0.55f,
            hairStyle = when (stage) {
                Crowd.LifeStage.CHILD -> if (h(7) < 0.6f) 4 else 1
                Crowd.LifeStage.OLD -> if (h(7) < 0.3f) 3 else 0
                else -> (h(7) * 3).toInt()
            },
            hairArgb = if (stage == Crowd.LifeStage.OLD) 0xFFE8E8E8L
                else HAIR_COLORS[(h(8) * HAIR_COLORS.size).toInt().coerceIn(0, HAIR_COLORS.size - 1)],
            robeShade = 0.82f + h(9) * 0.36f,
            robePattern = (h(10) * 3).toInt().coerceIn(0, 2),
            beard = stage != Crowd.LifeStage.CHILD && stage != Crowd.LifeStage.BABY &&
                h(11) < 0.28f
        )
    }

    data class Tree(val x: Float, val y: Float, val height: Float,
                    val species: Int, val canopyArgb: Long)
    data class Vein(val x: Float, val y: Float, val mineral: String,
                    val richness: Float, val depth: Float)

    /** 地形山脊点（归一化）：种子决定峰形，同种子同山。 */
    fun ridge(worldSeed: Int, layer: Int, points: Int = 11): List<Float> =
        (0 until points).map { i ->
            0.35f + SceneDynamics.hash01(worldSeed + layer * 99991 + i * 7919) * 0.85f
        }

    /** 植被：树种/位置/大小种子生成，季节只改颜色不改布局。 */
    fun trees(location: String, worldSeed: Int, count: Int): List<Tree> {
        val base = worldSeed xor (location.hashCode() * 31)
        val canopy = listOf(0xFF4A8A4AL, 0xFF2E6A4EL, 0xFF7AB87AL, 0xFFB87A9AL)
        return (0 until count).map { i ->
            val seed = base + i * 15485863
            fun h(k: Int) = SceneDynamics.hash01(seed + k * 97)
            Tree(
                x = 0.03f + h(1) * 0.94f,
                y = 0.60f + h(2) * 0.08f,
                height = 0.10f + h(3) * 0.12f,
                species = (h(4) * 4).toInt().coerceIn(0, 3),
                canopyArgb = canopy[(h(4) * 4).toInt().coerceIn(0, 3)]
            )
        }
    }

    /** 矿脉：位置/矿种/富集度/埋深种子生成（与 Resources 矿脉系统同源概念）。 */
    fun veins(location: String, worldSeed: Int): List<Vein> {
        val base = worldSeed xor (location.hashCode() * 131)
        val minerals = listOf("铁矿", "铜矿", "金矿", "玉矿", "灵石矿", "玄铁", "寒髓")
        val count = 1 + (SceneDynamics.hash01(base) * 3).toInt()
        return (0 until count).map { i ->
            val seed = base + i * 32452843
            fun h(k: Int) = SceneDynamics.hash01(seed + k * 57)
            Vein(
                x = 0.08f + h(1) * 0.84f,
                y = 0.42f + h(2) * 0.16f,
                mineral = minerals[(h(3) * minerals.size).toInt().coerceIn(0, minerals.size - 1)],
                richness = 0.2f + h(4) * 0.8f,
                depth = h(5)
            )
        }
    }
}
