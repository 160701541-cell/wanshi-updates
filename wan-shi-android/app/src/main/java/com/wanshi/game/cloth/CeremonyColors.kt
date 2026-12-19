package com.wanshi.game.cloth

/**
 * 礼服色唯一口径 (fix-1404): 婚嫁红队 / 送葬白队三条渲染路径共用,
 * 禁止各路径再写一份字面量。存量缺陷: Village3DScene 真3D 豁免后曾取
 * role.robeArgb 职业色, 真机主画面婚嫁队不红、送葬队不白; IsoScene/
 * ProceduralArt 虽红白但滚边仍取职业 trim, 同队滚边五颜六色。
 * 数值沿用既有两路径已验收色 (婚嫁 176,58,46 / 送葬 232,228,218),
 * 滚边统一: 婚嫁金边 0xFFD8B878 (与玩家金边/VillageMesh GOLD 同值),
 * 送葬麻灰 0xFF8A8378。礼服不走 ClothingTier 褪色/滚边分档 (豁免不变),
 * 添丁不在豁免内 (日常衣分档照常)。
 */
object CeremonyColors {
    const val WEDDING_ROBE: Long = 0xFFB03A2E
    const val WEDDING_TRIM: Long = 0xFFD8B878
    const val FUNERAL_ROBE: Long = 0xFFE8E4DA
    const val FUNERAL_TRIM: Long = 0xFF8A8378

    fun isCeremony(eventTag: String?): Boolean =
        eventTag == "婚嫁" || eventTag == "送葬"

    /** 礼服袍色; 非礼服事件返回 null, 调用方走日常衣分档。 */
    fun robeArgb(eventTag: String?): Long? = when (eventTag) {
        "婚嫁" -> WEDDING_ROBE
        "送葬" -> FUNERAL_ROBE
        else -> null
    }

    /** 礼服滚边色; 非礼服事件返回 null。 */
    fun trimArgb(eventTag: String?): Long? = when (eventTag) {
        "婚嫁" -> WEDDING_TRIM
        "送葬" -> FUNERAL_TRIM
        else -> null
    }
}
