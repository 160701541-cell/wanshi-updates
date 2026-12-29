package com.wanshi.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wanshi.game.BuildConfig
import com.wanshi.game.BuildInfo
import com.wanshi.game.HotUpdate
import com.wanshi.game.HotUpdateAndroid
import com.wanshi.game.NpcApi
import com.wanshi.game.core.SystemRegistry
import com.wanshi.game.settings.GameSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.4.50 设置重做 (用户:「几kb那种UI, 学学大厂原生手游UI」):
 * 左侧分类页签 + 右侧选项行; 分段选择/滑杆/开关; 触控>=48dp;
 * 只放真接线项 (接线表见 batch2 README), 无假开关。
 */
private val Ink = Color(0xFF101613)
private val Panel = Color(0xFF1B2922)
private val Gold = Color(0xFFD8B878)
private val Cream = Color(0xFFF0E6D2)
private val Weak = Color(0xFF9AA79D)

@Composable
private fun SettingRow(title: String, desc: String, control: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .background(Panel, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Cream, style = MaterialTheme.typography.bodyLarge)
            if (desc.isNotEmpty()) Text(desc, color = Weak,
                style = MaterialTheme.typography.bodySmall)
        }
        control()
    }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.background(Ink, RoundedCornerShape(9.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(min = 56.dp)
                    .background(if (on) Gold else Color.Transparent, RoundedCornerShape(7.dp))
                    .semantics { contentDescription = "选项-" + label }
                    .clickable { onPick(i) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) Ink else Cream, maxLines = 1,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun SliderRow(title: String, desc: String, value: Float,
                      range: ClosedFloatingPointRange<Float>, format: (Float) -> String,
                      onChange: (Float) -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(title, color = Cream, style = MaterialTheme.typography.bodyLarge)
                if (desc.isNotEmpty()) Text(desc, color = Weak,
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(format(value), color = Gold, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { contentDescription = "滑杆-" + title },
            colors = SliderDefaults.colors(thumbColor = Gold, activeTrackColor = Gold))
    }
}

@Composable
fun SettingsScreen(
    settings: GameSettings,
    onSettingsChange: (GameSettings) -> Unit,
    apiConfig: NpcApi.ApiConfig,
    onSaveApi: (String, String, String) -> Unit,
    onClearApi: () -> Unit,
    revision: Int,
    onNewLife: () -> Unit,
    onClearSave: () -> Unit
) {
    var category by remember { mutableIntStateOf(0) }
    var apiUrl by remember(apiConfig.baseUrl) { mutableStateOf(apiConfig.baseUrl) }
    var apiModel by remember(apiConfig.model) { mutableStateOf(apiConfig.model) }
    var apiKey by remember { mutableStateOf("") }
    var confirmClearSave by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val categories = listOf("画面", "声音", "操作", "游戏", "存档与账号")

    Row(Modifier.fillMaxSize().background(Ink)) {
        // 左侧分类页签
        Column(
            Modifier.width(132.dp).fillMaxHeight()
                .background(Color(0xFF14201A)).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("设置", color = Gold, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
            categories.forEachIndexed { i, label ->
                val on = i == category
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .background(if (on) Panel else Color.Transparent,
                            RoundedCornerShape(9.dp))
                        .border(1.dp, if (on) Gold else Color.Transparent,
                            RoundedCornerShape(9.dp))
                        .semantics { contentDescription = "设置分类-" + label }
                        .clickable { category = i }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(label, color = if (on) Gold else Cream, maxLines = 1,
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.weight(1f))
            Text("v" + BuildConfig.VERSION_NAME, color = Weak,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(8.dp))
        }
        // 右侧选项区
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(categories[category], color = Cream,
                style = MaterialTheme.typography.titleMedium)
            when (category) {
                0 -> {
                    SettingRow("画质", "人群密度档位") {
                        Segmented(listOf("流畅", "均衡", "精致"), settings.qualityTier) {
                            onSettingsChange(settings.copy(qualityTier = it)) }
                    }
                    SettingRow("帧率上限", "场景动画帧节流, 不限为满帧") {
                        val caps = listOf(0, 30, 60, 120)
                        Segmented(listOf("不限", "30", "60", "120"),
                            caps.indexOf(settings.frameCap).coerceAtLeast(0)) {
                            onSettingsChange(settings.copy(frameCap = caps[it])) }
                    }
                    SliderRow("字体大小", "全界面字号倍率", settings.fontScale, 0.8f..1.4f,
                        { "%.1f".format(it) }) {
                        onSettingsChange(settings.copy(fontScale = it)) }
                    SettingRow("界面动画", "关后人群降为低密度") {
                        Switch(checked = settings.animationsEnabled,
                            onCheckedChange = {
                                onSettingsChange(settings.copy(animationsEnabled = it)) })
                    }
                    SettingRow("帧率显示", "左上 FPS 小字") {
                        Switch(checked = settings.showFpsHud,
                            onCheckedChange = {
                                onSettingsChange(settings.copy(showFpsHud = it)) })
                    }
                    SettingRow("触摸数字", "触摸延迟小字") {
                        Switch(checked = settings.showTouchFeedback,
                            onCheckedChange = {
                                onSettingsChange(settings.copy(showTouchFeedback = it)) })
                    }
                    SettingRow("测试分区框", "排查触摸时开") {
                        Switch(checked = settings.showTouchZones,
                            onCheckedChange = {
                                onSettingsChange(settings.copy(showTouchZones = it)) })
                    }
                }
                1 -> {
                    SliderRow("主音量", "", settings.masterVolume, 0f..1f,
                        { (it * 100).toInt().toString() + "%" }) {
                        onSettingsChange(settings.copy(masterVolume = it)) }
                    SliderRow("音乐", "", settings.musicVolume, 0f..1f,
                        { (it * 100).toInt().toString() + "%" }) {
                        onSettingsChange(settings.copy(musicVolume = it)) }
                    SliderRow("音效", "环境音随主音量", settings.sfxVolume, 0f..1f,
                        { (it * 100).toInt().toString() + "%" }) {
                        onSettingsChange(settings.copy(sfxVolume = it)) }
                }
                2 -> {
                    SliderRow("摇杆灵敏度", "", settings.joySensitivity, 0.6f..1.6f,
                        { "%.1f".format(it) }) {
                        onSettingsChange(settings.copy(joySensitivity = it)) }
                    SliderRow("摇杆大小", "", settings.joyScale, 0.65f..1.15f,
                        { (it * 100).toInt().toString() + "%" }) {
                        onSettingsChange(settings.copy(joyScale = it)) }
                    SettingRow("震动反馈", "按钮按下震动") {
                        Switch(checked = settings.hapticsEnabled,
                            onCheckedChange = {
                                onSettingsChange(settings.copy(hapticsEnabled = it)) })
                    }
                }
                3 -> {
                    SettingRow("偷袭预警", "") {
                        Switch(checked = settings.ambushWarning,
                            onCheckedChange = {
                                onSettingsChange(settings.copy(ambushWarning = it)) })
                    }
                    SettingRow("战报详略", "") {
                        Segmented(listOf("简", "中", "详"),
                            settings.warReportDetail.coerceIn(0, 2)) {
                            onSettingsChange(settings.copy(warReportDetail = it)) }
                    }
                    Text("世界时钟固定为现实5分钟=游戏1天, 无倍速档。",
                        color = Weak, style = MaterialTheme.typography.bodySmall)
                    Text("自动战斗/省电模式尚未接线, 不摆假开关。",
                        color = Weak, style = MaterialTheme.typography.bodySmall)
                }
                else -> {
                    SettingRow("开启全新人生", "当前人生结束, 重新投胎") {
                        Button(onClick = onNewLife,
                            modifier = Modifier.heightIn(min = 48.dp)
                                .semantics { contentDescription = "开启全新人生入口" }) {
                            Text("新人生") }
                    }
                    Text("NPC API 接口", color = Gold,
                        style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(value = apiUrl, onValueChange = { apiUrl = it },
                        label = { Text("接口地址，如 https://api.openai.com/v1") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = apiModel, onValueChange = { apiModel = it },
                        label = { Text("模型名") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = apiKey, onValueChange = { apiKey = it },
                        label = { Text(if (apiConfig.hasKey) "API Key（已保存，留空不改）" else "API Key") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { onSaveApi(apiUrl, apiModel, apiKey) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("保存 API 配置") }
                        OutlinedButton(onClick = onClearApi,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("清除配置与 Key") }
                    }
                    HotUpdateSection()
                    Text("存档运行编号：$revision", color = Weak,
                        style = MaterialTheme.typography.bodySmall)
                    Text("构建标识：" + BuildInfo.label(
                        BuildConfig.VERSION_NAME, BuildConfig.BUILD_TYPE,
                        BuildConfig.GIT_COMMIT) + " · " +
                        BuildInfo.releaseNote(BuildConfig.BUILD_TYPE) + " · " +
                        com.wanshi.game.AssetPack.summary(),
                        color = Weak, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { confirmReset = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("恢复默认设置") }
                    OutlinedButton(onClick = { confirmClearSave = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("清除存档（危险）") }
                    Text("已登记系统", color = Gold,
                        style = MaterialTheme.typography.titleSmall)
                    SystemRegistry.registerBuiltIns()
                    for (cat in SystemRegistry.Category.values()) {
                        Text(cat.label + "：" + SystemRegistry.byCategory(cat)
                            .joinToString("、") { it.name },
                            color = Weak, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认设置？") },
            text = { Text("画面/声音/操作/游戏设置回到默认, 存档与 API 不受影响。") },
            confirmButton = { TextButton(onClick = {
                confirmReset = false; onSettingsChange(GameSettings()) }) { Text("恢复默认") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("取消") } })
    }
    if (confirmClearSave) {
        AlertDialog(onDismissRequest = { confirmClearSave = false },
            title = { Text("清除存档？") },
            text = { Text("当前人生存档将被删除，重启游戏后从新人生开始。API 配置不受影响。此操作不可恢复。") },
            confirmButton = { TextButton(onClick = {
                confirmClearSave = false; onClearSave() }) { Text("确认清除") } },
            dismissButton = { TextButton(onClick = { confirmClearSave = false }) { Text("取消") } })
    }
}

@Composable
private fun HotUpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var manifestUrl by remember {
        mutableStateOf(context.getSharedPreferences("wanshi-hotupdate", 0)
            .getString("manifestUrl", HotUpdate.DEFAULT_MANIFEST_URL)
            ?: HotUpdate.DEFAULT_MANIFEST_URL)
    }
    var updateStatus by remember { mutableStateOf(HotUpdateAndroid.summary(context)) }
    var updating by remember { mutableStateOf(false) }
    Text("游戏内热更新", color = Gold, style = MaterialTheme.typography.titleSmall)
    Text(updateStatus, color = Cream, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(value = manifestUrl, onValueChange = { manifestUrl = it },
        label = { Text("更新清单地址（HTTPS）") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(enabled = !updating, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            onClick = {
                context.getSharedPreferences("wanshi-hotupdate", 0)
                    .edit().putString("manifestUrl", manifestUrl.trim()).apply()
                updating = true; updateStatus = "检查更新中…"
                scope.launch {
                    val manifest = withContext(Dispatchers.IO) {
                        HotUpdateAndroid.fetchManifest(manifestUrl.trim()) }
                    if (manifest == null) {
                        updateStatus = "未获取到更新清单（地址未配置/网络/格式问题），继续使用本地版本。"
                        updating = false
                    } else {
                        val result = withContext(Dispatchers.IO) {
                            HotUpdateAndroid.performUpdate(context, manifest) { msg ->
                                updateStatus = msg } }
                        updateStatus = result.message + "\n" + HotUpdateAndroid.summary(context)
                        updating = false
                    }
                }
            }) { Text(if (updating) "更新中…" else "检查并更新") }
        OutlinedButton(enabled = !updating, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            onClick = {
                updateStatus = HotUpdateAndroid.rollback(context).message + "\n" +
                    HotUpdateAndroid.summary(context)
            }) { Text("回滚上一版") }
    }
    OutlinedButton(enabled = !updating, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        onClick = {
            updating = true; updateStatus = "检查安装包更新…"
            scope.launch {
                val upd = withContext(Dispatchers.IO) {
                    HotUpdateAndroid.fetchApkUpdate(manifestUrl.trim()) }
                updateStatus = if (upd == null) "未获取到安装包更新信息（托管未发布/网络）"
                else withContext(Dispatchers.IO) {
                    HotUpdateAndroid.downloadAndInstallApk(context, upd) {
                        updateStatus = it }.message }
                updating = false
            }
        }) { Text("检查安装包更新（APK自更新）") }
    val announcement = HotUpdateAndroid.remoteConfig(context).announcement
    if (announcement.isNotBlank()) {
        Text("公告：" + announcement, color = Weak,
            style = MaterialTheme.typography.bodySmall)
    }
}
