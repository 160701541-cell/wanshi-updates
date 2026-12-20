package com.wanshi.game.render3d

import com.wanshi.game.EcoBehavior
import com.wanshi.game.Weather
import kotlin.math.sin

/**
 * plant-patch-0022: 把逻辑层物候/天气/绝对天喂进真3D植物生成。
 *
 * 此前 (af77599 复核): Village3DScene 只传 season+snowCover 布尔,
 * EcoBehavior.Phenology.leafFall/leafStage 主画面零消费者,
 * TreeGrowth 年龄是 ageForSeed 伪年龄 (不随游戏天推进),
 * sunAzimuth/windLean 恒默认值, 树静态无风雨响应。
 * 本对象是唯一映射口径: 纯函数, 同 (month, absoluteDay, weather)
 * 恒同结果; 散布坐标仍归 VegetationGen (种子确定性不变),
 * Ecology.plants 的 18x18 网格坐标与村落米制不对齐, 不在此硬接。
 */
object PlantFeed {

    data class Feed(
        val leafFall: Float,      // 0..1 落叶比例 (EcoBehavior 月表)
        val leafStage: Int,       // 0嫩绿 1深绿 2金黄 3枯褐
        val blossom: Float,       // 0..1 春花强度
        val snowCover: Float,     // 0..1 积雪
        val windMs: Float,        // 风速 m/s (BlackboardSky 天气表)
        val rain01: Float,        // 降雨强度 0..1
        val ageOffsetYears: Float,// 绝对天推进的树龄增量 (年)
        val sunAzimuthRad: Float, // 向阳方位: 南=+Z 故 0 (见 BlackboardSky 坐标约定)
        val windLean: Float       // 常年风倾斜 m/m高
    )

    /** 基准日: ageForSeed 伪年龄视为此日的年龄, 之后随绝对天生长。 */
    const val BASE_DAY = 0L

    fun of(month: Int, absoluteDay: Long, weather: Weather.Kind): Feed {
        val ph = EcoBehavior.phenology(month)
        val wind = BlackboardSky.WEATHER_TABLE.getValue(weather).windMs
        return Feed(
            leafFall = ph.leafFall.coerceIn(0f, 1f),
            leafStage = ph.leafStage.coerceIn(0, 3),
            blossom = ph.blossom.coerceIn(0f, 1f),
            snowCover = ph.snowCover.coerceIn(0f, 1f),
            windMs = wind,
            rain01 = if (weather == Weather.Kind.RAIN) 1f else 0f,
            // 一年 360 天 (Seasons 口径); 只增不减到负, 防旧档倒退
            ageOffsetYears = ((absoluteDay - BASE_DAY).coerceAtLeast(0L)) / 360f,
            sunAzimuthRad = 0f,
            // 风倾斜: 1.2m/s 微风 0.012 .. 3.4m/s 雨天 0.034, 封顶 0.06
            windLean = (wind * 0.01f).coerceIn(0f, 0.06f)
        )
    }

    /** 叶团保留率: 常绿忽略 leafFall 只受雪压; 落叶树 (1-leafFall)。 */
    fun leafKeep(evergreen: Boolean, feed: Feed): Float =
        if (evergreen) (1f - 0.1f * feed.snowCover).coerceIn(0.85f, 1f)
        else (1f - feed.leafFall).coerceIn(0.02f, 1f)

    /** 叶团半径缩放: leafFall 越大冠越瘦; 雨天冠略垂胀 5%。 */
    fun leafRadiusScale(evergreen: Boolean, feed: Feed): Float {
        val fall = if (evergreen) 0f else feed.leafFall
        return (1f - 0.85f * fall) * (1f + 0.05f * feed.rain01)
    }

    /** 叶色明度系数: leafStage 嫩绿亮/金黄中/枯褐暗; 雨天压暗 18%。 */
    fun leafShade(feed: Feed): Float {
        val stage = when (feed.leafStage) {
            0 -> 1.08f; 2 -> 0.96f; 3 -> 0.78f; else -> 1f
        }
        return stage * (1f - 0.18f * feed.rain01)
    }

    /** 风摆幅值 (米): 风速 x0.01 封顶 0.15, 与 2358 草案同口径。 */
    fun windAmpM(feed: Feed): Float = (feed.windMs * 0.01f).coerceIn(0f, 0.15f)

    /**
     * 风摆桶偏移: 在 VegetationGen.windOffset 固定 4cm 基础上按真实
     * 风速缩放; 频率随风速 0.5..1.2Hz。纯函数可单测幅值上限。
     */
    fun windOffset(bucket: Int, tSec: Float, feed: Feed): Pair<Float, Float> =
        windOffset(bucket, tSec, feed.windMs)

    fun windOffset(bucket: Int, tSec: Float, windMs: Float): Pair<Float, Float> {
        val amp = (windMs * 0.01f).coerceIn(0f, 0.15f)
        val freq = (0.5f + windMs * 0.15f).coerceIn(0.5f, 1.2f)
        val ph = bucket * 1.5708f
        return (amp * sin(tSec * freq * 6.28318f + ph)) to
            (amp * 0.57f * sin(tSec * freq * 4.8f + ph * 1.34f))
    }
}
