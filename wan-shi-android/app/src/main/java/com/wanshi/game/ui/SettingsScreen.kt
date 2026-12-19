package com.wanshi.game.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.wanshi.game.BuildConfig
import com.wanshi.game.BuildInfo
import com.wanshi.game.HotUpdate
import com.wanshi.game.HotUpdateAndroid
import com.wanshi.game.NpcApi
import com.wanshi.game.core.SystemRegistry
import com.wanshi.game.settings.GameSettings

/**
 * 设置独立页（架构治理第二批）：画面/玩法/API/存档四分类统一在此，
 * API 表单从人生页迁出。新设置项只加 GameSettings 模型并在此分类渲染。
 */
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
    var apiUrl by remember(apiConfig.baseUrl) { mutableStateOf(apiConfig.baseUrl) }
    var apiModel by remember(apiConfig.model) { mutableStateOf(apiConfig.model) }
    var apiKey by remember { mutableStateOf("") }
    var confirmClearSave by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SectionTitle("设置", "画面、玩法、API 接口与存档管理") }
        item { // v0.4.2 横屏: 新人生入口置顶,不用滚到存档卡
            OutlinedButton(onClick = onNewLife, modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = "开启全新人生入口" }) {
                Text("开启一段全新人生")
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(GameSettings.Companion.Category.DISPLAY.label, style = MaterialTheme.typography.titleSmall)
                    Text("字号倍率：" + settings.fontScale, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onSettingsChange(settings.copy(fontScale = (settings.fontScale - 0.1f).coerceAtLeast(0.8f))) },
                            modifier = Modifier.weight(1f)
                        ) { Text("字小一点") }
                        OutlinedButton(
                            onClick = { onSettingsChange(settings.copy(fontScale = (settings.fontScale + 0.1f).coerceAtMost(1.4f))) },
                            modifier = Modifier.weight(1f)
                        ) { Text("字大一点") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("界面动画", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.animationsEnabled,
                            onCheckedChange = { onSettingsChange(settings.copy(animationsEnabled = it)) }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("帧率显示", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "主画面小地图下方显示 FPS、帧时间、绘制耗时与 batches（预算50），默认开常显，可在设置里关",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = settings.showFpsHud,
                            onCheckedChange = { onSettingsChange(settings.copy(showFpsHud = it)) }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("触摸数字", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "主画面帧率下方小字显示触→帧延迟ms，默认开常显，可在设置里关",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = settings.showTouchFeedback,
                            onCheckedChange = { onSettingsChange(settings.copy(showTouchFeedback = it)) }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("测试分区框", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "摇杆/镜头/按钮彩色分区框与触摸点轨迹，默认关隐藏，排查触摸时才开",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = settings.showTouchZones,
                            onCheckedChange = { onSettingsChange(settings.copy(showTouchZones = it)) }
                        )
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(GameSettings.Companion.Category.GAMEPLAY.label, style = MaterialTheme.typography.titleSmall)
                    Text("世界时钟速度：" + settings.worldClockSpeed + " 倍", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.5f, 1.0f, 2.0f).forEach { speed ->
                            OutlinedButton(
                                onClick = { onSettingsChange(settings.copy(worldClockSpeed = speed)) },
                                modifier = Modifier.weight(1f)
                            ) { Text((if (settings.worldClockSpeed == speed) "✓ " else "") + speed + "倍") }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("偷袭预警提示", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.ambushWarning,
                            onCheckedChange = { onSettingsChange(settings.copy(ambushWarning = it)) }
                        )
                    }
                    Text("战报详略", style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("简略", "标准", "详细").forEachIndexed { index, label ->
                            OutlinedButton(
                                onClick = { onSettingsChange(settings.copy(warReportDetail = index)) },
                                modifier = Modifier.weight(1f)
                            ) { Text((if (settings.warReportDetail == index) "✓ " else "") + label) }
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(GameSettings.Companion.Category.API.label, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "填你自己的 OpenAI 兼容 API 后，人物档案里可自由对话/下指令；" +
                            "引擎决定 NPC 人设框架，模型只在框架内说话并提出行动意图，" +
                            "行动经引擎校验才结算。未填或请求失败自动回退离线语料。" +
                            "Key 只加密存本机，不进存档；API 费用由你的账户承担。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = apiUrl, onValueChange = { apiUrl = it },
                        label = { Text("接口地址，如 https://api.openai.com/v1") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiModel, onValueChange = { apiModel = it },
                        label = { Text("模型名") },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey, onValueChange = { apiKey = it },
                        label = { Text(if (apiConfig.hasKey) "API Key（已保存，留空不改）" else "API Key") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = { onSaveApi(apiUrl, apiModel, apiKey); apiKey = "" },
                            modifier = Modifier.weight(1f)
                        ) { Text("保存 API 配置") }
                        OutlinedButton(onClick = onClearApi, modifier = Modifier.weight(1f)) {
                            Text("清除配置与 Key")
                        }
                    }
                    Text(
                        if (apiConfig.enabled) "状态：已启用（人物档案自由输入框可用）"
                        else "状态：未启用（离线语料）",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(GameSettings.Companion.Category.SAVE.label, style = MaterialTheme.typography.titleSmall)
                    Text("存档运行编号：$revision", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "构建标识：" + BuildInfo.label(
                            BuildConfig.VERSION_NAME, BuildConfig.BUILD_TYPE, BuildConfig.GIT_COMMIT
                        ) + " · " + BuildInfo.releaseNote(BuildConfig.BUILD_TYPE) +
                            " · " + com.wanshi.game.AssetPack.summary(),
                        style = MaterialTheme.typography.bodySmall
                    )
                    // 新人生入口只保留页首唯一一份: 同文案双入口在LazyColumn
                    // 同屏组合时语义节点重名, 点击定位歧义(开局入口不可达同类)。
                    OutlinedButton(
                        onClick = { confirmClearSave = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("清除存档（危险）") }
                }
            }
        }
        item {
            // H1 热更新入口（MASTER_PLAN §7 P0）：检查/下载/校验/激活/回滚。
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var manifestUrl by remember {
                mutableStateOf(
                    context.getSharedPreferences("wanshi-hotupdate", 0)
                        .getString("manifestUrl", HotUpdate.DEFAULT_MANIFEST_URL) ?: HotUpdate.DEFAULT_MANIFEST_URL)
            }
            var updateStatus by remember {
                mutableStateOf(HotUpdateAndroid.summary(context))
            }
            var updating by remember { mutableStateOf(false) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("游戏内热更新", style = MaterialTheme.typography.titleSmall)
                    Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "普通内容/美术/配置更新在游戏内完成，不用重装 APK；" +
                            "下载后校验哈希、失败回滚、存档不受影响、离线可用本地版。" +
                            if (HotUpdate.RELEASE_PUBLIC_KEY_B64.isBlank())
                                "（发布签名公钥未配置：哈希强制校验，正式发布前需配置）" else "",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = manifestUrl, onValueChange = { manifestUrl = it },
                        label = { Text("更新清单地址（HTTPS）") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            enabled = !updating,
                            onClick = {
                                context.getSharedPreferences("wanshi-hotupdate", 0)
                                    .edit().putString("manifestUrl", manifestUrl.trim()).apply()
                                updating = true
                                updateStatus = "检查更新中…"
                                scope.launch {
                                    val manifest = withContext(Dispatchers.IO) {
                                        HotUpdateAndroid.fetchManifest(manifestUrl.trim())
                                    }
                                    if (manifest == null) {
                                        updateStatus = "未获取到更新清单（地址未配置/网络/格式问题），" +
                                            "继续使用本地版本。"
                                        updating = false
                                    } else {
                                        val result = withContext(Dispatchers.IO) {
                                            HotUpdateAndroid.performUpdate(context, manifest) { msg ->
                                                updateStatus = msg
                                            }
                                        }
                                        updateStatus = result.message + "\n" +
                                            HotUpdateAndroid.summary(context)
                                        updating = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (updating) "更新中…" else "检查并更新") }
                        OutlinedButton(
                            enabled = !updating,
                            onClick = {
                                updateStatus = HotUpdateAndroid.rollback(context).message +
                                    "\n" + HotUpdateAndroid.summary(context)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("回滚上一版") }
                    }
                    OutlinedButton(enabled = !updating, modifier = Modifier.fillMaxWidth(), onClick = {
                        updating = true; updateStatus = "检查安装包更新…"
                        scope.launch {
                            val upd = withContext(Dispatchers.IO) { HotUpdateAndroid.fetchApkUpdate(manifestUrl.trim()) }
                            updateStatus = if (upd == null) "未获取到安装包更新信息（托管未发布/网络）"
                            else withContext(Dispatchers.IO) { HotUpdateAndroid.downloadAndInstallApk(context, upd) { updateStatus = it }.message }
                            updating = false
                        }
                    }) { Text("检查安装包更新（APK自更新）") }
                    val announcement = HotUpdateAndroid.remoteConfig(context).announcement
                    if (announcement.isNotBlank()) {
                        Text("公告：" + announcement, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("已登记系统", style = MaterialTheme.typography.titleSmall)
                    SystemRegistry.registerBuiltIns()
                    for (category in SystemRegistry.Category.values()) {
                        Text(
                            category.label + "：" +
                                SystemRegistry.byCategory(category).joinToString("、") { it.name },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
    if (confirmClearSave) {
        AlertDialog(
            onDismissRequest = { confirmClearSave = false },
            title = { Text("清除存档？") },
            text = { Text("当前人生存档将被删除，重启游戏后从新人生开始。API 配置不受影响。此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = { confirmClearSave = false; onClearSave() }) { Text("确认清除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSave = false }) { Text("取消") }
            }
        )
    }
}
