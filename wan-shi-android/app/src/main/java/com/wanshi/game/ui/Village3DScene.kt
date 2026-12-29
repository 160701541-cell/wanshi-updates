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
import com.wanshi.game.BeastEcology
import com.wanshi.game.Cultivation
import com.wanshi.game.DialogueCorpusPack
import com.wanshi.game.DialogueLibrary
import com.wanshi.game.MainScenePlan
import com.wanshi.game.SettlementPlanV1
import com.wanshi.game.NpcAnimState
import com.wanshi.game.ui.HudTokens
import com.wanshi.game.GameState
import com.wanshi.game.StudySet
import com.wanshi.game.Seasons
import com.wanshi.game.SpiritRootNpc
import com.wanshi.game.Weather
import com.wanshi.game.WorldGen
import com.wanshi.game.render3d.QualityDetector
import com.wanshi.game.render3d.FrameDiag
import com.wanshi.game.render3d.RenderEnv
import com.wanshi.game.render3d.RenderDrawStats
import com.wanshi.game.render3d.VillageFilamentController
import com.wanshi.game.render3d.VfxParticles
import com.wanshi.game.render3d.PlantFeed
import com.wanshi.game.render3d.VegetationGen
import com.wanshi.game.render3d.VillageMesh
import com.wanshi.game.render3d.DomesticAnimalMesh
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
// 施工线12: NPC 沿 A* 路径行走缓存 (键含 winter), 渲染/点选/距离/气泡
// 共用同一位置真值; 此前主场景 Crowd.posAt 直线往返穿墙, 与 IsoScene 两套真值。
private val npcWalkerCache = HashMap<Triple<Int, Int, Boolean>, com.wanshi.game.VillageWalk.NpcWalker?>()
private fun npcWalkSample(a: Crowd.Agent, villageSeed: Int, winter: Boolean, t: Float):
    com.wanshi.game.VillageWalk.Sample? {
    if (a.action != Crowd.CrowdAction.WALK) return null
    val w = npcWalkerCache.getOrPut(Triple(a.seed, villageSeed, winter)) {
        com.wanshi.game.VillageWalk.npcWalker(a.seed, villageSeed, winter,
            a.x0, a.x1, a.laneY, a.phase)
    } ?: return null
    return w.sample(t)
}
private fun npcNormPos(a: Crowd.Agent, villageSeed: Int, winter: Boolean, t: Float): Crowd.Pos {
    val sm = npcWalkSample(a, villageSeed, winter, t)
    return if (sm != null) Crowd.Pos(sm.x, sm.y, if (sm.headingRad >= 0) 1f else -1f, sm.walking)
           else Crowd.posAt(a, t)
}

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
    camAzimuthDeg: Float = 0f, camPitch: Float = 0.38f, // camera-third: 与CameraState/MainActivity默认一致, 防漏传更陡
    playerAltM: Float = 0f,
    // 玩家动作库 id (GaitPose.ACTION_*): 打坐/攻击驱动姿态+序列帧特效同场景合演
    playerAction: Int = 8,
    onTransform: ((Float, Float, Float, Float) -> Unit)? = null,
    hudPanelOpen: Boolean = false,
    onTargetDistance: ((Float?) -> Unit)? = null,
    // 可交互书房快照与距离回调 (StudySet): MainActivity 持有状态, 本层只透传
    studySnapshot: StudySet.Snapshot? = null,
    onStudyDistance: ((Float?) -> Unit)? = null,
    onBootProgress: (Float) -> Unit = {}
) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf<String?>(null) }
    var filamentRetries by remember { mutableStateOf(0) }
    val controller = remember { arrayOfNulls<VillageFilamentController>(1) }
    // Filament 失败不再一锤定音 (fix-0827): 3s 后自动重试至多 2 次,
    // SurfaceView/控制器随重组重建; 仍失败才停 Canvas 且原因 HUD 可见。
    LaunchedEffect(failed) {
        // code67: 同进程至多重建 1 次 engine (Vulkan->OpenGL);
        // 第二次重建 (safeMode) 收益低而 engine 反复创建/销毁
        // 正是 native 闪退嫌疑, 失败直接回退等 HD-2D。
        if (failed != null && filamentRetries < 1) {
            kotlinx.coroutines.delay(3000)
            // code65: 重试前先停旧控制器并清引用, 防旧 engine/
            // Choreographer 回调与新控制器并存抢 native 资源,
            // 也防帧循环读旧 c.failed 立刻把重试打回 (重试被烧)。
            runCatching { controller[0]?.stop() }
            controller[0] = null
            filamentRetries++
            failed = null
        }
    }
    // 模拟器/Robolectric/软件渲染: Filament 原生库不可用会拖死模拟器,
    // 直接 Canvas 回退(玩法/HUD/手势不变), 验收能截到真界面。真机不受影响。
    // code65: 单次 decision, 防 shouldDisableFilament/disableReason
    // 两次读 prefs 开关被改时路径与原因自相矛盾。
    val renderDecision = remember { RenderEnv.decision(context) }
    // code67: 上次 Filament attempt 标记未清 = 上次 native 闪退死在
    // 真3D路径, 本次不再赌, 直接回退 (HD-2D 接线后此处切 HD-2D)。
    val crashGuarded = remember {
        runCatching {
            context.getSharedPreferences("render_guard", android.content.Context.MODE_PRIVATE)
                .getString("filament_attempt", null) != null
        }.getOrDefault(false)
    }
    val disableFilament = renderDecision.first || crashGuarded
    val renderReasonBase = renderDecision.second
    FrameDiag.renderReason = failed?.let {
        // code66: 异常全文进 reason (旧 take(60) 把类名后消息截掉,
        // 真机截图只剩 initStep 无法定案); HUD 多行显示见 FpsHud。
        "filamentFailed(retry=$filamentRetries/2):" + it.replace(' ', '_')
    } ?: if (crashGuarded) "crashGuard:prevFilamentNativeCrash" else renderReasonBase
    // 回退手绘路径没有 Filament 里程碑: 直接报入世撤开场层, 不许卡死盖屏。
    LaunchedEffect(disableFilament, failed) {
        if (disableFilament || failed != null) onBootProgress(BootProgress.PRESENTED)
    }
    if (disableFilament || failed != null) {
        // HD-2D 主线 (2026-12-21 真3D档倒下): 回退不再手绘, 改真资产
        // 离线渲染精灵层; 同签名同真值, 玩法/HUD/手势不变。
        Hd2dVillageScene(state, tSec, modifier, crowdTier, highlightSeed, onCrowdTap,
            playerAgent, playerX, playerY, playerFacing, onGroundTap, pathIso,
            playerSpeedMs, camZoom, camPanX, camPanY, camAzimuthDeg, camPitch,
            playerAltM, onTransform, hudPanelOpen,
            onTargetDistance = onTargetDistance) // v0.4.50: HD-2D 路径回传目标距离, 旧版恒 null 致互动门控失真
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
    // 开场门禁: 真里程碑进度, 首帧真呈现前开场层盖住 Surface(治白/花)。
    var bootProgress by remember { mutableStateOf(0.05f) }
    // 竞态防护 (F7 场景消失): 村落/外观在后台生成, 若完成时控制器尚未创建
    // 或刚被切页销毁重建, 旧版 controller[0]?.pendingVillage 直接丢弃,
    // 画面只剩 Skybox 纯色 (白/紫/黑) 且批数 0 永不恢复。现先存状态,
    // 控制器创建时补喂, 生成完成时双写。
    val pendingVillageState = remember {
        mutableStateOf<Pair<String, VillageMesh.VillageParts>?>(null)
    }
    val appearancesState = remember {
        mutableStateOf<Map<Int, VillageFilamentController.Appearance>>(emptyMap())
    }
    // 画质档位自动检测: 旗舰机(120Hz/大内存/Vulkan1.1+)满配120帧+24NPC+远距,
    // 低端机守流畅档。只影响渲染上限, 世界模拟人数不变。
    val profile = remember { QualityDetector.detect(context) }
    val profileState = rememberUpdatedState(profile)

    // 村落静态 GLB: 地点/季节变化时后台生成。主场景切图纸生成:
    // MainScenePlan 按种子出 SettlementPlanV1 图纸, VillageMesh 按图纸
    // 落位 (四季植被同口径); 图纸生成/校验失败才 fallback 旧手摆
    // 并打日志, 不静默降级。
    LaunchedEffect(Unit) {
        while (true) {
            val c = controller[0]
            bootProgress = BootProgress.of(
                engineReady = c?.engineReady == true,
                surfaceReady = c?.surfaceReady == true,
                villageGenerated = pendingVillageState.value != null,
                villageLoaded = c?.villageLoaded == true,
                presentedCurrentSurface = c?.presentedCurrentSurface == true
            )
            onBootProgress(bootProgress)
            if (BootProgress.shouldDismiss(bootProgress)) {
                // 已入世: 低频守望 Surface 重建(切后台/横竖屏), 重建即回盖屏档
                kotlinx.coroutines.delay(500)
            } else {
                kotlinx.coroutines.delay(80)
            }
        }
    }
    // plant-0022: 物候/天气/绝对天喂植物生成; 按月+天气重建,
    // 年龄增量按年取整进键, 禁每帧/每天重建 GLB
    val weatherKind = Weather.of(state)
    val plantFeed = remember(state.month, state.year, weatherKind) {
        PlantFeed.of(state.month,
            Seasons.absoluteDay(state.year, state.month, state.day),
            weatherKind)
    }
    LaunchedEffect(villageSeed, vegSeason, winter, plantFeed) {
        val result = withContext(Dispatchers.Default) {
            MainSceneVillageBuilder.build(villageSeed, vegSeason, winter, plantFeed)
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
        // plant-0022: key 必须含 feed 指纹, 否则控制器 key 去重
        // (VillageFilamentController:338) 会吞掉物候变化不重载村落
        val pending = ("${result.source}/$villageSeed/$vegSeason/$winter/" +
            "${plantFeed.leafStage}-${plantFeed.leafFall}-" +
            "${plantFeed.windMs}-${plantFeed.ageOffsetYears.toInt()}") to result.parts
        pendingVillageState.value = pending
        controller[0]?.pendingVillage = pending
    }
    // 外观表
    LaunchedEffect(agents, playerAgent, highlightSeed) {
        val map = HashMap<Int, VillageFilamentController.Appearance>()
        agents.forEach { a ->
            // fix-1404/L27: 礼服袍/滚边取 CeremonyColors 唯一口径 (HEAD 真3D
            // 原取职业色, 婚嫁队不红/送葬队不白; HEAD 无 ClothingTier 分档段,
            // 非礼服仍职业色, 不顺带引入 cloth 线)。
            val robe = com.wanshi.game.cloth.CeremonyColors.robeArgb(a.eventTag)
                ?: a.role.robeArgb
            val trim = com.wanshi.game.cloth.CeremonyColors.trimArgb(a.eventTag)
                ?: a.role.trimArgb
            // char-genes: genes 单源体宽覆盖 Crowd.bodyWidth (禁双算乘积),
            // 有效高 = 阶段基数 x 个体扰动; OLD 白发 genes 内已强制。
            val g = WorldGen.genes(a.seed, a.stage)
            map[a.seed] = VillageFilamentController.Appearance(
                robe, trim, a.role.hat,
                (a.stage.heightScale * g.heightScale).coerceIn(0.30f, 1.12f), false,
                highlighted = a.seed == highlightSeed,
                bodyWidth = g.bodyWidth, stoop = a.stage.stoop,
                hairArgb = g.hairArgb,
                female = a.role == Crowd.Role.WOMAN, variantSeed = a.seed,
                skinArgb = g.skinArgb, faceWidth = g.faceWidth,
                eyeSpacing = g.eyeSpacing, noseSize = g.noseSize,
                hairStyle = g.hairStyle, robeShade = g.robeShade,
                robePattern = g.robePattern, beard = g.beard)
        }
        playerAgent?.let { p ->
            val g = WorldGen.genes(p.seed, p.stage)
            map[PLAYER_ID] = VillageFilamentController.Appearance(
                p.role.robeArgb, 0xFFD8B878, p.role.hat,
                (p.stage.heightScale * g.heightScale).coerceIn(0.30f, 1.12f), true,
                bodyWidth = g.bodyWidth, stoop = p.stage.stoop,
                hairArgb = g.hairArgb,
                female = p.role == Crowd.Role.WOMAN, variantSeed = p.seed,
                skinArgb = g.skinArgb, faceWidth = g.faceWidth,
                eyeSpacing = g.eyeSpacing, noseSize = g.noseSize,
                hairStyle = g.hairStyle, robeShade = g.robeShade,
                robePattern = g.robePattern, beard = g.beard)
        }
        appearancesState.value = map
        controller[0]?.appearances = map
    }
    // 每帧喂位置/镜头 (Compose 帧时钟, 与 HUD 同步)
    val frameState = rememberUpdatedState(
        Triple(playerX, playerY, playerFacing) to Triple(camAzimuthDeg, camPitch, camZoom))
    val altState = rememberUpdatedState(playerAltM)
    val speedState = rememberUpdatedState(playerSpeedMs)
    val playerActionState = rememberUpdatedState(playerAction)
    // 玩家灵根属性 (招式粒子颜色/运动族): 确定性推导, 同名恒定
    val playerElement = remember(state.name) { Cultivation.spiritRoot(state).element }
    val hourState = rememberUpdatedState(state.hour)
    // fix-1404: 妖兽生态每帧取最新 state (LaunchedEffect(Unit) 闭包里的
    // state 是首帧旧值, 不用 updatedState 会刷首个地点的妖兽不更新)
    val stateState = rememberUpdatedState(state)
    // 真时辰/真日期(天空线1222): 分钟进hourFloat, 年积日(360天年缩放365)+绝对日进Frame
    val minuteState = rememberUpdatedState(state.minute)
    val dayOfYearState = rememberUpdatedState(
        (((state.month - 1) * 30 + state.day - 1) * 365 / 360) + 1)
    val absoluteDayState = rememberUpdatedState(
        com.wanshi.game.Seasons.absoluteDay(state.year, state.month, state.day))
    // 日内演化(天空线): 6小时块维持/好转/变坏一步, 画面天气随state.hour走
    val weatherState = rememberUpdatedState(Weather.intraDay(state).ordinal)
    val agentsFrameState = rememberUpdatedState(agents)
    val highlightState = rememberUpdatedState(highlightSeed)
    val distCallbackState = rememberUpdatedState(onTargetDistance)
    val studyState = rememberUpdatedState(studySnapshot)
    val studyDistCallbackState = rememberUpdatedState(onStudyDistance)
    // 共享单调场景时钟: 渲染与点选命中用同一个时间基准, 避免点的是"过去某一帧"的 NPC 位置。
    val sceneClockState = remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        var prevPX = Float.NaN; var prevPZ = Float.NaN; var playerHeading = 1.5708f
        var lastDistReported: Float? = null
        var cachedBeasts: List<BeastEcology.BeastAgent> = emptyList()
        var lastBeastFetch = -1f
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
                    val tp = npcNormPos(target, villageSeed, winter, t) // 施工线12 同渲染真值
                    val d = VillageLoop.distanceM(
                        VillageMesh.worldX(p.first), VillageMesh.worldZ(p.second),
                        VillageMesh.worldX(tp.x), VillageMesh.worldZ(tp.y))
                    val prev = lastDistReported
                    if (prev == null || kotlin.math.abs(d - prev) > 0.4f) {
                        lastDistReported = d; distCallbackState.value?.invoke(d)
                    }
                }
                val pwx = VillageMesh.worldX(p.first); val pwz = VillageMesh.worldZ(p.second)
                // 书房距离: 首栋民居中心 (与控制器 loadStudySet 锚点同源)
                pendingVillageState.value?.second?.buildings?.firstOrNull()?.let { b ->
                    studyDistCallbackState.value?.invoke(
                        VillageLoop.distanceM(pwx, pwz, b.cx, b.cz))
                }
                if (!prevPX.isNaN()) {
                    val dx = pwx - prevPX; val dz = pwz - prevPZ
                    if (dx * dx + dz * dz > 0.0004f) playerHeading = atan2(dx, dz)
                }
                prevPX = pwx; prevPZ = pwz
                // fix-1404 妖兽进 Filament 真3D (旧版只接 IsoScene Canvas,
                // 真机主画面看不见妖兽): 生态个体 0.25s 节流取一次
                // (agents 含 ensure 首帧写默认值, 不逐帧调), 位置/近身
                // 行为逐帧算, 口径与 Canvas 线18 一致 (栖息地才有、绝迹
                // 零个体、凝丹以上威慑不躲、弱兽外推、领地漫游)。
                // 坐标: BeastAgent.x/y 是 Iso 世界单位 (玩家 wx=1.4+nx*33,
                // wy=3.8+(ny-0.58)*57), 先逆变换回归一化再 worldX/Z 米制,
                // 与 Canvas 同一落点, 不另编一套位置。
                if (t - lastBeastFetch > 0.25f) {
                    lastBeastFetch = t
                    val st = stateState.value
                    cachedBeasts = BeastEcology.agents(st,
                        WorldGen.worldSeed(st.name + st.lifeNumber), t,
                        threatDist = 99f)
                }
                val pix = 1.4f + p.first * 33f
                val piy = 3.8f + (p.second - 0.58f) * 57f
                // beastCap 出路定死 (L27, 禁少计): 不用原包 npcCap 推 8/5/3
                // (绕开预算公式硬画), 改走 L18 QualityProfile.beastCap 动态
                // 封顶: reserved 取 diag 实测 freshReserved, 无实测回退
                // reservedEstimate (满配估算下四档 cap=0, 如实不画兽, 不抬
                // 预算不砍 NPC); 每兽按最坏 7 部件计, 灵兽在场才预留其 7。
                // 预算真出路=降 reserved 合批 (beastcap-budget 件) 另行落仓,
                // 未落前 cap 随实测 reserved 放行 (ULTRA reserved<=87 满 8)。
                val beastCap = profileState.value.beastCap(
                    RenderDrawStats.freshReserved(System.currentTimeMillis())
                        ?: profileState.value.reservedEstimate(),
                    petReserved = stateState.value.petBeast.isNotBlank())
                val beastActors = cachedBeasts.mapIndexed { idx, beast ->
                    val bdx = beast.x - pix; val bdy = beast.y - piy
                    val dist = sqrt(bdx * bdx + bdy * bdy)
                    val near = dist < 1.6f
                    val fleeK = if (near && beast.realmIndex < 2)
                        (1.6f - dist) * 0.9f else 0f
                    val ux = if (dist > 0.01f) bdx / dist else 1f
                    val uy = if (dist > 0.01f) bdy / dist else 0f
                    val wander = sin(t * 0.35f * beast.speedMult +
                        beast.seed % 13) * 0.35f * beast.territoryRadius *
                        beast.speedMult.coerceAtMost(1.2f)
                    val ix = beast.x + ux * fleeK + wander
                    val iy = beast.y + uy * fleeK + wander * 0.6f
                    val bwx = VillageMesh.worldX((ix - 1.4f) / 33f)
                    val bwz = VillageMesh.worldZ((iy - 3.8f) / 57f + 0.58f)
                    val threaten = beast.behavior ==
                        BeastEcology.Behavior.THREATEN ||
                        (near && beast.realmIndex >= 2)
                    val heading = if (near || threaten)
                        atan2(pwx - bwx, pwz - bwz) // 近身/威慑正对玩家
                    else (beast.seed % 628) / 100f + sin(t * 0.13f + beast.seed) * 0.7f
                    val ddx = bwx - pwx; val ddz = bwz - pwz
                    (ddx * ddx + ddz * ddz) to VillageFilamentController.BeastActor(
                        id = -1000 - idx, // 负数段与 NPC seed/PLAYER_ID 隔离
                        x = bwx, z = bwz,
                        altM = if (beast.herdId == "eagle")
                            7.0f + 0.8f * sin(t * 0.6f + beast.seed % 11) else 0f,
                        headingRad = heading,
                        speedMult = beast.speedMult +
                            if (fleeK > 0f) 0.8f else 0f,
                        seed = beast.seed, herdId = beast.herdId,
                        form = beast.form, scale = beast.scale,
                        auraArgb = beast.auraArgb,
                        auraIntensity = beast.auraIntensity,
                        behavior = when {
                            threaten -> 1
                            beast.behavior ==
                                BeastEcology.Behavior.HIBERNATE -> 2
                            else -> 0
                        },
                        headDip = beast.headDip,
                        withJuvenile = beast.withJuvenile)
                }.sortedBy { it.first }.take(beastCap).map { it.second }
                    .toMutableList()
                // 灵兽跟随进真3D (与 Canvas 同口径: 物种名映射、亲密度
                // 定灵光、玩家侧后; 未知物种名兜底狼形不崩不隐形)
                val stNow = stateState.value
                if (stNow.petBeast.isNotBlank()) {
                    val petHerd = when {
                        stNow.petBeast.contains("狐") -> "fox"
                        stNow.petBeast.contains("蛇") -> "snake"
                        stNow.petBeast.contains("猿") -> "ape"
                        stNow.petBeast.contains("鹰") -> "eagle"
                        stNow.petBeast.contains("龟") -> "turtle"
                        else -> "wolf"
                    }
                    beastActors.add(VillageFilamentController.BeastActor(
                        id = -900001,
                        x = pwx - sin(playerHeading) * 0.95f +
                            cos(playerHeading) * 0.55f,
                        z = pwz - cos(playerHeading) * 0.95f -
                            sin(playerHeading) * 0.55f,
                        altM = if (petHerd == "eagle") 2.2f else 0f,
                        headingRad = playerHeading,
                        speedMult = if (speedState.value > 0f) 1.4f else 0.3f,
                        seed = 777, herdId = petHerd, form = "兽形",
                        scale = 0.55f, auraArgb = 0xFF7FB069L,
                        auraIntensity = (stNow.petBond / 100f).coerceIn(0.1f, 1f)))
                }
                // 家畜进真3D: 村内固定点位确定性游走 (鸡群啄食/土狗/黑猪),
                // id 负数段 -2000 起与妖兽/NPC 隔离; 夜里归圈速度降。
                val domestic = listOf(
                    Triple("chicken", -14f, 6f), Triple("chicken", -12.5f, 7.5f),
                    Triple("rooster", -13f, 5f), Triple("chicken", 16f, -8f),
                    Triple("dog", 4f, 10f), Triple("pig", -20f, -12f),
                    Triple("pig", -18f, -13.5f), Triple("dog", -6f, -16f))
                domestic.forEachIndexed { di, (kind, hx, hz) ->
                    val ph = di * 1.7f
                    val wx = hx + sin(t * 0.11f + ph) * 2.2f
                    val wz = hz + cos(t * 0.09f + ph * 1.3f) * 1.8f
                    beastActors.add(VillageFilamentController.BeastActor(
                        id = -2000 - di, x = wx, z = wz, altM = 0f,
                        headingRad = atan2(cos(t * 0.11f + ph), -sin(t * 0.09f + ph * 1.3f)),
                        speedMult = 0.35f, seed = 3100 + di * 37,
                        herdId = kind, form = "家畜", scale = 1f,
                        auraArgb = 0L, auraIntensity = 0f,
                        headDip = if (kind == "chicken" || kind == "rooster")
                            DomesticAnimalMesh.headDip(kind, t, 3100 + di * 37) else 0f))
                }
                c.frame = VillageFilamentController.Frame(
                    player = VillageFilamentController.Actor(
                        PLAYER_ID, pwx, pwz,
                        altState.value, playerHeading, speedState.value, 0,
                        action = playerActionState.value,
                        element = playerElement),
                    // NPC可见上限按档(满配24/高16/均衡10/流畅5), batches预算随档
                    // (满配160, 低端50)。只渲染最近者(选中优先), 远处NPC仍在
                    // 世界模拟/点选, 走近即出现, 不砍内容。
                    npcs = agentsFrameState.value.map { a ->
                        // 施工线12: 行走 NPC 沿 A* 路径 (驻足/缓入缓出/真速度朝向),
                        // 无路或非行走退回 Crowd.posAt 差分。
                        val sm = npcWalkSample(a, villageSeed, winter, t)
                        val pos = if (sm != null) Crowd.Pos(sm.x, sm.y, 1f, sm.walking)
                                  else Crowd.posAt(a, t)
                        val ax = VillageMesh.worldX(pos.x); val az = VillageMesh.worldZ(pos.y)
                        val dx = ax - pwx; val dz = az - pwz
                        val ahead = Crowd.posAt(a, t + 0.12f)
                        val vx = (VillageMesh.worldX(ahead.x) - ax) / 0.12f
                        val vz = (VillageMesh.worldZ(ahead.y) - az) / 0.12f
                        val spd = sm?.speedMs ?: sqrt(vx * vx + vz * vz)
                        // NPC 动作接线: 行为状态->动作库 id 必须传进 Actor,
                        // 此前不传恒默认 0, 劳作/交谈/歇息/病卧全站着不动。
                        val anim = NpcAnimState.of(a, spd)
                        val heading = when {
                            sm != null && sm.walking -> sm.headingRad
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
                                action = anim.gaitAction,
                                // 修士/僧人给确定性五行灵根粒子; 凡人不放
                                element = if (a.role == Crowd.Role.CULTIVATOR ||
                                    a.role == Crowd.Role.MONK)
                                    VfxParticles.elementForSeed(a.seed) else "",
                                // 真受伤才流血; 病卧(LIE->HURT)不喷血
                                hurt = a.eventTag.contains("受伤") ||
                                    a.eventTag.contains("重伤")))
                    }.sortedBy { it.first }.take(profileState.value.npcCap).map { it.third },
                    azimuthDeg = cam.first, pitch = cam.second, zoom = cam.third,
                    hour = hourState.value, tSec = t,
                    weather = weatherState.value,
                    // 删假推进 (t%300)/300: 旧式5真实分钟内虚增1游戏小时再回绕跳变,
                    // 与存档时钟双真值; 现只认存档时+分, 世界时钟推进state即推进天空。
                    hourFloat = hourState.value + minuteState.value / 60f,
                    dayOfYear = dayOfYearState.value,
                    absoluteDay = absoluteDayState.value,
                    // 御剑尾迹进真3D (vfx-0022): flyoverNow 判定真且在
                    // 过境窗口才喂 ParticleCue, 剑头逐帧平移, startT
                    // 用本趟起点保槽 key 稳定。此前仅 IsoScene 手绘。
                    particleCues = if (SpiritRootNpc.flyoverNow(stNow))
                        VfxParticles.swordTrailAt(t, pwx, pwz)?.let { head ->
                            listOf(VillageFilamentController.ParticleCue(
                                kind = VfxParticles.Kind.SWORD_TRAIL,
                                x = head[0], z = head[1], altM = head[2],
                                startT = VfxParticles.swordPassStart(t),
                                seed = 9022))
                        } ?: emptyList()
                    else emptyList(),
                    beasts = beastActors,
                    study = studyState.value,
                    // 随身灯: 物品持有判定未接线前夜间自动点亮 (litFactor 白天自熄),
                    // 接背包后改读持有火把/灯笼状态, 勿长期免费发光。
                    heldLight = true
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
                        val pos = npcNormPos(a, villageSeed, winter, tNow) // 施工线12 点选同渲染真值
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
                    // code66 重试阶梯: 首试 Vulkan 优先; retry1 强制
                    // OpenGL (引擎建得起渲染器建不起的机型有路退);
                    // retry2 OpenGL+安全模式关全部可选后期。
                    val c = VillageFilamentController(ctx, surface, profile,
                        backendOverride = if (filamentRetries >= 1)
                            com.google.android.filament.Engine.Backend.OPENGL else null,
                        safeMode = filamentRetries >= 2)
                    controller[0] = c
                    c.start()
                    // 补喂竞态期已生成的村落/外观, 防空场景纯色地面
                    pendingVillageState.value?.let { c.pendingVillage = it }
                    if (appearancesState.value.isNotEmpty()) {
                        c.appearances = appearancesState.value
                    }
                    // 村落由 LaunchedEffect 后台生成后补喂, 工厂不在主线程建网格
                    if (controller[0]?.pendingVillage == null) {
                        // 占位: 等待后台生成, 不阻塞首帧
                    }
                } catch (t: Throwable) {
                    failed = "initStep=${controller[0]?.initStep ?: "ctor"} " +
                        "backend=${controller[0]?.backendName ?: "?"} " +
                        "${t.javaClass.name}: ${t.message ?: "Filament init failed"}" +
                        (controller[0]?.initWarnings?.takeIf { it.isNotEmpty() }
                            ?.let { " warnings=$it" } ?: "")
                    // code66: 失败即 teardown 释放 engine 再等重试,
                    // 防半初始化 engine 泄漏毒化下一次创建。
                    runCatching { controller[0]?.stop() }
                    controller[0] = null
                    android.util.Log.e("Wanshi3D", "Filament init failed", t)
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
            val near = agents.map { a -> a to npcNormPos(a, villageSeed, winter, tSec) }
                .map { (a, pos) ->
                    val dx = VillageMesh.worldX(pos.x) - VillageMesh.worldX(playerX)
                    val dz = VillageMesh.worldZ(pos.y) - VillageMesh.worldZ(playerY)
                    Triple(a, pos, dx * dx + dz * dz)
                }
                // 同屏上限 3 泡 / 18m (旧近30m取8人恒满屏8泡)
                .filter { it.third < 18f * 18f }
                .sortedBy { it.third }.take(3)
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
            val shownLabels = HashSet<String>()
            for ((a, pos, distSq) in near) {
                val ctx = NpcBubble.Context(
                    hour = state.hour, weather = Weather.of(state).label,
                    place = state.location,
                    playerDistM = kotlin.math.sqrt(distSq),
                    // 关系口径与点选对话统一: affinityTier 六档, 不再三档另算
                    relationship = DialogueLibrary.affinityTier(a.affinity))
                // 同屏去重: 已用句传 excludeLabels 在本 bucket 内重选,
                // 不再 label(tSec+6f) 借下一 bucket 的句子污染冷却
                val label = NpcBubble.label(a, tSec, ctx, shownLabels)
                    ?.takeIf { it !in shownLabels } ?: continue
                shownLabels.add(label)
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
        onDispose { runCatching { controller[0]?.stop() }; controller[0] = null }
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
        feed: PlantFeed.Feed? = null,
        planProvider: (Int) -> SettlementPlanV1 = { MainScenePlan.planFor(it) }
    ): Result = try {
        val plan = planProvider(seed)
        Result(VillageMesh.buildVillageParts(plan, season, snowCover, feed),
            SOURCE_PLAN, null)
    } catch (e: Exception) {
        Result(
            VillageMesh.buildVillageParts(seed, season, snowCover, feed),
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
 * NPC 状态气泡文案 (纯逻辑可单测): 按时辰/天气/地点/职业/关系生成,
 * 夜里不卖货、货价对应、交谈话题连贯。
 */
internal object NpcBubble {
    /**
     * 气泡上下文: 时辰/天气/地点/关系决定说什么。
     * 旧版只按职业从语料随机抽句、货名价钱另按种子拼, 于是
     * 23时卖油条、灯笼十五文配鸭子大鹅、八文一碗包全出来了。
     * 现在: 摊型由种子固定, 货与价与单位在同一条目里绑定,
     * 时辰/天气/地点先过门禁再选句; 交谈走话题串, 连续轮换
     * 是同一话题的下文, 不是每6秒换一个不相干的话题。
     */
    data class Context(
        val hour: Int = 11,
        val weather: String = "晴",
        val place: String = "柳溪镇",
        val relationship: String = "陌生",
        /** 与玩家距离(米): 近身才打招呼, 远处自言自语想自己的事。 */
        val playerDistM: Float = 99f,
        /** 修行身份是否已被玩家确知 (战斗特征/神识探查), 默认未知:
         *  未知时气泡不谈修行/因果话题, 境界默认不可见不泄漏。 */
        val identityKnown: Boolean = false
    )

    private fun excerpt(line: String): String {
        val first = line.split('。', '！', '？', '；').firstOrNull { it.isNotBlank() } ?: line
        return first.trim()
    }

    private fun isMarketPlace(place: String): Boolean {
        // "镇外田地"含"镇"字但不是集市, 先排除野外/清修之地
        if (listOf("田地", "山林", "书斋", "古观", "溪边", "田野")
                .any { place.contains(it) }) return false
        return listOf("镇", "县", "集市", "坊市", "府", "京", "渔港", "边塞", "码头")
            .any { place.contains(it) }
    }

    private fun familiar(ctx: Context, a: Crowd.Agent? = null): Boolean =
        ctx.relationship in setOf("熟络", "亲近", "至亲至信", "相识") ||
            (a != null && a.affinity >= 25)

    // ---- 商贩: 摊型固定, 货价绑定, 时辰/天气/地点门禁 ----
    // 每条吆喝自带货名+价钱+单位, 不再与随机语料句拼接。
    private fun vendorLine(a: Crowd.Agent, bucket: Int, ctx: Context): String? {
        val hour = ((ctx.hour % 24) + 24) % 24
        // 夜里不卖货: 20-21时收摊回家, 21-5时不出声(睡觉/歇着)
        if (hour >= 21 || hour < 5) return null
        if (hour == 20) return "收摊了，挑着担子回家去"
        if (!isMarketPlace(ctx.place)) return null // 田地/山林/书斋没有集市吆喝
        val snow = ctx.weather.contains("雪")
        val rain = ctx.weather.contains("雨")
        val fog = ctx.weather.contains("雾")
        val cold = snow || rain || fog
        val phase = when (hour) {
            in 5..9 -> 0    // 早市
            in 10..13 -> 1  // 午市
            in 14..17 -> 2  // 下午
            else -> 3       // 18-19 收摊前
        }
        // 摊型: 种子固定, 同一个商贩永远卖同一类货
        val stall = when {
            ctx.place.contains("渔港") && Math.floorMod(a.seed, 3) == 0 -> "鱼摊"
            ctx.place.contains("边塞") && Math.floorMod(a.seed, 3) == 0 -> "干粮摊"
            else -> listOf("食摊", "菜摊", "布摊", "药摊", "杂货摊")[Math.floorMod(a.seed, 5)]
        }
        val lines: List<String> = when (stall) {
            "食摊" -> when (phase) {
                0 -> listOf(
                    "刚出炉的炊饼，三文一个，热乎着呢",
                    "豆腐脑四文一碗，咸的甜的都有",
                    "油条三文一根，麻花五文一包，都是现炸的")
                1 -> listOf(
                    "馄饨八文一碗，皮薄馅大，汤里飘着葱花紫菜",
                    "热汤面十文一碗，宽汤细面浇一勺臊子",
                    if (cold) "姜汤两文一碗，喝下去身上就暖了"
                    else "炊饼三文一个，夹肉夹菜都行")
                2 -> listOf(
                    if (cold) "馄饨八文一碗，天冷吃碗热的"
                    else "凉茶两文一碗，解渴又败火",
                    if (cold) "姜汤两文一碗，驱驱寒气"
                    else "糖人儿五文一个，现捏现卖",
                    "炊饼三文一个，晌午没吃饱的来一个")
                else -> listOf(
                    "收摊了，馄饨八文一碗，卖完这锅就走",
                    "炊饼三文一个，剩下几个带回去当夜宵",
                    if (cold) "姜汤两文一碗，喝了暖和回家"
                    else "凉茶两文一碗，最后一壶了")
            }
            "菜摊" -> when (phase) {
                0 -> listOf(
                    if (snow) "白菜萝卜耐放，雪天囤着吃，白菜五文一棵"
                    else if (rain) "青菜盖着油布没淋雨，五文一把"
                    else "新摘的青菜还带着露水，五文一把",
                    "萝卜五文一堆，脆生生水灵灵",
                    "豆角六文一把，昨夜才摘的")
                1 -> listOf(
                    "青菜五文一把，晌午下锅正新鲜",
                    "茄子六文一斤，紫得发亮",
                    "冬瓜八文一个，耐放又顶饱")
                2 -> listOf(
                    "白菜五文一棵，晚上炖粉条正好",
                    "萝卜五文一堆，拎回去炖肉熬汤",
                    "豆芽四文一抓，自己发的根根白胖")
                else -> listOf(
                    "收摊了，青菜五文一把，卖完回家",
                    "白菜五文一棵，剩下的不多喽",
                    "萝卜五文一堆，带回去明天吃")
            }
            "布摊" -> listOf(
                if (cold) "厚棉布十四文一尺，天冷做夹袄正合适"
                else "粗布十二文一尺，耐洗耐穿",
                "花布十八文一尺，南边新到的花样",
                if (phase == 3) "收摊了，布头五文一包，做鞋面打补丁都行"
                else "细布十六文一尺，摸着滑手没跳纱")
            "药摊" -> listOf(
                if (cold) "驱寒的姜枣茶包十文一包，煎水喝发发汗"
                else "草药二十文一包，山里头挖的晒得干透",
                "金疮药十五文一包，磕了碰了抹上就消",
                if (phase == 3) "收摊了，凉茶包八文一包，清热败火"
                else "山楂麦芽十文一包，小儿积食煮水喝")
            "鱼摊" -> when (phase) {
                0, 1 -> listOf(
                    "刚上岸的鲜鱼，二十文一条，趁鲜下锅",
                    "河虾三十文一斤，活蹦乱跳的",
                    "咸鱼十二文一条，耐放下饭")
                else -> listOf(
                    if (phase == 3) "收摊了，鲜鱼二十文一条，卖完就走"
                    else "鲜鱼二十文一条，晚饭有着落了",
                    "咸鱼十二文一条，带回去慢慢吃",
                    "河虾三十文一斤，就剩这一筐了")
            }
            "干粮摊" -> listOf(
                "干粮饼五文一个，赶路顶饿",
                "肉干四十文一包，走远路带上不坏",
                if (phase == 3) "收摊了，干粮饼五文一个，明早赶路用得着"
                else "炒面十文一包，热水一冲就能吃")
            else -> listOf( // 杂货摊
                when {
                    rain -> "油纸伞二十五文一把，蓑衣三十文一件，天要下透了"
                    fog || phase == 3 -> "灯笼十五文一只，天黑走路照亮"
                    snow -> "棉手套十文一副，扫雪赶路不冻手"
                    else -> "针头线脑五文一包，居家过日子少不了"
                },
                "粗瓷碗三文一个，摔了打了来补上",
                if (phase == 3) "收摊了，蜡烛两文一支，夜里用得着"
                else "梳子八文一把，柏木的梳头不挂发")
        }
        var line = lines[Math.floorMod(a.seed / 5 + bucket, lines.size)]
        if (familiar(ctx, a) && phase != 3) {
            line = "老主顾，还是这个价，" + line
        }
        return line
    }

    // ---- 交谈: 话题串, 连续轮换是下文 ----
    private fun talkLine(a: Crowd.Agent, bucket: Int, ctx: Context): String {
        val hour = ((ctx.hour % 24) + 24) % 24
        val night = hour >= 20 || hour < 5
        val morning = hour in 5..9
        val snow = ctx.weather.contains("雪")
        val rain = ctx.weather.contains("雨")
        val fog = ctx.weather.contains("雾")
        val threads: List<List<String>> = when {
            snow -> listOf(listOf(
                "雪下了一夜，田埂和屋顶都白了",
                "先把渠口和路上的雪清一清",
                "路上滑，走路都当心些"))
            rain -> listOf(listOf(
                "这雨下得急，低处田里怕要积水",
                "沟渠得趁水小的时候清理",
                "等雨小些再出门不迟"))
            fog -> listOf(listOf(
                "雾这么大，十步外就看不清人了",
                "赶路的怕是要摸黑走一段",
                "等日头出来雾就散了"))
            night -> listOf(listOf(
                "天黑透了，各家都点上灯了",
                "忙了一天，早些歇着吧",
                "明日还得早起，先把门闩好"))
            morning -> listOf(listOf(
                "天刚亮，集市上已经有人挑担子了",
                "趁早把今日的活计排一排",
                "晌午之前能干完大半"))
            ctx.place.contains("田地") || ctx.place.contains("村") -> listOf(
                listOf("地里的活得看天时，急不得",
                    "水够不够、苗齐不齐都得盯着",
                    "收成好坏，秋后才见分晓"),
                listOf("家里人手紧，轻重缓急得排一排",
                    "忙完田里还得顾家",
                    "庄户人家一天总有做不完的活"))
            else -> when (a.role) {
                Crowd.Role.FARMER, Crowd.Role.WOMAN -> listOf(
                    listOf("今年地里活多，得把轻重缓急排一排",
                        "种地不能只看眼前长势，还得看后头天气",
                        "收成稳了，心里才踏实"),
                    listOf("菜园里的菜长得正好",
                        "吃不完的挑去集市换几个钱",
                        "换回盐和针线，日子就这么过"))
                Crowd.Role.SCHOLAR -> listOf(
                    listOf("读书先把字句读通，再谈章法",
                        "不必一开始就求快，根基要稳",
                        "读通了再下笔，文章才站得住"),
                    listOf("旧书要看纸墨和缺页",
                        "版本不同，内容也可能有出入",
                        "淘书得耐着性子慢慢翻"))
                Crowd.Role.CULTIVATOR -> listOf(
                    listOf("根基未稳时，先把吐纳和作息练扎实",
                        "比急着求高阶术法强",
                        "修行不只看境界，做过的事也有牵连"))
                Crowd.Role.OFFICIAL -> listOf(
                    listOf("办事先把文书备齐",
                        "缺了哪样就按告示补办",
                        "没有凭据的事不能通融，按规矩办"))
                Crowd.Role.JIANGHU -> listOf(
                    listOf("路上花费不止车马钱",
                        "脚夫、住店和损耗都得算进去",
                        "出门在外，盘缠得留个余地"),
                    listOf("天黑前得赶到下个镇子",
                        "荒郊野外的夜里可不平安",
                        "先寻个客栈落脚再说"))
                Crowd.Role.MONK -> listOf(
                    listOf("晨钟暮鼓，日子过得清净",
                        "化缘不贪多，够一日的斋饭就好",
                        "心静了，看什么都清楚"))
                Crowd.Role.CHILD -> listOf(
                    listOf("我想去河边看小鱼",
                        "娘说不能一个人去水边",
                        "等哥哥回来带我一起去"))
                Crowd.Role.ELDER -> listOf(
                    listOf("人老了，记性不如从前了",
                        "年轻时这条街比现在热闹得多",
                        "看着娃儿们长大，心里就踏实"))
                Crowd.Role.VENDOR -> listOf(
                    listOf("买货先看成色，再看斤两",
                        "光听卖家说可不成",
                        "价钱可以商量，成色不能含糊"))
            }
        }
        val thread = threads[Math.floorMod(a.seed, threads.size)]
        var line = thread[Math.floorMod(bucket, thread.size)]
        if (familiar(ctx, a) && Math.floorMod(bucket, thread.size) == 0) {
            line = "自家人不说外道话，" + line
        }
        return line
    }

    /** 吃饭气泡: 按时辰分早/午/晚, 不在饭点冒吃饭话。 */
    private fun mealLine(a: Crowd.Agent, bucket: Int, hour: Int): String {
        val lines = when (hour) {
            in 6..8 -> listOf("趁热吃口早饭再下地", "炊饼就咸菜，简单对付一口", "吃饱了才有力气干活")
            12 -> listOf("晌午了，先吃饭歇口气", "饭菜端上桌，趁热吃", "吃完午饭再接着干")
            in 18..19 -> listOf("天快黑了，回家吃晚饭", "晚饭有着落，心里就踏实", "忙了一天，吃口热乎的")
            else -> listOf("先吃口饭再说")
        }
        return lines[Math.floorMod(a.seed + bucket, lines.size)]
    }

    // 冷却: 同 seed 近 COOLDOWN_BUCKETS 个 bucket (每 bucket 6 秒) 说过的
    // 句 id 不复现: 15 bucket = 90 秒 (旧 3 bucket/18 秒, 3 句池
    // 18 秒一循环复读)。同话题冷却 6 bucket = 36 秒 (权重惩罚)。
    // 内存上界 MAX_COOLDOWN_SEEDS x 15 条, 满表先清过期, 仍满整表清空。
    private const val COOLDOWN_BUCKETS = 15
    private const val TOPIC_COOLDOWN_BUCKETS = 6
    private const val MAX_COOLDOWN_SEEDS = 256
    private val recentBySeed =
        java.util.concurrent.ConcurrentHashMap<Int, ArrayDeque<Pair<String, Int>>>()

    private fun recentOf(seed: Int, bucket: Int): List<String> {
        val q = recentBySeed[seed] ?: return emptyList()
        synchronized(q) {
            while (q.isNotEmpty() && bucket - q.first().second > COOLDOWN_BUCKETS) q.removeFirst()
            return q.map { it.first }
        }
    }

    private fun remember(seed: Int, bucket: Int, id: String) {
        if (recentBySeed.size >= MAX_COOLDOWN_SEEDS && !recentBySeed.containsKey(seed)) {
            recentBySeed.entries.removeIf { (_, q) ->
                synchronized(q) { q.isEmpty() || bucket - q.last().second > COOLDOWN_BUCKETS }
            }
            if (recentBySeed.size >= MAX_COOLDOWN_SEEDS) recentBySeed.clear()
        }
        val q = recentBySeed.getOrPut(seed) { ArrayDeque() }
        synchronized(q) {
            if (q.lastOrNull()?.first == id && q.last().second == bucket) return
            q.addLast(id to bucket)
            while (q.size > COOLDOWN_BUCKETS) q.removeFirst()
        }
    }

    private val recentTopicBySeed =
        java.util.concurrent.ConcurrentHashMap<Int, ArrayDeque<Pair<String, Int>>>()

    private fun recentTopicsOf(seed: Int, bucket: Int): Set<String> {
        val q = recentTopicBySeed[seed] ?: return emptySet()
        synchronized(q) {
            while (q.isNotEmpty() &&
                bucket - q.first().second > TOPIC_COOLDOWN_BUCKETS) q.removeFirst()
            return q.map { it.first }.toSet()
        }
    }

    private fun rememberTopic(seed: Int, bucket: Int, topic: String) {
        if (recentTopicBySeed.size >= MAX_COOLDOWN_SEEDS &&
            !recentTopicBySeed.containsKey(seed)) recentTopicBySeed.clear()
        val q = recentTopicBySeed.getOrPut(seed) { ArrayDeque() }
        synchronized(q) {
            if (q.lastOrNull()?.first == topic && q.last().second == bucket) return
            q.addLast(topic to bucket)
            while (q.size > TOPIC_COOLDOWN_BUCKETS) q.removeFirst()
        }
    }

    // 幂等缓存: label 在 Canvas 逐帧调用, 旧版 corpusLine 每帧
    // remember 写冷却, 下一帧把刚说 id 排除重抽 -> 同 bucket 逐帧
    // 换句闪烁。缓存键 (seed,bucket,ctxKey): 命中直接返回 (含
    // null 沉默), 不重抽不写冷却; 仅首次计算写一次冷却。ctxKey
    // 距离只取 <=4m 布尔, 不取连续值免每帧失效。上界 512 条
    // (256 seed x 当前/上一 bucket), 过期整表淘汰。
    private data class CachedLabel(
        val bucket: Int, val label: String?, val corpusId: String?)
    private val labelCache =
        java.util.concurrent.ConcurrentHashMap<String, CachedLabel>()

    private fun situationOf(hour: Int): String = when (hour) {
        in 5..7 -> "清晨"; in 17..19 -> "傍晚"; in 20..23, in 0..4 -> "夜里"; else -> "白日"
    }

    /** 情境标签集: 时辰 + 作息 + 天气, 对齐语料 situationTags
     *  (旧版只产时辰, 市集245/作坊187/雨后等标签永不命中)。 */
    private fun situationTagsOf(
        a: Crowd.Agent, hour: Int, weather: String
    ): Set<String> {
        val tags = mutableSetOf(situationOf(hour))
        when (a.routine) {
            "摆摊" -> tags += "市集"
            "读书" -> tags += "学塾"
            "打坐" -> tags += "静修"
            "巡街" -> tags += "衙门"
            "劳作" -> tags += if (a.role == Crowd.Role.FARMER) "农忙" else "作坊"
        }
        when {
            weather.contains("雨") -> tags += "雨后"
            weather.contains("雪") || weather.contains("雾") -> tags += "寒天"
        }
        return tags
    }

    private fun occupationOf(a: Crowd.Agent): String =
        a.occupation.ifBlank {
            when (a.role) {
                Crowd.Role.FARMER -> "农户"; Crowd.Role.VENDOR -> "商贩"
                Crowd.Role.SCHOLAR -> "读书人"; Crowd.Role.CULTIVATOR -> "修士"
                Crowd.Role.OFFICIAL -> "差役"; Crowd.Role.ELDER -> "老者"
                Crowd.Role.JIANGHU -> "旅人"; Crowd.Role.MONK -> "僧人"
                Crowd.Role.WOMAN -> "农户"; Crowd.Role.CHILD -> "农户"
            }
        }

    /** 话题由作息/角色/天气真值决定, 不再空串全池乱抽。 */
    private fun topicOf(a: Crowd.Agent, ctx: Context): String = when {
        a.routine == "摆摊" || a.role == Crowd.Role.VENDOR -> "买卖"
        a.routine == "巡街" || a.role == Crowd.Role.OFFICIAL -> "官府"
        a.routine == "打坐" || a.role == Crowd.Role.MONK -> "祈愿"
        a.role == Crowd.Role.JIANGHU -> "江湖"
        a.role == Crowd.Role.SCHOLAR -> "手艺"
        familiar(ctx, a) -> "邻里"
        else -> "问候"
    }

    private fun pick(a: Crowd.Agent, bucket: Int, lines: List<String>): String =
        lines[Math.floorMod(a.seed + bucket, lines.size)]

    /**
     * 内心话气泡: 状态词(劳作中/巡街中/歇息)是系统标签不是人话,
     * 玩家一眼假。改第一人称想自己的事: 手上活计/身体感受/家里
     * 惦记/下一步打算, 按作息×角色×天气×时辰选, seed+bucket 轮换
     * 不复读同一句。睡觉/午歇仍由 label 门禁不出声。
     */
    private fun thoughtLine(a: Crowd.Agent, bucket: Int, ctx: Context): String {
        val hour = ((ctx.hour % 24) + 24) % 24
        val rain = ctx.weather.contains("雨"); val snow = ctx.weather.contains("雪")
        return when (a.routine) {
            "打坐" -> pick(a, bucket, listOf(
                "气沉丹田，心先静下来", "这一周天走完再起身", "杂念太多，慢慢收"))
            "巡街" -> pick(a, bucket, if (hour >= 20 || hour < 5) listOf(
                "夜里更得睁大眼，别出岔子", "这条街巡完就换班", "谁家灯还亮着，过去瞧瞧")
                else listOf("街面太平最好，省得生事", "摊子别占道，待会儿再提醒", "巡完这圈去衙门交差"))
            "玩耍" -> pick(a, bucket, listOf(
                "再玩一会儿就回家", "看谁跑得快", "娘喊我之前多玩一会儿"))
            "回家" -> pick(a, bucket, listOf(
                "回家先把鞋上的泥刮了", "家里人该等急了", "顺路带把葱回去"))
            "晨起" -> pick(a, bucket, listOf(
                "刚起身，脑子还迷糊", "先洗把脸再干活", "今日的活计得排一排"))
            "摆摊" -> pick(a, bucket, listOf(
                "今日开张还没几单", "货摆齐整些才有人看", "收摊前能卖完就好了"))
            "读书" -> pick(a, bucket, listOf(
                "这段再读一遍就通了", "字句得嚼透，急不得", "读完这一页歇歇眼"))
            "赶路" -> pick(a, bucket, listOf(
                "天黑前得赶到下个村子", "脚程再快些", "包袱里的干粮够撑到镇上"))
            "歇息" -> pick(a, bucket, listOf(
                "歇口气，腰都酸了", "坐一会儿再接着干", "这风吹着舒坦"))
            else -> when (a.action) {
                Crowd.CrowdAction.LABOR -> pick(a, bucket, when {
                    snow -> listOf("雪地里干活，手都冻僵了", "先把雪清了再说", "干完这阵回去烤火")
                    rain -> listOf("雨里干活，衣裳都湿透了", "冒雨也得把活赶完", "等雨小些再接着干")
                    a.role == Crowd.Role.FARMER || a.role == Crowd.Role.WOMAN -> listOf(
                        "这块地锄完就歇晌", "苗长得不错，心里踏实", "汗出透了，喝口水再干", "家里还等着我带菜回去")
                    a.role == Crowd.Role.SCHOLAR -> listOf("案头活计堆着，先理一理", "写完这一篇再歇")
                    else -> listOf("手上这活得赶在天黑前", "干完这一阵歇口气", "腰酸背痛，撑着干完")
                })
                Crowd.CrowdAction.REST -> pick(a, bucket, listOf(
                    "歇一会儿，腿都站麻了", "想想家里还有什么事没办", "这会儿清净，眯一会儿"))
                Crowd.CrowdAction.LIE -> pick(a, bucket, listOf(
                    "身上没劲，躺着养养", "药喝了，盼着早点好", "连累家里人照顾我"))
                Crowd.CrowdAction.HELD -> pick(a, bucket, listOf(
                    "娘抱着最安心", "外头真热闹", "困了，想睡一会儿"))
                else -> pick(a, bucket, listOf("心里惦记着家里的事", "今日总算没白忙"))
            }
        }
    }

    /**
     * 近身招呼: 玩家走到跟前(4米内)才对玩家说话, 称呼随亲密度;
     * 每 4 个 bucket(24秒)至多一次, 其余时间想自己的事, 不刷屏
     * 不隔空喊话。商贩吆喝/预置台词优先, 不走这里。
     */
    private fun greetLine(a: Crowd.Agent, bucket: Int, ctx: Context): String? {
        if (ctx.playerDistM > 4f) return null
        if (Math.floorMod(bucket + a.seed, 4) != 0) return null
        val hour = ((ctx.hour % 24) + 24) % 24
        if (hour >= 21 || hour < 5) return null
        return when {
            a.affinity >= 60 -> pick(a, bucket, listOf(
                "你来了，正念叨你呢", "来得正好，坐下说说话", "家里都好吧"))
            a.affinity >= 25 -> pick(a, bucket, listOf(
                "又见面了，近来可好", "忙你的，不用管我", "有空来家里坐坐"))
            a.affinity > 0 -> pick(a, bucket, listOf(
                "客官面熟，来过吧", "这位看着眼熟", "路过歇歇脚吧"))
            else -> pick(a, bucket, listOf(
                "这位客官，头回见", "借过借过", "面生得很，是外乡来的吧"))
        }
    }

    /** 交谈气泡语料接线: 分级扩池+加权抽样+硬门禁+冷却; 空回落硬编码。
     *  返回 (语料 id, 句子), id 供同屏去重排除。仅缓存未命中时调用。 */
    private fun corpusLine(
        a: Crowd.Agent, bucket: Int, ctx: Context,
        excludeIds: Set<String>
    ): Pair<String, String>? {
        val hour = ((ctx.hour % 24) + 24) % 24
        val topic = DialogueCorpusPack.normalizeTopic(topicOf(a, ctx))
        val hit = DialogueCorpusPack.bubbleSelect(
            occupationOf(a), ctx.relationship, situationOf(hour), topic,
            a.personality, a.wealthTier, a.seed, bucket,
            recentOf(a.seed, bucket),
            goods = "", price = "", place = ctx.place,
            excludeIds = excludeIds,
            situations = situationTagsOf(a, hour, ctx.weather),
            identityKnown = ctx.identityKnown,
            recentTopics = recentTopicsOf(a.seed, bucket)) ?: return null
        remember(a.seed, bucket, hit.first)
        rememberTopic(a.seed, bucket, topic)
        return hit
    }

    /**
     * 气泡入口 (幂等): 同 (seed,bucket,ctx) 连调恒同句, 渲染零副作用。
     * excludeLabels 为同屏已用句: 撞句时以语料 id 排除在本 bucket
     * 内重选一次, 硬编码句撞句则本 bucket 沉默, 不借未来 bucket。
     */
    fun label(
        a: Crowd.Agent, tSec: Float = 0f, ctx: Context = Context(),
        excludeLabels: Set<String> = emptySet()
    ): String? {
        val bucket = (tSec / 6f).toInt()
        val ctxKey = listOf(
            a.routine, a.action.name, ctx.hour, ctx.weather, ctx.place,
            ctx.relationship, ctx.playerDistM <= 4f, a.dialogue, a.eventTag,
            ctx.identityKnown, a.occupation, a.personality, a.wealthTier,
            a.affinity).joinToString("|")
        val key = "${a.seed}|$bucket|$ctxKey"
        fun cached(k: String, excludeIds: Set<String>): CachedLabel {
            labelCache[k]?.let { return it }
            val (text, id) = computeLabel(a, bucket, ctx, excludeIds)
            val entry = CachedLabel(bucket, text, id)
            if (labelCache.size >= 512) {
                labelCache.entries.removeIf { it.value.bucket < bucket - 1 }
                if (labelCache.size >= 512) labelCache.clear()
            }
            return labelCache.putIfAbsent(k, entry) ?: entry
        }
        val first = cached(key, emptySet())
        if (first.label == null || first.label !in excludeLabels) {
            return first.label
        }
        val id = first.corpusId ?: return null
        return cached("$key|ex:$id", setOf(id)).label
            ?.takeIf { it !in excludeLabels }
    }

    /** 实际选句 (仅缓存未命中时跑): 返回 (句子, 语料 id?)。 */
    private fun computeLabel(
        a: Crowd.Agent, bucket: Int, ctx: Context,
        excludeIds: Set<String>
    ): Pair<String?, String?> {
        val hour = ((ctx.hour % 24) + 24) % 24
        val night = hour >= 21 || hour < 5
        val deepNight = hour >= 23 || hour < 4
        // 作息门禁: 睡着的人不出气泡, 预置台词也一样(旧版 dialogue
        // 无条件优先, 半夜照样冒白天台词)。夜巡/打坐是醒着的例外。
        if (a.routine == "睡觉" || a.routine == "午歇") return null to null
        if (deepNight && a.routine !in setOf("巡街", "打坐", "赶路")) {
            return null to null
        }
        return when {
            // 预置台词同过境界泄漏门禁, 不许绕过 (命中降级内心话)
            a.dialogue.isNotBlank() ->
                if (DialogueCorpusPack.realmLeak(a.dialogue)) {
                    thoughtLine(a, bucket, ctx) to null
                } else excerpt(a.dialogue) to null
            a.routine == "吃饭" -> mealLine(a, bucket, hour) to null
            a.routine in setOf("打坐", "巡街", "玩耍", "回家", "晨起", "读书") ->
                (greetLine(a, bucket, ctx) ?: thoughtLine(a, bucket, ctx)) to null
            a.role == Crowd.Role.VENDOR &&
                (a.action == Crowd.CrowdAction.WALK || a.action == Crowd.CrowdAction.LABOR) ->
                vendorLine(a, bucket, ctx) to null
            a.action == Crowd.CrowdAction.TALK -> when {
                deepNight -> null to null
                // 夜里话题串是时辰真值; 雨雪雾改走语料 (情境标签
                // 雨后/寒天权重命中), 空才回落硬编码话题串。
                hour >= 20 || hour < 5 -> talkLine(a, bucket, ctx) to null
                else -> corpusLine(a, bucket, ctx, excludeIds)
                    ?.let { it.second to it.first }
                    ?: (talkLine(a, bucket, ctx) to null)
            }
            a.eventTag.isNotBlank() && a.eventTag != "命名" &&
                !a.eventTag.startsWith("修士可见") -> when {
                night && a.eventTag in setOf("赶集", "婚嫁", "送葬") -> null to null
                a.eventTag == "赶集" && !isMarketPlace(ctx.place) -> null to null
                else -> a.eventTag to null
            }
            a.action == Crowd.CrowdAction.LABOR ->
                (greetLine(a, bucket, ctx) ?: thoughtLine(a, bucket, ctx)) to null
            a.action == Crowd.CrowdAction.REST ->
                (greetLine(a, bucket, ctx) ?: thoughtLine(a, bucket, ctx)) to null
            a.action == Crowd.CrowdAction.LIE -> thoughtLine(a, bucket, ctx) to null
            a.action == Crowd.CrowdAction.HELD -> thoughtLine(a, bucket, ctx) to null
            else -> null to null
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
