package com.wanshi.game.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import android.content.Intent
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 流程页组：P01 标题 / P02 出身 / P03 世界生成 / P04 人物创建 /
 * P18 设置 / P19 存档 / P20 死亡轮回。
 * 数据由 TextDataAssembly 组装：P03 世界摘要走生成真计数，P19 当前人生
 * 槽走宿主真状态；出身/创建/死亡/存档槽指令由宿主契约给真值，
 * 未给明示不假装。设置控件按能力位（settingsCaps）真接线才摆。
 */

// ---------------------------------------------------------------- P01

@Composable
fun P01TitlePage(
    ui: TextUiState,
    onContinue: () -> Unit,
    onNewLife: () -> Unit,
    onOpenSave: () -> Unit,
    onOpenSettings: () -> Unit,
    onCommand: (String) -> Unit = {}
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
        C03OptionButton(
            TextOption(
                if (ui.hasSave) "继续人生" else "继续人生",
                if (ui.hasSave) {
                    listOf(ui.playerName, ui.locationName, ui.realmText)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                } else "尚无人生",
                "", enabled = ui.hasSave,
                disabledReason = if (ui.hasSave) "" else "尚无人生，先开新的人生"
            )
        ) { onContinue() }
        C03OptionButton(TextOption("新的人生", "出身→世界生成→人物创建", "")) {
            onNewLife()
        }
        C03OptionButton(TextOption("存档", "", "")) { onOpenSave() }
        C03OptionButton(TextOption("设置", "", "")) { onOpenSettings() }
        if (ui.bugReportCommand.isNotBlank()) {
            TextGhostButton("导出 bug 码", Modifier.fillMaxWidth()) {
                onCommand(ui.bugReportCommand)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            listOf(ui.versionText, ui.updateText)
                .filter { it.isNotBlank() }.joinToString(" · ")
                .ifBlank { "版本信息暂无" },
            color = p.inkFaint, style = TextType.mono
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
                    "出身池暂无：11 种身份的家境、出生地与关系网填入后在此选择。"
                )
            }
            ui.origins.forEachIndexed { idx, origin ->
                C03OptionButton(
                    TextOption(
                        label = origin.name,
                        detail = listOf(
                            origin.familyText, origin.birthplaceText,
                            origin.relationsText, origin.childhoodText
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        command = "",
                        enabled = origin.command.isNotBlank(),
                        disabledReason = if (origin.command.isBlank()) {
                            "该出身指令尚未开放"
                        } else "",
                        consequence = if (idx == selected) "已选" else ""
                    ),
                    onCommand = { selected = idx },
                    selected = idx == selected
                )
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
                "世界尚未生成：百州地貌→百国疆界→宗门势力→关键 NPC 两万→人口统计，生成后摘要在此呈现。"
            )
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

/**
 * P04 人物创建（batch6 分片5 真模板）：出身 11 身份/姓名池+自填/
 * 性别/年龄/天赋抽选/属性分配全走组装层真数据，确认发扩展指令
 * 「出身:{origin}|姓名:..|性别:..|年龄:..|天赋:id,..|属性:key+增量」
 * （TextCreateCombat.buildConfirmCommand，校验不过禁用明示原因）。
 * info=null 保留空状态兜底；originOptions 空（旧宿主 createInfo）
 * 回退旧模板替换行为，不摆假表单。
 */
@Composable
fun P04CharacterCreatePage(
    ui: TextUiState,
    onCommand: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = textPalette
    val info = ui.createInfo
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextPageHeader("开局 · 人物创建", onBack)
        if (info == null) {
            Text(
                "姓名、性别、年龄段与天赋抽取的真选项暂无；" +
                    "填入后在此创建，不先摆假表单。",
                color = p.inkSoft, style = TextType.bodyS
            )
            C06LedgerRow(TextLedgerLine("当前人物", ui.playerName))
            C06LedgerRow(TextLedgerLine("境界", ui.realmText.ifBlank { "未明" }))
            C06LedgerRow(TextLedgerLine("出生地", ui.locationName))
            C03OptionButton(
                TextOption("确认入世", "触发童年/开场事件牌", "", enabled = false,
                    disabledReason = "创建数据暂无"),
                onCommand
            )
        } else if (info.originOptions.isEmpty()) {
            P04LegacyCreate(info, onCommand)
        } else {
            P04TemplateCreate(info, onCommand)
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 旧宿主 createInfo（无出身池）：原模板替换行为保持不变。 */
@Composable
private fun P04LegacyCreate(info: TextCreateInfo, onCommand: (String) -> Unit) {
    val p = textPalette
    var nameIdx by remember(info) { mutableIntStateOf(0) }
    var genderIdx by remember(info) { mutableIntStateOf(0) }
    var ageIdx by remember(info) { mutableIntStateOf(0) }
    var talentIdx by remember(info) { mutableIntStateOf(0) }
    if (info.nameOptions.isNotEmpty()) {
        Text("姓名", color = p.inkSoft, style = TextType.caption)
        C11Segmented(
            info.nameOptions.take(5),
            nameIdx.coerceIn(0, minOf(4, info.nameOptions.lastIndex))
        ) { nameIdx = it }
    }
    if (info.genderOptions.isNotEmpty()) {
        Text("性别", color = p.inkSoft, style = TextType.caption)
        C11Segmented(info.genderOptions.take(5), genderIdx) { genderIdx = it }
    }
    if (info.ageOptions.isNotEmpty()) {
        Text("年龄段", color = p.inkSoft, style = TextType.caption)
        C11Segmented(info.ageOptions.take(5), ageIdx) { ageIdx = it }
    }
    if (info.talentOptions.isNotEmpty()) {
        Text("天赋", color = p.inkSoft, style = TextType.caption)
        info.talentOptions.forEachIndexed { idx, talent ->
            C03OptionButton(
                TextOption(
                    talent, "", "",
                    consequence = if (idx == talentIdx) "已选" else ""
                ),
                onCommand = { talentIdx = idx },
                selected = idx == talentIdx
            )
        }
        if (info.rerollNote.isNotBlank()) Text(
            info.rerollNote, color = p.inkFaint, style = TextType.caption
        )
    }
    if (info.attributeLines.isNotEmpty()) {
        Text("初始属性", color = p.gold, style = TextType.h2)
        info.attributeLines.forEach { C06LedgerRow(it) }
    }
    val command = info.confirmTemplate
        .replace("{name}", info.nameOptions.getOrNull(nameIdx) ?: "")
        .replace("{gender}", info.genderOptions.getOrNull(genderIdx) ?: "")
        .replace("{age}", info.ageOptions.getOrNull(ageIdx) ?: "")
        .replace("{talent}", info.talentOptions.getOrNull(talentIdx) ?: "")
    C03OptionButton(
        if (info.confirmTemplate.isNotBlank() && !command.contains("{")) {
            TextOption("确认入世", "触发童年/开场事件牌", command)
        } else {
            TextOption("确认入世", "触发童年/开场事件牌", "", enabled = false,
                disabledReason = "创建指令模板尚未开放")
        },
        onCommand
    )
}

/** batch6 真模板：出身/姓名/性别/年龄/天赋/属性分配 + 校验确认。 */
@Composable
private fun P04TemplateCreate(info: TextCreateInfo, onCommand: (String) -> Unit) {
    val p = textPalette
    var originIdx by remember(info) {
        mutableIntStateOf(
            info.originOptions.indexOfFirst { it.name == info.defaultOriginName }
                .takeIf { it >= 0 } ?: 0
        )
    }
    val origin = info.originOptions[originIdx.coerceIn(0, info.originOptions.lastIndex)]
    var selectedName by remember(info) {
        mutableStateOf(info.nameOptions.firstOrNull() ?: "")
    }
    var nameWindow by remember(info) { mutableIntStateOf(0) }
    var genderIdx by remember(info) { mutableIntStateOf(0) }
    var ageIdx by remember(info) {
        mutableIntStateOf(
            info.ageOptions.indexOfFirst { it.startsWith("16") }
                .takeIf { it >= 0 } ?: 0
        )
    }
    var talentSelected by remember(info) {
        mutableStateOf(
            if (info.talentPickLimit == 0) info.talents.map { it.id }.toSet()
            else emptySet()
        )
    }
    val defs = TextCreateCombat.attributeDefsFor(origin, info.attributePoints)
    var attrValues by remember(info, originIdx) {
        mutableStateOf(defs.associate { it.key to it.base })
    }
    val spent = defs.sumOf { ((attrValues[it.key] ?: it.base) - it.base).coerceAtLeast(0) }
    val remaining = info.attributePoints - spent

    Text("出身（身份决定难度与接触面）", color = p.gold, style = TextType.h2)
    info.originOptions.forEachIndexed { idx, opt ->
        C03OptionButton(
            TextOption(
                label = opt.name,
                detail = listOf(
                    opt.familyText, opt.birthplaceText, opt.difficultyText
                ).filter { it.isNotBlank() }.joinToString(" · "),
                command = "",
                enabled = opt.command.isNotBlank(),
                disabledReason = if (opt.command.isBlank()) {
                    "该出身指令尚未开放"
                } else "",
                consequence = if (idx == originIdx) "已选" else ""
            ),
            onCommand = { originIdx = idx },
            selected = idx == originIdx
        )
    }
    if (origin.relationsText.isNotBlank()) Text(
        origin.relationsText, color = p.inkSoft, style = TextType.bodyS
    )

    Text("姓名", color = p.gold, style = TextType.h2)
    if (info.nameOptions.isNotEmpty()) {
        val window = (0 until 5).map {
            info.nameOptions[(nameWindow + it) % info.nameOptions.size]
        }.distinct()
        C11Segmented(
            window,
            window.indexOf(selectedName).takeIf { it >= 0 } ?: 0
        ) { selectedName = window[it] }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextGhostButton(
                "换一批", Modifier.weight(1f),
                enabled = info.nameOptions.size > 5
            ) {
                nameWindow = (nameWindow + 5) % info.nameOptions.size
                selectedName = info.nameOptions[nameWindow]
            }
            Text(
                "已选：" + selectedName.ifBlank { "未选" },
                color = p.ink, style = TextType.body,
                modifier = Modifier.weight(1f)
            )
        }
    }
    if (info.customNameAllowed) {
        C09FreeInput(placeholder = "自填姓名（1至8字）", sendLabel = "用此名") {
            selectedName = it.trim()
        }
    }

    if (info.genderOptions.isNotEmpty()) {
        Text("性别", color = p.gold, style = TextType.h2)
        C11Segmented(info.genderOptions.take(5), genderIdx) { genderIdx = it }
    }
    if (info.ageOptions.isNotEmpty()) {
        Text("年龄", color = p.gold, style = TextType.h2)
        C11Segmented(info.ageOptions.take(5), ageIdx) { ageIdx = it }
    }

    Text("天赋", color = p.gold, style = TextType.h2)
    if (info.talents.isEmpty()) {
        Text(
            info.rerollNote.ifBlank { "天赋尚未抽选，未抽不影响开局。" },
            color = p.inkSoft, style = TextType.bodyS
        )
    } else {
        info.talents.forEach { talent ->
            val picked = talent.id in talentSelected
            C03OptionButton(
                TextOption(
                    label = TextCreateCombat.talentLabel(talent),
                    detail = "",
                    command = "",
                    enabled = info.talentPickLimit > 0,
                    disabledReason = if (info.talentPickLimit == 0) {
                        "抽选全取，不可增减"
                    } else "",
                    consequence = if (picked) "已选" else ""
                ),
                onCommand = {
                    talentSelected = if (picked) talentSelected - talent.id
                    else talentSelected + talent.id
                },
                selected = picked
            )
        }
        if (info.rerollNote.isNotBlank()) Text(
            info.rerollNote, color = p.inkFaint, style = TextType.caption
        )
    }

    Text(
        "属性分配（剩余 " + remaining + " / " + info.attributePoints + " 点）",
        color = p.gold, style = TextType.h2
    )
    Text(
        TextCreateCombat.baselineNoteFor(origin),
        color = p.inkFaint, style = TextType.caption
    )
    defs.forEach { def ->
        val value = attrValues[def.key] ?: def.base
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    def.label + " " + value +
                        if (value > def.base) "（基线" + def.base + "+" +
                            (value - def.base) + "）" else "（基线" + def.base + "）",
                    color = p.ink, style = TextType.body
                )
                Text(def.detail, color = p.inkFaint, style = TextType.caption)
            }
            TextGhostButton(
                "−", Modifier.width(52.dp), enabled = value > def.min
            ) { attrValues = attrValues + (def.key to value - 1) }
            TextGhostButton(
                "+", Modifier.width(52.dp),
                enabled = value < def.max && remaining > 0
            ) { attrValues = attrValues + (def.key to value + 1) }
        }
    }

    val selection = TextCreateCombat.CreateSelection(
        originName = origin.name,
        name = selectedName,
        gender = info.genderOptions.getOrNull(genderIdx) ?: "",
        age = info.ageOptions.getOrNull(ageIdx)
            ?.filter { it.isDigit() }?.toIntOrNull() ?: 16,
        talentIds = info.talents.map { it.id }.filter { it in talentSelected },
        attributes = attrValues
    )
    val errors = TextCreateCombat.validateCreate(info, selection)
    if (errors.isNotEmpty()) Text(
        errors.joinToString("；"), color = p.cinnabar, style = TextType.bodyS
    )
    C03OptionButton(
        if (errors.isEmpty()) {
            TextOption(
                "确认入世", "以此出身、姓名与属性开局",
                TextCreateCombat.buildConfirmCommand(info, selection)
            )
        } else {
            TextOption(
                "确认入世", "以此出身、姓名与属性开局", "",
                enabled = false, disabledReason = errors.first()
            )
        },
        onCommand
    )
}


// ---------------------------------------------------------------- P18

@Composable
fun P18SettingsPage(
    ui: TextUiState,
    settings: TextUiSettings,
    onSettings: (TextUiSettings) -> Unit,
    onExitTextMode: () -> Unit,
    onOpenSave: () -> Unit,
    onBack: () -> Unit,
    onDialogueKeySubmit: ((String) -> Unit)? = null,
    onTestChannel: (() -> Unit)? = null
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
                            onExitTextMode, onOpenSave,
                            onDialogueKeySubmit, onTestChannel
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    // 竖屏顶部分段（6 类分两行，避免挤压触控）
                    C11Segmented(
                        categories.take(3),
                        if (category < 3) category else -1
                    ) { category = it }
                    Spacer(Modifier.height(6.dp))
                    C11Segmented(
                        categories.drop(3),
                        if (category >= 3) category - 3 else -1
                    ) { category = it + 3 }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        SettingsBody(
                            category, ui, settings, onSettings,
                            onExitTextMode, onOpenSave,
                            onDialogueKeySubmit, onTestChannel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        TextPrimaryButton(label, Modifier.fillMaxWidth()) { onClick() }
    } else {
        TextGhostButton(label, Modifier.fillMaxWidth()) { onClick() }
    }
}

@Composable
private fun SettingsBody(
    category: Int,
    ui: TextUiState,
    settings: TextUiSettings,
    onSettings: (TextUiSettings) -> Unit,
    onExitTextMode: () -> Unit,
    onOpenSave: () -> Unit,
    onDialogueKeySubmit: ((String) -> Unit)? = null,
    onTestChannel: (() -> Unit)? = null
) {
    val p = textPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        when (category) {
            0 -> { // 画面：全部真接线
                SettingBlock("界面", "全页深色游戏框架") {
                    Text("深色", color = p.gold, style = TextType.body)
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
            1 -> { // 声音：宿主能力位为真才摆滑杆，不摆假滑杆
                if (ui.settingsCaps.volumeWired) {
                    SettingBlock("音量", "主音量/音乐/音效，落宿主设置与音频引擎") {
                        C12Slider(
                            "主音量", settings.masterVolume, 0f..1f, 19,
                            (settings.masterVolume * 100).toInt().toString() + "%"
                        ) { onSettings(settings.copy(masterVolume = it)) }
                        C12Slider(
                            "音乐", settings.musicVolume, 0f..1f, 19,
                            (settings.musicVolume * 100).toInt().toString() + "%"
                        ) { onSettings(settings.copy(musicVolume = it)) }
                        C12Slider(
                            "音效", settings.sfxVolume, 0f..1f, 19,
                            (settings.sfxVolume * 100).toInt().toString() + "%"
                        ) { onSettings(settings.copy(sfxVolume = it)) }
                    }
                } else {
                    Text(
                        "音量滑杆尚未开放（音频引擎落点确认后启用）；" +
                            "当前不显示假滑杆：调了没声音的开关不摆。",
                        color = p.inkSoft, style = TextType.bodyS
                    )
                }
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
                if (ui.settingsCaps.clockWired) {
                    C13SwitchRow(
                        "世界时钟自动推进",
                        "现实 5 分钟=游戏 1 天；关：时辰只随行动推进",
                        settings.worldClockAuto
                    ) { onSettings(settings.copy(worldClockAuto = it)) }
                } else {
                    Text(
                        "世界时钟自动推进（现实 5 分钟=1 天）的开关尚未开放后在此显示。",
                        color = p.inkFaint, style = TextType.caption
                    )
                }
            }
            3 -> { // 游戏
                if (ui.settingsCaps.difficultyOptions.isNotEmpty()) {
                    SettingBlock("难度", "落宿主游戏设置") {
                        C11Segmented(
                            ui.settingsCaps.difficultyOptions.take(5),
                            settings.difficultyIndex.coerceIn(
                                0, ui.settingsCaps.difficultyOptions.lastIndex
                            )
                        ) { onSettings(settings.copy(difficultyIndex = it)) }
                    }
                } else {
                    Text(
                        "难度等游戏开关尚未开放。",
                        color = p.inkSoft, style = TextType.bodyS
                    )
                }
                SettingBlock("江湖联机", "连接炎黄 MUD 服务端，华夏江湖真人同场") {
                    val ctx = LocalContext.current
                    TextPrimaryButton("进入江湖联机", Modifier.fillMaxWidth()) {
                        ctx.startActivity(
                            Intent(ctx, com.wanshi.game.mudclient.MudClientActivity::class.java)
                        )
                    }
                }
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
                    "通道：智谱 GLM Flash 免费版（" + ui.settingsCaps.dialogueModelName +
                        "）手机直连；Key 只存本机 KeyStore，不进指令与日志。" +
                        "未接通时对话走离线语料并明示徽标，不冒充真对话。",
                    color = p.inkSoft, style = TextType.bodyS
                )
                if (ui.settingsCaps.dialogueKeyWired && onDialogueKeySubmit != null) {
                    C09FreeInput(
                        placeholder = "贴入 API Key（只存本机）", sendLabel = "保存"
                    ) { onDialogueKeySubmit(it) }
                    if (onTestChannel != null) {
                        TextGhostButton("测试连通", Modifier.fillMaxWidth()) {
                            onTestChannel()
                        }
                    }
                } else {
                    Text(
                        "Key 填入与连通测试尚未开放（KeyStore 回调确认后启用）。",
                        color = p.inkSoft, style = TextType.bodyS
                    )
                }
            }
            else -> { // 存档与账号
                TextGhostButton("存档管理", Modifier.fillMaxWidth()) { onOpenSave() }
                C06LedgerRow(
                    TextLedgerLine("版本", ui.versionText.ifBlank { "暂无" })
                )
                C06LedgerRow(
                    TextLedgerLine("热更新", ui.updateText.ifBlank { "暂无" })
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
    TextCardColumn {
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
                "尚无存档。开新的人生后，自动存档槽在此呈现。"
            )
        }
        ui.saveSlots.forEach { slot ->
            TextCardColumn {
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
                    else TextGhostButton(
                        "删档（未开放）", Modifier.weight(1f), enabled = false
                    ) {}
                }
            }
        }
        if (ui.bugReportCommand.isNotBlank()) {
            TextGhostButton("导出 bug 码", Modifier.fillMaxWidth()) {
                onCommand(ui.bugReportCommand)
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
                Text(
                    "轮回选择指令尚未开放（魂穿/身穿/全新人生）。",
                    color = p.inkSoft, style = TextType.bodyS
                )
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
