package com.wanshi.game.blackboard

import com.wanshi.game.Weather
import com.wanshi.game.render3d.BlackboardSky
import kotlin.math.exp
import kotlin.math.max

/**
 * 黑板5组接线层（2026-12-18）：把已入仓未接线的天空/夜光/按键/物品
 * 与画面边界修复（仰望沉地、黄昏曝光带宽、天气切换跳变、批0静默）
 * 收敛到一处纯逻辑，控制器/MainActivity/行囊只调用，不再各写一套。
 * 参照：真机九图（v0.4.28/code50）+ 边界矩阵 D1/A3/A2。禁止二维验证图冒充。
 */
object BlackboardWiring {
    /** 天气 ordinal（0晴1阴2雨3雪4雾）-> Weather.Kind，越界钳制防闪退。 */
    fun weatherKind(ordinal: Int): Weather.Kind =
        Weather.Kind.values()[ordinal.coerceIn(0, Weather.Kind.values().lastIndex)]

    /** 画质档名 -> BlackboardSky tier 序号（0LOW 1MEDIUM 2HIGH 3ULTRA）。 */
    fun skyTier(tierName: String): Int = when (tierName) {
        "LOW" -> 0; "MEDIUM" -> 1; "ULTRA" -> 3; else -> 2
    }

    /** 夜光池真点光预算：满配/高12、中8、低4（组2 spec）。 */
    fun nightLightBudget(tierName: String): Int = when (tierName) {
        "LOW" -> 4; "MEDIUM" -> 8; else -> 12
    }

    // ---- 画面边界：仰望沉地 ----
    /** 相机最低高度 m：仰望 -65° 无钳制时沉到 0.07m 穿地（边界门禁实测）。 */
    const val MIN_CAM_HEIGHT_M = 0.35
    fun clampCamY(camY: Double, playerAltM: Float): Double =
        max(camY, playerAltM.toDouble() + MIN_CAM_HEIGHT_M)

    // ---- 画面边界：黄昏曝光过渡带宽 10° ----
    /**
     * 曝光 EV 随太阳高度角连续曲线，过渡带宽 10°（sigmoid 分母）。
     * 旧 /6 带宽晨昏 ΔEV 0.405/5min 被边界门禁打回（天一下子黑）；
     * /10 后逐 5 游戏分钟 ΔEV < 0.35。sunDim 为天气阳光衰减 0..1。
     */
    const val EXPOSURE_BAND_DEG = 10.0
    fun exposureEv(sunAltDeg: Double, sunDim: Float = 0f): Double =
        6.0 + 9.0 / (1.0 + exp(-sunAltDeg / EXPOSURE_BAND_DEG)) - sunDim * 2.0

    /** 白天权重 0..1（同 10° 带宽），GI 光圈/ISO 昼夜插值用。 */
    fun dayWeight(sunAltDeg: Double): Float =
        (1.0 / (1.0 + exp(-sunAltDeg / EXPOSURE_BAND_DEG))).toFloat()

    // ---- 画面边界：天气切换 1.5 秒渐变 ----
    const val WEATHER_BLEND_SEC = 1.5f

    /** 天气切换渐变：from->to 在 1.5s 内 smoothstep，雾密度/阳光衰减同源插值防跳变。 */
    class WeatherBlend(private var from: Int, private var to: Int, private var startSec: Float) {
        fun retarget(weather: Int, nowSec: Float) {
            if (weather == to) return
            from = to; to = weather; startSec = nowSec
        }
        fun factor(nowSec: Float): Float {
            val t = ((nowSec - startSec) / WEATHER_BLEND_SEC).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        val current: Int get() = to
        val previous: Int get() = from
        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun fogDensity(nowSec: Float): Float {
            val a = BlackboardSky.WEATHER_TABLE.getValue(weatherKind(from))
            val b = BlackboardSky.WEATHER_TABLE.getValue(weatherKind(to))
            return lerp(3f / a.fogVisibilityM, 3f / b.fogVisibilityM, factor(nowSec))
        }
        fun sunDim(nowSec: Float): Float {
            val a = BlackboardSky.WEATHER_TABLE.getValue(weatherKind(from))
            val b = BlackboardSky.WEATHER_TABLE.getValue(weatherKind(to))
            return lerp(a.sunDim, b.sunDim, factor(nowSec))
        }
        /** 通用数值渐变（曝光 ISO/光圈等天气相关量）。 */
        fun blendValue(fromValue: Float, toValue: Float, nowSec: Float): Float =
            lerp(fromValue, toValue, factor(nowSec))
    }

    // ---- 画面边界：批0告警（场景消失不静默） ----
    /**
     * 批数 0 且村落已加载/已呈现过 = 场景消失嫌疑，必须告警落诊断，
     * 不许 HUD 静默显 0/50。首帧未加载（villageLoaded=false）不误报。
     */
    fun batchZeroAlarm(batches: Int, villageLoaded: Boolean, presentedOnce: Boolean): Boolean =
        batches <= 0 && villageLoaded && presentedOnce

    // ---- 按键/修炼接线：地点名 -> 修炼场所门禁 ----
    fun placeKind(location: String): PlaceKind = when {
        location.contains("集市") || location.contains("市集") -> PlaceKind.MARKET
        location.contains("宗门") -> PlaceKind.SECT_HALL
        location.contains("洞府") || location.contains("洞") -> PlaceKind.CAVE
        location.contains("道观") || location.contains("寺") || location.contains("庙") -> PlaceKind.TEMPLE
        location.contains("客栈") -> PlaceKind.INN_ROOM
        location.contains("山巅") || location.contains("山顶") -> PlaceKind.MOUNTAIN
        location.contains("山") || location.contains("林") || location.contains("野外") -> PlaceKind.FOREST
        location.contains("田") || location.contains("村外") -> PlaceKind.FIELD
        location.contains("静室") || location.contains("家中") || location.contains("屋") ||
            location.contains("房") -> PlaceKind.HOME_ROOM
        location.contains("官道") || location.contains("路") -> PlaceKind.ROAD
        else -> PlaceKind.STREET // 村镇街道默认大街：修炼门禁拒绝并给去处
    }

    fun cultivateVerdict(location: String, speedMs: Float, inCombat: Boolean,
                         crowdWithin8m: Int, stamina: Int): CultivateVerdict =
        CultivationGate.judge(placeKind(location), speedMs, inCombat, crowdWithin8m, stamina)

    // ---- 物品接线：背包/商店按中文名查组5引擎，显示价=成交价同源 ----
    fun itemByName(name: String): ItemHudEngine.Item? =
        ItemHudEngine.items.firstOrNull { it.name == name }

    /** 行囊详情行：可用性+买卖价（文），材料不可用给原因。无匹配返回 null 不编造。 */
    fun itemDetailLine(name: String): String? {
        val it = itemByName(name) ?: return null
        val use = ItemHudEngine.use(it.id)
        return if (use.first) "可用：${use.second} · 买${it.displayPriceBuy}文 卖${it.displayPriceSell}文（显示价=成交价）"
        else "不可直接使用：${use.second} · 买${it.displayPriceBuy}文 卖${it.displayPriceSell}文"
    }

    /** 商店库存行价：组5引擎价优先，无匹配回退调用方参考价并标注来源不同。 */
    fun shopPriceLine(name: String, fallbackPriceText: String): String {
        val it = itemByName(name) ?: return fallbackPriceText
        return "买${it.displayPriceBuy}文 卖${it.displayPriceSell}文（显示价=成交价）"
    }
}
