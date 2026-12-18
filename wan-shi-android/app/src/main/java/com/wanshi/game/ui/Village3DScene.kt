package com.wanshi.game.ui

import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.nativeCanvas
import com.wanshi.game.Crowd
import com.wanshi.game.MainScenePlan
import com.wanshi.game.SettlementPlanV1
import com.wanshi.game.NpcAnimState
import com.wanshi.game.ui.HudTokens
import com.wanshi.game.GameState
import com.wanshi.game.Seasons
import com.wanshi.game.Weather
import com.wanshi.game.WorldGen
import com.wanshi.game.render3d.QualityDetector
import com.wanshi.game.render3d.RenderEnv
import com.wanshi.game.render3d.VillageFilamentController
import com.wanshi.game.render3d.VegetationGen
import com.wanshi.game.render3d.VillageMesh
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.atan2

/**
 * P0 真3D主画面: Filament GPU 渲染程序化村落, 替换手绘 IsoScene 主画面。
 * 签名与 ProceduralScene 一致, HUD/摇杆/帧率/触摸反馈层不变。
 * 手势: 单一状态机, HUD 已消费的手势不抢; 右半屏拖动转镜头, 双指捏合缩放,
 * 短点选 NPC (射线投地面找最近者) 或点地寻路。Filament 初始化失败时回退手绘场景,
 * 不黑屏 (failed 状态由控制器记录)。
 */
@Composable
fun Village3DScene(
    state: GameState, tSec: Float, modifier: Modifier = Modifier,
    crowdTier: Int = 3, highlightSeed: Int? = null,
    onCrowdTap: (Crowd.Agent) -> Unit = {},
    playerAgent: Crowd.Agent? = null, playerX: Float = 0.46f, playerY: Float = 0.86f,
    playerFacing: Float = 1f,
    onGroundTap: ((Float, Float) -> Unit)? = null,
    pathIso: List<Pair<Float, Float>> = emptyList(),
    playerSpeedMs: Float = 0f,
    camZoom: Float = 1f, camPanX: Float = 0f, camPanY: Float = 0f,
    camAzimuthDeg: Float = 0f, camPitch: Float = 0.5f,
    playerAltM: Float = 0f,
    onTransform: ((Float, Float, Float, Float) -> Unit)? = null,
    hudPanelOpen: Boolean = false,
    onTargetDistance: ((Float?) -> Unit)? = null
) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf<String?>(null) }
    // 模拟器/Robolectric/软件渲染: Filament 原生库不可用会拖死模拟器,
    // 直接 Canvas 回退(玩法/HUD/手势不变), 验收能截到真界面。真机不受影响。
    val disableFilament = remember { RenderEnv.shouldDisableFilament(context) }
    if (disableFilament || failed != null) {
        // GPU 路径失败回退手绘, 游戏可玩优先; 失败原因进日志不冒充真3D。
        IsoProceduralScene(state, tSec, modifier, crowdTier, highlightSeed, onCrowdTap,
            playerAgent, playerX, playerY, playerFacing, onGroundTap, pathIso,
            playerSpeedMs, camZoom, camPanX, camPanY, camAzimuthDeg, camPitch,
            playerAltM, onTransform, hudPanelOpen)
        return
    }
    val agents = remember(state.location, state.year, state.month, state.day, state.hour, crowdTier) {
        Crowd.agents(state, crowdTier)
    }
    val season = Seasons.of(state).season
    val winter = season == Seasons.Season.WINTER ||
        Weather.of(state) == Weather.Kind.SNOW
    // D5 植被四季变色：真实季节传生成器（春花/夏绿/秋金/冬雪），降雪覆雪
    val vegSeason = when (season) {
        Seasons.Season.SPRING -> VegetationGen.Season.SPRING
        Seasons.Season.SUMMER -> VegetationGen.Season.SUMMER
        Seasons.Season.AUTUMN -> VegetationGen.Season.AUTUMN
        Seasons.Season.WINTER -> VegetationGen.Season.WINTER
    }
    val villageSeed = remember(state.location, state.name, state.lifeNumber) {
        (WorldGen.worldSeed(state.name + state.lifeNumber) xor state.location.hashCode())
            .let { ((it % 100000) + 100000) % 100000 + 1 }
    }
    val controller = remember { arrayOfNulls<VillageFilamentController>(1) }
    // 画质档位自动检测: 旗舰机(120Hz/大内存/Vulkan1.1+)满配120帧+24NPC+远距,
    // 低端机守流畅档。只影响渲染上限, 世界模拟人数不变。
    val profile = remember { QualityDetector.detect(context) }
    val profileState = rememberUpdatedState(profile)

    // 村落静态 GLB: 地点/季节变化时后台生成。主场景切图纸生成:
    // MainScenePlan 按种子出 SettlementPlanV1 图纸, VillageMesh 按图纸
    // 落位 (四季植被同口径); 图纸生成/校验失败才 fallback 旧手摆
    // 并打日志, 不静默降级。
    LaunchedEffect(villageSeed, vegSeason, winter) {
        val result = withContext(Dispatchers.Default) {
            MainSceneVillageBuilder.build(villageSeed, vegSeason, winter)
        }
        if (result.source == MainSceneVillageBuilder.SOURCE_PLAN) {
            android.util.Log.i("Wanshi3D",
                "main scene from SettlementPlanV1 seed=$villageSeed " +
                    "season=$vegSeason winter=$winter " +
                    "houses=${result.parts.layout.houses} " +
                    "buildings=${result.parts.buildings.size} " +
                    "triangles=${result.parts.layout.triangles}")
        } else {
            android.util.Log.w("Wanshi3D",
                "main scene plan failed, fallback to legacy hand-placed village " +
                    "seed=$villageSeed season=$vegSeason winter=$winter " +
                    "error=${result.planError}")
        }
        controller[0]?.pendingVillage =
            "${result.source}/$villageSeed/$vegSeason/$winter" to result.parts
    }
    // 外观表
    LaunchedEffect(agents, playerAgent, highlightSeed) {
        val map = HashMap<Int, VillageFilamentController.Appearance>()
        agents.forEach { a ->
            map[a.seed] = VillageFilamentController.Appearance(
                a.role.robeArgb, a.role.trimArgb, a.role.hat, a.stage.heightScale, false,
                highlighted = a.seed == highlightSeed,
                bodyWidth = a.bodyWidth, stoop = a.stage.stoop,
                hairArgb = a.stage.hairArgb,
                female = a.role == Crowd.Role.WOMAN, variantSeed = a.seed)
        }
        playerAgent?.let { p ->
            map[PLAYER_ID] = VillageFilamentController.Appearance(
                p.role.robeArgb, 0xFFD8B878, p.role.hat, p.stage.heightScale, true,
                bodyWidth = p.bodyWidth, stoop = p.stage.stoop,
                hairArgb = p.stage.hairArgb,
                female = p.role == Crowd.Role.WOMAN, variantSeed = p.seed)
        }
        controller[0]?.appearances = map
    }
    // 每帧喂位置/镜头 (Compose 帧时钟, 与 HUD 同步)
    val frameState = rememberUpdatedState(
        Triple(playerX, playerY, playerFacing) to Triple(camAzimuthDeg, camPitch, camZoom))
    val altState = rememberUpdatedState(playerAltM)
    val speedState = rememberUpdatedState(playerSpeedMs)
    val hourState = rememberUpdatedState(state.hour)
    val weatherState = rememberUpdatedState(Weather.of(state).ordinal)
    val agentsFrameState = rememberUpdatedState(agents)
    val highlightState = rememberUpdatedState(highlightSeed)
    val distCallbackState = rememberUpdatedState(onTargetDistance)
    // 共享单调场景时钟: 渲染与点选命中用同一个时间基准, 避免点的是"过去某一帧"的 NPC 位置。
    val sceneClockState = remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        var prevPX = Float.NaN; var prevPZ = Float.NaN; var playerHeading = 1.5708f
        var lastDistReported: Float? = null
        while (true) {
            withFrameNanos { nanos ->
                if (start == 0L) start = nanos
                val t = (nanos - start) / 1e9f
                sceneClockState.value = t
                val (p, cam) = frameState.value
                val c = controller[0] ?: return@withFrameNanos
                if (c.failed != null) { failed = c.failed; return@withFrameNanos }
                val target = agentsFrameState.value.firstOrNull { it.seed == highlightState.value }
                if (target == null) {
                    if (lastDistReported != null) { lastDistReported = null; distCallbackState.value?.invoke(null) }
                } else {
                    val tp = Crowd.posAt(target, t)
                    val d = VillageLoop.distanceM(
                        VillageMesh.worldX(p.first), VillageMesh.worldZ(p.second),
                        VillageMesh.worldX(tp.x), VillageMesh.worldZ(tp.y))
                    val prev = lastDistReported
                    if (prev == null || kotlin.math.abs(d - prev) > 0.4f) {
                        lastDistReported = d; distCallbackState.value?.invoke(d)
                    }
                }
                val pwx = VillageMesh.worldX(p.first); val pwz = VillageMesh.worldZ(p.second)
                if (!prevPX.isNaN()) {
                    val dx = pwx - prevPX; val dz = pwz - prevPZ
                    if (dx * dx + dz * dz > 0.0004f) playerHeading = atan2(dx, dz)
                }
                prevPX = pwx; prevPZ = pwz
                c.frame = VillageFilamentController.Frame(
                    player = VillageFilamentController.Actor(
                        PLAYER_ID, pwx, pwz,
                        altState.value, playerHeading, speedState.value, 0),
                    // NPC可见上限按档(满配24/高16/均衡10/流畅5), batches预算随档
                    // (满配160, 低端50)。只渲染最近者(选中优先), 远处NPC仍在
                    // 世界模拟/点选, 走近即出现, 不砍内容。
                    npcs = agentsFrameState.value.map { a ->
                        val pos = Crowd.posAt(a, t)
                        val ax = VillageMesh.worldX(pos.x); val az = VillageMesh.worldZ(pos.y)
                        val dx = ax - pwx; val dz = az - pwz
                        // 真速度方向: 前后采样差分 -> 朝向+步速, 不再左右两档漂移
                        val ahead = Crowd.posAt(a, t + 0.12f)
                        val vx = (VillageMesh.worldX(ahead.x) - ax) / 0.12f
                        val vz = (VillageMesh.worldZ(ahead.y) - az) / 0.12f
                        val spd = sqrt(vx * vx + vz * vz)
                        // NPC 动作接线: 行为状态->动作库 id 必须传进 Actor,
                        // 此前不传恒默认 0, 劳作/交谈/歇息/病卧全站着不动。
                        val anim = NpcAnimState.of(a, spd)
                        val heading = when {
                            spd > 0.05f -> atan2(vx, vz)
                            // 交谈面对面: 朝最近同伴, 无同伴朝玩家, 不再东西两档
                            anim == NpcAnimState.TALK -> NpcAnimState.talkHeading(
                                ax, az,
                                agentsFrameState.value.filter { it.seed != a.seed }.map { o ->
                                    val op = Crowd.posAt(o, t)
                                    VillageMesh.worldX(op.x) to VillageMesh.worldZ(op.y)
                                },
                                fallback = pwx to pwz
                            ) ?: (if (pos.facing >= 0) 1.5708f else -1.5708f)
                            pos.facing >= 0 -> 1.5708f
                            else -> -1.5708f
                        }
                        Triple(if (a.seed == highlightState.value) -1f else dx * dx + dz * dz,
                            a, VillageFilamentController.Actor(
                                a.seed, ax, az, 0f, heading, spd, a.seed,
                                action = anim.gaitAction))
                    }.sortedBy { it.first }.take(profileState.value.npcCap).map { it.third },
                    azimuthDeg = cam.first, pitch = cam.second, zoom = cam.third,
                    hour = hourState.value, tSec = t,
                    weather = weatherState.value,
                    hourFloat = hourState.value + (t % 300f) / 300f
                )
            }
        }
    }

    val agentsState = rememberUpdatedState(agents)
    val onCrowdTapState = rememberUpdatedState(onCrowdTap)
    val onGroundTapState = rememberUpdatedState(onGroundTap)
    val onTransformState = rememberUpdatedState(onTransform)
    val hudPanelOpenState = rememberUpdatedState(hudPanelOpen)
    val camState = rememberUpdatedState(Triple(camAzimuthDeg, camPitch, camZoom))
    val playerState = rememberUpdatedState(playerX to playerY)

    Box(modifier.pointerInput(Unit) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var hudTouched = down.isConsumed
            var dragging = false
            var maxDisp = 0f
            var lastPos = down.position
            var lastSpan = 0f
            var upPos: Offset? = null
            // 记下按下时的单调时钟; 与抬起时用同一个时钟比较, 不能混用墙钟。
            val downUptime = down.uptimeMillis
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed }) hudTouched = true
                val pressed = event.changes.filter { it.pressed }
                if (!hudTouched && pressed.isNotEmpty()) {
                    if (pressed.size == 1) {
                        val d = (pressed[0].position - down.position).getDistance()
                        if (d > maxDisp) maxDisp = d
                        if (d > touchSlop) dragging = true
                        // 镜头拖动区: 除左下摇杆区外全屏可拖(旧右半屏35%起+按钮/HUD消费,
                         // 真机判定上下左右死角); 短点仍走点选/点地, HUD消费不抢。
                        val inJoystick = down.position.x < size.width * 0.34f &&
                            down.position.y > size.height - 180.dp.toPx()
                        if (dragging && !inJoystick) {
                            val delta = pressed[0].position - lastPos
                            onTransformState.value?.invoke(1f, delta.x, delta.y, 0f)
                        }
                        lastPos = pressed[0].position
                    } else if (pressed.size >= 2) {
                        dragging = true
                        val span = (pressed[0].position - pressed[1].position).getDistance()
                        if (lastSpan > 0f && span > 0f) {
                            onTransformState.value?.invoke(span / lastSpan, 0f, 0f, 0f)
                        }
                        lastSpan = span
                    }
                }
                if (pressed.isEmpty()) {
                    upPos = event.changes.firstOrNull()?.position
                    break
                }
            }
            val up = upPos
            // 单调时钟同源比较: 之前 uptimeMillis 与 currentTimeMillis 混用,
            // 差值恒为万亿级, 短点永远被当成超时, NPC 点不中。
            // HUD 排除区兜底(与 IsoScene 同口径): 右侧竖排/技能弧空隙/顶部栏
            // 的短点不许穿透成点地寻路。真机 Filament 路径此前漏了这道,
            // TouchPartitionQaTest 第3步(点右侧小条区)因此触发寻路而红。
            val cw = size.width.toFloat(); val ch = size.height.toFloat()
            val downInHudZone = TouchZones.inHudExclusionZone(
                down.position.x, down.position.y, cw, ch, density)
            val upInHudZone = up != null && (TouchZones.inHudExclusionZone(
                up.x, up.y, cw, ch, density) ||
                (up.x > cw - 430f * density && up.y < 340f * density))
            if (!hudTouched && !dragging && up != null &&
                !downInHudZone && !upInHudZone &&
                TapTiming.isShortTap(downUptime, android.os.SystemClock.uptimeMillis())) {
                // 射线投地面: 相机与控制器同口径
                val (azDeg, pitch, zoom) = camState.value
                val (px, py) = playerState.value
                val ground = rayToGround(up, size.width.toFloat(), size.height.toFloat(),
                    VillageMesh.worldX(px), VillageMesh.worldZ(py), azDeg, pitch, zoom)
                if (ground != null) {
                    // 命中采样用与渲染同一个场景时钟, 保证点的是屏幕上那一帧的 NPC。
                    val tNow = sceneClockState.value
                    var best: Crowd.Agent? = null; var bestD = 2.6f
                    for (a in agentsState.value) {
                        val pos = Crowd.posAt(a, tNow)
                        val dx = VillageMesh.worldX(pos.x) - ground.first
                        val dz = VillageMesh.worldZ(pos.y) - ground.second
                        val dist = sqrt(dx * dx + dz * dz)
                        if (dist < bestD) { bestD = dist; best = a }
                    }
                    if (best != null) onCrowdTapState.value(best)
                    else onGroundTapState.value?.invoke(
                        VillageMesh.normX(ground.first), VillageMesh.normY(ground.second))
                }
            }
        }
    }) {
        AndroidView(
            factory = { ctx ->
                val surface = SurfaceView(ctx)
                // 请求高刷: 选同分辨率下刷新率最高的显示模式(满配120Hz),
                // 并给 Surface 声明目标帧率; 系统/省电不支持时自动降, 不强锁。
                try {
                    val act = ctx as? android.app.Activity
                    @Suppress("DEPRECATION")
                    val display = if (android.os.Build.VERSION.SDK_INT >= 30)
                        act?.display else act?.windowManager?.defaultDisplay
                    val mode = display?.supportedModes
                        ?.filter { it.refreshRate >= profile.targetFps - 1f }
                        ?.maxByOrNull { it.refreshRate }
                        ?: display?.supportedModes?.maxByOrNull { it.refreshRate }
                    if (act != null && mode != null) {
                        val attrs = act.window.attributes
                        attrs.preferredDisplayModeId = mode.modeId
                        attrs.preferredRefreshRate = profile.targetFps.toFloat()
                        act.window.attributes = attrs
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        surface.holder.surface?.setFrameRate(
                            profile.targetFps.toFloat(),
                            android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                    }
                } catch (t: Throwable) {
                    android.util.Log.w("Wanshi3D", "high refresh request failed", t)
                }
                try {
                    // 构造也在 try 内: UiHelper/原生库在异常环境构造即抛
                    // UnsupportedOperationException, 旧版在 try 外导致整页崩。
                    val c = VillageFilamentController(ctx, surface, profile)
                    controller[0] = c
                    c.start()
                    // 村落由 LaunchedEffect 后台生成后补喂, 工厂不在主线程建网格
                    if (controller[0]?.pendingVillage == null) {
                        // 占位: 等待后台生成, 不阻塞首帧
                    }
                } catch (t: Throwable) {
                    failed = t.message ?: "Filament init failed"
                }
                surface
            },
            modifier = Modifier.matchParentSize()
        )
        // NPC 状态气泡 (等距经营标杆): 近处 NPC 头顶小气泡讲状态,
        // 一眼懂在干什么不用点面板; 只显最近 8 人防刷屏, 投影同目标标记口径。
        androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
            val rig = ThirdPersonCamera.rig(
                VillageMesh.worldX(playerX), VillageMesh.worldZ(playerY), playerAltM,
                camAzimuthDeg, camPitch, camZoom)
            val aspect = (size.width / size.height.coerceAtLeast(1f)).toDouble()
            val near = agents.map { a -> a to Crowd.posAt(a, tSec) }
                .map { (a, pos) ->
                    val dx = VillageMesh.worldX(pos.x) - VillageMesh.worldX(playerX)
                    val dz = VillageMesh.worldZ(pos.y) - VillageMesh.worldZ(playerY)
                    Triple(a, pos, dx * dx + dz * dz)
                }
                .filter { it.third < 30f * 30f }
                .sortedBy { it.third }.take(8)
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER
                // HUD V3 墨签气泡：暖白字压暗底，昼夜都可读。
                textSize = 30f; color = HudTokens.TEXT_BUBBLE.toInt()
                typeface = android.graphics.Typeface.DEFAULT
            }
            // 先收集候选再统一布局: 全文换行不截断, 防重叠避让,
            // 横向钳制屏内 (旧版单行无限宽+只钳中心40px, 长台词出屏截断,
            // 8 人气泡直接叠在一起)。
            class BubbleCand(val label: String, val lines: List<String>,
                                  val cx: Float, val cy: Float, val w: Float, val h: Float)
            val cands = ArrayList<BubbleCand>()
            for ((a, pos, _) in near) {
                val label = NpcBubble.label(a, tSec) ?: continue
                val proj = Occlusion.project(
                    VillageMesh.worldX(pos.x).toDouble(), 2.35,
                    VillageMesh.worldZ(pos.y).toDouble(), rig, aspect) ?: continue
                val cx = proj.first * size.width; val cy = proj.second * size.height
                if (cx < -80f || cx > size.width + 80f || cy < 0f || cy > size.height) continue
                val lines = BubbleLayout.wrap(label)
                val w = (lines.maxOf { paint.measureText(it) } + 28f)
                    .coerceAtMost(size.width - 16f)
                val h = lines.size * 36f + 18f
                cands.add(BubbleCand(label, lines, cx, cy, w, h))
            }
            val placed = BubbleLayout.place(
                cands.mapIndexed { i, c ->
                    BubbleLayout.Candidate(c.cx, c.cy, c.w, c.h, i)
                }, size.width, size.height)
            for (pl in placed) {
                val c = cands[pl.index]
                drawRoundRect(
                    color = androidx.compose.ui.graphics.Color(HudTokens.BUBBLE_BG),
                    topLeft = Offset(pl.left, pl.top),
                    size = androidx.compose.ui.geometry.Size(pl.w, pl.h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f))
                drawRoundRect(
                    color = androidx.compose.ui.graphics.Color(HudTokens.BORDER_GOLD),
                    topLeft = Offset(pl.left, pl.top),
                    size = androidx.compose.ui.geometry.Size(pl.w, pl.h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
                // 小尾巴指向 NPC 头顶锚点 (避让后气泡上移, 尾巴仍指人)
                val tailX = c.cx.coerceIn(pl.left + 12f, pl.left + pl.w - 12f)
                val tail = androidx.compose.ui.graphics.Path().apply {
                    moveTo(tailX - 7f, pl.top + pl.h - 2f)
                    lineTo(tailX + 7f, pl.top + pl.h - 2f)
                    lineTo(c.cx, c.cy + 10f); close()
                }
                drawPath(tail, androidx.compose.ui.graphics.Color(HudTokens.BUBBLE_BG))
                c.lines.forEachIndexed { i, line ->
                    drawContext.canvas.nativeCanvas.drawText(
                        line, pl.left + pl.w / 2, pl.top + 35f + i * 36f, paint)
                }
            }
        }
        // 目标标记透视: HUD 层菱形标记, 建筑遮挡也看得见选中目标在哪
        val targetAgent = agents.firstOrNull { it.seed == highlightSeed }
        if (targetAgent != null) {
            androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
                val pos = Crowd.posAt(targetAgent, tSec)
                val rig = ThirdPersonCamera.rig(
                    VillageMesh.worldX(playerX), VillageMesh.worldZ(playerY), playerAltM,
                    camAzimuthDeg, camPitch, camZoom)
                val proj = Occlusion.project(
                    VillageMesh.worldX(pos.x).toDouble(), 2.6,
                    VillageMesh.worldZ(pos.y).toDouble(), rig,
                    (size.width / size.height.coerceAtLeast(1f)).toDouble())
                if (proj != null) {
                    val cx = proj.first * size.width; val cy = proj.second * size.height
                    val r = 13f
                    val path = androidx.compose.ui.graphics.Path().apply {
                        moveTo(cx, cy - r); lineTo(cx + r * 0.7f, cy)
                        lineTo(cx, cy + r); lineTo(cx - r * 0.7f, cy); close()
                    }
                    drawPath(path, androidx.compose.ui.graphics.Color(0xFFC0392B))
                    drawPath(path, androidx.compose.ui.graphics.Color(0xFFFFE9A8),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f))
                    drawCircle(androidx.compose.ui.graphics.Color(0xFFFFE9A8), 3f,
                        androidx.compose.ui.geometry.Offset(cx, cy))
                }
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { controller[0]?.stop(); controller[0] = null }
    }
}

/**
 * 主场景村落构建（纯逻辑可单测）：图纸优先，旧手摆仅 fallback。
 * 图纸路径 = MainScenePlan.planFor(seed) 全量校验后
 * VillageMesh.buildVillageParts(plan, season, snowCover) 按图纸落位；
 * 任一环节抛错（生成器/校验/落位）回退旧种子手摆入口，
 * 并把失败原因带回调用方打日志，禁止静默把手摆冒充图纸。
 */
internal object MainSceneVillageBuilder {
    const val SOURCE_PLAN = "plan"
    const val SOURCE_FALLBACK = "fallback"

    data class Result(
        val parts: VillageMesh.VillageParts,
        val source: String,
        val planError: String?
    )

    fun build(
        seed: Int, season: VegetationGen.Season, snowCover: Boolean,
        planProvider: (Int) -> SettlementPlanV1 = { MainScenePlan.planFor(it) }
    ): Result = try {
        val plan = planProvider(seed)
        Result(VillageMesh.buildVillageParts(plan, season, snowCover),
            SOURCE_PLAN, null)
    } catch (e: Exception) {
        Result(
            VillageMesh.buildVillageParts(seed, season, snowCover),
            SOURCE_FALLBACK, e.message ?: e.javaClass.simpleName
        )
    }
}

private const val PLAYER_ID = Int.MIN_VALUE + 7
/** NPC可见上限已按画质档分级(QualityProfile.npcCap: 满配24/高16/均衡10/流畅5)。 */

/**
 * 短点判定。必须用同一个单调时钟比较按下与抬起:
 * 旧实现用 `down.uptimeMillis` 与 `System.currentTimeMillis()` 相减, 两者纪元不同,
 * 差值恒为万亿级, 短点永远被判为超时, NPC 点不中。此对象独立出来便于单测覆盖。
 */
internal object TapTiming {
    const val SHORT_TAP_MS = 600L

    fun isShortTap(downUptimeMs: Long, upUptimeMs: Long, maxMs: Long = SHORT_TAP_MS): Boolean {
        val elapsed = upUptimeMs - downUptimeMs
        return elapsed in 0 until maxMs
    }
}

/** 屏幕点 -> 地面世界坐标 (与控制器同口径: ThirdPersonCamera 距离/俯角/FOV58)。 */
internal fun rayToGround(
    tap: Offset, width: Float, height: Float,
    targetX: Float, targetZ: Float, azimuthDeg: Float, pitch: Float, zoom: Float
): Pair<Float, Float>? {
    if (width <= 0 || height <= 0) return null
    // 与控制器同一口径: ThirdPersonCamera 真第三人称机位
    val rig = ThirdPersonCamera.rig(targetX, targetZ, 0f, azimuthDeg, pitch, zoom)
    val camX = rig.camX; val camY = rig.camY; val camZ = rig.camZ
    // 相机基向量
    var fx = rig.lookX - camX; var fy = rig.lookY - camY; var fz = rig.lookZ - camZ
    val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
    // right = normalize(cross(worldUp, -forward)); up2 = cross(right, forward)
    var rx = -fz; var ry = 0.0; var rz = fx
    val rl = sqrt(rx * rx + ry * ry + rz * rz); if (rl == 0.0) return null
    rx /= rl; ry /= rl; rz /= rl
    val ux = ry * fz - rz * fy; val uy = rz * fx - rx * fz; val uz = rx * fy - ry * fx
    val ndcX = (tap.x / width) * 2 - 1
    val ndcY = 1 - (tap.y / height) * 2
    val tanHalf = tan(Math.toRadians(ThirdPersonCamera.FOV_DEG / 2))
    val aspect = width / height
    var dx = fx + rx * ndcX * tanHalf * aspect + ux * ndcY * tanHalf
    var dy = fy + ry * ndcX * tanHalf * aspect + uy * ndcY * tanHalf
    var dz = fz + rz * ndcX * tanHalf * aspect + uz * ndcY * tanHalf
    if (dy >= -0.001) return null
    val t = -camY / dy
    return (camX + dx * t).toFloat() to (camZ + dz * t).toFloat()
}

/**
 * NPC 状态气泡文案 (纯逻辑可单测): 优先事件/对话提示, 其次当前动作;
 * 赶路不常驻刷屏 (返回 null), 交谈/劳作/歇息/病卧/被抱才冒泡。
 */
internal object NpcBubble {
    private val GOODS = listOf(
        "炊饼" to "三文", "青菜" to "五文一把", "粗布" to "十二文一尺",
        "草药" to "二十文一包", "馄饨" to "八文一碗", "灯笼" to "十五文一只",
        "豆腐脑" to "四文一碗", "花布" to "十八文一尺", "凉茶" to "两文一碗",
        "糖人儿" to "五文一个")
    private fun occupation(a: Crowd.Agent) = when (a.role) {
        Crowd.Role.FARMER -> "农户"; Crowd.Role.VENDOR -> "商贩"
        Crowd.Role.SCHOLAR -> "读书人"; Crowd.Role.JIANGHU -> "旅人"
        Crowd.Role.CULTIVATOR -> "修士"; Crowd.Role.WOMAN -> "农户"
        Crowd.Role.CHILD -> "旅人"; Crowd.Role.OFFICIAL -> "差役"
        Crowd.Role.MONK -> "旅人"; Crowd.Role.ELDER -> "旅人"
    }
    /** 取真台词首句全文 (不截断加省略号, 显示层换行完整呈现); 每 6 秒轮换一句。 */
    private fun excerpt(line: String): String {
        val first = line.split('。','！','？','；').firstOrNull { it.isNotBlank() } ?: line
        return first.trim()
    }
    fun label(a: Crowd.Agent, tSec: Float = 0f): String? {
        val bucket = (tSec / 6f).toInt()
        return when {
            a.dialogue.isNotBlank() -> excerpt(a.dialogue)
            a.role == Crowd.Role.VENDOR -> {
                val (goods, price) = GOODS[Math.floorMod(a.seed, GOODS.size)]
                val line = com.wanshi.game.DialogueCorpusPack.bubbleLine(
                    "商贩", "集市吆喝", a.seed + bucket * 131, goods, price)
                if (line == null) "$goods $price" else excerpt(line)
                    .let { if (price in it || goods in it) it else "$goods$price，$it" }
            }
            a.action == Crowd.CrowdAction.TALK -> {
                val line = com.wanshi.game.DialogueCorpusPack.bubbleLine(
                    occupation(a), "", a.seed + bucket * 131)
                line?.let { excerpt(it) } ?: "交谈中"
            }
            a.eventTag.isNotBlank() && a.eventTag != "命名" -> a.eventTag
            a.action == Crowd.CrowdAction.LABOR -> "劳作中"
            a.action == Crowd.CrowdAction.REST -> "歇息"
            a.action == Crowd.CrowdAction.LIE -> "病卧"
            a.action == Crowd.CrowdAction.HELD -> "被抱着"
            else -> null
        }
    }
}


/**
 * NPC 气泡布局 (纯逻辑可单测): 全文换行 + 防重叠。
 * 旧版单行绘制、无限宽、中心只钳 40px: 长台词出屏被截断,
 * 近处多人气泡互相叠压看不清。修法: 按字数换行 (优先标点断行,
 * 拼接还原原文不丢字), 近者优先占位, 后来者向上避让,
 * 横向钳制屏内, 实在放不下隐藏最远者而不是叠着画。
 */
internal object BubbleLayout {
    data class Candidate(val cx: Float, val cy: Float, val w: Float, val h: Float,
                         val priority: Int)
    data class Placed(val index: Int, val left: Float, val top: Float,
                      val w: Float, val h: Float)

    /** 全文换行: 每行至多 [maxChars] 字, 优先在标点后断行, 不丢字不加省略号。 */
    fun wrap(text: String, maxChars: Int = 14): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return listOf(t)
        val lines = ArrayList<String>()
        var rest = t
        while (rest.length > maxChars) {
            var cut = maxChars
            // 在后半段找标点断行, 读起来不断句
            for (i in maxChars - 1 downTo maxChars / 2) {
                if (rest[i] in "，、；：·") { cut = i + 1; break }
            }
            lines.add(rest.substring(0, cut))
            rest = rest.substring(cut)
        }
        if (rest.isNotEmpty()) lines.add(rest)
        return lines
    }

    /**
     * 防重叠摆放: [Candidate.cy] 为头顶锚点, 气泡默认在其上方。
     * 按 priority 升序 (近者优先) 占位; 与已放气泡重叠则上移避让;
     * 上移超出屏顶仍放不下则放弃该气泡 (隐藏远者, 不叠画)。
     */
    fun place(cands: List<Candidate>, screenW: Float, screenH: Float,
              pad: Float = 6f, topMargin: Float = 8f): List<Placed> {
        val placed = ArrayList<Placed>()
        for (c in cands.sortedBy { it.priority }) {
            val left = (c.cx - c.w / 2).coerceIn(4f, (screenW - c.w - 4f).coerceAtLeast(4f))
            var top = (c.cy - c.h).coerceAtMost(screenH - c.h - 4f)
            var guard = 0
            while (guard++ < 32) {
                val hit = placed.firstOrNull { p ->
                    left < p.left + p.w + pad && left + c.w + pad > p.left &&
                        top < p.top + p.h + pad && top + c.h + pad > p.top
                } ?: break
                top = hit.top - c.h - pad
            }
            if (top < topMargin) continue // 放不下: 隐藏, 不与他人重叠
            placed.add(Placed(c.priority, left, top, c.w, c.h))
        }
        return placed.sortedBy { it.index }
    }
}
