package com.wanshi.game.cloth

import kotlin.math.abs

/**
 * 服装贫富分层（施工线25）：贫富一眼可辨靠材料+形制+新旧，不靠换色游戏。
 * 数据源唯一：Crowd.Agent.wealthTier（DialogueCorpusPack.wealthTier(person.wealth)），
 * 与气泡贫富门禁同源，禁止服装另算一套贫富。
 * 四档单调：面料克重↓/粗糙度↓/光泽↑、袖口↑、下摆↓(长衫)、补丁↓、滚边从无到金。
 * seed 只做档内抖动（同人恒定），不跨档——穷人不会抖成丝绸。
 */
object ClothingTier {

    enum class Tier(val label: String) {
        POOR("贫寒"), MODEST("温饱"), COMFORTABLE("殷实"), RICH("富裕");

        companion object {
            fun of(wealthTier: String): Tier =
                entries.firstOrNull { it.label == wealthTier } ?: MODEST
        }
    }

    data class Profile(
        val tier: Tier,
        val fabric: Fabric,
        /** 袖口半径 m：贫窄袖干活，富大袖垂感（ClothParams.cuffClass 分档）。 */
        val cuffRadiusM: Double,
        /** 下摆离地 m：贫短褐利落，富长衫拖地感。 */
        val hemYM: Double,
        /** 补丁数：贫 2..4，温饱 0..1，殷实以上 0。 */
        val patchCount: Int,
        /** 褪色度 0..1：贫洗得发白，富颜色饱满。渲染层据此去饱和+提亮。 */
        val fade: Double,
        /** 滚边档：0 无 / 1 同色暗边 / 2 异色镶边 / 3 金线滚边。 */
        val trimLevel: Int,
        /** PBR：直接喂材质 rough/sheen（= fabric 值，档内微抖）。 */
        val roughness: Double,
        val sheen: Double
    )

    /** 档位基线表（面料名必须存在于 ClothParams.fabrics，单测守）。 */
    private data class Base(
        val fabricName: String, val cuff: Double, val hem: Double,
        val patchMin: Int, val patchMax: Int, val fade: Double, val trim: Int
    )

    private val bases = mapOf(
        Tier.POOR to Base("粗麻布", 0.072, 0.72, 2, 4, 0.55, 0),
        Tier.MODEST to Base("棉布", 0.095, 0.48, 0, 1, 0.30, 1),
        Tier.COMFORTABLE to Base("细棉布", 0.120, 0.34, 0, 0, 0.12, 2),
        Tier.RICH to Base("绫", 0.155, 0.25, 0, 0, 0.0, 3)
    )

    /** 确定性档内抖动 0..1（同 seed 恒定，不用 Random）。 */
    private fun jitter(seed: Int, salt: Int): Double {
        var h = seed * 1103515245 + salt * 12345
        h = h xor (h ushr 13); h *= 0x5bd1e995; h = h xor (h ushr 15)
        return (abs(h) % 1000) / 1000.0
    }

    fun profile(wealthTier: String, seed: Int): Profile {
        val tier = Tier.of(wealthTier)
        val b = bases.getValue(tier)
        val fabric = ClothParams.fabrics.first { it.name == b.fabricName }
        val j = jitter(seed, 7)
        val patches = if (b.patchMax > b.patchMin)
            b.patchMin + (jitter(seed, 11) * (b.patchMax - b.patchMin + 1)).toInt()
                .coerceAtMost(b.patchMax - b.patchMin)
        else b.patchMin
        return Profile(
            tier = tier, fabric = fabric,
            cuffRadiusM = b.cuff * (0.92 + 0.16 * j),
            hemYM = b.hem * (0.94 + 0.12 * jitter(seed, 13)),
            patchCount = patches,
            fade = (b.fade * (0.8 + 0.4 * jitter(seed, 17))).coerceIn(0.0, 0.75),
            trimLevel = b.trim,
            roughness = (fabric.rough + (j - 0.5) * 0.04).coerceIn(0.3, 0.98),
            sheen = (fabric.sheen + (jitter(seed, 19) - 0.5) * 0.03).coerceIn(0.0, 0.7)
        )
    }

    /**
     * 衣色贫富化：保留职业色相（农夫还是褐、书生还是青白），
     * 只按褪色度去饱和+提亮——穷是洗旧的同色，富是饱满的同色。
     * trimLevel 0 时滚边=衣色暗一档（无镶边），3 时金线。
     */
    fun robeArgb(baseArgb: Long, p: Profile): Long {
        val r = ((baseArgb shr 16) and 0xFF).toDouble()
        val g = ((baseArgb shr 8) and 0xFF).toDouble()
        val b = (baseArgb and 0xFF).toDouble()
        val gray = 0.299 * r + 0.587 * g + 0.114 * b
        fun ch(c: Double): Long {
            val desat = c + (gray - c) * p.fade
            val lifted = desat + (255.0 - desat) * p.fade * 0.35
            return lifted.coerceIn(0.0, 255.0).toLong()
        }
        return (0xFFL shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    fun trimArgb(baseTrimArgb: Long, robeArgb: Long, p: Profile): Long = when (p.trimLevel) {
        0 -> robeArgb // 无滚边：与衣身同色，不画镶边
        1 -> { // 同色暗边
            val r = ((robeArgb shr 16) and 0xFF) * 3 / 4
            val g = ((robeArgb shr 8) and 0xFF) * 3 / 4
            val b = (robeArgb and 0xFF) * 3 / 4
            (0xFFL shl 24) or (r shl 16) or (g shl 8) or b
        }
        3 -> 0xFFD8B878 // 金线滚边（与现有富户 trim 同色值）
        else -> baseTrimArgb // 镶边：职业 trim 原色
    }
}
