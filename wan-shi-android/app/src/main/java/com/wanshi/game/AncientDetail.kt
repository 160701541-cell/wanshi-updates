package com.wanshi.game

/**
 * v0.4.2 古建补完参数（v0.4.1 未过项）：槅扇棂格、檐柱柱廊进深、
 * 功能识别（牌匾/幌子）。真实尺度照 BuildingScale（1u=2.615m）：
 * 棂格竖棂间距约0.12m、横棂约0.30m；柱廊进深1.2–1.8m（店铺/公共
 * 建筑前廊，住宅门廊0.9–1.2m）；檐柱间距约3.0m一间、柱径0.18–0.24m；
 * 牌匾1.2×0.35m横匾，幌子按行业形制（医馆药葫芦/铁匠锤/私塾书/
 * 集市布幌/客栈灯笼幌）。屋顶等级不僭越：村级禁筒瓦琉璃、禁庑殿，
 * 祠堂歇山重檐为村内最高，富户硬山马头墙，余者悬山板瓦/茅草。
 */
object AncientDetail {

    const val M_PER_U = 2.615

    // 槅扇棂格
    const val LATTICE_V_SPACING_M = 0.12
    const val LATTICE_H_SPACING_M = 0.30
    const val LATTICE_BAR_M = 0.025
    /** 窗宽0.9m→竖棂根数（含边框）。 */
    fun latticeVerticals(windowWidthM: Double): Int =
        maxOf(2, (windowWidthM / LATTICE_V_SPACING_M).toInt())
    fun latticeHorizontals(windowHeightM: Double): Int =
        maxOf(1, (windowHeightM / LATTICE_H_SPACING_M).toInt())

    // 檐柱柱廊
    val PORCH_DEPTH_M = 1.2..1.8          // 店铺/公共建筑前廊进深
    val HOME_PORCH_DEPTH_M = 0.9..1.2     // 住宅门廊
    const val COLUMN_SPACING_M = 3.0      // 一间面宽
    val COLUMN_DIAMETER_M = 0.18..0.24
    fun porchDepthM(public: Boolean, variant: Int): Double {
        val r = if (public) PORCH_DEPTH_M else HOME_PORCH_DEPTH_M
        val t = SceneDynamics.hash01(variant * 389 + 21)
        return r.start + t * (r.endInclusive - r.start)
    }
    fun porchDepthU(public: Boolean, variant: Int): Float =
        (porchDepthM(public, variant) / M_PER_U).toFloat()
    /** 面宽→檐柱根数（含两端角柱）。 */
    fun columnCount(facadeWidthM: Double): Int =
        maxOf(2, (facadeWidthM / COLUMN_SPACING_M).toInt() + 1)
    fun columnDiameterU(variant: Int): Float {
        val t = SceneDynamics.hash01(variant * 271 + 5)
        return ((COLUMN_DIAMETER_M.start +
            t * (COLUMN_DIAMETER_M.endInclusive - COLUMN_DIAMETER_M.start)) / M_PER_U).toFloat()
    }

    // 功能识别：牌匾 + 幌子
    const val SIGN_W_M = 1.2
    const val SIGN_H_M = 0.35
    enum class Banner(val label: String, val shape: String) {
        GOURD("药葫芦幌", "葫芦"), HAMMER("铁锤幌", "锤"),
        BOOK("书幌", "书"), CLOTH("布幌", "布"), LANTERN("灯笼幌", "灯"),
        WINE("酒幌", "酒"), NONE("无幌", "")
    }
    fun bannerFor(kind: String): Banner = when (kind) {
        "医馆" -> Banner.GOURD
        "铁匠铺" -> Banner.HAMMER
        "私塾" -> Banner.BOOK
        "集市" -> Banner.CLOTH
        "客栈" -> Banner.LANTERN
        "酒肆" -> Banner.WINE
        else -> Banner.NONE
    }
    fun signTextFor(kind: String): String = when (kind) {
        "医馆" -> "济世堂"; "铁匠铺" -> "百炼坊"; "私塾" -> "耕读斋"
        "集市" -> "柳溪集"; "祠堂" -> "宗祠"; "客栈" -> "迎客来"
        "酒肆" -> "杏花村"; else -> ""
    }

    // 屋顶等级（不僭越）：0悬山板瓦/茅草 1硬山马头墙 2歇山(祠堂) 3悬山店铺
    fun roofGrade(kind: String, public: Boolean, variant: Int): Int = when {
        kind == "祠堂" -> 2
        kind == "集市" -> 3
        !public && variant % 4 == 3 -> 1
        else -> 0
    }
    /** 村级禁用形制断言：无庑殿、无筒瓦琉璃、无重檐（祠堂歇山重檐除外）。 */
    fun villageRoofAllowed(grade: Int, kind: String): Boolean =
        grade in 0..3 && (grade < 2 || kind == "祠堂")
}
