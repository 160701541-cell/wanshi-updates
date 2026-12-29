package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * 流程页组：P01 标题 / P02 出身 / P03 世界生成 / P04 人物创建 /
 * P18 设置 / P19 存档 / P20 死亡轮回。
 * 开局/死亡真流程现由整合层既有对话框承接（身份池/转世），本组页面
 * 数据驱动：整合层填真数据+真指令后启用，未填明示待接线不假装。
 */

// ---------------------------------------------------------------- P01

@Composable
fun P01TitlePage(
    ui: TextUiState,
    onContinue: () -> Unit,
    onNewLife: () -> Unit,
    onOpenSave: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(32.dp))
        TextSeal("万", sizeDp = 72)
        Text("万世", color = p.ink, style = TextType.display)
        Text("一世浮沉，万世众生", color = p.inkSoft, style = TextType.body)
        Spacer(Modifier.height(16.dp))
        TitleMenuButton(
            if (ui.hasSave) "继续人生" else "继续人生（尚无人生）",
            enabled = ui.hasSave
        ) { onContinue() }
        TitleMenuButton("新的人生") { onNewLife() }
        TitleMenuButton("存档") { onOpenSave() }
        TitleMenuButton("设置") { onOpenSettings() }
        Spacer(Modifier.height(24.dp))
        Text(
            listOf(ui.versionText, ui.updateText)
                .filter { it.isNotBlank() }.joinToString(" · ")
                .ifBlank { "版本信息待接线" },
            color = p.inkFaint, style = TextType.mono
        )
    }
}

@Composable
private fun TitleMenuButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = textPalette
    val click = rememberDebouncedClick(onClick)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .border(1.dp, if (enabled) p.line else p.disabled,
                RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .semantics { contentDescription = label }
            .clickable(enabled = enabled) { click() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = if (enabled) p.ink else p.inkFaint, style = TextType.h2
        )
    }
}

// ---------------------------------------------------------------- P02

@Composable
fun P02OriginPage(
    ui: TextUiState,
    onCommand: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    var selected by remember { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("开局 · 出身", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (ui.origins.isEmpty()) {
                C15EmptyState(
                    "生",
                    "出身池数据尚未接入文字版：11 种身份的家境、出生地与关系网接入后在此选择。"
                )
                TextUnwiredNote("开局出身池")
            }
            ui.origins.forEachIndexed { idx, origin ->
                val on = idx == selected
                Column(
                    Modifier.fillMaxWidth()
                        .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                        .border(
                            if (on) 2.dp else 1.dp,
                            if (on) p.cinnabar else p.line,
                            RoundedCornerShape(TextSpace.RADIUS_CARD.dp)
                        )
                        .semantics { contentDescription = "出身-" + origin.name }
                        .clickable(enabled = origin.command.isNotBlank()) { selected = idx }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(origin.name, color = p.ink, style = TextType.h2)
                    listOf(origin.familyText, origin.birthplaceText,
                        origin.relationsText, origin.childhoodText)
                        .filter { it.isNotBlank() }.forEach { line ->
                            Text(line, color = p.inkSoft, style = TextType.bodyS)
                        }
                    if (origin.command.isBlank()) Text(
                        "未开放：该出身指令待接线", color = p.inkFaint, style = TextType.caption
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextGhostButton(
                "听天由命", Modifier.weight(1f),
                enabled = ui.origins.any { it.command.isNotBlank() }
            ) {
                val pool = ui.origins.filter { it.command.isNotBlank() }
                if (pool.isNotEmpty()) {
                    selected = ui.origins.indexOf(
                        pool[(System.currentTimeMillis() % pool.size).toInt()]
                    )
                }
            }
            TextPrimaryButton(
                "以此出身入世", Modifier.weight(1f),
                enabled = selected in ui.origins.indices &&
                    ui.origins[selected].command.isNotBlank()
            ) { onCommand(ui.origins[selected].command) }
        }
    }
}

// ---------------------------------------------------------------- P03

@Composable
fun P03WorldGenPage(ui: TextUiState, onBack: () -> Unit, onDone: () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextPageHeader("开局 · 世界生成", onBack)
        val gen = ui.worldGen
        if (gen == null) {
            C15EmptyState(
                "界",
                "世界生成进度尚未接入：百州地貌→百国疆界→宗门势力→关键 NPC 两万→人口统计的真阶段接入后在此呈现。"
            )
            TextUnwiredNote("世界生成真进度")
        } else {
            if (gen.seedText.isNotBlank()) Text(
                "世界种子：" + gen.seedText, color = p.inkSoft, style = TextType.mono
            )
            C16Progress(
                gen.stageText.ifBlank { "生成中" }, gen.progress,
                (gen.progress * 100).toInt().toString() + "%"
            )
            if (!gen.done) TextLoadingState("生成中：" + gen.stageText)
            if (gen.summaryLines.isNotEmpty()) {
                Text("世界摘要", color = p.gold, style = TextType.h2)
                gen.summaryLines.forEach { line ->
                    Text("· " + line, color = p.ink, style = TextType.body)
                }
            }
            if (gen.done) TextPrimaryButton("入世", Modifier.fillMaxWidth()) { onDone() }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- P04

@Composable
fun P04CharacterCreatePage(
    ui: TextUiState,
    onCommand: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextPageHeader("开局 · 人物创建", onBack)
        Text(
            "姓名、性别、年龄段与天赋抽取的真结算现由整合层开局流程承接；" +
                "本页接入真指令后可在此创建，不先摆假表单。",
            color = p.inkSoft, style = TextType.bodyS
        )
        C06LedgerRow(TextLedgerLine("当前人物", ui.playerName))
        C06LedgerRow(TextLedgerLine("境界", ui.realmText.ifBlank { "未明" }))
        C06LedgerRow(TextLedgerLine("出生地", ui.locationName))
        TextUnwiredNote("人物创建（随机古名/天赋重抽/属性账本预览）")
        C03OptionButton(
            TextOption("确认入世", "触发童年/开场事件牌", "", enabled = false,
                disabledReason = "创建结算待接线"),
            onCommand
        )
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- P18

@Composable
fun P18SettingsPage(
    ui: TextUiState,
    settings: TextUiSettings,
    onSettings: (TextUiSettings) -> Unit,
    onExitTextMode: () -> Unit,
    onOpenSave: () -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    val categories = listOf("画面", "声音", "操作", "游戏", "对话", "存档")
    var category by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TextPageHeader("设置", onBack)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= 720.dp) {
                // 横屏左分类栏（规格 P18）
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.width(160.dp).fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEachIndexed { idx, label ->
                            CategoryButton(label, idx == category) { category = idx }
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        SettingsBody(
                            category, ui, settings, onSettings,
                            onExitTextMode, onOpenSave
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    // 竖屏顶部分段（6 类分两行，避免挤压触控）
                    C11Segmented(categories.take(3), category.coerceAtMost(2)) {
                        category = it
                    }
                    Spacer(Modifier.height(6.dp))
                    C11Segmented(
                        categories.drop(3),
                        (category - 3).coerceIn(0, 2)
                    ) { category = it + 3 }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        SettingsBody(
                            category, ui, settings, onSettings,
                            onExitTextMode, onOpenSave
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = textPalette
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .background(
                if (selected) p.cinnabar else p.bgCard,
                RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp)
            )
            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_BUTTON.dp))
            .semantics { contentDescription = "设置分类-" + label }
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            label, color = if (selected) p.onCinnabar else p.ink, style = TextType.body
        )
    }
}

@Composable
private fun SettingsBody(
    category: Int,
    ui: TextUiState,
    settings: TextUiSettings,
    onSettings: (TextUiSettings) -> Unit,
    onExitTextMode: () -> Unit,
    onOpenSave: () -> Unit
) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (category) {
            0 -> { // 画面：全部真接线
                SettingBlock("昼夜套", "跟随时辰自动切换，或锁定一套") {
                    C11Segmented(
                        listOf("跟随时辰", "锁昼", "锁夜"),
                        settings.themeMode.coerceIn(0, 2)
                    ) { onSettings(settings.copy(themeMode = it)) }
                }
                SettingBlock("字号", "小 0.9 / 中 1.0 / 大 1.15，全页生效") {
                    val scales = listOf(0.9f, 1.0f, 1.15f)
                    val selected = scales.indices.minByOrNull {
                        kotlin.math.abs(scales[it] - settings.fontScale)
                    } ?: 1
                    C11Segmented(listOf("小", "中", "大"), selected) {
                        onSettings(settings.copy(fontScale = scales[it]))
                    }
                }
                C13SwitchRow(
                    "动效", "关：流式逐字与横幅动画停用，整段直显（无障碍）",
                    settings.motionEnabled
                ) { onSettings(settings.copy(motionEnabled = it)) }
            }
            1 -> { // 声音：文字层无音频落点，不摆假滑杆
                TextUnwiredNote("音量滑杆（音频引擎接线后启用）")
                Text(
                    "当前不显示假滑杆：调了没声音的开关不摆。",
                    color = p.inkSoft, style = TextType.bodyS
                )
            }
            2 -> { // 操作
                SettingBlock("叙事篇幅", "简洁=只看结果；标准=场景+结果；小说=长叙事小说式排版") {
                    C11Segmented(
                        listOf("简洁", "标准", "小说"),
                        settings.narrativeDetail.coerceIn(0, 2)
                    ) { onSettings(settings.copy(narrativeDetail = it)) }
                }
                SettingBlock("流式速度", "叙事与对话逐字呈现速度") {
                    C11Segmented(
                        listOf("慢", "常", "快"),
                        settings.typingSpeed.coerceIn(0, 2)
                    ) { onSettings(settings.copy(typingSpeed = it)) }
                }
                C13SwitchRow(
                    "自动推进", "开：新结果到达叙事自动滚到最新；关：停留原位手动看",
                    settings.autoAdvance
                ) { onSettings(settings.copy(autoAdvance = it)) }
                Text(
                    "世界时钟自动推进（现实 5 分钟=1 天）的开关在引擎侧，文字层待接线后在此显示。",
                    color = p.inkFaint, style = TextType.caption
                )
            }
            3 -> { // 游戏
                TextUnwiredNote("难度等游戏开关（有真落点后才摆）")
                SettingBlock("呈现形式", "文字版为当前主界面；HD-2D 保留可切回，进度不丢") {
                    TextGhostButton("切回 HD-2D 版", Modifier.fillMaxWidth()) {
                        onExitTextMode()
                    }
                }
            }
            4 -> { // 对话
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("当前通道", color = p.ink, style = TextType.body)
                    C18ChannelBadge(ui.channel)
                }
                Text(
                    "通道：智谱 GLM Flash 免费版（glm-4-flash-250414）手机直连为目标接线；" +
                        "Key 只存本机 KeyStore。当前文字层未接通时对话走离线语料并明示徽标，不冒充真对话。",
                    color = p.inkSoft, style = TextType.bodyS
                )
                TextUnwiredNote("Key 填入与连通测试")
            }
            else -> { // 存档与账号
                TextGhostButton("存档管理", Modifier.fillMaxWidth()) { onOpenSave() }
                C06LedgerRow(
                    TextLedgerLine("版本", ui.versionText.ifBlank { "待接线" })
                )
                C06LedgerRow(
                    TextLedgerLine("热更新", ui.updateText.ifBlank { "待接线" })
                )
                TextGhostButton("恢复默认设置", Modifier.fillMaxWidth()) {
                    onSettings(TextUiSettings())
                }
            }
        }
    }
}

@Composable
private fun SettingBlock(title: String, desc: String, control: @Composable () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxWidth()
            .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = p.ink, style = TextType.body)
        if (desc.isNotBlank()) Text(desc, color = p.inkSoft, style = TextType.caption)
        control()
    }
}

// ---------------------------------------------------------------- P19

@Composable
fun P19SavePage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    var confirmDelete by remember { mutableStateOf<TextSaveSlot?>(null) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TextPageHeader("存档", onBack)
        Text(
            "清档墓碑规则：清档后自动存档不复活，重启生效。",
            color = p.gold, style = TextType.bodyS
        )
        if (ui.saveSlots.isEmpty()) {
            C15EmptyState(
                "档",
                "存档槽数据尚未接入文字版：当前人生由整合层自动存档，槽位列表接入后在此读档/删档。"
            )
            TextUnwiredNote("存档槽位与 bug 码导出")
        }
        ui.saveSlots.forEach { slot ->
            Column(
                Modifier.fillMaxWidth()
                    .background(p.bgCard, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .border(1.dp, p.line, RoundedCornerShape(TextSpace.RADIUS_CARD.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(slot.title, color = p.ink, style = TextType.h2)
                if (slot.detail.isNotBlank()) Text(
                    slot.detail, color = p.inkSoft, style = TextType.bodyS
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (slot.loadCommand.isNotBlank()) TextPrimaryButton(
                        "读档", Modifier.weight(1f)
                    ) { onCommand(slot.loadCommand) }
                    else TextGhostButton("读档（未开放）", Modifier.weight(1f), enabled = false) {}
                    if (slot.deleteCommand.isNotBlank()) TextGhostButton(
                        "删档", Modifier.weight(1f)
                    ) { confirmDelete = slot }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    confirmDelete?.let { slot ->
        C17ConfirmDialog(
            title = "删除存档「" + slot.title + "」？",
            message = "删除不可恢复。清档墓碑规则：清后自动存档不复活，重启生效。",
            confirmLabel = "删档",
            onConfirm = {
                onCommand(slot.deleteCommand)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null }
        )
    }
}

// ---------------------------------------------------------------- P20

@Composable
fun P20DeathPage(ui: TextUiState, onCommand: (String) -> Unit, onBack: () -> Unit) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val death = ui.death
        if (death == null) {
            TextPageHeader("死亡 / 轮回", onBack)
            C15EmptyState(
                "终",
                "眼下此世未终。死亡触发时：一生账本、继承点与魂穿/身穿/全新人生选择在此呈现。"
            )
            TextUnwiredNote("死亡结算数据（现由整合层转世流程承接）")
        } else {
            Spacer(Modifier.height(24.dp))
            TextSeal(death.name, sizeDp = 64)
            Text(death.name + " · 卒", color = p.ink, style = TextType.display)
            if (death.causeText.isNotBlank()) Text(
                death.causeText, color = p.cinnabar, style = TextType.body
            )
            if (death.summary.isNotBlank()) Text(
                death.summary, color = p.inkSoft, style = TextType.body
            )
            if (death.ledger.isNotEmpty()) {
                Column(Modifier.fillMaxWidth()) {
                    Text("一生账", color = p.gold, style = TextType.h2)
                    death.ledger.forEach { C06LedgerRow(it) }
                }
            }
            if (death.inheritanceText.isNotBlank()) Text(
                "继承点：" + death.inheritanceText, color = p.gold, style = TextType.mono
            )
            if (death.options.isEmpty()) {
                TextUnwiredNote("轮回选择指令")
            } else {
                death.options.forEach { opt ->
                    Box(Modifier.fillMaxWidth()) { C03OptionButton(opt, onCommand) }
                }
            }
            Text(
                "世代传承：户与镇继续运转，旧识变故人。",
                color = p.inkFaint, style = TextType.caption
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}
