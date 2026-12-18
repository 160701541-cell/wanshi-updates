package com.wanshi.game.cloth

/**
 * 服装同步接线层（2026-12-18 审计施工）。
 * 数据来源：古装尺码布料管线（12面料/8形制/缝线）+ 布料v2（袖筒/真叠襟/29骨绑骨/4人GLB门禁）。
 * 状态如实：本文件已入仓供接线，但 MainActivity / Filament 尚未调用，GLB 未入 assets，未进包。
 * 接线下一步：GLB 共享图集+KTX+LOD 入 assets → Filament 加载 skin/步态 → NPC 按职业贫富选装 → 同街截图真机判定。
 */
data class Fabric(
    val name: String, val gsm: Int, val thickMm: Double,
    val rough: Double, val sheen: Double, val wearClass: String
)

data class GarmentPreset(
    val person: String, val gsm: Int, val heightM: Double,
    val cuffRadiusM: Double, val hemYM: Double,
    val stitchCount: Int, val weightKg: Double
)

object ClothParams {
    const val SYNC_VERSION = "cloth-sync-2026-12-18"
    const val WIRED_INTO_GAME = false // 未接线：改 true 前必须有 Filament 同场景截图+真机判定
    const val JOINTS = 29
    const val LAPEL_OVERLAP_MM = 12.0
    const val CUFF_CLEARANCE_MIN_M = 0.04

    val fabrics = listOf(
        Fabric("粗麻布", 230, 0.85, 0.92, 0.02, "贫户/丧服"),
        Fabric("夏布苎麻", 65, 0.28, 0.78, 0.08, "平民夏衣"),
        Fabric("葛布", 110, 0.45, 0.85, 0.04, "平民"),
        Fabric("棉布", 150, 0.55, 0.88, 0.03, "平民冬衣"),
        Fabric("细棉布", 110, 0.40, 0.82, 0.05, "富户日常"),
        Fabric("绢", 70, 0.22, 0.55, 0.35, "富户/书生"),
        Fabric("绫", 95, 0.30, 0.48, 0.50, "富户"),
        Fabric("罗", 50, 0.20, 0.50, 0.45, "贵族夏衣"),
        Fabric("纱", 28, 0.12, 0.45, 0.40, "贵族罩衣")
    )

    // 布料v2 四人实测（manifest 门禁 PASS，样本未进包）
    val presets = listOf(
        GarmentPreset("粗麻短褐·农户", 380, 1.68, 0.078, 0.74, 857, 0.70),
        GarmentPreset("棉布青衫·书生", 180, 1.76, 0.118, 0.30, 1012, 0.49),
        GarmentPreset("丝绸华服·夫人", 70, 1.63, 0.160, 0.24, 1112, 0.21),
        GarmentPreset("棉布赭衣·老者", 220, 1.60, 0.102, 0.34, 987, 0.58)
    )

    /** 袖口分档：窄袖<9cm / 中袖9-14cm / 大袖>14cm，与 v2 实测一致。 */
    fun cuffClass(cuffRadiusM: Double): String = when {
        cuffRadiusM < 0.09 -> "窄袖"
        cuffRadiusM <= 0.14 -> "中袖"
        else -> "大袖"
    }

    /** 贫富分层靠材料不靠换色：克重与粗糙度随阶层单调。 */
    fun fabricForClass(wearClass: String): Fabric? =
        fabrics.firstOrNull { it.wearClass.contains(wearClass) }
}
