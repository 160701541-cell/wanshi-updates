package com.wanshi.game.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.wanshi.game.Crowd
import com.wanshi.game.GameState
import com.wanshi.game.SceneDynamics
import com.wanshi.game.Weather
import com.wanshi.game.WorldGen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * HD-2D 村落渲染层（2026-12-21 真3D档倒下后主线第一刀）。
 *
 * 精灵全部由已备真 GLB 资产离线渲染（house out4 三档 / 人物 v6 / 家畜 v4），
 * 正交方位45°仰角40°、饱和×0.78、WebP 存 assets/hd2d/。不是手绘、不是 AI 图。
 * 与 IsoProceduralScene 同签名，Village3DScene 回退分支直接换本层，
 * 玩法/HUD/手势真值不变：NPC 位置走 Crowd.posAt 同一真值，
 * 昼夜走 SceneDynamics.lightAt，天气走 Weather.of。
 *
 * 投影：世界 x东/y南（米），screenX=(x-y)·cos45°，screenY=(x+y)·sin40°·0.5
 * 量级与渲染相机一致；绘制序 painter 按 (x+y) 升序，锚点脚底中心。
 * 绘制为 Compose Canvas drawImage 批次，同屏精灵≤300 纯位图 blit，
 * 无着色器编译、无 native 引擎——正是真3D rendererView 死点的反面。
 */
private class Hd2dSprites(private val map: Map<String, ImageBitmap>) {
    operator fun get(name: String): ImageBitmap? = map[name]
}

@Composable
private fun rememberHd2dSprites(): Hd2dSprites {
    val context = LocalContext.current
    return remember {
        val names = listOf(
            "house_rich", "house_mid", "house_poor",
            "person_n", "person_s", "person_e", "person_w",
            "cow", "dog",
            "tile_grass", "tile_dirt", "tile_road", "tile_water"
        )
        val map = HashMap<String, ImageBitmap>()
        for (n in names) {
            runCatching {
                context.assets.open("hd2d/$n.webp").use { input ->
                    BitmapFactory.decodeStream(input)?.let { map[n] = it.asImageBitmap() }
                }
            }
        }
        Hd2dSprites(map)
    }
}

private data class Hd2dHouse(val wx: Float, val wy: Float, val tier: Int, val scale: Float)
private data class Hd2dDraw(val depth: Float, val draw: () -> Unit)

@Composable
fun Hd2dVillageScene(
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
    camAzimuthDeg: Float = 0f, camPitch: Float = 0.5f,
    playerAltM: Float = 0f,
    onTransform: ((Float, Float, Float, Float) -> Unit)? = null,
    hudPanelOpen: Boolean = false,
    onTargetDistance: ((Float?) -> Unit)? = null
) {
    val sprites = rememberHd2dSprites()
    val agents = remember(state.location, state.year, state.month, state.day, state.hour, crowdTier) {
        Crowd.agents(state, crowdTier)
    }
    // 村落布局：种子与 Iso/Filament 同源（世界+地点），同村恒定。
    // 第一刀最小场景：街道两侧 12 户三档分层 + 院落家畜；全量接
    // SettlementGen.L1.assembly 户表为第二刀（清单见 README）。
    val seed = remember(state.location, state.name, state.lifeNumber) {
        (WorldGen.worldSeed(state.name + state.lifeNumber) xor state.location.hashCode())
            .let { ((it % 100000) + 100000) % 100000 + 1 }
    }
    val houses = remember(seed) {
        val rnd = kotlin.random.Random(seed)
        List(12) { i ->
            val side = if (i % 2 == 0) -1f else 1f
            val along = (i / 2) * 22f - 55f
            val tier = when (rnd.nextFloat()) {
                in 0f..0.18f -> 2; in 0.18f..0.62f -> 1; else -> 0
            }
            Hd2dHouse(along + rnd.nextFloat() * 4f, side * (14f + rnd.nextFloat() * 6f),
                tier, 0.92f + rnd.nextFloat() * 0.16f)
        }
    }
    // 相机真值与 Iso 同口径：玩家归一化坐标→世界米
    val camWx = 1.4f + playerX * 33f + camPanX
    val camWy = 3.8f + (playerY - 0.58f) * 57f + camPanY
    // v0.4.50 扎堆分离: 绘制与点选共用同一份分离后位置 (确定性, 两遍推开至>=0.9m)
    val agentPos = hd2dSeparatedPositions(agents, tSec)
    val agentPosState = rememberUpdatedState(agentPos)
    val camState = rememberUpdatedState(floatArrayOf(camWx, camWy, camZoom, camPanX, camPanY))
    LaunchedEffect(highlightSeed, tSec) {
        val cb = onTargetDistance ?: return@LaunchedEffect
        val idx = agents.indexOfFirst { it.seed == highlightSeed }
        if (idx < 0) cb(null) else {
            val p = agentPos[idx]
            cb(kotlin.math.hypot(p[0] - (camWx - camPanX), p[1] - (camWy - camPanY)))
        }
    }
    val agentsState = rememberUpdatedState(agents)
    val onCrowdTapState = rememberUpdatedState(onCrowdTap)
    val onGroundTapState = rememberUpdatedState(onGroundTap)
    val hudPanelOpenState = rememberUpdatedState(hudPanelOpen)
    val tSecState = rememberUpdatedState(tSec)

    Canvas(modifier.pointerInput(Unit) {
        // 最小手势：tap 选人/点地（与 Iso 同排除口径：HUD 消费即放弃）；
        // 拖动缩放 onTransform 第二刀补齐，先不误触发 tap。
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.isConsumed || hudPanelOpenState.value) return@awaitEachGesture
            var up: Offset? = null
            var moved = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: break
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    moved = true
                }
                if (change.changedToUp()) { up = change.position; break }
                if (!change.pressed) break
            }
            if (!moved && up != null) {
                // 屏幕→世界逆投影: 必须与绘制 project() 严格互逆。
                // 旧版漏加 camWx/camWy 与 camZoom, 算出的是近原点坐标,
                // 与 NPC 绝对世界坐标比距离永远点不中 (互动动不了根因1)。
                val cam = camState.value
                val pxPerM = size.width / 46f * cam[2].coerceIn(0.6f, 2.2f)
                val sx = (up.x - size.width / 2f) / pxPerM
                val sy = (up.y - size.height * 0.52f) / pxPerM
                val a = sx / COS45; val b = sy / (SIN40 * 0.5f)
                val wx = cam[0] + (a + b) / 2f; val wy = cam[1] + (b - a) / 2f
                var best: Crowd.Agent? = null
                var bestD = maxOf(2.2f, 26f / pxPerM) // 指宽下限
                val positions = agentPosState.value
                for ((i, agent) in agentsState.value.withIndex()) {
                    val p = positions.getOrNull(i) ?: continue
                    val d = kotlin.math.hypot(p[0] - wx, p[1] - wy)
                    if (d < bestD) { bestD = d; best = agent }
                }
                if (best != null) onCrowdTapState.value(best)
                else onGroundTapState.value?.invoke(
                    ((wx - 1.4f) / 33f).coerceIn(0f, 1f),
                    ((wy - 3.8f) / 57f + 0.58f).coerceIn(0f, 1f)
                )
            }
        }
    }) {
        val w = size.width; val h = size.height
        // state.hour 已被 WorldClock 推进，再加 tSec 是双重计数（tint 流速翻倍）
        val fracHour = SceneDynamics.fractionalHour(state.hour, state.minute, 0f)
        val light = SceneDynamics.lightAt(fracHour)
        val weather = Weather.of(state)
        // 昼夜色调：tintAlpha 0 白天→1 深夜，精灵乘色 + 夜幕。
        // 禁用 ColorFilter.tint 做乘色：默认 SrcIn 把原色整片替换成 tint 色
        // （v0.4.45 全场景白剪影）；改 Multiply 后 tint 的 alpha=1 又把精灵
        // 透明像素填成不透明 tint 色（v0.4.46 地面淡紫空白/三角棋盘格/
        // NPC 白色矩形贴片，2026-12-29 模拟器截图定案）。
        // 正解是 colorMatrix 对角乘色：RGB 乘因子、alpha 行恒等保透明。
        val night = light.tintAlpha.coerceIn(0f, 1f)
        // 白天近恒等乘色直接直绘，省逐精灵 colorFilter 成本
        val tint: ColorFilter? = if (night < 0.03f) null
        else ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            1f - night * 0.45f, 0f, 0f, 0f, 0f,
            0f, 1f - night * 0.38f, 0f, 0f, 0f,
            0f, 0f, 1f - night * 0.18f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )))
        // 地面底色=草地色 (旧版蓝灰天空底从瓦片透明半边漏出=灰白棋盘格);
        // 顶部留一条远景天带。夜色按 night 压暗。
        val gBase = Color(
            (0.36f * (1f - night * 0.5f)), (0.47f * (1f - night * 0.45f)),
            (0.28f * (1f - night * 0.3f)))
        drawRect(gBase, size = size)
        drawRect(Color(0xFF8FA3B8).copy(alpha = (1f - night * 0.55f) * 0.9f),
            size = Size(w, h * 0.14f))
        val pxPerM = w / 46f * camZoom.coerceIn(0.6f, 2.2f)
        fun project(wx: Float, wy: Float): Offset {
            val dx = wx - camWx; val dy = wy - camWy
            return Offset(
                w / 2f + (dx - dy) * COS45 * pxPerM,
                h * 0.52f + (dx + dy) * SIN40 * 0.5f * pxPerM
            )
        }
        // 地面瓦片：iso 菱形网格，街道带 road、两侧 grass/dirt 交错
        val tileM = 3f // 旧6m巨菱形; 3m+对比压缩+半透明混合压棋盘 (seamproof: 接缝可修, 重复感靠混合)
        val groundFilter = hd2dMatrix(night, sat = 0.55f, contrast = 0.55f, lift = 0.16f)
        val grass = sprites["tile_grass"]; val dirt = sprites["tile_dirt"]
        val road = sprites["tile_road"]
        if (grass != null) {
            val range = 16
            // 原点吸附世界网格：否则瓦片以相机为原点、project 减相机精确抵消，
            // 地面屏幕锁定不随世界滚动、路带跟着人走
            val baseGx = kotlin.math.floor(camWx / tileM).toInt()
            val baseGy = kotlin.math.floor(camWy / tileM).toInt()
            for (gx in -range..range) for (gy in -range..range) {
                val cellX = baseGx + gx; val cellY = baseGy + gy
                val wx = cellX * tileM; val wy = cellY * tileM
                val c = project(wx, wy)
                if (c.x < -tileM * pxPerM || c.x > w + tileM * pxPerM ||
                    c.y < -tileM * pxPerM || c.y > h + tileM * pxPerM) continue
                val img = when {
                    kotlin.math.abs(wy) < 2.2f -> road ?: grass // 路带收窄到一行
                    // 哈希噪声斑块 (粗格聚类), 不再每三格规则交错成棋盘
                    SceneDynamics.hash01((cellX / 3) * 131 + (cellY / 3) * 17 + 7) < 0.22f &&
                        SceneDynamics.hash01(cellX * 37 + cellY * 91) < 0.75f -> dirt ?: grass
                    else -> grass
                }
                val tw = (tileM * 2f * COS45 * pxPerM).roundToInt()
                val th = (tileM * 2f * SIN40 * 0.5f * pxPerM).roundToInt()
                drawImage(img, dstOffset = IntOffset(
                    (c.x - tw / 2f).roundToInt(), (c.y - th / 2f).roundToInt()),
                    dstSize = IntSize(tw, th), alpha = 0.62f, colorFilter = groundFilter)
            }
        }
        // 实体 painter 排序：建筑/NPC/玩家/家畜统一按 (x+y)
        val draws = ArrayList<Hd2dDraw>()
        for (house in houses) {
            val img = sprites[when (house.tier) {
                2 -> "house_rich"; 1 -> "house_mid"; else -> "house_poor"
            }] ?: continue
            val c = project(house.wx, house.wy)
            val dw = 17.5f * pxPerM * house.scale
            val dh = dw * img.height / img.width
            // 房屋精灵降饱和压对比; poor 档额外抬黑位, 烘死的黑踏石至少变深灰
            val houseFilter = hd2dMatrix(night, sat = 0.72f, contrast = 0.82f,
                lift = if (house.tier == 0) 0.10f else 0.04f)
            draws += Hd2dDraw(house.wx + house.wy) {
                drawImage(img, dstOffset = IntOffset(
                    (c.x - dw / 2f).roundToInt(), (c.y - dh * 0.82f).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    colorFilter = houseFilter)
            }
        }
        fun personDraw(wx: Float, wy: Float, facing: Float, moving: Boolean,
                       highlight: Boolean, scale: Float = 1f, seed: Int = 0,
                       heightScale: Float = 1f) {
            val dir = when {
                moving && facing > 0 -> "person_e"
                moving -> "person_w"
                facing > 0 -> "person_s"
                else -> "person_n"
            }
            val img = sprites[dir] ?: return
            val c = project(wx, wy)
            val dh = 1.75f * pxPerM * 2.1f * heightScale
            val dw = dh * img.width / img.height * scale // 宽高分离: 胖瘦只改宽
            val phase = (seed % 628) / 100f
            val bob = if (moving) sin(tSec * (8f + (seed % 5) * 0.5f) + phase) *
                pxPerM * 0.05f else 0f
            val robe = HD2D_ROBES[((seed % 8) + 8) % 8]
            val personFilter = hd2dMatrix(night, sat = 0.9f, contrast = 0.95f,
                lift = 0f, mulR = robe[0], mulG = robe[1], mulB = robe[2])
            draws += Hd2dDraw(wx + wy + 0.01f) {
                // 脚底影（椭圆，非手绘人物）
                drawOval(Color.Black.copy(alpha = 0.22f),
                    topLeft = Offset(c.x - dw * 0.22f, c.y - pxPerM * 0.12f),
                    size = Size(dw * 0.44f, pxPerM * 0.24f))
                // 精灵底边有透明垫，锚点按方向实测脚底比例，防悬空
                val anchorY = when (dir) {
                    "person_e" -> 0.803f; "person_w" -> 0.799f; else -> 0.863f
                }
                if (highlight) {
                    // 选中反馈: 金色脚底环 + 头顶菱形 (旧版只有看不见的微染)
                    drawOval(Color(0xFFFFD76A), topLeft = Offset(c.x - dw * 0.34f, c.y - pxPerM * 0.16f),
                        size = Size(dw * 0.68f, pxPerM * 0.32f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(pxPerM * 0.07f))
                    val my = c.y - dh * anchorY - pxPerM * 0.35f + bob
                    val ms = pxPerM * 0.22f
                    val diamond = androidx.compose.ui.graphics.Path().apply {
                        moveTo(c.x, my - ms); lineTo(c.x + ms * 0.7f, my)
                        lineTo(c.x, my + ms); lineTo(c.x - ms * 0.7f, my); close()
                    }
                    drawPath(diamond, Color(0xFFFFD76A))
                }
                drawImage(img, dstOffset = IntOffset(
                    (c.x - dw / 2f).roundToInt(), (c.y - dh * anchorY + bob).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    colorFilter = personFilter)
            }
        }
        for ((i, agent) in agents.withIndex()) {
            val p = Crowd.posAt(agent, tSec)
            val pos = agentPos[i]
            personDraw(pos[0], pos[1], p.facing, p.moving, agent.seed == highlightSeed,
                scale = agent.bodyWidth.coerceIn(0.8f, 1.3f), seed = agent.seed,
                heightScale = agent.stage.heightScale)
        }
        // 玩家（同真值坐标，动作姿态帧第二刀接 meditate/attack 精灵）
        personDraw(camWx - camPanX, camWy - camPanY, playerFacing,
            playerSpeedMs > 0.1f, highlight = false, seed = 3)
        // 院落家畜（黄牛/土狗静态帧，walk/eat 帧第二刀）
        for ((i, house) in houses.withIndex()) {
            if (i % 3 != 0) continue
            val beast = if (i % 6 == 0) "cow" else "dog"
            val img = sprites[beast] ?: continue
            val ax = house.wx + 6f; val ay = house.wy + if (house.wy > 0) -4f else 4f
            val c = project(ax, ay)
            val dh = 1.4f * pxPerM * 1.6f; val dw = dh * img.width / img.height
            draws += Hd2dDraw(ax + ay) {
                drawImage(img, dstOffset = IntOffset(
                    (c.x - dw / 2f).roundToInt(),
                    (c.y - dh * if (beast == "cow") 0.719f else 0.715f).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    colorFilter = tint)
            }
        }
        draws.sortBy { it.depth }
        for (d in draws) d.draw()
        // 夜幕 + 灯火暖点（lantern 真值）
        if (night > 0.05f) {
            drawRect(Color(0xFF16213E).copy(alpha = night * 0.34f), size = size)
            if (light.lantern > 0.25f) {
                for (house in houses) {
                    val c = project(house.wx, house.wy + if (house.wy > 0) -5f else 5f)
                    drawCircle(Color(0xFFFFB45E).copy(alpha = 0.20f * light.lantern),
                        radius = pxPerM * 2.4f, center = Offset(c.x, c.y - pxPerM * 1.6f))
                }
            }
        }
        // 天气粒子：雨丝/雪点（确定性伪随机，tSec 驱动下落）
        if (weather == Weather.Kind.RAIN || weather == Weather.Kind.SNOW) {
            val snow = weather == Weather.Kind.SNOW
            val rnd = kotlin.random.Random(7)
            repeat(220) {
                val x0 = rnd.nextFloat() * w
                val speed = if (snow) 60f else 620f
                val y0 = ((rnd.nextFloat() * h + tSec * speed) % (h + 40f)) - 20f
                if (snow) drawCircle(Color.White.copy(alpha = 0.75f), 2.2f, Offset(x0, y0))
                else drawLine(Color(0xFFBFD4E6).copy(alpha = 0.45f),
                    Offset(x0, y0), Offset(x0 - 4f, y0 + 16f), strokeWidth = 1.6f)
            }
        }
        if (weather == Weather.Kind.FOG) {
            drawRect(Color(0xFFD8DEE4).copy(alpha = 0.30f), size = size)
        }
    }
}

private val COS45 = cos(PI / 4).toFloat()
private val SIN40 = sin(40.0 * PI / 180.0).toFloat()

/** 袍色 8 档 RGB 乘子 (colorMatrix, 禁 tint 守 EVO-012)。 */
private val HD2D_ROBES = arrayOf(
    floatArrayOf(1.0f, 1.0f, 1.0f), floatArrayOf(0.72f, 0.85f, 1.05f),
    floatArrayOf(1.08f, 0.82f, 0.70f), floatArrayOf(0.78f, 1.02f, 0.80f),
    floatArrayOf(1.05f, 0.95f, 0.72f), floatArrayOf(0.88f, 0.78f, 1.08f),
    floatArrayOf(1.12f, 1.05f, 0.92f), floatArrayOf(0.80f, 0.88f, 0.82f)
)

/** 饱和/对比/抬黑位/昼夜乘色合一 colorMatrix, alpha 行恒等保透明。 */
private fun hd2dMatrix(night: Float, sat: Float, contrast: Float, lift: Float,
                       mulR: Float = 1f, mulG: Float = 1f, mulB: Float = 1f): ColorFilter {
    val lr = 0.299f; val lg = 0.587f; val lb = 0.114f
    val nr = (1f - night * 0.45f) * mulR; val ng = (1f - night * 0.38f) * mulG
    val nb = (1f - night * 0.18f) * mulB
    fun row(unit: Int, mul: Float): FloatArray {
        val base = floatArrayOf(lr, lg, lb)
        return FloatArray(4) { i ->
            contrast * mul * ((1f - sat) * base[i] + if (i == unit) sat else 0f)
        }
    }
    val r = row(0, nr); val g = row(1, ng); val b = row(2, nb)
    val off = lift * 255f
    return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        r[0], r[1], r[2], 0f, off,
        g[0], g[1], g[2], 0f, off,
        b[0], b[1], b[2], 0f, off,
        0f, 0f, 0f, 1f, 0f
    )))
}

/** NPC 分离 steering: 确定性两遍推开, 最小间距 0.9m。绘制/点选/距离共用。 */
private fun hd2dSeparatedPositions(agents: List<Crowd.Agent>, tSec: Float): List<FloatArray> {
    val pos = agents.map { agent ->
        val p = Crowd.posAt(agent, tSec)
        floatArrayOf(1.4f + p.x * 33f, 3.8f + (p.y - 0.58f) * 57f)
    }
    repeat(2) {
        for (i in pos.indices) for (j in i + 1 until pos.size) {
            val dx = pos[j][0] - pos[i][0]; val dy = pos[j][1] - pos[i][1]
            val d = kotlin.math.hypot(dx, dy)
            if (d < 0.9f) {
                val push = (0.9f - d) / 2f
                val ux = if (d > 0.001f) dx / d else 1f
                val uy = if (d > 0.001f) dy / d else 0f
                pos[i][0] -= ux * push; pos[i][1] -= uy * push
                pos[j][0] += ux * push; pos[j][1] += uy * push
            }
        }
    }
    return pos
}
