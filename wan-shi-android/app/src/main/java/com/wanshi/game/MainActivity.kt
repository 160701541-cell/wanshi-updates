package com.wanshi.game

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.wanshi.game.settings.GameSettings
import com.wanshi.game.settings.SettingsSources
import com.wanshi.game.render3d.FrameDiag
import com.wanshi.game.render3d.Interior
import com.wanshi.game.render3d.VillageMesh
import com.wanshi.game.audio.AudioCueCatalog
import com.wanshi.game.audio.AudioBridge
import com.wanshi.game.audio.AudioDirector
import com.wanshi.game.audio.ProceduralAudioBackend
import java.util.concurrent.Executors
import com.wanshi.game.ui.*
import com.wanshi.game.text.TextIntentParser
import com.wanshi.game.text.IntentVocab
import com.wanshi.game.text.IntentStatus
// batch4 整合：文字层存档/种子台词/机会牌快照/离线闲谈混排
import com.wanshi.game.text.TextSaveCodec
import com.wanshi.game.text.TextSaveState
import com.wanshi.game.text.SelfLedgerSnapshot
import com.wanshi.game.text.RelationLedger
// batch5 B路 ink 宿主接线（账本/变量双向/beat/存档见 text/InkHost.kt）
import com.wanshi.game.text.BladeInkStory
import com.wanshi.game.text.EngineInkLedger
import com.wanshi.game.text.InkHostBeat
import com.wanshi.game.text.InkHostConfig
import com.wanshi.game.text.InkHostController
import com.wanshi.game.text.InkSession
import com.wanshi.game.text.JournalEntrySnapshot
import com.wanshi.game.text.CardSnapshot
import com.wanshi.game.text.CardContext
import com.wanshi.game.text.TextCards
import com.wanshi.game.text.SeedCorpus
import com.wanshi.game.text.SeedLine
import com.wanshi.game.text.TextNpcReply
import com.wanshi.game.text.NpcProfile
import com.wanshi.game.text.NpcRelation
import com.wanshi.game.text.RelationLedgerSnapshot
import com.wanshi.game.text.ReplyTopic
import com.wanshi.game.text.TextNpcGen
import com.wanshi.game.text.LlmChannel
import com.wanshi.game.text.PresentNpc
import com.wanshi.game.text.NarrativeContext
import com.wanshi.game.text.NarrativeAssembler
import com.wanshi.game.text.PlayerTrack
import com.wanshi.game.text.AiNeedsUtility
import com.wanshi.game.text.NpcAiState
import com.wanshi.game.text.AiPersonality
import com.wanshi.game.blackboard.*

// batch4 整合：文字层世界种子。引擎未向宿主暴露世界种子，文字层
// （百州百国/机会牌/秘境）以此固定种子自洽生成；与引擎州国名对齐
// 待引擎暴露种子后改直读（README 残余缺口明示，不冒充已对齐）。
private const val TEXT_WORLD_SEED: Long = 20261229L

/** 隐患真状态→机会牌加权标签（阈值与天下隐患明码同源，积攒才加权）。 */
private fun textHazardTags(state: GameState): Set<String> = buildSet {
    if (state.hazardFamine >= 40) add("隐患:饥荒")
    if (state.hazardCult >= 40) add("隐患:邪教")
    if (state.hazardForest >= 40) add("隐患:山林")
    if (state.hazardWar >= 40) add("隐患:兵祸")
    if (state.hazardSectWar >= 40) add("隐患:宗门战")
    if (state.hazardCoup >= 40) add("隐患:政变")
}

/** 关系真状态→机会牌加权标签（旧怨/亲近在场才加权）。 */
private fun textRelationTags(state: GameState): Set<String> = buildSet {
    if (state.relationships.values.any { it.resentment >= 40 }) add("关系:旧怨")
    if (state.people.any {
            it.location == state.location && it.affinity >= 40 }) {
        add("关系:亲近")
    }
}

class MainActivity : ComponentActivity() {
    // T03 音频：程序化合成后端（无 res/raw 素材也能出声），生命周期随 Activity。
    private var audioDirector: AudioDirector? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 开场门禁: 窗口底恒深色, Compose/Filament 首帧前不露白底
        // (主题 windowBackground 同图, 双保险治冷启动/热更新首启白屏)。
        window.decorView.setBackgroundColor(0xFF0D1210.toInt())
        // WS-CRASH-483EB971: 捕获器必须最先装, hideSystemBars 等任何
        // 初始化崩了也要有堆栈, 不许只剩系统退出记录无从定位。
        BugReport.installCrashCapture(this) // 一键反馈：崩溃堆栈落盘，下次点反馈带码
        hideSystemBars()
        FrameDiag.init(this) // diag 验收模式: debug包+wanshi-debug diagFrame=1 才开, 默认恒关
        // 边界: 资产包损坏/清单校验失败不许启动即闪退, 降级无资产启动并留 breadcrumb。
        runCatching { AssetPack.init(assets) }
            .onFailure { BugReport.recordBreadcrumb(this, "assetpack-init-failed ${it.javaClass.simpleName}") }
        // 闪退修复 code56: scenes 含 village_night(night_ambience) 等路由层场景,
        // cues 必须传合并后的 allCues, 传 cues(15) 会在 AudioDirector init 崩 onCreate。
        // 音频是非关键子系统: 初始化失败降级无声启动, 绝不带崩主进程。
        audioDirector = runCatching {
            AudioDirector(
                cues = AudioCueCatalog.allCues,
                scenes = AudioCueCatalog.scenes,
                backend = ProceduralAudioBackend(),
                audioExecutor = Executors.newSingleThreadExecutor { r ->
                    Thread(r, "wanshi-audio").apply { isDaemon = true }
                }
            ).also { director ->
                director.attachToEvents()
                director.setScene("village_day")
                // v0.4.50: AudioBridge 此前从未 register, 音量/事件音全死线
                AudioBridge.register(director)
                val s = com.wanshi.game.settings.GameSettings.decode(
                    getSharedPreferences(
                        com.wanshi.game.settings.GameSettings.PREFS_NAME, 0)
                        .all.mapValues { it.value?.toString() })
                AudioBridge.setVolumes(s.masterVolume, s.musicVolume, s.sfxVolume)
            }
        }.onFailure {
            BugReport.recordBreadcrumb(this, "audio-init-failed ${it.javaClass.simpleName}")
        }.getOrNull()
        setContent {
            var fontScale by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableFloatStateOf(1f) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(density.density, fontScale)
            ) {
            WanshiTheme {
                // 开场层顶层盖住场景+HUD: 真进度到首帧呈现后淡入,
                // 崩溃/热更新弹窗仍在开场层之上(优先级不被盖)。
                var bootProgress by remember { mutableFloatStateOf(0.05f) }
                Box(Modifier.fillMaxSize()) {
                    WanshiApp(onBootProgress = { bootProgress = it },
                        onFontScale = { fontScale = it })
                    BootSplashOverlay(progress = bootProgress)
                    AutoUpdateHost(); CrashGate(); SaveGate()
                }
            }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        // 边界: 切后台留痕 + 音频暂停失败不许带崩主进程。
        BugReport.recordBreadcrumb(this, "app-pause")
        runCatching { audioDirector?.onPause() }
            .onFailure { BugReport.recordBreadcrumb(this, "audio-pause-failed ${it.javaClass.simpleName}") }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        BugReport.recordBreadcrumb(this, "app-resume")
        runCatching { audioDirector?.onResume() }
            .onFailure { BugReport.recordBreadcrumb(this, "audio-resume-failed ${it.javaClass.simpleName}") }
    }

    /** 低内存边界: 系统回调真接线, 按 BugReport.trimAction 释放, 防 OOM 被杀闪退。 */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        BugReport.recordBreadcrumb(this, "trim-memory ${BugReport.trimLevelLabel(level)}")
        when (BugReport.trimAction(level)) {
            BugReport.TrimAction.RELEASE_ALL -> {
                runCatching { audioDirector?.onPause() }
                // TODO(落仓合成): Filament 纹理/网格缓存全释放入口接 VillageFilamentController.releaseCaches()
            }
            BugReport.TrimAction.RELEASE_CACHES -> {
                // TODO(落仓合成): 释放可重建缓存 (纹理图集/名牌量宽缓存), 保留场景状态
            }
            BugReport.TrimAction.NONE -> Unit
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        BugReport.recordBreadcrumb(this, "low-memory")
        runCatching { audioDirector?.onPause() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** 沉浸全屏: 状态栏不再压游戏画面(真机截图判定), 边缘滑动临时唤出。 */
    private fun hideSystemBars() {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onDestroy() {
        BugReport.recordBreadcrumb(this, "app-destroy")
        runCatching { audioDirector?.close() }
        audioDirector = null
        super.onDestroy()
    }
}

private enum class AppTab(val title: String, val symbol: String) {
    LIFE("世界", "◎"),
    WORLD("地图", "▦"),
    PEOPLE("关系", "♙"),
    BAG("行囊", "▣"),
    JOURNAL("纪事", "▤"),
    CHARACTER("角色", "◈"),
    QUEST("征途", "⚑"),
    COMBAT("战斗", "⚔"),
    SETTINGS("设置", "⚙")
}

/**
 * 紧急整改C(触摸误触): HUD 触摸屏障。挂在 HUD 容器上, 在 Main pass 消费
 * 落入容器 bounds 的全部触摸事件。子按钮/摇杆/输入框在 Main pass 先于
 * 容器收到事件, 功能不受影响; 容器消费后, 下层场景 IsoScene 看到
 * isConsumed 即整段忽略该手势 —— 点按钮/摇杆/面板不再穿透触发点地移动。
 * 容器内按钮间隙也一并屏蔽。须放在容器 padding 之内侧链上靠外的位置,
 * 使屏障覆盖容器含内边距的完整 bounds。
 */
private fun Modifier.consumeHudTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent().changes.forEach { it.consume() }
        }
    }
}

/** 紧急整改B: HUD 紧凑小芯片(右侧竖排/展开面板/右下按钮共用)。 */
@Composable
private fun HudChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    warn: Boolean = false,
    big: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier
            .defaultMinSize(minWidth = HUDLayout.MIN_TOUCH_DP.dp, minHeight = HUDLayout.MIN_TOUCH_DP.dp)
            .background(
                if (selected) (if (warn) Color(0xFFE07B39) else Color(0xFFD8B878))
                else Color(0xB30D1210),
                RoundedCornerShape(9.dp)
            )
            .border(1.dp, Color(0x88D8B878), RoundedCornerShape(9.dp))
            .clickable { HudTapGuard.safeTap(label) { onClick() } }
            .semantics { contentDescription = label }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF101613) else Color(0xFFF0E6D2),
            style = if (big) MaterialTheme.typography.titleSmall
            else MaterialTheme.typography.labelSmall,
            maxLines = 1, softWrap = false
        )
    }
}

/** Token 的 ARGB Long 转 Compose Color；页面里不再散写 0xFFxxxxxx。 */
private fun HudC(argb: Long): Color = Color(argb)

/** 文字阴影：雪地/正午等亮场景下暖白字不糊进背景。 */
private val HudTextShadow = Shadow(Color.Black, blurRadius = 4f)

/**
 * 分层状态条（HUD V3）：暗槽 → 缓冲层（浅色尾段）→ 渐变填充 → 顶部高光 → 分段刻度。
 * 受击时填充立即扣减，缓冲层延迟 350ms 再收拢，一眼看出"刚掉了多少"。
 */
@Composable
private fun HudBar(
    frac: Float, bufferFrac: Float, colorA: Color, colorB: Color,
    widthDp: Int, fillAlpha: Float = 1f
) {
    val f = HudTapGuard.sanitizeFraction(frac)
    Box(Modifier.width(widthDp.dp).height(6.dp)
        .clip(RoundedCornerShape(2.dp))
        .background(HudC(HudTokens.INK_SLOT))) {
        Box(Modifier.fillMaxWidth(HudTapGuard.sanitizeFraction(bufferFrac)).height(6.dp)
            .background(HudC(HudTokens.HP_BUFFER)))
        Box(Modifier.fillMaxWidth(f).height(6.dp).alpha(fillAlpha)
            .background(Brush.horizontalGradient(listOf(colorA, colorB))))
        Box(Modifier.fillMaxWidth(f).height(1.5.dp).alpha(fillAlpha)
            .background(HudC(HudTokens.HIGHLIGHT_GOLD)))
        for (i in 1 until HudTokens.HP_SEGMENTS) Box(Modifier
            .offset(x = (widthDp * i / HudTokens.HP_SEGMENTS.toFloat()).dp - 0.5f.dp)
            .width(1.dp).height(6.dp)
            .background(HudC(HudTokens.INK_SLOT)))
    }
}

/**
 * HUD V2 固定槽位按钮：位置/尺寸由 HudLayoutV2.layout() 的矩形决定，
 * 这里只负责按下缩放 + 金边 + 震动 + 无障碍描述，禁止页面再散写 offset。
 * dim=true（如半空中的跃）时整体降透明，表示"现在点了也没用"。
 */
@Composable
private fun HudSlotButton(
    label: String, modifier: Modifier, color: Color, description: String,
    large: Boolean, dim: Boolean = false, onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .scale(if (pressed) HudTokens.PRESS_SCALE else 1f)
            .alpha(if (dim) 0.6f else 1f)
            .clip(CircleShape)
            .semantics { contentDescription = description }
            .background(if (pressed) HudC(HudTokens.PRESSED_FILL) else color)
            .border(if (pressed) 2.dp else 1.dp,
                if (pressed) HudC(HudTokens.TEXT_MAIN) else HudC(HudTokens.BORDER_GOLD),
                CircleShape)
            .clickable(interactionSource = interaction, indication = null) {
                if (com.wanshi.game.settings.SettingsSources.haptics)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                HudTapGuard.safeTap(description) { onClick() }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (pressed) HudC(HudTokens.PRESSED_TEXT) else HudC(HudTokens.TEXT_MAIN),
            style = if (large) MaterialTheme.typography.titleMedium
            else MaterialTheme.typography.titleSmall)
    }
}


@Composable
private fun WanshiApp(onBootProgress: (Float) -> Unit = {}, onFontScale: (Float) -> Unit = {}) {
    val context = LocalContext.current
    // hud A段 cleanHud 验收模式: 仅启动 extra 开启, 不改 GameSettings 铁律默认开。
    val cleanHud = remember { (context as? ComponentActivity)?.intent?.getBooleanExtra("wanshi_clean_hud", false) ?: false }
    val screenWDp = LocalConfiguration.current.screenWidthDp.toFloat()
    val screenHDp = LocalConfiguration.current.screenHeightDp.toFloat()
    val prefs = remember { context.getSharedPreferences("wanshi-save-v2", 0) }
    // Save format, migration and corruption handling live in SaveCodec
    // (pure Kotlin, JVM-tested). This UI layer only moves strings between
    // SharedPreferences and the codec, and preserves unknown fields from
    // newer save versions so they are not dropped on the next save.
    val backupPrefs = remember {
        context.getSharedPreferences("wanshi-save-backup", 0)
    }
    val loadedSave = remember {
        val primary = SaveCodec.decode(prefs.all.mapValues { it.value?.toString() })
        // 主体存档稳定：主档校验失败时回退备份槽（MASTER_PLAN §4）。
        // 只认 checksum 触发回退：旧档缺键走默认、不回退不弹窗。
        val backup = if (primary.warnings.any { it.contains("checksum") } &&
            backupPrefs.contains("saveInitialized")) {
            SaveCodec.decode(backupPrefs.all.mapValues { it.value?.toString() })
                .takeIf { it.warnings.none { w -> w.contains("checksum") } }
        } else null
        // WS-SAVE 唯一生产者接线：坏档证据须在随后自动存档覆盖主档前
        // 同步落盘（recordSaveWarning 内 commit）；缺键旧档不触发。
        BugReport.recordSaveWarning(
            context, primary.warnings, primary.sourceVersion, backup != null)
        backup ?: primary
    }
    val state = remember { loadedSave.state }
    // batch2b: var 而非 val——清档时须一并丢弃旧档未知字段, 防新人生存档混入旧字段。
    var preservedSaveFields by remember { mutableStateOf(loadedSave.unknownFields) }
    // batch4 整合 TextSave 读：主档文字块校验坏回退备份文字块（头注释顺序）；
    // 老档无 text.* 键=空文字状态，引擎人生不丢。warnings 同通道留痕。
    val loadedTextSave = remember {
        val result = TextSaveCodec.decodeWithBackup(
            prefs.all.mapValues { it.value?.toString() },
            backupPrefs.all.mapValues { it.value?.toString() })
        if (result.warnings.isNotEmpty()) {
            BugReport.recordSaveWarning(
                context, result.warnings, result.sourceVersion, result.usedBackup)
        }
        result
    }
    var textSaveState by remember { mutableStateOf(loadedTextSave.state) }
    // batch4 整合 940 台词种子：assets/ink/dialogue-seeds.tsv 真加载注入
    // 离线闲谈混排；加载失败/条数不符留面包屑并空注入（不假装已注入）。
    val seedLines: List<SeedLine> = remember {
        val parsed = runCatching {
            context.assets.open(SeedCorpus.ASSET_PATH).bufferedReader()
                .use { SeedCorpus.parseTsv(it.readText()) }
        }.getOrNull()
        if (parsed == null || parsed.lines.size != SeedCorpus.EXPECTED_COUNT) {
            BugReport.recordBreadcrumb(context,
                "seed-corpus-load lines=" + (parsed?.lines?.size ?: -1) +
                    " expected=" + SeedCorpus.EXPECTED_COUNT)
        }
        parsed?.lines ?: emptyList()
    }
    // batch4 整合 对话页状态：最近交谈对象+对话流（引擎结算结果原文入流）
    var dialogueNpcName by remember { mutableStateOf("") }
    var dialogueLinesState by remember {
        mutableStateOf<List<TextDialogueLine>>(emptyList()) }

    // batch5 B路 ink 启动加载：assets/ink/main.ink.json（inklecate 编译
    // 产物）-> BladeInkStory + InkSession(EngineInkLedger 真账本)。
    // 分片缺失/JSON 损坏/构造异常一律不崩：控制器 session=null +
    // loadError 明示，叙事回落手搓层且来源标注（InkFallback 口径）。
    val inkStoryJson: String? = remember {
        runCatching {
            context.assets.open(InkHostConfig.ASSET_PATH)
                .bufferedReader().use { it.readText() }
        }.getOrNull()
    }
    var inkLedgerDirty by remember { mutableStateOf(false) }
    fun makeInkController(): InkHostController {
        val json = inkStoryJson
            ?: return InkHostController(
                null, null, InkHostConfig.ASSET_PATH + " 缺失")
        return try {
            val ledger = EngineInkLedger(state) { inkLedgerDirty = true }
            InkHostController(
                InkSession(BladeInkStory(json), ledger), ledger)
        } catch (e: Exception) {
            InkHostController(null, null,
                "构造异常 " + e.javaClass.simpleName + ": " + e.message)
        }
    }
    var inkController by remember { mutableStateOf(makeInkController()) }
    var inkBeat by remember { mutableStateOf<InkHostBeat?>(null) }
    var inkBeatLocation by remember { mutableStateOf<String?>(null) }
    // 启动恢复 ink state（老档无 ink 字段=新故事；版本对不上/损坏
    // 丢弃重开并留痕，见 InkHostController.restoreState）。
    val inkRestoreNote = remember {
        inkController.restoreState(
            loadedTextSave.state.inkStoryId,
            loadedTextSave.state.inkStateJson)
    }
    LaunchedEffect(Unit) {
        if (!inkController.isReady) {
            BugReport.recordBreadcrumb(context,
                "ink-unavailable " + inkController.loadError)
        } else {
            BugReport.recordBreadcrumb(context,
                "ink-ready externals=" + inkController.boundExternalCount)
        }
        if (inkRestoreNote != null) {
            BugReport.recordBreadcrumb(context,
                "ink-restore " + inkRestoreNote)
        }
    }

    var revision by remember { mutableIntStateOf(0) }
    var selectedTab by remember { mutableStateOf(AppTab.LIFE) }
    var action by remember { mutableStateOf("") }
    var latestResult by remember { mutableStateOf("左摇杆走动，右拖转镜头，双指缩放，点目标自动寻路，点人交谈。") } // v0.4.2 开局引导
    // batch2b 结果反馈: 展开看全文/手动关闭; 新结果到达自动重置展开与关闭态。
    var resultExpanded by remember { mutableStateOf(false) }
    var resultDismissedText by remember { mutableStateOf<String?>(null) }
    // batch2b 清档墓碑: 清档后本次运行内 save()/persistStudy() 全成 no-op,
    // ON_PAUSE/时钟/行动自动存档不得把内存旧人生写回复活; 显式开新人生才解除。
    var suppressSave by remember { mutableStateOf(false) }
    // HUD V3: 半空/冷却/起落这类短提示 1.8 秒自动淡出；战斗结算、对话、
    // 任务等需要读完的结果文字常驻，直到被下一条替换。
    // batch2b: 长结果未展开时 15 秒自动消退(展开阅读中不消退), 防横幅长期占屏;
    // 纪事里 minutesSpent>0 的结算仍可回看。
    // 新结果到达才重置关闭/展开态(与自动消退 effect 分开, 防关闭时改
    // resultExpanded 触发重置把刚关的横幅又放出来)。
    LaunchedEffect(latestResult) {
        resultDismissedText = null
        resultExpanded = false
    }
    LaunchedEffect(latestResult, resultExpanded) {
        if (latestResult.isEmpty()) return@LaunchedEffect
        if (HudTokens.isTransientHint(latestResult)) {
            delay(HudTokens.TRANSIENT_HINT_MS)
            latestResult = ""
        } else if (!resultExpanded) {
            delay(15_000L)
            latestResult = ""
        }
    }
    // 批1a 点击隔离回显：捕获即中文回显+面包屑（bug码已含面包屑，BugReport 组装处），隔离不回显禁止
    DisposableEffect(Unit) {
        HudTapGuard.registerErrorSink { label, err ->
            BugReport.recordBreadcrumb(context, "tap-isolated:$label:$err")
            latestResult = "「$label」这一下没做成，已记录，可复制bug码"
            revision++
        }
        onDispose { HudTapGuard.registerErrorSink(null) }
    }
    var showNewLifeDialog by remember { mutableStateOf(false) }
    var showLifeDetail by remember { mutableStateOf(false) }
    var showFreeInput by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showControlPanel by remember { mutableStateOf(false) } // 紧急整改B: 视角/旋转/起飞默认折叠
    var showActionTray by remember { mutableStateOf(false) }
    var debugExpanded by remember { mutableStateOf(false) } // 调试条默认收起一行小字,点按展开 // UI重构: 修炼/休息收进行止展开, 探索不常驻
    // Android 16 预测返回: targetSdk36 起 onBackPressed/KEYCODE_BACK 不再派发,
    // 必须经 OnBackPressedDispatcher(Compose BackHandler)接管, 系统给预测动画。
    // 优先级: 关面板/菜单/详情 -> 回世界页 -> 不拦截(系统预测返回退出)。
    BackHandler(enabled = showControlPanel || showMoreMenu || showFreeInput ||
        showLifeDetail || showNewLifeDialog || selectedTab != AppTab.LIFE) {
        when {
            showControlPanel -> showControlPanel = false
            showMoreMenu -> showMoreMenu = false
            showFreeInput -> showFreeInput = false
            showNewLifeDialog -> showNewLifeDialog = false
            showLifeDetail -> showLifeDetail = false
            selectedTab != AppTab.LIFE -> selectedTab = AppTab.LIFE
        }
    }
    var lastHudToggleMs by remember { mutableLongStateOf(0L) } // 面板/菜单刚打开时场景 tap 不许误关
    var highlightCrowdSeed by remember { mutableStateOf<Int?>(null) }
    // GPT审查整改: 上下文动作系统状态——选中目标/跳跃物理/冷却/沉浸/按键缩放。
    val loopSnapshot = remember {
        VillageLoop.decode(prefs.all.mapValues { it.value?.toString() })
    }
    var selectedTargetName by remember { mutableStateOf(loopSnapshot?.selectedTarget) }
    var selectedDistM by remember { mutableStateOf<Float?>(null) }
    // 可交互书房 (StudySet): 状态存 prefs 独立键, 不动 GameState 参数表
    var studyState by remember {
        mutableStateOf(StudySet.decode(prefs.getString("studySetV1", null)))
    }
    var studyDistM by remember { mutableStateOf<Float?>(null) }
    var studyCycle by remember { mutableIntStateOf(0) }
    var studyDrawerIdx by remember { mutableIntStateOf(0) }
    var studyTilt by remember { mutableFloatStateOf(0f) }
    var studyTick by remember { mutableIntStateOf(0) }
    var studyAnimKey by remember { mutableIntStateOf(0) }
    fun persistStudy() {
        if (suppressSave) return // batch2b 清档后不许把书房状态写回已清 prefs
        prefs.edit().putString("studySetV1", StudySet.encode(studyState)).apply()
    }
    // 抽屉滑动/茶壶倾倒动画: 触发后 0.6s 内逐帧推进状态并刷新快照
    LaunchedEffect(studyAnimKey) {
        if (studyAnimKey == 0) return@LaunchedEffect
        repeat(12) {
            delay(50)
            StudySet.tickDrawers(studyState, 0.05f)
            studyTick++
        }
        studyTilt = 0f
        persistStudy()
    }
    // batch2b: 删除本地假气血 targetHp/targetHpByName(恒90起、只在内存扣、
    // 不进引擎不进存档); 攻击改走引擎「搏斗」结算, 气血只认引擎文案。
    var jumpState by remember { mutableStateOf(PlayerController.JumpState()) }
    var lastAttackMs by remember { mutableLongStateOf(0L) }
    var lastInteractMs by remember { mutableLongStateOf(0L) }
    var lastJumpMs by remember { mutableLongStateOf(0L) }
    var lastActionMs by remember { mutableLongStateOf(0L) } // 修炼/休息防狂点刷冷却
    var immersiveHud by remember { mutableStateOf(false) }
    var hudButtonScale by remember { mutableFloatStateOf(
        HUDLayout.clampButtonScale(prefs.getFloat("hudButtonScale", 1f))) }
    var hudOpacity by remember { mutableFloatStateOf(
        HUDLayout.clampOpacity(prefs.getFloat("hudOpacity", 1f))) }
    // 玩家小人实体化：指令驱动移动/劳作/交谈/战斗演出。
    var playerPerf by remember { mutableStateOf<PlayerPerformance.Performance?>(null) }
    var playerPerfStartMs by remember { mutableStateOf(0L) }
    var playerX by remember { mutableFloatStateOf(loopSnapshot?.playerX ?: 0.46f) }
    var walkTargetX by remember { mutableStateOf<Float?>(null) }
    var walkTargetY by remember { mutableStateOf<Float?>(null) }
    var playerY by remember { mutableFloatStateOf(loopSnapshot?.playerY ?: 0.86f) }
    var joyDx by remember { mutableFloatStateOf(0f) } // 归一化-1..1(浮动摇杆)
    var joyDy by remember { mutableFloatStateOf(0f) }
    var joyActive by remember { mutableStateOf(false) }
    var joyOriginX by remember { mutableFloatStateOf(76f) } // dp,相对摇杆区左下
    var joyOriginY by remember { mutableFloatStateOf(76f) }
    // v0.4.1 寻路+速度：点地 A* 路径、摇杆步态、地表系数（策划 getspeedmodel）
    var pathRoute by remember { mutableStateOf<PathSpeed.Route?>(null) }
    var pathDistM by remember { mutableFloatStateOf(0f) }
    // RouteFollower 真接线: 前瞻/减速/卡住(STUCK)重寻路状态机, pathRoute/
    // pathDistM 只作路径线绘制与余程显示镜像; 终点留存供 STUCK 时重规划。
    var pathFollower by remember {
        mutableStateOf<VillageWalk.RouteFollower?>(null) }
    var pathDestX by remember { mutableStateOf<Float?>(null) }
    var pathDestY by remember { mutableStateOf<Float?>(null) }
    var pathRepaths by remember { mutableIntStateOf(0) }
    var moveSpeedMs by remember { mutableFloatStateOf(0f) }
    var moveLabel by remember { mutableStateOf("") }
    var idleRegenAccum by remember { mutableFloatStateOf(0f) } // 站立恢复计时
    var playerFacingState by remember { mutableFloatStateOf(1f) }
    // 相机/飞行。时间流速统一固定(2026-12-18用户拍板):无倍速档,
    // 世界时钟现实5分钟=游戏1天(WorldClock唯一常量),场景动画真实时间。
    var sceneTimeSec by remember { mutableFloatStateOf(0f) }
    var camZoom by remember { mutableFloatStateOf(loopSnapshot?.camZoom ?: 1f) }
    var camPanX by remember { mutableFloatStateOf(0f) }
    var camPanY by remember { mutableFloatStateOf(0f) }
    var camAzimuth by remember { mutableFloatStateOf(loopSnapshot?.camAzimuth ?: 0f) }
    var camPitch by remember { mutableFloatStateOf(loopSnapshot?.camPitch ?: 0.38f) }
    // diag 恢复值定格 (整局不变, 与 19-relaunch 对照验俯瞰档带回)
    val restoredPitch = loopSnapshot?.camPitch ?: 0.38f
    val restoredZoom = loopSnapshot?.camZoom ?: 1f
    val restoredAz = loopSnapshot?.camAzimuth ?: 0f
    val restoreSource = if (loopSnapshot != null) "snapshot" else "default"
    var playerAltM by remember { mutableFloatStateOf(0f) }
    var flying by remember { mutableStateOf(false) }
    // 紧急整改C: 起飞二次确认(首点武装3秒, 再点才起飞)+切换防抖, 防面板误触起飞。
    var flightArmed by remember { mutableStateOf(false) }
    var lastFlightToggleMs by remember { mutableStateOf(0L) }
    var newLifeMode by remember { mutableStateOf("single") }
    // 转世入世路径选择（死亡弹窗）：投胎/夺舍/身穿/新开局。
    var rebirthPathChoice by remember { mutableStateOf("soul_rebirth") }
    var drawnTalents by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedPacks by remember { mutableStateOf<List<String>>(emptyList()) }
    var apiConfig by remember { mutableStateOf(NpcApiSettings.loadConfig(context)) }
    var gameSettings by remember {
        mutableStateOf(
            GameSettings.decode(
                context.getSharedPreferences(GameSettings.PREFS_NAME, 0)
                    .all.mapValues { it.value?.toString() }
            )
        )
    }
    // 屏幕反馈检测状态（触摸点/分区/触→帧延迟），观察器与覆盖层共用。
    val touchFeedbackHolder = remember { TouchFeedbackHolder() }
    var showInteractMenu by remember { mutableStateOf(false) }
    LaunchedEffect(gameSettings) {
        onFontScale(gameSettings.fontScale)
        AudioBridge.setVolumes(gameSettings.masterVolume,
            gameSettings.musicVolume, gameSettings.sfxVolume)
        com.wanshi.game.settings.SettingsSources.haptics = gameSettings.hapticsEnabled
    }
    // batch3 文字版主线: 开关状态以 gameSettings.textModeEnabled 为唯一
    // 真源 (默认开=文字主屏, 老存档亦然; HD-2D 保留可切回),
    // 切换/改字号详略自动推进统一经此落盘, 重启保留。
    fun persistGameSettings(updated: GameSettings) {
        gameSettings = updated
        val editor = context.getSharedPreferences(GameSettings.PREFS_NAME, 0).edit()
        updated.encode().forEach { (k, v) -> editor.putString(k, v) }
        editor.apply()
    }
    // batch5 用户拍板：文字游戏竖屏。文字模式锁 portrait，HD-2D 才
    // landscape；切换即时生效（Android 16 大屏可能忽略，手机竖屏为准）。
    LaunchedEffect(gameSettings.textModeEnabled) {
        (context as? ComponentActivity)?.requestedOrientation =
            if (gameSettings.textModeEnabled) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
    }
    var lastApiRequestMs by remember { mutableStateOf(0L) }
    val appScope = rememberCoroutineScope()

    fun save() {
        // batch2b 清档墓碑: 清档后 ON_PAUSE/时钟跨日/任意行动的自动存档全拦截,
        // 否则内存里旧人生立刻写回主档+备份槽, 清档等于没清(审计 F2)。
        if (suppressSave) return
        // 写主档前把上一份可用存档轮转到备份槽，损坏可回退。
        // 守卫(save-land-1222): 当前主档 checksum 已坏时禁止轮转,
        // 否则唯一好备份被坏档覆盖, 回退形同虚设。
        if (SaveGuard.shouldRotateBackup(
                prefs.all.mapValues { it.value?.toString() })) {
            val backupEditor = backupPrefs.edit().clear()
            for ((key, value) in prefs.all) {
                when (value) {
                    is Int -> backupEditor.putInt(key, value)
                    is Long -> backupEditor.putLong(key, value)
                    is Float -> backupEditor.putFloat(key, value)
                    is Boolean -> backupEditor.putBoolean(key, value)
                    is String -> backupEditor.putString(key, value)
                }
            }
            // 备份先 commit 落盘再写主档: 进程被杀时至少一份完整。
            backupEditor.commit()
        }
        val editor = prefs.edit()
        for ((key, value) in preservedSaveFields) editor.putString(key, value)
        for ((key, value) in VillageLoop.Snapshot(
            playerX, playerY, camZoom, camAzimuth, camPitch, selectedTargetName).encode())
            editor.putString(key, value)
        for ((key, value) in SaveCodec.encode(state)) {
            if (key == "schemaVersion") editor.putInt(key, value.toIntOrNull() ?: 0)
            else editor.putString(key, value)
        }
        // batch4 整合 TextSave 写：preservedSaveFields 先写、此处后写覆盖
        // 旧 text.*（顺序不可反，见 TextSave.kt 头注释）。快照从引擎真值
        // 现组：自身账（伤势引擎0..3级映射文字账0..100，2级=80触发养伤
        // 判定与A路惩罚口径一致）/关系三值/纪事/当前时辰机会牌手牌
        // （同种子同情境复现，防读档刷牌）；ink state/内容包版本/未知
        // text.* 键原样保留往返。
        val todayForSave = Relationships.absoluteDay(state)
        val handForSave = runCatching {
            val seasonForSave = when (Seasons.of(state).season) {
                Seasons.Season.SPRING -> "春"
                Seasons.Season.SUMMER -> "夏"
                Seasons.Season.AUTUMN -> "秋"
                Seasons.Season.WINTER -> "冬"
            }
            TextCards.draw(
                CardContext(
                    location = state.location, hour = state.hour,
                    weather = Weather.of(state).label, season = seasonForSave,
                    hazardTags = textHazardTags(state),
                    relationTags = textRelationTags(state),
                    day = todayForSave.toInt()),
                TextCards.seedFor(TEXT_WORLD_SEED, todayForSave.toInt(),
                    state.hour, state.location))
        }.getOrNull()
        // batch5 B路 ink 存档：session 在场写当前 state；分片缺失时
        // 保留存档旧 ink state 不清（分片回来可续，不静默丢进度）。
        val inkSave = inkController.saveState()
        val textSnapshot = textSaveState.copy(
            inkStoryId = inkSave?.first ?: textSaveState.inkStoryId,
            inkStateJson = inkSave?.second ?: textSaveState.inkStateJson,
            hand = handForSave?.map { card ->
                CardSnapshot(card.template.id, card.template.title,
                    card.weight, card.matchedTags)
            } ?: textSaveState.hand,
            handSeed = TextCards.seedFor(TEXT_WORLD_SEED,
                todayForSave.toInt(), state.hour, state.location),
            handDay = todayForSave.toInt(),
            handHour = state.hour,
            handLocation = state.location,
            selfLedger = SelfLedgerSnapshot(
                karma = state.karmicDebt.coerceIn(0, 100),
                notoriety = state.notoriety.coerceIn(0, 100),
                injury = (state.injuryLevel * 40).coerceIn(0, 100),
                wanted = state.captiveUntilDay >= todayForSave),
            relations = state.people.map { person ->
                RelationLedgerSnapshot(
                    npcName = person.name,
                    favor = (state.relationships[person.id]?.closeness
                        ?: person.affinity).coerceIn(-100, 100),
                    grudge = (state.relationships[person.id]?.resentment ?: 0)
                        .coerceIn(0, 100),
                    trust = (state.relationships[person.id]?.trust ?: 0)
                        .coerceIn(0, 100))
            },
            journal = state.journal.take(200).map { entry ->
                JournalEntrySnapshot(todayForSave.toInt(), state.hour, "纪事", entry)
            })
        for ((key, value) in TextSaveCodec.encode(textSnapshot)) {
            editor.putString(key, value)
        }
        if (textSnapshot != textSaveState) textSaveState = textSnapshot
        editor.commit()
    }

    // 切后台/锁屏自动存档: 位置镜头任务进度不丢。
    val lifecycleOwner = remember { context as? androidx.activity.ComponentActivity }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) save()
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    // P5.1 world clock: sync offline elapsed time once on entry, then
    // keep the world moving while foregrounded (real 5 min = 1 game day).
    LaunchedEffect(Unit) {
        val result = WorldClock.sync(state, System.currentTimeMillis())
        if (result.message.isNotEmpty()) latestResult = result.message
        // 入口结算：旧档体力0/气血0进游戏即晕倒或死亡，不挂状态。
        WorldEngine.entrySettlement(state)?.let { latestResult = it }
        save()
        revision++
        while (true) {
            // 固定流速小步同步:1秒约4.8游戏分钟,时辰连续走,
            // 禁止旧版30秒一跳(一次跳2.4游戏小时,昼夜/气泡全错位)。
            delay(WorldClock.SYNC_INTERVAL_MS)
            val minuteBefore = WorldClock.currentGameMinutes(state)
            val tick = WorldClock.sync(state, System.currentTimeMillis())
            val entry = WorldEngine.entrySettlement(state)
            if (entry != null) latestResult = entry
            if (entry != null || tick.message.isNotEmpty() ||
                WorldClock.currentGameMinutes(state) != minuteBefore) {
                if (entry != null || tick.advancedDays > 0) save()
                revision++
            }
        }
    }

    // 紧急整改C: 起飞武装超时自动解除; 收起控制面板也解除武装。
    LaunchedEffect(flightArmed) {
        if (flightArmed) { delay(3_000L); flightArmed = false }
    }
    LaunchedEffect(showControlPanel) {
        if (!showControlPanel) flightArmed = false
    }

    // 移动循环：摇杆（步态×地表系数）优先打断寻路；点地沿 A* 路径走。
    LaunchedEffect(Unit) {
        var lastMs = System.currentTimeMillis()
        var sceneAcc = 0f; var scenePublished = 0f
        var velX = 0f; var velZ = 0f // 当前速度(m/s,渲染世界坐标),平滑积分
        val velocityController = VelocityController() // 黑板组4速度积分器:dt钳制+子步防瞬移
        var prevPlayerX = Float.NaN; var prevPlayerY = Float.NaN // 真位移测速(STUCK)
        // planWalk 无路失败冷却 1500ms (village 线唯一保留件, key 量化到 2m 格防目标抖动 churn)
        var planFailKey = ""; var planFailUntilMs = 0L
        while (true) {
            delay(16L)
            val now = System.currentTimeMillis()
            val rawDt = ((now - lastMs) / 1000f).coerceIn(0f, 0.05f); lastMs = now
            // 帧率上限真接线: 只节流场景/NPC动画时间发布, 移动积分仍真实dt不卡手
            sceneAcc += rawDt
            val cap = gameSettings.frameCap
            if (cap <= 0 || sceneAcc - scenePublished >= 1f / cap) {
                sceneTimeSec = sceneAcc; scenePublished = sceneAcc
            }
            val dt = rawDt // 摇杆移动用真实时间, 世界倍速不放大步速(防瞬移感)
            // 飞行高度渐变（起飞-巡航-降落）
            val targetAlt = if (flying) 18f else 0f
            if (playerAltM != targetAlt) {
                val step = 6f * rawDt
                playerAltM = if (targetAlt > playerAltM)
                    minOf(targetAlt, playerAltM + step) else maxOf(targetAlt, playerAltM - step)
            }
            if (!jumpState.grounded) jumpState = PlayerController.stepJump(jumpState, rawDt)
            // B3 input接线: 切页/全屏UI/死亡残速清零。旧版只 moveSpeedMs=0 continue,
            // velX/velZ 与 joy 原样保留, 回LIFE无按键续走=漂移。
            if (MoveLoopGuard.shouldZeroVelocity(
                    selectedTab == AppTab.LIFE, showLifeDetail, state.dead)) {
                velX = 0f; velZ = 0f; joyDx = 0f; joyDy = 0f; joyActive = false
                moveSpeedMs = 0f; continue
            }
            val seed = (WorldGen.worldSeed(state.name + state.lifeNumber) xor
                state.location.hashCode()).let { ((it % 100000) + 100000) % 100000 + 1 }
            val winter = Seasons.of(state).season == Seasons.Season.WINTER ||
                Weather.of(state) == Weather.Kind.SNOW
            val wx = 1.4 + playerX * 33.0; val wy = 3.8 + (playerY - 0.58) * 57.0
            val terrain = PathSpeed.terrainAt(seed, wx, wy, winter)
            val joyMag = kotlin.math.sqrt(joyDx * joyDx + joyDy * joyDy)
            // 统一速度模型:摇杆/走位/寻路只给目标速度,实际速度经
            // Controls.smoothVelocity 按真实时间加减速后连续积分。
            // 禁止直赋坐标、离散步态跳速、寻路时间压缩——按键瞬移三根源。
            var targetVelX = 0f; var targetVelZ = 0f
            var label = ""
            if (joyMag > 0.01f) {
                pathRoute = null; pathFollower = null
                pathDestX = null; pathDestY = null
                walkTargetX = null; walkTargetY = null
                val speed = PathSpeed.speedForStick(joyMag.toDouble(), terrain).toFloat()
                val (vx, vz) = PlayerController.worldMoveDir(joyDx, joyDy, camAzimuth)
                val vl = kotlin.math.sqrt(vx * vx + vz * vz)
                if (vl > 0.001f) { targetVelX = vx / vl * speed; targetVelZ = vz / vl * speed }
                label = terrain.label + " · " + PathSpeed.gaitForStick(joyMag.toDouble()).label +
                    " " + String.format("%.1f", speed) + "m/s"
            } else if (walkTargetX != null && walkTargetY != null) {
                // 施工线12: 行动走位先规划 A* 路径再跟随, 不再直线穿建筑;
                // 无路才退回直线 (终点吸附门口由 nearestFree 保证通常有路)。
                val failKey = "$seed/$winter/" +
                    "${kotlin.math.floor(walkTargetX!! * 75f).toInt()}/" +
                    "${kotlin.math.floor(walkTargetY!! * 63f).toInt()}" // 2m 格量化
                val cooling = now < planFailUntilMs && failKey == planFailKey
                val f = if (cooling) null
                    else VillageWalk.planWalk(seed, winter, playerX, playerY,
                        walkTargetX!!, walkTargetY!!).also {
                        if (it == null) { planFailKey = failKey; planFailUntilMs = now + 1500L }
                    }
                if (f != null) {
                    pathRoute = f.route; pathDistM = 0f; pathFollower = f
                    pathDestX = walkTargetX; pathDestY = walkTargetY; pathRepaths = 0
                    walkTargetX = null; walkTargetY = null
                } else if (cooling) {
                    // 冷却期内仍无路: 放弃该目标停下, 不走无 follower 的直线分支
                    // 顶墙无限蹭 (该分支无卡住检测); 玩家可重新点地。
                    walkTargetX = null; walkTargetY = null; label = "那里走不通"
                } else {
                    val dxM = (walkTargetX!! - playerX) * 150f
                    val dzM = (walkTargetY!! - playerY) * 126f
                    val dist = kotlin.math.sqrt(dxM * dxM + dzM * dzM)
                    if (dist < 0.35f) { walkTargetX = null; walkTargetY = null }
                    else {
                        val speed = minOf(3.4f, dist * 1.8f).coerceAtLeast(0.4f)
                        targetVelX = dxM / dist * speed; targetVelZ = dzM / dist * speed
                    }
                }
            } else if (pathRoute != null) {
                val route = pathRoute!!
                // 前瞻 1.2m 防转弯摆动, 余程<3m 减速: 统一走 RouteFollower
                // (旧代码只借 LOOKAHEAD_M 常量手算, STUCK 状态机从未推进)。
                val follower = pathFollower
                val speed = follower?.targetSpeedMs(terrain)
                    ?: PathSpeed.speedMs(PathSpeed.Gait.HURRY, terrain).toFloat()
                val (tx, ty) = follower?.lookaheadNorm() ?: run {
                    val (px2, py2) = PathSpeed.pointAt(route,
                        minOf(route.lengthM,
                            pathDistM.toDouble() + VillageWalk.RouteFollower.LOOKAHEAD_M))
                    ((px2 - 1.4) / 33.0).toFloat() to
                        (0.58 + (py2 - 3.8) / 57.0).toFloat()
                }
                val dxM = (tx - playerX) * 150f
                val dzM = (ty - playerY) * 126f
                val dist = kotlin.math.sqrt(dxM * dxM + dzM * dzM)
                if (pathDistM >= route.lengthM.toFloat() && dist < 1.2f) {
                    pathRoute = null; pathFollower = null
                    pathDestX = null; pathDestY = null
                } else if (dist > 0.05f) {
                    targetVelX = dxM / dist * speed; targetVelZ = dzM / dist * speed
                    label = terrain.label + " · 疾走 · 余" +
                        (route.lengthM - pathDistM).toInt().coerceAtLeast(0) + "m"
                }
            }
            // 黑板组4接线: 目标速度经 VelocityController 限加速度积分,
            // 卡帧dt钳0.05s+120Hz子步,按键不瞬移/不漂移。
            velocityController.vel = BbVec2(velX, velZ)
            // B3 input接线: 用子步积分返回的真实位移(m) stepM 喂飞行/slideMove,
            // 不再帧末速度矩形积分 vel*dt (加速段多走, 卡帧窜动)。里程口径:
            // L28 follower/dispSpeedMs 已按滑后真实位移推进, delta2 的
            // stepM.mag 同口径被其 supersede (更严: 含撞墙/钳边), 不再叠加。
            val stepM = velocityController.step(BbVec2(targetVelX, targetVelZ), dt)
            velX = velocityController.vel.x; velZ = velocityController.vel.y
            val actualSpeed = kotlin.math.sqrt(velX * velX + velZ * velZ)
            var dispSpeedMs = 0f // 真位移速度: 步态/STUCK 共用, 顶墙不踏步
            if (actualSpeed > 0.001f) {
                // 碰撞滑动 (path 线唯一保留件) 必须在 dispSpeed 测速之前:
                // 先滑后量, 量到的才是撞墙后的真实位移。飞行/高空放行。
                if (flying || playerAltM > 1f) {
                    playerX = (playerX + stepM.x / 150f).coerceIn(-3f, 4f)
                    playerY = (playerY + stepM.y / 126f).coerceIn(-1f, 2.5f)
                } else {
                    val sl = VillageWalk.slideMove(
                        { bx, by ->
                            // building-0033: 地形格之外叠加房屋墙段/家具
                            // 碰撞 (Interior 此前零调用, 分段墙留门洞只是
                            // 几何, 玩家可穿墙进出)。iso->归一化->世界米,
                            // 门前自动开门放行门洞, 无缝进出不换场景。
                            PathSpeed.isBlocked(seed, bx, by, winter) ||
                                Interior.anyHouseBlocked(
                                    VillageMesh.lastHouseSpecs,
                                    VillageMesh.worldX(VillageWalk.normX(bx)),
                                    VillageMesh.worldZ(VillageWalk.normY(by))) ||
                                // building-fix-1422: 店面/摊台/井台/牌坊柱/
                                // 城门石墩实心盒同判, 不再穿模。
                                Interior.anySolidBlocked(
                                    VillageMesh.lastSolidBoxes,
                                    VillageMesh.worldX(VillageWalk.normX(bx)),
                                    VillageMesh.worldZ(VillageWalk.normY(by)))
                        },
                        playerX, playerY, stepM.x, stepM.y)
                    playerX = sl.x; playerY = sl.y
                    if (sl.hitX) velX = 0f // hit 回喂: 清该轴速度防顶墙抖/踏步
                    if (sl.hitY) velZ = 0f
                }
                dispSpeedMs = if (dt > 0f && !prevPlayerX.isNaN()) {
                    val ddx = (playerX - prevPlayerX) * 150f
                    val ddy = (playerY - prevPlayerY) * 126f
                    kotlin.math.sqrt(ddx * ddx + ddy * ddy) / dt
                } else actualSpeed
                if (pathRoute != null && joyMag <= 0.01f) {
                    val follower = pathFollower
                    if (follower == null) pathDistM += dispSpeedMs * dt // 无follower旧路线也不许顶墙跑进度
                    else {
                        // 偏离路径当前点的真实距离(m): 被推离/穿模不计进度
                        val (cx, cy) = PathSpeed.pointAt(follower.route,
                            minOf(follower.route.lengthM, follower.distM.toDouble()))
                        val errXM = (VillageWalk.normX(cx) - playerX) * 150f
                        val errYM = (VillageWalk.normY(cy) - playerY) * 126f
                        val posErrM = kotlin.math.sqrt(errXM * errXM + errYM * errYM)
                        // 真位移速度推进 (dispSpeedMs 已在 slideMove 后量得):
                        // 撞墙时积分速度不为零但位置不动, 喂 actualSpeed 则
                        // STUCK 永不触发——path/village 卡住段因此整段弃用。
                        when (follower.advance(dispSpeedMs, dt, posErrM)) {
                            VillageWalk.FollowState.MOVING ->
                                pathDistM = follower.distM
                            VillageWalk.FollowState.ARRIVED -> {
                                pathRoute = null; pathFollower = null
                                pathDestX = null; pathDestY = null
                            }
                            VillageWalk.FollowState.STUCK -> {
                                // 卡住 2.5s: 以当前点对原终点重寻路 (上限
                                // MAX_REPATH 由 follower 计数, 耗尽走 ARRIVED 停下)
                                val dx = pathDestX; val dy = pathDestY
                                // 上限在调用方计数: 新 follower 的 repathCount
                                // 会清零, 只靠它会无限重寻路
                                val replanned = if (dx != null && dy != null &&
                                    pathRepaths < VillageWalk.RouteFollower.MAX_REPATH)
                                    VillageWalk.planWalk(seed, winter,
                                        playerX, playerY, dx, dy) else null
                                if (replanned != null) {
                                    pathRepaths++
                                    pathFollower = replanned
                                    pathRoute = replanned.route; pathDistM = 0f
                                } else {
                                    pathRoute = null; pathFollower = null
                                    pathDestX = null; pathDestY = null
                                }
                            }
                        }
                    }
                }
                if (kotlin.math.abs(velX) > 0.2f) playerFacingState = if (velX >= 0) 1f else -1f
            }
            prevPlayerX = playerX; prevPlayerY = playerY
            moveSpeedMs = dispSpeedMs // 步态喂位移速度: 顶墙 blend 衰减不原地踏步
            moveLabel = label
            if (actualSpeed < 0.05f && joyMag <= 0.01f &&
                walkTargetX == null && pathRoute == null) {
                idleRegenAccum += rawDt
                if (idleRegenAccum >= 8f) {
                    idleRegenAccum = 0f
                    val cap = LifeCycle.staminaCap(state)
                    if (state.stamina < cap && !state.dead) {
                        state.stamina = minOf(cap, state.stamina + 1)
                        revision++
                    }
                }
            }
        }
    }

    fun runActionInner(command: String) {
        // 玩家小人先动起来：移动到目标点做对应动作，世界同步生活。
        val perf = PlayerPerformance.plan(command, playerX, playerY,
            (System.currentTimeMillis() % 100000).toInt())
        playerPerf = perf
        playerPerfStartMs = System.currentTimeMillis()
        // 不瞬移: 记下走位目标, 移动循环以疾走速度走过去
        walkTargetX = perf.toX; walkTargetY = perf.toY
        val outcome = try {
            WorldEngine.perform(state, command)
        } catch (e: Exception) {
            // 点按交接点隔离: 引擎结算异常只废这一次行动, 不闪退; 记录供bug码定位
            BugReport.recordBreadcrumb(context, "runAction-crash:" + command.take(20) +
                ":" + e.javaClass.simpleName)
            latestResult = "这一下没做成（已记录，可复制bug码反馈）。"
            revision++
            return
        }
        // 修炼被引擎拒绝 (line-cult): 不播打坐、不走位, 原位站立。
        if (perf.kind == PlayerPerformance.Kind.CULTIVATE && outcome.minutesSpent == 0) {
            playerPerf = null; walkTargetX = playerX; walkTargetY = playerY
        }
        latestResult = outcome.message + if (outcome.minutesSpent > 0) "（耗时${outcome.minutesSpent}分钟）" else ""
        if (outcome.minutesSpent > 0) {
            state.journal.add(0, state.dateText() + " · " + latestResult)
            while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
        }
        action = ""
        save()
        revision++
    }

    // 批1a 入口隔离（须在 runActionInner 之后：Kotlin 局部函数不可前向引用，S4 CI#277 编译红根因）：plan+perform+save 全包（原仅 perform 被 catch，plan/save 裸奔）；
    // 防抖在按钮层（WanshiActionButton 300ms），入口不防抖免误杀程序化连招
    fun runAction(command: String = action) {
        HudTapGuard.safeOnClick("执行-" + command.take(12), 0L) { runActionInner(command) }
    }

    // P5.3 free NPC talk/command via the player's own API. The model
    // only speaks inside the engine-built persona frame and proposes
    // an action intent; NpcApi.settleAction validates and settles.
    fun runNpcApi(person: PersonState, playerText: String) {
        val text = playerText.trim().take(NpcApi.MAX_PLAYER_TEXT)
        if (text.isEmpty()) return
        if (!apiConfig.enabled) {
            // 离线自由交谈走引擎交谈结算（意图/意愿/记忆/厌烦/事实门禁），
            // 不再用 day*31+hour 种子直抽语料——同一小时内连问必复读同一句。
            runAction("询问" + person.name + "：" + text)
            return
        }
        val now = System.currentTimeMillis()
        if (NpcApi.rateLimited(lastApiRequestMs, now)) {
            latestResult = "请求太频繁，请稍等几秒再与" + person.name + "交谈。"
            revision++
            return
        }
        lastApiRequestMs = now
        latestResult = person.name + "正在思量……"
        revision++
        appScope.launch {
            val frame = NpcApi.personaFrame(state, person)
            val raw = try {
                val key = NpcApiSettings.loadKey(context)
                    ?: throw IllegalStateException("Key 读取失败")
                withContext(Dispatchers.IO) {
                    OpenAiCompatibleTransport.chat(
                        apiConfig, key,
                        NpcApi.systemPrompt(frame), NpcApi.userPrompt(text)
                    )
                }
            } catch (e: Exception) {
                null
            }
            val parsed = raw?.let { NpcApi.parseReply(it) }
            latestResult = when {
                parsed == null || NpcApi.conflictsWithFrame(frame, parsed) -> {
                    // API 失败/与人设框架冲突：回落引擎交谈，不直抽语料复读。
                    runAction("询问" + person.name + "：" + text)
                    return@launch
                }
                else -> {
                    val settled = NpcApi.settleAction(state, person, parsed, text)
                    person.name + "说道：「" + parsed.speech + "」" +
                        if (settled.isNotEmpty()) "\n" + settled else ""
                }
            }
            state.journal.add(0, state.dateText() + " · " + latestResult)
            while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
            save()
            revision++
        }
    }

    // batch5 B路 ink 动作：推进/选择/跳转前先 syncVars 注入引擎真值
    // （地名/时辰/天气/季节/在场NPC三值/银两/境界/业障，12 VAR 全表），
    // beat 后统一 save（ink state+账本落账同档）+ revision 刷新。
    fun inkSyncVars() {
        val npcName = state.people.firstOrNull { it.name == dialogueNpcName }
            ?.name
            ?: state.people.firstOrNull { it.location == state.location }?.name
            ?: ""
        val shichenLabel = listOf("子", "丑", "寅", "卯", "辰", "巳", "午",
            "未", "申", "酉", "戌", "亥")[(state.hour + 1) / 2 % 12] + "时"
        val seasonLabel = when (Seasons.of(state).season) {
            Seasons.Season.SPRING -> "春"
            Seasons.Season.SUMMER -> "夏"
            Seasons.Season.AUTUMN -> "秋"
            Seasons.Season.WINTER -> "冬"
        }
        inkController.syncFromEngine(
            state, npcName, shichenLabel,
            Weather.of(state).label, seasonLabel)
    }
    fun inkAfterBeat(beat: InkHostBeat) {
        inkBeat = beat
        if (inkLedgerDirty) inkLedgerDirty = false
        inkController.proposalLog.takeLast(3).forEach { note ->
            BugReport.recordBreadcrumb(context, "ink-proposal " + note)
        }
        save()
        revision++
    }
    // 进场景（地点变化/首次进文字模式）推进一拍；同地点不重复推进，
    // 防 alternatives 轮换计数被重组刷掉、叙事每小时翻回兜底。
    LaunchedEffect(gameSettings.textModeEnabled, state.location) {
        if (gameSettings.textModeEnabled &&
            inkBeatLocation != state.location) {
            inkBeatLocation = state.location
            inkSyncVars()
            inkAfterBeat(inkController.advanceOrFallback())
        }
    }
    val handleInkCommand: (String) -> Boolean = { raw ->
        when {
            raw.startsWith("ink:choose:") -> {
                val index = raw.removePrefix("ink:choose:").toIntOrNull()
                if (index == null) false else {
                    inkSyncVars()
                    inkAfterBeat(inkController.chooseOrFallback(index))
                    true
                }
            }
            raw.startsWith("ink:jump:") -> {
                inkSyncVars()
                inkAfterBeat(inkController.jumpOrFallback(
                    raw.removePrefix("ink:jump:")))
                true
            }
            // batch5 C路：事件触发/交谈桥段经 InkRouting 路由，
            // 无映射/缺失/异常回落手搓明示（sourceLabel 进叙事段首）。
            raw.startsWith("ink:event:") -> {
                inkSyncVars()
                inkAfterBeat(inkController.routeEventOrFallback(
                    raw.removePrefix("ink:event:")))
                true
            }
            raw.startsWith("ink:dialogue:") -> {
                inkSyncVars()
                inkAfterBeat(inkController.routeDialogueOrFallback(
                    raw.removePrefix("ink:dialogue:")))
                true
            }
            else -> false
        }
    }
    // 新人生/删档：ink 故事重开（旧 state 不带入新人生）。
    fun resetInkStory() {
        inkController = makeInkController()
        inkBeat = null
        inkBeatLocation = null
    }
    // 读档：按新读入的 textSaveState 恢复 ink state（同槽往返）。
    fun restoreInkFromSave() {
        inkController = makeInkController()
        val note = inkController.restoreState(
            textSaveState.inkStoryId, textSaveState.inkStateJson)
        inkBeat = null
        inkBeatLocation = null
        if (note != null) {
            BugReport.recordBreadcrumb(context, "ink-restore " + note)
            latestResult = note
        }
    }

    // VerifyError 修复: 包装必须是 lambda(独立类)不能是局部函数(合成方法寄存器溢出)。
    val startNewLife: (String, String, List<String>, List<String>, Reincarnation.Path?) -> Unit =
        { origin, mode, talentIds, packIds, rebirthPath ->
        // batch2b: 显式开新人生=恢复存档(清档后同会话开新局须能存), 先解墓碑再结算存档。
        suppressSave = false
        // batch4 整合 TextSave 清档：显式新人生置空文字状态并清
        // preserved 里的 text.* 键，防旧人生手牌/纪事混入新人生。
        textSaveState = TextSaveState()
        resetInkStory() // batch5 B路：新人生 ink 故事重开
        preservedSaveFields = preservedSaveFields.filterKeys {
            !it.startsWith(TextSaveCodec.KEY_PREFIX) }
        dialogueNpcName = ""
        dialogueLinesState = emptyList()
        latestResult = NewLifeCore.start(
            NewLifeCore.Request(state, origin, mode, talentIds, packIds, rebirthPath)
        )
        action = ""
        // 新人生/转世清旧路线: 防上一世 follower 续走 (path 残留修复)
        pathRoute = null; pathFollower = null; pathDestX = null; pathDestY = null
        walkTargetX = null; walkTargetY = null; playerPerf = null
        selectedTab = AppTab.LIFE
        save()
        revision++
    }


    // batch4 A路 文字版宿主接线: 16项真指令/真页面同源结算。
    // onCommand 入口分四路: 宿主伪指令(出身/轮回/存档, 真执行
    // startNewLife/SaveCodec/清档墓碑) -> 商店数量翻译(买X:N -> 买XN,
    // 引擎正则只认尾随数字) -> 已知引擎指令直通 runAction ->
    // 自由输入经 TextIntentParser 解析(57动词)后送引擎, 未开放/
    // 解析不了/已否定明示不假结算。全部结算仍 WorldEngine.perform 同源。
    // batch4 整合 对话流记录+940种子闲谈混排：引擎先结算（runAction
    // 同源），对话页入流引擎结果原文；离线且话题为近况/闲聊时再以
    // SeedCorpus 注入 TextNpcReply.reply 补一句职业×关系档闲谈，
    // 该句只说话不落账（delta 不采信，数值全归引擎）。画像未知字段
    // （年龄/婚否/境界）用默认值，仅影响腔调不冒充真数据。
    val recordDialogue: (String, String) -> Unit = { personName, topic ->
        val person = state.people.firstOrNull { it.name == personName }
        if (person != null) {
            dialogueNpcName = person.name
            val lines = dialogueLinesState.toMutableList()
            lines += TextDialogueLine(true,
                if (topic.isBlank()) "近况" else topic)
            if (latestResult.isNotBlank()) {
                lines += TextDialogueLine(false, latestResult)
            }
            // batch5 C路交谈入口：近况/闲聊先经 InkRouting.routeDialogue
            // 走 dialogue_chat_start（开场白+话题选项，选项回世界页
            // 情境区点选推进）；ink 不可用/空拍回落下方种子闲谈并留痕。
            var inkChatUsed = false
            if (topic in setOf("", "近况", "闲聊") &&
                inkController.isReady) {
                inkSyncVars()
                val routed = inkController.routeDialogueOrFallback("chat_start")
                if (routed.isInk) {
                    routed.beat!!.lines.forEach { line ->
                        lines += TextDialogueLine(false, line)
                    }
                    inkChatUsed = true
                    inkAfterBeat(routed)
                }
                BugReport.recordBreadcrumb(context,
                    "ink-dialogue-fallback " + routed.sourceLabel)
            }
            if (!inkChatUsed && !apiConfig.enabled &&
                seedLines.isNotEmpty() &&
                topic in setOf("", "近况", "闲聊")) {
                val group = TextNpcGen.OccupationGroup.values()
                    .firstOrNull {
                        it.label == SeedCorpus.groupLabelOf(person.occupation)
                    } ?: TextNpcGen.OccupationGroup.NONE
                val rel = state.relationships[person.id]
                val seedReply = runCatching {
                    TextNpcReply.reply(
                        profile = NpcProfile(
                            id = person.id, name = person.name,
                            occupation = group,
                            identity = person.occupation,
                            location = person.location),
                        rel = NpcRelation(RelationLedger(
                            npcName = person.name,
                            favor = (rel?.closeness ?: person.affinity)
                                .coerceIn(-100, 100),
                            grudge = (rel?.resentment ?: 0).coerceIn(0, 100),
                            trust = (rel?.trust ?: 0).coerceIn(0, 100))),
                        input = if (topic.isBlank()) "近况" else topic,
                        topicOverride = ReplyTopic.CHAT,
                        seed = Relationships.absoluteDay(state).toLong() *
                            1000L + state.hour,
                        seedLines = seedLines)
                }.getOrNull()
                if (seedReply != null) {
                    lines += TextDialogueLine(false, seedReply.text)
                }
            }
            dialogueLinesState = lines.takeLast(40)
        }
    }

    val handleTextCommand: (String) -> Unit = { rawInput ->
        val raw = rawInput.trim()
        val shopQty = Regex("^(买|卖)(.+):(\\d+)$").find(raw)
        when {
            // batch5 B路：ink 选项/事件跳转指令（不经意图解析/引擎指令）
            raw.startsWith("ink:") -> {
                if (!handleInkCommand(raw)) {
                    latestResult = "ink 指令未识别，未结算。"
                    revision++
                }
            }
            raw.startsWith("出身:") -> {
                val origin = raw.removePrefix("出身:")
                if (Origins.ALL.any { it.name == origin }) {
                    startNewLife(origin, state.gameMode, drawnTalents,
                        selectedPacks,
                        if (state.dead) Reincarnation.Path.values()
                            .firstOrNull { it.id == rebirthPathChoice }
                        else null)
                } else {
                    latestResult = "未开放：出身「" + origin + "」不在身份池，未开局。"
                    revision++
                }
            }
            raw.startsWith("轮回:") -> {
                val pathId = raw.removePrefix("轮回:")
                val path = Reincarnation.Path.values()
                    .firstOrNull { it.id == pathId }
                if (!state.dead) {
                    latestResult = "此世未终，轮回之门未开。"
                    revision++
                } else if (path == null) {
                    latestResult = "未开放：轮回路径「" + pathId + "」不存在。"
                    revision++
                } else if (path == Reincarnation.Path.HEIR) {
                    startNewLife(state.background, state.gameMode,
                        emptyList(), emptyList(), path)
                } else {
                    rebirthPathChoice = path.id
                    startNewLife(
                        StartPools.drawIdentity(System.currentTimeMillis()),
                        state.gameMode, drawnTalents, selectedPacks, path)
                }
            }
            raw == "存档:保存" -> {
                if (suppressSave) {
                    latestResult = "已清档，本次运行不再自动存档；开新人生后恢复存档。"
                } else {
                    save()
                    latestResult = "已存档：" + state.name + " · " +
                        state.dateText() + " · " + state.location +
                        "（主档+备份轮转，行动后亦自动存档）"
                }
                revision++
            }
            raw == "存档:读主档" || raw == "存档:读备份" -> {
                val source = if (raw == "存档:读备份") backupPrefs else prefs
                if (!source.contains("saveInitialized")) {
                    latestResult = "该存档槽为空，无档可读。"
                    revision++
                } else {
                    val decoded = SaveCodec.decode(
                        source.all.mapValues { it.value?.toString() })
                    if (decoded.warnings.any { it.contains("checksum") }) {
                        latestResult = "该存档校验失败，未读档（防坏档覆盖当前人生）。"
                        revision++
                    } else {
                        suppressSave = false
                        preservedSaveFields = decoded.unknownFields
                        // batch4 整合：读档同步读文字块（同源槽位，
                        // 校验坏回退备份文字块），不留上一人生手牌。
                        textSaveState = TextSaveCodec.decodeWithBackup(
                            source.all.mapValues { it.value?.toString() },
                            backupPrefs.all.mapValues {
                                it.value?.toString() }).state
                        dialogueNpcName = ""
                        dialogueLinesState = emptyList()
                        state.restoreFrom(decoded.state)
                        restoreInkFromSave() // batch5 B路 ink state 同槽恢复
                        latestResult = "已读档：" + state.name + " · " +
                            state.dateText() + " · " + state.location
                        revision++
                    }
                }
            }
            raw == "存档:删档" -> {
                // 与设置页清档同规: 先墓碑抑制自动存档, 再同步清主备。
                suppressSave = true
                prefs.edit().clear().commit()
                backupPrefs.edit().clear().commit()
                preservedSaveFields = emptyMap()
                // batch4 整合：删档同步清文字状态（墓碑同引擎）
                textSaveState = TextSaveState()
                resetInkStory() // batch5 B路：删档 ink 故事重开
                dialogueNpcName = ""
                dialogueLinesState = emptyList()
                studyState = StudySet.decode(null)
                latestResult = "存档与备份已全部清除，本次运行不再自动存档。" +
                    "请重启游戏从新人生开始，或在出身页开新人生（重启前继续行动不会保存）。"
                revision++
            }
            shopQty != null -> runAction(
                shopQty.groupValues[1] + shopQty.groupValues[2] +
                    shopQty.groupValues[3])
            raw.isEmpty() -> {
                latestResult = "先写下你打算做什么。"
                revision++
            }
            else -> {
                // 已知引擎指令直通: 按钮/选项/对话话题的真指令不经
                // 意图解析改写(防「询问X：话题」丢话题、「游斗」变搏斗)。
                val knownPrefixes = listOf(
                    "询问", "打听", "拜访", "探望", "祭拜", "观察", "去",
                    "前往", "到", "雇车", "骑马", "使用物品:", "装备物品:",
                    "卸下物品:", "接委托", "交付委托", "吐纳", "修炼",
                    "突破", "看物价", "休息", "睡觉", "搏斗", "游斗",
                    "交手", "迎战", "强攻", "逃跑", "投降", "攻击",
                    "做宗门任务", "宗门任务", "门派任务", "读书", "采药",
                    "打水", "钓鱼", "砍柴", "采矿", "开采矿脉", "狩猎",
                    "制作", "加工", "吃饭", "喝水", "看病", "偷窃", "打劫",
                    "杀人", "销赃", "救助", "拜师", "叛师", "退出宗门",
                    "开拓", "攻占", "国战", "征兵", "外交", "斡旋",
                    "开店", "摆摊", "打工", "炼丹", "传送至", "参加科举",
                    "交税", "缴税", "成婚", "青云宗", "散修联盟", "赎金",
                    "逃脱", "送", "赠")
                val buySellNoQty = Regex("^(购买|出售|买|卖)\\D+$")
                    .matches(raw)
                // 「去X」仅当 X 是真目的地才直通, 「去救火」等走意图
                // 解析明示未开放, 不送引擎兜底装懂。
                val travelDirect = Travel.destinations.any {
                    raw == "去" + it || raw == "前往" + it }
                if (!buySellNoQty && (travelDirect ||
                    knownPrefixes.any { raw.startsWith(it) })) {
                    runAction(raw)
                    // batch4 整合：询问X：话题入对话流（P06 真数据）
                    val ask = Regex("^询问(.+?)：(.*)$").find(raw)
                    if (ask != null) {
                        recordDialogue(ask.groupValues[1], ask.groupValues[2])
                    }
                } else {
                    val vocab = IntentVocab(
                        npcs = (state.people.map { it.name } +
                            state.family.flatMap {
                                listOf(it.name, it.relation) }).distinct(),
                        places = Travel.destinations,
                        items = (state.inventory.keys +
                            state.marketStock.keys +
                            IntentVocab.DEFAULT_ITEMS).distinct())
                    val intent = TextIntentParser.parse(raw, vocab)
                    val cmd = intent.engineCommand
                    if (cmd != null) {
                        // PROBE 候选亦送引擎: perform 是结算权威,
                        // 触发词不符时引擎明示拒绝, 不在此宣称已结算。
                        runAction(cmd)
                        val ask = Regex("^询问(.+?)(?:：(.*))?$").find(cmd)
                        if (ask != null) {
                            recordDialogue(ask.groupValues[1],
                                ask.groupValues.getOrElse(2) { "" })
                        }
                    } else {
                        latestResult = (intent.notice ?: "解析不了，未结算。") +
                            if (intent.suggestions.isNotEmpty())
                                " 建议：" + intent.suggestions.joinToString("；")
                            else ""
                        revision++
                    }
                }
            }
        }
    }

        // 一键反馈 bug 码已从主画面收进 ☰ 菜单：生成精确错误码+状态快照复制到剪贴板。
        val copyBugReport: () -> Unit = {
            val screenState = "tab=${selectedTab.name} loc=${state.location} " +
                "pos=${"%.2f".format(playerX)},${"%.2f".format(playerY)} " +
                "zoom=${"%.2f".format(camZoom)} az=${camAzimuth.toInt()} " +
                "pitch=${"%.2f".format(camPitch)} scale=fixed " +
                "fly=$flying rev=$revision renderReason=${com.wanshi.game.render3d.FrameDiag.renderReason} fps=[${FpsHudState.lastText}] " +
                "touch=[${TouchFeedbackState.lastText}] " +
                "last=${latestResult.take(60)} ${InputDiagnostics.snapshot()} bubbleLv=${DialogueCorpusPack.bubbleLevelCounts()}"
            val bugCode = BugReport.copyToClipboard(context, screenState)
            latestResult = "bug码 $bugCode 已复制，粘贴发仓库即可定位。"
            revision++
        }

    val currentRevision = revision
    // batch4 A路 文字版宿主组装: 16项全真接线。任务(主线节点+支线
    // 委托接/交付)/背包(分类/使用/装备/出售/关键禁赠)/关系(好感
    // 旧怨信任三值+上次所知境界)/轮回(死亡账+魂穿身穿全新后代)/
    // 出身(11身份池真开局)/时间天气(日期时辰天气季节明码)/存档设置
    // (主备槽读删+版本) 全部从 state 现组装, 指令经 handleTextCommand
    // 走 WorldEngine.perform 同源结算, 无假按钮: 无真指令处明示未开放。
    // 世界规模百州百国: 17 地点只是首批详细层, 舆图分层
    // 当前一带->县府->州->天下, 州名眼界未解锁留空只显传闻轮廓。
    if (gameSettings.textModeEnabled) {
        val scene = WorldEnvironment.profile(state.location)
        val presentPeople = state.people.filter { it.location == state.location }
        val seasonLabel = when (Seasons.of(state).season) {
            Seasons.Season.SPRING -> "春"
            Seasons.Season.SUMMER -> "夏"
            Seasons.Season.AUTUMN -> "秋"
            Seasons.Season.WINTER -> "冬"
        }
        val farPlaces = setOf("青河县", "临江府", "北境边塞", "南疆药谷",
            "东海渔港", "修仙坊市")
        // batch4 A路 预组装真数据(任务/时辰/关系三值/隐患)
        val mainNode = QuestGraph.node(state.mainQuestStage)
        val sideActives = SideQuests.actives(state)
        val sideOffers = SideQuests.offers(state)
        val todayAbs = Relationships.absoluteDay(state)
        val shichen = listOf("子", "丑", "寅", "卯", "辰", "巳", "午",
            "未", "申", "酉", "戌", "亥")[(state.hour + 1) / 2 % 12] + "时"
        fun relationTierOf(favor: Int, grudge: Int): String = when {
            grudge >= 40 -> "心怀怨恨"
            favor >= 70 -> "亲近"
            favor >= 40 -> "熟络"
            favor >= 20 -> "相识"
            favor >= 5 -> "点头之交"
            favor <= -10 -> "交恶"
            else -> "陌生"
        }
        fun knownRealmOf(person: PersonState): String {
            val raw = state.knownRealms[person.id]
                ?: state.knownRealms["vis:" + person.name] ?: return ""
            val parts = raw.split("|")
            return if (parts.size >= 2) parts[0] + "·" + parts[1] + "层"
                else parts.firstOrNull() ?: ""
        }
        val questActionOptions = buildList {
            sideActives.forEach { q ->
                val npc = state.people.firstOrNull { it.id == q.npcId }
                val have = state.inventory[q.item] ?: 0
                if (npc != null && have >= q.qty &&
                    npc.location == state.location) {
                    add(TextOption("交付委托·" + npc.name,
                        q.item + " " + have + "/" + q.qty +
                            " · 报酬" + q.reward + "两",
                        "交付委托 " + npc.name))
                }
            }
            sideOffers.take(2).forEach { o ->
                add(TextOption("接委托·" + o.npcName,
                    o.item + "×" + o.qty + " · 报酬" + o.reward + "两",
                    "接委托 " + o.npcName))
            }
        }
        // batch5 截图缺陷修：HD-2D 教程横幅（latestResult 初值「左摇杆
        // 走动…」）在文字模式隐藏——原先横幅+叙事段重复出现两次。
        val displayResult =
            if (latestResult.startsWith("左摇杆走动")) "" else latestResult
        // batch5 B路 ink beat -> 叙事区/情境选项：正文行成段（段首标
        // ink·scene·mood 来源），choices 成 TextOption（ink:choose:N
        // 点选推进）；beat 结束无选项时给种子事件跳转入口；ink 不可用/
        // 空拍时叙事回落手搓场景描写且段首明示来源，不冒充 ink。
        val ink = inkBeat
        // batch9/10/7 整合：叙事主角只能从在场人选（NarrativeAssembler），
        // 台词咬合其真实职业/活动/关系账；ink 段中提及不在场具名人物
        // （王婆子等种子人物不在场时）整段不呈现，故事与在场人绑定。
        val presentSnap = presentPeople.distinctBy { it.name }.map { person ->
            val rel = state.relationships[person.id]
            PresentNpc(
                name = person.name,
                occupation = person.occupation.ifBlank { "镇民" },
                personality = when {
                    person.mood >= 70 -> "爽利"; person.mood <= 35 -> "忧心"; else -> "平和"
                },
                favor = (rel?.closeness ?: person.affinity).coerceIn(-100, 100),
                grudge = (rel?.resentment ?: 0).coerceIn(0, 100),
                trust = (rel?.trust ?: 0).coerceIn(0, 100),
                anchors = listOfNotNull(person.lastMemory.takeIf {
                    it.isNotBlank() && it != "尚未与你相识" }),
                knownDepth = when {
                    (rel?.closeness ?: person.affinity) >= 40 -> 2
                    (rel?.closeness ?: person.affinity) >= 5 -> 1
                    else -> 0
                },
                livelihood = person.activity
            )
        }
        val hero = if (presentSnap.isNotEmpty()) NarrativeAssembler.selectProtagonist(
            NarrativeContext(
                location = state.location, hour = state.hour.coerceIn(0, 23),
                weather = Weather.of(state).label, season = seasonLabel,
                present = presentSnap, player = PlayerTrack("江湖散人")
            )) else null
        // batch7 内置AI：主角需求效用决定其当下最想做的事，进台词咬合
        val heroWant = hero?.let { h ->
            val hp = presentPeople.firstOrNull { it.name == h.name }
            val ai = NpcAiState(
                id = hp?.id?.hashCode() ?: 0, name = h.name, age = 30,
                job = h.occupation, silver = hp?.wealth ?: 0,
                town = state.location,
                personality = AiPersonality(0.0, 0.0, 0.0, 0.0))
            AiNeedsUtility.scoreAll(ai, emptyList(), kotlin.random.Random(state.day))
                .maxByOrNull { it.value }?.key?.name
        }
        val absentSeedNames = listOf("王婆子", "老陈头", "春娘", "沈青梧")
            .filter { n -> presentPeople.none { it.name == n } }
        val inkLines = ink?.beat?.lines.orEmpty()
            .filter { line -> absentSeedNames.none { line.contains(it) } }
        val narrativeParasForHost = buildList {
            add(TextNarrativePara("场景", scene.description))
            if (hero != null) {
                add(TextNarrativePara("台词", hero.name + "：" +
                    "「" + hero.livelihood + "。" +
                    (hero.anchors.firstOrNull()?.let { it + "。" } ?: "") +
                    (if (hero.grudge >= 40) "咱俩的账，我可一笔没忘。"
                     else if (hero.favor >= 40) "你来了正好，坐下说。"
                     else "有事就说，我手上还忙着。") + "」"))
                if (heroWant != null) add(TextNarrativePara("系统",
                    hero.name + "眼下最挂心的是" + when (heroWant) {
                        "WORK" -> "手上的活计"; "TRADE" -> "买卖行情"
                        "BORROW" -> "周转的银钱"; "CULTIVATE" -> "修炼进境"
                        "REST" -> "歇口气"; "REVENGE" -> "旧账"
                        "HELP" -> "帮衬身边人"; "MARRY" -> "成家的事"
                        "MIGRATE" -> "挪个地方讨生活"; "JOIN_FACTION" -> "寻个靠山"
                        else -> "眼前的日子"
                    }))
            }
            inkLines.forEach { add(TextNarrativePara("场景", it)) }
            if (displayResult.isNotEmpty()) {
                add(TextNarrativePara("事件", displayResult))
            }
        }
        val inkOptions: List<TextOption> = when {
            ink?.beat?.choices?.isNotEmpty() == true ->
                ink.beat.choices.map { choice ->
                    TextOption(
                        label = choice.text,
                        detail = listOfNotNull(
                            ink.scene.ifBlank { null }?.let { "场景 " + it },
                            ink.mood.ifBlank { null }?.let { "氛围 " + it }
                        ).joinToString(" · "),
                        command = "ink:choose:" + choice.index,
                        kind = "ink")
                }
            inkController.isReady -> buildList {
                // batch5 C路事件触发点：隐患/旧怨达阈值才摆对应 ink
                // 事件（积攒到阈值才爆发口径），经 InkRouting.routeEvent
                // 按模板 id 路由；其余为种子触发键/对话桥段路由。
                if (state.hazardFamine >= 40) {
                    add(TextOption("饥荒年景", "ink事件·隐患已积攒",
                        "ink:event:hazard-famine", kind = "ink"))
                }
                if (presentPeople.any {
                        (state.relationships[it.id]?.resentment ?: 0) >= 40 }) {
                    add(TextOption("旧怨寻仇", "ink事件·仇家在场",
                        "ink:event:daily-revenge", kind = "ink"))
                }
                add(TextOption("听听市井动静", "ink事件·商队迟到",
                    "ink:event:caravan_late", kind = "ink"))
                add(TextOption("去坊市看看", "ink事件·坊市捡漏",
                    "ink:event:market_bargain", kind = "ink"))
                add(TextOption("听听流言", "ink对话·市井流言",
                    "ink:dialogue:rumor", kind = "ink"))
            }
            else -> emptyList()
        }
        val inkNarrativeText = inkLines.joinToString("\n\n")
        Box(Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)) {
            TextModeScreen(
                // batch4 整合：宿主填 TextHostState 引擎真值（A路16项
                // 全保留），TextDataAssembly 组装22页（B路机会牌真抽/
                // 舆图州国层/势力秘境/国势诸国/商队真边/惩罚判定）；
                // 引擎惩罚/时辰文案/警戒量表经宿主覆盖字段优先。
                ui = TextDataAssembly.assemble(TextHostState(
                    playerName = state.name,
                    locationName = state.location,
                    countyName = "青河县",
                    prefectureName = "临江府",
                    provinceName = "",
                    countryName = state.dynastyName,
                    dateText = state.dateText(),
                    hourText = shichen + " " + state.hour.toString().padStart(2, '0') +
                        ":" + state.minute.toString().padStart(2, '0'),
                    weatherText = Weather.of(state).label,
                    seasonText = seasonLabel,
                    realmText = Cultivation.realm(state).label + "·" +
                        Cultivation.layer(state) + "层",
                    silverText = Money.formatSilver(state.silver),
                    staminaText = "体力 " + state.stamina + "/" +
                        LifeCycle.staminaCap(state),
                    healthText = "气血 " + state.health,
                    narrativeBrief = displayResult.ifBlank {
                        inkLines.firstOrNull() ?: scene.description },
                    narrative = (if (inkLines.isNotEmpty()) inkNarrativeText
                        else scene.description) +
                        if (displayResult.isNotEmpty()) "\n\n" + displayResult else "",
                    narrativeDetail = (if (inkLines.isNotEmpty()) inkNarrativeText
                        else scene.description) +
                        "\n眼前：" + scene.visibleDetails.joinToString(" · ") +
                        "\n在场：" + if (presentPeople.isEmpty()) "无熟识人物"
                            else presentPeople.joinToString("、") {
                                it.name + "（" + it.occupation + "，" +
                                    it.activity + "）" } +
                        if (displayResult.isNotEmpty()) "\n\n" + displayResult else "",
                    objectiveText = MainQuestEngine.objective(state.mainQuestStage),
                    opportunityCardsFallback = Origins.primaryActions(state).take(3).map {
                        TextOption(it.title, it.subtitle, it.command, it.enabled)
                    },
                    contextOptions = (inkOptions + questActionOptions + listOfNotNull(
                        TextOption("观察四周", "看清眼前动静", "观察四周"),
                        TextOption("打听消息", "听听近来风声", "打听消息"),
                        presentPeople.firstOrNull()?.let {
                            TextOption("与" + it.name + "交谈", it.activity,
                                "询问" + it.name + "：近况") },
                        TextOption("吐纳修炼", "原位调息", "吐纳修炼"),
                        TextOption("看物价", "集市行情", "看物价"),
                        TextOption("休息", "恢复体力", "休息")
                    )).take(6),
                    places = Travel.destinations.map { name ->
                        TextPlace(
                            name = name,
                            detail = WorldEnvironment.profile(name).description,
                            estimate = if (name == state.location) ""
                                else Travel.estimateText(state, name),
                            command = "去" + name,
                            isCurrent = name == state.location,
                            tier = if (name in farPlaces) 1 else 0,
                            nationName = state.dynastyName,
                            hasQuest = mainNode?.locationGate == name
                        )
                    }.sortedWith(compareBy({ it.tier }, { !it.isCurrent })),
                    equippedText = listOf(
                        "武器" to state.equippedWeapon,
                        "工具" to state.equippedTool,
                        "衣着" to state.equippedClothing
                    ).filter { it.second.isNotBlank() }
                        .joinToString(" · ") { it.first + "：" + it.second }
                        .ifBlank { "未装备武器/工具/衣着" },
                    items = state.inventory.entries
                        .filter { it.value > 0 }
                        .sortedBy { it.key }
                        .map { entry ->
                            val def = ItemCatalog.find(entry.key)
                            val keyItem = QuestGraph.isKeyItem(entry.key)
                            val category = when {
                                keyItem -> "关键"
                                def == null -> ""
                                def.category in setOf("药品", "丹药", "药材") -> "药品"
                                def.category in setOf("武器", "防具", "衣物",
                                    "工具", "农具") -> "装备"
                                else -> "材料"
                            }
                            TextItem(
                                name = entry.key,
                                count = entry.value,
                                detail = listOfNotNull(
                                    def?.let { it.category + " · " + it.use },
                                    def?.let { "参考价" + it.basePrice + "两" },
                                    if (entry.key in setOf(state.equippedWeapon,
                                            state.equippedTool,
                                            state.equippedClothing))
                                        "已装备" else null
                                ).joinToString(" · "),
                                command = "使用物品:" + entry.key,
                                category = category,
                                equipCommand = if (category == "装备")
                                    "装备物品:" + entry.key else "",
                                // 赠礼须具名对象, 行囊页无对象不摆假钮;
                                // 自由输入「送X给某人」真结算。
                                giftCommand = "",
                                sellCommand = if (!keyItem &&
                                    def?.tradable == true)
                                    "卖" + entry.key + "1" else "",
                                keyItem = keyItem
                            )
                        },
                    family = state.family.map { member ->
                        val actual = FamilyEntities.actualLocation(member, state.hour)
                        TextPerson(
                            name = member.name,
                            relationLabel = member.relation,
                            detail = member.age.toString() + "岁 · " +
                                member.occupation + " · 亲近" + member.affinity +
                                (if (member.alive) "" else " · 已故") +
                                (if (member.debt > 0)
                                    " · 欠他" + member.debt + "两" else "") +
                                " · 现于" + actual,
                            command = if (actual == state.location) {
                                if (member.alive) "拜访" + member.relation
                                else "祭拜" + member.relation
                            } else "去" + actual,
                            present = actual == state.location,
                            occupation = member.occupation,
                            locationName = actual,
                            favor = member.affinity,
                            grudge = state.relationships.values
                                .firstOrNull {
                                    it.kind == "家人·" + member.relation }
                                ?.resentment,
                            trust = state.relationships.values
                                .firstOrNull {
                                    it.kind == "家人·" + member.relation }
                                ?.trust,
                            relationTier = relationTierOf(member.affinity,
                                state.relationships.values.firstOrNull {
                                    it.kind == "家人·" + member.relation }
                                    ?.resentment ?: 0),
                            isFamily = true
                        )
                    },
                    relations = state.people.map { person ->
                        TextPerson(
                            name = person.name,
                            relationLabel = person.occupation,
                            detail = person.activity + " · 现于" + person.location +
                                " · 好感" + person.affinity +
                                " · " + person.lastMemory,
                            command = if (person.location == state.location)
                                "询问" + person.name + "：近况"
                            else "去" + person.location,
                            present = person.location == state.location,
                            id = person.id,
                            occupation = person.occupation,
                            locationName = person.location,
                            favor = state.relationships[person.id]?.closeness
                                ?: person.affinity,
                            grudge = state.relationships[person.id]?.resentment,
                            trust = state.relationships[person.id]?.trust,
                            relationTier = relationTierOf(person.affinity,
                                state.relationships[person.id]?.resentment ?: 0),
                            lastContact = person.lastMemory,
                            knownRealmText = knownRealmOf(person),
                            isFoe = person.affinity <= -10 ||
                                (state.relationships[person.id]?.resentment
                                    ?: 0) >= 40
                        )
                    }.sortedByDescending { it.present },
                    ledger = buildList {
                        add(TextLedgerLine("现银",
                            Money.formatSilver(state.silver)))
                        state.family.filter { it.debt > 0 }.forEach {
                            add(TextLedgerLine("欠" + it.relation + it.name,
                                it.debt.toString() + "两")) }
                        state.npcDebts.filterValues { it > 0 }.forEach { (id, amt) ->
                            val who = state.people.firstOrNull { it.id == id }
                                ?.name ?: id
                            add(TextLedgerLine("赊欠" + who, amt.toString() + "两")) }
                        if (state.loanSilver > 0) add(TextLedgerLine("钱庄贷款",
                            state.loanSilver.toString() + "两"))
                        if (state.taxDebt > 0) add(TextLedgerLine("欠税",
                            state.taxDebt.toString() + "两"))
                        add(TextLedgerLine("名声", state.reputation.toString()))
                        add(TextLedgerLine("恶名", state.notoriety.toString()))
                        add(TextLedgerLine("业障",
                            state.karmicDebt.toString() + "/100"))
                        add(TextLedgerLine("功德", state.karma.toString()))
                        if (state.injuryLevel > 0) add(TextLedgerLine("伤势",
                            state.injuryLevel.toString() + "级"))
                        if (state.sectId.isNotBlank()) add(TextLedgerLine(
                            "宗门贡献", state.sectContribution.toString()))
                        if (state.bountyOrders.isNotEmpty()) add(TextLedgerLine(
                            "悬赏令", state.bountyOrders.size.toString() + "张"))
                        add(TextLedgerLine("继承点",
                            state.inheritancePoints.toString()))
                    },
                    journal = state.journal.take(80),
                    latestResult = displayResult,
                    // batch4 A路: 势力/国势/修炼/商店/商队/任务/出身/
                    // 存档/死亡/惩罚/天下 全页真数据组装(见下), 7宿主页清零。
                    presentPeople = presentPeople.map { person ->
                        TextPerson(
                            name = person.name,
                            relationLabel = person.occupation,
                            detail = person.activity,
                            command = "询问" + person.name + "：近况",
                            present = true,
                            id = person.id,
                            occupation = person.occupation,
                            locationName = person.location,
                            favor = person.affinity,
                            grudge = state.relationships[person.id]?.resentment,
                            trust = state.relationships[person.id]?.trust,
                            relationTier = relationTierOf(person.affinity,
                                state.relationships[person.id]?.resentment ?: 0),
                            knownRealmText = knownRealmOf(person)
                        )
                    },
                    // ---- batch4 A路 16项宿主页真数据 ----
                    offline = !apiConfig.enabled,
                    narrativeParas = narrativeParasForHost,
                    // 恶名/伤势/业障三量表组装层按 self 真值生成；
                    // 警戒为引擎独有量表，经 extraMenaces 追加。
                    extraMenaces = listOf(
                        TextMenace("警戒", state.alertLevel.coerceIn(0, 100))
                    ),
                    channel = if (apiConfig.enabled) TextChannel.LIVE
                        else TextChannel.OFFLINE,
                    quests = buildList {
                        mainNode?.let { node ->
                            add(TextQuest(
                                title = node.title,
                                detail = node.objective,
                                progressText = "主线第" + node.stage + "章 · 线索" +
                                    state.questClues.size + "条" +
                                    if (state.questFailure.isNotBlank())
                                        " · 受阻：" + state.questFailure else "",
                                nextStep = node.objective,
                                sourceName = "主线",
                                placeName = node.locationGate,
                                personName = state.people.firstOrNull {
                                    it.id == node.requiredNpcId }?.name ?: "",
                                rewardText = if (node.grantsClue.isNotBlank())
                                    "线索：" + (QuestGraph.clueCatalogue[
                                        node.grantsClue]?.title
                                        ?: node.grantsClue) else "",
                                kind = "主线"))
                        }
                        sideActives.forEach { q ->
                            val npc = state.people.firstOrNull {
                                it.id == q.npcId }
                            val have = state.inventory[q.item] ?: 0
                            add(TextQuest(
                                title = "委托：" + q.item + "×" + q.qty,
                                detail = (npc?.name ?: q.npcId) + "托付的支线委托",
                                progressText = "已备 " + have + "/" + q.qty,
                                nextStep = if (have >= q.qty)
                                    "去" + (npc?.location ?: "") +
                                        "交付（世界页情境选项「交付委托」）"
                                    else "备齐" + q.item + "（集市买/采集）",
                                sourceName = npc?.name ?: q.npcId,
                                placeName = npc?.location ?: "",
                                personName = npc?.name ?: "",
                                rewardText = q.reward.toString() + "两",
                                kind = "支线"))
                        }
                        sideOffers.forEach { o ->
                            add(TextQuest(
                                title = "可接委托：" + o.item + "×" + o.qty,
                                detail = o.npcName + "正在寻人帮忙（世界页情境选项接取）",
                                progressText = "未接取",
                                nextStep = "接委托 " + o.npcName,
                                sourceName = o.npcName,
                                personName = o.npcName,
                                rewardText = o.reward.toString() + "两",
                                kind = "支线"))
                        }
                    },
                    worldJournal = buildList {
                        add("天下隐患明码：灾荒" + state.hazardFamine +
                            " · 邪教" + state.hazardCult +
                            " · 山林" + state.hazardForest +
                            " · 兵祸" + state.hazardWar +
                            " · 宗门战" + state.hazardSectWar +
                            " · 政变" + state.hazardCoup +
                            "（隐患积攒到阈值才爆发，可观察征兆）")
                        if (state.bountyOrders.isNotEmpty())
                            add("悬赏令" + state.bountyOrders.size +
                                "张在榜，赏金猎人闻风而动。")
                        addAll(state.journal.filter { entry ->
                            listOf("天下", "势力", "流言", "征兆", "战争",
                                "宗门", "朝廷", "灾").any { entry.contains(it) }
                        }.take(20))
                    },
                    factions = buildList {
                        // 宗门二真源(Sect.SECTS): 入门=发宗门名, 任务=做宗门任务
                        listOf("青云宗" to "正道大宗，规矩森严，丹药功法齐全",
                            "散修联盟" to "散修互助，来去自由，资源靠自己挣")
                            .forEach { (name, note) ->
                                val standing = state.factionStanding[name] ?: 0
                                val member = (name == "青云宗" &&
                                    state.sectId == "qingyun") ||
                                    (name == "散修联盟" &&
                                        state.sectId == "sanxiu")
                                add(TextFaction(
                                    name = name, kind = "宗门", detail = note,
                                    powerText = if (member)
                                        "已入门 · 贡献" + state.sectContribution
                                        else "未入门",
                                    relationText = "立场" + standing,
                                    memberNames = state.people.filter {
                                        it.occupation.contains("修士") }
                                        .map { it.name },
                                    joinCommand = if (member) "" else name,
                                    questCommand = if (member)
                                        "做宗门任务" else ""))
                            }
                        state.factionStanding.entries
                            .filter { it.key !in setOf("青云宗", "散修联盟") }
                            .sortedByDescending { it.value }
                            .forEach { (name, standing) ->
                                add(TextFaction(
                                    name = name, kind = "势力",
                                    detail = "与你的往来立场明码；入门/任务须经其真指令，未开放处不摆假钮",
                                    relationText = "立场" + standing))
                            }
                        if (state.martialSectId.isNotBlank()) add(TextFaction(
                            name = "江湖门派", kind = "门派",
                            detail = Jianghu.identityText(state),
                            powerText = "江湖声望" + state.jianghuReputation,
                            questCommand = "门派任务"))
                    },
                    nation = TextNation(
                        name = state.dynastyName,
                        populationText = if (state.populationPool.isNotEmpty())
                            "统计人口池" + state.populationPool.values.sum() +
                                "（" + state.populationPool.size + "地区）"
                            else "",
                        grainTaxText = "欠税" + state.taxDebt + "两" +
                            if (state.taxYear > 0)
                                " · 税年" + state.taxYear else "",
                        prosperityText = "国运" + state.nationalFortune,
                        safetyText = "城镇治安" + state.townSecurity,
                        banditText = "兵祸隐患" + state.hazardWar +
                            " · 灾荒隐患" + state.hazardFamine,
                        cultivationRelationText = Sect.identityText(state),
                        rulerText = state.dynastyName + "建国于" +
                            state.dynastyFoundedYear + "年" +
                            if (state.courtRank > 0)
                                " · 你的官阶" + state.courtRank +
                                    " · 军功" + state.merit else "",
                        recentEvents = state.journal.filter { entry ->
                            listOf("朝廷", "国", "战争", "宗门").any {
                                entry.contains(it) }
                        }.take(5),
                        playerRuled = state.rebelCities > 0
                    ),
                    cultivation = TextCultivationInfo(
                        realmText = Cultivation.realm(state).label + "·" +
                            Cultivation.layer(state) + "层",
                        layer = Cultivation.layer(state),
                        layerMax = 12,
                        layerProgress = (Cultivation.layer(state) - 1) / 12f,
                        techniques = (listOf(state.activeTechnique) +
                            state.techniques).filter { it.isNotBlank() }
                            .distinct(),
                        karmaText = state.karmicDebt.toString() + "/100",
                        breakthroughText = Cultivation.realmText(state),
                        breakthroughCommand = "突破"
                    ),
                    shopName = state.location + " · 集市行情",
                    shopKeeperText = presentPeople.firstOrNull {
                        it.occupation.contains("商") ||
                            it.occupation.contains("掌柜") }
                        ?.let { "在场商贩：" + it.name + "（" +
                            it.occupation + "）· 买卖走引擎成交价/库存结算" }
                        ?: "买卖走引擎成交价/库存结算；不在集市/商铺时引擎明示拒绝",
                    shopItems = state.marketStock.entries
                        .sortedBy { it.key }.take(80).map { entry ->
                            val def = ItemCatalog.find(entry.key)
                            val price = state.marketPrices[entry.key]
                                ?: def?.basePrice ?: 0
                            TextShopItem(
                                name = entry.key,
                                priceText = price.toString() + "两",
                                stock = entry.value,
                                trend = when {
                                    def == null -> ""
                                    price > def.basePrice -> "涨"
                                    price < def.basePrice -> "跌"
                                    else -> "平"
                                },
                                buyCommand = "买" + entry.key,
                                sellCommand = "卖" + entry.key,
                                // 宿主确认数量语法真接线：handleTextCommand
                                // 翻译 买X:N/卖X:N -> 引擎尾随数字。
                                supportsQty = true)
                        },
                    punishment = when {
                        state.captiveUntilDay >= todayAbs -> TextPunishmentInfo(
                            kind = "大牢", title = "身陷囹圄",
                            detail = "被俘/入狱至第" + state.captiveUntilDay +
                                "天（今日第" + todayAbs + "天）",
                            remainingText = "剩" +
                                (state.captiveUntilDay - todayAbs + 1) + "天",
                            progress = 0f,
                            options = listOf(
                                TextOption("交赎金", "银钱换自由", "赎金"),
                                TextOption("逃脱", "趁夜脱身，有风险", "逃脱"),
                                TextOption("休息", "狱中静养", "休息")))
                        state.karmicDebt >= 80 -> TextPunishmentInfo(
                            kind = "心魔", title = "业障缠身",
                            detail = "业障" + state.karmicDebt +
                                "/100（80心魔将至，100到顶绝慧无法突破，须天地灵宝抵消）",
                            remainingText = state.karmicDebt.toString() + "/100",
                            progress = state.karmicDebt / 100f,
                            options = listOf(
                                TextOption("修炼", "原位调息压心魔", "修炼"),
                                TextOption("休息", "静养神魂", "休息")))
                        state.injuryLevel >= 2 -> TextPunishmentInfo(
                            kind = "养伤", title = "伤势未愈",
                            detail = "伤势" + state.injuryLevel +
                                "级，气血" + state.health,
                            remainingText = state.injuryLevel.toString() + "级",
                            progress = state.injuryLevel / 3f,
                            options = listOf(
                                TextOption("看病", "去医馆求医", "看病"),
                                TextOption("休息", "静养恢复", "休息"),
                                TextOption("吃饭", "进食补气血", "吃饭")))
                        else -> null
                    },
                    origins = Origins.ALL.map { def ->
                        TextOrigin(
                            name = def.name,
                            familyText = def.tagline + " · 难度" +
                                def.difficultyStars + def.difficultyLabel,
                            birthplaceText = "起于" + def.startLocation +
                                " · " + def.resourceText,
                            relationsText = def.contactSurface,
                            childhoodText = "身份世界：" + def.world.label +
                                "（" + def.world.focusTitle + "）",
                            command = "出身:" + def.name)
                    },
                    saveSlots = buildList {
                        add(TextSaveSlot(
                            title = "主档",
                            detail = state.name + " · " + state.dateText() +
                                " · " + state.location + " · 第" +
                                state.lifeNumber + "世（行动后自动存档）",
                            loadCommand = "存档:读主档",
                            deleteCommand = "存档:删档"))
                        if (backupPrefs.contains("saveInitialized")) {
                            add(TextSaveSlot(
                                title = "备份档",
                                detail = "上一份可用存档（主档校验失败时自动回退）",
                                loadCommand = "存档:读备份",
                                deleteCommand = ""))
                        }
                        add(TextSaveSlot(
                            title = "立即存档",
                            detail = "点「读档」按钮即手动保存当前人生（主备轮转）",
                            loadCommand = "存档:保存",
                            deleteCommand = ""))
                    },
                    death = if (!state.dead) null else TextDeathInfo(
                        name = state.name,
                        summary = state.deathSummary.ifBlank {
                            Lifespan.lifeSummary(state, "气血耗尽") },
                        causeText = "第" + state.lifeNumber + "世 · " +
                            state.background + " · 卒于" + state.location,
                        ledger = listOf(
                            TextLedgerLine("年龄", state.age.toString() + "岁"),
                            TextLedgerLine("境界",
                                Cultivation.realm(state).label + "·" +
                                    Cultivation.layer(state) + "层"),
                            TextLedgerLine("现银",
                                Money.formatSilver(state.silver)),
                            TextLedgerLine("业障",
                                state.karmicDebt.toString() + "/100"),
                            TextLedgerLine("后代",
                                Succession.livingChildren(state)
                                    .joinToString("、") { it.name }
                                    .ifBlank { "无" })),
                        inheritanceText = state.inheritancePoints.toString() +
                            "点",
                        options = buildList {
                            if (Succession.livingChildren(state).isNotEmpty())
                                add(TextOption("后代承继",
                                    "承继家业与因果", "轮回:heir"))
                            add(TextOption("魂穿转世",
                                "保留前世记忆（识人/功法/地点/恩怨）",
                                "轮回:soul_rebirth"))
                            add(TextOption("夺舍重生",
                                "借宿主之身，神魂排斥", "轮回:soul_possession"))
                            add(TextOption("身穿入世",
                                "此身入新世，户籍语言须适应",
                                "轮回:body_cross"))
                            add(TextOption("全新人生",
                                "无记忆，世界亦新", "轮回:fresh"))
                        }),
                    capacityText = "行囊共" +
                        state.inventory.values.filter { it > 0 }.sum() + "件",
                    versionText = try {
                        "版本 " + context.packageManager.getPackageInfo(
                            context.packageName, 0).versionName
                    } catch (e: Exception) { "" },
                    updateText = "热更新游戏内自动检测（后台下载弹窗提醒）",
                    hasSave = prefs.contains("saveInitialized") ||
                        backupPrefs.contains("saveInitialized"),
                    // ---- batch4 整合宿主契约补齐（README-B 逐项）----
                    worldSeed = TEXT_WORLD_SEED,
                    day = todayAbs.toInt(),
                    hour = state.hour,
                    realmTier = Cultivation.realmIndex(state),
                    identityRank = Diplomacy.horizonLevel(state),
                    self = TextHostSelf(
                        karma = state.karmicDebt.coerceIn(0, 100),
                        notoriety = state.notoriety.coerceIn(0, 100),
                        // 引擎伤势0..3级映射文字账0..100（2级=80养伤）
                        injury = (state.injuryLevel * 40).coerceIn(0, 100),
                        wanted = state.captiveUntilDay >= todayAbs),
                    objectivePlaceName = mainNode?.locationGate ?: "",
                    hazardTags = textHazardTags(state),
                    relationTags = textRelationTags(state),
                    questPlaceNames = setOfNotNull(mainNode?.locationGate),
                    bagSellWired = true,
                    shopTradeWired = true,
                    dialogueNpc = state.people.firstOrNull {
                        it.name == dialogueNpcName }?.let { person ->
                        TextPerson(
                            name = person.name,
                            relationLabel = person.occupation,
                            detail = person.activity,
                            command = "询问" + person.name + "：近况",
                            present = person.location == state.location,
                            id = person.id,
                            occupation = person.occupation,
                            locationName = person.location,
                            favor = state.relationships[person.id]?.closeness
                                ?: person.affinity,
                            grudge = state.relationships[person.id]?.resentment,
                            trust = state.relationships[person.id]?.trust,
                            knownRealmText = knownRealmOf(person))
                    },
                    dialogueLines = dialogueLinesState,
                    // 设置能力位：音量真落 GameSettings+AudioBridge；
                    // 对话Key真落 NpcApiSettings（预填GLM地址模型）；
                    // 时钟开关/难度无真落点（时钟固定流速、难度由
                    // 身份决定）保持未接线明示，不摆假开关。
                    settingsCaps = TextSettingsCaps(
                        volumeWired = true,
                        clockWired = false,
                        difficultyOptions = emptyList(),
                        dialogueModelName = LlmChannel.DEFAULT_MODEL,
                        dialogueKeyWired = true),
                    bugReportCommand = "反馈:bug码"
                    // 未填明示空状态：createInfo（无姓名性别年龄模板
                    // 指令，出身页真开局替代）/combat（无引擎战斗
                    // 状态快照，战斗页空状态+搏斗入口）/
                    // caravanConfirmCommands（组队商队未开放，路线
                    // 自行前往真接线）/secretRealmEntryCommands
                    // （秘境入口指令未核实，入口卡明示）/
                    // nextHourCommand（无已核实推进指令，时钟自动走）
                )),
                textFontScale = gameSettings.textFontScale,
                textNarrativeDetail = gameSettings.textNarrativeDetail,
                textAutoAdvance = gameSettings.textAutoAdvance,
                onCommand = { command ->
                    if (command == "反馈:bug码") copyBugReport()
                    else handleTextCommand(command)
                },
                onExitTextMode = {
                    persistGameSettings(
                        gameSettings.copy(textModeEnabled = false))
                },
                onTextSettingsChange = { fontScale, detail, autoAdvance ->
                    persistGameSettings(gameSettings.copy(
                        textFontScale = fontScale,
                        textNarrativeDetail = detail,
                        textAutoAdvance = autoAdvance))
                },
                textThemeMode = gameSettings.textThemeMode,
                textMotionEnabled = gameSettings.textMotionEnabled,
                textTypingSpeed = gameSettings.textTypingSpeed,
                onTextUiSettingsChange = { uiSettings ->
                    // batch4 整合：音量三滑杆真落 GameSettings，
                    // LaunchedEffect(gameSettings) 同步 AudioBridge。
                    persistGameSettings(gameSettings.copy(
                        textFontScale = uiSettings.fontScale,
                        textNarrativeDetail = uiSettings.narrativeDetail,
                        textAutoAdvance = uiSettings.autoAdvance,
                        textThemeMode = uiSettings.themeMode,
                        textMotionEnabled = uiSettings.motionEnabled,
                        textTypingSpeed = uiSettings.typingSpeed,
                        masterVolume = uiSettings.masterVolume,
                        musicVolume = uiSettings.musicVolume,
                        sfxVolume = uiSettings.sfxVolume))
                },
                textMasterVolume = gameSettings.masterVolume,
                textMusicVolume = gameSettings.musicVolume,
                textSfxVolume = gameSettings.sfxVolume,
                // 对话 Key 专用回调：预填智谱 GLM 地址+模型，用户
                // 只贴 Key，存 NpcApiSettings 加密存储，不进指令流。
                // 连通测试无真实现，不给回调（页面不摆假按钮）。
                onDialogueKeySubmit = { key ->
                    if (key.isNotBlank()) {
                        NpcApiSettings.save(context,
                            LlmChannel.DEFAULT_BASE_URL,
                            LlmChannel.DEFAULT_MODEL, key.trim())
                        apiConfig = NpcApiSettings.loadConfig(context)
                        latestResult = if (apiConfig.enabled) {
                            "对话通道已保存（智谱 GLM Flash 免费版），" +
                                "自由交谈走真模型，数值仍引擎结算。"
                        } else {
                            "Key 未保存完整，继续使用离线语料。"
                        }
                        revision++
                    }
                }
            )
        }
    } else Scaffold(
        // 紧急整改C(安全区): targetSdk36 强制 edge-to-edge(无退出开关), 状态栏/导航栏/
        // 横屏刘海都会压住 HUD。关掉 Scaffold 自带 insets 防双重 padding,
        // 改由根布局与底栏显式 windowInsetsPadding(safeDrawing) 分工。
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            // 空间版首屏：无底栏，世界全屏；其他页保留底栏导航。
            if (selectedTab == AppTab.LIFE && !showLifeDetail) return@Scaffold
            // 游戏式底部导航：字牌+标签，选中金圈（UI_DESIGN §2），不用 Material 胶囊。
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF101613))
                    .border(1.dp, Color(0xFF3A453E))
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                // v0.4.2 横屏为主: 九页底栏直达,不再折叠「更多」
                val primaryTabs = AppTab.values().toList()
                primaryTabs.forEach { tab ->
                    val selected = selectedTab == tab
                    Column(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { contentDescription = "tab-${tab.name}" }
                            .safeClickable("页签-${tab.title}", 300L) {
                            selectedTab = tab
                            showMoreMenu = false
                        }.padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        WanshiNavGlyph(tab.name, selected)
                        Text(tab.title, style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Color(0xFFD8B878) else Color(0xFF9AA79D))
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding)
                // 有底栏时底部 insets 已由底栏承担, 根布局只补上/左右(刘海侧);
                // 全屏场景无底栏时四边全补, 摇杆/右下按钮不进手势导航区。
                .windowInsetsPadding(
                    if (selectedTab != AppTab.LIFE || showLifeDetail)
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
                    else WindowInsets.safeDrawing
                )
        ) {
            // 主场景区+HUD浮层（UI_DESIGN §2/§6超越篇）：画面为主角，
            // 界面随境界眼界演进——凡人朴素、境界越高场景越大饰纹越华。
            val horizonTier = HorizonUi.tier(state)
            val accent = Color(horizonTier.accentArgb)
            val mood = HorizonUi.sceneMood(state)
            if (selectedTab == AppTab.LIFE) Box(
                (if (!showLifeDetail) Modifier.fillMaxWidth().weight(1f)
                else Modifier.fillMaxWidth().height(132.dp))
                    // 屏幕反馈检测观察器: Initial pass 只看不消费, 不抢触摸。
                    .observeTouchFeedback(
                        touchFeedbackHolder,
                        (gameSettings.showTouchFeedback || gameSettings.showTouchZones) && !showLifeDetail && !cleanHud
                    )
            ) {
                // 全程序化场景：建筑/小人群/昼夜光影/天气粒子代码渲染，
                // AI 图不入游戏（用户拍板，ART_BIBLE.md）。
                val frameT = rememberFrameTime(gameSettings.animationsEnabled)
                val perf0 = playerPerf
                val elapsed0 = if (perf0 == null) 99f else
                    (System.currentTimeMillis() - playerPerfStartMs) / 1000f
                // 单轨坐标:渲染位置永远=真实playerX/playerY,演出只决定动作。
                // 旧版frameAt插值另一套坐标,走位结束/摇杆打断即snap瞬移。
                val pf0 = PlayerPerformance.Frame(playerX, playerY, playerFacingState,
                    moveSpeedMs > 0.05f,
                    when {
                        moveSpeedMs > 0.05f -> Crowd.CrowdAction.WALK
                        perf0 != null -> PlayerPerformance.frameAt(perf0, elapsed0).action
                        else -> Crowd.CrowdAction.TALK
                    })
                // 自动寻路(点任务目标/点地共用):A*沿路前往,摇杆随时打断
                fun startRoute(gx: Float, gy: Float, label: String) {
                    val seed = (WorldGen.worldSeed(state.name + state.lifeNumber) xor
                        state.location.hashCode()).let { ((it % 100000) + 100000) % 100000 + 1 }
                    val winter = Seasons.of(state).season == Seasons.Season.WINTER ||
                        Weather.of(state) == Weather.Kind.SNOW
                    val route = PathSpeed.route(seed,
                        1.4 + playerX * 33.0, 3.8 + (playerY - 0.58) * 57.0,
                        1.4 + gx * 33.0, 3.8 + (gy - 0.58) * 57.0, winter)
                    if (route != null) {
                        playerPerf = null; pathRoute = route; pathDistM = 0f
                        pathFollower = VillageWalk.RouteFollower(route)
                        pathDestX = gx; pathDestY = gy; pathRepaths = 0
                        latestResult = "自动寻路前往" + label + "，沿路前往（" +
                            route.lengthM.toInt() + "m，摇杆可打断）"
                    } else latestResult = "那里走不通。"
                    revision++
                }
                // P0 真3D主画面: Filament GPU 村落替换手绘 IsoScene (失败回退手绘)
                Village3DScene(
                    state = state, tSec = sceneTimeSec,
                    modifier = Modifier.fillMaxSize(),
                    crowdTier = if (gameSettings.animationsEnabled) gameSettings.qualityTier + 1 else 1,
                    highlightSeed = highlightCrowdSeed,
                    onCrowdTap = { agent ->
                        // 紧急整改C: 面板/菜单展开时点场景=点外关闭, 不交谈不移动。
                        if (showControlPanel || showMoreMenu) {
                            showControlPanel = false; showMoreMenu = false
                            return@Village3DScene
                        }
                        highlightCrowdSeed = agent.seed
                        // 点选只选中: 互动/攻击走技能键查距离, 不隔街直接对话绕过门控。
                        selectedTargetName = agent.name
                        latestResult = Crowd.describe(agent, state.location) +
                            // 他人境界只显示上次所知标记，不直露（SenseProbe）。
                            (if (agent.eventTag.startsWith("修士可见"))
                                " " + SenseProbe.knownText(state, "vis:" + agent.name) + "。"
                            else "") +
                            "（走近后点互动搭话）"
                        if (agent.eventTag.isNotEmpty()) {
                            state.journal.add(0, state.dateText() + " · " + latestResult)
                            save()
                        }
                        revision++
                    },
                    playerAgent = if (selectedTab == AppTab.LIFE)
                        PlayerPerformance.playerAgent(state.name, state.background, pf0.action)
                    else null,
                    playerX = pf0.x, playerY = pf0.y, playerFacing = pf0.facing,
                    onGroundTap = { gx, gy ->
                        // 紧急整改C: 面板/菜单展开时点场景=点外关闭, 不触发寻路移动。
                        if (showControlPanel || showMoreMenu) {
                            showControlPanel = false; showMoreMenu = false
                            return@Village3DScene
                        }
                        val seed = (WorldGen.worldSeed(state.name + state.lifeNumber) xor
                            state.location.hashCode())
                            .let { ((it % 100000) + 100000) % 100000 + 1 }
                        val winter = Seasons.of(state).season == Seasons.Season.WINTER ||
                            Weather.of(state) == Weather.Kind.SNOW
                        val route = PathSpeed.route(seed,
                            1.4 + playerX * 33.0, 3.8 + (playerY - 0.58) * 57.0,
                            1.4 + gx * 33.0, 3.8 + (gy - 0.58) * 57.0, winter)
                        if (route != null) {
                            playerPerf = null
                            pathRoute = route; pathDistM = 0f
                            pathFollower = VillageWalk.RouteFollower(route)
                            pathDestX = gx; pathDestY = gy; pathRepaths = 0
                            latestResult = "沿路前往（" + route.lengthM.toInt() + "m，主街占比" +
                                (route.streetShare * 100).toInt() + "%，摇杆可打断）"
                        } else latestResult = "那里走不通。"
                        revision++
                    },
                    pathIso = pathRoute?.points?.map { it.x.toFloat() to it.y.toFloat() }
                        ?: emptyList(),
                    playerSpeedMs = moveSpeedMs,
                    camZoom = camZoom, camPanX = camPanX, camPanY = camPanY,
                    camAzimuthDeg = camAzimuth, camPitch = camPitch,
                    playerAltM = playerAltM + jumpState.altM,
                    // 玩家动作进 3D 层: 修炼打坐引气+阵法 / 战斗飞剑, 姿态与特效同场景
                    playerAction = when {
                        // 空中优先于移动: 跳跃物理已真接 (jumpState.altM), 姿态17收腿。
                        !jumpState.grounded -> 17 // GaitPose.ACTION_JUMP
                        perf0?.kind == PlayerPerformance.Kind.DODGE -> 13
                        moveSpeedMs > 0.05f -> 0 // GaitPose.ACTION_WALK
                        perf0?.kind == PlayerPerformance.Kind.CULTIVATE -> 2
                        perf0?.kind == PlayerPerformance.Kind.COMBAT -> 1
                        perf0?.kind == PlayerPerformance.Kind.GATHER -> 9
                        perf0?.kind == PlayerPerformance.Kind.CHOP -> 10
                        perf0?.kind == PlayerPerformance.Kind.CAST -> 11
                        perf0?.kind == PlayerPerformance.Kind.BLOCK -> 12
                        perf0?.kind == PlayerPerformance.Kind.BOW -> 14
                        perf0?.kind == PlayerPerformance.Kind.EAT -> 15
                        perf0?.kind == PlayerPerformance.Kind.READ -> 16
                        perf0?.kind == PlayerPerformance.Kind.REST -> 7
                        perf0?.kind == PlayerPerformance.Kind.LABOR -> 5
                        perf0?.kind == PlayerPerformance.Kind.TALK -> 4
                        else -> 8
                    },
                    onTransform = { zoomChange, panX, panY, rotation ->
                        // CameraController 统一变换: 右半屏拖屏转镜头, 双指捏合, 跟随不漂移
                        val cam = CameraController.applyDragPinch(
                            CameraState(camZoom, camAzimuth, camPitch),
                            zoomChange, panX, panY, rotation)
                        camZoom = cam.zoom; camAzimuth = cam.azimuthDeg; camPitch = cam.pitch
                        camPanX = 0f; camPanY = 0f
                    },
                    hudPanelOpen = showControlPanel || showMoreMenu,
                    onTargetDistance = { d -> selectedDistM = d },
                    studySnapshot = StudySet.snapshot(studyState, studyTilt),
                    onStudyDistance = { d -> studyDistM = d },
                    onBootProgress = onBootProgress
                )
                // B3 ui接线: NormalGameHudLayout 布局引擎(右上地图+菜单/左下摇杆/
                // 右下动作/中央留世界)。mode 映射: 菜单/视角面板开=MENU, 自由输入开
                // (现无独立对话UI状态, 以此为对话开)=DIALOGUE, 修炼演出中=CULTIVATE,
                // 其余按 HudModes 计划分 COMBAT/INTERACT/EXPLORE。顶簇(地图/菜单/
                // 任务/时辰/目标条)读 placement() 矩形放置; 摇杆/动作簇读 visible()
                // 门控挂载(其矩形仍由 HudLayoutV2.layout 同源槽位给出)。帧率/触摸
                // 调试浮层与 cleanHud 不动。
                val hudPlanEarly = HudModes.plan(selectedTargetName, selectedDistM,
                    VillageLoop.ATTACK_RANGE_M, VillageLoop.INTERACT_RANGE_M,
                    state.stamina, trayExpanded = showActionTray)
                val hudMode = when {
                    showMoreMenu || showControlPanel -> HudLayoutV2.Mode.MENU
                    showFreeInput -> HudLayoutV2.Mode.DIALOGUE
                    perf0?.kind == PlayerPerformance.Kind.CULTIVATE ->
                        HudLayoutV2.Mode.CULTIVATE
                    hudPlanEarly.showAttack -> HudLayoutV2.Mode.COMBAT
                    hudPlanEarly.showInteract -> HudLayoutV2.Mode.INTERACT
                    else -> HudLayoutV2.Mode.EXPLORE
                }
                val hudVisible = NormalGameHudLayout.visible(hudMode)
                val hudRects = NormalGameHudLayout.placement(screenWDp, screenHDp, hudMode)
                // 摇杆被情境藏起(菜单/对话/修炼)或横竖屏切换时清残余向量,
                // 防 unmount 后 joyDx 残留导致无按键自走。
                LaunchedEffect(hudMode) {
                    if (NormalGameHudLayout.Element.JOYSTICK !in hudVisible) {
                        joyDx = 0f; joyDy = 0f; joyActive = false
                    }
                }
                LaunchedEffect(screenWDp, screenHDp) {
                    joyDx = 0f; joyDy = 0f; joyActive = false
                }
                // 玩家小人已进 IsoScene 骨骼渲染（金圈+名牌避让）。
                // 不再全屏压暗渐变(实机判定黑条压画面);HUD各自带底衬。
                // HUD V2: 顶部状态胶囊完整显示姓名/境界/层数/气血/体力/银钱，
                // 整块可点直接进角色页，不再把角色入口藏进菜单。
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.widthIn(max = HudLayoutV2.statusMaxWidthDp(screenWDp).dp)
                            .clip(RoundedCornerShape(4.dp))
                            // 无硬边框：左实右渐隐的深色底衬 + 文字阴影，亮暗场景都可读。
                            .background(Color(0xD90D1611), RoundedCornerShape(10.dp))
                            .safeClickable("状态胶囊", 300L) {
                                showMoreMenu = false; showControlPanel = false
                                selectedTab = AppTab.CHARACTER
                            }
                            .semantics { contentDescription = "角色面板，点按查看完整角色信息" }
                            .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)) {
                        // 左侧 2dp 暗金竖线标出状态仪起点，代替整圈描边。
                        Box(Modifier.width(2.dp).height(36.dp)
                            .background(HudC(HudTokens.BORDER_GOLD)))
                        ProceduralAvatar(state.name,
                            Modifier.size(30.dp).clip(CircleShape)
                                .border(horizonTier.borderDp.dp, accent, CircleShape))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(state.name + " · " + Cultivation.realm(state).label +
                                        "·" + Cultivation.layer(state) + "层",
                                    color = HudC(HudTokens.TEXT_MAIN),
                                    style = MaterialTheme.typography.titleSmall.copy(shadow = HudTextShadow),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                Text("角色 ›", color = HudC(HudTokens.QUEST_GOLD),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                val hpFrac = (state.health / 100f).coerceIn(0f, 1f)
                                // 缓冲层：受击后旧血量停留 350ms 再收拢。
                                var hpBuffer by remember { mutableFloatStateOf(hpFrac) }
                                LaunchedEffect(state.health) {
                                    if (hpFrac >= hpBuffer) hpBuffer = hpFrac
                                    else {
                                        delay(HudTokens.HP_BUFFER_DELAY_MS)
                                        hpBuffer = hpFrac
                                    }
                                }
                                val hpBufferShown by animateFloatAsState(
                                    hpBuffer, tween(HudTokens.HP_BUFFER_ANIM_MS))
                                val lowBreath by rememberInfiniteTransition().animateFloat(
                                    1f,
                                    if (HudTokens.hpState(hpFrac) == HudTokens.HpState.LOW) 0.55f else 1f,
                                    infiniteRepeatable(tween(700), RepeatMode.Reverse))
                                HudBar(hpFrac, hpBufferShown, HudC(HudTokens.HP_A), HudC(HudTokens.HP_B),
                                    HudTokens.HP_BAR_W_DP.toInt(), lowBreath)
                                Text(state.health.toString(), color = HudC(HudTokens.TEXT_NUM),
                                    style = MaterialTheme.typography.labelSmall)
                                val staminaCap = LifeCycle.staminaCap(state)
                                val staminaFrac = if (staminaCap > 0)
                                    HudTapGuard.sanitizeFraction(state.stamina / staminaCap.toFloat())
                                else 0f
                                HudBar(staminaFrac, staminaFrac,
                                    HudC(HudTokens.STAMINA_A), HudC(HudTokens.STAMINA_B),
                                    HudTokens.STAMINA_BAR_W_DP.toInt())
                                Text(state.stamina.toString(), color = HudC(HudTokens.TEXT_NUM),
                                    style = MaterialTheme.typography.labelSmall)
                                Text("修为" + state.cultivation + " · 银" + state.silver,
                                    color = HudC(HudTokens.TEXT_WEAK),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                // B3 ui接线: 时辰排小地图左侧、菜单贴右上角, 矩形读布局引擎;
                // placement() 已按 visible(mode) 过滤, 无矩形即不挂载。
                if (screenWDp >= 640f && NormalGameHudLayout.Element.CLOCK in hudVisible) // delta(ui): 窄屏<640dp时辰让位防压状态胶囊/截断
                hudRects[NormalGameHudLayout.Element.CLOCK]?.let { r ->
                    ResourcePill("时", state.location + " " + state.hour.toString().padStart(2, '0') + "时 · " + Weather.of(state).label,
                        modifier = Modifier.align(Alignment.TopStart)
                            .offset(x = r.left.dp, y = r.top.dp)
                            .widthIn(max = r.width.dp))
                }
                // 行囊快捷键：☰ 左侧同排 44dp「囊」直达 BAG，走 safeClickable 隔离防抖，
                // 不动摇杆/技能弧/小地图坐标；MENU 矩形左侧无 48dp 空位则不挂载防硬叠
                if (NormalGameHudLayout.Element.MENU in hudVisible)
                hudRects[NormalGameHudLayout.Element.MENU]?.let { r ->
                        if (r.left >= 48f) Box(
                            Modifier.align(Alignment.TopStart)
                                .offset(x = (r.left - 48f).dp, y = r.top.dp)
                                .size(44.dp).clip(CircleShape)
                                .semantics { contentDescription = "打开行囊" }
                                .safeClickable("行囊", 300L) { selectedTab = AppTab.BAG },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(HudTokens.MENU_VISUAL_DP.dp).clip(CircleShape)
                                .background(Color(0x8C0A1016))
                                .border(1.dp, HudC(HudTokens.BORDER_GOLD), CircleShape),
                                contentAlignment = Alignment.Center) {
                                Text("囊", color = HudC(HudTokens.TEXT_MAIN),
                                    style = MaterialTheme.typography.titleSmall)
                            }
                        }
                        Box(
                            // 可点区域 44dp；视觉 30dp（规格的 30dp 只作视觉尺寸）。
                            Modifier.align(Alignment.TopStart)
                                .offset(x = r.left.dp, y = r.top.dp)
                                .size(width = r.width.dp, height = r.height.dp).clip(CircleShape)
                                .semantics { contentDescription = "打开功能菜单（地图/角色/行囊/纪事/设置）" }
                                .safeClickable("菜单", 300L) {
                                    showMoreMenu = !showMoreMenu
                                    lastHudToggleMs = System.currentTimeMillis()
                                    if (showMoreMenu) showControlPanel = false
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(HudTokens.MENU_VISUAL_DP.dp).clip(CircleShape)
                                .background(Color(0x8C0A1016))
                                .border(1.dp, HudC(HudTokens.BORDER_GOLD), CircleShape),
                                contentAlignment = Alignment.Center) {
                                Text("☰", color = HudC(HudTokens.TEXT_MAIN),
                                    style = MaterialTheme.typography.titleSmall)
                            }
                        }
                }
                // 空间版首屏：无对话卡、无按钮墙。结果只作一条小字浮签，
                // 交谈靠点场景里的人/互动键，行动靠摇杆走动触发。
                // 结果横幅改顶部浮签（状态胶囊下方居中）：旧版底84dp正压玩家
                // 本体与名牌（2026-12-21真机截图轮回横幅压人）。输入框仍留底部。
                if (selectedTab == AppTab.LIFE && !showLifeDetail &&
                    HUDLayout.visibility(
                        ContextActions.contextOf(selectedTargetName, false), immersiveHud
                    ).resultLine &&
                    (moveLabel.isNotEmpty() || latestResult.isNotEmpty())) {
                    Column(
                        Modifier.align(Alignment.TopCenter)
                            .padding(top = 56.dp)
                            .widthIn(max = 420.dp)
                            .consumeHudTouches(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (moveLabel.isNotEmpty()) Text(moveLabel,
                            color = Color(0xFFFFD76A),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.background(Color(0x800D1210), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp))
                        // batch2b: 结果浮签至少 3 行, 点按展开全文(限高滚动)/再点收起,
                        // 右侧 ✕ 关闭; 旧版 maxLines=1 把对话/战斗/任务长文截成一行。
                        if (latestResult.isNotEmpty() &&
                            latestResult != resultDismissedText) Row(
                            Modifier.background(Color(0xD90D1210), RoundedCornerShape(12.dp))
                                .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(latestResult, color = HudC(HudTokens.TEXT_MAIN),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = if (resultExpanded) Int.MAX_VALUE else 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Visible,
                                modifier = Modifier.weight(1f)
                                    .heightIn(max = if (resultExpanded) 180.dp else 72.dp)
                                    .then(if (resultExpanded)
                                        Modifier.verticalScroll(rememberScrollState())
                                        else Modifier)
                                    .semantics { contentDescription = "行动结果，点按展开或收起" }
                                    .safeClickable("结果浮签展开", 200L) {
                                        resultExpanded = !resultExpanded })
                            Text("✕", color = HudC(HudTokens.TEXT_MAIN),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.size(44.dp)
                                    .semantics { contentDescription = "关闭行动结果" }
                                    .safeClickable("结果浮签关闭", 200L) {
                                        resultDismissedText = latestResult
                                        resultExpanded = false }
                                    .padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
                if (selectedTab == AppTab.LIFE && !showLifeDetail &&
                    HUDLayout.visibility(
                        ContextActions.contextOf(selectedTargetName, false), immersiveHud
                    ).resultLine &&
                    showFreeInput) {
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .offset(x = HudLayoutV2.resultCenterOffsetDp(screenWDp).dp)
                            .fillMaxWidth(HudLayoutV2.resultWidthFraction(screenWDp))
                            .padding(bottom = HudLayoutV2.resultBottomDp(screenWDp).dp) // 中带对齐让开摇杆/按钮簇，窄屏抬过摇杆区
                            .consumeHudTouches(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showFreeInput) Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = action, onValueChange = { action = it },
                                modifier = Modifier.weight(1f)
                                    .semantics { contentDescription = "自由行动输入框" }
                                    .background(Color(0xCC0D1210), RoundedCornerShape(10.dp)),
                                placeholder = { Text("自由行动…") },
                                singleLine = true
                            )
                            WanshiActionButton("执行", Modifier.width(64.dp), debounceMs = 0L) { runAction() }
                        }
                    }
                }
                if (selectedTab == AppTab.LIFE && !showLifeDetail) {
                    // B3 ui接线后: 小地图/任务条在右上簇(布局引擎矩形),
                    // 暂停/倍速/视角/反馈收进 ☰ 菜单与展开面板, 功能不删。
                    val toggleFlight: () -> Unit = {
                        // 紧急整改C: 600ms 内重复切换直接忽略(防连点误触)。
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastFlightToggleMs < 600L) {
                            // 防抖期内不执行
                        } else if (!flying) {
                            lastFlightToggleMs = nowMs
                            if (Cultivation.realm(state).label.contains("凡人")) {
                                latestResult = "凡人无御器之能——先入炼气，或学轻功。"
                            } else { flying = true; latestResult = "御器而起。" }
                        } else {
                            lastFlightToggleMs = nowMs
                            val seed = (WorldGen.worldSeed(state.name +
                                state.lifeNumber) xor state.location.hashCode())
                                .let { ((it % 100000) + 100000) % 100000 + 1 }
                            val terrain = PathSpeed.terrainAt(seed,
                                1.4 + playerX * 33.0,
                                3.8 + (playerY - 0.58) * 57.0, false)
                            when (TimeFlight.landing(terrain,
                                PathSpeed.isBlocked(seed,
                                    1.4 + playerX * 33.0,
                                    3.8 + (playerY - 0.58) * 57.0), false)) {
                                TimeFlight.LandVerdict.OK -> {
                                    flying = false; latestResult = "稳稳落地。"
                                }
                                TimeFlight.LandVerdict.WATER ->
                                    latestResult = "下方是水，换个落点。"
                                else -> latestResult = "下方有障碍，不能落。"
                            }
                        }
                        revision++
                    }
                    // 帧率 HUD: 左上小字(FPS/帧时间/绘耗时/batches), 小地图已移右上;
                    // 默认开便于真机验收卡顿; 设置-画面或菜单可关, 选择持久化。
                    // diag 公共段每帧更新 (关时不拼装); cleanHud 由 hud A段 extra 接线。
                    if (FrameDiag.enabled) FrameDiag.common =
                        "camPitch=${"%.2f".format(camPitch)} camZoom=${"%.2f".format(camZoom)} " +
                        "camAz=${camAzimuth.toInt()} restoredPitch=${"%.2f".format(restoredPitch)} " +
                        "restoredZoom=${"%.2f".format(restoredZoom)} restoredAz=${restoredAz.toInt()} " +
                        "restoreSource=$restoreSource " +
                        "zones=${if (gameSettings.showTouchZones) "on" else "off"} " +
                        "zonesSource=${SettingsSources.zones} " +
                        "fpsHud=${if (gameSettings.showFpsHud) "on" else "off"} " +
                        "fpsHudSource=${SettingsSources.fpsHud} " +
                        "touchFb=${if (gameSettings.showTouchFeedback) "on" else "off"} " +
                        "touchFbSource=${SettingsSources.touchFb} cleanHud=${if (cleanHud) "on" else "off"} " +
                        "hour=${state.hour} weather=${Weather.of(state).name}"
                    if (FrameDiag.enabled) DiagFrameOverlay(
                        modifier = Modifier.align(Alignment.BottomStart)
                            .padding(start = 8.dp, bottom = 8.dp))
                    FpsHudOverlay(
                        enabled = gameSettings.showFpsHud && !cleanHud,
                        modifier = Modifier.align(Alignment.TopStart)
                            .padding(start = 8.dp, top = 60.dp)
                            .widthIn(max = 150.dp),
                        expanded = debugExpanded,
                        touchText = touchFeedbackHolder.panelText,
                        onToggle = { debugExpanded = !debugExpanded },
                        onLongPress = copyBugReport
                    )
                    // B3 ui接线: 64dp 圆形小地图 = 大地图直达按钮, 排菜单左侧;
                    // 任务条排小地图下方右对齐。矩形读 NormalGameHudLayout。
                    if (NormalGameHudLayout.Element.MINIMAP in hudVisible)
                    hudRects[NormalGameHudLayout.Element.MINIMAP]?.let { r ->
                    Box(
                        Modifier.align(Alignment.TopStart)
                            .offset(x = r.left.dp, y = r.top.dp)
                            .size(width = r.width.dp, height = r.height.dp)
                                .clip(CircleShape)
                                .background(HudC(HudTokens.MINIMAP_BG))
                                .border(1.dp, HudC(HudTokens.BORDER_GOLD_HI), CircleShape)
                                .semantics { contentDescription = "打开大地图" }
                                .safeClickable("小地图", 300L) {
                                    showMoreMenu = false; showControlPanel = false
                                    selectedTab = AppTab.WORLD
                                }
                                .padding(2.dp)
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val mw = size.width; val mh = size.height
                                // batch2b 小地图去假: 场景层无真地理坐标数据可接
                                // (河/路/建筑散点/任务菱形旧版全是装饰假图, 审计 F4),
                                // 降级为大地图入口——只画宣纸底+玩家真位置箭头
                                // (pf0 场景归一化坐标)+北向+「地图 ›」, 不画假地形假任务点。
                                // 真任务标记在大地图页(WorldScreen 按 objective 匹配真地点)。
                                drawRect(Color(0xFFCFC39E))
                                drawCircle(Color(0xFF9DB27E), radius = mw * 0.34f,
                                    center = Offset(mw * 0.5f, mh * 0.5f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
                                val px = mw * pf0.x.coerceIn(0.12f, 0.88f)
                                val py = mh * (1f - pf0.y.coerceIn(0.4f, 1.05f) + 0.4f).coerceIn(0.12f, 0.88f)
                                val arrow = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(px, py - 6f); lineTo(px + 4.5f, py + 4f)
                                    lineTo(px, py + 2f); lineTo(px - 4.5f, py + 4f); close()
                                }
                                drawPath(arrow, HudC(HudTokens.TEXT_MAIN))
                                drawPath(arrow, HudC(HudTokens.INK_SLOT),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
                            }
                            Text("北", color = HudC(HudTokens.TEXT_SUB),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = 3.dp))
                            Text("地图 ›", color = HudC(HudTokens.TEXT_MAIN),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)
                                    .background(HudC(HudTokens.BUBBLE_BG), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp))
                        }
                    }
                    if (NormalGameHudLayout.Element.QUEST in hudVisible &&
                        HUDLayout.visibility(
                            ContextActions.contextOf(selectedTargetName, false),
                            immersiveHud).questTracker)
                    hudRects[NormalGameHudLayout.Element.QUEST]?.let { r ->
                        Text("◆ " + MainQuestEngine.objective(state.mainQuestStage),
                            color = HudC(HudTokens.TEXT_MAIN),
                            style = MaterialTheme.typography.labelMedium.copy(shadow = HudTextShadow),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            // 任务追踪：左实右渐隐、无硬边框；放宽到 420dp 少截字。
                            // 热区≥44dp (F5 同口径): 旧版字高+7dp 内边距约34dp, 横屏易误触小地图
                            modifier = Modifier.align(Alignment.TopStart)
                                .offset(x = r.left.dp, y = r.top.dp)
                                .width(r.width.dp).heightIn(min = r.height.dp)
                                .semantics { contentDescription = "任务目标自动寻路" }
                                .background(Color(0xD90D1611), RoundedCornerShape(8.dp))
                                .safeClickable("任务条", 300L) {
                                    // batch2b 真导航: 目标地点从 objective 匹配真地点名
                                    // (与 batch2 地图 WorldScreen 同口径同名单), 旧版写死
                                    // (0.70,0.70) 假导航删除。异地走引擎旅行结算
                                    // (runAction「去X」, 与地图前往同一路径, 耗时/体力/
                                    // 拒绝原因进结果横幅); 已在目标地/匹配不到明示不导航。
                                    val objective = MainQuestEngine.objective(state.mainQuestStage)
                                    val questPlace = listOf("北境边塞", "临江府", "修仙坊市",
                                        "东海渔港", "青河县", "集市", "镇外田地", "柳溪镇",
                                        "山中古观", "溪边", "山林", "南疆药谷")
                                        .firstOrNull { objective.contains(it) }
                                    when {
                                        questPlace == null -> {
                                            latestResult = "当前目标「" + objective +
                                                "」未指向已知地点，无法自动导航；点征途页看详情。"
                                            revision++
                                        }
                                        questPlace == state.location -> {
                                            latestResult = "目标就在" + questPlace +
                                                "，你已在此地，按目标行事即可。"
                                            revision++
                                        }
                                        else -> runAction("去" + questPlace)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 12.dp))
                    }
                    // 选中条: 名字+距离+可及判定, 互动攻击门控一眼可见。
                    if (selectedTargetName != null &&
                        NormalGameHudLayout.Element.TARGET_BAR in hudVisible)
                    hudRects[NormalGameHudLayout.Element.TARGET_BAR]?.let { r ->
                    Text(
                        selectedTargetName + " · " +
                            VillageLoop.rangeText(selectedDistM, VillageLoop.INTERACT_RANGE_M) +
                            " · " +
                            HudModes.plan(selectedTargetName, selectedDistM,
                                VillageLoop.ATTACK_RANGE_M, VillageLoop.INTERACT_RANGE_M,
                                state.stamina).hint,
                        color = HudC(HudTokens.TEXT_MAIN),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.TopStart)
                            .offset(x = r.left.dp, y = r.top.dp)
                            .widthIn(max = r.width.dp)
                            .consumeHudTouches()
                            .background(HudC(HudTokens.TARGET_BG), RoundedCornerShape(4.dp))
                            .border(1.dp, HudC(HudTokens.DANGER), RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                    // HUD V2: 暂停/倍速/视角/反馈已收进 ☰ 菜单；只有御器飞行中
                    // 才临时出现「落地」键与高度读数，落地即消失。
                    if (flying || playerAltM > 0.5f) Row(
                        Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = ((hudRects[NormalGameHudLayout.Element.QUEST]?.bottom ?: 144f) + 8f).dp), // delta(ui)裁决: 动态任务条底+8,无矩形(战斗/菜单)回退144+8=152
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (playerAltM > 0.5f) Text(playerAltM.toInt().toString() + "m",
                            color = Color(0xFFFFD76A),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.background(Color(0x990D1210),
                                RoundedCornerShape(7.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp))
                        if (flying) HudChip("落地",
                            Modifier.size(width = HUDLayout.touchDp(44f, hudButtonScale).dp,
                                height = HUDLayout.touchDp(44f, hudButtonScale).dp),
                            selected = true, warn = true) { toggleFlight() }
                    }
                    // 展开态面板: 从 ☰ 菜单「视角控制」打开，倍速全档/视角/起飞/旋转俯角全保留。
                    if (showControlPanel) Column(
                        Modifier.align(Alignment.TopEnd)
                            .padding(end = 8.dp, top = 58.dp)
                            .heightIn(max = HudLayoutV2.panelMaxHeightDp(screenHDp).dp)
                            .verticalScroll(rememberScrollState())
                            .background(Color(0xD90D1210), RoundedCornerShape(12.dp))
                            .border(1.dp, Color(0x55D8B878), RoundedCornerShape(12.dp))
                            .consumeHudTouches()
                            .padding(6.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            // 时间流速统一固定:现实5分钟=游戏1天,无倍速/暂停档
                            HudChip("时速固定·5分=1天", selected = true) { }
                            HudChip("收起") { showControlPanel = false }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            HudChip("真3D样板") {
                                context.startActivity(android.content.Intent(
                                    context, com.wanshi.game.render3d.FilamentSliceActivity::class.java))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            for (label in listOf("俯瞰", "街景", "近景")) {
                                HudChip(label) {
                                    val cam = CameraController.preset(label)
                                    camZoom = cam.zoom; camAzimuth = cam.azimuthDeg
                                    camPitch = cam.pitch; camPanX = 0f; camPanY = 0f
                                }
                            }
                            HudChip(
                                if (flying) "落地" else if (flightArmed) "确认起飞？" else "起飞",
                                selected = flying || flightArmed,
                                warn = flying || flightArmed
                            ) {
                                // 紧急整改C: 起飞二次确认防面板误触; 落地单点即落。
                                if (flying) toggleFlight()
                                else if (flightArmed) { flightArmed = false; toggleFlight() }
                                else flightArmed = true
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            for ((label, act) in listOf<Pair<String, () -> Unit>>(
                                "左旋" to { camAzimuth = CameraController.rotate(
                                    CameraState(camZoom, camAzimuth, camPitch), -15f).azimuthDeg },
                                "右旋" to { camAzimuth = CameraController.rotate(
                                    CameraState(camZoom, camAzimuth, camPitch), 15f).azimuthDeg },
                                "俯角+" to { camPitch = CameraController.pitchBy(
                                    CameraState(camZoom, camAzimuth, camPitch), 0.08f).pitch },
                                "俯角-" to { camPitch = CameraController.pitchBy(
                                    CameraState(camZoom, camAzimuth, camPitch), -0.08f).pitch },
                                "正南" to { val cam = CameraController.preset("正南")
                                    camAzimuth = cam.azimuthDeg; camPitch = cam.pitch }
                            )) {
                                HudChip(label) { act() }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            HudChip(if (immersiveHud) "沉浸开" else "沉浸关",
                                selected = immersiveHud) { immersiveHud = !immersiveHud }
                            HudChip("按键" + (hudButtonScale * 100).toInt() + "%") {
                                hudButtonScale = HUDLayout.clampButtonScale(
                                    if (hudButtonScale >= 1.29f) 1f else hudButtonScale + 0.1f)
                                prefs.edit().putFloat("hudButtonScale", hudButtonScale).apply()
                            }
                            HudChip("透明" + (hudOpacity * 100).toInt() + "%") {
                                hudOpacity = HUDLayout.clampOpacity(
                                    if (hudOpacity <= 0.4f) 1f else hudOpacity - 0.2f)
                                prefs.edit().putFloat("hudOpacity", hudOpacity).apply()
                            }
                        }
                    }
                    // 王者世界/开放世界手游布局:左下浮动摇杆(落指为原点,推满疾走);
                    // 对话/菜单/修炼情境按 visible(mode) 不挂载。
                    if (NormalGameHudLayout.Element.JOYSTICK in hudVisible) Box(
                        Modifier.align(Alignment.BottomStart)
                            .fillMaxWidth(HUDLayout.JOYSTICK_ZONE_WIDTH_FRACTION).height(HUDLayout.JOYSTICK_ZONE_HEIGHT_DP.dp)
                            .semantics { contentDescription = "摇杆" }
                            // 注意: 这里绝不能挂 consumeHudTouches()。屏障与手势同节点时
                            // 屏障先消费 down/move, 手势永远起不来——2026-12-17真机
                            // "无法移动"根因。手势自身 consume, 场景靠 isConsumed 忽略。
                            // B3 input接线: 自管指针所有权替代 detectDragGestures。
                            // 旧版: ①clampOrigin从未接线,拖出1.35R回拉死行程;
                            // ②第二指被忽略,主指抬起即清零且不接管(多指失灵);
                            // ③touch slop后才锚原点,轻推方向被slop吃掉。
                            // key 含屏宽高: 横竖屏切换重启手势, tracker 区尺寸不 stale
                            // (残余 joy 向量由上方 LaunchedEffect 同步清零)。
                            .pointerInput(screenWDp, screenHDp, gameSettings.joyScale) {
                                val radiusPx = Controls.JOY_RADIUS_DP * gameSettings.joyScale * density
                                val tracker = JoystickPointerTracker(
                                    radiusPx, size.width.toFloat(), size.height.toFloat())
                                fun publish() {
                                    val v = tracker.vector
                                    joyActive = tracker.active
                                    val sens = gameSettings.joySensitivity
                                    joyDx = (v.x * sens).coerceIn(-1f, 1f)
                                    joyDy = (v.y * sens).coerceIn(-1f, 1f)
                                    joyOriginX = tracker.origin.x / density
                                    joyOriginY = (size.height - tracker.origin.y) / density
                                    if (v.x != 0f || v.y != 0f) {
                                        playerPerf = null; pathRoute = null // 摇杆打断寻路 (L28 follower/dest 同清)
                                        pathFollower = null; pathDestX = null; pathDestY = null
                                    }
                                }
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        for (change in event.changes) {
                                            val wasActive = tracker.active
                                            val pos = BbVec2(change.position.x, change.position.y)
                                            val id = change.id.value
                                            when {
                                                change.changedToDown() ->
                                                    tracker.onDown(id, pos, change.uptimeMillis)
                                                // delta(input): CANCEL(来电/手势导航)也清零/转移;
                                                // changedToUp()对cancel为false,故用OrCanceled区分
                                                (change.previousPressed && !change.pressed) ->
                                                    tracker.onUp(id, change.uptimeMillis,
                                                        canceled = !change.changedToUp())
                                                change.pressed ->
                                                    tracker.onMove(id, pos, change.uptimeMillis)
                                            }
                                            // wasActive: 主指抬起的 up 也消费, 防场景误判点地寻路
                                            if (wasActive || tracker.active) change.consume()
                                        }
                                        publish()
                                    }
                                }
                            }
                    ) {
                        // 摇杆底盘:未触摸时停在左下默认位,触摸时跟到落指处
                        Box(
                            Modifier.align(Alignment.BottomStart)
                                .offset(x = (joyOriginX - 46f * gameSettings.joyScale).dp,
                                    y = -(joyOriginY - 46f * gameSettings.joyScale).dp)
                                .size((92f * gameSettings.joyScale).dp).clip(CircleShape)
                                .background(HudC(if (joyActive) HudTokens.JOYSTICK_BASE_ACTIVE
                                    else HudTokens.JOYSTICK_BASE_IDLE))
                                .border(1.dp, HudC(HudTokens.BORDER_GOLD), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier.offset(
                                    x = (joyDx * Controls.JOY_RADIUS_DP * gameSettings.joyScale).dp,
                                    y = (joyDy * Controls.JOY_RADIUS_DP * gameSettings.joyScale).dp)
                                    .size((44f * gameSettings.joyScale).dp).clip(CircleShape)
                                    // 摇杆帽：暗青玉径向渐变（中心亮、边缘深）。
                                    .background(Brush.radialGradient(listOf(
                                        HudC(HudTokens.JADE_HI), HudC(HudTokens.JADE))), CircleShape)
                                    .border(1.dp, HudC(HudTokens.BORDER_GOLD_HI), CircleShape)
                            )
                        }
                    }
                    // 右下操作簇: 全部按 HudLayoutV2.layout() 的固定槽位摆放，
                    // 不再用 208x168 盒子 + 自由 offset（旧「行止」与「跃」重叠的根因）。
                    val ctxActions = ContextActions.actions(
                        selectedTargetName, flying, jumpState.grounded,
                        attackReady = PlayerController.cooldownReady(
                            lastAttackMs, System.currentTimeMillis(),
                            PlayerController.ATTACK_COOLDOWN_MS),
                        interactReady = PlayerController.cooldownReady(
                            lastInteractMs, System.currentTimeMillis(),
                            PlayerController.INTERACT_COOLDOWN_MS))
                    val atkAction = ctxActions.first { it.id == ContextActions.Id.ATTACK }
                    // UI重构情境计划: 探索只跃+行止, 选中出互动, 入距出攻击
                    val hudPlan = HudModes.plan(selectedTargetName, selectedDistM,
                        VillageLoop.ATTACK_RANGE_M, VillageLoop.INTERACT_RANGE_M,
                        state.stamina, trayExpanded = showActionTray)
                    val performAttack: () -> Unit = attack@{
                        if (!PlayerController.cooldownReady(lastAttackMs,
                                System.currentTimeMillis(),
                                PlayerController.ATTACK_COOLDOWN_MS)) {
                            latestResult = "招式未复，稍候。"; revision++
                            return@attack
                        }
                        lastAttackMs = System.currentTimeMillis()
                        when (VillageLoop.attackVerdict(selectedDistM)) {
                            VillageLoop.RangeVerdict.NO_TARGET -> {
                                latestResult = "先点选一个人再攻击。"; revision++
                            }
                            VillageLoop.RangeVerdict.TOO_FAR -> {
                                latestResult = "太远打不着（" +
                                    VillageLoop.rangeText(selectedDistM, VillageLoop.ATTACK_RANGE_M) +
                                    "），走近再出手。"; revision++
                            }
                            VillageLoop.RangeVerdict.IN_RANGE -> {
                                if (!atkAction.enabled) {
                                    latestResult = atkAction.disabledReason; revision++
                                } else if (Combat.foeAt(state) == null) {
                                    // batch2b C路已补引擎命名攻击: 具名NPC真结算
                                    // (代价/关系/警戒/纪事), crowd路人引擎明示拒绝。
                                    runAction("攻击" + (atkAction.targetName
                                        ?: selectedTargetName ?: ""))
                                } else {
                                    // batch2b: 与战斗页「正面交手」同一引擎指令,
                                    // 体力/时间/武器/反击/伤势/胜负/纪事/存档全由
                                    // WorldEngine 结算(runAction 内 save), 不绕过引擎。
                                    runAction("搏斗")
                                }
                            }
                        }
                    }
                    val performInteract: () -> Unit = interact@{
                        if (!PlayerController.cooldownReady(lastInteractMs,
                                System.currentTimeMillis(),
                                PlayerController.INTERACT_COOLDOWN_MS)) {
                            latestResult = "话还没说完，稍候。"; revision++
                            return@interact
                        }
                        lastInteractMs = System.currentTimeMillis()
                        val target = selectedTargetName?.let { name ->
                            state.people.firstOrNull {
                                it.name == name && it.location == state.location }
                        }
                        when {
                            selectedTargetName != null &&
                                VillageLoop.interactVerdict(selectedDistM) ==
                                    VillageLoop.RangeVerdict.TOO_FAR -> {
                                latestResult = "离" + selectedTargetName + "太远（" +
                                    VillageLoop.rangeText(selectedDistM, VillageLoop.INTERACT_RANGE_M) +
                                    "），走近再搭话。"; revision++
                            }
                            selectedTargetName != null &&
                                VillageLoop.interactVerdict(selectedDistM) !=
                                    VillageLoop.RangeVerdict.IN_RANGE -> {
                                // batch2b: 距离未测得(null=NO_TARGET)按太远处理,
                                // 不再隔空开互动菜单(审计 F4)。
                                latestResult = "还没走到" + selectedTargetName +
                                    "跟前，走近再搭话。"; revision++
                            }
                            selectedTargetName != null -> {
                                // v0.4.50 互动菜单真打开 (旧版只点头致意一句)
                                showInteractMenu = true; revision++
                            }
                            // 可交互书房: 无选中 NPC 且走近首栋民居书房时,
                            // 互动键循环 拉抽屉→倒茶→读书→搬椅子 (NPC 优先不变)
                            VillageLoop.interactVerdict(studyDistM) ==
                                VillageLoop.RangeVerdict.IN_RANGE -> {
                                val text = when (studyCycle % 4) {
                                    0 -> {
                                        val r = StudySet.toggleDrawer(
                                            studyState, studyDrawerIdx)
                                        if (r.ok && studyState.drawers[studyDrawerIdx]
                                                .targetOpenM == 0f)
                                            studyDrawerIdx =
                                                (studyDrawerIdx + 1) % StudySet.DRAWER_COUNT
                                        r.text
                                    }
                                    1 -> {
                                        if (studyState.teapotMl <= 0.5f) {
                                            StudySet.refillTeapot(studyState)
                                            StudySet.heatTeapot(studyState).text
                                        } else {
                                            studyTilt = 55f
                                            val cup = studyState.cupMl.indices
                                                .firstOrNull {
                                                    studyState.cupMl[it] <
                                                        StudySet.CUP_CAPACITY_ML - 5f
                                                } ?: 0
                                            StudySet.pour(studyState, cup, 55f, 2f).text
                                        }
                                    }
                                    2 -> StudySet.readNextPage(studyState).text
                                    else -> {
                                        val near = studyState.chairDx == 0f
                                        StudySet.moveChair(studyState,
                                            if (near) 0.6f else 0f,
                                            if (near) 0.5f else 0f,
                                            if (near) 0.5f else 0f).first.text
                                    }
                                }
                                studyCycle++
                                latestResult = text
                                state.journal.add(0, state.dateText() + " · " + text)
                                studyAnimKey++
                                persistStudy()
                                revision++
                            }
                            else -> runAction("打听消息")
                        }
                    }
                    val performJump: () -> Unit = jump@{
                        val nowMs = System.currentTimeMillis()
                        val jump = ctxActions.first { it.id == ContextActions.Id.JUMP }
                        if (jump.enabled && PlayerController.cooldownReady(
                                lastJumpMs, nowMs,
                                PlayerController.JUMP_COOLDOWN_MS)) {
                            jumpState = PlayerController.startJump(jumpState, flying)
                            lastJumpMs = nowMs
                            latestResult = "纵身一跃。"
                        } else latestResult = jump.disabledReason.ifEmpty { "稍候" }
                        revision++
                    }
                    val performCultivate: () -> Unit = cultivate@{
                        if (!PlayerController.cooldownReady(lastActionMs,
                                System.currentTimeMillis(),
                                PlayerController.ACTION_COOLDOWN_MS)) {
                            latestResult = "刚运功完毕，稍候。"; revision++
                            return@cultivate
                        }
                        val cult = ctxActions.first {
                            it.id == ContextActions.Id.CULTIVATE }
                        // 修炼门禁 (line-cult): 战斗态读 hudPlan.showAttack,
                        // 人群以选中目标距离<8m 计 1 人 (无全场计数数据源,
                        // 不再静默硬编码 0 冒充; 全场计数待场景层回传)。
                        val crowd8 = if ((selectedDistM ?: 99f) in 0f..8f) 1 else 0
                        val verdict = BlackboardWiring.cultivateVerdict(
                            state.location, moveSpeedMs, hudPlan.showAttack,
                            crowd8, state.stamina)
                        if (!verdict.allowed) {
                            latestResult = verdict.reason + verdict.suggestion
                            revision++
                        } else if (cult.enabled) {
                            lastActionMs = System.currentTimeMillis() // 拒绝不吃冷却
                            val before = state.cultivation
                            runAction("修炼")
                            latestResult = VillageLoop.cultivateText(
                                before, state.cultivation, state.stamina)
                            revision++
                        } else { latestResult = cult.disabledReason; revision++ }
                    }
                    val performRest: () -> Unit = rest@{
                        if (!PlayerController.cooldownReady(lastActionMs,
                                System.currentTimeMillis(),
                                PlayerController.ACTION_COOLDOWN_MS)) {
                            latestResult = "刚歇过，稍候。"; revision++
                            return@rest
                        }
                        lastActionMs = System.currentTimeMillis()
                        val beforeStamina = state.stamina
                        runAction("休息")
                        latestResult = "歇息片刻，体力 " + beforeStamina + " → " +
                            state.stamina + "（上限" + LifeCycle.staminaCap(state) +
                            "）。体力低时站着不动也会慢慢恢复。"
                        revision++
                    }
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val v2Mode = when {
                            hudPlan.showAttack -> HudLayoutV2.Mode.COMBAT
                            hudPlan.showInteract -> HudLayoutV2.Mode.INTERACT
                            else -> HudLayoutV2.Mode.EXPLORE
                        }
                        val v2 = HudLayoutV2.layout(
                            maxWidth.value, maxHeight.value, v2Mode,
                            trayOpen = showActionTray)
                        if (NormalGameHudLayout.Element.PRIMARY in hudVisible)
                        v2.primary?.let { slot ->
                            val r = slot.rect
                            val label = when (v2Mode) {
                                HudLayoutV2.Mode.COMBAT -> "攻击"
                                HudLayoutV2.Mode.INTERACT -> "互动"
                                else -> "跃"
                            }
                            val desc = when (v2Mode) {
                                HudLayoutV2.Mode.COMBAT -> "攻击"
                                HudLayoutV2.Mode.INTERACT -> "互动"
                                else -> "跳跃"
                            }
                            val color = when (v2Mode) {
                                HudLayoutV2.Mode.COMBAT ->
                                    Color(if (atkAction.enabled) 0xD98C3B2E else 0x668C3B2E)
                                HudLayoutV2.Mode.INTERACT -> Color(0xE62E7D6B)
                                else -> Color(HudTokens.JUMP_FILL)
                            }
                            HudSlotButton(label,
                                Modifier.align(Alignment.TopStart)
                                    .offset(x = r.left.dp, y = r.top.dp)
                                    .size(width = r.width.dp, height = r.height.dp),
                                color, desc, large = true,
                                dim = !jumpState.grounded) {
                                when (v2Mode) {
                                    HudLayoutV2.Mode.COMBAT -> performAttack()
                                    HudLayoutV2.Mode.INTERACT -> performInteract()
                                    else -> performJump()
                                }
                            }
                        }
                        if (hudPlan.showJump && v2.secondary != null &&
                            NormalGameHudLayout.Element.SECONDARY in hudVisible) {
                            val r = v2.secondary.rect
                            HudSlotButton("跃",
                                Modifier.align(Alignment.TopStart)
                                    .offset(x = r.left.dp, y = r.top.dp)
                                    .size(width = r.width.dp, height = r.height.dp),
                                Color(HudTokens.JUMP_FILL), "跳跃", large = false,
                                    dim = !jumpState.grounded) { performJump() }
                        }
                        if (hudPlan.showTrayToggle && v2.trayToggle != null &&
                            NormalGameHudLayout.Element.TRAY in hudVisible) {
                            val r = v2.trayToggle.rect
                            Box(
                                Modifier.align(Alignment.TopStart)
                                    .offset(x = r.left.dp, y = r.top.dp)
                                    .size(width = r.width.dp, height = r.height.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(if (showActionTray) 0xE6D8B878 else 0xB30D1A14))
                                    .border(1.dp, Color(0x88D8B878), RoundedCornerShape(12.dp))
                                    .semantics { contentDescription = "行止展开修炼休息" }
                                    .safeClickable("行止", 300L) { showActionTray = !showActionTray },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (showActionTray) "收起" else "行止",
                                    color = Color(if (showActionTray) 0xFF101613 else 0xFFF0E6D2),
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        if (hudPlan.showCultivate && v2.trayCultivate != null &&
                            NormalGameHudLayout.Element.TRAY in hudVisible) {
                            val r = v2.trayCultivate.rect
                            HudSlotButton("修炼",
                                Modifier.align(Alignment.TopStart)
                                    .offset(x = r.left.dp, y = r.top.dp)
                                    .size(width = r.width.dp, height = r.height.dp),
                                Color(0xCC3B4A6B), "修炼", large = false) { performCultivate() }
                        }
                        if (hudPlan.showRest && v2.trayRest != null &&
                            NormalGameHudLayout.Element.TRAY in hudVisible) {
                            val r = v2.trayRest.rect
                            HudSlotButton("休息",
                                Modifier.align(Alignment.TopStart)
                                    .offset(x = r.left.dp, y = r.top.dp)
                                    .size(width = r.width.dp, height = r.height.dp),
                                Color(0xCC5A6E46), "休息恢复体力", large = false) { performRest() }
                        }
                    }
                }
                if (selectedTab == AppTab.LIFE && !showLifeDetail) {
                    // 右上菜单面板: ☰已并入右侧竖排小条, 面板贴小条左侧展开不压小条。
                    if (showMoreMenu) {
                            // v0.4.2 横屏菜单: 双列网格面板,下拉菜单在横屏低高度下溢出屏幕
                            Column(
                                Modifier.align(Alignment.TopEnd).padding(top = 58.dp, end = 8.dp)
                                    .heightIn(max = HudLayoutV2.panelMaxHeightDp(screenHDp).dp)
                                    .verticalScroll(rememberScrollState())
                                    .background(Color(0xF20D1210), RoundedCornerShape(14.dp))
                                    .border(1.dp, Color(0x88D8B878), RoundedCornerShape(14.dp))
                                    .consumeHudTouches()
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // 菜单压行(开局入口不可达根因): 412dp横屏面板限高222dp
                                // 只装得下4行(4*48+3*4+16=220), 旧版9行把战斗/设置
                                // 埋到第6行(y326dp>面板底280dp)被verticalScroll裁掉,
                                // 点中心落到场景上只关菜单不导航。现: 核心2行+页签
                                // 4列2行=4行全可见; 显示开关保留帧率/触摸(分区框
                                // 开关在设置页), 时速固定为无操作死键移除。
                                // batch3 入口: 文字版/HD-2D 切换 (规则共用引擎,
                                // 切换不丢进度; 文字版内设置页可切回)
                                Text(if (gameSettings.textModeEnabled)
                                        "切回 HD-2D 版" else "文字版（五页叙事）",
                                    color = Color(0xFFFFD76A), maxLines = 1,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.fillMaxWidth()
                                        .heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                        .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                        .semantics { contentDescription = "切换文字版" }
                                        .safeClickable("文字版切换", 0L) {
                                            persistGameSettings(gameSettings.copy(
                                                textModeEnabled =
                                                    !gameSettings.textModeEnabled))
                                            showMoreMenu = false
                                        }
                                        .padding(horizontal = 6.dp, vertical = 8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("自由行动", color = Color(0xFFFFD76A),
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        modifier = Modifier.width(86.dp).heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                            .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                            .safeClickable("自由行动", 300L) { showFreeInput = true; showMoreMenu = false }
                                            .padding(horizontal = 6.dp, vertical = 8.dp))
                                    Text("人生详情", color = Color(0xFFF0E6D2),
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        modifier = Modifier.width(86.dp).heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                            .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                            .safeClickable("人生详情", 300L) { showLifeDetail = true; showMoreMenu = false }
                                            .padding(horizontal = 6.dp, vertical = 8.dp))
                                    Text("视角控制", color = Color(0xFFF0E6D2),
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        modifier = Modifier.width(86.dp).heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                            .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                            .safeClickable("视角", 300L) { showMoreMenu = false; showControlPanel = true; lastHudToggleMs = System.currentTimeMillis() }
                                            .padding(horizontal = 6.dp, vertical = 8.dp))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("反馈", color = Color(0xFFF0E6D2),
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        modifier = Modifier.width(86.dp).heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                            .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                            .safeClickable("反馈", 300L) { showMoreMenu = false; copyBugReport() }
                                            .padding(horizontal = 6.dp, vertical = 8.dp))
                                    Text(if (gameSettings.showFpsHud) "帧率：开" else "帧率：关",
                                        color = Color(0xFF9AA79D), maxLines = 1,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.width(86.dp).heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                            .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                            .semantics { contentDescription = "显示或隐藏帧率显示" }
                                            .safeClickable("帧率", 0L) {
                                                SettingsSources.fpsHud = "menu"
                                                val updated = gameSettings.copy(
                                                    showFpsHud = !gameSettings.showFpsHud)
                                                gameSettings = updated
                                                val editor = context.getSharedPreferences(
                                                    GameSettings.PREFS_NAME, 0).edit()
                                                updated.encode().forEach { (k, v) ->
                                                    editor.putString(k, v) }
                                                editor.apply()
                                                showMoreMenu = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 8.dp))
                                    Text(if (gameSettings.showTouchFeedback) "触摸：开" else "触摸：关",
                                        color = Color(0xFF9AA79D), maxLines = 1,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.width(86.dp).heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                            .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                            .semantics { contentDescription = "显示或隐藏触摸数字" }
                                            .safeClickable("触摸", 0L) {
                                                SettingsSources.touchFb = "menu"
                                                val updated = gameSettings.copy(
                                                    showTouchFeedback = !gameSettings.showTouchFeedback)
                                                gameSettings = updated
                                                val editor = context.getSharedPreferences(
                                                    GameSettings.PREFS_NAME, 0).edit()
                                                updated.encode().forEach { (k, v) ->
                                                    editor.putString(k, v) }
                                                editor.apply()
                                                showMoreMenu = false
                                            }
                                            .padding(horizontal = 6.dp, vertical = 8.dp))
                                }
                                val items = listOf(
                                    "地图" to AppTab.WORLD, "关系" to AppTab.PEOPLE,
                                    "行囊" to AppTab.BAG, "纪事" to AppTab.JOURNAL,
                                    "角色档案" to AppTab.CHARACTER, "征途任务" to AppTab.QUEST,
                                    "战斗" to AppTab.COMBAT, "设置" to AppTab.SETTINGS)
                                items.chunked(4).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        row.forEach { (label, tab) ->
                                            Text(label, color = Color(0xFFF0E6D2),
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                modifier = Modifier.width(63.dp)
                                                    .heightIn(min = HudLayoutV2.MENU_ITEM_MIN_H_DP.dp)
                                                    .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                                    .semantics { contentDescription = "tab-${tab.name}" }
                                                    .safeClickable("菜单页签-$label", 300L) { selectedTab = tab; showMoreMenu = false }
                                                    .padding(horizontal = 4.dp, vertical = 8.dp))
                                        }
                                    }
                                }
                            }
                    }
                }
                if (showInteractMenu && selectedTargetName != null) {
                    Column(
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = 12.dp, bottom = 150.dp)
                            .width(196.dp)
                            .background(Color(0xF20D1611), RoundedCornerShape(14.dp))
                            .border(1.dp, Color(0x88D8B878), RoundedCornerShape(14.dp))
                            .consumeHudTouches().padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(selectedTargetName!! + " · " +
                            VillageLoop.rangeText(selectedDistM, VillageLoop.INTERACT_RANGE_M),
                            color = Color(0xFFD8B878),
                            style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        val named = state.people.firstOrNull {
                            it.name == selectedTargetName && it.location == state.location }
                        listOf<Pair<String, () -> Unit>>(
                            // batch2b: 路人无命名对话实体, 标签明示实际结算路径
                            (if (named != null) "交谈" else "交谈（打听近况）") to {
                                showInteractMenu = false
                                if (named != null) runAction("询问" + named.name + "：近况")
                                else {
                                    // batch2b: 路人不在 state.people 无命名对话实体,
                                    // 不再一句假寒暄零状态变化; 走引擎「打听消息」
                                    // 真结算(耗时/见闻/纪事), 与菜单打听同一路径。
                                    runAction("打听消息")
                                }
                            },
                            "打听消息" to { showInteractMenu = false; runAction("打听消息") },
                            "查看关系" to { showInteractMenu = false; selectedTab = AppTab.PEOPLE },
                            "取消" to { showInteractMenu = false }
                        ).forEach { (label, act) ->
                            Text(label, color = Color(0xFFF0E6D2), maxLines = 1,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .background(Color(0xFF1C2A22), RoundedCornerShape(8.dp))
                                    .semantics { contentDescription = "互动-" + label }
                                    .safeClickable("互动菜单-" + label, 200L) { act() }
                                    .padding(horizontal = 12.dp, vertical = 12.dp))
                        }
                    }
                }
                // 触摸数字小字(默认开可关)+测试分区框(默认关隐藏, 用户判定)
                if (selectedTab == AppTab.LIFE && !showLifeDetail) {
                    TouchFeedbackOverlay(
                        holder = touchFeedbackHolder,
                        enabled = gameSettings.showTouchFeedback && !cleanHud,
                        fpsText = if (gameSettings.showFpsHud) FpsHudState.lastText else null,
                        showZones = gameSettings.showTouchZones,
                        showPanel = debugExpanded
                    )
                }
            }

            // 世界动态条：首屏融入场景顶部（见场景内浮层），其他页在场景下。
            val feed = HorizonUi.worldFeed(state, max = 4).firstOrNull()
            if (selectedTab != AppTab.LIFE && selectedTab != AppTab.WORLD) Row(
                Modifier.fillMaxWidth().background(Color(0xFF101613))
                    .border(1.dp, Color(0xFF3A453E))
                    .safeClickable("世界动态", 300L) { selectedTab = AppTab.WORLD }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (horizonTier.level == 0) "乡里" else "天下",
                    color = accent, style = MaterialTheme.typography.labelMedium,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Serif)
                Text(feed?.let { "【" + it.category + "】" + it.text } ?: "天下暂安",
                    color = Color(0xFFC0C5B9), style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Text("›", color = accent, style = MaterialTheme.typography.titleMedium)
            }

            // UI重构: 全屏页统一页头(国风标题+回世界), 地图页带当前任务联动
            if (selectedTab != AppTab.LIFE) Row(
                Modifier.fillMaxWidth().background(Color(0xFF14201A))
                    .border(1.dp, Color(0xFF3A453E))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(selectedTab.title, color = Color(0xFFD8B878),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Serif)
                if (selectedTab == AppTab.WORLD) Text(
                    "⚑ " + MainQuestEngine.objective(state.mainQuestStage),
                    color = Color(0xFFFFD76A),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                WanshiActionButton("回世界", Modifier.width(84.dp)) {
                    selectedTab = AppTab.LIFE
                }
            }
            // batch2b 全局反馈横幅: 非 LIFE 页(地图/行囊/角色/征途等)行动结果
            // 原先只写 latestResult 而当页不显示=零反馈(审计 F2); 现页头下常驻
            // 结果区, 3 行不截断要害、点按展开全文、✕ 关闭、15 秒自动消退。
            if (selectedTab != AppTab.LIFE && latestResult.isNotEmpty() &&
                latestResult != resultDismissedText) Row(
                Modifier.fillMaxWidth().background(Color(0xFF1B2922))
                    .border(1.dp, Color(0xFF8C7434))
                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(latestResult, color = Color(0xFFF0E6D2),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (resultExpanded) Int.MAX_VALUE else 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Visible,
                    modifier = Modifier.weight(1f)
                        .heightIn(max = if (resultExpanded) 220.dp else 84.dp)
                        .then(if (resultExpanded)
                            Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .semantics { contentDescription = "行动结果，点按展开或收起" }
                        .safeClickable("结果横幅展开", 200L) {
                            resultExpanded = !resultExpanded }
                        .padding(vertical = 4.dp))
                Text("✕", color = Color(0xFFD8B878),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.size(44.dp)
                        .semantics { contentDescription = "关闭行动结果" }
                        .safeClickable("结果横幅关闭", 200L) {
                            resultDismissedText = latestResult
                            resultExpanded = false }
                        .padding(horizontal = 12.dp, vertical = 8.dp))
            }
            when (selectedTab) {
                AppTab.LIFE -> if (showLifeDetail) {
                    Row(Modifier.fillMaxWidth().background(Color(0xFF101613))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("人生详情", color = Color(0xFFD8B878),
                            style = MaterialTheme.typography.titleSmall)
                        WanshiActionButton("回到场景", Modifier.width(96.dp)) {
                            showLifeDetail = false
                        }
                    }
                    LifeScreen(
                    state = state,
                    action = action,
                    onActionChange = { action = it },
                    onRunAction = { runAction() },
                    onQuestAction = { runAction(it) },
                    onFamilyAction = { runAction(it) },
                    onNameChange = { state.name = it; save(); revision++ },
                    onNewLife = { showNewLifeDialog = true },
                    latestResult = latestResult,
                    revision = currentRevision
                    )
                }
                AppTab.WORLD -> WorldScreen(state = state, onTravel = { runAction("去" + it) },
                    onClose = { selectedTab = AppTab.LIFE })
                AppTab.PEOPLE -> PeopleScreen(state = state, latestResult = latestResult, onPersonAction = { person, topic ->
                    if (person.location == state.location) runAction("询问" + person.name + "：" + topic)
                    else runAction("去" + person.location)
                }, onCommand = { runAction(it) }, onLocateCrowd = { agent ->
                    highlightCrowdSeed = agent.seed
                    latestResult = "已在场景中标记" + agent.name + "（" +
                        agent.role.label + " · " + agent.stage.label + "），金圈处即是。"
                    selectedTab = AppTab.LIFE
                    revision++
                }, onFreeTalk = { person, text ->
                    runNpcApi(person, text)
                }, apiEnabled = apiConfig.enabled)
                AppTab.BAG -> BagGalleryScreen(state = state, onAction = { runAction(it) })
                AppTab.JOURNAL -> JournalTimelineScreen(state = state)
                AppTab.CHARACTER -> CharacterSheetScreen(state = state, onAction = { runAction(it) })
                AppTab.QUEST -> QuestLogScreen(state = state, onAction = { runAction(it) })
                AppTab.COMBAT -> CombatScreen(state = state, latestResult = latestResult, onAction = { runAction(it) })
                AppTab.SETTINGS -> SettingsScreen(
                    settings = gameSettings,
                    onSettingsChange = { updated ->
                        // diag 来源 settings: 单点 diff 覆盖三开关, 不改 SettingsScreen 签名
                        if (updated.showFpsHud != gameSettings.showFpsHud)
                            SettingsSources.fpsHud = "settings"
                        if (updated.showTouchFeedback != gameSettings.showTouchFeedback)
                            SettingsSources.touchFb = "settings"
                        if (updated.showTouchZones != gameSettings.showTouchZones)
                            SettingsSources.zones = "settings"
                        gameSettings = updated
                        val editor = context.getSharedPreferences(GameSettings.PREFS_NAME, 0).edit()
                        updated.encode().forEach { (k, v) -> editor.putString(k, v) }
                        editor.apply()
                    },
                    apiConfig = apiConfig,
                    onSaveApi = { url, model, key ->
                        NpcApiSettings.save(context, url, model, key)
                        apiConfig = NpcApiSettings.loadConfig(context)
                        latestResult = if (apiConfig.enabled) {
                            "NPC API 已启用：自由对话与指令可用，费用由你的 API 账户承担。"
                        } else {
                            "NPC API 未完整填写，继续使用离线语料。"
                        }
                        revision++
                    },
                    onClearApi = {
                        NpcApiSettings.clear(context)
                        apiConfig = NpcApiSettings.loadConfig(context)
                        latestResult = "NPC API 配置与 Key 已清除，已切回本地离线对话。"
                        revision++
                    },
                    revision = currentRevision,
                    onNewLife = { showNewLifeDialog = true },
                    onClearSave = {
                        // batch2b 清档真清(审计 F2): 先置墓碑抑制自动存档,
                        // 再同步 commit 清主档+备份槽(旧版只 apply 清主档,
                        // ON_PAUSE/行动 save 立刻把内存旧人生写回=复活)。
                        // 内存 state 不重建(全闭包捕获 val, 重建须重启进程),
                        // 故明示重启; 同会话显式开新人生会解除抑制并正常存档。
                        suppressSave = true
                        prefs.edit().clear().commit()
                        backupPrefs.edit().clear().commit()
                        preservedSaveFields = emptyMap()
                        textSaveState = TextSaveState()
                        resetInkStory() // batch5 B路：清档 ink 故事重开
                        dialogueNpcName = ""
                        dialogueLinesState = emptyList()
                        studyState = StudySet.decode(null)
                        latestResult = "存档与备份已全部清除，本次运行不再自动存档。" +
                            "请重启游戏从新人生开始；重启前继续行动不会保存。"
                        revision++
                    }
                )
            }
        }
    }
    // P4.27 开局池子：身份池卡片（稀有度/难度/接触面/继承点价）
    // + 天赋池抽取 + 物资包兑换 + 广告占位（不卖数值）。
    val poolContent: @Composable (Boolean) -> Unit = { reincarnating ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "身份决定难度与接触面，不另选难度。农民接触农事，宗门弟子接触修行，" +
                    "官宦接触朝堂，商人接触行情——界面随身份不同，跨界要过门槛，后期汇通。",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                StartPools.summary(state) +
                    if (reincarnating) "（上一世结算后还会增加）" else "",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFD8B878)
            )
            if (!reincarnating) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { newLifeMode = "single" }, modifier = Modifier.weight(1f)) {
                        Text(if (newLifeMode == "single") "✓ 单机模式" else "单机模式")
                    }
                    OutlinedButton(onClick = { newLifeMode = "online" }, modifier = Modifier.weight(1f)) {
                        Text(if (newLifeMode == "online") "✓ 联机模式" else "联机模式")
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        val drawn = StartPools.drawIdentity(System.currentTimeMillis())
                        showNewLifeDialog = false
                        startNewLife(drawn, if (reincarnating) state.gameMode else newLifeMode,
                            drawnTalents, selectedPacks,
                            if (reincarnating) Reincarnation.Path.values()
                                .firstOrNull { it.id == rebirthPathChoice } else null)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("🎲 身份池随机抽取") }
                OutlinedButton(
                    onClick = {
                        drawnTalents = StartPools.drawTalents(
                            System.currentTimeMillis() + state.adDrawCredits
                        ).map { it.id }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("抽天赋（正负搭配）") }
            }
            if (drawnTalents.isNotEmpty()) {
                Text(
                    "本世天赋：" + drawnTalents.mapNotNull { StartPools.talentOf(it) }
                        .joinToString("、") {
                            (if (it.positive) "【正】" else "【负】") + it.name +
                                "（" + it.rarity.label + "，" + it.description + "）"
                        },
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text("开局物资包（继承点兑换）", style = MaterialTheme.typography.titleSmall)
            StartPools.SUPPLY_PACKS.forEach { pack ->
                val selected = pack.id in selectedPacks
                OutlinedButton(
                    onClick = {
                        selectedPacks = if (selected) selectedPacks - pack.id
                        else selectedPacks + pack.id
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text((if (selected) "✓ " else "") + pack.name + " · " + pack.cost +
                        "点 · " + pack.description)
                }
            }
            OutlinedButton(
                onClick = {
                    StartPools.SimulatedAdProvider.showRewarded(
                        StartPools.AdReward.DRAW_CREDIT
                    ) { ok ->
                        if (ok) {
                            latestResult = StartPools.grantAdReward(
                                state, StartPools.AdReward.DRAW_CREDIT,
                                Relationships.absoluteDay(state)
                            ) + "（广告为占位模拟，真实广告后接；不卖数值）"
                            save(); revision++
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("📺 看广告得抽取次数（占位）") }
            Text("选择身份（稀有身份需继承点，无点则随机开局）",
                style = MaterialTheme.typography.titleSmall)
            Origins.ALL.forEach { def ->
                val rarity = StartPools.rarityOf(def.name)
                Card(
                    Modifier.fillMaxWidth()
                        .border(1.dp, Color(rarity.colorArgb), RoundedCornerShape(10.dp))
                        .safeClickable("选身份-${def.name}", 300L) {
                            showNewLifeDialog = false
                            startNewLife(def.name,
                                if (reincarnating) state.gameMode else newLifeMode,
                                drawnTalents, selectedPacks,
                                if (reincarnating) Reincarnation.Path.values()
                                    .firstOrNull { it.id == rebirthPathChoice } else null)
                        }
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(def.name, style = MaterialTheme.typography.titleSmall,
                                color = Color(def.accentArgb))
                            Text(rarity.label + " · 难度" + def.difficultyStars + def.difficultyLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(rarity.colorArgb))
                        }
                        Text(def.tagline, style = MaterialTheme.typography.bodySmall)
                        Text(def.contactSurface, style = MaterialTheme.typography.bodySmall)
                        Text(
                            def.resourceText + " · " +
                                if (rarity.chooseCost == 0) "免费选择"
                                else "指定需继承点" + rarity.chooseCost,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9AA79D)
                        )
                    }
                }
            }
        }
    }
    if (showNewLifeDialog) {
        AlertDialog(
            onDismissRequest = { showNewLifeDialog = false },
            title = { Text("开局身份池 · 新人生") },
            text = {
                Column(
                    Modifier.heightIn(max = HudLayoutV2.dialogBodyMaxHeightDp(screenHDp).dp) // 随屏高收: 标题按钮常驻不截断
                        .verticalScroll(rememberScrollState())
                ) { poolContent(false) }
            },
            confirmButton = { TextButton(onClick = { showNewLifeDialog = false }) { Text("暂不重开") } }
        )
    }
    if (state.dead) {
        // 真机卡死修复：旧版 AlertDialog 正文 Column 不可滚 + 内嵌身份池
        // 自带滚动 + confirmButton 为空，横屏高度不足时路径/身份按钮被
        // 截断且无任何可见出口。改为安全区内近全屏 Dialog：标题固定、
        // 中部单层滚动、底部主按钮常驻可见可点（≥56dp），不滚也能转世。
        val heirs = Succession.livingChildren(state)
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(12.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "此世已终 · 轮回转世",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            state.deathSummary.ifBlank {
                                Lifespan.lifeSummary(state, "气血耗尽")
                            }
                        )
                        if (heirs.isNotEmpty()) {
                            Text(
                                "后代" + heirs.joinToString("、") { it.name } +
                                    "尚在人世，将承继家业与因果（遗产上限+遗产税，" +
                                    "仇家线索保留）。模式保持" +
                                    WorldClock.modeLabel(state) + "。点下方按钮继续。",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Text(
                                "选择入世路径：转世重生保留前世记忆（识人/功法/地点/恩怨）；" +
                                    "新开局角色无记忆、世界亦新。模式保持" +
                                    WorldClock.modeLabel(state) +
                                    "。可直接点下方按钮随机出身转世，" +
                                    "或下滑选身份/天赋/物资包。",
                                style = MaterialTheme.typography.bodySmall
                            )
                            listOf(
                                Reincarnation.Path.SOUL_REBIRTH,
                                Reincarnation.Path.SOUL_POSSESSION,
                                Reincarnation.Path.BODY_CROSS,
                                Reincarnation.Path.FRESH
                            ).forEach { path ->
                                OutlinedButton(
                                    onClick = { rebirthPathChoice = path.id },
                                    modifier = Modifier.fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        (if (rebirthPathChoice == path.id) "✓ " else "") +
                                            path.label + "：" + path.description
                                    )
                                }
                            }
                            poolContent(true)
                        }
                    }
                    Button(
                        onClick = {
                            if (heirs.isNotEmpty()) {
                                startNewLife(state.background, state.gameMode, emptyList(), emptyList(), Reincarnation.Path.HEIR)
                            } else {
                                val drawn = StartPools.drawIdentity(
                                    System.currentTimeMillis()
                                )
                                startNewLife(
                                    drawn, state.gameMode,
                                    drawnTalents, selectedPacks,
                                    Reincarnation.Path.values()
                                        .firstOrNull { it.id == rebirthPathChoice }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    ) {
                        Text(
                            if (heirs.isNotEmpty()) "由后代承继，继续这一世的因果"
                            else "立即转世（随机出身）"
                        )
                    }
                }
            }
        }
    }

}
