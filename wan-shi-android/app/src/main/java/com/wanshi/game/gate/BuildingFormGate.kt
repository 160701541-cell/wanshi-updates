// BuildingFormGate: 建筑形制/贫富分层/村落常识审计门 (stage 纯逻辑, 未合入主源)
// 依据: 美术圣经 §11 村落常识与贫富分层 + §11.3 宅院进深与收入对应
// 治整类: 全村同尺寸同形制只换屋顶色、贫富看不出、比例失真(门比人矮/层高像仓库)、
//         朝向乱/路穿院穿祠堂、收入与户型脱钩、账本不闭环、NaN 毒化生成器。
package com.wanshi.game.gate

enum class WealthTier { RICH, COMFORTABLE, POOR, DESTITUTE }
enum class WallMat { BLUE_BRICK, LIME_PLASTER, RAMMED_EARTH, THATCH_SHED }
enum class RoofMat { GREY_TILE, GREY_TILE_OLD, THATCH, SINGLE_SLOPE_THATCH }

data class Household(
    val id: String,
    val annualIncomeSilver: Double,   // 年入折银两, 1000文=1两
    val annualExpenseSilver: Double,
    val declaredSurplusSilver: Double,
    val population: Int,
    val servants: Int,
    val courtyardDepth: Int,          // 进深: 3/2 富, 1 殷实, 0 独院贫/无院赤贫以 hasCourtyard 区分
    val hasCourtyard: Boolean,
    val wall: WallMat,
    val roof: RoofMat,
    val storeyHeightM: Double,        // 层高 2.6-3.4
    val doorHeightM: Double,          // 门高 1.9-2.2
    val roofSlopeDeg: Double,         // 坡度 24-38 (单坡棚 15-30)
    val facingSouthDeg: Double,       // 朝向偏差: 0=正南, |x|<=20 坐北朝南
    val gateOnSouthYard: Boolean,     // 门开南院
    val roadConnectsGate: Boolean,    // 石板路连门到街
    val roadCrossesYard: Boolean,     // 路穿院 = 违规
    val distToAxisM: Double,          // 距村中轴/祠堂距离: 富近轴贫靠边
    val footprintM2: Double,
    val seamlessInterior: Boolean,    // 房间无缝进出不换场景
    val paletteRegistered: Boolean,   // 色板已登记, 无野色
    val textureDensityOk: Boolean     // 纹理密度与同场景一致, 无拉伸糊面
)

object BuildingFormGate {
    fun tierOf(incomeSilver: Double): WealthTier? = when {
        incomeSilver.isNaN() || incomeSilver.isInfinite() || incomeSilver < 0.0 -> null
        incomeSilver > 80.0 -> WealthTier.RICH
        incomeSilver >= 20.0 -> WealthTier.COMFORTABLE
        incomeSilver >= 8.0 -> WealthTier.POOR
        else -> WealthTier.DESTITUTE
    }

    /** 单户审计, 返回具名违规列表; 空=过。 */
    fun auditHouse(h: Household): List<String> {
        val v = mutableListOf<String>()
        val tier = tierOf(h.annualIncomeSilver)
        if (tier == null) { v += "BAD_INCOME:${h.id}"; return v }
        if (h.annualExpenseSilver.isNaN() || h.declaredSurplusSilver.isNaN() ||
            h.storeyHeightM.isNaN() || h.doorHeightM.isNaN() || h.roofSlopeDeg.isNaN() ||
            h.facingSouthDeg.isNaN() || h.distToAxisM.isNaN() || h.footprintM2.isNaN()) {
            v += "NAN_FIELD:${h.id}"; return v
        }
        // 账本闭环: 收入-支出=结余 (容差 0.01 两); 赤贫入不敷出允许结余为负但须对账
        val calc = h.annualIncomeSilver - h.annualExpenseSilver
        if (kotlin.math.abs(calc - h.declaredSurplusSilver) > 0.01) v += "LEDGER_NOT_CLOSED:${h.id}"
        if (h.population <= 0) v += "NO_POPULATION:${h.id}"
        if (h.servants < 0) v += "BAD_SERVANTS:${h.id}"
        if (tier != WealthTier.RICH && h.servants > 0) v += "SERVANTS_WITHOUT_WEALTH:${h.id}"
        // 真实比例照单
        if (h.storeyHeightM < 2.6 || h.storeyHeightM > 3.4) v += "STOREY_HEIGHT:${h.id}=${h.storeyHeightM}"
        if (h.doorHeightM < 1.9 || h.doorHeightM > 2.2) v += "DOOR_HEIGHT:${h.id}=${h.doorHeightM}"
        if (h.doorHeightM >= h.storeyHeightM) v += "DOOR_TALLER_THAN_STOREY:${h.id}"
        val slopeOk = if (tier == WealthTier.DESTITUTE) h.roofSlopeDeg in 15.0..30.0
                      else h.roofSlopeDeg in 24.0..38.0
        if (!slopeOk) v += "ROOF_SLOPE:${h.id}=${h.roofSlopeDeg}"
        // 朝向与路
        if (kotlin.math.abs(h.facingSouthDeg) > 20.0) v += "NOT_FACING_SOUTH:${h.id}"
        if (h.hasCourtyard && !h.gateOnSouthYard) v += "GATE_NOT_SOUTH:${h.id}"
        if (!h.roadConnectsGate) v += "ROAD_NOT_CONNECTED:${h.id}"
        if (h.roadCrossesYard) v += "ROAD_CROSSES_YARD:${h.id}"
        // 进深/材质与收入带严格对应
        when (tier) {
            WealthTier.RICH -> {
                if (h.courtyardDepth < 2 || h.courtyardDepth > 3) v += "RICH_DEPTH:${h.id}=${h.courtyardDepth}"
                if (!h.hasCourtyard) v += "RICH_NO_COURTYARD:${h.id}"
                if (h.wall != WallMat.BLUE_BRICK) v += "RICH_WALL:${h.id}"
                if (h.roof != RoofMat.GREY_TILE) v += "RICH_ROOF:${h.id}"
                if (h.distToAxisM > 60.0) v += "RICH_TOO_FAR_FROM_AXIS:${h.id}"
            }
            WealthTier.COMFORTABLE -> {
                if (h.courtyardDepth != 1) v += "COMFORT_DEPTH:${h.id}=${h.courtyardDepth}"
                if (!h.hasCourtyard) v += "COMFORT_NO_COURTYARD:${h.id}"
                if (h.wall != WallMat.LIME_PLASTER) v += "COMFORT_WALL:${h.id}"
                if (h.roof == RoofMat.THATCH || h.roof == RoofMat.SINGLE_SLOPE_THATCH) v += "COMFORT_ROOF:${h.id}"
            }
            WealthTier.POOR -> {
                if (h.courtyardDepth != 0) v += "POOR_DEPTH:${h.id}=${h.courtyardDepth}"
                if (h.wall != WallMat.RAMMED_EARTH) v += "POOR_WALL:${h.id}"
                if (h.roof != RoofMat.THATCH) v += "POOR_ROOF:${h.id}"
                if (h.distToAxisM < 40.0) v += "POOR_TOO_CLOSE_TO_AXIS:${h.id}"
            }
            WealthTier.DESTITUTE -> {
                if (h.courtyardDepth != 0 || h.hasCourtyard) v += "DESTITUTE_HAS_COURTYARD:${h.id}"
                if (h.wall != WallMat.THATCH_SHED) v += "DESTITUTE_WALL:${h.id}"
                if (h.roof != RoofMat.SINGLE_SLOPE_THATCH) v += "DESTITUTE_ROOF:${h.id}"
                if (h.distToAxisM < 60.0) v += "DESTITUTE_TOO_CLOSE_TO_AXIS:${h.id}"
                if (h.footprintM2 > 30.0) v += "DESTITUTE_TOO_BIG:${h.id}"
            }
        }
        if (h.footprintM2 <= 0.0) v += "BAD_FOOTPRINT:${h.id}"
        if (!h.seamlessInterior) v += "INTERIOR_SCENE_SWAP:${h.id}"
        if (!h.paletteRegistered) v += "UNREGISTERED_COLOR:${h.id}"
        if (!h.textureDensityOk) v += "TEXTURE_DENSITY:${h.id}"
        return v
    }

    /** 全村审计: 单户全过 + 整村分层/多样性/地块不重叠口径。 */
    fun auditVillage(houses: List<Household>, plotOverlaps: Int): List<String> {
        val v = mutableListOf<String>()
        if (houses.isEmpty()) return listOf("EMPTY_VILLAGE")
        houses.forEach { v += auditHouse(it) }
        if (plotOverlaps > 0) v += "PLOT_OVERLAP:$plotOverlaps"
        val tiers = houses.mapNotNull { tierOf(it.annualIncomeSilver) }.toSet()
        if (houses.size >= 8 && tiers.size < 3) v += "NO_WEALTH_STRATIFICATION:tiers=${tiers.size}"
        // 全村同形制打回: (进深,墙,顶,占地取整) 唯一组合占比过低
        val forms = houses.map { "${it.courtyardDepth}|${it.wall}|${it.roof}|${(it.footprintM2 / 10).toInt()}" }.toSet()
        if (houses.size >= 8 && forms.size * 3 < houses.size) v += "ALL_SAME_FORM:forms=${forms.size}/${houses.size}"
        // 富户平均占地须明显大于赤贫 (一眼分层), 两档都在时查
        val rich = houses.filter { tierOf(it.annualIncomeSilver) == WealthTier.RICH }
        val dest = houses.filter { tierOf(it.annualIncomeSilver) == WealthTier.DESTITUTE }
        if (rich.isNotEmpty() && dest.isNotEmpty()) {
            val ra = rich.map { it.footprintM2 }.average()
            val da = dest.map { it.footprintM2 }.average()
            if (ra < da * 3.0) v += "RICH_NOT_VISIBLY_BIGGER:rich=$ra dest=$da"
        }
        val ids = houses.map { it.id }
        if (ids.toSet().size != ids.size) v += "DUPLICATE_HOUSE_ID"
        return v
    }
}
