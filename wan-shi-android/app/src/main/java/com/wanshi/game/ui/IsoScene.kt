package com.wanshi.game.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint as ComposePaint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import com.wanshi.game.Crowd
import com.wanshi.game.Ecology
import com.wanshi.game.EcoBehavior
import com.wanshi.game.SpiritRootNpc
import com.wanshi.game.Relationships
import com.wanshi.game.GameState
import com.wanshi.game.SceneDynamics
import com.wanshi.game.SettlementGen
import com.wanshi.game.Seasons
import com.wanshi.game.Weather
import com.wanshi.game.WorldGen
import com.wanshi.game.render3d.FrameDiag
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 真等距 3D 低多边形渲染（用户要求：要 3D 的，建筑小人立体）。
 * 世界坐标 x 东 / y 南 / z 上，等距投影 + 面法线光照 + 画家排序，
 * 与验收样例 render_iso.py 同一套公式。建筑歇山顶/柱梁/窗格/灯笼、
 * 小人袍身棱台/宽袖/掌形手/多面头/帽饰、地形延展画面外/远山雾化/河桥贯通/
 * 屋顶瓦纹翘檐脊兽/地面投影/前景田地全程序化（v2 自检修复版），
 * 参数来自 WorldGen/Crowd/SceneDynamics，昼夜天气连续变化。
 */
private data class V3(val x: Float, val y: Float, val z: Float)

/** 全帧绘制实测（Canvas 绘制原语数，非估算）：flush 时按层落盘，QA 测试读回。 */
object IsoDrawStats {
    @Volatile var lastFramePrimitives: Int = 0
    /** 批处理后真实 Canvas draw 调用数（同色同类连续图元合并为一条 Path）。 */
    @Volatile var lastFrameBatches: Int = 0
    @Volatile var lastFrameCulled: Int = 0
    @Volatile var lastByLayer: Map<Int, Int> = emptyMap()
    /** fix-0827: 批数按图元类拆分 (Fill/Stroke/Oval/Rect/Sprite), 真机对账构成。 */
    @Volatile var lastBatchesByType: Map<String, Int> = emptyMap()
    @Volatile var frames: Long = 0
    /** v0.4.0 帧时间 overlay：场景生成+绘制耗时 EMA（ms），真机截图可读数。 */
    @Volatile var frameMsEma: Float = 0f
    @Volatile var frameMsMax: Float = 0f
    /** v0.4.2 调试帧信息默认隐藏，菜单开关（用户批评裸叠底边）。 */
    @Volatile var showOverlay: Boolean = false
    @Volatile var staticCacheHits: Long = 0
    @Volatile var spriteCacheHits: Long = 0
}

/** 批处理图元描述：flush 时同层同深序内同色同类连续合并，一次 drawPath。 */
private sealed class Prim {
    // v0.4.1 SoA 化：顶点存 FloatArray，不再 List<Offset> 每帧数万分配
    class Fill(val pts: FloatArray, val color: Color) : Prim()
    class StrokeLine(val ax: Float, val ay: Float, val bx: Float, val by: Float,
                     val color: Color, val width: Float) : Prim()
    class Oval(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val color: Color) : Prim()
    class RectFill(val x: Float, val y: Float, val w: Float, val h: Float, val color: Color) : Prim()
    /** 建筑精灵缓存贴图（整栋一次 drawImage，按深度与人物交错）。 */
    class Sprite(val bitmap: ImageBitmap, val x: Float, val y: Float) : Prim()
}

private class Item(val layer: Int, val depth: Float, val prim: Prim,
                   /** fix-0827: 动态图元(人物/动物/路径)不进静态带位图。 */
                   val dynamic: Boolean = false)

/** v0.4.1 静态层/建筑精灵缓存（不砍内容：同一批图元预渲染贴图回放）。 */
private val npcRouteCache = HashMap<Triple<Int, Int, Boolean>, com.wanshi.game.PathSpeed.Route?>() // 施工线12: 键含winter

private object IsoCache {
    var staticKey: String? = null
    var staticBitmap: ImageBitmap? = null
    var staticPrims: Int = 0
    var staticHits: Long = 0
    val buildingSprites = LinkedHashMap<String, Pair<ImageBitmap, Offset>>(64, 0.75f, true)
    var spriteHits: Long = 0
    // fix-0827: 静态精灵(树/建筑/灯/摊)深度带位图: 每棵树每栋楼各 1 批是
    // 417 批的大头之一; 按深度 3 带预合成位图后静态精灵恒 ≤3 批,
    // 人物图元按同深度带穿插绘制, 遮挡关系只在带边界 ±4u 内近似。
    var bandKey: String? = null
    var bandBitmaps: List<ImageBitmap?> = listOf(null, null, null)
}

private class Iso(val w: Float, val h: Float, val ambient: Float,
                  val camX: Float = 8f, val camY: Float = 8f,
                  val staticKey: String? = null,
                  val staticOffX: Float = 0f, val staticOffY: Float = 0f,
                  val zoom: Float = 1f,
                  val azimuthDeg: Float = 0f, // v0.4.3 旋转方位角(度,0=正南等距)
                  val pitch: Float = 0.5f) { // v0.4.3 俯角系数(0.5=经典等距)
    private val cosA = cos(azimuthDeg * PI.toFloat() / 180f)
    private val sinA = sin(azimuthDeg * PI.toFloat() / 180f)
    var zLift: Float = 0f // 飞行高度（iso 单位），p() 统一抬升
    // v0.4.4 人物可见化: 绕脚下点横向放大约1.55倍/纵高1.30倍(不超门高太多),仅 person 精灵内启用
    var figCx: Float = 0f; var figCy: Float = 0f; var figK: Float = 1f; var figKz: Float = 1f
    var winterTrees: Boolean = false // v0.4.2 冬日落叶枯枝/松雪
    var shadowDx: Float = 0.26f; var shadowDy: Float = 0.22f // 太阳方位投影偏移（清晨长影）
    var shadowAlpha: Float = 0.30f
    /** 静态层缓存命中：layer<=3 图元生成直接跳过，flush 贴缓存图。 */
    val staticCached: Boolean = staticKey != null && IsoCache.staticKey == staticKey &&
        IsoCache.staticBitmap != null
    // 精灵捕获中: sprite()整段捕获含layer2影/院地/菜畦/院树接触影, 静态命中帧
    // 首创(LRU淘汰/新入300半径)若仍按staticCached早退, 这份layer2既不在静态
    // 位图(捕获时被摘出items)也不在精灵位图, 整段缺失至下一影桶(雨夜最长
    // 约8游戏时)。捕获期放行layer<=3, 捕获后摘出items不双绘; 嵌套精灵
    // (院树)保存/恢复外层旗。
    var capturingSprite: Boolean = false
    // 空间版同步：近景相机（原 w/18 远景俯瞰全村，房子挤成一团），跟随玩家。
    val s: Float = (if (h > w) w / 10.5f else minOf(w / 11.0f, h / 5.9f)) * zoom // camera-third: 视野收窄, 人不再显小 // v0.4.4 紧急整改:照活世界近相机跟随,横屏s放大约1.35倍
    val ox: Float = w * 0.5f
    // camera-third-0956: 玩家锚点下方中间(脚底约68%高); pitch<0.38(抬头)时地平线下移露天空,
    // pitch=0(仰望到头) oy=0.95h, 天空占画面高>=25%且太阳/天空渐变不再被地面盖满。
    val oy: Float = h * (0.68f + (0.38f - pitch).coerceIn(0f, 0.38f) / 0.38f * 0.27f)
    // 分层：1地形/远山 2地面细节(投影/河道/田垄) 3雾带 4物件
    private val items = ArrayList<Item>(4096)
    /** fix-0827: 本帧批数按图元类累计 (flush 清零, drawItems/带位图记账)。 */
    val batchesByType = HashMap<String, Int>()
    /** fix-0827: 生成动态图元期间置 true (person/animal/路径段), Item 记账。 */
    var dynamicMark: Boolean = false
    fun countBatch(type: String) { batchesByType[type] = (batchesByType[type] ?: 0) + 1 }
    var culled: Int = 0
    private fun offscreen(pts: FloatArray): Boolean {
        val m = 90f
        var i = 0
        while (i < pts.size) {
            if (pts[i] >= -m && pts[i] <= w + m && pts[i + 1] >= -m && pts[i + 1] <= h + m) return false
            i += 2
        }
        return true
    }

    /** 包围体预剔除：投影/光照前先判世界距离，屏外图元零生成成本。 */
    private fun farFromCam(pts: List<V3>): Boolean {
        for (v in pts) {
            val dx = v.x - camX; val dy = v.y - camY
            if (dx * dx + dy * dy < 1296f) return false // 36u 内保留
        }
        return true
    }

    /** 世界→屏幕: 先绕相机中心旋转方位角, 再等距投影(俯角系数 pitch)。 */
    fun p(v: V3): Offset {
        val vx = if (figK == 1f) v.x else figCx + (v.x - figCx) * figK
        val vy = if (figK == 1f) v.y else figCy + (v.y - figCy) * figK
        val vz = v.z * figKz
        val dx = vx - camX; val dy = vy - camY
        val rx = dx * cosA - dy * sinA; val ry = dx * sinA + dy * cosA
        return Offset(ox + (rx - ry) * 0.8660254f * s,
            oy + (rx + ry) * pitch * s - (vz + zLift) * s * (0.6f + 0.8f * pitch))
    }
    /** 画家深度随方位角旋转: 保留图元相对质心的深度偏移(屋面/窗格层序不变)。 */
    fun depthEff(cx: Float, cy: Float, depth: Float): Float {
        val dx = cx - camX; val dy = cy - camY
        return (dx * cosA - dy * sinA) + (dx * sinA + dy * cosA) + (depth - (cx + cy))
    }

    private fun lit(c: Color, nx: Float, ny: Float, nz: Float): Color {
        // 光比参数化：直射光方向（东南高）+ 环境光，面档拉开明暗比约1.9:1
        val d = nx * 0.38f + ny * 0.52f + nz * 0.76f
        val face = when {
            nz > 0.7f -> 1.08f          // 顶面最亮
            nz < -0.5f -> 0.58f
            ny > 0.7f -> 1.00f          // 南面粉墙暖亮
            nx > 0.7f -> 0.86f          // 东面
            ny < -0.7f -> 0.72f         // 北面不再压成黑
            nx < -0.7f -> 0.78f         // 西面
            else -> 0.74f + 0.38f * maxOf(0f, d) // v0.4.4 坡面黛瓦灰蓝可见
        }
        val f = (face * ambient).coerceIn(0.05f, 1.18f)
        return Color(
            (c.red * f).coerceIn(0f, 1f), (c.green * f).coerceIn(0f, 1f),
            (c.blue * f).coerceIn(0f, 1f), c.alpha)
    }

    // 颜色量化到 1/8 步长：同材质面合并批处理，draw 调用继续下降。
    private fun q(c: Color): Color {
        fun qv(v: Float) = (kotlin.math.round(v * 8f) / 8f).coerceIn(0f, 1f) // v0.3.6 保持1/8合并(1/16实测batches977->1540),淡紫改源色中性化
        // fix-0827: alpha 粗量化到 {0.125,0.25,0.5,0.75,1} 五档, 夜晚辉光
        // (灯晕/窗光多种 alpha) 同色可合并; 不透明恒 1 不受影响。
        val qa = when {
            c.alpha >= 0.99f -> 1f; c.alpha <= 0.03f -> c.alpha
            c.alpha < 0.19f -> 0.125f; c.alpha < 0.38f -> 0.25f
            c.alpha < 0.63f -> 0.5f; else -> 0.75f
        }
        return Color(qv(c.red), qv(c.green), qv(c.blue), qa)
    }

    fun poly(pts: List<V3>, color: Color, depth: Float? = null, raw: Boolean = false, layer: Int = 4) {
        if (layer <= 3 && staticCached && !capturingSprite) return
        if (farFromCam(pts)) { culled++; return }
        val screen = FloatArray(pts.size * 2)
        for (i in pts.indices) { val o = p(pts[i]); screen[i * 2] = o.x; screen[i * 2 + 1] = o.y }
        if (offscreen(screen)) { culled++; return }
        val fill = if (raw) color.copy(
            red = (color.red * ambient).coerceIn(0f, 1f),
            green = (color.green * ambient).coerceIn(0f, 1f),
            blue = (color.blue * ambient).coerceIn(0f, 1f)) else {
            val a = V3(pts[1].x - pts[0].x, pts[1].y - pts[0].y, pts[1].z - pts[0].z)
            val b = V3(pts[2].x - pts[0].x, pts[2].y - pts[0].y, pts[2].z - pts[0].z)
            var nx = a.y * b.z - a.z * b.y; var ny = a.z * b.x - a.x * b.z; var nz = a.x * b.y - a.y * b.x
            val ln = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            nx /= ln; ny /= ln; nz /= ln
            lit(color, nx, ny, nz)
        }
        val cxm = pts.map { it.x }.average().toFloat(); val cym = pts.map { it.y }.average().toFloat()
        val dep = depthEff(cxm, cym, depth ?: pts.map { it.x + it.y + 2f * it.z }.average().toFloat())
        items += Item(layer, dep, Prim.Fill(screen, q(fill)), dynamicMark)
    }

    fun line(a: V3, b: V3, color: Color, width: Float = 2f, depth: Float? = null, layer: Int = 4) {
        if (layer <= 3 && staticCached && !capturingSprite) return
        val oa = p(a); val ob = p(b)
        val dep = depth ?: (a.x + a.y + 0.01f)
        val col = color.copy(
            red = (color.red * ambient).coerceIn(0f, 1f),
            green = (color.green * ambient).coerceIn(0f, 1f),
            blue = (color.blue * ambient).coerceIn(0f, 1f))
        if (offscreen(floatArrayOf(oa.x, oa.y, ob.x, ob.y))) { culled++; return }
        items += Item(layer, depthEff((a.x + b.x) / 2, (a.y + b.y) / 2, dep), Prim.StrokeLine(oa.x, oa.y, ob.x, ob.y, q(col), width * figK * s / 46f), dynamicMark)
    }

    fun dot(c: V3, rx: Float, ry: Float, color: Color, depth: Float? = null, layer: Int = 4) {
        if (layer <= 3 && staticCached && !capturingSprite) return
        val o = p(c); val rrx = rx * figK * s / 46f; val rry = ry * figK * s / 46f
        val dep = depth ?: (c.x + c.y)
        if (o.x < -rrx - 40f || o.x > w + rrx + 40f || o.y < -rry - 40f || o.y > h + rry + 40f) { culled++; return }
        items += Item(layer, depthEff(c.x, c.y, dep), Prim.Oval(o.x, o.y, rrx, rry, q(color)), dynamicMark)
    }

    /** 地面投影（地面层：地形之上、物件之下，东南偏移）。 */
    fun shadow(x: Float, y: Float, dx: Float, dy: Float) {
        // v0.3.6 阴影照空间版: 中性蓝灰、alpha 0.35->0.20、偏移收小,
        // 旧深绿大偏移投影在雪地上成深色 slab 并量化出淡紫块。
        poly(listOf(
            V3(x + shadowDx, y + shadowDy, 0.012f), V3(x + dx + shadowDx, y + shadowDy, 0.012f),
            V3(x + dx + shadowDx, y + dy + shadowDy, 0.012f), V3(x + shadowDx, y + dy + shadowDy, 0.012f)),
            Color(0.13f, 0.17f, 0.22f, shadowAlpha), depth = x + y, raw = true, layer = 2) // v0.4.2 阴影明确化去漂浮
    }

    fun shadowEllipse(x: Float, y: Float, rx: Float, ry: Float, dynamic: Boolean = false) {
        // dynamic(人/兽移动体): layer2会被staticCached早退吞、重烘帧又烤进
        // 静态位图成鬼影(本体走开影留原地至下次重烘); 走layer4动态层逐帧
        // 跟随, depth=x+y不变仍压在本体精灵(depth+0.05)之下。静态调用点
        // (树/井/草垛/石缸/鸡)默认layer2随静态键1583重烘口径不变。
        // 接触影与shadow()同口径: 旧版alpha恒0.30/偏移恒(+0.10,+0.08)东南,
        // 雨午建筑影alpha0.061而人/树/兽椭圆影仍0.30(4.9倍)、18时建筑影
        // Dx-0.48向西而椭圆影仍向东两套真值; 改alpha=shadowAlpha*0.30/0.32
        // (晴正午0.30逐值不变)、偏移=影向量*0.21(6时+0.101/+0.081≈旧值,
        // 正午收脚下/昏向西/雨收接触影), 9调用点自动随。
        dot(V3(x + shadowDx * 0.21f, y + shadowDy * 0.21f, 0.012f), rx * 0.86f, ry * 0.86f,
            Color(0.13f, 0.17f, 0.22f, shadowAlpha * 0.9375f), depth = x + y,
            layer = if (dynamic) 4 else 2)
    }

    fun fogBand(y0: Float, height: Float, color: Color) {
        if (staticCached) return
        items += Item(3, y0, Prim.RectFill(0f, y0, w, height, color))
    }

    fun box(x: Float, y: Float, z: Float, dx: Float, dy: Float, dz: Float, color: Color,
            depth: Float? = null) {
        val d = depth ?: (x + y + dx + dy)
        poly(listOf(V3(x, y + dy, z), V3(x + dx, y + dy, z), V3(x + dx, y + dy, z + dz), V3(x, y + dy, z + dz)), color, depth = d)
        poly(listOf(V3(x + dx, y, z), V3(x + dx, y + dy, z), V3(x + dx, y + dy, z + dz), V3(x + dx, y, z + dz)), color, depth = d)
        poly(listOf(V3(x, y, z + dz), V3(x + dx, y, z + dz), V3(x + dx, y + dy, z + dz), V3(x, y + dy, z + dz)),
            color, depth = if (depth != null) d - 0.01f else x + y - 0.6f)
    }

    fun roof(x: Float, y: Float, z: Float, dx: Float, dy: Float, rh: Float, color: Color, over: Float = 0.26f) {
        val x0 = x - over; val y0 = y - over; val x1 = x + dx + over; val y1 = y + dy + over
        val cx0 = x + dx * 0.24f; val cx1 = x + dx * 0.76f; val cy = y + dy / 2; val zt = z + rh
        val dep = x + y + dx + dy
        // 檐下阴影带
        poly(listOf(V3(x0 + 0.06f, y1, z - 0.09f), V3(x1 - 0.06f, y1, z - 0.09f),
            V3(x1 - 0.06f, y1, z + 0.015f), V3(x0 + 0.06f, y1, z + 0.015f)),
            shade(color, 0.42f), depth = dep - 0.02f, raw = true)
        poly(listOf(V3(x1, y0 + 0.06f, z - 0.09f), V3(x1, y1 - 0.06f, z - 0.09f),
            V3(x1, y1 - 0.06f, z + 0.015f), V3(x1, y0 + 0.06f, z + 0.015f)),
            shade(color, 0.38f), depth = dep - 0.02f, raw = true)
        poly(listOf(V3(x0, y1, z), V3(x1, y1, z), V3(cx1, cy, zt), V3(cx0, cy, zt)), color, depth = dep)
        poly(listOf(V3(x1, y0, z), V3(x0, y0, z), V3(cx0, cy, zt), V3(cx1, cy, zt)), shade(color, 0.9f), depth = dep - 0.05f)
        poly(listOf(V3(x1, y1, z), V3(x1, y0, z), V3(cx1, cy, zt)), shade(color, 0.94f), depth = dep)
        poly(listOf(V3(x0, y0, z), V3(x0, y1, z), V3(cx0, cy, zt)), shade(color, 0.86f), depth = dep - 0.05f)
        // 瓦垄 + 横向瓦行（南坡）
        val nRidge = maxOf(8, (dx * 7).toInt())
        for (i in 0..nRidge) {
            val t = i.toFloat() / nRidge
            line(V3(x0 + (x1 - x0) * t, y1 - 0.01f, z + 0.012f),
                V3(cx0 + (cx1 - cx0) * t, cy + 0.02f, zt - 0.03f),
                shade(color, if (i % 2 == 0) 1.10f else 0.74f), 1.5f, depth = dep + 0.01f)
            dot(V3(x0 + (x1 - x0) * t, y1 + 0.005f, z + 0.005f), 1.9f, 1.9f,
                shade(color, 1.14f), depth = dep + 0.02f)
        }
        for (k in 1..4) {
            val t = k / 5f
            line(V3(x0 + (cx0 - x0) * t, y1 + (cy - y1) * t, z + rh * t + 0.012f),
                V3(x1 + (cx1 - x1) * t, y1 + (cy - y1) * t, z + rh * t + 0.012f),
                shade(color, 0.80f), 1.4f, depth = dep + 0.011f)
        }
        for (i in 1..6) {
            val t = i / 7f; val by = y0 + (y1 - y0) * t
            line(V3(x1 - 0.01f, by, z + 0.012f), V3(cx1 - 0.02f, cy + (by - cy) * 0.12f, zt - 0.04f),
                shade(color, 0.78f), 1.4f, depth = dep + 0.01f)
        }
        // 屋脊梁 + 鸱吻 + 翘檐
        box(cx0 - 0.10f, cy - 0.075f, zt - 0.02f, (cx1 - cx0) + 0.20f, 0.15f, 0.11f,
            shade(color, 0.82f), depth = dep + 0.03f)
        for ((ex, sgn) in listOf(cx0 - 0.10f to -1f, cx1 + 0.10f to 1f)) {
            poly(listOf(V3(ex, cy - 0.07f, zt + 0.06f), V3(ex, cy + 0.07f, zt + 0.06f),
                V3(ex + sgn * 0.16f, cy, zt + 0.34f), V3(ex + sgn * 0.05f, cy, zt + 0.10f)),
                shade(color, 0.78f), depth = dep + 0.04f)
        }
        for ((ex, ey, sx, sy) in listOf(
            floatArrayOf(x0, y1, 1f, -1f), floatArrayOf(x1, y1, -1f, -1f),
            floatArrayOf(x1, y0, -1f, 1f), floatArrayOf(x0, y0, 1f, 1f))) {
            poly(listOf(V3(ex, ey, z), V3(ex + sx * 0.30f, ey + sy * 0.10f, z + 0.03f),
                V3(ex + sx * 0.05f, ey + sy * 0.05f, z + 0.30f)),
                shade(color, 1.06f), depth = dep + 0.015f)
        }
    }

    /** 线宽 3 档桶 (fix-0827): 连续线宽让同色描边碎成多批, 档位中心即实际线宽。 */
    private fun widthBucket(w: Float): Int = if (w < 2.2f) 0 else if (w < 3.6f) 1 else 2
    private fun bucketWidth(b: Int): Float = when (b) { 0 -> 1.7f; 1 -> 2.9f; else -> 4.4f }

    /** 批量绘制一组图元到 ComposeCanvas（同色同类合并 Path，Path/Paint 复用）。 */
    private fun drawItems(canvas: ComposeCanvas, list: List<Item>): Int {
        // fix-0827: 深度桶 0.5u->3.0u。旧桶把同色图元按每 0.5 深度切碎,
        // 可见深度跨度约 40u 即约 80 桶 × 每桶颜色数 = 批数爆炸主因
        // (真机 417 批)。3.0u 桶内画家序近似: 同色合并跨越 ≤3u 深度,
        // 遮挡误差限于相邻物件边缘, 换批数约降至 1/6。排序键与合并
        // 条件必须同口径, 否则合并跨桶画家序更乱。
        val sorted = list.sortedWith(compareBy({ it.layer },
            { kotlin.math.floor(it.depth / 3.0f).toInt() },
            { when (it.prim) { is Prim.Fill -> 0; is Prim.Oval -> 1; is Prim.StrokeLine -> 2; is Prim.RectFill -> 3; is Prim.Sprite -> 4 } },
            { when (val pr = it.prim) { is Prim.Fill -> pr.color.hashCode(); is Prim.Oval -> pr.color.hashCode(); is Prim.StrokeLine -> pr.color.hashCode() * 31 + widthBucket(pr.width); is Prim.RectFill -> pr.color.hashCode(); is Prim.Sprite -> 0 } },
            { it.depth }))
        var batches = 0
        var i = 0
        val path = Path()
        val paint = ComposePaint().apply { isAntiAlias = true }
        while (i < sorted.size) {
            val i0 = i
            path.reset()
            when (val prim = sorted[i].prim) {
                is Prim.Fill -> {
                    var j = i
                    while (j < sorted.size && j - i < 1024) { // fix-0827: 合并上限 256->1024, 树冠/地面同色长串不再切批
                        val q = sorted[j].prim as? Prim.Fill ?: break
                        if (q.color != prim.color || sorted[j].layer != sorted[i].layer) break
                        var k = 0
                        while (k < q.pts.size) {
                            if (k == 0) path.moveTo(q.pts[k], q.pts[k + 1])
                            else path.lineTo(q.pts[k], q.pts[k + 1])
                            k += 2
                        }
                        path.close(); j++
                    }
                    paint.color = prim.color; paint.style = PaintingStyle.Fill
                    canvas.drawPath(path, paint); i = j
                }
                is Prim.StrokeLine -> {
                    val wBucket = widthBucket(prim.width)
                    var j = i
                    while (j < sorted.size && j - i < 1024) {
                        val q = sorted[j].prim as? Prim.StrokeLine ?: break
                        if (q.color != prim.color || widthBucket(q.width) != wBucket ||
                            sorted[j].layer != sorted[i].layer) break
                        path.moveTo(q.ax, q.ay); path.lineTo(q.bx, q.by); j++
                    }
                    paint.color = prim.color; paint.style = PaintingStyle.Stroke
                    paint.strokeWidth = bucketWidth(wBucket) // fix-0827: 与合并桶同口径
                    paint.strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                    canvas.drawPath(path, paint); i = j
                }
                is Prim.Oval -> {
                    var j = i
                    while (j < sorted.size) {
                        val q = sorted[j].prim as? Prim.Oval ?: break
                        if (q.color != prim.color || sorted[j].layer != sorted[i].layer) break
                        path.addOval(Rect(q.cx - q.rx, q.cy - q.ry, q.cx + q.rx, q.cy + q.ry)); j++
                    }
                    paint.color = prim.color; paint.style = PaintingStyle.Fill
                    canvas.drawPath(path, paint); i = j
                }
                is Prim.RectFill -> {
                    // fix-0827: 同色矩形(雾带/地面块)合并一条 Path, 旧版逐个 1 批。
                    var j = i
                    while (j < sorted.size) {
                        val q = sorted[j].prim as? Prim.RectFill ?: break
                        if (q.color != prim.color || sorted[j].layer != sorted[i].layer) break
                        path.addRect(Rect(q.x, q.y, q.x + q.w, q.y + q.h)); j++
                    }
                    paint.color = prim.color; paint.style = PaintingStyle.Fill
                    canvas.drawPath(path, paint); i = j
                }
                is Prim.Sprite -> {
                    paint.color = Color.White; paint.style = PaintingStyle.Fill
                    canvas.drawImage(prim.bitmap, Offset(prim.x, prim.y), paint); i++
                }
            }
            batches++
            countBatch(when (sorted[i0].prim) {
                is Prim.Fill -> "Fill"; is Prim.StrokeLine -> "Stroke"
                is Prim.Oval -> "Oval"; is Prim.RectFill -> "Rect"; is Prim.Sprite -> "Sprite" })
        }
        return batches
    }

    /**
     * 建筑精灵缓存：整栋图元捕获后预渲染位图，之后每帧一次 drawImage，
     * 按深度与人物交错（不砍细节，像素与逐图元渲染一致）。
     * key 含形制/配色/灯光/冬雪/光照桶/缩放桶；锚点=建筑原点投影。
     */
    fun sprite(key: String, anchorX: Float, anchorY: Float, depth: Float,
                       block: Iso.() -> Unit) {
        val anchor = p(V3(anchorX, anchorY, 0f))
        val effDepth = depthEff(anchorX, anchorY, depth)
        IsoCache.buildingSprites[key]?.let { (bmp, rel) ->
            IsoCache.spriteHits++
            items += Item(4, effDepth, Prim.Sprite(bmp, anchor.x + rel.x, anchor.y + rel.y), dynamicMark)
            return
        }
        val before = items.size
        val prevCapturing = capturingSprite; capturingSprite = true
        try { block() } finally { capturingSprite = prevCapturing }
        val mine = items.subList(before, items.size).toList()
        repeat(items.size - before) { items.removeAt(items.lastIndex) }
        if (mine.isEmpty()) return
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        fun upd(x: Float, y: Float) {
            if (x < minX) minX = x; if (y < minY) minY = y
            if (x > maxX) maxX = x; if (y > maxY) maxY = y
        }
        for (it in mine) when (val pr = it.prim) {
            is Prim.Fill -> { var k = 0; while (k < pr.pts.size) { upd(pr.pts[k], pr.pts[k + 1]); k += 2 } }
            is Prim.StrokeLine -> { upd(pr.ax, pr.ay); upd(pr.bx, pr.by) }
            is Prim.Oval -> { upd(pr.cx - pr.rx, pr.cy - pr.ry); upd(pr.cx + pr.rx, pr.cy + pr.ry) }
            is Prim.RectFill -> { upd(pr.x, pr.y); upd(pr.x + pr.w, pr.y + pr.h) }
            is Prim.Sprite -> { upd(pr.x, pr.y); upd(pr.x + pr.bitmap.width, pr.y + pr.bitmap.height) }
        }
        val pad = 4f
        minX -= pad; minY -= pad; maxX += pad; maxY += pad
        val bw = (maxX - minX).toInt().coerceIn(1, 2048)
        val bh = (maxY - minY).toInt().coerceIn(1, 2048)
        val bmp = ImageBitmap(bw, bh)
        val canvas = ComposeCanvas(bmp)
        canvas.save(); canvas.translate(-minX, -minY)
        drawItems(canvas, mine)
        canvas.restore()
        while (IsoCache.buildingSprites.size > 220) // v0.4.3 LRU淘汰最旧,不再整表清空
            IsoCache.buildingSprites.remove(IsoCache.buildingSprites.keys.first())
        IsoCache.buildingSprites[key] = bmp to Offset(minX - anchor.x, minY - anchor.y)
        items += Item(4, effDepth, Prim.Sprite(bmp, minX, minY), dynamicMark)
    }

    fun flush(scope: DrawScope) {
        val canvas = scope.drawContext.canvas
        var batches = 0
        var primCount = items.size
        batchesByType.clear()
        // 静态图四周留 160px 余量，相机量化格内平移补偿不露边
        val dynamicItems: List<Item>
        if (staticKey != null && staticCached) {
            IsoCache.staticHits++
            canvas.drawImage(IsoCache.staticBitmap!!, Offset(staticOffX - 160f, staticOffY - 160f), ComposePaint())
            batches += 1; countBatch("StaticBmp")
            primCount += IsoCache.staticPrims
            dynamicItems = items
        } else if (staticKey != null) {
            val staticItems = items.filter { it.layer <= 3 }
            dynamicItems = items.filter { it.layer > 3 }
            val bmp = ImageBitmap(w.toInt() + 320, h.toInt() + 320)
            val c = ComposeCanvas(bmp)
            c.translate(160f, 160f)
            drawItems(c, staticItems) // 预渲染成本不计批 (与旧口径一致), 类型账随后清掉
            batchesByType.clear()
            IsoCache.staticKey = staticKey; IsoCache.staticBitmap = bmp
            IsoCache.staticPrims = staticItems.size
            canvas.drawImage(bmp, Offset(staticOffX - 160f, staticOffY - 160f), ComposePaint())
            batches += 1; countBatch("StaticBmp")
        } else {
            dynamicItems = items
        }
        if (staticKey == null) {
            batches += drawItems(canvas, dynamicItems)
        } else {
            // fix-0827: 静态精灵(树/建筑/灯/摊, 全部 Prim.Sprite)按深度
            // 3 带预合成位图, 恒 ≤3 批 (旧版每棵树每栋楼各 1 批)。
            // 带界 depth -4/+4 (depthEff 以玩家为 0): 人物等动态图元按
            // 同带穿插, 带内遮挡近似、带间严格。缓存键=staticKey
            // (含相机格/时段/天气/缩放), 与静态层同失效节奏; 位图
            // 160px 余量+staticOff 平移补偿同静态层。
            // 静态图元全进带位图 (精灵+物件Fill/Stroke/辉光Oval),
            // 只剩人物/动物/路径动态图元逐帧合并绘制。
            val sprites = dynamicItems.filter { !it.dynamic }
            val rest = dynamicItems.filter { it.dynamic }
            if (IsoCache.bandKey != staticKey) {
                val bands = ArrayList<ImageBitmap?>()
                for (band in 0..2) {
                    val inBand = sprites.filter { bandOf(it.depth) == band }
                        .sortedBy { it.depth }
                    if (inBand.isEmpty()) { bands.add(null); continue }
                    val bmp = ImageBitmap(w.toInt() + 320, h.toInt() + 320)
                    val c = ComposeCanvas(bmp)
                    c.translate(160f, 160f)
                    drawItems(c, inBand) // 预合成成本不计批; 类型账随后清
                    bands.add(bmp)
                }
                IsoCache.bandKey = staticKey
                IsoCache.bandBitmaps = bands
                batchesByType.clear() // 预合成记账清掉, 只留本帧真批
                countBatch("StaticBmp")
            }
            for (band in 0..2) {
                IsoCache.bandBitmaps.getOrNull(band)?.let { bmp ->
                    canvas.drawImage(bmp, Offset(staticOffX - 160f, staticOffY - 160f), ComposePaint())
                    batches += 1; countBatch("SpriteBand")
                }
                batches += drawItems(canvas, rest.filter { bandOf(it.depth) == band })
            }
        }
        IsoDrawStats.lastFramePrimitives = primCount
        IsoDrawStats.lastFrameCulled = culled
        IsoDrawStats.lastByLayer = items.groupingBy { it.layer }.eachCount()
        IsoDrawStats.lastBatchesByType = HashMap(batchesByType)
        IsoDrawStats.frames++
        IsoDrawStats.lastFrameBatches = batches
        IsoDrawStats.staticCacheHits = IsoCache.staticHits
        IsoDrawStats.spriteCacheHits = IsoCache.spriteHits
        // diag Iso 路径同格式发布 (此前完全不发, 路径切换查不到); 批数口径不同
        // buildings/actorsParts/vfx 明写 na 防与 Filament 混比; Context 走
        // FrameDiag.init 存量 (必改2), 本层不传 context。
        if (FrameDiag.enabled) FrameDiag.publish(
            "renderPath=Iso renderReason=${FrameDiag.renderReason} " +
            "batches=$batches budget=50 buildings=na actorsParts=na vfx=na " +
            "prims=$primCount culled=$culled " +
            "layers=" + IsoDrawStats.lastByLayer.entries.sortedBy { it.key }
                .joinToString(",") { "${it.key}:${it.value}" } + " " +
            "batchTypes=" + IsoDrawStats.lastBatchesByType.entries.sortedBy { it.key }
                .joinToString(",") { "${it.key}:${it.value}" } + " " +
            "isoOverlay=${if (IsoDrawStats.showOverlay) "on" else "off"}")
    }

    /** fix-0827: 深度带 (depthEff 玩家=0): 远/中/近。 */
    private fun bandOf(depth: Float): Int = if (depth < -4f) 0 else if (depth <= 4f) 1 else 2
}

private fun shade(c: Color, f: Float) = Color(
    (c.red * f).coerceIn(0f, 1f), (c.green * f).coerceIn(0f, 1f), (c.blue * f).coerceIn(0f, 1f), c.alpha)

private fun rgb(r: Int, g: Int, b: Int) = Color(r / 255f, g / 255f, b / 255f)

private fun Iso.lantern(x: Float, y: Float, z: Float, lit: Boolean) {
    line(V3(x, y, z + 0.26f), V3(x, y, z + 0.10f), rgb(110, 78, 50), 1.8f, depth = x + y + 0.05f)
    dot(V3(x, y, z), 11f, 11f, Color(1f, 0.67f, 0.27f, if (lit) 0.20f else 0.10f), depth = x + y + 0.04f) // v0.4.4 灯笼常显暖晕,黑杆变灯杆
    val tiers = listOf(0.11f to 0.10f, 0f to 0.14f, -0.11f to 0.10f)
    tiers.forEachIndexed { i, (dz, rad) ->
        val r2 = listOf(0.14f, 0.10f, 0.04f)[i]
        for (k in 0 until 8) {
            val a1 = k / 8f * 2f * PI.toFloat(); val a2 = (k + 1) / 8f * 2f * PI.toFloat()
            poly(listOf(
                V3(x + cos(a1) * rad, y + sin(a1) * rad, z + dz),
                V3(x + cos(a2) * rad, y + sin(a2) * rad, z + dz),
                V3(x + cos(a2) * r2, y + sin(a2) * r2, z + dz - 0.11f),
                V3(x + cos(a1) * r2, y + sin(a1) * r2, z + dz - 0.11f)),
                if (lit) rgb(240, 96, 52) else rgb(214, 66, 44), depth = x + y + 0.06f)
        }
    }
    line(V3(x, y, z - 0.22f), V3(x, y, z - 0.38f), rgb(214, 66, 44), 2.4f, depth = x + y + 0.06f)
}

private fun Iso.window(x: Float, y: Float, z: Float, w: Float, h: Float, east: Boolean, lit: Boolean, dep: Float = x + y) {
    val col = if (lit) rgb(255, 196, 96) else rgb(44, 54, 66)
    val frame = rgb(106, 74, 50)
    if (!east) {
        poly(listOf(V3(x, y, z), V3(x + w, y, z), V3(x + w, y, z + h), V3(x, y, z + h)), col,
            depth = dep + 0.02f, raw = true)
        for (i in 0..3) line(V3(x + w * i / 3, y - 0.005f, z), V3(x + w * i / 3, y - 0.005f, z + h),
            frame, 1.6f, depth = dep + 0.03f)
        line(V3(x, y - 0.005f, z + h / 2), V3(x + w, y - 0.005f, z + h / 2), frame, 1.6f, depth = dep + 0.03f)
    } else {
        poly(listOf(V3(x, y, z), V3(x, y + w, z), V3(x, y + w, z + h), V3(x, y, z + h)), col,
            depth = dep + 0.02f, raw = true)
        for (i in 0..3) line(V3(x + 0.005f, y + w * i / 3, z), V3(x + 0.005f, y + w * i / 3, z + h),
            frame, 1.6f, depth = dep + 0.03f)
        line(V3(x + 0.005f, y, z + h / 2), V3(x + 0.005f, y + w, z + h / 2), frame, 1.6f, depth = dep + 0.03f)
    }
}

private fun Iso.building(
    x: Float, y: Float, dx: Float, dy: Float, gen: WorldGen.Building,
    style: String, lit: Boolean
) {
    val wall0 = argb(gen.wallArgb)
    val wall = Color(wall0.red * 0.55f + 0.93f * 0.45f, wall0.green * 0.55f + 0.90f * 0.45f,
        wall0.blue * 0.55f + 0.83f * 0.45f) // v0.4.4 粉墙暖色,不再灰盒
    val roofC = when (gen.roofType) {
        0 -> rgb(182, 144, 92); 2 -> rgb(108, 124, 144); 3 -> rgb(150, 138, 116); else -> rgb(112, 128, 148) // 黛瓦灰蓝
    }
    val dep = x + y + dx + dy
    val fh = 1.08f
    shadow(x - 0.1f, y - 0.1f, dx + 0.2f, dy + 0.2f)
    box(x - 0.14f, y - 0.14f, 0f, dx + 0.28f, dy + 0.28f, 0.15f, rgb(154, 146, 132))
    var z = 0.15f
    for (f in 0 until gen.floors) {
        box(x, y, z, dx, dy, fh, wall)
        val npx = dx.toInt() + 1
        for (i in 0..npx) box(x + dx * i / npx - 0.045f, y + dy - 0.02f, z, 0.09f, 0.09f, fh, rgb(110, 72, 44), depth = dep + 0.01f)
        val npy = maxOf(1, dy.toInt())
        for (i in 0..npy) box(x + dx - 0.02f, y + dy * i / npy - 0.045f, z, 0.09f, 0.09f, fh, rgb(110, 72, 44), depth = dep + 0.01f)
        box(x - 0.03f, y + dy - 0.03f, z + fh - 0.13f, dx + 0.06f, 0.08f, 0.13f, rgb(96, 62, 38), depth = dep + 0.015f)
        box(x + dx - 0.03f, y - 0.03f, z + fh - 0.13f, 0.08f, dy + 0.06f, 0.13f, rgb(96, 62, 38), depth = dep + 0.015f)
        box(x - 0.015f, y + dy - 0.015f, z, dx + 0.03f, 0.05f, 0.20f, shade(wall, 0.82f), depth = dep + 0.012f)
        box(x + dx - 0.015f, y - 0.015f, z, 0.05f, dy + 0.03f, 0.20f, shade(wall, 0.78f), depth = dep + 0.012f)
        val nw = maxOf(1, (dx * 1.2f).toInt())
        for (i in 0 until nw) {
            val wx = x + dx * (i + 0.5f) / nw - 0.21f
            if (f == 0 && kotlin.math.abs(wx + 0.21f - (x + dx / 2)) < 0.45f) continue
            window(wx, y + dy + 0.005f, z + 0.40f, 0.42f, 0.46f, false,
                lit && SceneDynamics.hash01(gen.seed + f * 31 + i) < 0.8f, dep = dep)
        }
        for (i in 0 until npy) {
            val wy = y + dy * (i + 0.5f) / npy - 0.21f
            window(x + dx + 0.005f, wy, z + 0.40f, 0.42f, 0.46f, true,
                lit && SceneDynamics.hash01(gen.seed + f * 57 + i) < 0.7f, dep = dep)
        }
        if (f == 0) {
            val mx = x + dx / 2
            poly(listOf(V3(mx - 0.31f, y + dy + 0.006f, z), V3(mx + 0.31f, y + dy + 0.006f, z),
                V3(mx + 0.31f, y + dy + 0.006f, z + 0.86f), V3(mx - 0.31f, y + dy + 0.006f, z + 0.86f)),
                rgb(88, 52, 34), depth = dep + 0.02f, raw = true)
            for (k in -2..2) line(V3(mx + k * 0.12f, y + dy + 0.01f, z + 0.03f),
                V3(mx + k * 0.12f, y + dy + 0.01f, z + 0.83f), rgb(70, 42, 28), 1.4f, depth = dep + 0.03f)
            box(mx - 0.40f, y + dy - 0.02f, z + 0.86f, 0.80f, 0.10f, 0.10f, rgb(96, 62, 38), depth = dep + 0.035f)
            for (sd in listOf(-1f, 1f)) dot(V3(mx + sd * 0.11f, y + dy + 0.02f, z + 0.44f), 4f, 4f,
                rgb(216, 184, 120), depth = dep + 0.04f)
            box(mx - 0.44f, y + dy + 0.02f, 0f, 0.88f, 0.32f, 0.09f, rgb(160, 152, 138))
            box(mx - 0.35f, y + dy + 0.02f, 0.09f, 0.70f, 0.22f, 0.09f, rgb(170, 162, 148))
        }
        z += fh
        if (f < gen.floors - 1) {
            roof(x - 0.05f, y - 0.05f, z - 0.02f, dx + 0.1f, dy + 0.1f, 0.24f, roofC, over = 0.18f)
            z += 0.18f
        }
    }
    roof(x, y, z, dx, dy, if (style == "temple") 0.92f else 0.72f, roofC)
    if (style == "shop" || gen.hasSignboard) {
        val sx = x + dx - 0.05f
        line(V3(sx, y + dy + 0.35f, z - 0.3f), V3(sx, y + dy + 0.35f, z - 1.0f), rgb(70, 48, 30), 2.5f,
            depth = x + y + dx + dy + 0.05f)
        box(sx - 0.03f, y + dy + 0.26f, z - 1.0f, 0.06f, 0.18f, 0.62f, rgb(30, 42, 36))
        lantern(x + 0.25f, y + dy + 0.28f, z - 0.42f, lit)
        lantern(x + dx - 0.25f, y + dy + 0.28f, z - 0.42f, lit)
    }
}

/**
 * 中国古建屋顶（规格：万世-中国古建筑形制与建模规格.md）。
 * ① 屋面凹曲线举折：4 段折线 t/h 表（近檐缓近脊陡，五举→九举）
 * ② 出檐 eaveM 米（民居 0.6–0.9，厅堂 0.9–1.2）+ 檐下阴影带
 * ③ 四角起翘：角端抬升 liftM 米，二次曲线衰减（冲三翘四）
 * ④ 正脊+垂脊+吻兽。grade: 0农户悬山板瓦 1富户硬山 2祠堂歇山 3店铺悬山
 * 筒瓦琉璃村级禁用（本函数只出板瓦黛瓦/茅草）。
 */
private fun Iso.roofLite(x: Float, y: Float, z: Float, dx: Float, dy: Float, rh: Float,
                         color: Color, snow: Boolean = false, grade: Int = 0,
                         thatch: Boolean = false) {
    val eaveM = when (grade) { 2 -> 1.15f; 3 -> 1.05f; 1 -> 0.85f; else -> 0.75f }
    val o = eaveM / 2.615f // 米→iso 单位
    val liftM = when (grade) { 2 -> 0.42f; 3 -> 0.26f; 1 -> 0.28f; else -> 0.22f }
    val lift = liftM / 2.615f
    val x0 = x - o; val y0 = y - o; val x1 = x + dx + o; val y1 = y + dy + o
    val cx0 = x + dx * 0.24f; val cx1 = x + dx * 0.76f; val cy = y + dy / 2; val zt = z + rh
    val dep = x + y + dx + dy
    // 举折分段（规格 t/h 表）
    val ts = floatArrayOf(0f, 0.30f, 0.55f, 0.80f, 1f)
    val hs = floatArrayOf(0f, 0.22f, 0.48f, 0.76f, 1f)
    val cols = 6
    fun cornerLift(px: Float): Float {
        val d = minOf(px - x0, x1 - px) * 2.615f // 距角米
        val l = 1.5f
        return if (d >= l) 0f else lift * (1f - d / l) * (1f - d / l)
    }
    // 南/北坡：列×举折段网格，角部起翘随 t 衰减
    for (south in listOf(true, false)) {
        val yEave = if (south) y1 else y0
        for (c in 0 until cols) {
            val xa = x0 + (x1 - x0) * c / cols
            val xb = x0 + (x1 - x0) * (c + 1) / cols
            // 脊端 x 随列收分（歇山/悬山山面收分）
            fun ridgeX(px: Float): Float {
                val f = ((px - x0) / (x1 - x0)).coerceIn(0f, 1f)
                return cx0 + (cx1 - cx0) * f
            }
            for (r in 0 until 4) {
                val t0 = ts[r]; val t1 = ts[r + 1]
                fun pt(px: Float, t: Float, h: Float): V3 {
                    val rx = ridgeX(px)
                    val px2 = px + (rx - px) * t
                    val py = yEave + (cy - yEave) * t
                    val pz = z + rh * h + cornerLift(px) * (1f - t) +
                        if (t == 0f) 0.012f else 0f // 檐口微抬（飞椽）
                    return V3(px2, py, pz)
                }
                val shadeF = if (south) 1f else 0.86f
                poly(listOf(pt(xa, t0, hs[r]), pt(xb, t0, hs[r]),
                    pt(xb, t1, hs[r + 1]), pt(xa, t1, hs[r + 1])),
                    shade(color, shadeF * (0.96f + r * 0.02f)), depth = dep + 0.030f + r * 0.004f,
                    raw = thatch) // v0.4.3 茅草坡面绕序法线朝下被lit压暗+量化R/G同档成橄榄,茅草走预设坡面明暗
            }
        }
        // 瓦垄纵线（垄距约 0.22m 明暗交替，条纹模拟不逐瓦）
        val nRidge = maxOf(8, (dx * 2.615f / 0.85f).toInt()) // v0.4.2 瓦垄疏密降放射感
        for (i in 0..nRidge) {
            val px = x0 + (x1 - x0) * i / nRidge
            val rx = cx0 + (cx1 - cx0) * ((px - x0) / (x1 - x0))
            var prev = V3(px, yEave, z + cornerLift(px) + 0.014f)
            for (r in 1..4) {
                val cur = V3(px + (rx - px) * ts[r], yEave + (cy - yEave) * ts[r],
                    z + rh * hs[r] + cornerLift(px) * (1f - ts[r]) + 0.006f)
                line(prev, cur, shade(color, if (thatch) (if (i % 2 == 0) 0.94f else 0.85f)
                        else (if (i % 2 == 0) 1.05f else 0.88f)),
                    if (thatch) 0.8f else 0.9f, depth = dep + 0.012f) // v0.4.3 茅草垄线压暗防橙格
                prev = cur
            }
        }
        if (thatch) for (k in 1..6) { // v0.4.3 茅草横向草层(层层压草),与瓦垄区分
            val tt = k / 7f
            line(V3(x0 + (cx0 - x0) * tt, yEave + (cy - yEave) * tt, z + rh * tt * 0.92f + 0.010f),
                V3(x1 + (cx1 - x1) * tt, yEave + (cy - yEave) * tt, z + rh * tt * 0.92f + 0.010f),
                shade(color, 0.86f), 1.0f, depth = dep + 0.013f) // 草层线细淡
        }
    }
    // 东/西山面坡（歇山下坡/悬山山面）：举折三角扇
    for (east in listOf(true, false)) {
        val xEave = if (east) x1 else x0
        val rx = if (east) cx1 else cx0
        for (r in 0 until 4) {
            fun pt(py: Float, t: Float, h: Float): V3 {
                val px = xEave + (rx - xEave) * t
                val py2 = py + (cy - py) * t
                val dCorner = minOf(py - y0, y1 - py) * 2.615f
                val lf = if (dCorner >= 1.5f) 0f else lift * (1f - dCorner / 1.5f) * (1f - dCorner / 1.5f)
                return V3(px, py2, z + rh * h + lf * (1f - t))
            }
            poly(listOf(pt(y0, ts[r], hs[r]), pt(y1, ts[r], hs[r]),
                pt(y1, ts[r + 1], hs[r + 1]), pt(y0, ts[r + 1], hs[r + 1])),
                shade(color, if (east) 0.92f else 0.82f), depth = dep + 0.028f + r * 0.004f,
                raw = thatch)
        }
    }
    // 檐下阴影带（南/东墙顶压暗，宽=出檐投影）
    poly(listOf(V3(x, y + dy + 0.006f, z - 0.16f), V3(x + dx, y + dy + 0.006f, z - 0.16f),
        V3(x + dx, y + dy + 0.006f, z), V3(x, y + dy + 0.006f, z)),
        Color(0.16f, 0.15f, 0.14f, 0.16f), depth = dep + 0.008f, raw = true)
    poly(listOf(V3(x + dx + 0.006f, y, z - 0.16f), V3(x + dx + 0.006f, y + dy, z - 0.16f),
        V3(x + dx + 0.006f, y + dy, z), V3(x + dx + 0.006f, y, z)),
        Color(0.16f, 0.15f, 0.14f, 0.13f), depth = dep + 0.008f, raw = true)
    // 正脊（瓦条叠脊，微弧端抬）+ 吻兽
    val ridgeC = shade(color, 0.88f)
    box(cx0 - 0.06f, cy - 0.055f, zt - 0.01f, (cx1 - cx0) + 0.12f, 0.11f, 0.075f,
        ridgeC, depth = dep + 0.03f)
    for ((ex, sgn) in listOf(cx0 - 0.06f to -1f, cx1 + 0.06f to 1f)) {
        // 吻兽：盒+斜切兽形（民居 0.3m，祠堂 0.6m）
        val oh = if (grade == 2) 0.23f else 0.12f
        poly(listOf(V3(ex, cy - 0.05f, zt + 0.04f), V3(ex, cy + 0.05f, zt + 0.04f),
            V3(ex + sgn * 0.10f, cy, zt + 0.04f + oh), V3(ex + sgn * 0.02f, cy, zt + 0.04f + oh * 0.55f)),
            ridgeC, depth = dep + 0.04f)
        box(ex - 0.035f, cy - 0.045f, zt + 0.02f, 0.07f, 0.09f, oh * 0.7f, ridgeC, depth = dep + 0.035f)
    }
    // 垂脊：脊端→四角（3 段折线随起翘弯曲）
    for ((rx, cxr, cyr) in listOf(
        Triple(cx0, x0, y0), Triple(cx0, x0, y1), Triple(cx1, x1, y0), Triple(cx1, x1, y1))) {
        var prev = V3(rx, cy, zt + 0.03f)
        for (r in 1..3) {
            val t = r / 3f
            val cur = V3(rx + (cxr - rx) * t, cy + (cyr - cy) * t,
                z + rh * (1f - t) * (1f - t * 0.35f) + lift * t * t + 0.02f)
            line(prev, cur, ridgeC, 2.6f, depth = dep + 0.028f)
            prev = cur
        }
    }
    if (snow) { // 屋脊积雪（南坡上段+脊）
        poly(listOf(V3(cx0 - 0.1f, cy + dy * 0.10f, zt - rh * 0.16f),
            V3(cx1 + 0.1f, cy + dy * 0.10f, zt - rh * 0.16f),
            V3(cx1, cy, zt + 0.012f), V3(cx0, cy, zt + 0.012f)),
            rgb(234, 236, 234).copy(alpha = 0.5f), depth = dep + 0.016f, raw = true)
        box(cx0 - 0.04f, cy - 0.04f, zt + 0.055f, (cx1 - cx0) + 0.08f, 0.08f, 0.035f,
            rgb(242, 244, 242), depth = dep + 0.045f)
    }
}

/**
 * L1 正式村组装渲染：77 户住宅 + 8 公共建筑按 SettlementGen.L1 坐标落位。
 * 住宅可见差异由 wallMat/roofType/annex 编码保证 77/77 全不同（见 L1.assembly），
 * 另加烟囱/篱笆/院落道具；公共建筑按形制区分：祠堂高台红柱重檐、私塾白墙蓝牌、
 * 医馆绿牌药架、集市凉棚摊位、铁匠铺石墙高烟囱炉火、水井八角井栏小亭。
 */
private fun Iso.l1Building(p: SettlementGen.L1.Placed, lit: Boolean, winter: Boolean = false) {
    // 宅体收进地块留巷道呼吸感（原贴满地块房子挤成一团），院墙仍按地块走。
    val inset = if (p.public) 0.01f else 0.01f + SceneDynamics.hash01(p.variant * 389 + 7) * 0.01f // v0.4.0 真实尺度: 面宽3.75u=9.8m不再二次收缩
    val shapeH = SceneDynamics.hash01(p.variant * 271 + 11)
    val x = p.x.toFloat() + p.dx.toFloat() * inset; val y = p.y.toFloat() + p.dy.toFloat() * inset
    val dx = p.dx.toFloat() * (1f - inset * 2) * (if (p.public) 1f else 0.97f + shapeH * 0.08f) // 面宽9.1-9.9m 尺度断言区间内
    val dy = p.dy.toFloat() * (1f - inset * 2) * (if (p.public) 1f else 1.0f - shapeH * 0.08f) // 进深5.0-5.5m
    val cx = x + dx / 2; val cy = y + dy / 2; val dep = x + y + dx + dy
    // v0.3.6 房子照空间版配色: 夯土/青砖/白墙/木板/灰砖全压向中性,
    // 屋顶只留茅草/灰瓦/深灰瓦/旧瓦, 不再蓝紫墙+青绿顶的彩色积木感。
    // v0.4.1 古建配色（规格色板）：粉墙#EDE6D6/青砖#5A5E63/夯土#B59A72/木板壁
    val walls = listOf(rgb(242, 234, 216), rgb(238, 228, 206), rgb(226, 216, 196),
        rgb(202, 178, 146), rgb(246, 238, 222)) // v0.4.4 粉墙黛瓦暖色,去灰墙
    // 黛瓦#43474C-#565B61 为主；茅草仅夯土贫户；筒瓦琉璃村级禁用
    val roofs = listOf(rgb(122, 134, 146), rgb(112, 126, 140), rgb(134, 144, 156), rgb(126, 136, 148)) // v0.4.4 黛瓦灰蓝非纯黑
    val wall = walls[p.wallMat.coerceIn(0, 4)]
    val isThatch = p.wallMat == 3 && p.roofType == 0
    val roofC = if (isThatch) rgb(178, 140, 92) // v0.4.3 茅草量化对齐暖棕(旧168,128,82量化后蓝档抬升偏橄榄)
        else roofs[p.roofType.coerceIn(0, 3)]
    shadow(x - 0.04f, y - 0.04f, dx + 0.08f, dy + 0.08f)
    when (p.kind) {
        "水井" -> {
            for (k in 0 until 8) {
                val a1 = k / 8f * 2f * PI.toFloat(); val a2 = (k + 1) / 8f * 2f * PI.toFloat()
                poly(listOf(V3(cx + cos(a1) * 0.24f, cy + sin(a1) * 0.24f, 0f),
                    V3(cx + cos(a2) * 0.24f, cy + sin(a2) * 0.24f, 0f),
                    V3(cx + cos(a2) * 0.24f, cy + sin(a2) * 0.24f, 0.26f),
                    V3(cx + cos(a1) * 0.24f, cy + sin(a1) * 0.24f, 0.26f)), rgb(152, 148, 140))
            }
            poly((0 until 8).map { k -> val a = k / 8f * 2f * PI.toFloat()
                V3(cx + cos(a) * 0.24f, cy + sin(a) * 0.24f, 0.26f) },
                rgb(40, 70, 90), depth = dep + 0.03f)
            for (sd in listOf(-1f, 1f)) box(cx + sd * 0.26f - 0.025f, cy - 0.025f, 0f,
                0.05f, 0.05f, 0.62f, rgb(96, 66, 42))
            roofLite(cx - 0.34f, cy - 0.26f, 0.62f, 0.68f, 0.52f, 0.22f, rgb(186, 150, 84), thatch = true) // v0.4.3 井亭茅草同色系
            return
        }
        "集市" -> {
            box(x, y + dy * 0.35f, 0f, dx, dy * 0.4f, 0.30f, rgb(140, 104, 70))
            for ((ox, oy) in listOf(0f to 0f, dx - 0.05f to 0f, 0f to dy - 0.05f, dx - 0.05f to dy - 0.05f))
                box(x + ox, y + oy, 0f, 0.05f, 0.05f, 0.78f, rgb(96, 66, 42))
            roofLite(x - 0.06f, y - 0.04f, 0.78f, dx + 0.12f, dy + 0.08f, 0.34f,
                rgb(100, 114, 130), grade = 3) // v0.4.4 集市黛瓦坡顶,去橙色平板
            val cols = listOf(rgb(214, 120, 60), rgb(120, 170, 80), rgb(200, 70, 60), rgb(230, 200, 110))
            for (i in 0 until 5) box(x + 0.08f + i * dx / 5, y + dy * 0.42f, 0.30f,
                0.11f, 0.11f, 0.11f, cols[i % 4])
            lantern(cx, y + dy + 0.10f, 0.62f, lit)
            return
        }
    }
    val vHash = SceneDynamics.hash01(p.variant * 131 + (p.x * 10).toInt() * 17 + (p.y * 10).toInt())
    // v0.4.0 真实尺度: 正房檐高=0.07+fh=1.15u=3.0m(2.8-3.4),祠堂3.7m/私塾医馆铁匠3.4m
    val fh = (when (p.kind) { "祠堂" -> com.wanshi.game.BuildingScale.ANCESTRAL_WALL_U.toFloat(); "私塾", "医馆", "铁匠铺" -> com.wanshi.game.BuildingScale.PUBLIC_WALL_U.toFloat(); else -> com.wanshi.game.BuildingScale.HOME_WALL_U.toFloat() }) *
        (0.95f + vHash * 0.15f)
    val wallJ = shade(wall, 0.97f + SceneDynamics.hash01(p.variant * 57 + 3) * 0.10f)
    box(x - 0.09f, y - 0.09f, 0f, dx + 0.18f, dy + 0.18f, 0.07f, rgb(122, 125, 128)) // 台基青石#7A7D80
    box(x, y, 0.07f, dx, dy, fh, wallJ)
    // 门 + 窗（南面）
    val doorX = cx + (vHash - 0.5f) * dx * 0.10f // v0.4.0 门对院门洞,不被2m院墙挡住
    poly(listOf(V3(doorX - 0.19f, y + dy + 0.004f, 0.07f), V3(doorX + 0.19f, y + dy + 0.004f, 0.07f),
        V3(doorX + 0.19f, y + dy + 0.004f, 0.07f + fh * 0.68f),
        V3(doorX - 0.19f, y + dy + 0.004f, 0.07f + fh * 0.68f)), // v0.4.0 门1.0x1.92m高于人头1.7m
        listOf(rgb(88, 52, 34), rgb(64, 72, 84), rgb(96, 44, 36))[p.variant % 3], depth = dep + 0.02f, raw = true) // v0.3.9 门色三变体
    val winC = if (lit) rgb(255, 196, 96) else rgb(44, 54, 66)
    for (sd in listOf(-1f, 1f)) poly(listOf(
        V3(cx + sd * dx * 0.30f - 0.15f, y + dy + 0.004f, 0.07f + fh * 0.38f),
        V3(cx + sd * dx * 0.30f + 0.15f, y + dy + 0.004f, 0.07f + fh * 0.38f),
        V3(cx + sd * dx * 0.30f + 0.15f, y + dy + 0.004f, 0.07f + fh * 0.72f),
        V3(cx + sd * dx * 0.30f - 0.15f, y + dy + 0.004f, 0.07f + fh * 0.72f)), // v0.4.0 窗0.9x1.3m
        winC, depth = dep + 0.02f, raw = true)
    if (!p.public && p.variant % 2 == 0) poly(listOf( // v0.3.9 墙裙双色带破同模
        V3(x, y + dy + 0.004f, 0.07f), V3(x + dx, y + dy + 0.004f, 0.07f),
        V3(x + dx, y + dy + 0.004f, 0.07f + fh * 0.30f), V3(x, y + dy + 0.004f, 0.07f + fh * 0.30f)),
        shade(wall, 0.72f), depth = dep + 0.018f, raw = true)
    // v0.3.7 木构柱梁: 南面两柱+檐梁+东面檐梁,墙面分段不再整块平墙同模
    run {
        val postC = rgb(96, 70, 48)
        for (fx in listOf(0.16f, 0.84f)) poly(listOf(
            V3(x + dx * fx - 0.018f, y + dy + 0.005f, 0.07f),
            V3(x + dx * fx + 0.018f, y + dy + 0.005f, 0.07f),
            V3(x + dx * fx + 0.018f, y + dy + 0.005f, 0.07f + fh),
            V3(x + dx * fx - 0.018f, y + dy + 0.005f, 0.07f + fh)),
            postC, depth = dep + 0.021f, raw = true)
        poly(listOf(V3(x, y + dy + 0.005f, 0.07f + fh * 0.90f),
            V3(x + dx, y + dy + 0.005f, 0.07f + fh * 0.90f),
            V3(x + dx, y + dy + 0.005f, 0.07f + fh),
            V3(x, y + dy + 0.005f, 0.07f + fh)), postC, depth = dep + 0.021f, raw = true)
        poly(listOf(V3(x + dx + 0.005f, y, 0.07f + fh * 0.90f),
            V3(x + dx + 0.005f, y + dy, 0.07f + fh * 0.90f),
            V3(x + dx + 0.005f, y + dy, 0.07f + fh),
            V3(x + dx + 0.005f, y, 0.07f + fh)), shade(postC, 0.88f), depth = dep + 0.021f, raw = true)
    }
    // v0.4.2 槅扇棂格（AncientDetail: 竖棂0.12m/横棂0.30m）+ 檐柱柱廊
    // （公共1.2-1.8m/住宅门廊0.9-1.2m进深,柱距3m,柱径0.18-0.24m）。
    // 全部进建筑精灵缓存，帧批次不增。
    run {
        val latC = rgb(92, 66, 44)
        for (sd in listOf(-1f, 1f)) {
            val wx0 = cx + sd * dx * 0.30f - 0.15f
            val wz0 = 0.07f + fh * 0.38f; val wz1 = 0.07f + fh * 0.72f
            val nv = com.wanshi.game.AncientDetail.latticeVerticals(0.9)
            for (i in 0..nv) line(V3(wx0 + 0.30f * i / nv, y + dy + 0.008f, wz0),
                V3(wx0 + 0.30f * i / nv, y + dy + 0.008f, wz1), latC, 1.3f, depth = dep + 0.025f)
            val nh = com.wanshi.game.AncientDetail.latticeHorizontals(1.3)
            for (i in 0..nh) line(V3(wx0, y + dy + 0.008f, wz0 + (wz1 - wz0) * i / nh),
                V3(wx0 + 0.30f, y + dy + 0.008f, wz0 + (wz1 - wz0) * i / nh), latC, 1.3f, depth = dep + 0.025f)
        }
        if (p.public || p.variant % 2 == 0) {
            val porch = com.wanshi.game.AncientDetail.porchDepthU(p.public, p.variant)
            val colD = com.wanshi.game.AncientDetail.columnDiameterU(p.variant)
            val nCol = com.wanshi.game.AncientDetail.columnCount(dx * 2.615)
            val colC = if (p.kind == "祠堂") rgb(168, 58, 44) else rgb(96, 70, 48)
            for (i in 0 until nCol) {
                val px = x + dx * i / (nCol - 1)
                box(px - colD / 2, y + dy + porch - colD / 2, 0.07f, colD, colD, fh * 0.92f,
                    colC, depth = dep + 0.04f)
                box(px - colD * 0.8f, y + dy + porch - colD * 0.8f, 0f, colD * 1.6f, colD * 1.6f,
                    0.07f, rgb(150, 142, 128), depth = dep + 0.04f) // 柱础
            }
            // 廊顶：墙面斜至檐柱的披檐
            poly(listOf(V3(x - 0.04f, y + dy + porch + 0.10f, 0.07f + fh * 0.92f),
                V3(x + dx + 0.04f, y + dy + porch + 0.10f, 0.07f + fh * 0.92f),
                V3(x + dx + 0.04f, y + dy, 0.07f + fh * 1.02f),
                V3(x - 0.04f, y + dy, 0.07f + fh * 1.02f)),
                shade(roofC, 0.96f), depth = dep + 0.045f, raw = true)
            poly(listOf(V3(x - 0.04f, y + dy + porch + 0.10f, 0.07f + fh * 0.86f),
                V3(x + dx + 0.04f, y + dy + porch + 0.10f, 0.07f + fh * 0.86f),
                V3(x + dx + 0.04f, y + dy + porch + 0.10f, 0.07f + fh * 0.92f),
                V3(x - 0.04f, y + dy + porch + 0.10f, 0.07f + fh * 0.92f)),
                colC, depth = dep + 0.046f, raw = true) // 檐枋
        }
    }
    // 厢房/柴棚（annex: 1东 2西 3后）——住宅签名的一部分
    if (p.annex != 0) {
        val ax = when (p.annex) { 1 -> x + dx + 0.08f; 2 -> x - 1.18f; else -> x + dx * 0.2f }
        val ay = if (p.annex == 3) y - 1.58f else y + dy * 0.25f
        box(ax, ay, 0f, 1.10f, 1.50f, fh * 0.78f, shade(wall, 0.92f)) // v0.4.0 厢房2.9x3.9m檐2.2m
        roofLite(ax, ay, fh * 0.78f, 1.10f, 1.50f, 0.42f, shade(roofC, 0.95f), thatch = isThatch)
    }
    if (p.chimney || p.kind == "铁匠铺") {
        val chH = if (p.kind == "铁匠铺") 0.62f else 0.30f
        box(x + dx * 0.72f, y + dy * 0.18f, 0.07f + fh, 0.09f, 0.09f, chH, rgb(140, 120, 108))
    }
    if (p.chimney || p.kind == "铁匠铺") { // 炊烟：三团渐淡烟气，村子有生活气
        for (k in 0 until 3) dot(V3(x + dx * 0.72f + 0.05f + k * 0.13f, y + dy * 0.18f - k * 0.05f,
            0.07f + fh + 0.42f + k * 0.20f), 7f + k * 4f, 5f + k * 3f,
            Color(0.92f, 0.93f, 0.94f, 0.34f - k * 0.09f), depth = dep + 0.06f)
    }
    box(doorX - 0.13f, y + dy + 0.02f, 0f, 0.26f, 0.16f, 0.07f, rgb(150, 142, 128), depth = dep + 0.03f) // 门前石阶
    if (!p.public && p.variant % 4 == 1) { // 门廊雨棚:约1/4户
        poly(listOf(V3(doorX - 0.45f, y + dy + 0.55f, 0.07f + fh * 0.80f),
            V3(doorX + 0.45f, y + dy + 0.55f, 0.07f + fh * 0.80f),
            V3(doorX + 0.45f, y + dy, 0.07f + fh * 0.94f),
            V3(doorX - 0.45f, y + dy, 0.07f + fh * 0.94f)),
            shade(roofC, 0.92f), depth = dep + 0.045f, raw = true)
    }
    if (!p.public && p.variant % 3 == 2) { // 东侧窗:约1/3户
        poly(listOf(V3(x + dx + 0.004f, cy - 0.17f, 0.07f + fh * 0.32f),
            V3(x + dx + 0.004f, cy + 0.17f, 0.07f + fh * 0.32f),
            V3(x + dx + 0.004f, cy + 0.17f, 0.07f + fh * 0.78f),
            V3(x + dx + 0.004f, cy - 0.17f, 0.07f + fh * 0.78f)),
            winC, depth = dep + 0.02f, raw = true)
    }
    // 屋顶等级映射写死（规格）：祠堂歇山 / 富户硬山马头墙 / 店铺悬山 / 农户悬山板瓦
    val roofGrade = when {
        p.kind == "祠堂" -> 2
        p.kind == "集市" -> 3
        !p.public && p.variant % 4 == 3 -> 1 // 富户（徽派变体）
        else -> 0
    }
    roofLite(x, y, 0.07f + fh, dx, dy, (when (p.kind) { "祠堂" -> com.wanshi.game.BuildingScale.ANCESTRAL_ROOF_U.toFloat(); "私塾", "医馆", "铁匠铺" -> com.wanshi.game.BuildingScale.PUBLIC_ROOF_U.toFloat(); else -> com.wanshi.game.BuildingScale.HOME_ROOF_U.toFloat() }) * (0.90f + vHash * 0.20f), shade(roofC, 0.94f + vHash * 0.12f), snow = winter && p.variant % 3 == 0, grade = roofGrade, thatch = isThatch) // 脊高约人身高2.9倍
    if (roofGrade == 1) { // 马头墙：硬山山墙高出屋面阶梯跌落，黛瓦压顶（防火封火墙）
        for (sd in listOf(0f, 1f)) {
            val wx0 = x + sd * (dx - 0.09f)
            for (step in 0 until 3) {
                val sy = y + dy * step / 3f
                val sh = 0.07f + fh + 0.34f - step * 0.13f
                box(wx0, sy, 0f, 0.09f, dy / 3f, sh, rgb(237, 230, 214), depth = dep + 0.02f)
                box(wx0 - 0.02f, sy - 0.02f, sh, 0.13f, dy / 3f + 0.04f, 0.045f,
                    rgb(102, 114, 128), depth = dep + 0.025f) // 黛瓦压顶
            }
        }
    }
    if (p.kind == "祠堂") { // 重檐 + 红柱
        roofLite(x + dx * 0.14f, y + dy * 0.14f, 0.07f + fh + 0.55f, dx * 0.72f, dy * 0.72f,
            0.50f, shade(roofC, 1.05f), grade = 2) // 祠堂歇山重檐
        for (sd in listOf(-1f, 1f)) box(cx + sd * dx * 0.36f - 0.035f, y + dy - 0.02f, 0.07f,
            0.07f, 0.07f, fh, rgb(168, 58, 44), depth = dep + 0.03f)
    }
    if (p.public) { // 招牌牌匾按形制配色
        val signC = listOf(rgb(168, 58, 44), rgb(38, 54, 88), rgb(46, 110, 78),
            rgb(176, 128, 64), rgb(40, 40, 46), rgb(90, 110, 120))[p.signMat.coerceIn(0, 5)]
        // v0.4.2 牌匾1.2x0.35m + 行业幌子（药葫芦/铁锤/书/布幌形制识别）
        box(cx - 0.23f, y + dy + 0.01f, 0.07f + fh * 0.78f, 0.46f, 0.04f, 0.13f, signC,
            depth = dep + 0.04f)
        box(cx - 0.20f, y + dy + 0.035f, 0.07f + fh * 0.78f + 0.025f, 0.40f, 0.01f, 0.08f,
            rgb(240, 232, 210), depth = dep + 0.041f)
        run {
            val bx = x + dx * 0.86f; val by = y + dy + 0.30f
            line(V3(bx, y + dy, 0.07f + fh * 0.88f), V3(bx, by, 0.07f + fh * 0.88f),
                rgb(80, 58, 38), 2f, depth = dep + 0.05f) // 幌杆
            val bannerC = when (com.wanshi.game.AncientDetail.bannerFor(p.kind)) {
                com.wanshi.game.AncientDetail.Banner.GOURD -> rgb(176, 128, 64)
                com.wanshi.game.AncientDetail.Banner.HAMMER -> rgb(70, 72, 78)
                com.wanshi.game.AncientDetail.Banner.BOOK -> rgb(38, 54, 88)
                com.wanshi.game.AncientDetail.Banner.CLOTH -> rgb(155, 81, 64)
                else -> rgb(196, 52, 40)
            }
            poly(listOf(V3(bx - 0.07f, by, 0.07f + fh * 0.88f),
                V3(bx + 0.07f, by, 0.07f + fh * 0.88f),
                V3(bx + 0.07f, by, 0.07f + fh * 0.88f - 0.30f),
                V3(bx - 0.07f, by, 0.07f + fh * 0.88f - 0.30f)),
                bannerC, depth = dep + 0.05f, raw = true) // 竖幌布面
            dot(V3(bx, by, 0.07f + fh * 0.88f - 0.15f), 7f, 9f,
                rgb(245, 240, 224), depth = dep + 0.055f) // 幌面徽记
        }
        if (lit) { lantern(x + 0.10f, y + dy + 0.12f, fh * 0.8f, true)
            lantern(x + dx - 0.10f, y + dy + 0.12f, fh * 0.8f, true) }
    }
    when (p.kind) {
        "医馆" -> for (i in 0 until 3) box(x + dx + 0.06f, y + 0.12f + i * 0.16f, 0f,
            0.16f, 0.12f, 0.20f, rgb(110, 150, 90)) // 药架/药篓
        "铁匠铺" -> dot(V3(cx, y + dy + 0.16f, 0.16f), 13f, 13f,
            Color(1f, 0.45f, 0.15f, if (lit) 0.85f else 0.45f), depth = dep + 0.05f) // 炉火
        "私塾" -> box(x - 0.22f, y + dy * 0.3f, 0f, 0.10f, 0.34f, 0.42f, rgb(106, 74, 50)) // 书架碑
    }
    if (!p.public) {
        // 院地色块（每户不同：夯土/菜畦/晒场）+ 屋旁树（约半数户）
        val yardC = if (winter) rgb(232, 228, 218) // v0.4.4 院地连续暖雪,去逐户棋盘
            else listOf(rgb(204, 196, 178), rgb(190, 200, 178), rgb(210, 202, 184), rgb(196, 204, 182))[p.variant % 4]
        poly(listOf(V3(x - 0.30f, y + dy + 0.02f, 0.013f), V3(x + dx + 0.30f, y + dy + 0.02f, 0.013f),
            V3(x + dx + 0.30f, y + dy + 1.15f, 0.013f), V3(x - 0.30f, y + dy + 1.15f, 0.013f)), // v0.4.0 院深3m
            yardC, depth = dep - 0.5f, raw = true, layer = 2)
        if (p.variant % 5 == 0) tree(x + dx + 0.55f, y + dy * 0.55f,
            0.95f + vHash * 0.45f, p.variant % 4 == 0, p.variant * 7 + 1, if (winter) rgb(50, 82, 56) else rgb(66, 118, 66)) // v0.4.0 院树2.5-3.7m
        // 院墙（空间版院落）：前墙留门洞 + 两侧墙，青砖矮墙
        run {
            val wy2 = y + dy + 1.15f; val wh = com.wanshi.game.BuildingScale.YARD_WALL_U.toFloat(); val wc = rgb(196, 186, 168) // v0.4.4 院墙暖粉灰,不再灰盒围墙
            box(x - 0.30f, wy2, 0f, dx * 0.40f, 0.10f, wh, wc, depth = dep + 0.07f)
            box(x + dx * 0.60f, wy2, 0f, dx * 0.48f, 0.10f, wh, wc, depth = dep + 0.07f)
            box(x - 0.30f, y + dy * 0.2f, 0f, 0.10f, dy * 0.8f + 1.15f, wh, wc, depth = dep + 0.065f)
            box(x + dx + 0.20f, y + dy * 0.2f, 0f, 0.10f, dy * 0.8f + 1.15f, wh, wc, depth = dep + 0.065f)
            box(x + dx * 0.40f, wy2 - 0.02f, 0f, 0.12f, 0.14f, 0.85f, rgb(110, 72, 44), depth = dep + 0.075f)
            box(x + dx * 0.58f, wy2 - 0.02f, 0f, 0.12f, 0.14f, 0.85f, rgb(110, 72, 44), depth = dep + 0.075f)
            if (lit) lantern(x + dx * 0.5f, wy2 + 0.06f, 0.95f, true)
        }
        if (p.fence) { // 前院篱笆
            for (i in 0 until 4) box(x + i * dx / 3 - 0.03f, y + dy + 0.45f, 0f,
                0.06f, 0.06f, 0.55f, rgb(120, 92, 60), depth = dep + 0.06f)
            line(V3(x, y + dy + 0.47f, 0.40f), V3(x + dx, y + dy + 0.47f, 0.40f),
                rgb(120, 92, 60), 1.8f, depth = dep + 0.06f)
        }
        when (p.prop) { // 院落道具：水缸/柴堆/石磨/菜畦
            0 -> box(x + dx + 0.08f, y + dy * 0.7f, 0f, 0.14f, 0.14f, 0.18f, rgb(96, 104, 112))
            1 -> for (i in 0 until 3) box(x - 0.20f, y + dy * 0.55f + i * 0.09f, 0f,
                0.16f, 0.07f, 0.07f, rgb(120, 88, 56))
            2 -> dot(V3(x - 0.14f, y + dy + 0.14f, 0.05f), 9f, 5f, rgb(160, 156, 148),
                depth = dep + 0.05f)
            else -> poly(listOf(V3(x + dx + 0.05f, y + dy * 0.4f, 0.015f),
                V3(x + dx + 0.34f, y + dy * 0.4f, 0.015f),
                V3(x + dx + 0.34f, y + dy * 0.4f + 0.30f, 0.015f),
                V3(x + dx + 0.05f, y + dy * 0.4f + 0.30f, 0.015f)),
                if (winter) rgb(168, 172, 156) else rgb(96, 150, 72), depth = dep + 0.01f, raw = true, layer = 2) // v0.3.8 菜畦冬色枯草雪
        }
    }
}

private fun Iso.tree(x: Float, y: Float, h: Float, pine: Boolean, seed: Int, canopy: Color) {
    shadowEllipse(x, y, 20f * h / 1.3f, 9f * h / 1.3f)
    // v0.4.3 树体精灵缓存(同种子同形制复用,像素不变,批次大降)
    val key = "t2|$seed|${(h * 20).toInt()}|$pine|${canopy.hashCode()}|$winterTrees|" +
        "${(ambient * 20).toInt()}|${(s * 2).toInt()}|${azimuthDeg.toInt()}|${(pitch * 20).toInt()}"
    sprite(key, x, y, x + y + 0.02f) { treeBody(x, y, h, pine, seed, canopy) }
}

private fun Iso.treeBody(x: Float, y: Float, h: Float, pine: Boolean, seed: Int, canopy: Color) {
    for (i in 0 until 3) {
        val z0 = i * h * 0.18f; val rad = 0.062f - i * 0.013f // 细棕杆
        for (k in 0 until 6) {
            val a1 = k / 6f * 2f * PI.toFloat(); val a2 = (k + 1) / 6f * 2f * PI.toFloat()
            poly(listOf(
                V3(x + cos(a1) * rad, y + sin(a1) * rad, z0),
                V3(x + cos(a2) * rad, y + sin(a2) * rad, z0),
                V3(x + cos(a2) * (rad - 0.02f), y + sin(a2) * (rad - 0.02f), z0 + h * 0.18f),
                V3(x + cos(a1) * (rad - 0.02f), y + sin(a1) * (rad - 0.02f), z0 + h * 0.18f)),
                rgb(128, 92, 60))
        }
    }
    for (sd in listOf(-1f, 1f)) line(V3(x, y, h * 0.42f), V3(x + sd * h * 0.20f, y + 0.05f, h * 0.66f),
        rgb(122, 88, 58), 2.2f, depth = x + y + 0.02f)
    if (winterTrees && !pine) { // v0.4.2 冬日落叶：枯枝分叉+枝头残雪，无绿冠
        for (k in 0 until 7) {
            val a = k * 0.9f + seed % 5 * 0.3f
            val ex = x + cos(a) * h * 0.30f; val ey = y + sin(a) * h * 0.16f
            line(V3(x, y, h * 0.50f), V3(ex, ey, h * (0.78f + (k % 3) * 0.10f)),
                rgb(118, 86, 56), 1.7f, depth = x + y + 0.02f)
            line(V3(ex, ey, h * (0.78f + (k % 3) * 0.10f)),
                V3(ex + cos(a) * h * 0.12f, ey, h * (0.92f + (k % 3) * 0.08f)),
                rgb(118, 86, 56), 1.1f, depth = x + y + 0.02f)
            // v0.4.4 冬树残冠: 枯黄叶团+雪团,枝头不再光杆黑叉
            dot(V3(ex, ey, h * (0.80f + (k % 3) * 0.10f)), 13f, 8f,
                Color(0.62f, 0.52f, 0.34f, 0.55f), depth = x + y + 0.025f)
            dot(V3(ex, ey, h * (0.84f + (k % 3) * 0.10f)), 9f, 4.5f,
                rgb(240, 242, 238), depth = x + y + 0.03f)
        }
        return
    }
    if (pine) {
        for (i in 0 until 4) {
            val z0 = h * 0.42f + i * h * 0.17f; val rad = h * 0.34f * (1 - i * 0.20f)
            for (k in 0 until 8) {
                val a1 = k / 8f * 2f * PI.toFloat(); val a2 = (k + 1) / 8f * 2f * PI.toFloat()
                poly(listOf(
                    V3(x + cos(a1) * rad, y + sin(a1) * rad, z0),
                    V3(x + cos(a2) * rad, y + sin(a2) * rad, z0),
                    V3(x, y, z0 + h * 0.30f)), shade(canopy, 0.8f))
            }
        }
        if (winterTrees) for (i in 0 until 3) // v0.4.2 松雪压枝
            dot(V3(x, y, h * (0.62f + i * 0.17f)), 9f - i * 2f, 4f, rgb(240, 242, 240),
                depth = x + y + 0.03f)
    } else {
        val cz = h * 0.78f; val rr = h * 0.34f
        val rings = listOf(-0.75f to 0.55f, -0.35f to 0.88f, 0.1f to 1.0f, 0.55f to 0.82f, 0.9f to 0.45f)
        var prev: List<V3>? = null
        for ((lz, lr) in rings) {
            val ring = (0 until 9).map { k ->
                val a = k / 9f * 2f * PI.toFloat() + lz
                V3(x + cos(a) * rr * lr, y + sin(a) * rr * lr, cz + lz * rr)
            }
            prev?.let { pv ->
                for (k in 0 until 9) poly(listOf(pv[k], pv[(k + 1) % 9], ring[(k + 1) % 9], ring[k]),
                    shade(canopy, 0.9f + SceneDynamics.hash01(seed + k) * 0.25f))
            }
            prev = ring
        }
        prev?.let { pv ->
            for (k in 0 until 9) poly(listOf(pv[k], pv[(k + 1) % 9], V3(x, y, cz + rr * 1.05f)),
                shade(canopy, 1.12f))
        }
    }
}

private fun Iso.person(agent: Crowd.Agent, wx: Float, wy: Float, tSec: Float, facing: Float, highlight: Boolean, speedMs: Float = 1.17f) {
    dynamicMark = true // fix-0827: 人物全图元动态, 不进静态带位图
    // v0.4.3 人物精灵缓存: 动作相位量化1/8s,同相位帧整人一次贴图(不砍骨骼细节)
    val genes0 = WorldGen.genes(agent.seed, agent.stage)
    val scale0 = agent.stage.heightScale * genes0.heightScale * 0.60f
    val savedLift = zLift; zLift = 0f // 金圈/扬尘/影子贴地,不随飞行抬升
    if (highlight) dot(V3(wx, wy, 0.025f), 20f, 9f, Color(0.92f, 0.76f, 0.42f, 0.50f), depth = wx + wy + 0.35f)
    if (speedMs > 2f && agent.action == Crowd.CrowdAction.WALK) {
        val nDust = minOf(10, (com.wanshi.game.PathSpeed.dustPerSec(speedMs.toDouble()) / 6f).toInt())
        for (k in 0 until nDust) {
            val fr = ((tSec * 2.2f + k * 0.37f + agent.phase) % 1f)
            dot(V3(wx - 0.10f - fr * 0.35f, wy + 0.08f + fr * 0.12f, 0.03f + fr * 0.16f),
                7f + fr * 15f, 5f + fr * 9f,
                Color(0.78f, 0.70f, 0.58f, 0.30f * (1f - fr)), depth = wx + wy + 0.005f)
        }
    }
    shadowEllipse(wx, wy, 23f * scale0, 10f * scale0, dynamic = true)
    zLift = savedLift
    val tBucket = kotlin.math.floor(tSec * 8f).toInt()
    // 相位桶按步态周期取模(8相位循环复用,不随时间无限生成位图)
    val stepHz0 = com.wanshi.game.PathSpeed.stepFreqHz(speedMs.toDouble()).toFloat()
    val phaseBucket = if (agent.action == Crowd.CrowdAction.WALK)
        ((tSec * stepHz0 * 4f).toInt() % 8 + 8) % 8
        else ((tSec * 2f).toInt() % 16 + 16) % 16
    val key = "p2|${agent.seed}|${agent.stage}|${agent.role}|${agent.action}|${agent.eventTag}|" +
        "${if (facing >= 0) 1 else -1}|$phaseBucket|${(speedMs * 4).toInt()}|${agent.hasBaby}|" +
        "${(agent.bodyWidth * 20).toInt()}|${(ambient * 20).toInt()}|${(s * 2).toInt()}|" +
        "${azimuthDeg.toInt()}|${(pitch * 20).toInt()}"
    sprite(key, wx, wy, wx + wy + 0.05f) {
        figCx = wx; figCy = wy; figK = 1.55f; figKz = 1.30f
        personBody(agent, wx, wy, tBucket / 8f, facing, speedMs)
        figK = 1f; figKz = 1f
    }
    dynamicMark = false
}

private fun Iso.personBody(agent: Crowd.Agent, wx: Float, wy: Float, tSec: Float, facing: Float, speedMs: Float = 1.17f) {
    val genes = WorldGen.genes(agent.seed, agent.stage)
    val scale = agent.stage.heightScale * genes.heightScale * 0.60f // v0.4.0 尺度锚: 成人高约0.65u=1.7m,1u=2.62m
    val hh = 1.02f * scale
    // fix-1404/L27: 礼服色唯一口径 CeremonyColors, 与真3D/Procedural 同值。
    // HEAD Iso 无 ClothingTier 分档段 (原包上下文含 cloth 已过期), 不顺带引入。
    val ceremonyRobe = com.wanshi.game.cloth.CeremonyColors.robeArgb(agent.eventTag)
    val robeBase = if (ceremonyRobe != null) argb(ceremonyRobe)
        else argb(agent.role.robeArgb)
    val robe = shade(robeBase, genes.robeShade)
    val trim = argb(com.wanshi.game.cloth.CeremonyColors.trimArgb(agent.eventTag)
        ?: agent.role.trimArgb)
    val skin = argb(genes.skinArgb)
    if (agent.action == Crowd.CrowdAction.LIE) {
        box(wx - 0.42f, wy - 0.16f, 0f, 0.84f, 0.34f, 0.14f, rgb(138, 122, 90))
        box(wx - 0.30f, wy - 0.14f, 0.12f, 0.62f, 0.30f, 0.12f, rgb(90, 106, 114))
        dot(V3(wx - 0.40f, wy, 0.20f), 9f, 9f, skin, depth = wx + wy + 0.06f)
        return
    }
    // 步频匹配速度（防滑步）：步频=步幅公式，周期=2步
    val stepHz = com.wanshi.game.PathSpeed.stepFreqHz(speedMs.toDouble()).toFloat()
    val phase = tSec * 3.14159f * stepHz + agent.phase * 10f
    val walking = agent.action == Crowd.CrowdAction.WALK
    val sw = sin(phase) * if (walking) 0.15f else 0.02f
    val bob = if (walking) kotlin.math.abs(sin(phase)) * 0.03f else 0.006f * sin(phase * 0.7f)
    val hipz = hh * 0.48f + bob
    val lean = (if (agent.action == Crowd.CrowdAction.LABOR) 0.10f else 0.03f) +
        agent.stage.stoop * 0.12f
    val trousers = shade(robe, 0.62f)
    for ((sd, off) in listOf(-1f to sw, 1f to -sw)) {
        val lx = wx + sd * 0.07f * scale; val ly = wy + sd * 0.015f
        val kx = lx + off * facing * 0.45f; val ky = ly + off * 0.25f; val kz = hipz * 0.55f
        val fx = lx + off * facing * 0.95f; val fy = ly + off * 0.5f
        poly(listOf(V3(lx - 0.055f, ly, hipz), V3(lx + 0.055f, ly, hipz),
            V3(kx + 0.05f, ky, kz), V3(kx - 0.05f, ky, kz)), trousers, depth = wx + wy + 0.01f)
        poly(listOf(V3(kx - 0.05f, ky, kz), V3(kx + 0.05f, ky, kz),
            V3(fx + 0.042f, fy, 0.09f), V3(fx - 0.042f, fy, 0.09f)),
            shade(trousers, 0.92f), depth = wx + wy + 0.011f)
        box(fx - 0.038f, fy - 0.015f, 0f, 0.076f, 0.145f, 0.045f, rgb(48, 44, 48), depth = wx + wy + 0.012f)
        poly(listOf(V3(fx - 0.038f, fy + 0.13f, 0.015f), V3(fx + 0.038f, fy + 0.13f, 0.015f),
            V3(fx, fy + 0.175f, 0.075f)), rgb(48, 44, 48), depth = wx + wy + 0.013f)
    }
    fun ring(cx: Float, cy: Float, z: Float, rad: Float) = (0 until 8).map { k ->
        val a = k / 8f * 2f * PI.toFloat() + 0.39f
        V3(cx + cos(a) * rad, cy + sin(a) * rad * 0.92f, z)
    }
    val skirt = agent.role == Crowd.Role.WOMAN
    val hemR = (if (skirt) 0.21f else 0.175f) * scale * agent.bodyWidth
    val waistR = 0.12f * scale * agent.bodyWidth
    val hemz = hh * 0.24f + bob; val waistz = hipz + 0.07f
    val hem = ring(wx, wy, hemz, hemR)
    val waist = ring(wx + lean * facing * 0.4f, wy, waistz, waistR)
    for (k in 0 until 8) poly(listOf(hem[k], hem[(k + 1) % 8], waist[(k + 1) % 8], waist[k]), robe, depth = wx + wy + 0.02f)
    val hem2 = ring(wx, wy, hemz + 0.05f, hemR * 0.985f)
    for (k in 0 until 8) poly(listOf(hem[k], hem[(k + 1) % 8], hem2[(k + 1) % 8], hem2[k]), trim, depth = wx + wy + 0.025f)
    for (k in 0 until 8) line(hem[k], waist[k], shade(robe, 0.80f), 1.3f, depth = wx + wy + 0.026f)
    val shz = hh * 0.82f + bob; val shR = 0.14f * scale * agent.bodyWidth
    val sx = wx + lean * facing
    val chest = ring(wx + lean * facing * 0.7f, wy, waistz + 0.10f, waistR * 1.04f)
    val sh = ring(sx, wy, shz, shR)
    for (k in 0 until 8) poly(listOf(chest[k], chest[(k + 1) % 8], sh[(k + 1) % 8], sh[k]), robe, depth = wx + wy + 0.03f)
    val belt1 = ring(wx + lean * facing * 0.55f, wy, waistz + 0.02f, waistR * 1.08f)
    val belt2 = ring(wx + lean * facing * 0.6f, wy, waistz + 0.105f, waistR * 1.07f)
    for (k in 0 until 8) poly(listOf(belt1[k], belt1[(k + 1) % 8], belt2[(k + 1) % 8], belt2[k]), trim, depth = wx + wy + 0.035f)
    val beltX = wx + lean * facing * 0.6f
    box(beltX - 0.035f, wy + waistR * 0.95f, waistz + 0.03f, 0.07f, 0.04f, 0.07f,
        shade(trim, 0.9f), depth = wx + wy + 0.09f)
    line(V3(beltX, wy + waistR * 1.02f, waistz + 0.03f),
        V3(beltX + 0.03f, wy + waistR * 1.05f, waistz - 0.14f), trim, 2f, depth = wx + wy + 0.09f)
    line(V3(beltX, wy + waistR * 0.98f, waistz + 0.10f),
        V3(wx, wy + hemR * 0.9f, hemz + 0.06f), shade(robe, 0.78f), 1.6f, depth = wx + wy + 0.028f)
    line(V3(sx - 0.065f, wy + shR * 0.86f, shz - 0.01f),
        V3(wx + lean * facing * 0.6f, wy + waistR, waistz + 0.12f), trim, 2.4f, depth = wx + wy + 0.09f)
    line(V3(sx + 0.065f, wy + shR * 0.86f, shz - 0.01f),
        V3(wx + lean * facing * 0.6f, wy + waistR, waistz + 0.12f), trim, 2.4f, depth = wx + wy + 0.09f)
    for (sd in listOf(-1f, 1f)) {
        val asw = if (walking) -sw * sd else if (agent.action == Crowd.CrowdAction.LABOR) 0.20f
            else 0.05f * sin(phase + sd)
        val shx = sx + sd * shR * 0.95f
        var elx = shx + asw * facing * 0.55f; val ely = wy + sd * 0.10f
        var elz = shz - 0.26f * scale
        if (agent.action == Crowd.CrowdAction.LABOR) { elz = shz - 0.32f * scale; elx += 0.13f * facing }
        if (agent.action == Crowd.CrowdAction.TALK && sd == 1f) { elz = shz - 0.15f * scale; elx += 0.11f * facing }
        val top = (0 until 6).map { k ->
            val a = k / 6f * 2f * PI.toFloat()
            V3(shx + cos(a) * 0.068f * scale, wy + sin(a) * 0.068f * scale, shz - 0.02f)
        }
        val bot = (0 until 6).map { k ->
            val a = k / 6f * 2f * PI.toFloat()
            V3(elx + cos(a) * 0.105f * scale, ely + sin(a) * 0.105f * scale, elz)
        }
        for (k in 0 until 6) poly(listOf(top[k], top[(k + 1) % 6], bot[(k + 1) % 6], bot[k]), robe, depth = wx + wy + 0.04f)
        val bot2 = (0 until 6).map { k ->
            val a = k / 6f * 2f * PI.toFloat()
            V3(elx + cos(a) * 0.108f * scale, ely + sin(a) * 0.108f * scale, elz + 0.045f)
        }
        for (k in 0 until 6) poly(listOf(bot[k], bot[(k + 1) % 6], bot2[(k + 1) % 6], bot2[k]), trim, depth = wx + wy + 0.045f)
        val hx2 = elx + asw * facing * 0.30f + sd * 0.02f
        val hy2 = ely + 0.03f; val hz2 = elz - 0.13f * scale
        poly(listOf(V3(elx - 0.04f, ely, elz), V3(elx + 0.04f, ely, elz),
            V3(hx2 + 0.032f, hy2, hz2 + 0.05f), V3(hx2 - 0.032f, hy2, hz2 + 0.05f)),
            shade(robe, 0.94f), depth = wx + wy + 0.05f)
        box(hx2 - 0.032f, hy2 - 0.015f, hz2 - 0.045f, 0.064f, 0.05f, 0.095f, skin, depth = wx + wy + 0.08f)
        box(hx2 + sd * 0.032f - 0.012f, hy2 + 0.01f, hz2 - 0.01f, 0.024f, 0.03f, 0.05f,
            shade(skin, 0.94f), depth = wx + wy + 0.081f)
    }
    if (agent.hasBaby) {
        dot(V3(sx + facing * 0.12f, wy + 0.10f, shz - 0.18f), 10f, 8f, rgb(240, 217, 208), depth = wx + wy + 0.09f)
        dot(V3(sx + facing * 0.16f, wy + 0.12f, shz - 0.08f), 5f, 5f, skin, depth = wx + wy + 0.095f)
    }
    val hz = hh * 0.935f + bob; val hr = 0.115f * scale
    val hx = sx + lean * facing * 0.3f
    box(hx - 0.035f, wy - 0.03f, shz - 0.01f, 0.07f, 0.06f, 0.09f, shade(skin, 0.92f), depth = wx + wy + 0.055f)
    val rings = listOf(-0.85f to 0.5f, -0.4f to 0.88f, 0.1f to 1.0f, 0.55f to 0.86f, 0.9f to 0.5f)
    var prev: List<V3>? = null
    for ((lz, lr) in rings) {
        val ringp = (0 until 10).map { k ->
            val a = k / 10f * 2f * PI.toFloat()
            V3(hx + cos(a) * hr * lr * genes.faceWidth, wy + sin(a) * hr * lr, hz + lz * hr)
        }
        prev?.let { pv ->
            for (k in 0 until 10) poly(listOf(pv[k], pv[(k + 1) % 10], ringp[(k + 1) % 10], ringp[k]),
                skin, depth = wx + wy + 0.06f)
        }
        prev = ringp
    }
    prev?.let { pv ->
        for (k in 0 until 10) poly(listOf(pv[k], pv[(k + 1) % 10], V3(hx, wy, hz + hr * 1.05f)),
            skin, depth = wx + wy + 0.06f)
    }
    for (sd in listOf(-1f, 1f)) {
        dot(V3(hx + sd * hr * 0.36f * genes.eyeSpacing, wy + hr * 0.94f, hz + hr * 0.02f),
            1.9f * scale, 2.3f * scale, rgb(34, 30, 28), depth = wx + wy + 0.10f)
        line(V3(hx + sd * hr * 0.58f, wy + hr * 0.90f, hz + hr * 0.34f),
            V3(hx + sd * hr * 0.16f, wy + hr * 0.97f, hz + hr * 0.30f),
            rgb(40, 36, 34), 1.8f, depth = wx + wy + 0.10f)
    }
    line(V3(hx, wy + hr * 0.99f, hz - hr * 0.05f), V3(hx, wy + hr, hz - hr * 0.30f),
        shade(skin, 0.82f), 1.6f, depth = wx + wy + 0.10f)
    line(V3(hx - hr * 0.22f, wy + hr * 0.92f, hz - hr * 0.55f),
        V3(hx + hr * 0.22f, wy + hr * 0.92f, hz - hr * 0.55f),
        rgb(150, 90, 80), 1.8f, depth = wx + wy + 0.10f)
    val hair = argb(agent.stage.hairArgb)
    if (genes.beard) {
        for (k in 0 until 5) {
            val a = (PI * (0.15 + 0.7 * k / 4)).toFloat()
            val bx = hx + cos(a) * hr * 0.8f; val by = wy + sin(a) * hr * 0.8f
            poly(listOf(V3(bx - 0.03f, by, hz - hr * 0.5f), V3(bx + 0.03f, by, hz - hr * 0.5f),
                V3(bx, by + 0.02f, hz - hr * 1.9f)), argb(genes.hairArgb), depth = wx + wy + 0.07f)
        }
    }
    when (agent.role.hat) {
        "斗笠" -> {
            for (k in 0 until 12) {
                val a1 = k / 12f * 2f * PI.toFloat(); val a2 = (k + 1) / 12f * 2f * PI.toFloat()
                poly(listOf(
                    V3(hx + cos(a1) * hr * 1.05f, wy + sin(a1) * hr * 1.05f, hz + hr * 0.55f),
                    V3(hx + cos(a2) * hr * 1.05f, wy + sin(a2) * hr * 1.05f, hz + hr * 0.55f),
                    V3(hx, wy, hz + hr * 1.25f)), rgb(201, 168, 90), depth = wx + wy + 0.07f)
            }
        }
        "官帽" -> {
            box(hx - hr * 0.78f, wy - hr * 0.66f, hz + hr * 0.35f, hr * 1.56f, hr * 1.32f, hr * 0.8f, rgb(52, 54, 62))
            box(hx - hr * 1.05f, wy - hr * 0.15f, hz + hr * 0.72f, hr * 2.1f, hr * 0.3f, hr * 0.13f, rgb(52, 54, 62))
        }
        "儒巾", "幞头" -> {
            for (k in 0 until 10) {
                val a1 = k / 10f * 2f * PI.toFloat(); val a2 = (k + 1) / 10f * 2f * PI.toFloat()
                poly(listOf(
                    V3(hx + cos(a1) * hr * 0.95f, wy + sin(a1) * hr * 0.95f, hz + hr * 0.3f),
                    V3(hx + cos(a2) * hr * 0.95f, wy + sin(a2) * hr * 0.95f, hz + hr * 0.3f),
                    V3(hx, wy, hz + hr * 1.35f)), rgb(58, 69, 80), depth = wx + wy + 0.07f)
            }
        }
        "总角" -> {
            for (sd in listOf(-1f, 1f)) dot(V3(hx + sd * hr * 0.85f, wy, hz + hr * 0.95f),
                7f * scale, 7f * scale, hair, depth = wx + wy + 0.07f)
            hairCap(hx, wy, hz, hr, hair, wx + wy)
        }
        "光头" -> {}
        else -> {
            hairCap(hx, wy, hz, hr, hair, wx + wy)
            dot(V3(hx, wy, hz + hr * 1.24f), 4.2f * scale, 4.2f * scale, hair, depth = wx + wy + 0.07f)
            line(V3(hx - hr * 0.9f, wy, hz + hr * 1.34f), V3(hx + hr * 1.1f, wy, hz + hr * 1.5f),
                rgb(216, 184, 120), 2f, depth = wx + wy + 0.09f)
        }
    }
    if (agent.stage == Crowd.LifeStage.OLD) {
        line(V3(wx + 0.22f * facing, wy + 0.08f, hh * 0.55f), V3(wx + 0.30f * facing, wy + 0.10f, 0f),
            rgb(106, 74, 50), 2.4f, depth = wx + wy + 0.08f)
    }
}

private fun Iso.hairCap(hx: Float, wy: Float, hz: Float, hr: Float, hair: Color, depthBase: Float) {
    for (k in 0 until 10) {
        val a1 = k / 10f * 2f * PI.toFloat(); val a2 = (k + 1) / 10f * 2f * PI.toFloat()
        poly(listOf(
            V3(hx + cos(a1) * hr * 1.03f, wy + sin(a1) * hr * 1.03f, hz + hr * 0.42f),
            V3(hx + cos(a2) * hr * 1.03f, wy + sin(a2) * hr * 1.03f, hz + hr * 0.42f),
            V3(hx, wy, hz + hr * 1.18f)), hair, depth = depthBase + 0.065f)
    }
}

/** 野兽低多边形：四足兽身/头/耳/尾/腿，候鸟双翼，水生涟漪。体型随年龄。 */
private fun Iso.animal(a: Ecology.AnimalAgent, x: Float, y: Float, tSec: Float, pose: EcoBehavior.Pose? = null) {
    dynamicMark = true // fix-0827: 动物动态, 不进静态带位图
    val body = argb(a.def.bodyArgb)
    val sc = a.scale
    when (a.def.trophic) {
        Ecology.Trophic.AQUATIC -> {
            val r = (0.16f + 0.10f * sin(tSec * 1.6f + a.seed % 7)) * sc + 0.12f
            dot(V3(x, y, 0.035f), r * 46f, r * 20f, rgb(210, 232, 242).copy(alpha = 0.55f),
                depth = x + y, layer = 4) // 涟漪半径随tSec呼吸+随体移动,同dynamic影走动态层防静态吞/烤死
            box(x - 0.16f * sc, y - 0.05f * sc, 0.02f, 0.34f * sc, 0.10f * sc, 0.05f, body,
                depth = x + y + 0.01f)
        }
        Ecology.Trophic.AVIAN -> {
            val z = 2.6f + 0.35f * sin(tSec * 0.7f + a.seed % 11)
            val flap = sin(tSec * 5f + a.seed % 5) * 0.22f
            shadowEllipse(x, y, 13f * sc, 6f * sc, dynamic = true)
            box(x - 0.20f * sc, y - 0.06f * sc, z, 0.42f * sc, 0.13f * sc, 0.10f * sc, body)
            for (sd in listOf(-1f, 1f)) poly(listOf(
                V3(x, y, z + 0.06f), V3(x - 0.08f * sc, y + sd * 0.55f * sc, z + flap),
                V3(x + 0.16f * sc, y + sd * 0.5f * sc, z + flap * 0.7f)), shade(body, 0.9f))
            line(V3(x + 0.22f * sc, y, z + 0.04f), V3(x + 0.38f * sc, y, z + 0.02f),
                rgb(216, 160, 60), 2.4f, depth = x + y + 2f)
        }
        else -> {
            val legSwing = sin(tSec * (2.6f + (pose?.speedMult ?: 0f) * 2.2f) + a.seed % 9) *
                0.05f * (0.4f + (pose?.speedMult ?: 0.4f))
            shadowEllipse(x, y, 17f * sc, 8f * sc, dynamic = true)
            val bh = 0.30f * sc + 0.10f
            box(x - 0.30f * sc, y - 0.13f * sc, bh, 0.62f * sc, 0.27f * sc, 0.30f * sc, body)
            // v0.4.2 头部下探: 觅食啄食/饮水低头/育幼护崽
            val dip = (pose?.headDip ?: 0f) * 0.30f * sc
            box(x + 0.30f * sc + dip * 0.4f, y - 0.10f * sc, bh + 0.16f * sc - dip, 0.24f * sc, 0.20f * sc,
                0.22f * sc, shade(body, 1.06f))
            if (pose?.withJuvenile == true) { // 育幼: 幼崽贴身小个体
                box(x - 0.05f * sc, y + 0.22f * sc, bh * 0.45f, 0.34f * sc, 0.16f * sc,
                    0.18f * sc, shade(body, 1.12f), depth = x + y + 0.03f)
                box(x + 0.28f * sc, y + 0.24f * sc, bh * 0.45f + 0.10f * sc, 0.14f * sc,
                    0.12f * sc, 0.13f * sc, shade(body, 1.16f), depth = x + y + 0.035f)
            }
            for (sd in listOf(-1f, 1f)) {
                box(x + 0.34f * sc, y + sd * 0.10f * sc - 0.03f, bh + 0.38f * sc,
                    0.07f, 0.06f, 0.14f * sc, shade(body, 0.85f))
                line(V3(x - 0.32f * sc, y, bh + 0.24f * sc),
                    V3(x - 0.50f * sc, y + sd * 0.04f, bh + 0.02f), shade(body, 0.8f),
                    2.6f, depth = x + y + 0.05f)
            }
            for ((lx, ly) in listOf(-0.24f to -0.09f, -0.24f to 0.09f, 0.20f to -0.09f, 0.20f to 0.09f))
                line(V3(x + lx * sc, y + ly * sc, bh),
                    V3(x + lx * sc + legSwing * if (lx < 0) 1f else -1f, y + ly * sc, 0f),
                    shade(body, 0.78f), 2.8f, depth = x + y + 0.04f)
        }
    }
    dynamicMark = false
}

@Composable
fun IsoProceduralScene(
    state: GameState, tSec: Float, modifier: Modifier = Modifier,
    crowdTier: Int = 3, highlightSeed: Int? = null,
    onCrowdTap: (Crowd.Agent) -> Unit = {},
    playerAgent: Crowd.Agent? = null, playerX: Float = 0.46f, playerY: Float = 0.86f,
    playerFacing: Float = 1f,
    onGroundTap: ((Float, Float) -> Unit)? = null,
    pathIso: List<Pair<Float, Float>> = emptyList(),
    playerSpeedMs: Float = 0f,
    camZoom: Float = 1f,
    camPanX: Float = 0f, camPanY: Float = 0f,
    camAzimuthDeg: Float = 0f, camPitch: Float = 0.5f, // v0.4.3 旋转方位角/俯角
    playerAltM: Float = 0f,
    onTransform: ((Float, Float, Float, Float) -> Unit)? = null,
    hudPanelOpen: Boolean = false
) {
    val agents = remember(state.location, state.year, state.month, state.day, state.hour, crowdTier) {
        Crowd.agents(state, crowdTier)
    }
    // L1 正式村组装（77户+8公共+960亩田条）：种子由世界+地点派生，同村恒定。
    val l1Seed = remember(state.location, state.name, state.lifeNumber) {
        (WorldGen.worldSeed(state.name + state.lifeNumber) xor state.location.hashCode())
            .let { ((it % 100000) + 100000) % 100000 + 1 }
    }
    val l1Assembly = remember(l1Seed) { SettlementGen.L1.assembly(l1Seed) }
    val l1Street = remember(l1Seed) { SettlementGen.L1.streetIso(l1Seed) }
    // v0.4.0 性能: 生态/聚落/田条按天 remember，不再每帧重算（内容不变）
    val ecoDayKey = Relationships.absoluteDay(state)
    val ecoSeedKey = WorldGen.worldSeed(state.name + state.lifeNumber)
    val ecoSettlement = remember(state.location, ecoSeedKey, ecoDayKey) {
        Ecology.settlement(state.location, ecoSeedKey, ecoDayKey, Crowd.prosperity(state.location, 12, false))
    }
    val ecoFlora = remember(state.location, ecoSeedKey, ecoDayKey) {
        Ecology.plants(state.location, ecoSeedKey, ecoDayKey, ecoSettlement.plots)
    }
    val ecoAnimals = remember(state.location, ecoSeedKey, ecoDayKey) {
        Ecology.animalAgents(state.location, ecoSeedKey, ecoDayKey)
    }
    val l1Farmland = remember { SettlementGen.L1.farmlandStrips() }
    val camWx = 1.4f + playerX * 33f + camPanX
    val camWy = 3.8f + (playerY - 0.58f) * 57f + camPanY
    // 紧急整改C(触摸误触): 旧版 detectTransformGestures + detectTapGestures 两个
    // pointerInput 并行, tap 检测器在 Main pass 先于 transform 收到事件, 且每个
    // PointerEvent 的 change 都是新对象, 它永远看不到 transform 在上一事件的
    // consume —— 拖动/捏合松手即误触发点地移动/点人。现合并为单一手势状态机:
    // 位移超 touchSlop 或出现第二指即判定为拖动/缩放, 松手绝不触发 tap;
    // tap 还须时长<=500ms、单指、未被 HUD 消费、不在 HUD 排除区内。
    // pointerInput(Unit) + rememberUpdatedState: 旧版以 (agents, camWx, camWy)
    // 为 key, 玩家走动时 cam 每帧变化会不断重启检测器丢手势。
    val agentsState = rememberUpdatedState(agents)
    val camWxState = rememberUpdatedState(camWx)
    val camWyState = rememberUpdatedState(camWy)
    val camZoomState = rememberUpdatedState(camZoom)
    val camAzimuthState = rememberUpdatedState(camAzimuthDeg)
    val camPitchState = rememberUpdatedState(camPitch)
    val tSecState = rememberUpdatedState(tSec)
    val onCrowdTapState = rememberUpdatedState(onCrowdTap)
    val onGroundTapState = rememberUpdatedState(onGroundTap)
    val onTransformState = rememberUpdatedState(onTransform)
    val hudPanelOpenState = rememberUpdatedState(hudPanelOpen)
    Canvas(modifier.pointerInput(Unit) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // down 已被 HUD(摇杆/按钮/面板屏障)消费: 整段手势不属于场景,
            // 只等全部手指抬起, 不平移相机也不触发 tap。
            var hudTouched = down.isConsumed
            var maxPointers = 1
            var dragging = false
            var maxDisplacement = 0f
            var upChange: PointerInputChange? = null
            while (true) {
                val event = awaitPointerEvent()
                // 任一指的事件已被 HUD 消费(如第二指落在摇杆/按钮上):
                // 立即放弃本手势的相机变换与 tap, 触摸归 HUD 独占。
                if (event.changes.any { it.isConsumed }) hudTouched = true
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size > maxPointers) maxPointers = pressed.size
                if (!hudTouched && pressed.isNotEmpty()) {
                    if (pressed.size == 1) {
                        val d = (pressed[0].position - down.position).getDistance()
                        if (d > maxDisplacement) maxDisplacement = d
                    }
                    // 超过 slop 的单指拖动或任意多指 = 相机手势, 此后松手不算 tap。
                    if (pressed.size >= 2 || maxDisplacement > touchSlop) dragging = true
                    if (dragging && onTransformState.value != null) {
                        // 只用上一事件也在按下的指算增量: 第二指落下/一指抬起时
                        // 质心不跳变, 缩放/旋转不突跳。
                        val active = event.changes.filter { it.pressed && it.previousPressed }
                        if (active.isNotEmpty()) {
                            var cx = 0f; var cy = 0f; var pcx = 0f; var pcy = 0f
                            for (c in active) {
                                cx += c.position.x; cy += c.position.y
                                pcx += c.previousPosition.x; pcy += c.previousPosition.y
                            }
                            val n = active.size.toFloat()
                            cx /= n; cy /= n; pcx /= n; pcy /= n
                            var zoomChange = 1f
                            var rotation = 0f
                            if (active.size >= 2) {
                                var dist = 0f; var prevDist = 0f
                                for (c in active) {
                                    dist += (c.position - Offset(cx, cy)).getDistance()
                                    prevDist += (c.previousPosition - Offset(pcx, pcy)).getDistance()
                                }
                                if (prevDist > 1f && dist > 1f) zoomChange = dist / prevDist
                                val v = active[0].position - active[1].position
                                val pv = active[0].previousPosition - active[1].previousPosition
                                if (v.getDistance() > 1f && pv.getDistance() > 1f) {
                                    var deg = (atan2(v.y, v.x) - atan2(pv.y, pv.x)) *
                                        180f / PI.toFloat()
                                    if (deg > 180f) deg -= 360f
                                    if (deg < -180f) deg += 360f
                                    rotation = deg // 双指旋转=方位角(顺时针为正, 同旧版)
                                }
                            }
                            onTransformState.value?.invoke(
                                zoomChange, cx - pcx, cy - pcy, rotation)
                        }
                        event.changes.forEach { it.consume() }
                    }
                }
                if (pressed.isEmpty()) {
                    upChange = event.changes.firstOrNull {
                        it.id == down.id && (!it.pressed && it.previousPressed)
                    } ?: event.changes.firstOrNull { (!it.pressed && it.previousPressed) }
                    break
                }
            }
            val up = upChange
            val tapDurationMs = if (up != null) up.uptimeMillis - down.uptimeMillis else Long.MAX_VALUE
            // HUD 排除区兜底(判定纯逻辑见 TouchZones, 有单测): 仅主场景
            // (有寻路/相机回调)启用, 嵌入式小场景(地图/战斗页)不受影响。
            // 收口补强: 落点与抬手点都查(旧版只查抬手点, HUD 区按下微滑出
            // 区外松手仍会点地); 系统 CANCEL 不算抬手(旧版 changedToUpOrCanceled
            // 会把来电/手势导航打断误判成 tap)。
            val mainScene = onGroundTapState.value != null ||
                onTransformState.value != null
            val cw = size.width.toFloat(); val ch = size.height.toFloat()
            val downInHudZone = mainScene && TouchZones.inHudExclusionZone(
                down.position.x, down.position.y, cw, ch, density)
            val upInHudZone = mainScene && up != null && TouchZones.inHudExclusionZone(
                up.position.x, up.position.y, cw, ch, density)
            // 面板/菜单展开时右上展开区(贴竖排小条左侧约360dp宽)内的 tap
            // 归面板按钮, 场景不得当点外关闭: 屏障消费与场景手势同事件竞态时兜底。
            // 右上 430x340dp 是竖排+展开面板/菜单的 HUD 领地, 无条件不算场景 tap:
            // 开面板的那次 tap 与场景手势同事件竞态, hudPanelOpen 状态还没来得及
            // 更新(rememberUpdatedState 要等重组), 只靠它判断会把刚打开的面板关掉。
            val inOpenPanel = up != null &&
                up.position.x > cw - 430f * density && up.position.y < 340f * density
            if (up != null && TouchZones.isSceneTap(
                    hudTouched = hudTouched, dragging = dragging,
                    maxPointers = maxPointers, maxDisplacementPx = maxDisplacement,
                    touchSlopPx = touchSlop, durationMs = tapDurationMs,
                    upCanceled = !up.changedToUp(), upConsumed = up.isConsumed,
                    downInHudZone = downInHudZone, upInHudZone = upInHudZone || inOpenPanel,
                    upInBounds = up.position.x in 0f..cw && up.position.y in 0f..ch)
            ) {
                up.consume()
                val tap = up.position
                val curCamWx = camWxState.value; val curCamWy = camWyState.value
                val curPitch = camPitchState.value; val curAzimuth = camAzimuthState.value
                val iso = Iso(size.width.toFloat(), size.height.toFloat(), 1f, curCamWx, curCamWy,
                    zoom = camZoomState.value, azimuthDeg = curAzimuth, pitch = curPitch)
                val hit = agentsState.value.minByOrNull { a ->
                    val pos = Crowd.posAt(a, tSecState.value)
                    val o = iso.p(V3(1.4f + pos.x * 33f, 3.8f + (pos.y - 0.58f) * 57f, 0.5f))
                    val dx = o.x - tap.x; val dy = o.y - tap.y
                    dx * dx + dy * dy
                }
                var crowdHit = false
                if (hit != null) {
                    val pos = Crowd.posAt(hit, tSecState.value)
                    val o = iso.p(V3(1.4f + pos.x * 33f, 3.8f + (pos.y - 0.58f) * 57f, 0.5f))
                    val dx = o.x - tap.x; val dy = o.y - tap.y
                    val npcR = Controls.npcTapRadiusPx(iso.s, density)
                    if (dx * dx + dy * dy < npcR * npcR) {
                        onCrowdTapState.value(hit); crowdHit = true
                    }
                }
                // 点地寻路：逆等距投影 屏幕→世界→归一化
                if (!crowdHit) onGroundTapState.value?.let { groundTap ->
                    val sx = (tap.x - iso.ox) / (0.8660254f * iso.s)
                    val sy = (tap.y - iso.oy) / (curPitch * iso.s)
                    val rx = (sx + sy) / 2f; val ry = (sy - sx) / 2f
                    val rad = curAzimuth * PI.toFloat() / 180f
                    val wx = curCamWx + rx * cos(rad) + ry * sin(rad)
                    val wy = curCamWy - rx * sin(rad) + ry * cos(rad)
                    groundTap.invoke(((wx - 1.4f) / 33f).coerceIn(-3f, 4f),
                        (0.58f + (wy - 3.8f) / 57f).coerceIn(-1f, 2.5f)) // 活动空间解除村庄盒子
                }
            }
        }
    }) {
        val frameStartNs = System.nanoTime()
        val w = size.width; val h = size.height
        val fracHour = SceneDynamics.fractionalHour(state.hour, state.minute, tSec)
        val light = SceneDynamics.lightAt(fracHour)
        val weather = Weather.of(state)
        val season = Seasons.of(state).season
        val kind = sceneKindOf(state.location)
        val lit = light.lantern > 0.25f
        // ambient天气门禁与主画面同口径: BlackboardSky ambient∝(1-cloudCover*0.45),
        // 归一晴天(cloudCover晴0.12/阴0.72/雨0.92/雪0.85/雾0.45); 旧版只看时辰,
        // 雨天正午回退地面/建筑与晴天同亮与主画面两套真值(1531影长同类续收)。
        val ambF = when (weather) {
            Weather.Kind.SUNNY -> 1f; Weather.Kind.CLOUDY -> 0.71f
            Weather.Kind.RAIN -> 0.62f; Weather.Kind.SNOW -> 0.65f
            Weather.Kind.FOG -> 0.84f
        }
        val ambient = ((1.10f - light.tintAlpha * 0.72f) * ambF).coerceIn(0.58f, 1.10f) // 真机整改:冬日14时不再灰暗压屏
        // 天空渐变天气门禁与主画面同口径: BlackboardSky zenith=grey(cc*0.75)*
        // (1-cc*0.28)/horizon=grey(cc*0.7)*(1-cc*0.18)/雪horizon*1.12, 归一晴天
        // (cc晴0.12)晴逐值不变; 旧版只看tintAlpha, 雨午回退天空仍晴空蓝与
        // 主画面灰压两套真值(1535 ambient同类续收, 远山带/月相罩随skyTop/Bot)。
        val cloudCover = when (weather) {
            Weather.Kind.SUNNY -> 0.12f; Weather.Kind.CLOUDY -> 0.72f
            Weather.Kind.RAIN -> 0.92f; Weather.Kind.SNOW -> 0.85f
            Weather.Kind.FOG -> 0.45f
        }
        fun skyGate(c: Color, greyK: Float, darkK: Float, snowBoost: Float): Color {
            val g = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
            val t = ((cloudCover - 0.12f) * greyK).coerceIn(0f, 1f)
            val s = (1f - cloudCover * darkK) / (1f - 0.12f * darkK) *
                if (weather == Weather.Kind.SNOW) snowBoost else 1f
            return shade(Color(c.red + (g - c.red) * t, c.green + (g - c.green) * t,
                c.blue + (g - c.blue) * t, c.alpha), s)
        }
        val skyTopG = skyGate(argb(SceneDynamics.lerpArgb(0xFF7AB0D8, 0xFF2E4066,
            (light.tintAlpha * 1.9f).coerceIn(0f, 1f))), 0.75f, 0.28f, 1f)
        val skyBotG = skyGate(argb(SceneDynamics.lerpArgb(0xFFF0DCC0, 0xFF6A6E8C,
            (light.tintAlpha * 1.7f).coerceIn(0f, 1f))), 0.7f, 0.18f, 1.12f)
        // 雾天推雾色特例与主画面同口径: BlackboardSky fogC=lerp(horizon,
        // 0xC8CDD2,0.75)/horizon=fogC/zenith=lerp(zenith,fogC,0.55); 1539门禁
        // 后雾午渐变仍蓝顶暖底(色散0.245/0.124), 全屏雾罩0.20盖不住天空两套
        // 真值, 非雾逐值不变(远山带/月相罩随skyTop/Bot, 量级真机校准另刀)。
        fun mixSky(a: Color, b: Color, t: Float) = Color(
            a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t,
            a.blue + (b.blue - a.blue) * t, a.alpha)
        val skyBot = if (weather == Weather.Kind.FOG)
            mixSky(skyBotG, rgb(200, 205, 210), 0.75f) else skyBotG
        val skyTop = if (weather == Weather.Kind.FOG)
            mixSky(skyTopG, skyBot, 0.55f) else skyTopG
        drawRect(Brush.verticalGradient(listOf(skyTop, skyBot)), size = size)
        // v0.4.4 顶部远山渐变带: 两层平滑山脊填满屏顶,地形锯齿边压在其下不再露黑;
        // 脊带抬升偏移随ambient门禁与1607雾带同类: 脊色0.45skyTop+0.30skyBot
        // 已随1539/1547门禁, 但+0.10/0.11/0.13恒定偏移不随, 脊带亮度/天顶
        // 晴午1.04倍而夜1.47倍/雨夜1.66倍成屏顶浮亮带; 偏移*=min(ambient,1),
        // 晴昼ambient>=1逐值不变, 夜/雨随天空同比例退让(alpha量级校准另刀)。
        // 脊带alpha同乘ridgeLift与1607雾带alpha同式: 旧版两层alpha恒
        // 0.38/0.52只偏移退让, 雨午ambient0.669/朔夜0.726时脊带覆盖
        // 仍晴午全量、相对已压暗天空浮成屏顶硬带; alpha*=ridgeLift,
        // 晴昼逐值不变(0.38/0.52量级本身/落地远山alpha真机校准另刀)。
        val ridgeLift = ambient.coerceAtMost(1f)
        for ((baseY, amp, alpha, seedOff) in listOf(
            floatArrayOf(0.30f, 0.075f, 0.38f, 0f), floatArrayOf(0.38f, 0.06f, 0.52f, 2.1f))) {
            val ridge = Path().apply {
                moveTo(0f, h * baseY)
                var rx = 0f
                while (rx <= w) {
                    lineTo(rx, h * (baseY - amp * (0.55f + 0.45f * sin(rx / w * 9.4f + seedOff)) *
                        (0.7f + 0.3f * sin(rx / w * 23f + seedOff * 3f))))
                    rx += w / 28f
                }
                lineTo(w, h * 0.55f); lineTo(0f, h * 0.55f); close()
            }
            drawPath(ridge, Color(
                skyTop.red * 0.45f + skyBot.red * 0.30f + 0.10f * ridgeLift,
                skyTop.green * 0.45f + skyBot.green * 0.30f + 0.11f * ridgeLift,
                skyTop.blue * 0.45f + skyBot.blue * 0.30f + 0.13f * ridgeLift, alpha * ridgeLift))
        }
        // v0.4.4 真纹理天空（assets/textures/sky_*.png 按时段），缺失回退渐变；
        // 纹理alpha天气门禁: 只按时段选图(skyName无天气)恒0.55时雨午仍五成半
        // 晴空纹理盖住1539已门禁渐变, 按未遮分数(1-cloudCover)归一晴天(cc0.12)
        // 逐值不变, 阴雨雪雾纹理退让让灰压渐变主导(量级真机校准另刀)。
        com.wanshi.game.AssetPack.texture(com.wanshi.game.AssetPack.skyName(fracHour))?.let { sky ->
            drawImage(sky, dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()),
                alpha = 0.55f * (1f - cloudCover) / (1f - 0.12f))
        }
        if (light.stars > 0.05f) {
            for (i in 0 until 60) {
                val tw = 0.5f + 0.5f * sin(tSec * 2.2f + i * 1.7f)
                drawCircle(Color.White.copy(alpha = light.stars * tw * 0.8f),
                    1.2f + SceneDynamics.hash01(i + state.location.hashCode()) * 1.4f,
                    Offset(SceneDynamics.hash01(i + 100) * w, SceneDynamics.hash01(i + 200) * h * 0.35f))
            }
        }
        // 静态层缓存：相机量化 2u 格+平移补偿；时段/天气/季节/地点变化失效
        val sEst = (if (h > w) w / 10.5f else minOf(w / 11.0f, h / 5.9f)) * camZoom // 与 Iso.s 同步
        val qCamX = kotlin.math.round(camWx / 2f) * 2f
        val qCamY = kotlin.math.round(camWy / 2f) * 2f
        // code65: 量化放粗防位图重建风暴 (旧 ambient*20/azimuth整数/
        // pitch*20/zoom*20 移动转镜头时每帧变键, 全屏+320 位图 x4
        // (静态+3带) 重绘+静态图元全量重生成, 真机后段 FPS 3-6)。
        // ambient*6/azimuth每3度/pitch*8/zoom*8: 画面近似误差
        // 由 staticOff 平移补偿吸收, 键变频率降约 3 倍。
        val staticKey = "$kind|${state.location}|$l1Seed|${w.toInt()}x${h.toInt()}|" +
            "$qCamX,$qCamY|${(ambient * 6).toInt()}|$season|$weather|$lit|${(camZoom * 8).toInt()}|" +
            "${(camAzimuthDeg / 3f).toInt()}|${(camPitch * 8).toInt()}"
        val radA = camAzimuthDeg * PI.toFloat() / 180f
        val ddx = camWx - qCamX; val ddy = camWy - qCamY
        val drx = ddx * cos(radA) - ddy * sin(radA); val dry = ddx * sin(radA) + ddy * cos(radA)
        val offX = -(drx - dry) * 0.8660254f * sEst
        val offY = -(drx + dry) * camPitch * sEst
        val iso = Iso(w, h, ambient, camWx, camWy, staticKey, offX, offY, camZoom,
            azimuthDeg = camAzimuthDeg, pitch = camPitch)
        iso.winterTrees = season == Seasons.Season.WINTER || weather == Weather.Kind.SNOW
        // v0.4.2 清晨低角度暖光长影：7时影长向西北拉长，正午收短，傍晚反向
        val sunFrac = ((fracHour - 6f) / 12f).coerceIn(0f, 1f)
        // 影向量连续与1563影浓同类: 旧影长5.5/18.5时在0.5<->1.6瞬跳3.20倍,
        // 影向正午/午夜二值翻转Dx瞬跳0.27/0.30; 改晨昏半时线性过渡+
        // Dx按cos((h-6)pi/12)连续转, 6/12/18时影长与6/18时Dx逐值不变。
        val dayLen = 1.6f - kotlin.math.sin(sunFrac * 3.14159f) * 1.15f
        val twilight = when {
            fracHour in 5.5f..6f -> (fracHour - 5.5f) * 2f
            fracHour in 18f..18.5f -> (18.5f - fracHour) * 2f
            fracHour in 6f..18f -> 1f
            else -> 0f
        }
        val shadowLen = 0.5f + (dayLen - 0.5f) * twilight
        // 影浓/影长天气门禁与主画面同口径: sunLux/moonLux均*(1-sunDim), 归一晴天;
        // 旧版影浓只看lit、影长只看时辰, 雨天清晨仍拉1.6长锐影与主画面两套真值
        // (1527影浓同类续收影长: 阴雨漫射光下影偏移收向接触影, 晴天逐值不变)。
        val shadowF = when (weather) {
            Weather.Kind.SUNNY -> 1f; Weather.Kind.CLOUDY -> 0.47f
            Weather.Kind.RAIN -> 0.19f; Weather.Kind.SNOW -> 0.34f
            Weather.Kind.FOG -> 0.29f
        }
        iso.shadowDx = shadowLen * shadowF * 0.30f * cos((fracHour - 6f) * 3.14159f / 12f)
        iso.shadowDy = shadowLen * shadowF * 0.24f
        // 影浓昼夜连续与1559远山同类: 1527天气门禁后底值仍只看lit二值,
        // lantern>0.25晨7.23时/昏17.29时翻转影浓0.20<->0.32瞬跳1.60倍;
        // 改按light.lantern连续插值, 正午(lantern=0)/深夜(=1)逐值不变,
        // 静态缓存键1559已量化lantern防缓存吞连续量。灯笼/窗光lit开关不动。
        iso.shadowAlpha = (0.32f - 0.12f * light.lantern.coerceIn(0f, 1f)) * shadowF
        val winter = season == Seasons.Season.WINTER || weather == Weather.Kind.SNOW
        if (!iso.staticCached) { // 静态命中跳过远山/地形/田条/主街/散布/雾带整段生成
        // 远山落地雾化（基座 z=0，近地块按深度盖住山脚，峰顶可见）
        // v0.3.2 远山雾化：晨昏 lit 分支不再用深蓝黑雾色（旧 rgb(52,64,92) 叠 ambient
        // 把山压成深紫/深青大块），改浅蓝灰并给山体 1.28 倍亮度补偿晨光 ambient。
        val fogC = if (lit) rgb(196, 200, 202) else rgb(206, 211, 213) // v0.3.8 雾色全中性,山体不再蓝灰面片 // v0.3.7二轮 雾色再中性 // v0.3.7 雾色中性化,旧蓝紫雾把远山面片染成青紫拼贴
        val mtnBoost = if (lit) 1.28f else 1.0f
        fun mixC(c: Color, f: Float) = Color(
            c.red * (1 - f) + fogC.red * f, c.green * (1 - f) + fogC.green * f,
            c.blue * (1 - f) + fogC.blue * f, c.alpha)
        // 峰高降约 28%、半径收约 6%：远山退成背景带，不再占屏压顶。
        // v0.3.4 照空间版远山: 只作天际背景带, 峰高再降三成/半径收一成半,
        // 雾混 0.92 起, 面片色差压到 0.04, 不再是蓝紫几何色块压顶。
        val peaks = listOf(
            floatArrayOf(-9f, 7f, 0.40f, 2.05f), floatArrayOf(-6f, 6f, 0.46f, 2.30f),
            floatArrayOf(-3f, 3f, 0.42f, 1.98f), floatArrayOf(0f, 0f, 0.48f, 2.38f),
            floatArrayOf(3f, -3f, 0.43f, 2.05f), floatArrayOf(6f, -6f, 0.46f, 2.30f),
            floatArrayOf(9f, -9f, 0.40f, 1.98f))
        for ((mx, my, mh, mr) in peaks) {
            val baseCol = shade(mixC(rgb(158, 164, 166), if (lit) 0.93f else 0.97f), mtnBoost).copy(alpha = 0.16f) // v0.4.4 山体退入天空渐变带 // v0.3.7二轮 山体再退
            iso.dot(V3(mx, my, 0.01f), mr * 38f, mr * 17f,
                shade(mixC(rgb(158, 170, 172), 0.88f), mtnBoost).copy(alpha = 0.08f), // v0.3.7 山脚椭圆淡化缩小,不再青色大盘
                depth = mx + my - 2.1f, layer = 1)
            val nn = 15
            val base = (0 until nn).map { k ->
                val a = k / nn.toFloat() * 2f * PI.toFloat()
                V3(mx + cos(a) * mr, my + sin(a) * mr * 0.85f, -0.05f)
            }
            val mid = (0 until nn).map { k ->
                val a = k / nn.toFloat() * 2f * PI.toFloat() + 0.28f
                V3(mx + cos(a) * mr * 0.55f, my + sin(a) * mr * 0.47f, mh * 0.48f)
            }
            for (k in 0 until nn) {
                // v0.3.7 面片同色(旧 k%2 交替色差经量化成青/紫菱形棋盘拼贴),明暗只靠面法线
                iso.poly(listOf(base[k], base[(k + 1) % nn], mid[(k + 1) % nn], mid[k]),
                    baseCol, layer = 1)
                iso.poly(listOf(mid[k], mid[(k + 1) % nn], V3(mx, my, mh)),
                    shade(mixC(baseCol, 0.65f), mtnBoost), layer = 1)
            }
            val snow = (0 until nn).map { k ->
                val a = k / nn.toFloat() * 2f * PI.toFloat() + 0.28f
                V3(mx + cos(a) * mr * 0.13f, my + sin(a) * mr * 0.11f, mh * 0.86f)
            }
            for (k in 0 until nn) iso.poly(listOf(snow[k], snow[(k + 1) % nn], V3(mx, my, mh)),
                shade(mixC(rgb(242, 246, 248), 0.75f), mtnBoost).copy(alpha = 0.38f), layer = 1) // v0.3.8 雪顶再淡
        }
        // 地形延展画面外（无菱形岛）：网格超出画布并按屏幕裁剪
        val hasRiver = kind == SceneKind.WATER || kind == SceneKind.TOWN ||
            kind == SceneKind.CITY || kind == SceneKind.MARKET
        for (i in (camWx - 32).toInt()..(camWx + 32).toInt()) for (j in (camWy - 32).toInt()..(camWy + 32).toInt()) { // v0.4.0 地形只算相机可见区间
            val c = iso.p(V3(i + 0.5f, j + 0.5f, 0f))
            if (c.x < -220f || c.x > w + 220f || c.y < -220f || c.y > h + 220f) continue // 地形填满屏四边
            val dist = i + j
            val fogF = if (dist < 6) ((6 - dist) * 0.014f).coerceIn(0f, 0.13f) else 0f // v0.3.7 远地块雾混减半,顶部不再青紫菱形带
            val riverTile = hasRiver && kotlin.math.abs((i - j) - 5) < 1
            val isRoad = j == 10 || (i == 6 && j >= 4)
            val isField = (j >= 13 && !riverTile) || (i <= 0 && j >= 8 && !riverTile) ||
                (i >= 16 && j <= 6 && !riverTile) || (kind == SceneKind.FIELD && j >= 8 && !riverTile)
            val isForest = dist <= 2 && !riverTile
            val base0 = when {
                // v0.3.4 照空间版地面: 路/田/河岸在冬日也必须可见(旧 winter 分支排最前
                // 把路田全盖成平灰), 冬日改压实雪路/雪垄田/枯草河岸, 雪地暖白大块缓变。
                riverTile -> if (winter) rgb(206, 210, 196) else rgb(150, 168, 120)
                isRoad -> if (winter) rgb(214, 202, 178) else rgb(182, 164, 134) // v0.3.5 冬路冷中性去粉
                isField -> {
                    val blk = ((i / 4) + (j / 4) * 2).mod(3)
                    val bc = if (winter) rgb(238, 232, 214) // v0.4.4 雪田连续一色,垄线出微噪
                        else listOf(rgb(190, 168, 102), rgb(158, 172, 102), rgb(178, 158, 94))[blk]
                    bc // v0.3.7 田块去棋盘差(量化后成菱形拼贴)
                }
                winter -> rgb(242, 238, 226) // v0.4.4 连续暖雪一色(逐格色差+1/8量化=棋盘惨白,微噪交给散布层)
                isForest -> rgb(74, 116, 72)
                else -> {
                    val g = 140 + (SceneDynamics.hash01((i / 4) * 131 + (j / 4) * 17) * 10 - 5).toInt() // 大块缓变
                    rgb(g - 52, g + 22, g - 58) // 空间版青绿草地
                }
            }
            val base = mixC(base0, fogF)
            // v0.3.5 地砖单四边形(旧双三角同色全合并成巨Path, 填充丢区露清晨天空成粉带)
            fun th(cx: Int, cy: Int): Float {
                val ddx = cx - 8f; val ddy = cy - 10f
                val dist = kotlin.math.sqrt(ddx * ddx + ddy * ddy)
                val flat = ((dist - 17f) / 16f).coerceIn(0f, 1f)
                if (flat <= 0f) return 0f
                val hgt = kotlin.math.sin(cx * 0.16f + l1Seed % 7) * 0.55f +
                    kotlin.math.sin(cy * 0.19f - l1Seed % 5) * 0.45f +
                    kotlin.math.sin((cx + cy) * 0.07f) * 0.6f
                return hgt * flat * 0.38f // v0.4.4 远地形压平,顶部无锯齿黑边
            }
            iso.poly(listOf(V3(i.toFloat(), j.toFloat(), th(i, j)),
                V3(i + 1f, j.toFloat(), th(i + 1, j)),
                V3(i + 1f, j + 1f, th(i + 1, j + 1)), V3(i.toFloat(), j + 1f, th(i, j + 1))),
                base, depth = (i + j).toFloat(), raw = true, layer = 1) // raw免坡面法线逐格明暗棋盘
            // v0.4.2 地面材质细节: 确定性散布雪粒/石子/枯草,地面不再整片平灰
            if (SceneDynamics.hash01(i * 197 + j * 89) < 0.55f) {
                val gx = i + 0.2f + SceneDynamics.hash01(i * 31 + j * 7) * 0.6f
                val gy = j + 0.2f + SceneDynamics.hash01(i * 13 + j * 41) * 0.6f
                iso.dot(V3(gx, gy, 0.014f), 3.5f, 1.8f,
                    shade(base, if (winter) 0.94f else 0.86f), depth = (i + j).toFloat(), layer = 2)
                iso.dot(V3(gx + 0.3f, gy + 0.25f, 0.014f), 2.5f, 1.4f,
                    shade(base, 1.04f), depth = (i + j).toFloat(), layer = 2)
            }
            if (winter && SceneDynamics.hash01(i * 149 + j * 67) < 0.42f) {
                // v0.4.3 雪面纹理: 风吹雪脊(短弧线)+露土斑+雪闪点,雪地不再平灰
                val gx2 = i + 0.15f + SceneDynamics.hash01(i * 43 + j * 29) * 0.7f
                val gy2 = j + 0.15f + SceneDynamics.hash01(i * 59 + j * 23) * 0.7f
                iso.line(V3(gx2 - 0.22f, gy2, 0.016f), V3(gx2 + 0.05f, gy2 + 0.10f, 0.016f),
                    rgb(214, 218, 216), 2.0f, depth = (i + j).toFloat(), layer = 2)
                iso.line(V3(gx2 + 0.05f, gy2 + 0.10f, 0.016f), V3(gx2 + 0.30f, gy2 + 0.06f, 0.016f),
                    rgb(246, 248, 246), 1.6f, depth = (i + j).toFloat(), layer = 2)
                if (SceneDynamics.hash01(i * 71 + j * 13) < 0.30f)
                    iso.dot(V3(gx2 + 0.18f, gy2 + 0.28f, 0.015f), 6f, 3f,
                        rgb(196, 186, 168), depth = (i + j).toFloat(), layer = 2) // 露土/枯草斑
                iso.dot(V3(gx2 - 0.10f, gy2 + 0.22f, 0.017f), 2.2f, 1.4f,
                    rgb(252, 252, 250), depth = (i + j).toFloat(), layer = 2) // 雪闪点
            }
            if (winter && isRoad) { // 路面脚印对(左右交替压痕)
                for (k in 0 until 3) {
                    val fx2 = i + 0.2f + k * 0.3f
                    iso.dot(V3(fx2, j + 0.38f + (k % 2) * 0.24f, 0.018f), 4.5f, 2.6f,
                        rgb(186, 192, 194), depth = (i + j).toFloat(), layer = 2)
                }
            }
            if (isField) {
                // 冬垄只留 2 条浅线, 非冬 5 条; 旧版冬日 5 深线铺满成条纹地毯。
                // v0.3.6 冬垄每格只留 1 条且相邻格错位, 不再条纹地毯
                val rows = if (winter) listOf(if ((i + j) % 2 == 0) 0.35f else 0.65f)
                    else listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)
                for (t in rows) iso.line(V3(i + t, j + 0.04f, 0.012f), V3(i + t, j + 0.96f, 0.012f),
                    shade(base, if (winter) 0.975f else 0.78f), if (winter) 0.9f else 2.2f,
                    depth = (i + j).toFloat(), layer = 2)
                if (!winter) iso.line(V3(i.toFloat(), j + 0.02f, 0.014f), V3(i + 1f, j + 0.02f, 0.014f),
                    shade(base, 0.7f), 2.4f, depth = (i + j).toFloat(), layer = 2)
            }
            if (isRoad) {
                for (k in 0 until 3) {
                    val t = 0.18f + k * 0.32f
                    if (j == 10) iso.line(V3(i + t, j + 0.06f, 0.012f), V3(i + t, j + 0.94f, 0.012f),
                        shade(base, if (winter) 0.93f else 0.82f), if (winter) 1.2f else 2f, depth = (i + j).toFloat(), layer = 2) // v0.3.6 冬路纹压浅
                    else iso.line(V3(i + 0.06f, j + t, 0.012f), V3(i + 0.94f, j + t, 0.012f),
                        shade(base, if (winter) 0.93f else 0.82f), if (winter) 1.2f else 2f, depth = (i + j).toFloat(), layer = 2) // v0.3.6 冬路纹压浅
                }
            }
            if (isForest && dist <= -2 && !winter &&
                SceneDynamics.hash01(i * 71 + j * 37) < 0.5f) {
                val tx = i + 0.25f + SceneDynamics.hash01(i * 13 + j) * 0.5f
                val ty = j + 0.25f + SceneDynamics.hash01(i + j * 19) * 0.5f
                val th = 0.85f + SceneDynamics.hash01(i * 3 + j * 7) * 0.55f
                val col = mixC(rgb(42, 88, 52), minOf(0.38f, fogF + 0.08f))
                for ((tz, tr) in listOf(0.12f to 0.40f, 0.42f to 0.30f, 0.68f to 0.19f)) {
                    for (k in 0 until 7) {
                        val a1 = k / 7f * 2f * PI.toFloat(); val a2 = (k + 1) / 7f * 2f * PI.toFloat()
                        iso.poly(listOf(
                            V3(tx + cos(a1) * tr, ty + sin(a1) * tr, tz * th),
                            V3(tx + cos(a2) * tr, ty + sin(a2) * tr, tz * th),
                            V3(tx, ty, tz * th + th * 0.42f)), col,
                            depth = i + j + 0.1f, layer = 1)
                    }
                }
            }
        }
        if (hasRiver) {
            // 河道贯通带（弯曲分段，画面外进出）+ 沙岸 + 波光
            fun riverCenter(t: Float) = 5f + 1.35f * sin(t * 0.27f) + 0.55f * sin(t * 0.11f + 1.3f) // 双频弯曲，非笔直带
            fun strip(half: Float, z: Float, color: Color) {
                var t = -9f
                while (t < 18f) {
                    val t1 = t + 0.75f
                    val c0 = riverCenter(t); val c1 = riverCenter(t1)
                    iso.poly(listOf(
                        V3(t + c0 + half, t - half, z), V3(t1 + c1 + half, t1 - half, z),
                        V3(t1 + c1 - half, t1 + half, z), V3(t + c0 - half, t + half, z)),
                        color, depth = 0f, raw = true, layer = 2)
                    t = t1
                }
            }
            strip(0.95f, 0.008f, if (winter) rgb(216, 220, 222) else rgb(196, 178, 140)) // v0.3.6 冬河源色中性化防量化淡紫
            strip(0.78f, 0.016f, if (winter) rgb(204, 212, 216) else rgb(62, 120, 154))
            strip(0.55f, 0.022f, if (winter) rgb(210, 216, 220) else rgb(78, 136, 170))
            for (k in 0 until 90) { // 河岸芦苇丛+滩石，沿弯道分布
                val t = -7f + SceneDynamics.hash01(k * 41 + 5) * 24f
                val side = if (k % 2 == 0) 0.58f else -0.58f
                val rx = t + riverCenter(t) + side; val ry = t - side
                if (k % 3 == 0) iso.dot(V3(rx, ry, 0.02f), 8f + (k % 4) * 2f, 4f,
                    if (winter) rgb(190, 198, 204) else rgb(150, 146, 138),
                    depth = rx + ry, layer = 2)
                else for (m in -1..1) iso.line(V3(rx, ry, 0.02f),
                    V3(rx + m * 0.06f, ry + 0.04f, 0.34f), if (winter) rgb(168, 150, 110) else rgb(96, 138, 76), 1.8f, // v0.4.2 冬芦苇枯黄岸线过渡
                    depth = rx + ry, layer = 2)
            }
            // 石拱桥（道路 j=10 跨河）
            run {
                val bx = 15.1f; val by = 10.5f
                iso.shadow(bx - 1.7f, by - 0.5f, 3.4f, 1.0f)
                val seg = 7
                for (k in 0 until seg) {
                    val t0 = k.toFloat() / seg; val t1 = (k + 1).toFloat() / seg
                    val x0 = bx - 1.7f + 3.4f * t0; val x1 = bx - 1.7f + 3.4f * t1
                    val z0 = 0.16f + 0.42f * sin(PI.toFloat() * t0)
                    val z1 = 0.16f + 0.42f * sin(PI.toFloat() * t1)
                    iso.poly(listOf(V3(x0, by - 0.5f, z0), V3(x1, by - 0.5f, z1),
                        V3(x1, by + 0.5f, z1), V3(x0, by + 0.5f, z0)),
                        rgb(168, 160, 146), depth = bx + by + 0.2f)
                    iso.poly(listOf(V3(x0, by + 0.5f, z0 - 0.16f), V3(x1, by + 0.5f, z1 - 0.16f),
                        V3(x1, by + 0.5f, z1), V3(x0, by + 0.5f, z0)),
                        rgb(140, 132, 118), depth = bx + by + 0.21f)
                    for (sy in listOf(-0.46f, 0.46f)) {
                        iso.line(V3(x0, by + sy, z0 + 0.30f), V3(x1, by + sy, z1 + 0.30f),
                            rgb(150, 142, 128), 3f, depth = bx + by + 0.3f)
                        iso.line(V3(x0, by + sy, z0), V3(x0, by + sy, z0 + 0.30f),
                            rgb(150, 142, 128), 2.6f, depth = bx + by + 0.3f)
                    }
                }
                for (px in listOf(bx - 0.8f, bx + 0.8f))
                    iso.box(px - 0.14f, by - 0.4f, -0.2f, 0.28f, 0.8f, 0.55f,
                        rgb(132, 124, 110), depth = bx + by + 0.15f)
            }
        }
        // 顶部雾带（远山与物件之间）
        val fogBandC = if (lit) rgb(192, 200, 204) else rgb(206, 213, 215) // v0.3.8 雾带中性化,旧蓝雾带把顶部染青
        for (k in 0 until 12) {
            // 雾带alpha随ambient门禁与1603地面纹理同类: 雾带色1559只随
            // lantern连续、alpha恒定, 天空/远山/地面已随ambient(1535天气
            // +时辰)压暗而亮灰雾带不随, 雨午/夜相对抬升1.49-1.86倍成
            // 顶部亮带; alpha*=min(ambient,1), 晴昼ambient>=1逐值不变,
            // 雨/夜随场景同比例退让(雾天增厚/alpha量级真机校准另刀)。
            val alpha = maxOf(0, 34 - k * 3) / 255f * ambient.coerceAtMost(1f) // v0.3.8 雾带减薄 // 雾带加厚，柔化山体硬边
            if (alpha > 0f) iso.fogBand(k * h * 0.014f, h * 0.016f, fogBandC.copy(alpha = alpha))
        }
        } // !staticCached 地面段结束
        // 河面波光随tSec漂移: 原在静态段内layer2, 命中帧整段跳过、重烘帧烤进
        // 静态位图冻死(至下次重烘才跳一格), 水面永不流动; 移出静态段走layer4
        // 逐帧漂移, 位置/颜色/depth逐值不变, 冬日冰面仍无波光。
        if (!winter && (kind == SceneKind.WATER || kind == SceneKind.TOWN ||
                kind == SceneKind.CITY || kind == SceneKind.MARKET)) {
            fun riverCenter(t: Float) = 5f + 1.35f * sin(t * 0.27f) + 0.55f * sin(t * 0.11f + 1.3f)
            for (k in 0 until 42) {
                val t = -6f + SceneDynamics.hash01(k * 17 + 3) * 22f
                val wx = t + riverCenter(t) + (SceneDynamics.hash01(k * 29) - 0.5f) * 0.6f
                val drift = (tSec * 0.04f + k * 0.13f) % 0.3f
                iso.line(V3(wx + drift, t, 0.03f), V3(wx + drift + 0.34f, t + 0.10f, 0.03f),
                    rgb(200, 230, 246), 2f, depth = 1f, layer = 4)
            }
        }
        // 建筑：聚落依临水/肥田/平坦涌现（Ecology），非固定槽位摆放；
        // 宅基新旧/贫富/废弃由聚落年龄与旱涝周期决定，户型参数走 WorldGen。
        val ecoSeed = ecoSeedKey; val ecoDay = ecoDayKey
        val settlement = ecoSettlement
        if (kind == SceneKind.VILLAGE || kind == SceneKind.TOWN) {
            // L1 正式村：960 亩田条（16x60亩）+ 主街 + 支巷连入口 + 77户/8公共组装渲染
            val cropCols = listOf(rgb(128, 162, 102), rgb(188, 164, 96),
                rgb(108, 146, 86), rgb(148, 162, 96)) // v0.4.2 田色降饱和
            for (strip in l1Farmland) {
                val sx = strip.x.toFloat(); val sy = strip.y.toFloat()
                val sdx = strip.dx.toFloat(); val sdy = strip.dy.toFloat()
                val cc = if (winter) rgb(234, 232, 223) else cropCols[strip.crop] // v0.3.5 去紫
                iso.poly(listOf(V3(sx, sy, 0.014f), V3(sx + sdx, sy, 0.014f),
                    V3(sx + sdx, sy + sdy, 0.014f), V3(sx, sy + sdy, 0.014f)),
                    cc, depth = sx + sy, raw = true, layer = 2)
                for (k in 1..2) { // v0.3.6 田条冬纹 3->2 线且更浅
                    val t = k / 3f
                    iso.line(V3(sx + sdx * t, sy + 0.05f, 0.018f),
                        V3(sx + sdx * t, sy + sdy - 0.05f, 0.018f),
                        shade(cc, if (winter) 0.97f else 0.78f), if (winter) 1.0f else 1.8f, depth = sx + sy, layer = 2)
                }
            }
            val (sa, sb) = l1Street
            val sdxn = (sb.first - sa.first).toFloat(); val sdyn = (sb.second - sa.second).toFloat()
            val slen = sqrt(sdxn * sdxn + sdyn * sdyn).coerceAtLeast(0.01f)
            val nx = -sdyn / slen * 0.95f; val ny = sdxn / slen * 0.95f // v0.4.0 主街宽1.9u=5m真实尺度
            iso.poly(listOf(
                V3(sa.first.toFloat() + nx, sa.second.toFloat() + ny, 0.016f),
                V3(sb.first.toFloat() + nx, sb.second.toFloat() + ny, 0.016f),
                V3(sb.first.toFloat() - nx, sb.second.toFloat() - ny, 0.016f),
                V3(sa.first.toFloat() - nx, sa.second.toFloat() - ny, 0.016f)),
                if (winter) rgb(220, 208, 184) else rgb(182, 164, 134), depth = 8f, raw = true, layer = 2) // v0.3.8 冬街冷灰压实雪路,去奶黄 // v0.3.5 冷中性去粉
            // v0.3.5 主街车辙双线+横石板: 路面有行走痕迹, 不再一整条平色带
            for (sd in listOf(-0.55f, 0.55f)) iso.line(
                V3(sa.first.toFloat() + nx * sd, sa.second.toFloat() + ny * sd, 0.02f),
                V3(sb.first.toFloat() + nx * sd, sb.second.toFloat() + ny * sd, 0.02f),
                if (winter) rgb(174, 177, 176) else rgb(160, 142, 114), 2.4f, depth = 8.05f, layer = 2) // v0.3.8 车辙加深
            for (k in 1..5) { // v0.3.6 横石板 11->5 道, 主街不再梯子纹
                val t = k / 6f
                val px = sa.first.toFloat() + sdxn * t; val py = sa.second.toFloat() + sdyn * t
                iso.line(V3(px + nx * 0.92f, py + ny * 0.92f, 0.02f),
                    V3(px - nx * 0.92f, py - ny * 0.92f, 0.02f),
                    if (winter) rgb(182, 185, 184) else rgb(166, 148, 120), 1.6f, depth = 8.05f, layer = 2) // v0.3.8 横石板中性
            }
            if (winter) for (k in 0 until 42) { // v0.4.3 主街雪地脚印串(通集市人流痕迹)
                val tt = k / 41f
                val fx3 = sa.first.toFloat() + sdxn * tt + nx * (if (k % 2 == 0) 0.30f else -0.30f)
                val fy3 = sa.second.toFloat() + sdyn * tt + ny * (if (k % 2 == 0) 0.30f else -0.30f)
                iso.dot(V3(fx3, fy3, 0.022f), 5f, 3f, rgb(182, 188, 190), depth = 8.06f, layer = 2)
            }
            for (p in l1Assembly) { // 支巷(空间版土路):只画近景近宅段,宽淡色
                val ddx = p.centerX.toFloat() - camWx; val ddy = p.centerY.toFloat() - camWy
                if (ddx * ddx + ddy * ddy > 200f) continue
                val ex = p.entranceX.toFloat(); val ey = p.entranceY.toFloat()
                val cx2 = p.centerX.toFloat(); val cy2 = p.centerY.toFloat()
                iso.line(V3(ex + (cx2 - ex) * 0.45f, ey + (cy2 - ey) * 0.45f, 0.017f),
                    V3(cx2, cy2, 0.017f), rgb(202, 202, 194), 5f, depth = 8.1f, layer = 2) // v0.3.5 支巷去粉
            }
            // 主街灯柱（昼夜灯光同步空间版）：沿街两侧，夜里亮灯晕
            run {
                val steps = 14
                for (k in 0..steps) {
                    val t = k.toFloat() / steps
                    val lx = sa.first.toFloat() + sdxn * t; val ly = sa.second.toFloat() + sdyn * t
                    val side = if (k % 2 == 0) 1f else -1f
                    val px = lx + nx * 1.47f * side; val py = ly + ny * 1.47f * side // v0.3.8 街收窄后灯柱保持原距
                    // v0.4.3 灯柱+灯笼精灵缓存(15柱同形制复用)
                    iso.sprite("lamp2|$lit|${(ambient * 20).toInt()}|${(iso.s * 2).toInt()}|" +
                        "${camAzimuthDeg.toInt()}|${(camPitch * 20).toInt()}", px, py, px + py + 0.03f) {
                        box(px - 0.09f, py - 0.09f, 0f, 0.18f, 0.18f, 0.12f, rgb(168, 158, 142)) // 石基
                        box(px - 0.028f, py - 0.028f, 0f, 0.056f, 0.056f, 1.35f, rgb(132, 94, 60)) // 细棕杆
                        box(px - 0.16f, py - 0.03f, 1.30f, 0.32f, 0.06f, 0.06f, rgb(118, 84, 54)) // 横臂
                        lantern(px, py, 1.18f, lit)
                    }
                }
            }
            // 集市摊位成排（空间版集市）：主街中段两侧彩棚摊位+货物
            run {
                // v0.3.4 集市照空间版: 小摊小棚贴街, 棚色压向旧帆布, 不再大彩块盖房。
                val canopies = listOf(rgb(100, 114, 130), rgb(178, 140, 92), rgb(108, 122, 136),
                    rgb(186, 150, 100), rgb(96, 110, 126), rgb(172, 136, 90)) // 黛瓦/茅草交替
                val goods = listOf(rgb(214, 120, 60), rgb(120, 170, 80), rgb(200, 70, 60), rgb(230, 200, 110))
                for (k in 0 until 8) {
                    val t = 0.30f + k * 0.062f
                    val side = if (k % 2 == 0) 1f else -1f
                    val mx = sa.first.toFloat() + sdxn * t + nx * 2.52f * side // v0.3.8 街收窄后摊位保持原距
                    val my = sa.second.toFloat() + sdyn * t + ny * 2.52f * side
                    iso.shadow(mx, my, 0.68f, 0.46f)
                    iso.sprite("stall2|$k|$lit|${(ambient * 20).toInt()}|${(iso.s * 2).toInt()}|" +
                        "${camAzimuthDeg.toInt()}|${(camPitch * 20).toInt()}", mx, my, mx + my + 0.5f) {
                    box(mx, my, 0f, 0.95f, 0.65f, 0.34f, rgb(140, 104, 70)) // v0.4.0 摊2.5m宽
                    iso.box(mx + 0.04f, my + 0.04f, 0.34f, 0.87f, 0.57f, 0.04f, rgb(168, 132, 92)) // 摊面木板
                    for ((ox2, oy2) in listOf(0f to 0f, 0.95f to 0f, 0f to 0.65f, 0.95f to 0.65f))
                        iso.box(mx + ox2, my + oy2, 0f, 0.055f, 0.055f, 0.88f, rgb(122, 88, 58))
                    val canopy = canopies[k % canopies.size]
                    roofLite(mx - 0.08f, my - 0.06f, 0.88f, 1.11f, 0.77f, 0.30f, canopy,
                        grade = 3, thatch = k % 2 == 1) // v0.4.4 摊棚黛瓦/茅草坡顶,去橙平板
                    for (i in 0 until 5) iso.box(mx + 0.06f + i * 0.12f, my + 0.09f + (i % 2) * 0.15f,
                        0.32f, 0.10f, 0.10f, 0.10f, goods[(k + i) % 4])
                    box(mx + 0.66f, my + 0.30f, 0f, 0.16f, 0.16f, 0.22f, rgb(150, 116, 78)) // 摊边货箱
                    lantern(mx + 0.34f, my + 0.72f, 0.70f, lit)
                    }
                }
            }
            for (p in l1Assembly) {
                val ddx = p.centerX.toFloat() - camWx; val ddy = p.centerY.toFloat() - camWy
                if (ddx * ddx + ddy * ddy >= 300f) continue
                // 建筑影入精灵键与1583静态键同类: l1Building的shadow()/院地/
                // 菜畦是layer2, 但sprite()整段捕获进建筑位图, 旧bKey只有
                // lit/ambient桶, 昼9.56-15.47时键恒定而影Dx+0.12转-0.21,
                // 1583静态重烘也救不回精灵里烤死的那份; 且精灵若在静态命中
                // 帧创建, layer2被跳过致影/院地整段缺失。改影三量round*20
                // 入键与静态键同桶同帧失效(步长0.05u), 影值逐值不变。
                val bKey = "b|$l1Seed|${p.kind}|${p.variant}|${p.x}|${p.y}|$lit|$winter|" +
                    "${(ambient * 20).toInt()}|${(iso.s * 2).toInt()}|${camAzimuthDeg.toInt()}|${(camPitch * 20).toInt()}|" +
                    "${kotlin.math.round(iso.shadowDx * 20)},${kotlin.math.round(iso.shadowDy * 20)},${kotlin.math.round(iso.shadowAlpha * 20)}"
                iso.sprite(bKey, p.x.toFloat(), p.y.toFloat(),
                    (p.x + p.y + p.dx + p.dy).toFloat()) { l1Building(p, lit, winter) }
            }
        }
        for (plot in if (kind == SceneKind.VILLAGE || kind == SceneKind.TOWN) emptyList() else settlement.plots) {
            val gen = WorldGen.buildings(state.location, ecoSeed xor plot.seed,
                plot.prosperity, 1).firstOrNull() ?: continue
            val g = gen.copy(
                floors = if (kind == SceneKind.VILLAGE || kind == SceneKind.FIELD ||
                    plot.abandoned) 1 else gen.floors,
                wear = plot.wear,
                lanterns = if (plot.abandoned) 0 else gen.lanterns)
            iso.building(plot.x, plot.y, plot.dx, plot.dy, g, plot.style,
                lit && !plot.abandoned)
        }
        if (kind == SceneKind.SECT || kind == SceneKind.CITY) {
            // 牌坊
            iso.shadow(5.6f, 6.0f, 2.6f, 0.4f)
            for (sd in listOf(-1f, 1f)) {
                iso.box(6.9f + sd * 1.1f - 0.09f, 6.11f, 0f, 0.18f, 0.18f, 2.2f, rgb(155, 81, 64))
                iso.box(6.9f + sd * 1.1f - 0.16f, 6.04f, 0f, 0.32f, 0.32f, 0.3f, rgb(150, 142, 128))
            }
            iso.box(5.45f, 6.13f, 1.72f, 2.9f, 0.14f, 0.2f, rgb(96, 62, 38))
            iso.box(6.35f, 6.11f, 1.92f, 1.1f, 0.18f, 0.34f, rgb(30, 42, 36))
            iso.roof(5.4f, 5.88f, 2.12f, 3.0f, 0.64f, 0.46f, rgb(140, 158, 174), over = 0.18f)
            iso.lantern(5.8f, 6.45f, 1.45f, lit); iso.lantern(8.0f, 6.45f, 1.45f, lit)
        }
        if (kind == SceneKind.MARKET || kind == SceneKind.CITY) {
            for ((sx, sy, canopy) in listOf(
                Triple(4.6f, 7.6f, rgb(100, 114, 130)), Triple(8.3f, 7.8f, rgb(178, 140, 92)),
                Triple(10.9f, 9.0f, rgb(108, 122, 136)))) {
                iso.shadow(sx, sy, 1.3f, 0.8f)
                iso.box(sx, sy, 0f, 1.3f, 0.8f, 0.55f, rgb(140, 104, 70))
                for ((dx, dy) in listOf(0f to 0f, 1.24f to 0f, 0f to 0.74f, 1.24f to 0.74f))
                    iso.box(sx + dx, sy + dy, 0f, 0.06f, 0.06f, 1.3f, rgb(96, 66, 42))
                iso.roofLite(sx - 0.12f, sy - 0.10f, 1.28f, 1.54f, 1.0f, 0.36f, canopy,
                    grade = 3, thatch = canopy.green > 0.5f) // 黛瓦/茅草坡顶
                val cols = listOf(rgb(214, 120, 60), rgb(120, 170, 80), rgb(200, 70, 60), rgb(230, 200, 110))
                for (i in 0 until 6) iso.box(sx + 0.12f + i * 0.19f,
                    sy + 0.18f + SceneDynamics.hash01((sx * 10).toInt() + i) * 0.3f,
                    0.55f, 0.16f, 0.16f, 0.16f, cols[i % 4])
                iso.lantern(sx + 0.65f, sy + 0.98f, 1.08f, lit)
            }
        }
        // 井（村庄场景已有 L1 三口井，不再叠固定井）
        if (kind != SceneKind.VILLAGE && kind != SceneKind.TOWN) run {
            val x = 7.8f; val y = 9.0f
            iso.shadowEllipse(x, y, 20f, 9f)
            for (k in 0 until 8) {
                val a1 = k / 8f * 2f * PI.toFloat(); val a2 = (k + 1) / 8f * 2f * PI.toFloat()
                iso.poly(listOf(
                    V3(x + cos(a1) * 0.42f, y + sin(a1) * 0.42f, 0f),
                    V3(x + cos(a2) * 0.42f, y + sin(a2) * 0.42f, 0f),
                    V3(x + cos(a2) * 0.42f, y + sin(a2) * 0.42f, 0.44f),
                    V3(x + cos(a1) * 0.42f, y + sin(a1) * 0.42f, 0.44f)), rgb(152, 148, 140))
            }
            iso.poly((0 until 8).map { k ->
                val a = k / 8f * 2f * PI.toFloat()
                V3(x + cos(a) * 0.42f, y + sin(a) * 0.42f, 0.44f)
            }, rgb(40, 70, 90), depth = x + y + 0.03f)
            for (sd in listOf(-1f, 1f)) iso.box(x + sd * 0.42f - 0.035f, y - 0.035f, 0f,
                0.07f, 0.07f, 1.05f, rgb(96, 66, 42))
            iso.roof(x - 0.55f, y - 0.4f, 1.05f, 1.1f, 0.8f, 0.34f, rgb(168, 140, 92), over = 0.12f)
        }
        // 林木：生态层涌现（物种生态位/年龄/寿命/世代演替），
        // 幼苗矮小、成熟高大、枯立木灰败；聚落周边被开垦抑制。
        val flora = ecoFlora
        for (plant in flora) {
            // v0.3.3 照空间版：树不压宅不挡人，村内近宅植被跳过
            if ((kind == SceneKind.VILLAGE || kind == SceneKind.TOWN) &&
                l1Assembly.any { hp -> val ddx = plant.x - hp.centerX.toFloat(); val ddy = plant.y - hp.centerY.toFloat(); ddx * ddx + ddy * ddy < 9f }) continue
            val canopyC = when {
                plant.stage == Ecology.Stage.DEAD -> rgb(128, 120, 110)
                plant.def.evergreen -> argb(plant.def.canopyArgb)
                season == Seasons.Season.AUTUMN -> rgb(201, 122, 58)
                season == Seasons.Season.WINTER -> rgb(110, 112, 104)
                else -> argb(plant.def.canopyArgb)
            }
            iso.tree(plant.x, plant.y, (plant.height * 0.30f).coerceAtLeast(0.15f),
                plant.def.kind == Ecology.PlantKind.PINE, plant.seed, canopyC)
            // v0.4.2 物候: 春花簇点缀树冠（EcoBehavior.phenology）
            val blossom = EcoBehavior.phenology(state.month).blossom
            if (blossom > 0.2f && plant.def.kind != Ecology.PlantKind.PINE &&
                plant.stage != Ecology.Stage.DEAD) {
                val th = (plant.height * 0.30f).coerceAtLeast(0.15f)
                for (k in 0 until 4) {
                    val ba = SceneDynamics.hash01(plant.seed + k * 37) * 6.28f
                    iso.dot(V3(plant.x + cos(ba) * th * 0.30f, plant.y + sin(ba) * th * 0.18f,
                        th * (0.72f + 0.2f * SceneDynamics.hash01(plant.seed + k * 91))),
                        6f, 4f, Color(0.96f, 0.78f, 0.82f, 0.85f * blossom),
                        depth = plant.x + plant.y + 0.4f)
                }
            }
        }
        // 野兽：在场个体（种群/食物链/迁徙决定数量，年龄决定体型），
        // 沿栖息地缓行；水生只在河道、候鸟掠空。
        for (animal in ecoAnimals) {
            // v0.4.2 行为驱动: 觅食/饮水(向河)/躲避(玩家近)/育幼(带崽)/歇息
            val pdx = animal.x - camWx; val pdy = animal.y - camWy
            val threat = kotlin.math.sqrt(pdx * pdx + pdy * pdy)
            val toRiver = if (animal.x - animal.y > 5f) -0.707f to 0.707f else 0.707f to -0.707f
            val pose = EcoBehavior.poseAt(animal, tSec, state.month, threat,
                toRiver.first, toRiver.second)
            iso.animal(animal, animal.x + pose.offsetX, animal.y + pose.offsetY, tSec, pose)
        }
        // v0.4.2 御剑过境: 筑基修士遁光掠空（策划每月约3.4次痕迹）
        if (SpiritRootNpc.flyoverNow(state)) {
            val fu = ((tSec * 0.045f) % 1.4f) - 0.2f
            val fx = camWx - 14f + fu * 28f; val fy = camWy - 9f + fu * 5f; val fz = 4.6f
            for (k in 0 until 7) {
                val kk = k / 7f
                iso.dot(V3(fx - kk * 2.6f, fy - kk * 0.5f, fz - kk * 0.12f),
                    16f - k * 1.8f, 6f - k * 0.6f,
                    Color(0.72f, 0.92f, 0.88f, 0.55f * (1f - kk)), depth = fx + fy + 8f)
            }
            iso.box(fx - 0.30f, fy - 0.05f, fz - 0.06f, 0.62f, 0.10f, 0.05f,
                rgb(210, 226, 232), depth = fx + fy + 8.1f) // 飞剑
            iso.box(fx - 0.09f, fy - 0.09f, fz, 0.18f, 0.18f, 0.52f,
                rgb(220, 232, 226), depth = fx + fy + 8.2f) // 剑上修士
            iso.dot(V3(fx, fy, fz + 0.62f), 8f, 8f, rgb(232, 196, 168), depth = fx + fy + 8.3f)
        }
        // 前景填充：篱笆/草垛/牛车/水缸/柴堆
        for (i in 0 until 7) iso.box(9.9f + i * 0.42f, 12.9f, 0f, 0.06f, 0.06f, 0.5f, rgb(120, 92, 60))
        iso.line(V3(9.9f, 12.93f, 0.38f), V3(12.5f, 12.93f, 0.38f), rgb(120, 92, 60), 2.5f, depth = 23f)
        for (i in 0 until 6) iso.box(1.2f + i * 0.42f, 13.1f, 0f, 0.06f, 0.06f, 0.5f, rgb(120, 92, 60))
        iso.line(V3(1.2f, 13.13f, 0.38f), V3(3.4f, 13.13f, 0.38f), rgb(120, 92, 60), 2.5f, depth = 15f)
        for ((hx, hy) in listOf(3.2f to 15.8f, 12.8f to 15.2f)) { // v0.3.8 草垛缩小+箍带,不再棕色帐篷锥
            iso.shadowEllipse(hx, hy, 19f, 9f)
            for (k in 0 until 9) {
                val a1 = k / 9f * 2f * PI.toFloat(); val a2 = (k + 1) / 9f * 2f * PI.toFloat()
                iso.poly(listOf(
                    V3(hx + cos(a1) * 0.44f, hy + sin(a1) * 0.44f, 0f),
                    V3(hx + cos(a2) * 0.44f, hy + sin(a2) * 0.44f, 0f),
                    V3(hx, hy, 0.84f)), rgb(200, 170, 104))
            }
            for (bt in listOf(0.32f, 0.62f)) for (k in 0 until 9) {
                val a1 = k / 9f * 2f * PI.toFloat(); val a2 = (k + 1) / 9f * 2f * PI.toFloat()
                val br = 0.44f * (1f - bt) + 0.012f
                iso.line(V3(hx + cos(a1) * br, hy + sin(a1) * br, 0.84f * bt),
                    V3(hx + cos(a2) * br, hy + sin(a2) * br, 0.84f * bt),
                    rgb(150, 120, 70), 1.8f, depth = hx + hy + 0.05f)
            }
        }
        run {
            // v0.3.5 牛车按人房比例缩小(旧轮径17≈人高成巨轮盖人): 车身0.86/轮径10.5/货袋收小
            val cx = 7.4f; val cy = 11.2f
            iso.shadow(cx - 0.43f, cy - 0.25f, 0.86f, 0.52f)
            iso.box(cx - 0.43f, cy - 0.25f, 0.30f, 0.86f, 0.50f, 0.22f, rgb(140, 104, 70))
            iso.box(cx - 0.43f, cy + 0.22f, 0.30f, 0.86f, 0.04f, 0.16f, rgb(122, 90, 58)) // 车帮
            for (sd in listOf(-1f, 1f)) {
                iso.dot(V3(cx + sd * 0.32f, cy + 0.28f, 0.24f), 10.5f, 10.5f, rgb(96, 66, 42), depth = cx + cy + 0.1f)
                iso.dot(V3(cx + sd * 0.32f, cy + 0.28f, 0.24f), 4f, 4f, rgb(70, 48, 30), depth = cx + cy + 0.11f)
                for (sp in listOf(-0.07f, 0f, 0.07f)) iso.line(
                    V3(cx + sd * 0.32f + sp, cy + 0.28f, 0.15f),
                    V3(cx + sd * 0.32f - sp, cy + 0.28f, 0.33f),
                    rgb(126, 92, 58), 1.6f, depth = cx + cy + 0.105f) // 轮辐
            }
            for (i in 0 until 4) iso.box(cx - 0.34f + i * 0.19f, cy - 0.16f, 0.52f,
                0.16f, 0.34f, 0.15f, rgb(214, 190, 130))
            iso.line(V3(cx + 0.43f, cy - 0.08f, 0.38f), V3(cx + 0.95f, cy - 0.20f, 0.22f),
                rgb(96, 66, 42), 2.8f, depth = cx + cy + 0.1f)
            iso.line(V3(cx + 0.43f, cy + 0.18f, 0.38f), V3(cx + 0.95f, cy + 0.06f, 0.22f),
                rgb(96, 66, 42), 2.8f, depth = cx + cy + 0.1f)
        }
        for ((gx, gy) in listOf(5.9f to 9.2f, 11.4f to 12.2f)) {
            iso.shadowEllipse(gx, gy, 14f, 6f)
            iso.box(gx - 0.22f, gy - 0.22f, 0f, 0.44f, 0.44f, 0.5f, rgb(96, 104, 112))
        }
        for (i in 0 until 5) iso.box(2.2f, 10.6f + i * 0.13f, 0.06f * (i % 2),
            0.85f, 0.11f, 0.11f, rgb(120, 88, 56))
        // 地面细节：碎石/枯草/积雪边缘确定性散布（layer2 地面层）。
        // v0.3.2：散布带向前景延伸（gy 上限 23->29，盖住画面下四分之一），
        // 冬日细节改枯草簇线条+碎石+雪缘亮斑，旧版半透明灰点在雪地上几乎看不见。
        for (i in 0 until 300) {
            val gx = -2f + SceneDynamics.hash01(i * 37 + 11) * 33f
            val gy = -1f + SceneDynamics.hash01(i * 53 + 7).let { it * it * 0.55f + it * 0.45f } * 27f + 2f // 偏前景密布
            val o = iso.p(V3(gx, gy, 0f))
            if (o.x < -20f || o.x > w + 20f || o.y < 0f || o.y > h) continue
            val kindD = i % 3
            val colD = when {
                winter && kindD == 0 -> rgb(178, 184, 184).copy(alpha = 0.85f) // v0.4.3 碎石/雪缘阴影加深
                winter && kindD == 1 -> rgb(172, 148, 100).copy(alpha = 0.85f) // 枯草
                winter -> rgb(248, 250, 250).copy(alpha = 0.50f) // v0.4.3 积雪亮斑提亮
                kindD == 0 -> rgb(150, 146, 138)
                kindD == 1 -> rgb(92, 140, 72)
                else -> rgb(120, 128, 84)
            }
            if (kindD == 1) {
                for (k in listOf(-1, 1)) iso.line(V3(gx, gy, 0.01f),
                    V3(gx + k * 0.07f, gy + 0.03f, if (winter) 0.15f else 0.20f), colD, 1.7f,
                    depth = gx + gy, layer = 2)
            } else iso.dot(V3(gx, gy, 0.015f), 4.0f + (i % 4) * 1.2f, 2.2f + (i % 3) * 0.8f,
                colD, depth = gx + gy, layer = 2)
        }
        // 前景生活带：冻塘裂纹/菜畦雪垄/柴垛/鸡群/石灯/框景松，前景不再空网格。
        run {
            // v0.3.7 冻塘缩小+冰色中性化+雪缘: 旧 rx120 蓝冰椭圆成左下淡紫大盘压住宅
            iso.dot(V3(11.6f, 16.4f, 0.014f), 96f, 43f,
                if (winter) rgb(202, 196, 178) else rgb(150, 168, 140), depth = 26.8f, layer = 2) // v0.4.2 塘岸枯草环过渡
            iso.dot(V3(11.6f, 16.4f, 0.016f), 88f, 39f,
                if (winter) rgb(226, 230, 228) else rgb(150, 168, 140), depth = 26.9f, layer = 2)
            iso.dot(V3(11.6f, 16.4f, 0.018f), 62f, 27f, // v0.3.8 冻塘再缩
                if (winter) rgb(208, 214, 216) else rgb(92, 140, 166), depth = 27f, layer = 2) // v0.3.8 冰色中性
            for (k in 0 until 7) {
                val a = k * 0.9f
                iso.line(V3(11.6f, 16.4f, 0.026f),
                    V3(11.6f + cos(a) * (0.45f + (k % 3) * 0.22f), 16.4f + sin(a) * 0.36f, 0.026f), // v0.3.7 裂纹随塘缩小
                    if (winter) rgb(240, 246, 250) else rgb(190, 224, 240), 1.7f, depth = 27.1f, layer = 2)
            }
            for (r in 0 until 4) for (c in 0 until 6) { // 菜畦雪垄
                val gx = 0.6f + c * 0.62f; val gy = 15.6f + r * 0.55f
                iso.poly(listOf(V3(gx, gy, 0.016f), V3(gx + 0.5f, gy, 0.016f),
                    V3(gx + 0.5f, gy + 0.4f, 0.016f), V3(gx, gy + 0.4f, 0.016f)),
                    if (winter) rgb(222, 223, 221) else rgb(104, 156, 80), // v0.3.8二轮 菜畦中性 // v0.3.7 菜畦冬色去青
                    depth = gx + gy, raw = true, layer = 2)
                iso.line(V3(gx + 0.05f, gy + 0.2f, 0.03f), V3(gx + 0.45f, gy + 0.2f, 0.03f),
                    if (winter) rgb(244, 248, 250) else rgb(76, 128, 60), 2.2f, depth = gx + gy, layer = 2)
            }
            // 前景雪路与田垄：大面积连续纹理，避免底部只剩空雪网格
            for (k in 0 until 9) {
                val t = k / 8f
                iso.poly(listOf(V3(4.7f + t * 5.8f, 18.6f - t * 3.9f, 0.019f),
                    V3(6.0f + t * 5.8f, 18.9f - t * 3.9f, 0.019f),
                    V3(6.45f + t * 5.8f, 17.55f - t * 3.9f, 0.019f),
                    V3(5.15f + t * 5.8f, 17.25f - t * 3.9f, 0.019f)),
                    if (winter) rgb(198, 200, 198) else rgb(176, 154, 118), // v0.3.9 雪路压实冷灰,旧色渲染成薄荷绿带(诊断定位)
                    depth = 24f, raw = true, layer = 2)
            }
            for (r in 0 until 4) iso.line(V3(9.2f, 15.1f + r * 0.72f, 0.024f), // v0.3.5
                V3(14.8f, 14.0f + r * 0.72f, 0.024f),
                if (winter) rgb(238, 244, 248) else rgb(86, 132, 66), 3.2f,
                depth = 25f, layer = 2)
            for (i in 0 until 6) iso.box(5.4f, 16.8f + (i % 3) * 0.16f, 0.14f * (i / 3),
                1.05f, 0.13f, 0.13f, rgb(122, 90, 58)) // 柴垛
            if (winter) iso.box(5.38f, 16.78f, 0.28f, 1.09f, 0.50f, 0.05f, rgb(240, 242, 240)) // 柴垛积雪
            for (k in 0 until 5) { // 鸡群
                val cxk = 6.9f + SceneDynamics.hash01(k * 31 + 4) * 1.6f
                val cyk = 15.4f + SceneDynamics.hash01(k * 47 + 9) * 1.1f
                iso.shadowEllipse(cxk, cyk, 7f, 3f)
                iso.dot(V3(cxk, cyk, 0.13f), 8f, 6f, if (k % 2 == 0) rgb(232, 226, 214) else rgb(168, 104, 62),
                    depth = cxk + cyk + 0.05f)
                iso.dot(V3(cxk + 0.09f, cyk + 0.03f, 0.24f), 3.6f, 3.6f, rgb(196, 64, 52),
                    depth = cxk + cyk + 0.06f)
            }
            iso.box(8.55f, 17.3f, 0f, 0.14f, 0.14f, 0.62f, rgb(148, 144, 136)) // 石灯
            iso.box(8.44f, 17.19f, 0.62f, 0.36f, 0.36f, 0.30f, rgb(158, 154, 146))
            if (lit) iso.dot(V3(8.62f, 17.37f, 0.77f), 15f, 15f,
                Color(1f, 0.72f, 0.34f, 0.75f), depth = 26.2f)
            iso.roofLite(8.36f, 17.11f, 0.92f, 0.52f, 0.52f, 0.20f, rgb(120, 122, 124))
            iso.tree(0.2f, 17.6f, 1.45f, true, 77, rgb(44, 92, 56)) // 框景松
            iso.tree(14.6f, 15.0f, 1.30f, true, 78, rgb(44, 92, 56))
            for (k in 0 until 16) { // 雪地脚印小径通向村口
                val t = k / 15f
                iso.dot(V3(7.6f - t * 1.8f + (if (k % 2 == 0) 0.09f else -0.09f), 18.2f - t * 4.6f, 0.02f),
                    5.5f, 3.2f, if (winter) rgb(196, 206, 214) else rgb(150, 132, 104),
                    depth = 20f, layer = 2)
            }
        }
        // 南前景生活带（v0.3.2）：旧前景元素多在 x+y<28，投影后落在画面中段，
        // 下四分之一只剩平灰。此带按初始相机投影落在 x+y 30~34：田块雪垄/土路车辙/
        // 篱笆/草垛/柴堆/冰洼/框景松，全程序化，村南田野语义。
        run {
            val plotCols = if (winter) listOf(rgb(226, 222, 210), rgb(228, 224, 212), rgb(224, 220, 208)) // 暖土雪田近色 // v0.3.9 前景田加对比读作田块不再空灰 // v0.3.8二轮 前景田全中性防量化奶黄 // v0.3.8 前景田块加对比,旧近雪色看不见成空灰 // v0.3.5
                else listOf(rgb(198, 170, 86), rgb(150, 168, 84), rgb(176, 150, 74))
            val plots = listOf(
                floatArrayOf(9.5f, 21.5f, 4.0f, 2.5f), floatArrayOf(13.2f, 19.2f, 3.8f, 2.3f),
                floatArrayOf(16.8f, 16.2f, 3.4f, 2.2f),
                // v0.3.7 补左右下角田块(按初始相机投影落在下四分之一两角),底部不再整片空灰
                floatArrayOf(13.0f, 19.8f, 3.6f, 2.4f), floatArrayOf(17.6f, 15.0f, 3.4f, 2.2f)) // v0.3.7二轮 田块内移进画面
            plots.forEachIndexed { pi, (px0, py0, pdx, pdy) ->
                val cc = plotCols[pi % 3]
                iso.poly(listOf(V3(px0, py0, 0.015f), V3(px0 + pdx, py0, 0.015f),
                    V3(px0 + pdx, py0 + pdy, 0.015f), V3(px0, py0 + pdy, 0.015f)),
                    cc, depth = px0 + py0, raw = true, layer = 2)
                for (r in 1..2) { // v0.3.5 前景田纹减半
                    val ry = py0 + pdy * r / 3f
                    iso.line(V3(px0 + 0.08f, ry, 0.022f), V3(px0 + pdx - 0.08f, ry, 0.022f),
                        if (winter) rgb(238, 240, 238) else shade(cc, 0.78f), if (winter) 1.2f else 2.6f, // v0.3.6
                        depth = px0 + py0 + 0.1f, layer = 2)
                }
            }
            // 土路向南延续 + 车辙 + 脚印
            iso.poly(listOf(V3(12.85f, 16.75f, 0.018f), V3(11.95f, 17.65f, 0.018f),
                V3(15.45f, 21.15f, 0.018f), V3(16.35f, 20.25f, 0.018f)),
                if (winter) rgb(202, 201, 198) else rgb(182, 164, 134), // v0.3.8二轮 南土路中性
                depth = 29f, raw = true, layer = 2)
            for (sd in listOf(-0.22f, 0.22f)) iso.line(
                V3(12.4f + sd, 17.2f - sd, 0.024f), V3(15.9f + sd, 20.7f - sd, 0.024f),
                if (winter) rgb(176, 166, 146) else rgb(150, 132, 104), 2.4f,
                depth = 29.1f, layer = 2)
            for (k in 0 until 10) {
                val t = k / 9f
                iso.dot(V3(12.7f + t * 3.2f + (if (k % 2 == 0) 0.10f else -0.10f),
                    17.0f + t * 3.2f, 0.026f), 5f, 3f,
                    if (winter) rgb(188, 194, 196) else rgb(150, 132, 104),
                    depth = 29.2f, layer = 2)
            }
            // 篱笆两段（左下沿田边、右下沿路边）
            for (k in 0..7) {
                val fx = 9.2f + k * 0.48f
                iso.line(V3(fx, 21.2f, 0f), V3(fx, 21.2f, 0.46f), rgb(120, 92, 60), 3f,
                    depth = fx + 21.2f)
            }
            for (fz in listOf(0.20f, 0.38f)) iso.line(V3(9.2f, 21.2f, fz),
                V3(12.56f, 21.2f, fz), rgb(120, 92, 60), 2.4f, depth = 31f)
            for (k in 0..6) {
                val fy = 13.4f + k * 0.48f
                iso.line(V3(17.4f, fy, 0f), V3(17.4f, fy, 0.46f), rgb(120, 92, 60), 3f,
                    depth = 17.4f + fy)
            }
            for (fz in listOf(0.20f, 0.38f)) iso.line(V3(17.4f, 13.4f, fz),
                V3(17.4f, 16.28f, fz), rgb(120, 92, 60), 2.4f, depth = 31f)
            // 草垛两座 + 柴堆 + 冰洼
            for ((hx, hy) in listOf(12.0f to 19.6f, 16.8f to 15.9f)) { // v0.3.8 草垛缩小+箍带
                iso.shadowEllipse(hx, hy, 20f, 9f)
                for (k in 0 until 9) {
                    val a1 = k / 9f * 2f * PI.toFloat(); val a2 = (k + 1) / 9f * 2f * PI.toFloat()
                    iso.poly(listOf(
                        V3(hx + cos(a1) * 0.46f, hy + sin(a1) * 0.46f, 0f),
                        V3(hx + cos(a2) * 0.46f, hy + sin(a2) * 0.46f, 0f),
                        V3(hx, hy, 0.88f)), if (winter) rgb(192, 168, 112) else rgb(206, 176, 96))
                }
                for (bt in listOf(0.32f, 0.62f)) for (k in 0 until 9) {
                    val a1 = k / 9f * 2f * PI.toFloat(); val a2 = (k + 1) / 9f * 2f * PI.toFloat()
                    val br = 0.46f * (1f - bt) + 0.012f
                    iso.line(V3(hx + cos(a1) * br, hy + sin(a1) * br, 0.88f * bt),
                        V3(hx + cos(a2) * br, hy + sin(a2) * br, 0.88f * bt),
                        rgb(146, 118, 70), 1.8f, depth = hx + hy + 0.05f)
                }
            }
            for (i in 0 until 6) iso.box(14.6f, 17.9f + (i % 3) * 0.16f, 0.14f * (i / 3),
                1.05f, 0.13f, 0.13f, rgb(122, 90, 58))
            if (winter) iso.box(14.58f, 17.88f, 0.28f, 1.09f, 0.50f, 0.05f, rgb(240, 242, 240))
            iso.dot(V3(13.9f, 19.4f, 0.02f), 44f, 19f,
                if (winter) rgb(206, 215, 219) else rgb(110, 156, 180), depth = 32f, layer = 2) // v0.3.7 冰洼缩小中性化
            for (k in 0 until 5) {
                val a = k * 1.25f
                iso.line(V3(13.9f, 19.4f, 0.028f),
                    V3(13.9f + cos(a) * 0.55f, 19.4f + sin(a) * 0.38f, 0.028f),
                    rgb(240, 246, 250), 1.6f, depth = 32.1f, layer = 2)
            }
            iso.tree(17.7f, 14.7f, 1.35f, true, 79, rgb(44, 92, 56)) // 右下框景松
        }
        // v0.3.7 前景散布加密: 南带枯草/碎石/雪斑大一号(近景透视),只落在下部画面
        for (i in 0 until 90) { // v0.3.8 散布减量抵草垛箍带图元
            val gx = 8f + SceneDynamics.hash01(i * 61 + 13) * 16f
            val gy = 14f + SceneDynamics.hash01(i * 71 + 19) * 16f
            val o = iso.p(V3(gx, gy, 0f))
            if (o.x < -20f || o.x > w + 20f || o.y < h * 0.60f || o.y > h + 10f) continue
            val kindD = i % 3
            val colD = when {
                winter && kindD == 0 -> rgb(188, 192, 190).copy(alpha = 0.85f)
                winter && kindD == 1 -> rgb(166, 140, 94).copy(alpha = 0.9f)
                winter -> rgb(242, 245, 247).copy(alpha = 0.38f)
                kindD == 0 -> rgb(150, 146, 138)
                kindD == 1 -> rgb(92, 140, 72)
                else -> rgb(120, 128, 84)
            }
            if (kindD == 1) {
                for (k in listOf(-1, 0, 1)) iso.line(V3(gx, gy, 0.01f),
                    V3(gx + k * 0.09f, gy + 0.04f, if (winter) 0.20f else 0.26f), colD, 2.0f,
                    depth = gx + gy, layer = 2)
            } else iso.dot(V3(gx, gy, 0.015f), 7.5f + (i % 4) * 2.0f, 4.0f + (i % 3) * 1.2f, // v0.3.8 前景散布大一号
                colD, depth = gx + gy, layer = 2)
        }
        // 小人群（Crowd 归一化坐标映射到等距街区）
        val drawnAt = mutableListOf<Pair<Float, Float>>()
        for (agent in agents) {
            var pos = Crowd.posAt(agent, tSec)
            var npcSpeed = com.wanshi.game.PathSpeed.WALK_BASE_MS.toFloat()
            if (agent.action == Crowd.CrowdAction.WALK) {
                // NPC 日程同套 A* 寻路+地表速度（与玩家同规则，路线缓存）
                val route = npcRouteCache.getOrPut(Triple(agent.seed, l1Seed, winter)) {
                    com.wanshi.game.PathSpeed.route(l1Seed,
                        1.4 + agent.x0 * 33.0, 3.8 + (agent.laneY - 0.58) * 57.0,
                        1.4 + agent.x1 * 33.0, 3.8 + (agent.laneY - 0.58) * 57.0, winter)
                }
                if (route != null && route.lengthM > 1.0 && route.seconds > 0) {
                    npcSpeed = (route.lengthM / route.seconds).toFloat()
                    val period = route.seconds * 2
                    val tt = ((tSec + agent.phase * period) % period).toDouble()
                    val dist = if (tt < route.seconds) tt / route.seconds * route.lengthM
                        else (2 - tt / route.seconds) * route.lengthM
                    val (rx, ry) = com.wanshi.game.PathSpeed.pointAt(route, dist)
                    val facing = if (tt < route.seconds) pos.facing else -pos.facing
                    pos = Crowd.Pos(((rx - 1.4) / 33.0).toFloat(),
                        (0.58 + (ry - 3.8) / 57.0).toFloat(), facing, true)
                }
            }
            val must = agent.eventTag == "命名" || highlightSeed == agent.seed
            // v0.3.6 人群照空间版摊开: 普通路人按种子确定性抖动 +-0.22 破除
            // 同点叠团(命名/选中不抖, 点选/名牌语义不变), 间距门槛 0.55->0.78。
            val jx = if (must || agent.action == Crowd.CrowdAction.WALK) 0f else (SceneDynamics.hash01(agent.seed * 37 + 5) - 0.5f) * 0.44f // 施工线12: 路由NPC不抖动离径穿墙
            val jy = if (must || agent.action == Crowd.CrowdAction.WALK) 0f else (SceneDynamics.hash01(agent.seed * 53 + 9) - 0.5f) * 0.44f
            val wx = 1.4f + pos.x * 33f + jx
            val wy = 3.8f + (pos.y - 0.58f) * 57f + jy
            if (!must && drawnAt.any { (ox, oy) -> val ddx = wx - ox; val ddy = wy - oy; ddx * ddx + ddy * ddy < 0.61f }) continue
            drawnAt += wx to wy
            iso.person(agent, wx, wy, tSec, pos.facing, highlightSeed == agent.seed, npcSpeed)
        }
        // 玩家也是场景骨骼小人（金圈+名牌），不再平面贴片叠加。
        if (playerAgent != null) {
            val wx = 1.4f + playerX * 33f
            val wy = 3.8f + (playerY - 0.58f) * 57f
            // 腾空落点影与接触影1571同口径: alpha=shadowAlpha*0.9375
            // (晴正午0.32*0.9375=0.30逐值不变); 旧版恒0.30是把晴正午
            // 值冻死, 雨正午建筑/接触影0.057而落点影0.30(5.26倍)、
            // 晴朔夜接触影0.013而落点影仍0.30(22.9倍)成夜里浮黑斑
            // 两套真值。位置仍正下方判落点不动(影向量偏移另刀),
            // 尺寸随高度/alpha地板真机校准另刀, 金圈高亮仍标玩家。
            if (playerAltM > 0.1f) iso.dot(V3(wx, wy, 0.02f), 16f, 7f,
                Color(0.1f, 0.12f, 0.1f, iso.shadowAlpha * 0.9375f),
                depth = wx + wy - 0.1f) // 地面投影判落点
            iso.zLift = playerAltM / 2.615f
            iso.person(playerAgent, wx, wy, tSec, playerFacing, true,
                if (playerSpeedMs > 0f) playerSpeedMs else 1.17f)
            iso.zLift = 0f
        }
        // 玩家寻路路径线+终点脉冲标记
        iso.dynamicMark = true // fix-0827: 路径/脉冲动态
        if (pathIso.size > 1) {
            for (i in 0 until pathIso.size - 1) {
                val (ax, ay) = pathIso[i]; val (bx, by) = pathIso[i + 1]
                iso.line(V3(ax, ay, 0.05f), V3(bx, by, 0.05f),
                    Color(0.95f, 0.78f, 0.35f, 0.85f), 3.5f, depth = ax + ay + 0.05f)
                iso.dot(V3(ax, ay, 0.05f), 7f, 4f,
                    Color(0.95f, 0.78f, 0.35f, 0.9f), depth = ax + ay + 0.06f)
            }
            val (ex, ey) = pathIso.last()
            val pulse = 1f + 0.25f * kotlin.math.sin(tSec * 4f)
            iso.dot(V3(ex, ey, 0.06f), 20f * pulse, 10f * pulse,
                Color(0.95f, 0.78f, 0.35f, 0.35f), depth = ex + ey + 0.07f)
        }
        iso.dynamicMark = false
        iso.flush(this)
        // v0.4.4 真纹理地面细节（assets 地面纹理低透明平铺，季节切换雪/草）；
        // 地面纹理alpha随ambient门禁与1543天空纹理同类: 旧版恒0.045, 地面/
        // 建筑已随ambient(1535天气+时辰)压暗而纹理不随, 夜/雨相对对比涨
        // 1.49-1.86倍成浮在暗地面上的亮平铺; alpha*=min(ambient,1), 晴昼
        // ambient>=1逐值不变, 夜/雨随地面同比例退让(量级真机校准另刀)。
        com.wanshi.game.AssetPack.texture(
            if (season == Seasons.Season.WINTER || weather == Weather.Kind.SNOW)
                "ground_snow" else "ground_grass")?.let { gnd ->
            val tile = 256
            var ty = (h * 0.38f).toInt()
            while (ty < h.toInt()) {
                var tx = 0
                while (tx < w.toInt()) {
                    drawImage(gnd, dstOffset = androidx.compose.ui.unit.IntOffset(tx, ty),
                        dstSize = androidx.compose.ui.unit.IntSize(tile, tile), alpha = 0.045f * ambient.coerceAtMost(1f)) // 降透明免平铺棋盘接缝
                    tx += tile
                }
                ty += tile
            }
        }
        // 直绘色ambient门禁与1615 dot同类: 雨雪两份(天象220/170+spec90/70,1619)
        // +全屏雾罩/spec雾团/春瓣秋叶(1623)色恒定不随ambient, 夜雾ambient0.61
        // 雾色浮1.48倍/春夜瓣浮1.31倍; 色*=min(ambient,1)与dot/脊带同口径, alpha/
        // 数量/几何不变(双份密度/雾罩alpha量级另刀, 萤火自发光例外不收)。
        val directScale = ambient.coerceAtMost(1f)
        // 天象：太阳/月亮随昼夜轨迹、云层漂移、雨雪粒子（密度随天气）
        run {
            val dayFrac = ((fracHour - 6f) / 12f).coerceIn(0f, 1f)
            if (fracHour in 5.5f..18.5f) {
                val sx = w * (0.08f + dayFrac * 0.84f)
                val sy = h * (0.16f - kotlin.math.sin(dayFrac * 3.14159f) * 0.10f) // v0.4.2 太阳只在天际,不压场景
                drawCircle(Color(1f, 0.85f, 0.45f, 0.22f), 22f, Offset(sx, sy))
                drawCircle(Color(1f, 0.92f, 0.62f, 0.95f), 11f, Offset(sx, sy))
            } else {
                val nightFrac = (((fracHour + 24f - 18.5f) % 24f) / 11f).coerceIn(0f, 1f)
                val mx = w * (0.1f + nightFrac * 0.8f)
                val my = h * (0.26f - kotlin.math.sin(nightFrac * 3.14159f) * 0.18f)
                drawCircle(Color(0.92f, 0.94f, 0.98f, 0.95f), 13f, Offset(mx, my))
                drawCircle(skyTop.copy(alpha = 0.85f), 11f, Offset(mx + 6f, my - 3f)) // 月相
            }
            // 云层（确定性漂移，阴雨更厚）
            val cloudAlpha = when (weather) {
                Weather.Kind.RAIN, Weather.Kind.SNOW -> 0.55f
                Weather.Kind.CLOUDY, Weather.Kind.FOG -> 0.42f
                else -> 0.12f
            }
            // 云色天气门禁与主画面同口径: BlackboardSky cloudBase=lerp(白,
            // 0x8A929C,cloudDarkness)(晴.08/阴.38/雨.62/雪.30/雾.10); 旧版只看
            // lit二值, 雨午纯白云0.96盖灰压天空两套真值, 晴昼差<=0.006/晴夜
            // 逐值不变(夜缩放.436/.456/.516保旧夜云色, 云团数/alpha量级另刀)。
            val cloudDark = when (weather) {
                Weather.Kind.SUNNY -> 0.08f; Weather.Kind.CLOUDY -> 0.38f
                Weather.Kind.RAIN -> 0.62f; Weather.Kind.SNOW -> 0.30f
                Weather.Kind.FOG -> 0.10f
            }
            val cbR = 1f + (0.541f - 1f) * cloudDark
            val cbG = 1f + (0.573f - 1f) * cloudDark
            val cbB = 1f + (0.612f - 1f) * cloudDark
            // 云色昼夜连续缩放与主画面同口径: BlackboardSky cloudTint=
            // scaleC(cloudBase,0.34+0.66*max(dayF,nightF*0.12)); 旧版lit二值
            // 晨7.23时/昏17.29时云亮度瞬跳2.19倍, dayF以同作用域dayFrac正弦
            // (太阳sy同式)代, 正午逐值不变/夜0.34, 月光项无月高在域另刀。
            // 夜项补齐: 1555时discT未入域故只落dayF项, 深夜云恒0.34而
            // 主画面nightF=1时0.34+0.66*0.12=0.4192两套真值; 1575 discT
            // 入同作用域后以(1-discT)代nightF(深夜1/正午0两端点逐值同,
            // 晨昏半时近似), 正午/晨昏端点逐值不变, 深夜云随夜光抬升。
            // discT原定义在sky-1575(日月盘交叉淡入), 该包合入时链上下文
            // 脱节被跳过; 此处按1575原式补定义供云夜项使用, 日月盘本体另刀。
            val discT = minOf((fracHour - 5.5f) * 2f, (18.5f - fracHour) * 2f, 1f)
                .coerceIn(0f, 1f)
            val cloudScale = 0.34f + 0.66f * maxOf(sin(dayFrac * PI.toFloat()),
                (1f - discT) * 0.12f)
            for (k in 0 until 7) {
                val cxp = ((SceneDynamics.hash01(k * 31 + 7) * 1.3f +
                    tSec * 0.004f * (1 + k % 3)) % 1.3f - 0.15f) * w
                val cyp = h * (0.02f + SceneDynamics.hash01(k * 17 + 3) * 0.08f) // v0.4.2 云只在顶部
                val cr = 20f + SceneDynamics.hash01(k * 13) * 26f // v0.4.2 云团收小
                val cc = Color(cbR * cloudScale, cbG * cloudScale,
                    cbB * cloudScale, cloudAlpha)
                drawCircle(cc, cr, Offset(cxp, cyp))
                drawCircle(cc, cr * 0.7f, Offset(cxp + cr * 0.8f, cyp + 6f))
                drawCircle(cc, cr * 0.6f, Offset(cxp - cr * 0.8f, cyp + 8f))
            }
            // 雨丝/雪花粒子（风向倾斜，循环下落）
            if (weather == Weather.Kind.RAIN) {
                for (k in 0 until 220) {
                    val rx = (SceneDynamics.hash01(k * 41) * w +
                        tSec * 130f) % (w + 60f) - 30f
                    val ry = (SceneDynamics.hash01(k * 53) * h + tSec * 620f) % h
                    drawLine(Color(0.75f * directScale, 0.85f * directScale, 0.95f * directScale, 0.45f),
                        Offset(rx, ry), Offset(rx - 5f, ry + 17f), 1.6f)
                }
            } else if (weather == Weather.Kind.SNOW) {
                for (k in 0 until 170) {
                    val rx = (SceneDynamics.hash01(k * 41) * w +
                        kotlin.math.sin(tSec * 0.9f + k) * 22f + tSec * 26f) % (w + 40f) - 20f
                    val ry = (SceneDynamics.hash01(k * 53) * h + tSec * 74f) % h
                    drawCircle(Color(directScale, directScale, directScale, 0.8f),
                        1.8f + SceneDynamics.hash01(k * 7) * 2.4f, Offset(rx, ry))
                }
            } else if (weather == Weather.Kind.FOG) {
                drawRect(Color(0.88f * directScale, 0.90f * directScale, 0.90f * directScale, 0.20f), size = size)
            }
        }
        // 命名 NPC 名牌：量宽 -> 钳位 -> 避让 -> 绘制（hud B 段，s≈183@2400x1080 复算）。
        // 旧缺陷：避让在未钳位坐标上算、绘制钳位撤销避让、阈值固定 2.6s 非实测宽、字号封顶 46px。
        run {
            val labelAgents = agents.filter { it.eventTag == "命名" || highlightSeed == it.seed }.take(4) + // 名牌限量防满屏
                listOfNotNull(playerAgent?.copy(name = playerAgent.name + "（你）"))
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER
                setShadowLayer(2f, 0f, 1f, android.graphics.Color.BLACK)
            }
            val bg = android.graphics.Paint().apply { isAntiAlias = true }
            class Plate(var cx: Float, var cy: Float, var tw: Float, val th: Float,
                        var name: String, val isPlayer: Boolean, val textSize: Float)
            val plates = labelAgents.map { a ->
                val isPlayer = playerAgent != null && a.seed == playerAgent.seed
                val pos = Crowd.posAt(a, tSec)
                val px = if (isPlayer) playerX else pos.x
                val py = if (isPlayer) playerY else pos.y
                val o = iso.p(V3(1.4f + px * 33f, 3.8f + (py - 0.58f) * 57f, 1.02f)) // 名牌随放大人物头顶
                // 字号封顶 46->34px（s≈183 时 0.24s≈44 仍封顶 34，3 字牌宽约 122px）
                val ts = maxOf(24f, iso.s * if (isPlayer) 0.22f else 0.24f).coerceAtMost(34f)
                paint.textSize = ts
                val tw = paint.measureText(a.name) + ts * 0.6f
                // 先钳位再避让：右预留 150 改为右上菜单区 cy 下限（cx>w-360 时 cy>=ts+150）
                val cx = o.x.coerceIn(tw / 2 + 4f, maxOf(tw / 2 + 4f, w - tw / 2 - 8f))
                val minCy = if (cx > w - 360f) ts + 150f else ts + 8f
                Plate(cx, o.y.coerceAtLeast(minCy), tw, ts * 1.52f, a.name, isPlayer, ts)
            }.sortedByDescending { it.isPlayer } // 玩家块优先级最高先放
            val placed = mutableListOf<Plate>()
            for (p in plates) {
                val origCy = p.cy
                var guard = 0
                while (guard++ < 24) {
                    val hit = placed.firstOrNull {
                        kotlin.math.abs(it.cx - p.cx) < (it.tw + p.tw) / 2 + 4f &&
                            kotlin.math.abs(it.cy - p.cy) < (it.th + p.th) / 2 + 4f
                    } ?: break
                    p.cy -= p.th + 4f // 包围盒相交则上抬一牌高
                    val minCy = if (p.cx > w - 360f) p.textSize + 150f else p.textSize + 8f
                    if (p.cy < minCy) { // 顶到上限改横移至已放块右侧再钳位
                        p.cx = (hit.cx + hit.tw / 2 + p.tw / 2 + 8f)
                            .coerceIn(p.tw / 2 + 4f, maxOf(p.tw / 2 + 4f, w - p.tw / 2 - 8f))
                        p.cy = origCy
                    }
                }
                if (placed.any {
                        kotlin.math.abs(it.cx - p.cx) < (it.tw + p.tw) / 2 + 4f &&
                            kotlin.math.abs(it.cy - p.cy) < (it.th + p.th) / 2 + 4f
                    }) { // 仍相交降为首字+省略，不叠字优先于全名
                    p.name = p.name.take(1) + "…"
                    paint.textSize = p.textSize
                    p.tw = paint.measureText(p.name) + p.textSize * 0.6f
                    p.cx = p.cx.coerceIn(p.tw / 2 + 4f, maxOf(p.tw / 2 + 4f, w - p.tw / 2 - 8f))
                }
                placed += p
            }
            with(drawContext.canvas.nativeCanvas) {
                for (p in plates) {
                    paint.textSize = p.textSize
                    paint.color = if (p.isPlayer) android.graphics.Color.rgb(255, 224, 150)
                        else android.graphics.Color.rgb(240, 230, 210)
                    bg.color = android.graphics.Color.argb(if (p.isPlayer) 150 else 160, 13, 18, 15)
                    drawRoundRect(p.cx - p.tw / 2, p.cy - p.textSize - p.textSize * 0.22f,
                        p.cx + p.tw / 2, p.cy + p.textSize * 0.30f, p.textSize * 0.4f, p.textSize * 0.4f, bg)
                    if (!p.isPlayer) { // 可交互高亮: 金边+感叹点
                        val stroke = android.graphics.Paint().apply {
                            style = android.graphics.Paint.Style.STROKE; strokeWidth = 2.5f
                            color = android.graphics.Color.rgb(216, 184, 120); isAntiAlias = true }
                        drawRoundRect(p.cx - p.tw / 2, p.cy - p.textSize - p.textSize * 0.22f,
                            p.cx + p.tw / 2, p.cy + p.textSize * 0.30f, p.textSize * 0.4f, p.textSize * 0.4f, stroke)
                    }
                    drawText(p.name, p.cx, p.cy, paint)
                }
            }
        }
        // 天气粒子
        val spec = SceneDynamics.particleSpec(weather, season, fracHour)
        when (spec.kind) {
            SceneDynamics.ParticleKind.RAIN -> for (i in 0 until spec.count) {
                val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                drawLine(Color(0.749f * directScale, 0.847f * directScale, 0.910f * directScale, spec.alpha),
                    Offset(px * w, py * h), Offset(px * w - 5f, py * h + h * 0.035f),
                    strokeWidth = spec.size, cap = StrokeCap.Round)
            }
            SceneDynamics.ParticleKind.SNOW -> for (i in 0 until spec.count) {
                val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                drawCircle(Color(directScale, directScale, directScale, spec.alpha),
                    spec.size * (0.6f + SceneDynamics.hash01(i + 50)), Offset(px * w, py * h))
            }
            SceneDynamics.ParticleKind.FOG -> for (i in 0 until spec.count) {
                val fx = SceneDynamics.mistX(state.location.hashCode() + i * 31, tSec)
                val fy = h * (0.30f + SceneDynamics.hash01(i + 60) * 0.5f)
                drawOval(Color(0.894f * directScale, 0.910f * directScale, 0.886f * directScale, spec.alpha),
                    topLeft = Offset(fx * w - w * 0.35f, fy),
                    size = androidx.compose.ui.geometry.Size(w * 0.7f, h * 0.10f))
            }
            SceneDynamics.ParticleKind.PETAL, SceneDynamics.ParticleKind.LEAF -> {
                val color = if (spec.kind == SceneDynamics.ParticleKind.PETAL)
                    Color(0.949f * directScale, 0.769f * directScale, 0.831f * directScale)
                else Color(0.847f * directScale, 0.604f * directScale, 0.290f * directScale)
                for (i in 0 until spec.count) {
                    val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                    drawOval(color.copy(alpha = spec.alpha), topLeft = Offset(px * w, py * h),
                        size = androidx.compose.ui.geometry.Size(spec.size * 1.6f, spec.size * 0.8f))
                }
            }
            SceneDynamics.ParticleKind.FIREFLY -> for (i in 0 until spec.count) {
                val (px, py) = SceneDynamics.particlePos(i, tSec, spec.speed)
                val blink = 0.3f + 0.7f * (0.5f + 0.5f * sin(tSec * 2.6f + i * 2.3f))
                drawCircle(Color(0xFFE8F090).copy(alpha = spec.alpha * blink),
                    spec.size, Offset(px * w, py * h * 0.75f + h * 0.2f))
            }
            SceneDynamics.ParticleKind.NONE -> {}
        }
        // v0.4.0 帧时间 overlay（性能验收，真机截图读数；不砍内容）
        val frameMs = (System.nanoTime() - frameStartNs) / 1_000_000f
        IsoDrawStats.frameMsEma = if (IsoDrawStats.frameMsEma == 0f) frameMs
            else IsoDrawStats.frameMsEma * 0.9f + frameMs * 0.1f
        if (frameMs > IsoDrawStats.frameMsMax) IsoDrawStats.frameMsMax = frameMs
        if (IsoDrawStats.showOverlay) with(drawContext.canvas.nativeCanvas) {
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.argb(200, 255, 240, 200)
                textSize = 30f; isAntiAlias = true
                setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
            }
            drawText("帧 %.1fms 峰%.1f 图元%d 批%d".format(
                IsoDrawStats.frameMsEma, IsoDrawStats.frameMsMax,
                IsoDrawStats.lastFramePrimitives, IsoDrawStats.lastFrameBatches), 18f, h - 18f, paint)
        }
    }
}
