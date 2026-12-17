package com.wanshi.game

/**
 * 万物品阶：六品阶（凡/良/精/珍/极/绝）之上还有棱彩、太初。
 * 注：2026-12-16 全文检索 xinyanshuo 设定仓库未找到「棱彩/六品/万物」
 * 原文（品阶仅见于妖兽/灵根语境），按用户口径补齐高阶，见
 * docs/development/SETTINGS_ABSORBED.md。
 */
object Grades {
    val LADDER = listOf("凡品", "良品", "精品", "珍品", "极品", "绝品", "棱彩", "太初")

    /** 品阶序号 0..7，棱彩=6，太初=7。 */
    fun indexOf(grade: String): Int = LADDER.indexOf(grade).coerceAtLeast(0)

    /** 由物品稀有度与价格确定性推导品阶（同物恒定，旧档免迁移）。 */
    fun of(item: ItemDefinition): String {
        val base = when (item.rarity) {
            "珍贵" -> 3
            "少见" -> 2
            else -> 0
        }
        val byPrice = when {
            item.basePrice >= 5000 -> 7
            item.basePrice >= 2000 -> 6
            item.basePrice >= 800 -> 5
            item.basePrice >= 300 -> 4
            item.basePrice >= 120 -> 3
            item.basePrice >= 50 -> 2
            item.basePrice >= 20 -> 1
            else -> 0
        }
        // 修行类高阶物保底精品，灵石按品名对齐。
        val floor = when {
            item.name.contains("极品灵石") -> 5
            item.name.contains("上品灵石") -> 4
            item.name.contains("中品灵石") -> 2
            item.category in listOf("法器", "灵器", "符文法器", "丹药", "灵药", "灵材") -> 2
            else -> 0
        }
        return LADDER[maxOf(base, byPrice, floor).coerceIn(0, 7)]
    }

    fun ofItem(name: String): String = ItemCatalog.find(name)?.let { of(it) } ?: "凡品"

    /** 品阶威力/价值倍率（战斗、炼制、售价参考）。 */
    fun multiplier(grade: String): Double = when (indexOf(grade)) {
        0 -> 1.0; 1 -> 1.2; 2 -> 1.5; 3 -> 2.0
        4 -> 2.8; 5 -> 4.0; 6 -> 6.5; else -> 10.0
    }

    fun label(name: String): String = ofItem(name) + "·" + name
}
