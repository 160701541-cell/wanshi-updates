package com.wanshi.game.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.wanshi.game.*

/**
 * batch2b-4: 场景活动「展示文案」与「引擎指令」分离。
 * WorldEnvironment.commonActivities 是展示文案，旧版直接当指令发，
 * 多数无路由落「暂无门路」/买卖格式错误（假按钮）。逐条核对引擎
 * 指令表（WorldEngine.perform 路由 + 各子引擎 is*Command 谓词）后：
 * 有真落点的原样发；文案对不上指令的映射到真指令（必要时改按钮
 * 文案与实际行为一致）；无落点的 enabled=false 明示未开放。
 * 核对表见 batch2b NOTES.md。未知新文案默认禁用未开放，宁缺勿假。
 */
private data class SceneAction(val label: String, val command: String, val enabled: Boolean = true)

private fun sceneAction(activity: String, state: GameState): SceneAction = when (activity) {
    // 原文案即真指令：打听/询问/拜访对话分支、前往旅行、采集狩猎、
    // 观察调查、求医、制作配方、休息睡觉、读书、主线询问等。
    "打听消息", "拜访熟人", "前往集市", "打听行情", "采药", "钓鱼",
    "观察水流", "伐木", "采矿", "狩猎", "追踪脚印", "观察院墙",
    "求医问诊", "制作止血散", "读书", "吐纳修炼", "询问修行之事",
    "休息", "睡觉", "打听县城消息", "前往修仙坊市", "询问玄市执事",
    "打听灵材来源", "打听边军消息", "求医问药", "捕鱼", "打听海上消息",
    "打听府城消息", "拜访城中人物", "观察环境", "询问当地人" ->
        SceneAction(activity, activity)
    // 主线阶段条件落点：仅 stage5 古观抉择真接线，其余阶段明示时机未到。
    "潜入古观", "敲门求见" ->
        if (state.mainQuestStage == 5) SceneAction(activity, activity)
        else SceneAction(activity + "（时机未到）", "", enabled = false)
    // 买卖类原文案撞买卖正则回格式错误：改看物价（Economy 真结算），
    // 按钮文案同步改「看物价」，与点下去看到的一致。
    "买卖货物", "买卖药材", "购买工具", "购买书籍", "买卖修行物资",
    "买卖皮货马匹", "买卖珍稀药材", "买卖渔获珍珠" ->
        SceneAction("看物价", "看物价")
    // 文案无路由、映射到语义等价的真指令（按钮文案保留原意）。
    "与商贩交谈" -> SceneAction(activity, "询问商贩")
    "查看农事" -> SceneAction(activity, "观察四周")
    "寻找林婶" -> SceneAction(activity, "询问林婶")
    "检查岸边" -> SceneAction(activity, "观察四周")
    "找木匠" -> SceneAction(activity, "询问木匠")
    "请教读书人" -> SceneAction(activity, "询问读书人")
    "查看符纸" -> SceneAction(activity, "观察四周")
    "寻找客栈" -> SceneAction(activity, "打听客栈")
    "寻找商路" -> SceneAction(activity, "打听商路")
    // 「制作家具」无此配方（引擎只回配方表）：落到真配方并改文案。
    "制作家具" -> SceneAction("制作木凳", "制作木凳")
    // 「狩猎采矿」会被资源路由按采矿先拦截：拆成狩猎真指令。
    "狩猎采矿" -> SceneAction("狩猎", "狩猎")
    // 无任何引擎落点：明示未开放禁用，不点了才知道假。
    "整理行囊" -> SceneAction(activity + "（未开放）", "", enabled = false)
    else -> SceneAction(activity + "（未开放）", "", enabled = false)
}

@Composable
fun LifeScreen(
    state: GameState,
    action: String,
    onActionChange: (String) -> Unit,
    onRunAction: () -> Unit,
    onQuestAction: (String) -> Unit,
    onFamilyAction: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onNewLife: () -> Unit,
    latestResult: String,
    revision: Int
) {
    // 数据卡片退二级：首屏只留场景周边/叙事/目标/行动，详情点开再看。
    var showDetail by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            // 场景周边：附近可见物与可做之事，围绕场景行动。
            val sceneProfile = WorldEnvironment.profile(state.location)
            Card(Modifier.fillMaxWidth().border(1.dp, Color(0xFF8A744A), RoundedCornerShape(12.dp))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.location + " · 眼前", style = MaterialTheme.typography.titleSmall,
                        color = Color(0xFFD8B878))
                    Text(sceneProfile.description, style = MaterialTheme.typography.bodySmall)
                    Text("附近：" + sceneProfile.visibleDetails.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFFC0C5B9))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        sceneProfile.commonActivities.take(3).forEach { act ->
                            val sceneAct = sceneAction(act, state)
                            WanshiActionButton(sceneAct.label, Modifier.weight(1f),
                                enabled = sceneAct.enabled) { onQuestAction(sceneAct.command) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // 叙事文本区 + NPC 对话气泡（概念图风格）。
            Card(
                Modifier.fillMaxWidth()
                    .border(1.dp, Color(0xFF8A744A), RoundedCornerShape(12.dp))
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    ProceduralAvatar(state.location,
                        Modifier.size(48.dp).clip(CircleShape)
                            .border(1.dp, Color(0xFFD8B878), CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.location,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            latestResult,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // 主体主循环引导（MASTER_PLAN §1）：阶段/目标/下一步/警示。
            Card(
                Modifier.fillMaxWidth()
                    .border(1.dp, Color(0xFFD8B878), RoundedCornerShape(12.dp))
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val guide = CoreLoop.guide(state)
                    Text(
                        "人生主线 · " + guide.stage.label + "阶段",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color(0xFFD8B878)
                    )
                    Text("当前目标：" + guide.goal, style = MaterialTheme.typography.bodyMedium)
                    guide.nextSteps.forEach {
                        Text("· " + it, style = MaterialTheme.typography.bodySmall)
                    }
                    guide.warnings.forEach {
                        Text("⚠ " + it, style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE0A878))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // 行动宫格：按身份呈现（农民农事/宗门修行/朝堂政务/商人行情）。
            Origins.primaryActions(state).chunked(2).forEach { rowActions ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowActions.forEach { a ->
                        if (a.enabled) {
                            ActionTile(a.glyph, a.title, a.subtitle, Modifier.weight(1f)) {
                                onQuestAction(a.command)
                            }
                        } else {
                            // batch2b-4: 未开放明示禁用态，不渲染可点假钮。
                            WanshiActionButton(a.title + " · " + a.subtitle,
                                Modifier.weight(1f), enabled = false) {}
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            // 跨界门槛入口：想接触另一个世界，先过可见可达成的门槛。
            val gateways = Origins.gateways(state)
            if (gateways.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("跨界门槛 · 想换个活法先过门槛",
                            style = MaterialTheme.typography.titleSmall)
                        gateways.forEach { g ->
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text((if (g.met) "✓ " else "○ ") + g.title +
                                        "：" + g.requirement,
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(g.note, style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF9AA79D))
                                }
                                WanshiActionButton("前往", Modifier.width(72.dp)) { onQuestAction(g.command) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            // 自由行动紧贴场景，不埋进数据卡片。
            OutlinedTextField(
                value = action, onValueChange = onActionChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("自由行动：读书、采药、找人打听、作恶、修仙……") },
                minLines = 1
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onRunAction, modifier = Modifier.fillMaxWidth()) { Text("执行行动") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { showDetail = !showDetail }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showDetail) "收起人生详情 ▴" else "人生详情 · 图鉴/家人/主线/战斗 ▾")
            }
        }
        if (showDetail) {
        item {
            // P4.31 人生图鉴：所有可达身份与达成条件明示，玩家知道能做到什么。
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    var showAtlas by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("人生图鉴 · 你能成为什么", style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFFD8B878))
                        TextButton(onClick = { showAtlas = !showAtlas }) {
                            Text(if (showAtlas) "收起 ▴" else "展开 ▾")
                        }
                    }
                    if (showAtlas) {
                    Text(Court.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Power.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Civilization.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(
                        "当皇帝路径：科举入仕→官职晋升（上朝批奏折）→封王（军功400/宗室）" +
                            "→摄政（势力+国运衰微）→称帝（民心+时机）。" +
                            "夺权多路径：起义建国（布衣）/自立为王（割据）/夺嫡政变（皇室）" +
                            "/垂帘听政称帝（女子入宫）/禅让（民心85）/拥立傀儡（摄政）。" +
                            "掌权后「颁布政令」：轻徭薄赋/禁武令/开海禁/均田令等十二政。" +
                            "王府子弟/皇室宗亲开局离皇权最近（身份池继承点兑换）。",
                        style = MaterialTheme.typography.bodySmall)
                    Text(
                        "身份池：" + Origins.ALL.joinToString("、") {
                            it.name + "(" + StartPools.rarityOf(it.name).label + ")"
                        },
                        style = MaterialTheme.typography.bodySmall)
                    Text(
                        "成就 " + state.achievements.size + "/" + StartPools.ACHIEVEMENTS.size +
                            "：" + StartPools.ACHIEVEMENTS.joinToString("、") {
                                (if (it.id in state.achievements) "✓" else "○") + it.name
                            },
                        style = MaterialTheme.typography.bodySmall)
                    Text(
                        "市场经济：" + Economy.summary(state),
                        style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // P4.28 天下人物谱：眼界解锁可见。
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PopulationPool.chronicleOfFigures(state).forEachIndexed { i, line ->
                        Text(line, style = if (i == 0)
                            MaterialTheme.typography.titleSmall
                        else MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            SectionTitle("我的人生", "身份、能力与当前生活状态")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.name, onValueChange = onNameChange,
                        label = { Text("角色姓名") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Text("出身：" + state.background, style = MaterialTheme.typography.bodyMedium)
                    Text(Lifespan.estimateText(state), style = MaterialTheme.typography.bodySmall)
                    if (state.pastLifeSummary.isNotBlank()) {
                        Text("前世：" + state.pastLifeSummary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("识字 ${state.literacy} · 药学 ${state.herbalism} · 修行积累 ${state.cultivation}")
                    Text(Cultivation.realmText(state), style = MaterialTheme.typography.bodySmall)
                    Text(Cultivation.breakthroughHint(state), style = MaterialTheme.typography.bodySmall)
                    Text("师承宗门：" + Sect.identityText(state), style = MaterialTheme.typography.bodySmall)
                    // 网页预览自查：系统摘要堆叠成墙，默认折叠，点开再看天下大势。
                    var showWorldSummary by remember { mutableStateOf(false) }
                    TextButton(onClick = { showWorldSummary = !showWorldSummary }) {
                        Text(if (showWorldSummary) "收起天下大势 ▴" else "天下大势（势力/列国/秘境…）▾")
                    }
                    if (showWorldSummary) {
                    Text(Techniques.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Martial.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text("江湖：" + Jianghu.identityText(state), style = MaterialTheme.typography.bodySmall)
                    Text("势力外交：" + Diplomacy.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Paths.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text("妖兽生态：" + Beasts.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text("五门派旁门：" + FiveSects.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text("势力演化：" + FactionLifecycle.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Territory.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text("列国概况：" + Nations.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Succession.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Alchemy.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(SecretRealms.summary(state), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("加入丐帮", Modifier.weight(1f)) { onQuestAction("加入丐帮") }
                        WanshiActionButton("门派任务", Modifier.weight(1f)) { onQuestAction("门派任务") }
                        WanshiActionButton("查看隐患", Modifier.weight(1f)) { onQuestAction("查看隐患") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("习武", Modifier.weight(1f)) { onQuestAction("习武") }
                        WanshiActionButton("锻体", Modifier.weight(1f)) { onQuestAction("锻体") }
                        WanshiActionButton("突破武道", Modifier.weight(1f)) { onQuestAction("突破武道") }
                        WanshiActionButton("突破体修", Modifier.weight(1f)) { onQuestAction("突破体修") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("检测灵根", Modifier.weight(1f)) { onQuestAction("检测灵根") }
                        WanshiActionButton("查看功法", Modifier.weight(1f)) { onQuestAction("功法") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("拜师青衣修士", Modifier.weight(1f)) { onQuestAction("拜师青衣修士") }
                        WanshiActionButton("请师父传功", Modifier.weight(1f)) { onQuestAction("请师父传功") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("加入青云宗", Modifier.weight(1f)) { onQuestAction("加入青云宗") }
                        WanshiActionButton("加入散修联盟", Modifier.weight(1f)) { onQuestAction("加入散修联盟") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("宗门任务", Modifier.weight(1f)) { onQuestAction("做宗门任务") }
                        WanshiActionButton("宗门活动", Modifier.weight(1f)) { onQuestAction("参加宗门活动") }
                        WanshiActionButton("兑换聚气散", Modifier.weight(1f)) { onQuestAction("兑换聚气散") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("尝试突破", Modifier.weight(1f)) { onQuestAction("突破") }
                        WanshiActionButton("修炼", Modifier.weight(1f)) { onQuestAction("修炼") }
                    }
                    Text("熟练度：" + Skills.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Civics.summary(state), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("参加科举", Modifier.weight(1f)) { onQuestAction("参加科举") }
                        WanshiActionButton("补缴欠税", Modifier.weight(1f)) { onQuestAction("缴税") }
                        OutlinedButton(
                            onClick = {
                                val heir = state.family.firstOrNull { it.alive }
                                if (heir != null) onQuestAction("立遗嘱给" + heir.relation)
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("立遗嘱") }
                    }
                    Text("闭关快进（年龄与世界同步推进，修为按灵气与熟练度积累）", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("闭关1年", Modifier.weight(1f)) { onQuestAction("闭关一年") }
                        WanshiActionButton("闭关3年", Modifier.weight(1f)) { onQuestAction("闭关三年") }
                        WanshiActionButton("闭关5年", Modifier.weight(1f)) { onQuestAction("闭关五年") }
                        WanshiActionButton("闭关10年", Modifier.weight(1f)) { onQuestAction("闭关十年") }
                    }
                    Text(
                        "模式：" + WorldClock.modeLabel(state) + "（本世锁定）· " +
                            WorldClock.connectionLabel(state),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (WorldClock.isOnline(state)) {
                        // batch2b-4: PK/组队无引擎落点，不再摆 disabled 假钮占位，
                        // 改纯文本明示未开放（服务器开通后再接真入口）。
                        Text("联机 PK / 组队打怪：未开放（待服务器开通）",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9AA79D))
                    }
                    Text("存档运行编号：$revision", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "构建标识：" + BuildInfo.label(
                            BuildConfig.VERSION_NAME, BuildConfig.BUILD_TYPE, BuildConfig.GIT_COMMIT
                        ) + " · " + BuildInfo.releaseNote(BuildConfig.BUILD_TYPE),
                        style = MaterialTheme.typography.bodySmall
                    )
                    WanshiActionButton("开启一段全新人生", Modifier.fillMaxWidth()) { onNewLife() }
                }
            }
        }
        item {
            SectionTitle("家人与童年", LifeBackgrounds.forOrigin(state.background, state.name).homeNote)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.family.forEach { member ->
                        val actualLocation = FamilyEntities.actualLocation(member, state.hour)
                        Text(
                            member.relation + " · " + member.name + "（" + member.age + "岁，" +
                                member.occupation + "，亲近 " + member.affinity +
                                "（" + DialogueLibrary.affinityTier(member.affinity) + "）" +
                                (if (member.married) "，已婚" else "") +
                                (if (member.illness > 0) "，" + LifeCycle.illnessLabel(member.illness) else "") +
                                (if (member.alive) "" else "，已故") + "）",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            FamilyEntities.summary(member, state.hour) +
                                if (member.debt > 0) " · 欠他" + member.debt + "两" else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (member.note.isNotBlank()) {
                            Text(member.note, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(
                            onClick = {
                                onFamilyAction(
                                    if (actualLocation == state.location) {
                                        if (member.alive) "拜访" + member.relation else "祭拜" + member.relation
                                    } else "去" + actualLocation
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                when {
                                    actualLocation != state.location ->
                                        "去" + actualLocation + if (member.alive) "探望" + member.relation else "祭拜" + member.relation
                                    member.alive -> "探望" + member.relation + "（已探望${member.visits}次）"
                                    else -> "祭拜追忆" + member.relation + "（已追忆${member.visits}次）"
                                }
                            )
                        }
                        if (member.alive && actualLocation == state.location) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WanshiActionButton("问候", Modifier.weight(1f)) { onFamilyAction("问候" + member.relation) }
                                WanshiActionButton("帮工", Modifier.weight(1f)) { onFamilyAction("帮" + member.relation + "干活") }
                                WanshiActionButton("赠礼", Modifier.weight(1f)) { onFamilyAction("送礼给" + member.relation) }
                                WanshiActionButton("照料", Modifier.weight(1f)) { onFamilyAction("照料" + member.relation) }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WanshiActionButton("借钱", Modifier.weight(1f)) { onFamilyAction("向" + member.relation + "借钱") }
                                WanshiActionButton(if (member.debt > 0) "还钱·欠" + member.debt else "还钱", Modifier.weight(1f)) { onFamilyAction("还钱给" + member.relation) }
                                WanshiActionButton("道歉", Modifier.weight(1f)) { onFamilyAction("向" + member.relation + "道歉") }
                            }
                        }
                    }
                    if (state.childhood.isNotEmpty()) {
                        Text("童年经历", style = MaterialTheme.typography.titleSmall)
                        state.childhood.forEach { event ->
                            Text(event.age.toString() + "岁 · " + event.title, style = MaterialTheme.typography.bodyMedium)
                            Text(event.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            SectionTitle(if (state.mainQuestStage >= 6) "第二卷 · 玄色印记" else "第一卷 · 溪山失踪案", "主线不是强制任务，你可以随时去过自己的生活")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(MainQuestEngine.title(state.mainQuestStage), style = MaterialTheme.typography.titleMedium)
                    Text(MainQuestEngine.description(state.mainQuestStage))
                    Text("当前目标：${MainQuestEngine.objective(state.mainQuestStage)}", style = MaterialTheme.typography.bodySmall)
                    val questClues = QuestGraph.cluesForDisplay(state)
                    if (questClues.isNotEmpty()) {
                        Text("已获线索", style = MaterialTheme.typography.titleSmall)
                        questClues.forEach { clue ->
                            Text(
                                "· " + clue.title + "（来源：" + clue.source +
                                    " · 可信度 " + clue.credibility +
                                    if (clue.verified) " · 已验证）" else " · 未验证）",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (state.alertLevel > 0) {
                        Text(
                            "警戒：" + state.alertLocation + " " + state.alertLevel +
                                "（" + Stealth.alertLabel(state.alertLevel) +
                                "，随时间消退；潜入可选后巷矮墙/屋顶/正门阴影路线）",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(Seasons.summary(state), style = MaterialTheme.typography.bodySmall)
                    Text(Echoes.summary(state), style = MaterialTheme.typography.bodySmall)
                    if (state.questFailure.isNotBlank()) {
                        Text(
                            "当前阻碍：" + state.questFailure,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    when (state.mainQuestStage) {
                        1 -> Button(onClick = { onQuestAction(if (state.location == "镇外田地") "询问林婶" else "去镇外田地") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "镇外田地") "询问林婶" else "前往镇外田地")
                        }
                        2 -> Button(onClick = { onQuestAction(if (state.location == "溪边") "检查溪边" else "去溪边") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "溪边") "检查溪边" else "前往溪边")
                        }
                        3 -> Button(onClick = { onQuestAction(if (state.location == "山林") "追踪脚印" else "去山林") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "山林") "追踪脚印" else "前往山林")
                        }
                        4 -> Button(onClick = { onQuestAction(if (state.location == "修仙坊市") "询问玄市执事" else "去修仙坊市") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "修仙坊市") "询问玄市执事" else "前往青河县修仙坊市")
                        }
                        5 -> if (state.location != "山中古观") {
                            Button(onClick = { onQuestAction("去山中古观") }, modifier = Modifier.fillMaxWidth()) { Text("前往山中古观") }
                        } else {
                            Text("你准备如何进入古观？不同选择会留下不同后果。", style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { onQuestAction("潜入古观") }, modifier = Modifier.weight(1f)) { Text("潜入") }
                                Button(onClick = { onQuestAction("敲门求见") }, modifier = Modifier.weight(1f)) { Text("交涉") }
                                WanshiActionButton("强闯", Modifier.weight(1f)) { onQuestAction("强闯古观") }
                            }
                        }
                        6 -> Button(onClick = { onQuestAction(if (state.location == "镇外田地") "向林婶复命" else "去镇外田地") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "镇外田地") "向林婶复命" else "前往镇外田地")
                        }
                        7 -> Button(onClick = { onQuestAction(if (state.location == "集市") "询问周掌柜：玄色印记" else "去集市") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "集市") "询问周掌柜玄色印记" else "前往集市")
                        }
                        8 -> Button(onClick = { onQuestAction(if (state.location == "临江府") "调查商行" else "去临江府") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.location == "临江府") "调查商行" else "前往临江府（经青河县）")
                        }
                        9 -> if (state.location != "临江府") {
                            Button(onClick = { onQuestAction("去临江府") }, modifier = Modifier.fillMaxWidth()) { Text("前往临江府") }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { onQuestAction("潜入货仓走后巷") }, modifier = Modifier.weight(1f)) { Text("后巷潜入") }
                                WanshiActionButton("屋顶潜入", Modifier.weight(1f)) { onQuestAction("屋顶潜入货仓") }
                                WanshiActionButton("出示货单交涉", Modifier.weight(1f)) { onQuestAction("出示货单交涉") }
                            }
                            Text("潜入成败由时段、路线、掩体与当前警戒决定；夜里走后巷最稳，被发现也不会堵死主线。", style = MaterialTheme.typography.bodySmall)
                        }
                        else -> Text("本卷结局方式：${state.mainQuestChoice}。你可以继续自由生活。")
                    }
                    if (state.injuryLevel > 0) {
                        Text(
                            "伤势：" + Combat.injuryLabel(state.injuryLevel) +
                                "（每日恢复一档；战绩 " + state.combatWins + "胜" +
                                state.combatLosses + "负）",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text("战斗 · 自走棋式自动结算（布阵预设决定胜负，开打不临场操作）", style = MaterialTheme.typography.titleSmall)
                    ProceduralScene(state = state, tSec = rememberFrameTime(true),
                        modifier = Modifier.fillMaxWidth().height(170.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color(0xFFD8B878), RoundedCornerShape(10.dp)),
                        crowdTier = 1)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(state.name + " · " + Cultivation.realm(state).label, style = MaterialTheme.typography.labelMedium)
                        Text(if (state.location == "临江府") "货仓护卫" else "山林野兽", style = MaterialTheme.typography.labelMedium)
                    }
                    LinearProgressIndicator(progress = { state.health.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                        color = Color(0xFFC0392B), trackColor = Color(0x55333333))
                    Text("气血 " + state.health + "/100 · 体力 " + state.stamina + "/100 · 战绩 " + state.combatWins + "胜" + state.combatLosses + "负", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("⚔ 迎战", Modifier.weight(1f)) { onQuestAction(if (state.location == "临江府") "与护卫交手" else "与野兽搏斗") }
                        WanshiActionButton("强攻", Modifier.weight(1f)) { onQuestAction("强攻") }
                        WanshiActionButton("逃跑", Modifier.weight(1f)) { onQuestAction("逃跑") }
                        WanshiActionButton("投降", Modifier.weight(1f)) { onQuestAction("投降") }
                    }
                    Text("调查（观察 / 搜查 / 追踪 / 比对线索，同一地点每日各一次）", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WanshiActionButton("观察", Modifier.weight(1f)) { onQuestAction("观察四周") }
                        WanshiActionButton("搜查", Modifier.weight(1f)) { onQuestAction("搜查此地") }
                        WanshiActionButton("追踪", Modifier.weight(1f)) { onQuestAction("追踪痕迹") }
                        WanshiActionButton("比对", Modifier.weight(1f)) { onQuestAction("比对线索") }
                    }
                }
            }
        }
        item {
            val scene = WorldEnvironment.profile(state.location)
            val present = state.people.filter { it.location == state.location }
            SectionTitle("当前场景 · ${state.location}", "先看清身边环境，再决定行动")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(scene.description)
                    Text("眼前可见", style = MaterialTheme.typography.titleSmall)
                    scene.visibleDetails.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    Text("此刻在场人物（${present.size}）", style = MaterialTheme.typography.titleSmall)
                    Text(if (present.isEmpty()) "眼下没有熟识人物在此。" else present.joinToString("、") { it.name + "（" + it.occupation + "，" + it.activity + "）" }, style = MaterialTheme.typography.bodySmall)
                    Text("可尝试：" + scene.commonActivities.joinToString("、") {
                        sceneAction(it, state).label
                    }, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            SectionTitle("自由行动", "用自己的方式安排时间")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = action, onValueChange = onActionChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("输入行动，例如：读书一小时、采药、找周掌柜打听消息") },
                        minLines = 2
                    )
                    Button(onClick = onRunAction, modifier = Modifier.fillMaxWidth()) { Text("执行行动") }
                    Text(latestResult, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        }
    }
}
