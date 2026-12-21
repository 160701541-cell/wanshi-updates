package com.wanshi.game.gate

// 资产入包门:开源/程序化资产进正式包前统一化验收(美术圣经口径),任一具名拒绝整批打回。
enum class License { ORIGINAL, CC0, MIT, APACHE2, GPL, NC, SA, UNKNOWN }
enum class Kind { PERSON, BUILDING, PROP, PLANT, TERRAIN }

data class Asset(
    val id: String, val kind: Kind, val license: License,
    val heightM: Double, val widthM: Double, val depthM: Double,
    val triangles: Int, val lodLevels: Int, val lod1Ratio: Double,
    val hasUv: Boolean, val hasNormal: Boolean, val texturePx: Int,
    val roughness: Double, val metallic: Double,
    val isFlatBillboard: Boolean, val isAiImage: Boolean,
    val bones: Int, val animations: Int,
    val manifestBytes: Long, val actualBytes: Long,
    val manifestSha: String, val actualSha: String,
    val inManifest: Boolean
)

sealed class Verdict {
    object Pass : Verdict()
    data class Reject(val reasons: List<String>) : Verdict()
}

object AssetGate {
    // 面数预算(三角):人物/建筑/道具/植物/地形块
    fun triBudget(kind: Kind): Int = when (kind) {
        Kind.PERSON -> 40000; Kind.BUILDING -> 30000; Kind.PROP -> 8000
        Kind.PLANT -> 6000; Kind.TERRAIN -> 60000
    }
    fun heightRange(kind: Kind): Pair<Double, Double> = when (kind) {
        Kind.PERSON -> 1.2 to 2.2; Kind.BUILDING -> 2.2 to 30.0; Kind.PROP -> 0.05 to 6.0
        Kind.PLANT -> 0.1 to 25.0; Kind.TERRAIN -> 0.0 to 500.0
    }

    fun check(a: Asset): Verdict {
        val r = mutableListOf<String>()
        if (a.id.isBlank()) r += "id为空"
        if (a.license == License.GPL || a.license == License.NC || a.license == License.SA || a.license == License.UNKNOWN)
            r += "许可证不许进正式包:${a.license}"
        if (a.isFlatBillboard) r += "纸片/平面立牌禁止"
        if (a.isAiImage) r += "AI图禁止入游戏"
        val dims = listOf(a.heightM, a.widthM, a.depthM, a.lod1Ratio, a.roughness, a.metallic)
        if (dims.any { it.isNaN() || it.isInfinite() }) r += "数值NaN/Inf"
        val (lo, hi) = heightRange(a.kind)
        if (a.heightM < lo || a.heightM > hi) r += "高度${a.heightM}m超出${a.kind}真实比例[$lo,$hi]"
        if (a.widthM <= 0 || a.depthM <= 0) r += "宽深非正(疑平面)"
        if (a.triangles <= 0) r += "面数为零"
        if (a.triangles > triBudget(a.kind)) r += "面数${a.triangles}超预算${triBudget(a.kind)}"
        if (a.lodLevels < 2) r += "缺LOD(须>=2级)"
        if (a.lod1Ratio <= 0.0 || a.lod1Ratio > 0.6) r += "LOD1面数比${a.lod1Ratio}须(0,0.6]"
        if (!a.hasUv) r += "缺UV"
        if (!a.hasNormal) r += "缺法线"
        if (a.texturePx < 256 || a.texturePx > 2048 || (a.texturePx and (a.texturePx - 1)) != 0)
            r += "纹理${a.texturePx}px须256..2048的2幂"
        if (a.roughness < 0.0 || a.roughness > 1.0) r += "roughness越界"
        if (a.metallic < 0.0 || a.metallic > 1.0) r += "metallic越界"
        if (a.kind == Kind.PERSON) {
            if (a.bones < 15) r += "人物骨骼${a.bones}<15(僵尸模风险)"
            if (a.animations < 3) r += "人物动画${a.animations}<3(至少待机/走/跑)"
        }
        if (!a.inManifest) r += "未登记资产清单"
        if (a.manifestBytes != a.actualBytes || a.actualBytes <= 0) r += "清单体积与实物不一致"
        val shaRe = Regex("^[0-9a-f]{64}$")
        if (!shaRe.matches(a.manifestSha) || a.manifestSha != a.actualSha) r += "sha256不一致/格式非法"
        return if (r.isEmpty()) Verdict.Pass else Verdict.Reject(r)
    }

    // 整批:任一拒绝整批打回;同id重复打回;空批打回
    fun checkBatch(list: List<Asset>): Verdict {
        if (list.isEmpty()) return Verdict.Reject(listOf("空批"))
        val dup = list.groupBy { it.id }.filter { it.value.size > 1 }.keys
        val r = mutableListOf<String>()
        if (dup.isNotEmpty()) r += "id重复:$dup"
        for (a in list) {
            val v = check(a)
            if (v is Verdict.Reject) r += "${a.id}:${v.reasons.joinToString(";")}"
        }
        return if (r.isEmpty()) Verdict.Pass else Verdict.Reject(r)
    }
}
