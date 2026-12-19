package com.wanshi.game

import kotlin.math.max
import kotlin.math.min

/**
 * 宗门建筑群：宗门从纯逻辑身份（Sect/FiveSects）落成可走入的实体聚落。
 *
 * 纯逻辑、零 Android 依赖、种子确定性：同 sectId+worldSeed 同布局，
 * 渲染层（VillageMesh/Filament）只按米制参数建模，不再手搓摆位。
 *
 * 布局规则（中轴对称、功能分区、贫富/品级分层）：
 * - 中轴自南向北：山门 → 演武场 → 宗门大殿 → 祖师堂（禁地）；
 * - 东翼：藏经阁、传功堂；西翼：丹房/炼器坊（按宗门专长二选一主导）、任务堂；
 * - 外围：弟子居所按人数生成（每院住 8 人），长老院靠近大殿；
 * - 护山阵眼四角布点，品级越高阵眼越多、建筑层数/面宽越大；
 * - 所有建筑真实比例：层高 2.6–3.4m、门高 1.9–2.2m、屋面坡度 24–38°，
 *   与 SettlementBlueprint 校验口径一致；建筑互不重叠、留消防/通行间距 ≥4m；
 * - 准入按身份：外人止于山门/演武场，弟子可入功能区，藏经阁高层与
 *   祖师堂需贡献/长老身份——规则与 Sect 贡献点衔接，引擎判定、模型不得改写。
 */
object SectComplex {

    enum class Kind(val label: String) {
        GATE("山门"), TRAINING("演武场"), MAIN_HALL("宗门大殿"),
        ANCESTOR("祖师堂"), SCRIPTURE("藏经阁"), TEACHING("传功堂"),
        ALCHEMY("丹房"), FORGE("炼器坊"), MISSION("任务堂"),
        DORM("弟子居所"), ELDER("长老院"), ARRAY_EYE("护山阵眼")
    }

    /** 准入等级：0 外人 / 1 弟子 / 2 内门（贡献达标）/ 3 长老。 */
    data class Hall(
        val kind: Kind,
        val xM: Double, val zM: Double,          // 中心，x 东、z 南（山门在南）
        val widthM: Double, val depthM: Double,
        val floors: Int,
        val floorHeightM: Double,
        val roofSlopeDeg: Double,
        val doorHeightM: Double,
        val wallMaterialCode: Int,               // 0土坯1青砖2白墙3木构4石砌
        val roofTypeCode: Int,                   // 0茅草1瓦顶2重檐
        val accessLevel: Int,
        val seed: Int
    ) {
        val ridgeHeightM: Double get() = floors * floorHeightM +
            (depthM / 2.0) * kotlin.math.tan(Math.toRadians(roofSlopeDeg))
        fun overlaps(o: Hall, gapM: Double = 4.0): Boolean =
            kotlin.math.abs(xM - o.xM) < (widthM + o.widthM) / 2.0 + gapM &&
                kotlin.math.abs(zM - o.zM) < (depthM + o.depthM) / 2.0 + gapM
    }

    data class Complex(
        val sectId: String,
        val grade: Int,                          // 品级 0 小派 .. 3 大宗
        val halls: List<Hall>,
        val boundsWidthM: Double,
        val boundsDepthM: Double
    ) {
        fun of(kind: Kind): List<Hall> = halls.filter { it.kind == kind }
        /** 身份能否进入该建筑：外人0/弟子1/内门2/长老3。 */
        fun canEnter(hall: Hall, identityLevel: Int): Boolean =
            identityLevel >= hall.accessLevel
    }

    /** 专长决定西翼主导工坊：丹谷丹房、剑宗/体宗炼器坊，其余双设小坊。 */
    private fun workshopKinds(sectId: String): List<Kind> = when (sectId) {
        "dangu" -> listOf(Kind.ALCHEMY)
        "jianzong", "tizong" -> listOf(Kind.FORGE)
        else -> listOf(Kind.ALCHEMY, Kind.FORGE)
    }

    /**
     * 生成建筑群。grade 0..3（散修联盟0、五宗2、青云宗3），
     * memberCount 决定弟子居所院数（每院8人，至少1院）。
     */
    fun generate(sectId: String, worldSeed: Int, grade: Int, memberCount: Int): Complex {
        val g = grade.coerceIn(0, 3)
        val base = worldSeed xor (sectId.hashCode() * 9176)
        var idx = 0
        fun seed() = base + (idx++) * 104729
        fun h(s: Int, k: Int) = SceneDynamics.hash01(s + k * 131)

        val scale = 0.80 + g * 0.15                       // 品级越大体量越大
        val halls = mutableListOf<Hall>()
        fun hall(kind: Kind, x: Double, z: Double, w: Double, d: Double,
                 floors: Int, access: Int) {
            val s = seed()
            halls += Hall(
                kind = kind, xM = x, zM = z,
                widthM = w * scale, depthM = d * scale,
                floors = floors,
                floorHeightM = 2.8 + h(s, 1) * 0.5,       // 2.8–3.3
                roofSlopeDeg = 26.0 + h(s, 2) * 10.0,     // 26–36
                doorHeightM = 1.95 + h(s, 3) * 0.2,       // 1.95–2.15
                wallMaterialCode = if (g >= 2) 2 else 1,  // 大宗白墙/小派青砖
                roofTypeCode = if (kind == Kind.MAIN_HALL && g >= 2) 2 else 1,
                accessLevel = access, seed = s
            )
        }

        // 中轴（z 自南向北递减）
        hall(Kind.GATE, 0.0, 74.0, 14.0, 6.0, 1 + min(g, 1), 0)
        hall(Kind.TRAINING, 0.0, 44.0, 30.0, 24.0, 1, 0)
        hall(Kind.MAIN_HALL, 0.0, 8.0, 30.0, 20.0, 1 + g, 1)
        hall(Kind.ANCESTOR, 0.0, -22.0, 16.0, 12.0, 1 + min(g, 2), 3)
        // 东翼
        hall(Kind.SCRIPTURE, 38.0, 6.0, 18.0, 14.0, 2 + g, 2)
        hall(Kind.TEACHING, 38.0, 34.0, 20.0, 14.0, 1 + min(g, 1), 1)
        // 西翼
        val shops = workshopKinds(sectId)
        shops.forEachIndexed { i, kind ->
            hall(kind, -38.0, 6.0 + i * 26.0, 18.0, 14.0, 1 + min(g, 1), 1)
        }
        hall(Kind.MISSION, -38.0, 58.0, 18.0, 12.0, 1, 1)
        // 长老院（大殿两侧靠后）
        val elderCount = 1 + g
        for (i in 0 until elderCount) {
            val side = if (i % 2 == 0) 1 else -1
            hall(Kind.ELDER, side * 26.0, -20.0 - (i / 2) * 22.0, 14.0, 12.0, 2, 3)
        }
        // 弟子居所：外围两列向南排布
        val dorms = max(1, (memberCount + 7) / 8)
        for (i in 0 until dorms) {
            val side = if (i % 2 == 0) 1 else -1
            hall(Kind.DORM, side * (68.0 + (i / 12) * 26.0), 58.0 - ((i % 12) / 2) * 24.0, 16.0, 12.0,
                1 + if (g >= 2) 1 else 0, 1)
        }
        // 护山阵眼：四角，品级越高越齐全（小派仅两眼）
        val eyeX = 96.0 + ((dorms - 1) / 12) * 26.0
        val eyes = listOf(eyeX to 88.0, -eyeX to 88.0, eyeX to -56.0, -eyeX to -56.0)
        eyes.take(2 + min(g, 2)).forEach { (x, z) ->
            hall(Kind.ARRAY_EYE, x, z, 4.0, 4.0, 1, 2)
        }

        return Complex(sectId, g, halls, boundsWidthM = 210.0, boundsDepthM = 160.0)
    }

    /** 已知宗门品级口径：青云宗大宗、五宗中坚、散修联盟松散。 */
    fun gradeOf(sectId: String): Int = when (sectId) {
        "qingyun" -> 3
        "jianzong", "dangu", "yushoumen", "fuge", "tizong" -> 2
        "sanxiu" -> 0
        else -> 1
    }

    /** 玩家身份等级：外人0 / 本宗弟子1 / 贡献≥200 内门2 / 长老3（预留）。 */
    fun identityLevel(state: GameState, sectId: String): Int {
        val joined = state.sectId == sectId || state.fiveSectId == sectId
        if (!joined) return 0
        val contrib = state.sectContribution + state.fiveSectContribution
        return if (contrib >= 200) 2 else 1
    }
}
