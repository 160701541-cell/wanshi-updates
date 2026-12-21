package com.wanshi.game.render3d

import android.content.Context
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceView
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Utils
import com.wanshi.game.BugReport
import com.wanshi.game.StudySet
import com.wanshi.game.VillageWalk
import com.wanshi.game.blackboard.BlackboardWiring
import com.wanshi.game.ui.CameraSmoothing
import com.wanshi.game.ui.Occlusion
import com.wanshi.game.ui.ThirdPersonCamera
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * P0 真3D主画面控制器: Filament GPU 渲染程序化村落 (基础层+逐栋建筑) + 玩家/NPC 部件。
 * draw 资产数按 RenderDrawStats 发布给 HUD, 预算随画质档位 (50/80/110/160)。
 * 只读渲染, 不改游戏权威状态;
 * 位置/镜头/时辰由 Compose 层每帧喂入 [frame] 快照。
 */
class VillageFilamentController(private val context: Context, private val surfaceView: SurfaceView,
                               val profile: QualityProfile = QualityProfile.HIGH,
                               // code66 重试阶梯: retry1 强制 OpenGL, retry2 OpenGL+安全模式。
                               // 真机实证 Vulkan Engine.create 成功却死在 rendererView,
                               // 旧回退只包 Engine.create, 渲染器建不起时无路可退。
                               private val backendOverride: Engine.Backend? = null,
                               private val safeMode: Boolean = false) {
    /** 实际生效的图形后端名（Vulkan 失败回退时如实记录，供 HUD/反馈核验）。 */
    @Volatile var backendName: String = "?"

    data class Actor(val id: Int, val x: Float, val z: Float, val altM: Float,
                     val headingRad: Float, val speedMs: Float, val seed: Int, val action: Int = 0,
                     /** 灵根属性 (Cultivation.ROOT_ELEMENTS 之一); 空=无灵根粒子。 */
                     val element: String = "",
                     /** 真受伤标记 (血液粒子): 与 ACTION_HURT 分开, 病卧不喷血。 */
                     val hurt: Boolean = false)
    /** 显式序列帧触发 (雷法劈落等技能系统喂入): 世界米制坐标 + 起始场景时钟.
     *  阵法禁止走序列帧 (只留粒子 FORMATION), syncVfx 内硬过滤。 */
    data class VfxCue(val kind: VfxSequence.Kind, val x: Float, val z: Float,
                      val altM: Float, val startT: Float)
    /** 显式粒子触发 (妖兽化/法则禁术/阵法/血液): 战斗/突破系统喂入,
     *  startT 为场景时钟秒, 一次性套播完自动回收。命名 particleCues
     *  与序列帧线 vfxCues 区分, 两线合并时不撞名。 */
    data class ParticleCue(val kind: VfxParticles.Kind, val element: String = "",
                           val x: Float, val z: Float, val altM: Float = 0f,
                           val startT: Float, val seed: Int = 0)
    /**
     * 妖兽真3D演员 (fix-1404/L27): 与 NPC 同 Frame 同场景同光照, 网格由
     * VillageMesh.buildBeastParts 分部件生成。behavior: 0常态 1威慑
     * 2蛰伏 (调用方由 BeastEcology.Behavior 映射, 控制器不依赖生态层)。
     * id 须与 NPC seed 空间隔离 (调用方用负数段), 防 actorAssets 串台。
     * 与 L25 vfx 邻接: BeastActor 紧随 ParticleCue, Frame.beasts 紧随
     * particleCues, 两线字段不撞名不互删。
     */
    data class BeastActor(val id: Int, val x: Float, val z: Float, val altM: Float,
                          val headingRad: Float, val speedMult: Float, val seed: Int,
                          val herdId: String, val form: String, val scale: Float,
                          val auraArgb: Long, val auraIntensity: Float,
                          val behavior: Int = 0, val headDip: Float = 0f,
                          val withJuvenile: Boolean = false)
    data class Frame(
        val player: Actor, val npcs: List<Actor>,
        val azimuthDeg: Float, val pitch: Float, val zoom: Float,
        val hour: Int, val tSec: Float, val weather: Int = 0, val hourFloat: Float = hour.toFloat(),
        // 真日期(天空线1222): 年积日1..365驱动太阳赤纬/日出方位, 绝对日驱动月相;
        // 默认冬至附近仅兼容未喂日期的旧调用方, 主画面必须喂存档真日期。
        val dayOfYear: Int = 352, val absoluteDay: Long = 0L,
        val vfxCues: List<VfxCue> = emptyList(),
        val particleCues: List<ParticleCue> = emptyList(),
        val beasts: List<BeastActor> = emptyList(),
        // 可交互书房快照 (StudySet): 抽屉开合/茶壶倾倒/读书/搬椅, 默认空兼容旧调用方
        val study: StudySet.Snapshot? = null,
        /** 玩家持有火把/灯笼 (物品系统接线前由场景夜间自动给, 见 Village3DScene)。 */
        val heldLight: Boolean = false
    )

    @Volatile var frame: Frame? = null
    @Volatile var failed: String? = null
    /** 非致命降级原因 (单资产失败/flush 失败): 只进诊断, 禁止触发整场景 Canvas 回退。 */
    @Volatile var lastDegrade: String = "none"
        private set
    private var frameErrorStreak = 0
    private var firstFrameError: String? = null

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var view: View? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var materialProvider: MaterialProvider? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var villageAsset: FilamentAsset? = null
    // D5 风吹植被层（草/花/芦苇 ≤4 桶），逐帧相位摆动
    private val vegetationAssets = ArrayList<FilamentAsset?>()
    // 建筑部件: id -> (不透明资产, 半透明资产, AABB, 当前是否半透明)
    private class BuildingState(val opaque: FilamentAsset?, val faded: FilamentAsset?,
                                val aabb: Occlusion.Aabb, var isFaded: Boolean = false)
    private val buildingStates = ArrayList<BuildingState>()
    /** 民居垂直切片资产加载状态 (诊断/HUD 可读): none/loaded entities=N/failed:... */
    @Volatile var houseLoadState: String = "none"
        private set
    /** 可交互书房资产加载状态 (诊断/HUD 可读): none/loaded parts=N/failed:... */
    @Volatile var studyLoadState: String = "none"
        private set
    // 书房部件: 静态件按名存, 抽屉 4 个独立实体逐帧平移
    private val studyAssets = HashMap<String, FilamentAsset>()
    private val studyDrawers = ArrayList<FilamentAsset?>()
    private var studyAnchorX = 0f
    private var studyAnchorZ = 0f
    private var studyLoaded = false
    // WS-CRASH-556DF431: 书房分帧队列 + 基础层重试 + 加载阶段熔断
    private val studyQueue = ArrayDeque<Pair<String, Int>>() // name to drawerIdx(-1=静态件)
    private var studyAnchorPending = false
    private var baseRetryAttempt = 0
    private var baseRetryCountdown = 0
    private var skipStudyOnce = false
    // WS-CRASH-6E0B0D3B: 村落分帧加载队列。v0.4.37 真机 study=none/
    // studyQueue=0 即崩, 书房嫌疑排除; 崩在 pendingVillage 同帧同步
    // 基础层+植被层+全部建筑(每栋 opaque+faded 两件) createAsset/
    // loadResources, Vulkan queued-work-loop native abort。整类收口:
    // 村落所有 native 资产加载一律入队分帧, 每帧至多 2 步(建筑步=
    // 一栋两件), 基础层独占一帧, 不再同帧灌爆驱动提交队列。
    private val villageQueue = ArrayDeque<Pair<Boolean, () -> Unit>>()
    private var villageQueueKey: String? = null
    @Volatile var loadPhaseName: String = "IDLE"
        private set
    private fun persistPhase(p: SceneLoadGuard.Phase) {
        loadPhaseName = p.name
        runCatching {
            context.getSharedPreferences("render_guard", Context.MODE_PRIVATE)
                .edit().putString("load_phase", p.name)
                .putLong("load_phase_ms", System.currentTimeMillis()).commit()
        }
    }
    private var smoothCam: DoubleArray? = null
    // 线27: 平滑的是相机相对注视点的偏移(非绝对机位), 跑动平移不吃距离
    private var smoothOffset: CameraSmoothing.State? = null
    private var lastCamT = -1f
    private val actorAssets = HashMap<Int, List<FilamentAsset>>()
    // code63 蒙皮人物 (gltfio Animator): 独立表, 禁塞 actorAssets (size<5 守卫会静默吞单资产)。
    // 模型键只按性别 core7, 禁 appearanceKey 触发重载; 加载失败登记本会话不重试, 回退旧部件人。
    private val skinnedActors = HashMap<Int, SkinnedActor>()
    private val skinnedKeys = HashMap<Int, String>()
    private val skinnedFailed = HashSet<Int>()
    // fix-0827: 失败不永久封死, 记帧号+原因, 600帧后重试自愈。
    private val skinnedFailFrame = HashMap<Int, Long>()
    private var skinnedFrameNo = 0L
    @Volatile var skinnedFailReason: String = ""
        private set
    private var personMaleBytes: ByteArray? = null
    private var personFemaleBytes: ByteArray? = null
    private var skinnedNewThisFrame = 0
    /** 蒙皮人物加载状态 (诊断/HUD 可读): none/disabled/loaded N failed M */
    @Volatile var skinnedLoadState: String = "none"
        private set
    private val actorHeading = HashMap<Int, Float>()
    // NPC 动作过渡: 每人记上帧姿态与当前动作, 动作切换时 0.38s 混合不瞬跳
    private class PoseBlend(var action: Int, var from: GaitPose.ActionPose,
                            var startT: Float, var last: GaitPose.ActionPose)
    private val actorPose = HashMap<Int, PoseBlend>()
    // 距离积分步态相位: 每 Actor 一份 (键=id, seed 只做错相/个体档案,
    // 同 seed 两人共用相位会齐步僵尸); 离场随 actorPose 一并回收。
    private val actorGait = HashMap<Int, VillageWalk.GaitPhase>()
    private var lastFrameT = -1f
    private val actorKeys = HashMap<Int, String>()
    // 序列帧特效槽 (2026-12-18 进游戏): key -> 槽, 每槽一资产 16 帧节点,
    // 逐帧只切帧可见层+根变换, 不逐帧 create/destroy native 资产.
    private class VfxSlot(val kind: VfxSequence.Kind, val startT: Float,
                          val phaseSec: Float) {
        var asset: FilamentAsset? = null
        var frameEntities: IntArray = IntArray(0)
        var shownFrame: Int = -1
    }
    private val vfxSlots = HashMap<String, VfxSlot>()
    // 真3D粒子槽 (line-vfx): key -> 槽; 每槽 1 资产 12 相位节点,
    // 任一时刻 1 相位可见 = 1 draw, 与序列帧合并限额 profile.vfxCap。
    private class ParticleSlot(val kind: VfxParticles.Kind, val startT: Float) {
        var asset: FilamentAsset? = null
        var phaseEntities: IntArray = IntArray(0)
        var shownPhase: Int = -1
    }
    private val particleSlots = HashMap<String, ParticleSlot>()
    // fix-1404 妖兽部件资产 (与 actorAssets 分表, id 负数段隔离)
    private val beastAssets = HashMap<Int, List<FilamentAsset>>()
    private val beastKeys = HashMap<Int, String>()
    private val beastPivots = HashMap<Int, List<FloatArray>>()
    private val beastHeading = HashMap<Int, Float>()
    private var beastLastT = -1f
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var sunEntity = 0
    private var ambientEntity = 0
    private var moonEntity = 0
    private val lanternEntities = ArrayList<Int>()
    // 光照线: IBL 环境光句柄 + 连续光照节流状态 (重建时 destroy 旧的)
    private var indirectLight: IndirectLight? = null
    // 技术补齐第二刀: IBL specular 环境反射 (IblReflections), destroy 时释放
    private var iblReflections: IblReflections? = null
    // 技术补齐: 色彩分级句柄 (RenderPostFx), destroy 时释放
    private var colorGrading: ColorGrading? = null
    private var lastLightHour = -1f
    private var lastLightWeather = -1
    private var lastIblSkyColor = floatArrayOf(-1f, -1f, -1f)
    private var lastIblIntensity = -1f
    private var running = false
    private val frameGuard = FramePairGuard()
    private var villageKey: String? = null
    private var lastHour = -1
    private var lastWeather = -1
    private var skyAsset: FilamentAsset? = null
    private var haloAsset: FilamentAsset? = null
    private var cloudAsset: FilamentAsset? = null
    private var precipAsset: FilamentAsset? = null
    private var skyKey: String? = null
    private var cloudsKey: String? = null
    private var precipKey: String? = null
    // 三键分键验收计数: 晴天推进时 cloud/precip 应纹丝不动 (见 README 验收)
    private var skyRebuilds = 0
    private var cloudRebuilds = 0
    private var precipRebuilds = 0
    // 黑板接线: 夜光池(登记场景灯源,预算按档) + 天气1.5s渐变 + 批0告警
    private var nightLightPool: NightLightPool? = null
    // line-light: NightGlow 接线 (旧版落仓零调用, 夜里民居黑剪影/灯罩不发光)
    private var glowSources: List<NightGlow.GlowSource> = emptyList()
    private var glowAsset: FilamentAsset? = null
    private var glowBucket: String? = null
    // 体积光近似 (LightShafts 光柱面片): Filament 无真体积散射,
    // 窗光/檐口光束 + 已接线指数雾/bloom 配合, 低太阳时辰联动
    private var shaftAsset: FilamentAsset? = null
    private var shaftKey: String? = null
    private var prevGlowIds: Set<Int> = emptySet()
    private var sunShadowOn = true
    private var moonShadowOn = false
    private var weatherBlend: BlackboardWiring.WeatherBlend? = null
    private var batchZeroAlarmed = false
    // 闪退/场景消失定位 (2026-12-18 F6/F7): Skybox 句柄必须持有并销毁旧的,
    // 旧版每换时辰新建 Skybox 不销毁, native 资源只涨不落; 渲染心跳节流落盘,
    // 闪退后 BugReport 带出后端/时辰/批数/村落是否加载, 不再靠猜白紫黑。
    private var skyBox: Skybox? = null
    private var surfaceW = 0
    private var surfaceH = 0
    private var lastBatches = 0
    // diag 重建追踪: 控制器新建初值 controllerRecreate, 与 key 变化重建可区分。
    private var prevVillageKey: String? = null
    private var rebuildSeq = 0
    private var rebuildReasonStr = "controllerRecreate"
    private var villageSourceStr = "none"
    private var lastDiagPersistMs = 0L
    @Volatile var lastPresentedMs: Long = 0L
    // 开场门禁(白屏花屏整类): SwapChain 每重建一代, 首帧真呈现前
    // presentedGeneration 落后一代, UI 开场层盖住未呈现 Surface;
    // 冷启动/切后台/横竖屏/热更新首启同口径, 不逐个堵漏。
    @Volatile var swapGeneration: Int = 0
        private set
    @Volatile var presentedGeneration: Int = -1
        private set
    val engineReady: Boolean get() = engine != null
    val surfaceReady: Boolean get() = swapChain != null
    val villageLoaded: Boolean get() = villageAsset != null
    val presentedCurrentSurface: Boolean
        get() = swapChain != null && presentedGeneration == swapGeneration

    private fun diagString(): String {
        val f = frame
        return "backend=$backendName villageLoaded=${villageAsset != null} " +
            "villageKey=${villageKey ?: "none"} buildings=${buildingStates.size} " +
            "actors=${actorAssets.size + skinnedActors.size} skinned=$skinnedLoadState beasts=${beastAssets.size} vfx=${vfxSlots.size} vfxP=${particleSlots.size} skyKey=${skyKey ?: "none"} " +
            "skyRb=$skyRebuilds cloudRb=$cloudRebuilds precipRb=$precipRebuilds " +
            "hour=${f?.hour ?: -1} weather=${f?.weather ?: -1} " +
            "batches=$lastBatches budget=${profile.batchBudget} " +
            "swapChain=${swapChain != null} swapDetach=${SwapChainGuard.processWide.totalDetaches} " +
            "surface=${surfaceW}x$surfaceH " +
            "batchZeroAlarm=$batchZeroAlarmed study=$studyLoadState " +
            "studyQueue=${studyQueue.size} baseRetry=$baseRetryAttempt " +
            "phase=$loadPhaseName villageQueue=${villageQueue.size} " +
            "failed=${failed ?: "none"} renderReason=${FrameDiag.renderReason} " +
            "lastDegrade=$lastDegrade frameErrStreak=$frameErrorStreak"
    }

    private fun persistDiag(commit: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!commit && now - lastDiagPersistMs < 5_000L) return
        lastDiagPersistMs = now
        runCatching { BugReport.saveRenderDiag(context, diagString(), commit) }
    }

    /**
     * WS-CRASH-61040E66: 销毁交换链前必须等驱动线程排空。
     * Filament 1.65 destroySwapChain 不等 pending commands(上游 v1.81
     * 才改等待), 裸销毁时上一帧 Vulkan 提交还在队列里, ColorOS 回收
     * Surface 即 native SIGABRT(oplus.view.bg)。先摘引用让帧回调看到
     * null, 再 flushAndWait, 最后销毁。flush 失败不吞: 落诊断续销毁,
     * 泄漏比崩溃可接受, 但 failed 字段如实记录。
     */
    private fun destroySwapChainSafely() {
        val sc = swapChain ?: return
        swapChain = null
        val e = engine ?: return
        runCatching { e.flushAndWait() }.onFailure {
            // 非致命: 泄漏比崩溃可接受, 只记降级诊断; 旧版置 failed 会让
            // 一次 detach flush 异常把整场景永久打回 Canvas (fix-0827)。
            lastDegrade = "flushAndWait: ${it.javaClass.simpleName}:${it.message ?: ""}"
            persistDiag(commit = true)
        }
        e.destroySwapChain(sc)
    }

    /** 由 Compose 层在地点/季节变化时调用, 重建静态村落。 */
    @Volatile var pendingVillage: Pair<String, VillageMesh.VillageParts>? = null
    /** NPC 外观表: id -> (robe, trim, hat, heightScale, isPlayer), 变化时重建该实体。 */
    @Volatile var appearances: Map<Int, Appearance> = emptyMap()
    data class Appearance(val robe: Long, val trim: Long, val hat: String,
                          val heightScale: Float, val isPlayer: Boolean,
                          val highlighted: Boolean = false,
                          val bodyWidth: Float = 1f, val stoop: Float = 0f,
                          val hairArgb: Long = 0xFF1E1E24, val female: Boolean = false,
                          val variantSeed: Int = 0, val weapon: Boolean = false,
                          // char-genes 接线: robePattern 只透传, 图集消费前不入缓存键
                          val skinArgb: Long = 0xFFE8C39A, val faceWidth: Float = 1f,
                          val eyeSpacing: Float = 1f, val noseSize: Float = 1f,
                          val hairStyle: Int = 0, val robeShade: Float = 1f,
                          val robePattern: Int = 0, val beard: Boolean = false)

    companion object {
        /** code63 情形A: 亵衣版 core7 男女同开 (v3 外袍未过门禁); 出问题翻 false 一推回退 PersonMeshV2 全员。 */
        const val SKINNED_PEOPLE_ENABLED = true
        /** 每帧至多新建蒙皮演员数 (WS-CRASH-6E0B0D3B 同类: 禁全村同帧 createAsset)。 */
        const val SKINNED_NEW_PER_FRAME = 2
        const val SKINNED_GROUND_LIFT_M = 0.02f
        const val SKINNED_RETRY_FRAMES = 600L
        /** 资产缓存键: 含 variantSeed 与已消费 genes 字段 (量化 0.01 防浮点抖动),
         *  同职业同段不再共网格吞差异; robePattern 未消费故意不入键。 */
        internal fun appearanceKey(app: Appearance): String {
            fun q(f: Float) = (f * 100).toInt()
            return listOf(app.robe, app.trim, app.hat, q(app.heightScale), app.isPlayer,
                app.highlighted, q(app.bodyWidth), q(app.stoop), app.hairArgb, app.female,
                app.weapon, app.variantSeed, app.skinArgb, q(app.faceWidth),
                q(app.eyeSpacing), q(app.noseSize), app.hairStyle, q(app.robeShade),
                app.beard).joinToString("/")
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            Choreographer.getInstance().postFrameCallback(this)
            val e = engine ?: return
            val r = renderer ?: return
            val sc = swapChain
            if (sc == null) {
                // diag 零批帧也发 (场景消失帧正是诊断最需要的帧); 分项全 0 与 batches=0 对账。
                if (FrameDiag.enabled) FrameDiag.publish(
                    "renderPath=Filament renderReason=${FrameDiag.renderReason} " +
                    "batches=0 budget=${profile.batchBudget} base=0 veg=0 buildings=0 " +
                    "buildingsTotal=${buildingStates.size} actorsParts=0 " +
                    "actorsPeople=${actorAssets.size + skinnedActors.size} vfx=0 sky=0 " +
                    "villageKey=${villageKey ?: "none"} prevVillageKey=${prevVillageKey ?: "none"} " +
                    "villageSource=$villageSourceStr rebuildSeq=$rebuildSeq " +
                    "rebuildReason=$rebuildReasonStr")
                // Surface 已 detach/未就绪: 如实发布 0 批 + 本档预算并落诊断,
                // 旧版静默 return, HUD 读到过期数据显 0/50, 白/紫/黑无从定位。
                lastBatches = 0
                RenderDrawStats.publish(0, profile.batchBudget, System.currentTimeMillis())
                persistDiag()
                return
            }
            val v = view ?: return
            try {
                if (baseRetryCountdown > 0) baseRetryCountdown--
                pendingVillage?.let { (key, parts) ->
                    if (key != villageKey && key != villageQueueKey) {
                        persistPhase(SceneLoadGuard.Phase.VILLAGE)
                        persistDiag(commit = true)
                        rebuildReasonStr = FrameDiag.rebuildReason(villageKey, key)
                        prevVillageKey = villageKey
                        rebuildSeq++
                        villageSourceStr = key.substringBefore('/')
                        villageQueue.clear()
                        villageQueueKey = key
                        villageAsset?.let { old ->
                            scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
                        }
                        villageAsset = null
                        for (old in vegetationAssets) old?.let {
                            scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it)
                        }
                        vegetationAssets.clear()
                        for (bs in buildingStates) {
                            bs.opaque?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
                            bs.faded?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
                        }
                        buildingStates.clear(); smoothCam = null; smoothOffset = null; lastCamT = -1f
                        destroyStudySet()
                        glowAsset?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
                        glowAsset = null; glowBucket = null; prevGlowIds = emptySet()
                        shaftAsset?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
                        shaftAsset = null; shaftKey = null
                        // 基础层独占一帧; 失败退避后把本步塞回队首重试,
                        // 超限明确 failed 并清队列走回退, 不堆后续加载。
                        lateinit var baseStep: () -> Unit
                        baseStep = {
                            villageAsset = loadAsset(parts.base, castShadow = false)
                            if (villageAsset == null) {
                                baseRetryAttempt++
                                val delay = SceneLoadGuard.retryDelayFrames(baseRetryAttempt)
                                if (delay > 0) {
                                    baseRetryCountdown = delay
                                    villageQueue.addFirst(true to baseStep)
                                    android.util.Log.e("Wanshi3D",
                                        "village base load failed key=$key attempt=$baseRetryAttempt retryInFrames=$delay")
                                } else {
                                    // 基础层单资产失败只降级该层: 降速重试 (约10s),
                                    // 禁止整场景回退 Canvas (fix-0827); 天空/人物/建筑
                                    // 队列照常推进, 基础层回来自动补上。
                                    lastDegrade = "villageBase key=$key attempts=$baseRetryAttempt"
                                    baseRetryAttempt = 0
                                    baseRetryCountdown = 600
                                    villageQueue.addFirst(true to baseStep)
                                    android.util.Log.e("Wanshi3D",
                                        "village base load failed key=$key, slow retry, scene stays Filament")
                                }
                                persistDiag(commit = true)
                            } else baseRetryAttempt = 0
                        }
                        villageQueue.addLast(true to baseStep)
                        for (layer in parts.vegetationLayers)
                            villageQueue.addLast(false to {
                                vegetationAssets.add(loadAsset(layer, castShadow = false))
                            })
                        for ((idx, part) in parts.buildings.withIndex()) {
                            villageQueue.addLast(false to {
                                val sliceFit = part.halfW in 3.4f..4.6f &&
                                    part.halfD in 2.5f..3.6f
                                var placed = false
                                if (idx == 0 && sliceFit) {
                                    val house = loadAssetFile("models/house.glb")
                                    if (house != null) {
                                        val tm = e.transformManager
                                        val inst = tm.getInstance(house.root)
                                        if (inst != 0) tm.setTransform(inst, floatArrayOf(
                                            1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f,
                                            0f, 0f, 1f, 0f, part.cx, 0f, part.cz, 1f))
                                        houseLoadState = "loaded entities=${house.entities.size}"
                                        buildingStates.add(BuildingState(house, null,
                                            Occlusion.Aabb(part.id, part.cx, part.cz,
                                                part.halfW, part.halfD, part.heightM)))
                                        placed = true
                                    } else {
                                        houseLoadState = "failed: models/house.glb (fallback procedural)"
                                        android.util.Log.e("Wanshi3D",
                                            "house slice GLB load failed, procedural fallback building id=${part.id}")
                                    }
                                }
                                if (!placed) {
                                    val opaque = loadAsset(part.opaque)
                                    val faded = loadAsset(part.faded, addToScene = false, castShadow = false)
                                    buildingStates.add(BuildingState(opaque, faded,
                                        Occlusion.Aabb(part.id, part.cx, part.cz,
                                            part.halfW, part.halfD, part.heightM)))
                                }
                            })
                        }
                        villageQueue.addLast(false to {
                            parts.buildings.firstOrNull()?.let { loadStudySet(it.cx, it.cz) }
                            glowSources = parts.glowSources
                            villageKey = key
                            villageQueueKey = null
                            if (studyQueue.isEmpty()) persistPhase(SceneLoadGuard.Phase.DONE)
                            persistDiag(commit = true)
                        })
                    }
                    pendingVillage = null
                }
                // 村落分帧推进: 退避期暂停; 独占步(基础层)只跑一步,
                // 其余每帧至多 2 步。队列未空时场景逐栋长出来,
                // 开场层/诊断以 villageQueue 剩余步数为准不造假。
                if (baseRetryCountdown == 0 && villageQueue.isNotEmpty()) {
                    var steps = 0
                    while (villageQueue.isNotEmpty() && steps < 2) {
                        val (exclusive, step) = villageQueue.removeFirst()
                        // code65: 队列步隔离, 单步抛错只废该步记
                        // lastDegrade, 禁冒泡帧 catch 连击整局回退。
                        try { step() } catch (t: Throwable) {
                            lastDegrade = "villageStep: ${t.javaClass.simpleName}:${t.message ?: ""}"
                            android.util.Log.e("Wanshi3D", "village queue step failed, degraded", t)
                        }
                        steps++
                        if (exclusive) break
                        if (baseRetryCountdown > 0) break
                    }
                }
                val f = frame
                if (f != null) {
                    // D5 风吹摆动：4 桶相位错开平移（幅度≤4cm），草花芦苇随风动
                    val tm = e.transformManager
                    for ((bucket, asset) in vegetationAssets.withIndex()) {
                        val root = asset?.root ?: continue
                        val inst = tm.getInstance(root)
                        if (inst == 0) continue
                        val windMs = BlackboardSky.WEATHER_TABLE
                            .getValue(BlackboardWiring.weatherKind(f.weather)).windMs
                        val (dx, dz) = PlantFeed.windOffset(bucket, f.tSec, windMs)
                        tm.setTransform(inst, floatArrayOf(
                            1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f,
                            0f, 0f, 1f, 0f, dx, 0f, dz, 1f))
                    }
                    // 子系统隔离 (fix-0827): 任一 sync 抛错只废该子系统本帧并记
                    // lastDegrade, 禁止冒泡到帧 catch 把整场景打回 Canvas。
                    fun guard(name: String, block: () -> Unit) {
                        try { block() } catch (t: Throwable) {
                            lastDegrade = "$name: ${t.javaClass.simpleName}:${t.message ?: ""}"
                            android.util.Log.e("Wanshi3D", "subsystem $name failed, degraded", t)
                        }
                    }
                    guard("study") { processStudyQueue(); syncStudy(e, f) }
                    guard("actors") { syncActors(e, f) }
                    guard("beasts") { syncBeasts(e, f) }
                    guard("camera") { updateCamera(f) } // code65: 旧版未guard, 抛错冒泡帧catch连击120整局回退
                    // 真3D粒子先占合并限额 (玩家灵根/阵法优先), 序列帧用剩余额度;
                    // 阵法只留粒子 FORMATION, 序列帧禁再喂 (syncVfx 硬过滤).
                    guard("vfxP") { syncVfxParticles(e, f) }
                    // 序列帧特效同场景合演: 打坐引气/攻击飞剑/显式雷法,
                    // 须在 updateCamera 后 (公告板朝向读 smoothCam).
                    guard("vfx") { syncVfx(e, f, (profile.vfxCap - particleSlots.size).coerceAtLeast(0)) }
                    // 光照线: 昼夜连续渐变, 每帧按 hourFloat 推进 (节流见 updateLighting),
                    // 不再整点跳档 (旧 updateSun 整点一帧切换 = 天突然黑)。
                    guard("lighting") { updateLighting(f) }
                    guard("sky") { updateSky(e, f) }
                }
                // 发布真实 draw 资产数给 HUD: 基础层 + 建筑(不透明/半透明每栋计1)
                // + 演员部件, 与 estimatedBatches 同口径; 预算随画质档位。
                // 村落未加载也如实发布 0+本档预算: 旧版不发布, HUD 过期回退
                // Canvas 0/50, 满配机也显 50 预算, 误导定位 (F7 批0/50)。
                // 分项拆变量 (数值与原公式逐项相同只拆不改), diag 分项和 == batches 对账;
                // buildings/actorsParts/vfx 用公式口径, 栋数/人数另名 buildingsTotal/actorsPeople。
                val bBase = 1
                val bVeg = vegetationAssets.count { it != null }
                val bBuildings = buildingStates.count {
                    (if (it.isFaded) it.faded else it.opaque) != null }
                val bActorsParts = actorAssets.values.sumOf { it.size }
                val bBeastsParts = beastAssets.values.sumOf { it.size }
                val bVfxSeq = vfxSlots.values.count { it.asset != null && it.shownFrame >= 0 }
                val bVfxP = particleSlots.values.count { it.asset != null && it.shownPhase >= 0 }
                val bVfx = bVfxSeq + bVfxP // 合并限额口径, beastCap 公式另扣 vfxCap 不双扣
                val bSky = listOf(skyAsset, haloAsset, cloudAsset, precipAsset)
                    .count { it != null }
                // 发光层 2 primitive 单列 (cult口径), 不混 sky 计 1 少计;
                // bReserved=兽/特效/发光之外的 diag 实测基线, 喂 beastCap 动态封顶。
                val bGlow = if (glowAsset != null) QualityProfile.GLOW_BATCHES else 0
                val bReserved = bBase + bVeg + bBuildings + bActorsParts + bSky
                // 妖兽部件计入总批 (禁少计), 但不进 bReserved: beastCap 公式
                // 的 reserved 口径本就排除兽/glow/vfx, 进了会双扣封顶。
                lastBatches = if (villageAsset == null) 0 else
                    bReserved + bVfx + bGlow + bBeastsParts
                // 批0告警: 村落已加载且呈现过却批0=场景消失嫌疑,落诊断不静默(边界A2/D4)
                val alarm = BlackboardWiring.batchZeroAlarm(
                    lastBatches, villageAsset != null, lastPresentedMs > 0L)
                if (alarm && !batchZeroAlarmed) {
                    batchZeroAlarmed = true
                    android.util.Log.e("Wanshi3D", "WS-RENDER batch0 alarm " + diagString())
                    persistDiag(commit = true)
                } else if (!alarm) batchZeroAlarmed = false
                RenderDrawStats.batchZeroAlarm = batchZeroAlarmed
                RenderDrawStats.publish(
                    batches = lastBatches,
                    budget = profile.batchBudget,
                    nowMs = System.currentTimeMillis(),
                    reservedBatches = if (villageAsset == null) -1 else bReserved
                )
                if (FrameDiag.enabled) FrameDiag.publish(
                    "renderPath=Filament renderReason=${FrameDiag.renderReason} " +
                    "batches=$lastBatches budget=${profile.batchBudget} " +
                    "base=${if (villageAsset == null) 0 else bBase} " +
                    "veg=${if (villageAsset == null) 0 else bVeg} " +
                    "buildings=${if (villageAsset == null) 0 else bBuildings} " +
                    "buildingsTotal=${buildingStates.size} " +
                    "actorsParts=${if (villageAsset == null) 0 else bActorsParts} " +
                    "actorsPeople=${actorAssets.size + skinnedActors.size} beasts=${if (villageAsset == null) 0 else beastAssets.size} " +
                    "beastsParts=${if (villageAsset == null) 0 else bBeastsParts} " +
                    "vfx=${if (villageAsset == null) 0 else bVfx} " +
                    "vfxP=${if (villageAsset == null) 0 else bVfxP} " +
                    "sky=${if (villageAsset == null) 0 else bSky} " +
                    "glow=${if (villageAsset == null) 0 else bGlow} " +
                    "glowSrc=${glowSources.size} reserved=${if (villageAsset == null) -1 else bReserved} " +
                    "beastCap=${if (villageAsset == null) 0 else profile.beastCap(bReserved)} " +
                    "villageKey=${villageKey ?: "none"} prevVillageKey=${prevVillageKey ?: "none"} " +
                    "villageSource=$villageSourceStr rebuildSeq=$rebuildSeq " +
                    "rebuildReason=$rebuildReasonStr")
                persistDiag()
                // 线8闪退边界: begin/end 配对守卫。旧代码 render 抛异常时
                // endFrame 被外层 catch 跳过, 下一帧 beginFrame native
                // PostconditionPanic (dsh 真机 FEngine::loop 24次狂点必崩)。
                val presented = frameGuard.runFrame(
                    begin = { r.beginFrame(sc, frameTimeNanos) },
                    render = { r.render(v) },
                    end = { r.endFrame() },
                )
                if (presented) {
                    // code67: 首帧真呈现即清 attempt 标记 (防正常杀进程
                    // 误判闪退永久禁用真3D); 只防初始化段 native 崩循环。
                    if (lastPresentedMs == 0L) runCatching {
                        context.getSharedPreferences("render_guard", Context.MODE_PRIVATE)
                            .edit().remove("filament_attempt").commit()
                    }
                    frameErrorStreak = 0; firstFrameError = null
                    lastPresentedMs = System.currentTimeMillis()
                    if (villageAsset != null) presentedGeneration = swapGeneration
                } else if (frameGuard.tripped && failed == null) {
                    failed = "frame guard tripped: ${frameGuard.lastError}"
                    persistDiag(commit = true)
                }
            } catch (t: Throwable) {
                // 单帧异常不永久回退 (fix-0827): 连续 120 帧 (~2s) 全失败才
                // 判定 Filament 不可用走 Canvas; 期间 lastDegrade 如实自报。
                frameErrorStreak++
                val msg = "${t.javaClass.simpleName}: ${t.message ?: ""}"
                if (firstFrameError == null) firstFrameError = msg
                lastDegrade = "frame#$frameErrorStreak $msg"
                if (frameErrorStreak >= 120 && failed == null)
                    failed = "frame errors x$frameErrorStreak first=$firstFrameError"
                persistDiag(commit = true)
                android.util.Log.e("Wanshi3D", "village frame failed streak=$frameErrorStreak", t)
            }
        }
    }


    /**
     * 真3D粒子同步 (line-vfx): 期望集 = 玩家 (优先) / NPC 动作映射
     * (VfxParticles.kindsForActor: 攻击/修炼=灵根粒子, 玩家修炼+阵法,
     * 受伤=血液) + Frame.particleCues 显式触发 (妖兽化/法则禁术等)。
     * 并发上限按档 (流畅2..满配8), 每槽 1 draw; 逐帧只切相位可见层
     * + 根变换 (阵法/法则慢转), 不逐帧 create/destroy native 资产;
     * 槽位消失/一次性套播完才销毁。移动中 (speed>=0.4) 不放修炼/
     * 攻击粒子 (与姿态口径一致), 血液例外 (跑动受伤照样流血)。
     */
    private fun syncVfxParticles(e: Engine, f: Frame) {
        data class Want(val key: String, val kind: VfxParticles.Kind,
                        val element: String, val x: Float, val y: Float,
                        val z: Float, val seed: Int, val cueStartT: Float?)
        val cap = profile.vfxCap // 与序列帧合并限额 (QualityProfile.vfxCap 2/4/6/8), 粒子先占玩家槽
        val wants = ArrayList<Want>()
        fun addActor(a: Actor, isPlayer: Boolean) {
            for (kind in VfxParticles.kindsForActor(a.action, a.hurt, isPlayer)) {
                if (wants.size >= cap) return
                if (kind != VfxParticles.Kind.BLOOD && a.speedMs >= 0.4f) continue
                if (kind == VfxParticles.Kind.ELEMENTAL && a.element.isEmpty()) continue
                wants.add(Want("actor-${a.id}-$kind-${a.element}", kind, a.element,
                    a.x, a.altM + kind.anchorYM, a.z, a.seed, null))
            }
        }
        addActor(f.player, true)
        for (npc in f.npcs) addActor(npc, false)
        for (cue in f.particleCues) {
            if (wants.size >= cap) break
            if (VfxParticles.phaseAt(cue.kind, f.tSec - cue.startT) < 0) continue
            wants.add(Want("cue-${cue.kind}-${cue.startT}-${cue.seed}", cue.kind,
                cue.element, cue.x, cue.altM + cue.kind.anchorYM, cue.z,
                cue.seed, cue.startT))
        }
        val wantedKeys = wants.map { it.key }.toSet()
        for (key in particleSlots.keys.filter { it !in wantedKeys }) {
            particleSlots.remove(key)?.asset?.let { old ->
                scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
            }
        }
        val tm = e.transformManager
        val rm = e.renderableManager
        for (want in wants) {
            val slot = particleSlots.getOrPut(want.key) {
                ParticleSlot(want.kind, want.cueStartT ?: f.tSec)
            }
            if (slot.asset == null) {
                val count = VfxParticles.particleCount(want.kind, profile.tier)
                val loaded = loadAsset(
                    VfxParticles.buildGlb(want.kind, want.element, count, want.seed),
                    castShadow = false) ?: continue
                // 粒子不投/不接影: 自发光碎片吃阴影会脏且浪费阴影图
                for (ent in loaded.entities) {
                    val inst = rm.getInstance(ent)
                    if (inst != 0) {
                        rm.setCastShadows(inst, false)
                        rm.setReceiveShadows(inst, false)
                        rm.setLayerMask(inst, 0xFF, 0)
                    }
                }
                slot.asset = loaded
                slot.phaseEntities = IntArray(VfxParticles.PHASES) { i ->
                    loaded.getFirstEntityByName("phase-$i")
                }
                if (slot.phaseEntities.any { it == 0 }) {
                    // 名字未保留的兜底: renderable 实体按节点序即相位序
                    val rend = loaded.renderableEntities
                    if (rend.size >= VfxParticles.PHASES)
                        slot.phaseEntities = rend.copyOf(VfxParticles.PHASES)
                }
                slot.shownPhase = -1
            }
            val asset = slot.asset ?: continue
            // 循环套相位带 seed 偏移防同屏同相; 一次性套严格按 startT
            val elapsed = f.tSec - slot.startT +
                if (want.kind.loop) (want.seed and 7) * 0.09f else 0f
            val phase = VfxParticles.phaseAt(want.kind, elapsed)
            if (phase != slot.shownPhase) {
                slot.shownPhase = phase
                for ((i, ent) in slot.phaseEntities.withIndex()) {
                    if (ent == 0) continue
                    val inst = rm.getInstance(ent)
                    if (inst != 0)
                        rm.setLayerMask(inst, 0xFF, if (i == phase) 0xFF else 0)
                }
            }
            val yaw = when (want.kind) {
                VfxParticles.Kind.FORMATION -> f.tSec * 0.25f + want.seed
                VfxParticles.Kind.LAW_FORBIDDEN -> -f.tSec * 0.15f
                VfxParticles.Kind.ELEMENTAL -> f.tSec * 0.5f + want.seed
                else -> 0f
            }
            val rootInst = tm.getInstance(asset.root)
            if (rootInst != 0) tm.setTransform(rootInst,
                GaitPose.rootMat(want.x, want.y, want.z, yaw))
        }
    }

    /**
     * 序列帧特效同步: 期望集 = 玩家/NPC 动作映射 (VfxSequence.kindsForAction,
     * 玩家优先) + Frame.vfxCues 显式触发 (雷法). cap = 合并限额剩余额度
     * (profile.vfxCap - 粒子槽), 且不超 MAX_CONCURRENT.
     * 阵法只留粒子 FORMATION: 显式 cue 喂 FORMATION 在此硬过滤, 禁再喂.
     * 图集未预热完的套先不画 (后台线程生成, 不堵渲染帧), 就绪后自动出现.
     */
    private fun syncVfx(e: Engine, f: Frame, capIn: Int) {
        val cap = minOf(capIn, VfxSequence.MAX_CONCURRENT)
        data class Want(val key: String, val kind: VfxSequence.Kind,
                        val x: Float, val y: Float, val z: Float,
                        val seed: Int, val cueStartT: Float?)
        val wants = ArrayList<Want>()
        fun addActor(a: Actor, isPlayer: Boolean) {
            if (a.speedMs >= 0.4f) return // 移动中不打坐/不挥砍, 与姿态口径一致
            for (kind in VfxSequence.kindsForAction(a.action, isPlayer)) {
                if (wants.size >= cap) return
                wants.add(Want("actor-${a.id}-$kind", kind, a.x,
                    a.altM + kind.anchorYM, a.z, a.seed, null))
            }
        }
        addActor(f.player, true)
        for (npc in f.npcs) addActor(npc, false)
        for (cue in f.vfxCues) {
            if (cue.kind == VfxSequence.Kind.FORMATION) continue // 阵法只留粒子, 序列帧禁再喂
            if (wants.size >= cap) break
            if (VfxSequence.frameAt(cue.kind, f.tSec - cue.startT) < 0) continue
            wants.add(Want("cue-${cue.kind}-${cue.startT}", cue.kind, cue.x,
                cue.altM + cue.kind.anchorYM, cue.z, 0, cue.startT))
        }
        val wantedKeys = wants.map { it.key }.toSet()
        for (key in vfxSlots.keys.filter { it !in wantedKeys }) {
            vfxSlots.remove(key)?.asset?.let { old ->
                scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
            }
        }
        val tm = e.transformManager
        val rm = e.renderableManager
        val cam = smoothCam
        for (want in wants) {
            val slot = vfxSlots.getOrPut(want.key) {
                VfxSlot(want.kind, want.cueStartT ?: f.tSec,
                    (want.seed and 15) / VfxSequence.FPS)
            }
            if (slot.asset == null) {
                if (!VfxSequence.atlasReady(want.kind)) continue
                val loaded = loadAsset(VfxSequence.buildGlb(want.kind),
                    castShadow = false) ?: continue
                // 特效不接影不投影: 自发光辉光面吃阴影会脏
                for (ent in loaded.entities) {
                    val inst = rm.getInstance(ent)
                    if (inst != 0) {
                        rm.setCastShadows(inst, false)
                        rm.setReceiveShadows(inst, false)
                        rm.setLayerMask(inst, 0xFF, 0)
                    }
                }
                slot.asset = loaded
                slot.frameEntities = IntArray(VfxSequence.FRAMES) { i ->
                    loaded.getFirstEntityByName("frame-$i")
                }
                if (slot.frameEntities.any { it == 0 }) {
                    // 名字未保留的兜底: renderable 实体按节点序即帧序
                    val rend = loaded.renderableEntities
                    if (rend.size >= VfxSequence.FRAMES)
                        slot.frameEntities = rend.copyOf(VfxSequence.FRAMES)
                }
                slot.shownFrame = -1
            }
            val asset = slot.asset ?: continue
            val frame = VfxSequence.frameAt(want.kind,
                f.tSec - slot.startT + slot.phaseSec)
            if (frame != slot.shownFrame) {
                slot.shownFrame = frame
                for ((i, ent) in slot.frameEntities.withIndex()) {
                    if (ent == 0) continue
                    val inst = rm.getInstance(ent)
                    if (inst != 0) rm.setLayerMask(inst, 0xFF, if (i == frame) 0xFF else 0)
                }
            }
            // 根变换: 阵法地面慢转 / 飞剑环绕护体 / 其余公告板朝相机
            var px = want.x; var py = want.y; var pz = want.z
            val yaw = when (want.kind) {
                VfxSequence.Kind.FORMATION -> f.tSec * 0.25f + want.seed
                VfxSequence.Kind.FLYING_SWORD -> {
                    val ang = f.tSec * 2.6f + want.seed
                    px += sin(ang) * 1.25f; pz += cos(ang) * 1.25f
                    py += sin(f.tSec * 3.1f + want.seed) * 0.16f
                    if (cam != null) VfxSequence.billboardYaw(px, pz,
                        cam[0].toFloat(), cam[2].toFloat()) else 0f
                }
                else -> if (cam != null) VfxSequence.billboardYaw(px, pz,
                    cam[0].toFloat(), cam[2].toFloat()) else 0f
            }
            val rootInst = tm.getInstance(asset.root)
            if (rootInst != 0) tm.setTransform(rootInst,
                GaitPose.rootMat(px, py, pz, yaw))
        }
    }


    // ---- 可交互书房 (StudySet): 部件 GLB 独立实体, 状态逐帧喂变换 ----
    private fun studyMat(tx: Float, ty: Float, tz: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, tx, ty, tz, 1f)

    private fun matMul(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (c in 0..3) for (r in 0..3) {
            var sum = 0f
            for (k in 0..3) sum += a[k * 4 + r] * b[c * 4 + k]
            out[c * 4 + r] = sum
        }
        return out
    }

    private fun rotYMat(rad: Float): FloatArray {
        val co = cos(rad); val si = sin(rad)
        return floatArrayOf(co, 0f, -si, 0f, 0f, 1f, 0f, 0f, si, 0f, co, 0f, 0f, 0f, 0f, 1f)
    }

    private fun rotZMat(rad: Float): FloatArray {
        val co = cos(rad); val si = sin(rad)
        return floatArrayOf(co, si, 0f, 0f, -si, co, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    }

    private fun rotXMat(rad: Float): FloatArray {
        val co = cos(rad); val si = sin(rad)
        return floatArrayOf(1f, 0f, 0f, 0f, 0f, co, si, 0f, 0f, -si, co, 0f, 0f, 0f, 0f, 1f)
    }

    private fun setRoot(e: Engine, asset: FilamentAsset?, mat: FloatArray) {
        val root = asset?.root ?: return
        val inst = e.transformManager.getInstance(root)
        if (inst != 0) e.transformManager.setTransform(inst, mat)
    }

    /** 书房部件入队分帧加载 (WS-CRASH-556DF431: 13 件 KTX2 GLB 不再与
     *  全村同帧同步 createAsset)。任一缺失明确日志+诊断, 不静默。 */
    private fun loadStudySet(cx: Float, cz: Float) {
        destroyStudySet()
        studyQueue.clear()
        studyAnchorX = cx; studyAnchorZ = cz
        if (skipStudyOnce) {
            skipStudyOnce = false
            studyLoadState = "skipped once by crash circuit-breaker"
            android.util.Log.w("Wanshi3D", "study set $studyLoadState")
            persistPhase(SceneLoadGuard.Phase.DONE)
            return
        }
        for (name in listOf("room", "desk", "chair", "teapot", "cup", "vase",
            "book", "openbook", "lamp")) studyQueue.addLast(name to -1)
        for (i in 0 until StudySet.DRAWER_COUNT) studyQueue.addLast("drawer" to i)
        studyAnchorPending = true
        studyLoadState = "loading queued=${studyQueue.size}"
        persistPhase(SceneLoadGuard.Phase.STUDY)
    }

    /** 每帧至多加载 STUDY_PARTS_PER_FRAME 件书房部件; 队列空清阶段。 */
    private fun processStudyQueue() {
        if (studyQueue.isEmpty()) return
        repeat(SceneLoadGuard.STUDY_PARTS_PER_FRAME) {
            val (name, drawerIdx) = studyQueue.removeFirstOrNull() ?: return@repeat
            val a = loadAssetFile("models/study_$name.glb")
            if (drawerIdx >= 0) {
                while (studyDrawers.size <= drawerIdx) studyDrawers.add(null)
                studyDrawers[drawerIdx] = a
            } else if (a != null) studyAssets[name] = a
            studyLoaded = studyAssets.isNotEmpty() || studyDrawers.any { it != null }
        }
        if (studyQueue.isEmpty() && studyAnchorPending) {
            studyAnchorPending = false
            val loaded = studyAssets.size + studyDrawers.count { it != null }
            val total = 9 + StudySet.DRAWER_COUNT
            studyLoadState = if (loaded == total)
                "loaded parts=$loaded anchor=$studyAnchorX,$studyAnchorZ"
            else "failed parts missing=${total - loaded} loaded=$loaded anchor=$studyAnchorX,$studyAnchorZ"
            if (loaded != total) android.util.Log.e("Wanshi3D",
                "study set load incomplete: $studyLoadState")
            else android.util.Log.i("Wanshi3D", "study set $studyLoadState")
            persistPhase(SceneLoadGuard.Phase.DONE)
            persistDiag(commit = true)
        }
    }

    private fun destroyStudySet() {
        for (a in studyAssets.values) {
            scene?.removeEntities(a.entities); assetLoader?.destroyAsset(a)
        }
        studyAssets.clear()
        for (d in studyDrawers) d?.let {
            scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it)
        }
        studyDrawers.clear()
        studyQueue.clear(); studyAnchorPending = false
        studyLoaded = false
    }

    /** 逐帧按 StudySet 快照摆位: 静态件锚定民居中心+台基高, 抽屉 +z 拉开,
     *  茶壶绕壶心倾倒, 打开的书读书时显形, 椅子按搬动偏移。 */
    private fun syncStudy(e: Engine, f: Frame) {
        if (!studyLoaded) return
        val snap = f.study
        val ax = studyAnchorX; val az = studyAnchorZ
        val floorY = Interior.FLOOR_Y
        val anchor = studyMat(ax, floorY, az)
        for (name in listOf("room", "desk", "cup", "vase", "lamp"))
            setRoot(e, studyAssets[name], anchor)
        // 圈椅: 资产含场景坐标 (椅心 -1.05,0.45), 绕椅心转 + 搬动偏移
        val chairDx = snap?.chairDx ?: 0f
        val chairDz = snap?.chairDz ?: 0f
        val chairYaw = snap?.chairYaw ?: 0f
        setRoot(e, studyAssets["chair"], matMul(
            studyMat(ax + chairDx, floorY, az + chairDz),
            matMul(studyMat(-1.05f, 0f, 0.45f),
                matMul(rotYMat(chairYaw), studyMat(1.05f, 0f, -0.45f)))))
        // 茶壶: 资产含场景坐标, 绕壶心 (-0.21,0.98,-0.27) 绕 z 倾倒 (壶嘴朝 -x)
        val tilt = (snap?.teapotTiltDeg ?: 0f) * 3.14159265f / 180f
        setRoot(e, studyAssets["teapot"], matMul(anchor,
            matMul(studyMat(-0.21f, 0.98f, -0.27f),
                matMul(rotZMat(tilt), studyMat(0.21f, -0.98f, 0.27f)))))
        // 合上的书常驻桌角; 打开的书读书时摆到桌面中央微倾, 未读时藏到桌下
        setRoot(e, studyAssets["book"],
            studyMat(ax - 0.35f, floorY + 0.91f, az - 0.45f))
        val open01 = snap?.bookOpen01 ?: 0f
        if (open01 > 0.01f) {
            setRoot(e, studyAssets["openbook"], matMul(
                studyMat(ax + 0.3f, floorY + 0.92f, az - 0.28f),
                rotXMat(-0.18f * open01)))
        } else {
            setRoot(e, studyAssets["openbook"],
                studyMat(ax + 0.3f, floorY - 2f, az - 0.28f))
        }
        // 抽屉槽位: x=-0.25/0.75, y=0.52/0.72, 前面板 z=0.01, 拉开 +z
        val slots = arrayOf(
            floatArrayOf(-0.25f, 0.72f), floatArrayOf(-0.25f, 0.52f),
            floatArrayOf(0.75f, 0.72f), floatArrayOf(0.75f, 0.52f))
        for ((i, d) in studyDrawers.withIndex()) {
            val open = snap?.drawerOpenM?.getOrNull(i) ?: 0f
            setRoot(e, d, studyMat(ax + slots[i][0], floorY + slots[i][1],
                az + 0.01f + open))
        }
    }

    private fun loadAsset(bytes: ByteArray, addToScene: Boolean = true,
                          castShadow: Boolean = true,
                          receiveShadows: Boolean = true): FilamentAsset? {
        // 单资产隔离 (fix-0827): gltfio 解析/上传抛错只返回 null 降级该资产,
        // 旧版无 try, 任一资产异常冒泡帧 catch -> 整场景永久 Canvas。
        val a = try {
            val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes).apply { flip() }
            val created = assetLoader!!.createAsset(buffer) ?: run {
                lastDegrade = "createAsset null ${bytes.size}B"; return null
            }
            resourceLoader!!.loadResources(created)
            created.releaseSourceData()
            created
        } catch (t: Throwable) {
            lastDegrade = "loadAsset ${bytes.size}B ${t.javaClass.simpleName}:${t.message ?: ""}"
            android.util.Log.e("Wanshi3D", "loadAsset degraded ${bytes.size}B", t)
            return null
        }
        // 真阴影: 建筑/树冠/人物投影落地、地面屋面接影 (参考图阴影, Filament 1.65 API 复数名)
        engine?.let { e ->
            val rm = e.renderableManager
            for (entity in a.entities) {
                val inst = rm.getInstance(entity)
                if (inst != 0) {
                    rm.setCastShadows(inst, castShadow)
                    rm.setReceiveShadows(inst, receiveShadows)
                }
            }
        }
        if (addToScene) scene?.addEntities(a.entities)
        return a
    }

    /** 加载 assets/ 内正式资产 GLB。缺失/解析失败=明确错误日志+null,
     *  调用方回退并记录降级, 永不静默空场景。成功打字节+实体数日志,
     *  作为 Filament 真加载证据 (logcat Wanshi3D loaded assets/...)。 */
    private fun loadAssetFile(path: String): FilamentAsset? {
        val bytes = try {
            context.assets.open(path).use { it.readBytes() }
        } catch (ex: java.io.IOException) {
            android.util.Log.e("Wanshi3D", "REQUIRED model missing: assets/$path", ex)
            return null
        }
        when (val pf = SceneLoadGuard.preflight(bytes)) {
            is SceneLoadGuard.Preflight.Reject -> {
                android.util.Log.e("Wanshi3D",
                    "GLB preflight reject assets/$path: ${pf.reason}")
                return null
            }
            else -> Unit
        }
        val a = loadAsset(bytes)
        if (a == null) android.util.Log.e("Wanshi3D", "Filament parse failed: assets/$path")
        else android.util.Log.i("Wanshi3D",
            "loaded assets/$path ${bytes.size}B entities=${a.entities.size}")
        return a
    }

    private fun syncActors(e: Engine, f: Frame) {
        val wanted = HashMap<Int, Actor>()
        wanted[f.player.id] = f.player
        f.npcs.forEach { wanted[it.id] = it }
        // 移除离场者 (旧部件与蒙皮两表同清, 防残留双人/泄漏)
        val gone = (actorAssets.keys + skinnedActors.keys).filter { it !in wanted }
        for (id in gone) {
            actorAssets.remove(id)?.forEach { old ->
                scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
            }
            skinnedActors.remove(id)?.destroy(scene, assetLoader)
            skinnedKeys.remove(id); skinnedFailed.remove(id); skinnedFailFrame.remove(id)
            actorKeys.remove(id); actorHeading.remove(id); actorPose.remove(id)
            actorGait.remove(id)
        }
        val tm = e.transformManager
        // frameDt 循环前共用: 蒙皮分支 continue 前不得提前改 lastFrameT (末尾统一更新)
        val frameDt = if (lastFrameT < 0f) 0.016f
            else (f.tSec - lastFrameT).coerceIn(0f, 0.1f)
        skinnedNewThisFrame = 0
        skinnedFrameNo++
        for ((id, actor) in wanted) {
            val app = appearances[id] ?: continue
            // 蒙皮分支在 size<5 守卫前: 成功 continue; 加载失败已登记落回旧路
            if (SKINNED_PEOPLE_ENABLED &&
                (id !in skinnedFailed ||
                    skinnedFrameNo - (skinnedFailFrame[id] ?: 0L) >= SKINNED_RETRY_FRAMES)) {
                if (id in skinnedFailed) {
                    skinnedFailed.remove(id); skinnedFailFrame.remove(id)
                }
                if (syncSkinnedActor(e, id, actor, app, frameDt)) continue
            } else if (skinnedActors.containsKey(id)) {
                // 开关关/失败后残留蒙皮资产必须销毁, 防双人重影
                skinnedActors.remove(id)?.destroy(scene, assetLoader)
                skinnedKeys.remove(id)
            }
            val key = appearanceKey(app)
            if (actorKeys[id] != key) {
                actorAssets.remove(id)?.forEach { old ->
                    scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
                }
                val parts = PersonMeshV2.buildPersonParts(app.robe, app.trim, app.hat,
                    app.heightScale, app.isPlayer, app.highlighted,
                    app.bodyWidth, app.stoop, app.hairArgb, app.female, app.variantSeed, app.weapon,
                    app.skinArgb, app.faceWidth, app.eyeSpacing, app.noseSize,
                    app.hairStyle, app.robeShade, app.beard)
                actorAssets[id] = parts.mapNotNull { loadAsset(it) }
                actorKeys[id] = key
            }
            val assets = actorAssets[id] ?: continue
            if (assets.size < 5) continue
            // 真步态+动作库: 行走走步态, 其余按 Actor.action 取动作姿态;
            // 动作切换 (停步/坐下/起身/倒地/开打) 0.38s 姿态混合, 不瞬跳。
            // 步态相位由真实速度×dt 距离积分 (GaitPhase), 不再 tSec×步频:
            // 加减速/端点驻足/停步脚不滑; blend 做站<->走交叉淡化。
            val gait = actorGait.getOrPut(id) { VillageWalk.GaitPhase() }
            // hs/seed 同传 advance 与 swingPhase: stride/amp 同出 gaitSolve
            gait.advance(actor.speedMs, frameDt, app.heightScale, actor.seed)
            val sw = GaitPose.swingPhase(
                gait.phaseRad + actor.seed * 1.7f, gait.blend,
                actor.speedMs, actor.seed, app.heightScale)
            // 阈值统一 STOP_SPEED_MS (旧 0.4 致 0.15~0.4m/s 边滑边交谈)
            // 带速度的姿态豁免速度门: 闪避/跳跃/受击本就带位移, 否则映射了也被吞成行走。
            val speedExempt = actor.action == GaitPose.ACTION_DODGE ||
                actor.action == GaitPose.ACTION_JUMP || actor.action == GaitPose.ACTION_HIT
            val target = if (speedExempt || actor.speedMs < GaitPose.STOP_SPEED_MS)
                GaitPose.actionPose(actor.action, f.tSec, actor.seed) ?: GaitPose.swingPose(sw)
            else GaitPose.swingPose(sw)
            val effAction = if (speedExempt || actor.speedMs < GaitPose.STOP_SPEED_MS) actor.action
                            else GaitPose.ACTION_WALK
            val blend = actorPose[id]
            val pose = if (blend == null) {
                actorPose[id] = PoseBlend(effAction, target, f.tSec, target)
                target
            } else if (blend.action != effAction) {
                blend.from = blend.last; blend.action = effAction; blend.startT = f.tSec
                GaitPose.blendPose(blend.from, target, 0f)
            } else GaitPose.blendPose(blend.from, target,
                (f.tSec - blend.startT) / GaitPose.TRANSITION_SEC)
            actorPose[id]?.last = pose
            // 转身按真实 dt 平滑 (30/60/120Hz 同速), 端点停步时转身不侧滑
            val dt = frameDt
            val heading = GaitPose.lerpHeading(
                actorHeading[id] ?: actor.headingRad, actor.headingRad, GaitPose.turnK(dt))
            actorHeading[id] = heading
            val root = GaitPose.rootMatPitch(actor.x,
                actor.altM + pose.rootY * app.heightScale, actor.z,
                heading + pose.twist, pose.rootPitch)
            val hs = app.heightScale
            val pivots = arrayOf(
                Triple(0f, 0.95f * hs, 0f) to pose.lean,
                Triple(-0.36f * hs, 1.38f * hs, 0f) to pose.armL,
                Triple(0.36f * hs, 1.38f * hs, 0f) to pose.armR,
                Triple(-0.13f * hs, 0.64f * hs, 0f) to pose.legL,
                Triple(0.13f * hs, 0.64f * hs, 0f) to pose.legR
            )
            for (i in 0..4) {
                val (pv, swingX) = pivots[i]
                val mat = GaitPose.partMat(root, pv.first, pv.second, pv.third, swingX)
                val inst = tm.getInstance(assets[i].root)
                if (inst != 0) tm.setTransform(inst, mat)
            }
        }
        lastFrameT = f.tSec
    }

    /**
     * code63 蒙皮单人同步: 模型键 (性别 core7) 未变复用, heightScale 只改
     * root 缩放不重载。返回 false = 本帧走旧部件路 (引擎未就绪/分帧限额/
     * 加载失败已登记 skinnedFailed 本会话不重试)。
     * 朝向差角/heightScale 基准/sit·meditate 落地高未核实, 待模拟器+真机截图定。
     */
    private fun syncSkinnedActor(e: Engine, id: Int, actor: Actor,
                                 app: Appearance, frameDt: Float): Boolean {
        val loader = assetLoader ?: return false
        val resLoader = resourceLoader ?: return false
        val modelKey = if (app.female) "person_female_core7" else "person_male_core7"
        var skinned = skinnedActors[id]
        if (skinned != null && skinnedKeys[id] != modelKey) {
            skinned.destroy(scene, loader); skinnedActors.remove(id)
            skinnedKeys.remove(id); skinned = null
        }
        if (skinned == null) {
            if (skinnedNewThisFrame >= SKINNED_NEW_PER_FRAME) return false
            var bytes = if (app.female) personFemaleBytes else personMaleBytes
            if (bytes == null) {
                bytes = try {
                    context.assets.open("models/$modelKey.glb").use { it.readBytes() }
                } catch (ex: java.io.IOException) {
                    android.util.Log.e("Wanshi3D", "REQUIRED model missing: assets/models/$modelKey.glb", ex)
                    null
                }
                if (bytes != null) {
                    when (val pf = SceneLoadGuard.preflight(bytes)) {
                        is SceneLoadGuard.Preflight.Reject -> {
                            android.util.Log.e("Wanshi3D",
                                "GLB preflight reject assets/models/$modelKey.glb: ${pf.reason}")
                            bytes = null
                        }
                        else -> Unit
                    }
                }
                if (bytes == null) {
                    lastDegrade = "skinned $modelKey bytes/preflight failed"
                    markSkinnedFailed(id, "model bytes missing/rejected $modelKey")
                    return false
                }
                if (app.female) personFemaleBytes = bytes else personMaleBytes = bytes
            }
            skinnedNewThisFrame++
            skinned = SkinnedActor.load(e, scene, loader, resLoader, bytes, "$modelKey#$id")
            if (skinned == null) {
                lastDegrade = "skinned $modelKey ${SkinnedActor.lastLoadError}"
                markSkinnedFailed(id, "gltfio load null $modelKey ${SkinnedActor.lastLoadError}")
                return false
            }
            skinnedActors[id] = skinned; skinnedKeys[id] = modelKey
            // 切蒙皮成功即销毁旧部件形体, 防双人重影
            actorAssets.remove(id)?.forEach { old ->
                scene?.removeEntities(old.entities); loader.destroyAsset(old)
            }
            actorKeys.remove(id)
            updateSkinnedLoadState()
        }
        // 动作映射: 速度优先; 修炼=meditate 真盘腿 (禁 kneel 冒充), 作揖=kneel,
        // sit 椅坐占位悬空无椅 (缺陷已知), 无对应 clip 一律 idle 不假装。
        val clip = when {
            actor.speedMs >= GaitPose.RUN_SPEED_MS -> "run"
            actor.speedMs >= GaitPose.STOP_SPEED_MS -> "walk"
            actor.action == GaitPose.ACTION_ATTACK -> "attack"
            actor.action == GaitPose.ACTION_CULTIVATE -> "meditate"
            // 无椅锚点禁播 sit 悬空半埋; 座位锚点接线后恢复。
            actor.action == GaitPose.ACTION_SIT -> "idle"
            actor.action == GaitPose.ACTION_BOW -> "kneel"
            else -> "idle"
        }
        if (!skinned.playback.play(clip) && !skinned.playback.play("idle")) {
            skinnedFailReason = "clip unresolved $clip/idle $modelKey"
            updateSkinnedLoadState()
        }
        val heading = GaitPose.lerpHeading(
            actorHeading[id] ?: actor.headingRad, actor.headingRad, GaitPose.turnK(frameDt))
        actorHeading[id] = heading
        val hs = app.heightScale
        val root = matMul(
            GaitPose.rootMatPitch(actor.x, actor.altM + SKINNED_GROUND_LIFT_M,
                actor.z, heading, 0f),
            floatArrayOf(hs, 0f, 0f, 0f, 0f, hs, 0f, 0f, 0f, 0f, hs, 0f, 0f, 0f, 0f, 1f))
        setRoot(e, skinned.asset, root)
        skinned.update(frameDt)
        return true
    }

    private fun markSkinnedFailed(id: Int, reason: String) {
        skinnedFailed.add(id); skinnedFailFrame[id] = skinnedFrameNo
        skinnedFailReason = reason
        android.util.Log.e("Wanshi3D", "skinned failed id=$id: $reason")
        updateSkinnedLoadState()
    }

    private fun updateSkinnedLoadState() {
        skinnedLoadState = if (!SKINNED_PEOPLE_ENABLED) "disabled"
            else "loaded ${skinnedActors.size} failed ${skinnedFailed.size} lastDegrade=$lastDegrade" +
                if (skinnedFailReason.isEmpty()) "" else " lastErr=$skinnedFailReason"
    }

    /**
     * 妖兽同步 (fix-1404): 镜像 syncActors 的 wanted/gone/外观键重建,
     * 但部件数随物种变 (蛇5+环/四足6+环/鹰3+环…), 不套人物 assets<7
     * 门禁——部件与枢轴同源生成, 只校验两者等长且非空, 缺一整只跳过
     * 并留 diag beasts 计数可查, 不静默半只。摆动按枢轴轴型:
     * 腿臂绕X/翼绕Z/蛇节绕Y/头俯仰+headDip/灵光环地面脉冲。
     * 蛰伏摆幅×0.15 压低, 威慑灵光环×1.6 且根俯仰前压; 夜里不加
     * 光源, 与人物同吃太阳/月光/IBL/灯笼 (同场景同光照门禁)。
     */
    private fun syncBeasts(e: Engine, f: Frame) {
        val wanted = HashMap<Int, BeastActor>()
        f.beasts.forEach { wanted[it.id] = it }
        val gone = beastAssets.keys.filter { it !in wanted }
        for (id in gone) {
            beastAssets.remove(id)?.forEach { old ->
                scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
            }
            beastKeys.remove(id); beastPivots.remove(id); beastHeading.remove(id)
        }
        val tm = e.transformManager
        for ((id, b) in wanted) {
            // 外观键: 境界形态变化 (scale/form/灵光档/育幼) 才重建网格,
            // 位置/朝向/行为逐帧走矩阵不重建 (防每帧 GLB 生成卡顿)。
            val key = "${b.herdId}/${b.form}/${(b.scale * 20).toInt()}/" +
                "${b.auraArgb}/${(b.auraIntensity * 10).toInt()}/${b.withJuvenile}"
            if (beastKeys[id] != key) {
                beastAssets.remove(id)?.forEach { old ->
                    scene?.removeEntities(old.entities); assetLoader?.destroyAsset(old)
                }
                val built = VillageMesh.buildBeastParts(b.herdId, b.form, b.scale,
                    b.auraArgb, b.auraIntensity, b.withJuvenile)
                // 灵光环恒最后一部件: 半透明不投阴影, 其余部件投接影同人物
                beastAssets[id] = built.glbs.mapIndexedNotNull { i, glb ->
                    loadAsset(glb, castShadow = i < built.glbs.size - 1)
                }
                beastPivots[id] = built.pivots
                beastKeys[id] = key
            }
            val assets = beastAssets[id] ?: continue
            val pivots = beastPivots[id] ?: continue
            if (assets.isEmpty() || assets.size != pivots.size) continue
            // 注: lastFrameT 已被 syncActors 置为本帧, 妖兽自备时钟算 dt
            val dt = if (beastLastT < 0f) 0.016f
                else (f.tSec - beastLastT).coerceIn(0f, 0.1f)
            val heading = GaitPose.lerpHeading(
                beastHeading[id] ?: b.headingRad, b.headingRad, GaitPose.turnK(dt))
            beastHeading[id] = heading
            val hiber = b.behavior == 2
            val threaten = b.behavior == 1
            val ampK = (0.3f + b.speedMult.coerceIn(0f, 2f)) * if (hiber) 0.15f else 1f
            val bob = if (b.herdId == "eagle") 0f
                else kotlin.math.abs(kotlin.math.sin(
                    f.tSec * (2.6f + b.speedMult * 2.4f) + b.seed % 9)) *
                    0.035f * b.scale * ampK
            val root = GaitPose.rootMatPitch(b.x,
                b.altM + bob - if (hiber) 0.08f * b.scale else 0f, b.z,
                heading, if (threaten) 0.07f else 0f)
            for (i in assets.indices) {
                val pv = pivots[i]
                val axis = pv[6].toInt()
                val swing = kotlin.math.sin(f.tSec * (2.6f + b.speedMult * 2.4f) +
                    b.seed % 9 + pv[3]) * pv[4] * ampK
                val mat = when (axis) {
                    4 -> { // 灵光环: 贴地 (鹰掠空环留在地面), 脉冲缩放
                        val pulse = (if (threaten) 1.6f else 1f) *
                            (1f + 0.08f * kotlin.math.sin(f.tSec * 2.2f + b.seed % 7))
                        floatArrayOf(pulse, 0f, 0f, 0f, 0f, 1f, 0f, 0f,
                            0f, 0f, pulse, 0f, b.x, 0.02f, b.z, 1f)
                    }
                    3 -> GaitPose.partMat(root, pv[0], pv[1], pv[2],
                        pv[5] + b.headDip.coerceIn(0f, 1f) * 0.5f + swing)
                    1, 2 -> {
                        val ang = pv[5] + swing
                        val co = kotlin.math.cos(ang); val si = kotlin.math.sin(ang)
                        val local = if (axis == 1)
                            floatArrayOf(co, si, 0f, 0f, -si, co, 0f, 0f,
                                0f, 0f, 1f, 0f, pv[0], pv[1], pv[2], 1f)
                        else
                            floatArrayOf(co, 0f, -si, 0f, 0f, 1f, 0f, 0f,
                                si, 0f, co, 0f, pv[0], pv[1], pv[2], 1f)
                        GaitPose.mul(root, local)
                    }
                    else -> GaitPose.partMat(root, pv[0], pv[1], pv[2], pv[5] + swing)
                }
                val inst = tm.getInstance(assets[i].root)
                if (inst != 0) tm.setTransform(inst, mat)
            }
        }
        beastLastT = f.tSec
    }

    private fun updateCamera(f: Frame) {
        // 真第三人称跟随 (ThirdPersonCamera 唯一口径): 默认9.5m/FOV58/俯角约22°,
        // 玩家居中偏下; 捏合拉远72m看大地图全貌。旧40m高空俯瞰已退场。
        val desired = ThirdPersonCamera.rig(f.player.x, f.player.z, f.player.altM,
            f.azimuthDeg, f.pitch, f.zoom)
        val aabbs = buildingStates.map { it.aabb }
        // 防穿墙: 拉近到墙前+抬高; 平滑防抖
        val resolved = Occlusion.resolveCamera(desired, aabbs)
        // 线27: 旧固定 0.65/帧平滑帧率相关(30Hz 拖尾/120Hz 几乎瞬移, 一加高刷更明显),
        // 且平滑绝对机位会吃掉跑动平移(向前跑镜头距离被压缩)。改指数平滑偏移:
        // alpha=1-exp(-rate*dt), 防穿墙拉近快(20/s)、出墙恢复慢(8/s)防弹跳。
        val rawDt = if (lastCamT < 0f) 1f / 60f else f.tSec - lastCamT
        lastCamT = f.tSec
        if (rawDt < 0f || rawDt > 1f) smoothOffset = null // 时钟重置/切后台回来: 硬切不横扫
        val (_, smoothed) = CameraSmoothing.step(smoothOffset, resolved, rawDt)
        // 平滑中间态可能侧切进墙(转向时偏移弧线扫过墙角): 复检一次保证不穿模,
        // 状态以复检后偏移为准, 避免与防穿墙互相打架逐帧抖动。
        val guarded = Occlusion.resolveCamera(smoothed, aabbs)
        val cam = doubleArrayOf(guarded.camX, guarded.camY, guarded.camZ)
        // 仰望沉地钳制: 平滑后相机高>=玩家高+0.35m(边界D1,无钳制-65°沉0.07m穿地)
        cam[1] = BlackboardWiring.clampCamY(cam[1], f.player.altM)
        smoothCam = cam
        val rig = guarded.copy(camX = cam[0], camY = cam[1], camZ = cam[2])
        smoothOffset = CameraSmoothing.stateOf(rig)
        camera?.lookAt(rig.camX, rig.camY, rig.camZ,
            rig.lookX, rig.lookY, rig.lookZ, 0.0, 1.0, 0.0)
        // 技术补齐: 景深焦点跟随相机到注视点距离, 主体锐利远景柔化
        camera?.setFocusDistance(
            kotlin.math.sqrt(
                (rig.lookX - rig.camX) * (rig.lookX - rig.camX) +
                    (rig.lookY - rig.camY) * (rig.lookY - rig.camY) +
                    (rig.lookZ - rig.camZ) * (rig.lookZ - rig.camZ)
            ).toFloat().coerceAtLeast(1f)
        )
        // 遮挡建筑半透明: 挡在玩家与相机之间的整栋换 faded 版
        val occluders = Occlusion.occluderIds(f.player.x, f.player.z, f.player.altM, rig, aabbs)
        for (bs in buildingStates) {
            val shouldFade = bs.aabb.id in occluders
            if (shouldFade != bs.isFaded) {
                bs.isFaded = shouldFade
                if (shouldFade) {
                    bs.opaque?.let { scene?.removeEntities(it.entities) }
                    bs.faded?.let { scene?.addEntities(it.entities) }
                } else {
                    bs.faded?.let { scene?.removeEntities(it.entities) }
                    bs.opaque?.let { scene?.addEntities(it.entities) }
                }
            }
        }
    }

    /**
     * 光照线总入口 (GI/IBL/SSAO/阴影/昼夜连续渐变):
     * GlobalIllumination.params(hourFloat) 连续参数驱动真实光源——
     * 太阳 SUN(投影) + 月光 + IBL 2-band SH 环境光(替代旧 44000 无影
     * 方向光硬顶, 占环境预算 68%) + 弱补光方向光(18%) + 灯笼点光 +
     * 曝光 + 天空盒色, 总量预算守恒 (正午 eff=100000, 夜 <=30%)。
     * 节流: hourFloat 变化 >0.004 游戏小时 (~14 游戏秒) 或天气变才更新,
     * 288x 流速下约 20Hz, 视觉连续且不每帧重建 IBL/天空盒。
     */
    private fun updateLighting(f: Frame) {
        // 天气切换1.5s渐变: 切换瞬间曝光/雾不跳变(边界A3)
        val blend = weatherBlend ?: BlackboardWiring.WeatherBlend(f.weather, f.weather, f.tSec)
            .also { weatherBlend = it }
        blend.retarget(f.weather, f.tSec)
        val blending = blend.factor(f.tSec) < 1f
        val e = engine ?: return
        val p = GlobalIllumination.params(f.hourFloat, f.weather)
        // 灯火逐帧 (line-light): 旧版池更新在节流门内, 时间暂停时玩家走动
        // 灯光不重分配; rank 逐帧给闪烁, 发光层只在 0.25h 桶界重建。
        updateNightGlow(f)
        updateLightShafts(f)
        val dh = kotlin.math.abs(f.hourFloat - lastLightHour)
        if (!blending && f.weather == lastLightWeather && dh < 0.004f && dh < 12f) return
        lastLightHour = f.hourFloat; lastLightWeather = f.weather
        lastHour = f.hour; lastWeather = f.weather
        val pPrev = if (blending) GlobalIllumination.params(f.hourFloat, blend.previous) else p
        val lm = e.lightManager
        val d = SkyWeather.sunDir(f.hourFloat)
        lm.getInstance(sunEntity).takeIf { it != 0 }?.let {
            lm.setDirection(it, -d[0], -d[1].coerceAtLeast(0.08f), -d[2])
            lm.setIntensity(it, p.sunIntensity)
            lm.setColor(it, p.sunColor[0], p.sunColor[1], p.sunColor[2])
            // 夜里太阳强度 0 仍投阴影 = 白跑 shadow pass + 残影; 只在跨界切换
            val on = GlobalIllumination.sunShadowOn(p)
            if (on != sunShadowOn) { sunShadowOn = on; lm.setShadowCaster(it, on) }
        }
        val md = SkyWeather.moonDir(f.hourFloat)
        lm.getInstance(moonEntity).takeIf { it != 0 }?.let {
            lm.setDirection(it, -md[0], -md[1], -md[2])
            lm.setIntensity(it, p.moonIntensity)
            lm.setColor(it, 0.725f, 0.796f, 0.91f)
            // 月影 HIGH/ULTRA (shadowSpec.moonCastShadow 旧版零消费, 夜里无影)
            val on = GlobalIllumination.moonShadowOn(profile.tier.name, p)
            if (on != moonShadowOn) { moonShadowOn = on; lm.setShadowCaster(it, on) }
        }
        lm.getInstance(ambientEntity).takeIf { it != 0 }?.let {
            val fd = GlobalIllumination.fillDirection(d)
            lm.setDirection(it, fd[0], fd[1], fd[2])
            lm.setIntensity(it, p.fillIntensity)
            lm.setColor(it, p.fillColor[0], p.fillColor[1], p.fillColor[2])
        }
        // 曝光天气渐变: ISO/光圈在新旧天气间1.5s插值
        camera?.setExposure(
            blend.blendValue(pPrev.aperture, p.aperture, f.tSec), 1f / 60f,
            blend.blendValue(pPrev.iso, p.iso, f.tSec))
        // 防双天空: 天穹几何(BlackboardSky)是唯一天空,Skybox只作首帧底色,
        // 天穹就绪后摘除Skybox,不再逐帧换单色天空盒与天穹叠加。
        if (skyAsset != null && skyBox != null) {
            scene?.skybox = null
            skyBox?.let { e.destroySkybox(it) }; skyBox = null
        }
        // 雾: Filament指数雾密度随天气1.5s渐变(能见度表同源BlackboardSky)
        view?.fogOptions = View.FogOptions().apply {
            enabled = true
            density = blend.fogDensity(f.tSec)
            height = 2.5f
            heightFalloff = 0.06f
            color = floatArrayOf(p.skyColor[0], p.skyColor[1], p.skyColor[2])
            fogColorFromIbl = false
            maximumOpacity = 0.96f
        }
        // IBL 重建门 (line-light): 旧版 skyDelta 对从不更新的 (-1,-1,-1) 算,
        // 恒触发 -> IndirectLight ~20Hz 销毁重建。现重建后同步登记天空色。
        if (indirectLight == null ||
            GlobalIllumination.iblNeedsRebuild(lastIblIntensity, lastIblSkyColor, p)) {
            lastIblIntensity = p.iblIntensity
            lastIblSkyColor = p.skyColor.copyOf()
            val old = indirectLight
            // 环境反射随昼夜更新(内部节流), 失败/未就绪时无反射降级不崩
            val refl = (iblReflections ?: IblReflections(e).also { iblReflections = it })
                .maybeRebuild(p.skyColor, p.sunDir, p.sunColor)
            indirectLight = IndirectLight.Builder()
                .irradiance(2, p.iblSh)
                .apply { if (refl != null) reflections(refl) }
                .intensity(p.iblIntensity)
                .build(e)
            scene?.indirectLight = indirectLight
            old?.let { e.destroyIndirectLight(it) }
        }
    }

    /** 夜晚灯火 (line-light): 点光池逐帧 rank + 发光层桶界重建。
     *  白天 buildGlowGlb=null 摘资产省 draw; 发光层不投/不接阴影。 */
    private fun updateNightGlow(f: Frame) {
        val pool = nightLightPool ?: return
        // 源清空时熄池, 防上一村点光残留悬空 (旧版直接 return 不熄)。
        if (glowSources.isEmpty() && !f.heldLight) { pool.updateGlow(emptyList()); return }
        val sources = if (f.heldLight)
            glowSources + NightGlow.playerTorch(f.player.x, f.player.altM, f.player.z)
        else glowSources
        val nowMs = System.currentTimeMillis()
        val assignments = NightGlow.rank(
            sources, f.player.x, f.player.z, f.hourFloat,
            pool.slotCount, prevGlowIds, nowMs)
        prevGlowIds = assignments.map { it.source.id }.toSet()
        pool.updateGlow(assignments)
        val bucket = NightGlow.glowKey(f.hourFloat, glowSources.size, f.player.x, f.player.z)
        if (bucket != glowBucket) {
            glowBucket = bucket
            glowAsset?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
            glowAsset = NightGlow.buildGlowGlb(glowSources, f.hourFloat, f.player.x, f.player.z)
                ?.let { loadAsset(it, castShadow = false, receiveShadows = false) }
        }
    }

    /** 体积光近似: 光柱面片层, 键变才重建 (0.25h 桶+天气+玩家格);
     *  正午/夜里/雨雪 intensity=0 摘资产省 draw, 不投不接阴影。 */
    private fun updateLightShafts(f: Frame) {
        if (glowSources.isEmpty()) return
        val key = LightShafts.shaftKey(f.hourFloat, f.weather, f.player.x, f.player.z)
        if (key == shaftKey) return
        shaftKey = key
        shaftAsset?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
        shaftAsset = null
        val p = GlobalIllumination.params(f.hourFloat, f.weather)
        val inten = LightShafts.intensity(p.sunDir, f.weather)
        shaftAsset = LightShafts.buildShaftGlb(
            glowSources, f.player.x, f.player.z, p.sunDir, p.sunColor, inten)
            ?.let { loadAsset(it, castShadow = false, receiveShadows = false) }
    }

    /**
     * 天空接线(黑板组1): BlackboardSky 真几何天穹+日月星+云+降水为唯一天空,
     * 替代 VillageMesh.buildSky/buildPrecipitation/buildFogLayer 与单色 Skybox
     * 双天空。SkyWeather 只保留方向光方位(与天体同源防影子错位)。
     * 重建键 0.2 游戏小时/天气;资产随玩家平移,降水循环下落。
     */
    private fun updateSky(e: Engine, f: Frame) {
        val kind = BlackboardWiring.weatherKind(f.weather)
        val sKey = BlackboardSky.skyStateKey(f.hourFloat.toDouble(), kind, f.absoluteDay)
        val cKey = BlackboardSky.cloudsKey(f.hourFloat.toDouble(), kind)
        val pKey = BlackboardSky.precipKey(kind)
        if (sKey != skyKey || cKey != cloudsKey || pKey != precipKey) {
            // 真日期接线(天空线1222): 太阳赤纬随年积日、月相随绝对日走存档,
            // 不再固定冬至/0日(旧缺陷: 全年同一日出方位、月亮永远同一相位)。
            // 注: buildSky 仍整算四件 (CPU 不省), 本批只省未变组的 GPU 销毁/上传;
            // CPU 分件拆 builder 列第二批, 不在本草案冒充已省。
            val assets = BlackboardSky.buildSky(
                f.hourFloat.toDouble(), f.dayOfYear, f.absoluteDay, kind,
                BlackboardWiring.skyTier(profile.tier.name))
            if (sKey != skyKey) {
                skyKey = sKey; skyRebuilds++
                listOf(skyAsset, haloAsset).forEach { a ->
                    a?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
                }
                skyAsset = loadAsset(assets.opaque, castShadow = false, receiveShadows = false)
                haloAsset = assets.halo?.let {
                    loadAsset(it, castShadow = false, receiveShadows = false) }
            }
            if (cKey != cloudsKey) {
                cloudsKey = cKey; cloudRebuilds++
                cloudAsset?.let { scene?.removeEntities(it.entities)
                    assetLoader?.destroyAsset(it) }
                cloudAsset = loadAsset(assets.clouds, castShadow = false, receiveShadows = false)
            }
            if (pKey != precipKey) {
                precipKey = pKey; precipRebuilds++
                precipAsset?.let { scene?.removeEntities(it.entities)
                    assetLoader?.destroyAsset(it) }
                precipAsset = assets.precip?.let {
                    loadAsset(it, castShadow = false, receiveShadows = false) }
            }
        }
        val tm = e.transformManager
        fun place(asset: FilamentAsset?, y: Float, sway: Float = 0f) {
            val a = asset ?: return
            val inst = tm.getInstance(a.root)
            if (inst != 0) tm.setTransform(inst,
                GaitPose.rootMat(f.player.x + sway, y, f.player.z, 0f))
        }
        place(skyAsset, 0f); place(haloAsset, 0f)
        // 云漂移(天空线1222): 风速随天气(晴1.2/阴2.0/雨雪3.2/雾0.5 m/s),
        // 根节点x三角波往返[-120,120]; 云簇半径60..430m, 被天穹半径620包住。
        // 风速单真值取 WEATHER_TABLE(旧手写when与表雨3.4/雪1.6不一致已删);
        // 三角波往返无回绕跳变(天空线)。
        val windMs = BlackboardSky.WEATHER_TABLE.getValue(kind).windMs
        place(cloudAsset, 0f, sway = BlackboardSky.cloudSway(f.tSec, windMs))
        val visual = BlackboardSky.WEATHER_TABLE.getValue(kind)
        if (visual.precipSpeedMs > 0f) {
            val fall = (f.tSec * visual.precipSpeedMs) % 32f
            val sway = if (kind == com.wanshi.game.Weather.Kind.SNOW)
                sin(f.tSec * 0.9f) * 1.6f else 0f
            place(precipAsset, -fall, sway)
        }
    }

    /** code65: start() 当前步, 初始化抛错时 reason 明说死在哪步。 */
    @Volatile var initStep: String = "none"

    /** code66: 可选后期步失败只降级该项并登记, 不再拖死整个真3D。
     *  真机 rendererView 段含色调映射/景深/SSR/PCSS/MSAA/SSAO 等
     *  十余个可选调用, 任一在某机型抛错旧版整局回退手绘。 */
    @Volatile var initWarnings: String = ""
        private set

    private fun optionalStep(name: String, block: () -> Unit) {
        initStep = name
        if (safeMode) return
        try { block() } catch (t: Throwable) {
            val w = "$name:${t.javaClass.simpleName}:${t.message ?: ""}"
            initWarnings = if (initWarnings.isEmpty()) w else "$initWarnings;$w"
            android.util.Log.w("Wanshi3D", "optional init step degraded: $w", t)
        }
    }

    fun start() {
        if (running) return
        frameGuard.reset()
        initStep = "nativeInit"
        Filament.init(); Gltfio.init(); Utils.init()
        // Vulkan 优先（满配/高画质档）：旗舰机低开销多线程提交；创建失败回退
        // OpenGL 再回退默认后端，绝不因 Vulkan 黑屏。
        // WS-CRASH-61040E66 熔断: 10 分钟内 Surface detach >=4 次说明
        // 本机 Vulkan swapchain churn 不稳(ColorOS 后台回收形态),
        // 本次启动强制 OpenGL, 不再拿用户真机赌下一次 abort。
        val churnForceOpenGl =
            SwapChainGuard.processWide.shouldForceOpenGl(System.currentTimeMillis())
        // WS-CRASH-556DF431: 上次死在加载阶段 -> 本次降级一次
        val circuit = runCatching {
            val prefs = context.getSharedPreferences("render_guard", Context.MODE_PRIVATE)
            val prev = SceneLoadGuard.Phase.valueOf(
                prefs.getString("load_phase", "IDLE") ?: "IDLE")
            val age = System.currentTimeMillis() - prefs.getLong("load_phase_ms", 0L)
            SceneLoadGuard.circuit(prev, age)
        }.getOrElse { SceneLoadGuard.Circuit(false, false, "circuit read failed") }
        if (circuit.forceOpenGl || circuit.skipStudyOnce) {
            android.util.Log.w("Wanshi3D", "scene load circuit-breaker: ${circuit.reason}")
            skipStudyOnce = circuit.skipStudyOnce
        }
        persistPhase(SceneLoadGuard.Phase.IDLE)
        if (churnForceOpenGl) {
            android.util.Log.w("Wanshi3D",
                "swapchain churn circuit-breaker: force OpenGL detaches=" +
                    SwapChainGuard.processWide.totalDetaches)
        }
        // code67 闪退熔断标记: 创建 engine 前落盘 attempt, 干净 stop 才清。
        // native abort 无法 catch, 下次启动见标记未清即知上次死在
        // Filament 路径, Village3DScene 据此直接走 HD-2D/回退不再闪退循环。
        runCatching {
            context.getSharedPreferences("render_guard", Context.MODE_PRIVATE)
                .edit().putString("filament_attempt",
                    (backendOverride?.name ?: "auto") + ":" + System.currentTimeMillis())
                .commit()
        }
        val e = (if (backendOverride != null) {
            try { Engine.create(backendOverride) } catch (t: Throwable) {
                android.util.Log.w("Wanshi3D", "override backend create failed", t); null
            }
        } else if (profile.preferVulkan && !churnForceOpenGl && !circuit.forceOpenGl) {
            try { Engine.create(Engine.Backend.VULKAN) } catch (t: Throwable) {
                android.util.Log.w("Wanshi3D", "Vulkan create failed, fallback OpenGL", t); null
            }
        } else null) ?: try { Engine.create(Engine.Backend.OPENGL) } catch (t: Throwable) {
            Engine.create()
        }
        initStep = "engine"
        engine = e
        backendName = try { e.backend.name } catch (t: Throwable) { "?" }
        initStep = "rendererCreate"
        renderer = e.createRenderer()
        // 首帧清屏恒深墨色: 村落未入场景前呈现的帧也是深底, 不白不花。
        renderer?.setClearOptions(Renderer.ClearOptions().apply {
            clear = true
            clearColor = floatArrayOf(0.051f, 0.071f, 0.063f, 1f)
        })
        initStep = "sceneCreate"
        scene = e.createScene()
        initStep = "viewCreate"
        view = e.createView()
        initStep = "cameraCreate"
        camera = e.createCamera(EntityManager.get().create())
        view?.scene = scene
        view?.camera = camera
        view?.let { v ->
            v.isPostProcessingEnabled = true
            // 技术补齐: 显式 ACES 色调映射+色彩分级 (饱和/鲜艳/对比治灰黑),
            // 暗角+景深(HIGH/ULTRA)+屏幕空间反射(ULTRA), 见 RenderPostFx。
            // 曝光仍靠 NightLighting 预算表, 分级 exposure=1 不叠第二层。
            optionalStep("colorGrading") {
                colorGrading = RenderPostFx.buildColorGrading(e, profile.tier)
                v.setColorGrading(colorGrading)
            }
            optionalStep("vignette") { RenderPostFx.applyVignette(v) }
            optionalStep("depthOfField") { RenderPostFx.applyDepthOfField(v, profile.tier) }
            optionalStep("screenSpaceReflections") {
                RenderPostFx.applyScreenSpaceReflections(v, profile.tier)
            }
            v.antiAliasing = View.AntiAliasing.FXAA
            v.setShadowingEnabled(true)
            // 阴影按档：满配 PCSS 软阴影 / 高画质 DPCF / 其余 PCF
            // (Filament 1.65 View 只有 setShadowType 无 getter, 不能用属性赋值)
            optionalStep("shadowType") {
                v.setShadowType(when (profile.tier) {
                    QualityTier.ULTRA -> View.ShadowType.PCSS
                    QualityTier.HIGH -> View.ShadowType.DPCF
                    else -> View.ShadowType.PCF
                })
            }
            if (profile.msaaSamples > 0) optionalStep("msaa") {
                v.setMultiSampleAntiAliasingOptions(
                    View.MultiSampleAntiAliasingOptions().apply {
                        enabled = true; sampleCount = profile.msaaSamples
                    })
            }
            optionalStep("renderQuality") { v.setRenderQuality(View.RenderQuality().apply {
                hdrColorBuffer = when (profile.tier) {
                    QualityTier.ULTRA -> View.QualityLevel.ULTRA
                    QualityTier.HIGH -> View.QualityLevel.HIGH
                    QualityTier.MEDIUM -> View.QualityLevel.MEDIUM
                    QualityTier.LOW -> View.QualityLevel.LOW
                }
            }) }
            optionalStep("ssao") {
                // SSAO 单一真值 (line-light): 旧版 profile.ambientOcclusion 与
                // SSAO 表打架 (MEDIUM 表内 enabled=true 却被 profile=false 挡掉)。
                val ssao = GlobalIllumination.SSAO.first { it.tier == profile.tier.name }
                v.setAmbientOcclusionOptions(View.AmbientOcclusionOptions().apply {
                    enabled = ssao.enabled
                    radius = ssao.radiusM
                    bias = ssao.bias
                    power = ssao.power
                    intensity = ssao.intensity
                    resolution = ssao.resolution
                    bilateralThreshold = ssao.bilateralThreshold
                    quality = View.QualityLevel.valueOf(ssao.quality)
                })
            }
            if (profile.bloom) optionalStep("bloom") {
                // 默认 strength=0.1 灯晕几乎不可见; 0.3 + threshold 只让
                // emissive>1 的灯芯/窗纸进 bloom, 白天屋面不泛光。
                v.setBloomOptions(View.BloomOptions().apply {
                    enabled = true; strength = 0.16f; threshold = true
                })
            }
            // 动态分辨率：满配 minScale=1.0 原生不降；中低档允许降分辨率保帧
            optionalStep("dynamicResolution") {
                v.setDynamicResolutionOptions(View.DynamicResolutionOptions().apply {
                    enabled = profile.dynamicResMinScale < 1.0f
                    minScale = profile.dynamicResMinScale; maxScale = 1.0f
                    quality = View.QualityLevel.HIGH
                })
            }
        }
        initStep = "skyboxLights"
        skyBox = Skybox.Builder().color(0.62f, 0.74f, 0.86f, 1f).build(e)
        scene?.skybox = skyBox
        sunEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.SUN)
            .color(1f, 0.95f, 0.88f).intensity(56000f)
            .direction(-0.45f, -1f, -0.35f).castShadows(true)
            .shadowOptions(LightManager.ShadowOptions().apply {
                mapSize = profile.shadowMapSize
                shadowCascades = profile.shadowCascades
                shadowFar = profile.shadowDistanceM
                maxShadowDistance = profile.shadowDistanceM
                stable = true
                // 级联 practical 分割 + bias 随 texel (光照线, 防近处漏光/远处痤疮)
                val spec = GlobalIllumination.shadowSpec(profile.tier.name)
                if (spec.splitFractions.isNotEmpty())
                    cascadeSplitPositions = spec.splitFractions
                constantBias = spec.constantBiasM
                normalBias = spec.normalBias
                screenSpaceContactShadows =
                    profile.tier == QualityTier.ULTRA || profile.tier == QualityTier.HIGH
            })
            .build(e, sunEntity)
        scene?.addEntity(sunEntity)
        ambientEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.75f, 0.82f, 0.95f).intensity(44000f)
            .direction(0.55f, -0.45f, 0.7f).castShadows(false)
            .build(e, ambientEntity)
        scene?.addEntity(ambientEntity)
        // 月光: 冷蓝斜打, 夜里竖直面/人物轮廓靠它 (白天强度 0)
        moonEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.725f, 0.796f, 0.91f).intensity(0f)
            .direction(-0.55f, -0.75f, 0.35f)
            .castShadows(GlobalIllumination.shadowSpec(profile.tier.name).moonCastShadow)
            .shadowOptions(LightManager.ShadowOptions().apply {
                mapSize = profile.shadowMapSize / 2
                shadowCascades = 2
                shadowFar = profile.shadowDistanceM
                maxShadowDistance = profile.shadowDistanceM
                stable = true
            })
            .build(e, moonEntity)
        moonShadowOn = false // 首帧 updateLighting 按强度校准 setShadowCaster
        scene?.addEntity(moonEntity)
        // 夜光池: 灯源随村落 parts.glowSources 登记 (见 loadVillage),
        // 真点光预算按档12/8/4,近距优先+滞回,其余靠发光层/月光。
        scene?.let { sc ->
            nightLightPool = NightLightPool(
                e, sc, BlackboardWiring.nightLightBudget(profile.tier.name))
        }
        initStep = "loaders"
        materialProvider = UbershaderProvider(e)
        assetLoader = AssetLoader(e, materialProvider!!, EntityManager.get())
        resourceLoader = ResourceLoader(e)
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                destroySwapChainSafely()
                swapChain = engine?.createSwapChain(surface)
                swapGeneration++
            }
            override fun onDetachedFromSurface() {
                SwapChainGuard.processWide.onDetach(System.currentTimeMillis())
                destroySwapChainSafely()
                persistDiag(commit = true)
            }
            override fun onResized(width: Int, height: Int) {
                surfaceW = width; surfaceH = height
                view?.viewport = Viewport(0, 0, width, height)
                val aspect = width.toDouble() / height.coerceAtLeast(1)
                camera?.setProjection(ThirdPersonCamera.FOV_DEG, aspect, 0.1, profile.farPlaneM, Camera.Fov.VERTICAL)
            }
        }
        initStep = "uiHelperAttach"
        uiHelper.attachTo(surfaceView)
        // 特效图集后台预热 (每套约百万像素生成): 不堵首帧, 就绪后 syncVfx 自动上画
        Thread {
            // FORMATION 序列帧已禁喂, 不预热其图集省百万像素生成
            for (kind in VfxSequence.Kind.values())
                if (kind != VfxSequence.Kind.FORMATION)
                    runCatching { VfxSequence.atlasPng(kind) }
        }.apply { isDaemon = true; name = "vfx-atlas-prewarm" }.start()
        initStep = "done"
        running = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun stop() {
        if (!running && engine == null) return
        running = false
        // code67: 走到 stop 说明没 native 崩, 清 attempt 标记。
        runCatching {
            context.getSharedPreferences("render_guard", Context.MODE_PRIVATE)
                .edit().remove("filament_attempt").commit()
        }
        persistPhase(SceneLoadGuard.Phase.IDLE)
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        // code66: 初始化中途失败时 uiHelper 可能从未 attach, detach 抛错
        // 会中断 teardown 泄漏 engine, 毒化后续重试 (旧 engine 抢 native)。
        runCatching { uiHelper.detach() }
        val e = engine ?: return
        // WS-CRASH-61040E66: 资产/材质/engine 销毁同理不等驱动线程,
        // teardown 前排空在飞帧, 防切页 stop 与 GPU 提交竞态 abort。
        runCatching { e.flushAndWait() }
        // 完整 teardown (F6/F7 根因候选): 旧版只销毁村落/建筑/演员, 植被/
        // 天空/降水/雾资产与太阳/月亮/环境/灯笼实体、Skybox 全漏, 且先销毁
        // materialProvider 再销毁 assetLoader, 残留资产引用已销毁材质;
        // 切全屏页/旋转每次 stop 都带病 e.destroy(), native 闪退与场景
        // 消失同源。现顺序: 全部资产 -> 灯光实体 -> Skybox -> loader/
        // material -> swapChain/renderer/view/scene/camera -> engine。
        fun destroyAsset(a: FilamentAsset?) {
            a?.let { scene?.removeEntities(it.entities); assetLoader?.destroyAsset(it) }
        }
        destroyAsset(villageAsset); villageAsset = null
        vegetationAssets.forEach { destroyAsset(it) }; vegetationAssets.clear()
        for (bs in buildingStates) { destroyAsset(bs.opaque); destroyAsset(bs.faded) }
        buildingStates.clear()
        destroyStudySet()
        actorAssets.values.forEach { parts -> parts.forEach { destroyAsset(it) } }
        actorAssets.clear(); actorKeys.clear(); actorHeading.clear(); actorPose.clear(); actorGait.clear()
        skinnedActors.values.forEach { it.destroy(scene, assetLoader) }
        skinnedActors.clear(); skinnedKeys.clear(); skinnedFailed.clear(); skinnedFailFrame.clear()
        personMaleBytes = null; personFemaleBytes = null; skinnedLoadState = "none"
        beastAssets.values.forEach { parts -> parts.forEach { destroyAsset(it) } }
        beastAssets.clear(); beastKeys.clear(); beastPivots.clear(); beastHeading.clear()
        vfxSlots.values.forEach { destroyAsset(it.asset) }; vfxSlots.clear()
        particleSlots.values.forEach { destroyAsset(it.asset) }; particleSlots.clear()
        destroyAsset(skyAsset); skyAsset = null
        destroyAsset(haloAsset); haloAsset = null
        destroyAsset(cloudAsset); cloudAsset = null
        destroyAsset(precipAsset); precipAsset = null
        destroyAsset(glowAsset); glowAsset = null; glowBucket = null
        destroyAsset(shaftAsset); shaftAsset = null; shaftKey = null
        glowSources = emptyList(); prevGlowIds = emptySet()
        nightLightPool?.destroy(); nightLightPool = null
        weatherBlend = null; batchZeroAlarmed = false
        skyKey = null; cloudsKey = null; precipKey = null
        skyRebuilds = 0; cloudRebuilds = 0; precipRebuilds = 0
        villageKey = null; pendingVillage = null; frame = null
        villageQueue.clear(); villageQueueKey = null
        for (ent in listOf(sunEntity, ambientEntity, moonEntity) + lanternEntities) {
            if (ent != 0) {
                scene?.removeEntity(ent)
                e.destroyEntity(ent)
                EntityManager.get().destroy(ent)
            }
        }
        sunEntity = 0; ambientEntity = 0; moonEntity = 0; lanternEntities.clear()
        // code67: 先摘 view/scene 对 colorGrading/skybox/indirectLight 的引用,
        // 再销毁本体; 旧序在 view 仍引用时 destroyColorGrading, 半初始化
        // teardown 时 native 可能 abort (runCatching 拦不住 SIGABRT)。
        runCatching { view?.setColorGrading(null) }
        runCatching { scene?.skybox = null }
        runCatching { scene?.indirectLight = null }
        indirectLight?.let { e.destroyIndirectLight(it) }; indirectLight = null
        iblReflections?.destroy(); iblReflections = null
        lastLightHour = -1f; lastLightWeather = -1; lastIblIntensity = -1f
        lastIblSkyColor = floatArrayOf(-1f, -1f, -1f); sunShadowOn = true; moonShadowOn = false
        assetLoader?.destroy(); assetLoader = null
        resourceLoader?.destroy(); resourceLoader = null
        materialProvider?.destroyMaterials()
        materialProvider?.destroy(); materialProvider = null
        // code67: swapChain 先于 renderer 销毁; view/scene 先于
        // colorGrading/skybox 本体销毁 (引用已在上方摘除)。
        destroySwapChainSafely()
        view?.let { e.destroyView(it) }; view = null
        scene?.let { e.destroyScene(it) }; scene = null
        renderer?.let { e.destroyRenderer(it) }; renderer = null
        colorGrading?.let { e.destroyColorGrading(it) }; colorGrading = null
        skyBox?.let { e.destroySkybox(it) }; skyBox = null
        camera?.let {
            e.destroyCameraComponent(it.entity)
            EntityManager.get().destroy(it.entity)
        }; camera = null
        runCatching { e.flushAndWait() }
        e.destroy()
        engine = null
        lastBatches = 0
        RenderDrawStats.reset()
    }
}
