package com.wanshi.game.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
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
    hudPanelOpen: Boolean = false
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
                // 屏幕→世界逆投影后就近选 NPC（半径 2.2m），否则点地寻路
                val pxPerM = size.width / 46f
                val sx = (up.x - size.width / 2f) / pxPerM
                val sy = (up.y - size.height * 0.52f) / pxPerM
                val a = sx / COS45; val b = sy / (SIN40 * 0.5f)
                val wx = (a + b) / 2f; val wy = (b - a) / 2f
                var best: Crowd.Agent? = null; var bestD = 2.2f
                for (agent in agentsState.value) {
                    val p = Crowd.posAt(agent, tSecState.value)
                    val ax = 1.4f + p.x * 33f; val ay = 3.8f + (p.y - 0.58f) * 57f
                    val d = kotlin.math.hypot(ax - wx, ay - wy)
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
        // 天空底（精灵场景地面铺满，顶部留远景带）
        drawRect(Color(0xFF8FA3B8).copy(alpha = 1f - night * 0.55f), size = size)
        val pxPerM = w / 46f * camZoom.coerceIn(0.6f, 2.2f)
        fun project(wx: Float, wy: Float): Offset {
            val dx = wx - camWx; val dy = wy - camWy
            return Offset(
                w / 2f + (dx - dy) * COS45 * pxPerM,
                h * 0.52f + (dx + dy) * SIN40 * 0.5f * pxPerM
            )
        }
        // 地面瓦片：iso 菱形网格，街道带 road、两侧 grass/dirt 交错
        val tileM = 6f
        val grass = sprites["tile_grass"]; val dirt = sprites["tile_dirt"]
        val road = sprites["tile_road"]
        if (grass != null) {
            val range = 10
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
                    kotlin.math.abs(wy) < 7f -> road ?: grass
                    (cellX + cellY) % 3 == 0 -> dirt ?: grass
                    else -> grass
                }
                val tw = (tileM * 2f * COS45 * pxPerM).roundToInt()
                val th = (tileM * 2f * SIN40 * 0.5f * pxPerM).roundToInt()
                drawImage(img, dstOffset = IntOffset(
                    (c.x - tw / 2f).roundToInt(), (c.y - th / 2f).roundToInt()),
                    dstSize = IntSize(tw, th), colorFilter = tint)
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
            draws += Hd2dDraw(house.wx + house.wy) {
                drawImage(img, dstOffset = IntOffset(
                    (c.x - dw / 2f).roundToInt(), (c.y - dh * 0.82f).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    colorFilter = tint)
            }
        }
        fun personDraw(wx: Float, wy: Float, facing: Float, moving: Boolean,
                       highlight: Boolean, scale: Float = 1f) {
            val dir = when {
                moving && facing > 0 -> "person_e"
                moving -> "person_w"
                facing > 0 -> "person_s"
                else -> "person_n"
            }
            val img = sprites[dir] ?: return
            val c = project(wx, wy)
            val dh = 1.75f * pxPerM * 2.1f * scale
            val dw = dh * img.width / img.height
            val bob = if (moving) sin(tSec * 9f) * pxPerM * 0.05f else 0f
            draws += Hd2dDraw(wx + wy + 0.01f) {
                // 脚底影（椭圆，非手绘人物）
                drawOval(Color.Black.copy(alpha = 0.22f),
                    topLeft = Offset(c.x - dw * 0.22f, c.y - pxPerM * 0.12f),
                    size = Size(dw * 0.44f, pxPerM * 0.24f))
                // 精灵底边有透明垫，锚点按方向实测脚底比例，防悬空
                val anchorY = when (dir) {
                    "person_e" -> 0.803f; "person_w" -> 0.799f; else -> 0.863f
                }
                drawImage(img, dstOffset = IntOffset(
                    (c.x - dw / 2f).roundToInt(), (c.y - dh * anchorY + bob).roundToInt()),
                    dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
                    // 高亮同样 colorMatrix 暖色微染保透明，禁用 tint（见上）
                    colorFilter = if (highlight) ColorFilter.colorMatrix(
                        ColorMatrix(floatArrayOf(
                            1f, 0f, 0f, 0f, 0f,
                            0f, 0.97f, 0f, 0f, 0f,
                            0f, 0f, 0.86f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f
                        ))) else tint)
            }
        }
        for (agent in agents) {
            val p = Crowd.posAt(agent, tSec)
            val ax = 1.4f + p.x * 33f; val ay = 3.8f + (p.y - 0.58f) * 57f
            personDraw(ax, ay, p.facing, p.moving, agent.seed == highlightSeed,
                scale = agent.bodyWidth.coerceIn(0.85f, 1.15f))
        }
        // 玩家（同真值坐标，动作姿态帧第二刀接 meditate/attack 精灵）
        personDraw(camWx - camPanX, camWy - camPanY, playerFacing,
            playerSpeedMs > 0.1f, highlight = true)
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
