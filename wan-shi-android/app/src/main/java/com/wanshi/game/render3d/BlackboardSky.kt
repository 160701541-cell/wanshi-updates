// 黑板15条移植组1：天空天体天气真几何（原样本 SkyWeather，因仓内已有同名对象改名 BlackboardSky，逻辑不变）。
// 参照：真机九图无太阳月亮星星天气；验收须模拟器/真机同场景截图，禁止二维对比。
package com.wanshi.game.render3d

import com.wanshi.game.Weather
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 黑板施工组1/5: 太阳/月亮/星星可见 + 像样天空 + 天气(雨雪雾云) —— Filament 真3D层。
 *
 * 根因(查 0.4.21 本地副本 VillageFilamentController):
 *  - 天空只是 Skybox.Builder().color(单色), 无渐变/无日月星辰几何;
 *  - 太阳光方向写死 (-0.45,-1,-0.35), 只按整点阶梯改强度, 东升西落不存在;
 *  - Weather.Kind / SceneDynamics(粒子规格/星光强度) 只接了 2D Compose 层,
 *    Frame 快照根本没有 weather/fracHour 字段, 3D 层无从知道天气;
 *  - View 没有 FogOptions, 雨雪云在 3D 里没有任何几何。
 *
 * 本文件是纯 Kotlin(无 Android 依赖, 只依赖 Weather.Kind 枚举), 与 VillageMesh
 * 同口径: 运行时程序化生成 GLB 字节交 Filament, 源码即资产, 固定种子可复现。
 * 全部批量参数化: 星星/云团/雨丝/雪花都是种子批量生成, 无手搓单品;
 * 全部真几何: 天穹球面、日月球体、星点八面体、云团椭球簇、雨丝细长盒、
 * 雪花八面体, 无 2D 贴图/纸片冒充(材质 unlit+顶点色, 无纹理)。
 *
 * 坐标约定: +X 东, +Y 上, -Z 北(故正午太阳在南 = +Z 方向)。
 * 若主工程世界朝向相反, 只改 NORTH_SIGN 一处。
 * 天穹/日/月/星以玩家为中心(控制器每帧平移根节点), 半径 < farPlane(LOW 700m)。
 */
object BlackboardSky {

    const val NORTH_SIGN = -1f          // 北 = NORTH_SIGN * Z
    const val LATITUDE_DEG = 30.0       // 杭州/米仓山一带约北纬30°
    const val DOME_RADIUS_M = 620f      // < LOW farPlane 700
    const val SUN_RADIUS_M = 19f        // 角直径约3.5°(真实0.53°, 放大保可见, 已登记)
    const val MOON_RADIUS_M = 15f       // 角直径约2.8°
    const val SYNODIC_DAYS = 29.53059  // 朔望月

    // ---------------------------------------------------------------- 天气视觉规格表
    /** 一种天气的全部视觉参数(施工照单, QA 对照此表)。 */
    data class WeatherVisual(
        val kind: Weather.Kind,
        val cloudCover: Float,      // 云量 0..1
        val cloudClusters: Int,     // 云团簇数(HIGH档基准, 按档缩放)
        val cloudDarkness: Float,   // 云底压暗 0..1
        val cloudAltitudeM: Float,  // 云底高度
        val precip: Precip,
        val precipCount: Int,       // HIGH档基准粒子数(单层tile, 实际建2层)
        val precipSpeedMs: Float,   // 下落速度 m/s
        val fogVisibilityM: Float,  // 目标能见度(米)
        val sunDim: Float,          // 阳光衰减 0..1(1=全遮)
        val starDim: Float,         // 星光衰减 0..1
        val windMs: Float           // 风速(云漂移/雨丝倾斜)
    )
    enum class Precip { NONE, RAIN, SNOW }

    /**
     * 云漂移偏移(天空线): 三角波往返[-120,120]m, 替代旧取模回绕的
     * 瞬间跳变240m(近云肉眼可见瞬移)。纯函数可单测连续性:
     * |sway(t+dt)-sway(t)| <= wind*dt 恒成立。
     */
    fun cloudSway(tSec: Float, windMs: Float): Float {
        val span = 240f
        val phase = ((tSec * windMs) % (span * 2f) + span * 2f) % (span * 2f)
        return if (phase < span) phase - 120f else 360f - phase
    }

    val WEATHER_TABLE: Map<Weather.Kind, WeatherVisual> = listOf(
        WeatherVisual(Weather.Kind.SUNNY,  0.12f, 7,  0.08f, 165f, Precip.NONE, 0,    0f,   1200f, 0.05f, 0.0f,  1.2f),
        WeatherVisual(Weather.Kind.CLOUDY, 0.72f, 26, 0.38f, 145f, Precip.NONE, 0,    0f,   700f, 0.55f, 0.85f, 2.0f),
        WeatherVisual(Weather.Kind.RAIN,   0.92f, 34, 0.62f, 118f, Precip.RAIN, 1500, 9.5f, 260f, 0.82f, 1.0f,  3.4f),
        WeatherVisual(Weather.Kind.SNOW,   0.85f, 30, 0.30f, 132f, Precip.SNOW, 950,  1.1f, 210f, 0.68f, 1.0f,  1.6f),
        WeatherVisual(Weather.Kind.FOG,    0.45f, 10, 0.10f, 60f,  Precip.NONE, 0,    0f,   65f,  0.72f, 1.0f,  0.5f)
    ).associateBy { it.kind }

    /** 画质档缩放(与 QualityTier 对齐: 0=LOW 1=MEDIUM 2=HIGH 3=ULTRA)。 */
    data class TierScale(val starCount: Int, val cloudScale: Float, val precipScale: Float, val halo: Boolean)
    val TIER_SCALES = listOf(
        TierScale(180, 0.45f, 0.35f, false),
        TierScale(350, 0.65f, 0.55f, true),
        TierScale(600, 1.00f, 1.00f, true),
        TierScale(900, 1.30f, 1.45f, true)
    )

    // ---------------------------------------------------------------- 天文
    data class Celestial(
        val sunDir: FloatArray,     // 指向太阳的单位向量(世界系)
        val sunElevDeg: Double,
        val sunAzimDeg: Double,     // 0=北 90=东 180=南 270=西
        val moonDir: FloatArray,
        val moonElevDeg: Double,
        val moonIllumination: Double, // 0..1 朔..望
        val moonAgeDays: Double
    )

    private fun dirFromElevAzim(elevDeg: Double, azimDeg: Double): FloatArray {
        val e = Math.toRadians(elevDeg); val a = Math.toRadians(azimDeg)
        // azim 0=北(-Z*NORTH_SIGN约定下北向量=(0,0,NORTH_SIGN)), 90=东(+X)
        val horiz = cos(e)
        return floatArrayOf(
            (horiz * sin(a)).toFloat(),
            sin(e).toFloat(),
            (NORTH_SIGN * horiz * cos(a)).toFloat()
        )
    }

    /** 太阳高度/方位: 纬度+赤纬(年积日)+时角, 教科书公式, 非拍脑袋。 */
    fun sunPosition(fracHour: Double, dayOfYear: Int): Pair<Double, Double> {
        val phi = Math.toRadians(LATITUDE_DEG)
        val decl = Math.toRadians(-23.44 * cos(2 * PI / 365.0 * (dayOfYear + 10)))
        val hourAngle = Math.toRadians(15.0 * (fracHour - 12.0))
        val sinElev = sin(phi) * sin(decl) + cos(phi) * cos(decl) * cos(hourAngle)
        val elev = asin(sinElev.coerceIn(-1.0, 1.0))
        val cosAzim = (sin(decl) - sin(elev) * sin(phi)) / (cos(elev) * cos(phi) + 1e-9)
        var azim = Math.toDegrees(acos(cosAzim.coerceIn(-1.0, 1.0)))
        if (fracHour > 12.0) azim = 360.0 - azim
        return Math.toDegrees(elev) to azim
    }

    fun celestial(fracHour: Double, dayOfYear: Int, absoluteDay: Long): Celestial {
        val (sunElev, sunAzim) = sunPosition(fracHour, dayOfYear)
        val age = ((absoluteDay % SYNODIC_DAYS) + SYNODIC_DAYS) % SYNODIC_DAYS
        val illum = (1.0 - cos(2 * PI * age / SYNODIC_DAYS)) / 2.0
        // 月亮每天迟升约50.47分钟: 以"月时"代入同一太阳公式近似月位,
        // 赤纬取太阳反相近似(满月与太阳相对)。精度够游戏可见性, 已登记为近似。
        val moonHour = ((fracHour - age * 0.8412) % 24.0 + 24.0) % 24.0
        val (moonElev, moonAzim) = sunPosition(moonHour, (dayOfYear + 182) % 365)
        return Celestial(
            dirFromElevAzim(sunElev, sunAzim), sunElev, sunAzim,
            dirFromElevAzim(moonElev, moonAzim), moonElev, illum, age
        )
    }

    // ---------------------------------------------------------------- 天空渐变
    /** 按太阳高度角的关键帧: (高度角, 天顶色, 地平色)。连续插值, 无整点跳变。 */
    private data class SkyKey(val elev: Double, val zenith: FloatArray, val horizon: FloatArray)
    // 线25：unlit COLOR_0 为 linear，sRGB 登记色须先线性化（旧直写天发白发灰）
    private fun rgb(hex: Int) = WanshiPalette.linear(hex)
    private val SKY_KEYS = listOf(
        SkyKey(-18.0, rgb(0x050914), rgb(0x0B1220)),  // 天文昏影终: 真夜
        SkyKey(-12.0, rgb(0x0A1428), rgb(0x1A2438)),
        SkyKey(-6.0,  rgb(0x1E3050), rgb(0x4A4A66)),  // 民用昏影: 暮蓝
        SkyKey(-2.0,  rgb(0x33507E), rgb(0xC97A4A)),  // 日出前橙边
        SkyKey(0.0,   rgb(0x3E6AA8), rgb(0xF0A860)),  // 日出/日落
        SkyKey(3.0,   rgb(0x4A86C4), rgb(0xF2C894)),
        SkyKey(8.0,   rgb(0x3E7CC8), rgb(0xCFE0EA)),  // 清晨
        SkyKey(20.0,  rgb(0x2E6CC4), rgb(0xBFD9E8)),  // 上午
        SkyKey(50.0,  rgb(0x2563BE), rgb(0xA8CCE4))   // 正午深蓝天顶
    )

    data class SkyFrame(
        val zenith: FloatArray, val horizon: FloatArray,
        val sunColor: FloatArray, val sunIntensityLux: Float,
        val moonIntensityLux: Float, val ambientLux: Float,
        val starVisibility: Float,  // 0..1
        val sunDiscVisibility: Float,
        val fogColor: FloatArray, val fogDensity: Float, val fogHeightM: Float,
        val cloudTint: FloatArray
    )

    private fun lerpC(a: FloatArray, b: FloatArray, t: Float) =
        floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t)
    private fun grey(c: FloatArray, t: Float): FloatArray {
        val g = 0.299f * c[0] + 0.587f * c[1] + 0.114f * c[2]
        return lerpC(c, floatArrayOf(g, g, g), t)
    }
    private fun scaleC(c: FloatArray, s: Float) =
        floatArrayOf((c[0] * s).coerceIn(0f, 1f), (c[1] * s).coerceIn(0f, 1f), (c[2] * s).coerceIn(0f, 1f))

    /**
     * 一帧天空参数: 时刻+日期+天气 -> 全部光/色/雾/可见度。
     * 控制器每帧调用(纯算术, 微秒级); 几何只在量化状态变化时重建(见 SkyStateKey)。
     */
    fun skyFrame(fracHour: Double, dayOfYear: Int, absoluteDay: Long, weather: Weather.Kind): SkyFrame {
        val cel = celestial(fracHour, dayOfYear, absoluteDay)
        val w = WEATHER_TABLE.getValue(weather)
        val e = cel.sunElevDeg
        val i = SKY_KEYS.indexOfLast { it.elev <= e }.coerceIn(0, SKY_KEYS.size - 2)
        val a = SKY_KEYS[i]; val b = SKY_KEYS[i + 1]
        val t = ((e - a.elev) / (b.elev - a.elev)).toFloat().coerceIn(0f, 1f)
        var zenith = lerpC(a.zenith, b.zenith, t)
        var horizon = lerpC(a.horizon, b.horizon, t)
        // 天气调制: 云量去饱和+压暗; 雾把地平推向雾色; 雪天增亮(雪面反照)
        val overcast = w.cloudCover
        zenith = scaleC(grey(zenith, overcast * 0.75f), 1f - overcast * 0.28f)
        horizon = scaleC(grey(horizon, overcast * 0.7f), 1f - overcast * 0.18f)
        if (weather == Weather.Kind.FOG) {
            val fogC = lerpC(horizon, rgb(0xC8CDD2), 0.75f)
            horizon = fogC; zenith = lerpC(zenith, fogC, 0.55f)
        }
        if (weather == Weather.Kind.SNOW) horizon = scaleC(horizon, 1.12f)
        // 太阳色温随高度: 地平橙红 -> 正午近白
        val warm = (1.0 - (e / 25.0).coerceIn(0.0, 1.0)).toFloat()
        val sunColor = lerpC(rgb(0xFFF4E0), rgb(0xFF7A30), warm * warm)
        val dayF = (sin(Math.toRadians(max(e, 0.0)))).toFloat()
        val sunLux = 105000f * dayF * (1f - w.sunDim) +
            if (e > -2.0 && e <= 0.0) 2500f * (1f - w.sunDim) else 0f
        val nightF = ((-(e) - 2.0) / 10.0).coerceIn(0.0, 1.0).toFloat()
        val moonLux = if (cel.moonElevDeg > 0) 900f * cel.moonIllumination.toFloat() *
            sin(Math.toRadians(cel.moonElevDeg)).toFloat() * (1f - w.sunDim) else 0f
        val ambient = 2600f + 30000f * dayF * (1f - overcast * 0.45f) + moonLux * 0.6f
        val stars = nightF * (1f - w.starDim) * (1f - cel.moonIllumination.toFloat() * 0.35f)
        val disc = ((e + 1.6) / 2.2).coerceIn(0.0, 1.0).toFloat() * (1f - w.cloudCover * 0.97f)
        // Filament FogOptions.density: 指数雾, density≈3/能见度 时远处约95%被雾吞
        val fogDensity = 3.0f / w.fogVisibilityM
        val cloudBase = lerpC(rgb(0xFFFFFF), rgb(0x8A929C), w.cloudDarkness)
        val cloudTint = scaleC(cloudBase, 0.34f + 0.66f * max(dayF, nightF * 0.12f))
        return SkyFrame(zenith, horizon, sunColor, sunLux, moonLux, ambient,
            stars, disc, horizon.copyOf(), fogDensity,
            if (weather == Weather.Kind.FOG) 9f else 2.5f, cloudTint)
    }

    /** 几何重建量化键: 天穹色/日月位置每0.05游戏小时(3游戏分钟)或天气/月相日变才重建。
     *  旧0.2h=太阳12游戏分钟跳一格, 仰望可见步进; hourFloat由存档分钟驱动,
     *  重建频率被分钟tick封顶, 不逐帧重建GLB。 */
    fun skyStateKey(fracHour: Double, weather: Weather.Kind, absoluteDay: Long): String =
        "${(fracHour / 0.05).toInt()}|${weather.name}|${absoluteDay % 30}"

    // ---------------------------------------------------------------- 网格(真几何)
    /** 顶点色网格累加器(与 VillageMesh.Mesh 同口径, 多了逐顶点 alpha)。 */
    class SkyMesh {
        val pos = ArrayList<Float>(); val nor = ArrayList<Float>()
        val col = ArrayList<Float>(); val idx = ArrayList<Int>()
        val triangles get() = idx.size / 3
        fun v(x: Float, y: Float, z: Float, n: FloatArray, c: FloatArray, alpha: Float = 1f): Int {
            pos.add(x); pos.add(y); pos.add(z)
            nor.add(n[0]); nor.add(n[1]); nor.add(n[2])
            col.add(c[0]); col.add(c[1]); col.add(c[2]); col.add(alpha)
            return pos.size / 3 - 1
        }
        fun tri(a: Int, b: Int, c: Int) { idx.add(a); idx.add(b); idx.add(c) }
        fun quad(a: Int, b: Int, c: Int, d: Int) { tri(a, b, c); tri(a, c, d) }
    }

    fun hash01(seed: Int): Float {
        var x = seed * 2654435761L
        x = x xor (x shr 13); x *= 1274126177L; x = x xor (x shr 16)
        return ((x and 0xFFFFFF).toFloat() / 0x1000000)
    }

    /** 天穹: 内翻球面, 顶点色=天顶->地平渐变(按高度角非线性), 地平下压暗防穿帮。 */
    fun buildDome(frame: SkyFrame, seg: Int = 40, rings: Int = 18): SkyMesh {
        val m = SkyMesh()
        for (r in 0..rings) {
            val phi = PI * r / rings            // 0=天顶 .. PI=天底
            val y = cos(phi); val horiz = sin(phi)
            val elevT = ((y + 0.12) / 1.12).coerceIn(0.0, 1.0)   // 地平附近渐变加密
            val grad = Math.pow(elevT, 0.62).toFloat()
            var c = lerpC(frame.horizon, frame.zenith, grad)
            if (y < -0.05) c = scaleC(c, 0.55f)  // 地下穹压暗(远山/地面遮挡外兜底)
            for (s in 0..seg) {
                val th = 2 * PI * s / seg
                val dir = floatArrayOf((horiz * cos(th)).toFloat(), y.toFloat(), (horiz * sin(th)).toFloat())
                m.v(dir[0] * DOME_RADIUS_M, dir[1] * DOME_RADIUS_M, dir[2] * DOME_RADIUS_M,
                    floatArrayOf(-dir[0], -dir[1], -dir[2]), c)
            }
        }
        for (r in 0 until rings) for (s in 0 until seg) {
            val a = r * (seg + 1) + s; val b = a + seg + 1
            m.quad(a, b, b + 1, a + 1)   // 内翻朝向
        }
        return m
    }

    /** 日/月球体: 月亮按真实月相逐顶点明暗(终结线), 太阳全亮+临边昏暗。 */
    fun buildBody(dir: FloatArray, radiusM: Float, distM: Float, base: FloatArray,
                  sunDirForPhase: FloatArray?, alpha: Float = 1f,
                  seg: Int = 28, rings: Int = 18): SkyMesh {
        val m = SkyMesh()
        val cx = dir[0] * distM; val cy = dir[1] * distM; val cz = dir[2] * distM
        for (r in 0..rings) {
            val phi = PI * r / rings
            for (s in 0..seg) {
                val th = 2 * PI * s / seg
                val n = floatArrayOf((sin(phi) * cos(th)).toFloat(), cos(phi).toFloat(),
                    (sin(phi) * sin(th)).toFloat())
                val c = if (sunDirForPhase == null) {
                    // 太阳: 临边昏暗(朝向观察者的面中心最亮)
                    val facing = -(n[0] * dir[0] + n[1] * dir[1] + n[2] * dir[2])
                    scaleC(base, 0.82f + 0.30f * max(facing, 0f))
                } else {
                    // 月亮: 受光面=法线·太阳方向, 地照兜底0.07, 终结线软边
                    val lit = (n[0] * sunDirForPhase[0] + n[1] * sunDirForPhase[1] +
                        n[2] * sunDirForPhase[2]).coerceIn(-1f, 1f)
                    val f = 0.07f + 0.93f * ((lit + 0.12f) / 0.24f).coerceIn(0f, 1f)
                    // 月海斑驳: 确定性噪声压暗, 非贴图
                    val mare = 0.86f + 0.14f * hash01((r * 131 + s * 17) * 7 + 3)
                    scaleC(base, f * mare)
                }
                m.v(cx + n[0] * radiusM, cy + n[1] * radiusM, cz + n[2] * radiusM, n, c, alpha)
            }
        }
        for (r in 0 until rings) for (s in 0 until seg) {
            val a = r * (seg + 1) + s; val b = a + seg + 1
            m.quad(a, a + 1, b + 1, b)
        }
        return m
    }

    /** 太阳光晕: 朝向玩家的半透明圆盘几何(径向法线), alpha 径向衰减。 */
    fun buildHalo(dir: FloatArray, radiusM: Float, distM: Float, color: FloatArray,
                  strength: Float, seg: Int = 36): SkyMesh {
        val m = SkyMesh()
        // 与 dir 正交的基
        val up = if (kotlin.math.abs(dir[1]) < 0.9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
        var u = floatArrayOf(up[1] * dir[2] - up[2] * dir[1], up[2] * dir[0] - up[0] * dir[2],
            up[0] * dir[1] - up[1] * dir[0])
        val ul = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2]); u = floatArrayOf(u[0] / ul, u[1] / ul, u[2] / ul)
        val w = floatArrayOf(dir[1] * u[2] - dir[2] * u[1], dir[2] * u[0] - dir[0] * u[2],
            dir[0] * u[1] - dir[1] * u[0])
        val cx = dir[0] * distM; val cy = dir[1] * distM; val cz = dir[2] * distM
        val ringsR = floatArrayOf(0f, 0.35f, 0.65f, 1f)
        val ringsA = floatArrayOf(0.55f, 0.30f, 0.12f, 0f)
        for (ri in ringsR.indices) {
            for (s in 0..seg) {
                val th = 2 * PI * s / seg
                val rr = ringsR[ri] * radiusM
                m.v(cx + (u[0] * cos(th) + w[0] * sin(th)).toFloat() * rr,
                    cy + (u[1] * cos(th) + w[1] * sin(th)).toFloat() * rr,
                    cz + (u[2] * cos(th) + w[2] * sin(th)).toFloat() * rr,
                    floatArrayOf(-dir[0], -dir[1], -dir[2]), color, ringsA[ri] * strength)
            }
        }
        for (r in 0 until ringsR.size - 1) for (s in 0 until seg) {
            val a = r * (seg + 1) + s; val b = a + seg + 1
            m.quad(a, b, b + 1, a + 1)
        }
        return m
    }

    /**
     * 星空批量: 种子确定性, 35% 聚集银河带(带法线参数化), 星等幂律分布,
     * 色温三档(蓝白/白/暖黄), 每星一个小八面体(真几何, 非点精灵)。
     * visibility 只缩放亮度不改几何: 白天星星沉入天光, 夜里浮现。
     */
    fun buildStars(count: Int, seed: Int, visibility: Float): SkyMesh {
        val m = SkyMesh()
        val bandN = floatArrayOf(0.42f, 0.55f, -0.72f)  // 银河带法线(参数)
        val bl = sqrt(bandN[0] * bandN[0] + bandN[1] * bandN[1] + bandN[2] * bandN[2])
        for (i in 0 until count) {
            var dir: FloatArray
            var guard = 0
            do {
                val u1 = hash01(seed + i * 3 + guard * 7919)
                val u2 = hash01(seed + i * 3 + 1 + guard * 7919)
                val u3 = hash01(seed + i * 3 + 2 + guard * 7919)
                val z = u1 * 2f - 1f
                val th = u2 * 2f * PI.toFloat()
                val rr = sqrt(max(0f, 1f - z * z))
                dir = floatArrayOf(rr * cos(th), z, rr * sin(th))
                if (hash01(seed + i * 7 + 5) < 0.35f) {
                    // 拉向银河带平面: 去掉法线分量的大部分
                    val d = (dir[0] * bandN[0] + dir[1] * bandN[1] + dir[2] * bandN[2]) / bl
                    val pull = 0.78f + u3 * 0.18f
                    dir = floatArrayOf(dir[0] - bandN[0] / bl * d * pull,
                        dir[1] - bandN[1] / bl * d * pull, dir[2] - bandN[2] / bl * d * pull)
                    val l = sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2])
                    dir = floatArrayOf(dir[0] / l, dir[1] / l, dir[2] / l)
                }
                guard++
            } while (dir[1] < 0.045f && guard < 8)   // 地平3°以下不布星
            if (dir[1] < 0.02f) continue
            val mag = Math.pow(hash01(seed + i * 11 + 3).toDouble(), 2.6).toFloat() // 多数暗, 少数亮
            val bright = (0.25f + 0.75f * mag) * visibility
            val size = 0.55f + 1.5f * mag            // 米@600m, 角径约0.1-0.2°
            val temp = hash01(seed + i * 13 + 9)
            val base = when {
                temp < 0.22f -> rgb(0xBFD4FF); temp < 0.78f -> rgb(0xFFFFFF); else -> rgb(0xFFE3B8)
            }
            val c = scaleC(base, bright)
            val cx = dir[0] * (DOME_RADIUS_M - 25f); val cy = dir[1] * (DOME_RADIUS_M - 25f)
            val cz = dir[2] * (DOME_RADIUS_M - 25f)
            // 八面体 6 顶点 8 面
            val pts = arrayOf(
                floatArrayOf(size, 0f, 0f), floatArrayOf(-size, 0f, 0f),
                floatArrayOf(0f, size, 0f), floatArrayOf(0f, -size, 0f),
                floatArrayOf(0f, 0f, size), floatArrayOf(0f, 0f, -size))
            val ids = pts.map { p -> m.v(cx + p[0], cy + p[1], cz + p[2], dir, c) }
            val faces = arrayOf(intArrayOf(2, 0, 4), intArrayOf(2, 4, 1), intArrayOf(2, 1, 5),
                intArrayOf(2, 5, 0), intArrayOf(3, 4, 0), intArrayOf(3, 1, 4),
                intArrayOf(3, 5, 1), intArrayOf(3, 0, 5))
            for (f in faces) m.tri(ids[f[0]], ids[f[1]], ids[f[2]])
        }
        return m
    }

    /**
     * 云团批量: 每簇 5-9 个压扁椭球(真体积, 有顶亮底暗), 簇心按种子散布
     * 半径430m/高度=天气云底±25m, 整体合并 1 draw; 漂移靠根节点平移+环绕。
     */
    fun buildClouds(visual: WeatherVisual, tier: Int, seed: Int, tint: FloatArray): SkyMesh {
        val m = SkyMesh()
        val clusters = max(1, (visual.cloudClusters * TIER_SCALES[tier].cloudScale).toInt())
        for (ci in 0 until clusters) {
            val ang = hash01(seed + ci * 17 + 1) * 2f * PI.toFloat()
            val rad = 60f + hash01(seed + ci * 17 + 2) * 370f
            val cx = cos(ang) * rad; val cz = sin(ang) * rad
            val cy = visual.cloudAltitudeM + (hash01(seed + ci * 17 + 3) - 0.5f) * 50f
            val puffs = 5 + (hash01(seed + ci * 17 + 4) * 5).toInt()
            val clusterR = 26f + hash01(seed + ci * 17 + 5) * 44f
            for (p in 0 until puffs) {
                val pa = hash01(seed + ci * 101 + p * 7 + 1) * 2f * PI.toFloat()
                val pr = hash01(seed + ci * 101 + p * 7 + 2) * clusterR * 0.75f
                val px = cx + cos(pa) * pr; val pz = cz + sin(pa) * pr * 0.7f
                val py = cy + (hash01(seed + ci * 101 + p * 7 + 3) - 0.5f) * 9f
                val rx = clusterR * (0.34f + hash01(seed + ci * 101 + p * 7 + 4) * 0.30f)
                val ry = rx * (0.30f + hash01(seed + ci * 101 + p * 7 + 5) * 0.14f)
                val rz = rx * (0.62f + hash01(seed + ci * 101 + p * 7 + 6) * 0.3f)
                ellipsoid(m, px, py, pz, rx, ry, rz, tint, visual.cloudDarkness, alpha = 0.86f)
            }
        }
        return m
    }

    private fun ellipsoid(m: SkyMesh, cx: Float, cy: Float, cz: Float,
                          rx: Float, ry: Float, rz: Float, tint: FloatArray,
                          darkness: Float, alpha: Float, seg: Int = 10, rings: Int = 6) {
        val base = m.pos.size / 3
        for (r in 0..rings) {
            val phi = PI * r / rings
            for (s in 0..seg) {
                val th = 2 * PI * s / seg
                val n = floatArrayOf((sin(phi) * cos(th)).toFloat(), cos(phi).toFloat(),
                    (sin(phi) * sin(th)).toFloat())
                // 顶亮底暗: 按局部高度压暗云底
                val shadeF = 1f - darkness * (0.5f - 0.5f * n[1])
                m.v(cx + n[0] * rx, cy + n[1] * ry, cz + n[2] * rz, n,
                    scaleC(tint, shadeF), alpha)
            }
        }
        for (r in 0 until rings) for (s in 0 until seg) {
            val a = base + r * (seg + 1) + s; val b = a + seg + 1
            m.quad(a, a + 1, b + 1, b)
        }
    }

    /**
     * 降水批量: 玩家周围 64×36×64m 体积, 建 2 层 tile 保证下落平移密度恒定。
     * 雨丝=细长盒(长0.55m, 按风倾斜), 雪花=小八面体(半径0.02-0.045m)。
     * 控制器每帧: 根节点 y = -(t*speed mod 36), x/z 跟随玩家取整格防游动。
     */
    const val PRECIP_BOX_M = 64f
    const val PRECIP_TILE_M = 36f
    fun buildPrecip(visual: WeatherVisual, tier: Int, seed: Int): SkyMesh {
        val m = SkyMesh()
        if (visual.precip == Precip.NONE) return m
        val count = (visual.precipCount * TIER_SCALES[tier].precipScale).toInt()
        val slant = visual.windMs / max(visual.precipSpeedMs, 0.1f)  // 雨丝倾斜比
        for (tile in 0..1) for (i in 0 until count) {
            val x = (hash01(seed + i * 5 + 1) - 0.5f) * PRECIP_BOX_M
            val y = hash01(seed + i * 5 + 2) * PRECIP_TILE_M + tile * PRECIP_TILE_M
            val z = (hash01(seed + i * 5 + 3) - 0.5f) * PRECIP_BOX_M
            if (visual.precip == Precip.RAIN) {
                val len = 0.42f + hash01(seed + i * 5 + 4) * 0.3f
                val wdt = 0.006f
                val c = rgb(0xB9CBD8)
                val dx = slant * len
                // 两片交叉细长四边形(任意视角可见, 仍是真几何非贴图)
                val a = m.v(x - dx / 2, y + len / 2, z, floatArrayOf(0f, 0f, 1f), c, 0.42f)
                val b = m.v(x + dx / 2, y - len / 2, z, floatArrayOf(0f, 0f, 1f), c, 0.42f)
                val cc = m.v(x + dx / 2 + wdt, y - len / 2, z, floatArrayOf(0f, 0f, 1f), c, 0.42f)
                val d = m.v(x - dx / 2 + wdt, y + len / 2, z, floatArrayOf(0f, 0f, 1f), c, 0.42f)
                m.quad(a, b, cc, d)
                val a2 = m.v(x - dx / 2, y + len / 2, z - wdt, floatArrayOf(1f, 0f, 0f), c, 0.30f)
                val b2 = m.v(x + dx / 2, y - len / 2, z - wdt, floatArrayOf(1f, 0f, 0f), c, 0.30f)
                val c2 = m.v(x + dx / 2, y - len / 2, z + wdt, floatArrayOf(1f, 0f, 0f), c, 0.30f)
                val d2 = m.v(x - dx / 2, y + len / 2, z + wdt, floatArrayOf(1f, 0f, 0f), c, 0.30f)
                m.quad(a2, b2, c2, d2)
            } else {
                val r = 0.02f + hash01(seed + i * 5 + 4) * 0.025f
                val c = rgb(0xF4F7FA)
                val pts = arrayOf(floatArrayOf(r, 0f, 0f), floatArrayOf(-r, 0f, 0f),
                    floatArrayOf(0f, r, 0f), floatArrayOf(0f, -r, 0f),
                    floatArrayOf(0f, 0f, r), floatArrayOf(0f, 0f, -r))
                val ids = pts.map { p -> m.v(x + p[0], y + p[1], z + p[2],
                    floatArrayOf(0f, 1f, 0f), c, 0.92f) }
                val faces = arrayOf(intArrayOf(2, 0, 4), intArrayOf(2, 4, 1), intArrayOf(2, 1, 5),
                    intArrayOf(2, 5, 0), intArrayOf(3, 4, 0), intArrayOf(3, 1, 4),
                    intArrayOf(3, 5, 1), intArrayOf(3, 0, 5))
                for (f in faces) m.tri(ids[f[0]], ids[f[1]], ids[f[2]])
            }
        }
        return m
    }

    /** 合并网格(同材质): 不透明天空件合并为 1 draw, 省预算。 */
    fun mergeMeshes(parts: List<SkyMesh>): SkyMesh {
        val m = SkyMesh()
        for (p in parts) {
            val base = m.pos.size / 3
            m.pos.addAll(p.pos); m.nor.addAll(p.nor); m.col.addAll(p.col)
            for (ix in p.idx) m.idx.add(ix + base)
        }
        return m
    }

    /**
     * 一整套天空资产, 按重建频率分三组(避免每2.5秒重建2.5MB雨丝网格):
     *  - opaque: 天穹+日+月+星合并 1 draw, 随 skyStateKey(0.2游戏小时)重建
     *  - halo:   太阳光晕 1 draw, 同 opaque 键(LOW档无)
     *  - clouds: 云团 1 draw, 随 weather+整点色调键重建
     *  - precip: 雨/雪 1 draw, 只随 weather 重建
     * 合计最多 4 draw(旧估算逐件 7 draw, LOW档会超50预算, 合并后全档达标)。
     */
    data class SkyAssets(
        val opaque: ByteArray, val halo: ByteArray?,
        val clouds: ByteArray, val precip: ByteArray?,
        val triangles: Int, val draws: Int
    )

    fun cloudsKey(fracHour: Double, weather: Weather.Kind): String =
        "${weather.name}|${fracHour.toInt()}"
    fun precipKey(weather: Weather.Kind): String = weather.name

    fun buildSky(fracHour: Double, dayOfYear: Int, absoluteDay: Long,
                 weather: Weather.Kind, tier: Int, seed: Int = 20261218): SkyAssets {
        val cel = celestial(fracHour, dayOfYear, absoluteDay)
        val frame = skyFrame(fracHour, dayOfYear, absoluteDay, weather)
        val visual = WEATHER_TABLE.getValue(weather)
        val opaqueParts = ArrayList<SkyMesh>()
        opaqueParts.add(buildDome(frame))
        val sunUp = cel.sunElevDeg > -2.0 && frame.sunDiscVisibility > 0.02f
        if (sunUp) opaqueParts.add(buildBody(cel.sunDir, SUN_RADIUS_M, DOME_RADIUS_M - 30f,
            scaleC(frame.sunColor, 0.35f + 0.65f * frame.sunDiscVisibility), null))
        if (cel.moonElevDeg > -1.0) opaqueParts.add(buildBody(cel.moonDir, MOON_RADIUS_M,
            DOME_RADIUS_M - 35f, rgb(0xE8ECF2), cel.sunDir))
        opaqueParts.add(buildStars(TIER_SCALES[tier].starCount, seed, frame.starVisibility))
        val opaqueMesh = mergeMeshes(opaqueParts)
        val haloMesh = if (sunUp && TIER_SCALES[tier].halo)
            buildHalo(cel.sunDir, SUN_RADIUS_M * 4.6f, DOME_RADIUS_M - 45f,
                frame.sunColor, frame.sunDiscVisibility) else null
        val cloudMesh = buildClouds(visual, tier, seed, frame.cloudTint)
        val precipMesh = if (visual.precip != Precip.NONE)
            buildPrecip(visual, tier, seed) else null
        val tris = opaqueMesh.triangles + (haloMesh?.triangles ?: 0) +
            cloudMesh.triangles + (precipMesh?.triangles ?: 0)
        val draws = 2 + (if (haloMesh != null) 1 else 0) + (if (precipMesh != null) 1 else 0)
        return SkyAssets(toGlbSky(opaqueMesh, false),
            haloMesh?.let { toGlbSky(it, true) },
            toGlbSky(cloudMesh, true),
            precipMesh?.let { toGlbSky(it, true) }, tris, draws)
    }

    /**
     * SkyMesh -> GLB: 单 mesh 单 primitive 顶点色, KHR_materials_unlit
     * (天穹/日月/星不被方向光二次染色; Filament gltfio 支持该扩展,
     * 进包前须模拟器验证, 不支持时回退 emissiveFactor=[1,1,1]+baseColor黑)。
     */
    fun toGlbSky(m: SkyMesh, blend: Boolean): ByteArray {
        val vCount = m.pos.size / 3
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until vCount) {
            minX = min(minX, m.pos[i * 3]); maxX = max(maxX, m.pos[i * 3])
            minY = min(minY, m.pos[i * 3 + 1]); maxY = max(maxY, m.pos[i * 3 + 1])
            minZ = min(minZ, m.pos[i * 3 + 2]); maxZ = max(maxZ, m.pos[i * 3 + 2])
        }
        if (vCount == 0) { minX = 0f; minY = 0f; minZ = 0f; maxX = 0f; maxY = 0f; maxZ = 0f }
        val bin = ByteArrayOutputStream()
        fun putFloats(list: List<Float>) {
            val bb = ByteBuffer.allocate(list.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            list.forEach { bb.putFloat(it) }; bin.write(bb.array())
        }
        val posOff = 0; putFloats(m.pos)
        val norOff = bin.size(); putFloats(m.nor)
        val colOff = bin.size(); putFloats(m.col)
        val idxOff = bin.size()
        val ib = ByteBuffer.allocate(m.idx.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        m.idx.forEach { ib.putInt(it) }; bin.write(ib.array())
        val binBytes = bin.toByteArray()
        val alphaMode = if (blend) ""","alphaMode":"BLEND"""" else ""
        val json = """{"asset":{"version":"2.0","generator":"wanshi-sky-weather"},""" +
            """"extensionsUsed":["KHR_materials_unlit"],""" +
            """"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0,"name":"sky"}],""" +
            """"meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":1,"COLOR_0":2},"indices":3,"material":0}]}],""" +
            """"materials":[{"pbrMetallicRoughness":{"baseColorFactor":[1,1,1,1],"metallicFactor":0,"roughnessFactor":1},""" +
            """"emissiveFactor":[0,0,0],"doubleSided":true$alphaMode,"extensions":{"KHR_materials_unlit":{}}}],""" +
            """"accessors":[""" +
            """{"bufferView":0,"componentType":5126,"count":$vCount,"type":"VEC3","min":[$minX,$minY,$minZ],"max":[$maxX,$maxY,$maxZ]},""" +
            """{"bufferView":1,"componentType":5126,"count":$vCount,"type":"VEC3"},""" +
            """{"bufferView":2,"componentType":5126,"count":$vCount,"type":"VEC4"},""" +
            """{"bufferView":3,"componentType":5125,"count":${m.idx.size},"type":"SCALAR"}],""" +
            """"bufferViews":[""" +
            """{"buffer":0,"byteOffset":$posOff,"byteLength":${m.pos.size * 4}},""" +
            """{"buffer":0,"byteOffset":$norOff,"byteLength":${m.nor.size * 4}},""" +
            """{"buffer":0,"byteOffset":$colOff,"byteLength":${m.col.size * 4}},""" +
            """{"buffer":0,"byteOffset":$idxOff,"byteLength":${m.idx.size * 4}}],""" +
            """"buffers":[{"byteLength":${binBytes.size}}]}"""
        val jsonBytes = json.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - jsonBytes.size % 4) % 4
        val binPad = (4 - binBytes.size % 4) % 4
        val total = 12 + 8 + jsonBytes.size + jsonPad + 8 + binBytes.size + binPad
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(total)
        out.putInt(jsonBytes.size + jsonPad); out.putInt(0x4E4F534A)
        out.put(jsonBytes); repeat(jsonPad) { out.put(0x20) }
        out.putInt(binBytes.size + binPad); out.putInt(0x004E4942)
        out.put(binBytes); repeat(binPad) { out.put(0) }
        return out.array()
    }
}
