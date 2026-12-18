package com.wanshi.game.render3d

/**
 * 分层几何 LOD 策略（美术技术原则 2026-12-18，用户拍板）。
 *
 * 《万世》追求写实开放世界，不是低多边形风格。近景建筑、人物、动物、
 * 植被必须有可信的立体结构与材质细节；三角形预算是「当前可见层级」的
 * 性能预算，不是美术质量上限。优化优先减少看不见的细节、重复几何与
 * 远景冗余，禁止把所有模型一刀削平换帧率。
 *
 * 本文件只定策略与预算口径（纯逻辑，可单测）；渲染层按 tier 选网格、
 * 按 instanceGroup 合并重复件、按 invisibleFaceRules 剔除不可见面。
 * 详见 docs/LOD_GEOMETRY_POLICY.md 与 docs/ART_BIBLE.md §12。
 */
object LodPolicy {

    /** 几何层级：LOD0 近景高精度真实几何，LOD2 远景轮廓/集群。 */
    enum class Tier { LOD0, LOD1, LOD2 }

    /** 资产类别：不同类别切换距离与面数目标不同，不许一刀切。 */
    enum class Category {
        BUILDING, CHARACTER, ANIMAL, TREE, SHRUB, GRASS_CLUSTER,
        STREET_PROP, GROUND, MOUNTAIN
    }

    data class TierSpec(
        val maxDistanceM: Float,
        /** 该层级单件三角目标上限（近景不削平，远景才收）。 */
        val triangleTarget: Int,
        /** 次要细节处理方式：真实几何 / 贴图法线 / 轮廓集群。 */
        val detailMode: String
    )

    private val SPECS: Map<Category, List<TierSpec>> = mapOf(
        Category.BUILDING to listOf(
            TierSpec(35f, 30000, "真实几何:瓦垄/木梁/门窗深度/雕花件"),
            TierSpec(90f, 8000, "轮廓+主要结构,次要细节贴图法线"),
            TierSpec(Float.MAX_VALUE, 1500, "低精度轮廓或实例化")
        ),
        Category.CHARACTER to listOf(
            TierSpec(20f, 20000, "真实几何:脸/发饰/衣料层/装饰"),
            TierSpec(50f, 6000, "体型衣色发型可辨,细节贴图"),
            TierSpec(Float.MAX_VALUE, 1200, "轮廓+衣色")
        ),
        Category.ANIMAL to listOf(
            TierSpec(25f, 12000, "真实几何:体型/毛发层/角蹄"),
            TierSpec(60f, 4000, "轮廓+毛色"),
            TierSpec(Float.MAX_VALUE, 800, "轮廓")
        ),
        Category.TREE to listOf(
            TierSpec(40f, 6000, "完整树干分叉枝叶层次"),
            TierSpec(100f, 1500, "主干+冠团"),
            TierSpec(Float.MAX_VALUE, 300, "集群实例化")
        ),
        Category.SHRUB to listOf(
            TierSpec(25f, 800, "叶团层次+花果点"),
            TierSpec(60f, 250, "叶团轮廓"),
            TierSpec(Float.MAX_VALUE, 60, "集群实例化")
        ),
        Category.GRASS_CLUSTER to listOf(
            TierSpec(18f, 64, "草叶几何+风吹"),
            TierSpec(45f, 16, "草簇片"),
            TierSpec(Float.MAX_VALUE, 0, "地面材质承接,不再出几何")
        ),
        Category.STREET_PROP to listOf(
            TierSpec(25f, 2000, "真实结构:蒸笼分层/药柜抽屉/货品"),
            TierSpec(60f, 500, "轮廓+材质"),
            TierSpec(Float.MAX_VALUE, 100, "实例化或并入建筑轮廓")
        ),
        Category.GROUND to listOf(
            TierSpec(40f, 20000, "几何起伏+石板高低差+高质量材质"),
            TierSpec(120f, 4000, "起伏轮廓+材质"),
            TierSpec(Float.MAX_VALUE, 500, "大面材质+雾")
        ),
        Category.MOUNTAIN to listOf(
            TierSpec(160f, 8000, "脊线起伏+坡面层次"),
            TierSpec(400f, 2000, "脊线轮廓+大气透视"),
            TierSpec(Float.MAX_VALUE, 400, "轮廓+雾")
        )
    )

    fun spec(category: Category, tier: Tier): TierSpec = SPECS.getValue(category)[tier.ordinal]

    /**
     * 按距离选层级，带迟滞防切换抖动：已在更细层级时，
     * 距离须超出边界 [hysteresisM] 才降级。
     */
    fun tierFor(category: Category, distanceM: Float, current: Tier? = null,
                hysteresisM: Float = 4f): Tier {
        val specs = SPECS.getValue(category)
        var tier = when {
            distanceM <= specs[0].maxDistanceM -> Tier.LOD0
            distanceM <= specs[1].maxDistanceM -> Tier.LOD1
            else -> Tier.LOD2
        }
        if (current != null && tier.ordinal > current.ordinal) {
            val boundary = specs[current.ordinal].maxDistanceM
            if (distanceM <= boundary + hysteresisM) tier = current
        }
        return tier
    }

    /**
     * 重复件实例化分组键：同原型+同层级+同材质才合并实例化；
     * 颜色/磨损变体走实例属性，不复制几何。禁止为每个重复件烘一份唯一网格。
     */
    fun instanceGroup(prototypeId: String, tier: Tier, materialId: String): String =
        "$prototypeId|${tier.name}|$materialId"

    /** 不可见面剔除规则：优化先砍看不见的，不砍看得见的轮廓细节。 */
    enum class InvisibleFaceRule {
        /** 接地盒体底面永不可见（相机最低 0.45m），不发射。 */
        GROUNDED_BOX_BOTTOM,
        /** 埋入地面/墙体内部的面不发射。 */
        BURIED_OR_EMBEDDED,
        /** 重叠叶团/球体内腔面：近景保留外壳层次，远景合并为冠团。 */
        OVERLAP_INTERIOR_FAR,
        /** 被上层平面完全覆盖的下层平面不重复绘制（overdraw）。 */
        COVERED_PLANE,
        /** 背面剔除开启后，单面几何不做双面重复面。 */
        BACKFACE_CULL_SINGLE_SIDED
    }

    val invisibleFaceRules: List<InvisibleFaceRule> = InvisibleFaceRule.values().toList()

    /**
     * 可见三角估算：按每件当前层级目标汇总，与「全村静态总三角」分开报。
     * 预算判定看可见量+DrawCall+纹理内存+阴影开销，不看静态总量一刀切。
     */
    fun visibleTriangleEstimate(items: List<Pair<Category, Float>>): Int =
        items.sumOf { (cat, dist) -> spec(cat, tierFor(cat, dist)).triangleTarget }

    /** 近景保真红线：LOD0 目标不得为凑总预算被下调，超支先查重复/不可见/远景。 */
    fun nearDetailProtected(category: Category): Boolean =
        spec(category, Tier.LOD0).triangleTarget >= spec(category, Tier.LOD1).triangleTarget * 2
}
