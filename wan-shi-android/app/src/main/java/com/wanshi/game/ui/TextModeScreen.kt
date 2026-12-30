package com.wanshi.game.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * 《万世》纯文字版入口骨架（batch3 子路G + batch4 B路 22 页真数据）。
 *
 * 导航：底部主导航恒 5 项 世界/人物/行囊/舆图/纪事（规格 2.1）；
 * 设置走状态行右上齿轮，详情页走详情栈，流程页无主导航。
 * 数据：宿主填 TextHostState -> TextDataAssembly.assemble -> TextUiState
 * （22 页真数据组装见 ui/text/TextDataAssembly.kt，宿主契约见
 * TextModels.TextHostState 与 batch4/README-B.md）。
 * 四状态（空/加载/错误/离线）由 TextPageStateGate 在骨架层统一套 22 页；
 * 昼夜双套随 ui.hourValue 游戏时辰自动切换（酉时过渡插值）。
 * 引擎接线不变：全部行动经 onCommand -> 整合层 runAction ->
 * WorldEngine.perform 同源结算；文字版默认主屏，HD-2D 切回入口
 * 在设置·游戏。铁律：染色零调用；触控 >= 48dp；不摆假开关。
 */

/** 页面注册表条目（规格 7.1：新页面注册接入，不改骨架）。 */
data class TextPageRegistration(
    val id: String,
    val title: String,
    val entryKind: String, // 主导航/详情/浮层/流程
    val unlockNote: String = ""
)

/** 规格 22 页注册表（P01–P22）。 */
object TextPageRegistry {
    val pages: List<TextPageRegistration> = listOf(
        TextPageRegistration("P01", "启动/标题", "流程"),
        TextPageRegistration("P02", "开局·出身", "流程"),
        TextPageRegistration("P03", "开局·世界生成", "流程"),
        TextPageRegistration("P04", "开局·人物创建", "流程"),
        TextPageRegistration("P05", "世界主屏", "主导航"),
        TextPageRegistration("P06", "对话", "详情"),
        TextPageRegistration("P07", "人物·列表", "主导航"),
        TextPageRegistration("P08", "人物·详情账本", "详情"),
        TextPageRegistration("P09", "行囊", "主导航"),
        TextPageRegistration("P10", "舆图", "主导航", "眼界分层解锁"),
        TextPageRegistration("P11", "纪事", "主导航"),
        TextPageRegistration("P12", "势力/宗门", "详情", "眼界内"),
        TextPageRegistration("P13", "国势", "详情", "眼界内"),
        TextPageRegistration("P14", "修炼", "详情"),
        TextPageRegistration("P15", "战斗", "详情"),
        TextPageRegistration("P16", "商店/集市", "详情"),
        TextPageRegistration("P17", "商队", "详情"),
        TextPageRegistration("P18", "设置", "详情"),
        TextPageRegistration("P19", "存档", "详情"),
        TextPageRegistration("P20", "死亡/轮回", "流程"),
        TextPageRegistration("P21", "惩罚区", "详情", "量表涨满触发"),
        TextPageRegistration("P22", "任务详情", "详情")
    )
}

private enum class TextTab(val title: String, val seal: String) {
    WORLD("世界", "世"), PEOPLE("人物", "人"), BAG("行囊", "囊"),
    MAP("舆图", "图"), JOURNAL("纪事", "记")
}

private sealed interface TextRoute {
    object Title : TextRoute
    object Origin : TextRoute
    object WorldGen : TextRoute
    object Create : TextRoute
    object Settings : TextRoute
    object Save : TextRoute
    object Factions : TextRoute
    object Nation : TextRoute
    object Cultivation : TextRoute
    object Combat : TextRoute
    object Shop : TextRoute
    object Caravan : TextRoute
    object Punishment : TextRoute
    object Death : TextRoute
    data class PersonDetail(val person: TextPerson) : TextRoute
    data class Dialogue(val person: TextPerson) : TextRoute
    data class QuestDetail(val quest: TextQuest) : TextRoute
}

/**
 * 文字版入口。旧参数（子路C）语义不变；新增参数带默认值，
 * 整合层逐步接线：themeMode/motion/typingSpeed 落 GameSettings
 * 后经 onTextUiSettingsChange 回写，旧 onTextSettingsChange 同步回调。
 */
@Composable
fun TextModeScreen(
    ui: TextUiState,
    textFontScale: Float,
    textNarrativeDetail: Int,
    textAutoAdvance: Boolean,
    onCommand: (String) -> Unit,
    onExitTextMode: () -> Unit,
    onTextSettingsChange: (Float, Int, Boolean) -> Unit,
    textThemeMode: Int = 0,
    textMotionEnabled: Boolean = true,
    textTypingSpeed: Int = 1,
    onTextUiSettingsChange: ((TextUiSettings) -> Unit)? = null,
    // batch4 B路：设置新字段初值（宿主落 GameSettings 后传入并回写）
    textMasterVolume: Float = 1.0f,
    textMusicVolume: Float = 0.75f,
    textSfxVolume: Float = 1.0f,
    textWorldClockAuto: Boolean = true,
    textDifficultyIndex: Int = 0,
    // 对话 Key 只走专用回调（存 KeyStore），不进 onCommand 指令流
    onDialogueKeySubmit: ((String) -> Unit)? = null,
    onTestChannel: (() -> Unit)? = null
) {
    var settings by remember(
        textFontScale, textNarrativeDetail, textAutoAdvance,
        textThemeMode, textMotionEnabled, textTypingSpeed,
        textMasterVolume, textMusicVolume, textSfxVolume,
        textWorldClockAuto, textDifficultyIndex
    ) {
        mutableStateOf(
            TextUiSettings(
                fontScale = textFontScale,
                narrativeDetail = textNarrativeDetail,
                autoAdvance = textAutoAdvance,
                themeMode = textThemeMode,
                motionEnabled = textMotionEnabled,
                typingSpeed = textTypingSpeed,
                masterVolume = textMasterVolume,
                musicVolume = textMusicVolume,
                sfxVolume = textSfxVolume,
                worldClockAuto = textWorldClockAuto,
                difficultyIndex = textDifficultyIndex
            )
        )
    }
    val applySettings: (TextUiSettings) -> Unit = { next ->
        settings = next
        onTextSettingsChange(next.fontScale, next.narrativeDetail, next.autoAdvance)
        onTextUiSettingsChange?.invoke(next)
    }
    // 字号真接线：只缩放文字版整页字体（规格三档 0.9/1.0/1.15，
    // 上限钳 1.3 防布局破，规格 §五）。
    val baseDensity = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            baseDensity.density,
            baseDensity.fontScale * settings.fontScale.coerceIn(0.85f, 1.3f)
        )
    ) {
        val palette = VisualPalettes.resolve(settings.themeMode, ui.hourValue.toFloat())
        VisualTheme(palette, settings.motionEnabled) {
            TextShell(
                ui = ui,
                settings = settings,
                onSettings = applySettings,
                onCommand = onCommand,
                onExitTextMode = onExitTextMode,
                onDialogueKeySubmit = onDialogueKeySubmit,
                onTestChannel = onTestChannel
            )
        }
    }
}

@Composable
private fun TextShell(
    ui: TextUiState,
    settings: TextUiSettings,
    onSettings: (TextUiSettings) -> Unit,
    onCommand: (String) -> Unit,
    onExitTextMode: () -> Unit,
    onDialogueKeySubmit: ((String) -> Unit)? = null,
    onTestChannel: (() -> Unit)? = null
) {
    val p = textPalette
    var tab by remember { mutableStateOf(TextTab.WORLD) }
    var stack by remember {
        mutableStateOf<List<TextRoute>>(
            when {
                ui.death != null -> listOf(TextRoute.Death)
                ui.showTitle -> listOf(TextRoute.Title)
                else -> emptyList()
            }
        )
    }
    fun push(route: TextRoute) { stack = stack + route }
    fun pop() { if (stack.isNotEmpty()) stack = stack.dropLast(1) }
    // 死亡触发自动进 P20；menaces 涨满自动进 P21（同型只推一次，防重组重复入栈）
    var pushedDeathKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.death?.name, ui.death?.causeText) {
        val death = ui.death
        if (death != null) {
            val key = death.name + "|" + death.causeText
            if (pushedDeathKey != key && stack.lastOrNull() !is TextRoute.Death) {
                pushedDeathKey = key
                push(TextRoute.Death)
            }
        } else {
            pushedDeathKey = null
        }
    }
    var pushedPunishmentKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.punishment?.kind, ui.punishment?.title) {
        val punishment = ui.punishment
        if (punishment != null) {
            val key = punishment.kind + "|" + punishment.title
            if (pushedPunishmentKey != key &&
                stack.lastOrNull() !is TextRoute.Punishment &&
                stack.lastOrNull() !is TextRoute.Death
            ) {
                pushedPunishmentKey = key
                push(TextRoute.Punishment)
            }
        } else {
            pushedPunishmentKey = null
        }
    }
    // 系统返回手势：详情栈优先弹出（规格铁律 4）
    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    val route = stack.lastOrNull()
    val isFlow = route is TextRoute.Title || route is TextRoute.Origin ||
        route is TextRoute.WorldGen || route is TextRoute.Create ||
        route is TextRoute.Death

    Column(Modifier.fillMaxSize().background(p.bgPaper)) {
        // 去重复 HUD：世界页场景题字已含地名/时辰/气血/银两/设置，
        // 顶栏只在其它页出现，避免双层状态条。
        if (!isFlow && !(stack.isEmpty() && tab == TextTab.WORLD)) {
            C01StatusLine(ui) { push(TextRoute.Settings) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
          TextPageStateGate(ui, onCommand) {
            when (route) {
                TextRoute.Title -> P01TitlePage(
                    ui,
                    onContinue = { pop() },
                    onNewLife = { push(TextRoute.Origin) },
                    onOpenSave = { push(TextRoute.Save) },
                    onOpenSettings = { push(TextRoute.Settings) },
                    onCommand = onCommand
                )
                TextRoute.Origin -> P02OriginPage(ui, onCommand) { pop() }
                TextRoute.WorldGen -> P03WorldGenPage(
                    ui, onBack = { pop() }, onDone = { push(TextRoute.Create) }
                )
                TextRoute.Create -> P04CharacterCreatePage(ui, onCommand) { pop() }
                TextRoute.Settings -> P18SettingsPage(
                    ui, settings, onSettings, onExitTextMode,
                    onOpenSave = { push(TextRoute.Save) },
                    onBack = { pop() },
                    onDialogueKeySubmit = onDialogueKeySubmit,
                    onTestChannel = onTestChannel
                )
                TextRoute.Save -> P19SavePage(ui, onCommand) { pop() }
                TextRoute.Factions -> P12FactionsPage(ui, onCommand) { pop() }
                TextRoute.Nation -> P13NationPage(ui) { pop() }
                TextRoute.Cultivation -> P14CultivationPage(ui, onCommand) { pop() }
                TextRoute.Combat -> P15CombatPage(ui, onCommand) { pop() }
                TextRoute.Shop -> P16ShopPage(ui, onCommand) { pop() }
                TextRoute.Caravan -> P17CaravanPage(ui, onCommand) { pop() }
                TextRoute.Punishment -> P21PunishmentPage(ui, onCommand) { pop() }
                TextRoute.Death -> P20DeathPage(ui, onCommand) { pop() }
                is TextRoute.PersonDetail -> P08PersonDetailPage(
                    ui, route.person, onCommand,
                    onOpenDialogue = { push(TextRoute.Dialogue(it)) },
                    onBack = { pop() }
                )
                is TextRoute.Dialogue -> P06DialoguePage(
                    ui, settings, route.person, onCommand
                ) { pop() }
                is TextRoute.QuestDetail -> P22QuestDetailPage(
                    ui, route.quest, onCommand,
                    onGoMap = { stack = emptyList(); tab = TextTab.MAP },
                    onBack = { pop() }
                )
                null -> when (tab) {
                    TextTab.WORLD -> P05WorldPage(
                        ui, settings, onCommand,
                        onOpenSettings = { push(TextRoute.Settings) },
                        onOpenPerson = { push(TextRoute.PersonDetail(it)) },
                        onOpenDialogue = { push(TextRoute.Dialogue(it)) },
                        onOpenRoute = { name ->
                            push(
                                when (name) {
                                    "cultivation" -> TextRoute.Cultivation
                                    "shop" -> TextRoute.Shop
                                    "caravan" -> TextRoute.Caravan
                                    "combat" -> TextRoute.Combat
                                    "factions" -> TextRoute.Factions
                                    "nation" -> TextRoute.Nation
                                    else -> TextRoute.Punishment
                                }
                            )
                        }
                    )
                    TextTab.PEOPLE -> P07PeoplePage(
                        ui,
                        onOpenPerson = { push(TextRoute.PersonDetail(it)) },
                        onQuickTalk = { push(TextRoute.Dialogue(it)) },
                        onGoWorld = { tab = TextTab.WORLD }
                    )
                    TextTab.BAG -> P09BagPage(ui, onCommand) { tab = TextTab.WORLD }
                    TextTab.MAP -> P10MapPage(
                        ui, onCommand,
                        onOpenNation = { push(TextRoute.Nation) },
                        onOpenFactions = { push(TextRoute.Factions) }
                    )
                    TextTab.JOURNAL -> P11JournalPage(
                        ui,
                        onOpenQuest = { push(TextRoute.QuestDetail(it)) },
                        onGoWorld = { tab = TextTab.WORLD }
                    )
                }
            }
          }
        }
        // 底部主导航恒 5 项（流程页无主导航，规格 2.1）
        if (!isFlow) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF0C1511))
                    .border(1.dp, Color(0xFFC9A24B).copy(alpha = 0.55f))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextTab.values().forEach { t ->
                    val selected = tab == t && stack.isEmpty()
                    Column(
                        Modifier.weight(1f).heightIn(min = 56.dp)
                            .background(
                                if (selected) Color(0xFF9E2B1E) else Color.Transparent,
                                androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                            )
                            .semantics { contentDescription = "主导航-" + t.title }
                            .clickable {
                                tab = t
                                stack = emptyList()
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            t.seal,
                            color = if (selected) Color(0xFFF2E7CC) else Color(0xFFB7AB8C),
                            style = TextType.h2
                        )
                        Text(
                            t.title,
                            color = if (selected) Color(0xFFF2E7CC) else Color(0xFFB7AB8C),
                            style = TextType.caption, maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
