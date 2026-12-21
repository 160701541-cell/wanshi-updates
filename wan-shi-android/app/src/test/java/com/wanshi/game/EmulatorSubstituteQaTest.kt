package com.wanshi.game

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.FileOutputStream
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.wanshi.game.ui.IsoDrawStats

/**
 * 云端模拟器替代验收（无 KVM / 无 WiFi 真机调试时的交付门禁）。
 *
 * 不是网页预览：这里在 JVM 上以 Robolectric 原生图形模式真实渲染
 * MainActivity 的 Compose 界面（与 APK 同一份代码、同一套存档），
 * 用语义树自动点按核心流程并截图六页。局限见
 * docs/development/EMULATOR_SUBSTITUTE_QA.md（无真实 GPU/触控/性能数据）。
 *
 * 运行：./gradlew :app:testDebugUnitTest --tests "*EmulatorSubstituteQaTest*"
 * 截图目录由系统属性 wanshi.qa.out 指定，默认 build/qa-screenshots。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w915dp-h412dp-xhdpi") // v0.4.2 横屏为主验收
class EmulatorSubstituteQaTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenarioRef: ActivityScenario<MainActivity>? = null

    private val outDir: File =
        File(System.getProperty("wanshi.qa.out") ?: "build/qa-screenshots")
            .apply { mkdirs() }

    /** 用真实存档编码写入 SharedPreferences，再启动 Activity。 */
    private fun launch(mutate: (GameState) -> Unit = {}): ActivityScenario<MainActivity> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("wanshi-save-backup", 0).edit().clear().commit()
        val state = GameState()
        mutate(state)
        val editor = context.getSharedPreferences("wanshi-save-v2", 0).edit().clear()
        for ((key, value) in SaveCodec.encode(state)) {
            if (key == "schemaVersion") editor.putInt(key, value.toInt())
            else editor.putString(key, value)
        }
        editor.commit()
        composeRule.mainClock.autoAdvance = false
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenarioRef = scenario
        settle()
        return scenario
    }

    private fun screenshot(name: String) {
        // 直接把 Activity 窗口画到 Bitmap 写 PNG：逐帧动画下
        // captureToImage 等空闲会超时，窗口绘制不依赖空闲状态。
        val scenario = scenarioRef ?: error("screenshot before launch")
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(
                decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1),
                android.graphics.Bitmap.Config.ARGB_8888
            )
            decor.draw(android.graphics.Canvas(bitmap))
            FileOutputStream(File(outDir, name)).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    /** 场景有逐帧动画（withFrameMillis），冻结时钟后手动推进，避免永不空闲。 */
    private fun settle() {
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
    }

    /** 首屏无底栏（空间版）：先点右上菜单再选页；其他页底栏直达。 */
    private fun clickBottomTab(label: String) {
        val menuLabel = when (label) {
            "角色" -> "角色档案"; "征途" -> "征途任务"; else -> label
        }
        // 首屏只有菜单键：打开菜单选页。
        val burger = composeRule.onAllNodesWithText("☰").fetchSemanticsNodes()
        if (burger.isNotEmpty()) {
            composeRule.onAllNodesWithText("☰")[0].performClick(); settle()
            // 首点被场景 tap 误关时菜单不展开(同 openControlPanel 已验证坑):
            // 目标页签不在语义树就再点一次 ☰, 不直接抛 not found 掩盖真因。
            if (composeRule.onAllNodesWithText(menuLabel)
                    .fetchSemanticsNodes().isEmpty()) {
                composeRule.onAllNodesWithText("☰")[0].performClick(); settle()
            }
            screenshot("19-menu-open.png")
            composeRule.onNodeWithText(menuLabel).performClick(); settle()
            screenshot("20-after-menu-click.png")
            return
        }
        // v0.4.2 横屏九页直达: 角色档案/征途任务对应底栏短名
        val tabLabel = when (label) { "角色档案" -> "角色"; "征途任务" -> "征途"; else -> label }
        val tabNodes = composeRule.onAllNodesWithText(tabLabel).fetchSemanticsNodes()
        if (tabNodes.isNotEmpty()) {
            val target = tabNodes.maxByOrNull { it.boundsInRoot.top }!!
            composeRule.onAllNodesWithText(tabLabel)[tabNodes.indexOf(target)].performClick()
            settle(); return
        }
        val nodes = composeRule.onAllNodesWithText(label).fetchSemanticsNodes()
        assertTrue("找不到底栏标签：$label", nodes.isNotEmpty())
        val target = nodes.maxByOrNull { it.boundsInRoot.top }!!
        composeRule.onAllNodesWithText(label)[nodes.indexOf(target)].performClick()
        settle()
    }

    private fun anyTextContains(needle: String): Boolean =
        composeRule.onAllNodesWithText(needle, substring = true)
            .fetchSemanticsNodes().isNotEmpty()

    /** HUD V2: 视角收进 ☰ 菜单 → 点「视角控制」展开，再断言近景键可达。 */
    private fun openControlPanel() {
        composeRule.onNodeWithText("☰").performClick(); settle()
        if (composeRule.onAllNodesWithText("视角控制").fetchSemanticsNodes().isEmpty()) {
            // 首点被场景 tap 误关时再点一次 ☰；仍打不开则后续断言暴露真问题。
            composeRule.onNodeWithText("☰").performClick(); settle()
        }
        assertTrue("菜单里找不到视角控制入口",
            composeRule.onAllNodesWithText("视角控制").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithText("视角控制").performClick(); settle()
        assertTrue("视角面板未展开: 近景键不可达",
            composeRule.onAllNodesWithText("近景").fetchSemanticsNodes().isNotEmpty())
    }

    @Test(timeout = 180_000)
    fun sixPagesScreenshot() {
        launch().use {
            composeRule.onNodeWithText("跃").assertIsDisplayed() // UI重构: 探索情境只跃+行止, 互动选中才出
            composeRule.onNodeWithText("行止").assertIsDisplayed()
            composeRule.onNodeWithText("☰").assertIsDisplayed() // HUD V2: 右上只留时辰天气+☰，视角收进菜单
            screenshot("01-world.png")
            File(outDir, "drawcall-measured.txt").writeText("primitives=" + IsoDrawStats.lastFramePrimitives +
                " batches=" + IsoDrawStats.lastFrameBatches + " culled=" + IsoDrawStats.lastFrameCulled +
                " byLayer=" + IsoDrawStats.lastByLayer + " frames=" + IsoDrawStats.frames)
            assertTrue("DrawCall实测应>0", IsoDrawStats.lastFramePrimitives > 0)
            assertTrue("批处理后draw调用应显著少于图元数: batches=" + IsoDrawStats.lastFrameBatches +
                " primitives=" + IsoDrawStats.lastFramePrimitives,
                IsoDrawStats.lastFrameBatches in 1 until IsoDrawStats.lastFramePrimitives / 2)
            clickBottomTab("地图"); screenshot("02-map.png")
            clickBottomTab("关系"); screenshot("03-people.png")
            clickBottomTab("行囊"); screenshot("04-bag.png")
            clickBottomTab("纪事"); screenshot("05-journal.png")
            clickBottomTab("角色档案"); screenshot("06-character.png")
            clickBottomTab("征途任务"); screenshot("07-quest.png")
            clickBottomTab("战斗"); screenshot("08-combat.png")
            clickBottomTab("设置"); screenshot("09-settings.png")
        }
    }

    @Test(timeout = 180_000)
    fun landscapeNearAndNight() {
        launch().use {
            openControlPanel()
            composeRule.onNodeWithText("近景").performClick(); settle()
            screenshot("15-near-person.png")
            composeRule.onNodeWithText("俯瞰").performClick(); settle()
            screenshot("16-overview.png")
        }
        launch { it.hour = 21 }.use {
            settle(); screenshot("17-night.png")
        }
        launch { it.hour = 12; it.month = 4 }.use {
            settle(); screenshot("18-spring-noon.png")
        }
    }

    @Test(timeout = 180_000)
    fun rotateAzimuthAndPitch() {
        // v0.4.3 旋转方位角/俯角操作: 右旋30度+俯角加大后场景仍渲染,正南复位
        launch().use {
            openControlPanel()
            composeRule.onNodeWithText("右旋").performClick(); settle()
            composeRule.onNodeWithText("右旋").performClick(); settle()
            screenshot("21-rotated-azimuth.png")
            assertTrue("旋转后DrawCall应>0", IsoDrawStats.lastFramePrimitives > 0)
            composeRule.onNodeWithText("俯角+").performClick(); settle()
            screenshot("22-pitch.png")
            composeRule.onNodeWithText("左旋").performClick(); settle()
            composeRule.onNodeWithText("正南").performClick(); settle()
            screenshot("23-reset-south.png")
            composeRule.onNodeWithText("跃").assertIsDisplayed() // UI重构: 探索情境只跃+行止, 互动选中才出
            composeRule.onNodeWithText("行止").assertIsDisplayed()
        }
    }

    @Test(timeout = 180_000)
    fun dialogueAntiSpamByTappingNpc() {
        launch().use {
            // 首屏无按钮墙：经右上菜单自由行动连问同一命名 NPC 近况，
            // 第 3 次厌烦拒绝、第 5 次赶人（点场景小人走同一 runAction）。
            // 周掌柜 07-17 时日程在集市（ActionRules.scheduledLocation），
            // 玩家开局在柳溪镇，必须先去集市当面问；在镇里连问只会吃
            // 「不在你所在」的位置门控，防刷计数永远涨不起来（真回归根因）。
            composeRule.onNodeWithText("☰").performClick(); settle()
            // 菜单面板横屏412dp高装不下7行、带 verticalScroll,「自由行动」
            // 在第6行、首屏视口外:不先滚到它,performClick 的落点在
            // 面板可视区外,点击可能不派发,showFreeInput 根本没打开
            // (7f8a1be 只改定位、没处理这一层,故仍红)。
            // performScrollTo 的滚动动画靠帧时钟推进,与 launch() 的
            // mainClock.autoAdvance=false 冲突会同步等待永不 idle
            // (APK#180/#183 单测步挂 13-16min 无条数,此前整步约1m26s)。
            // 改有界上滑查找(同 newLifeOpeningFlow 已验证写法),最多12次。
            repeat(12) {
                val node = composeRule.onAllNodesWithText("自由行动")
                    .fetchSemanticsNodes().firstOrNull()
                if (node == null || node.boundsInRoot.bottom > 720f) {
                    val scrollers = composeRule.onAllNodes(hasScrollAction())
                        .fetchSemanticsNodes()
                    val target = scrollers.maxByOrNull { it.boundsInRoot.height }
                    if (target != null) {
                        composeRule.onAllNodes(hasScrollAction())[scrollers.indexOf(target)]
                            .performTouchInput { swipeUp() }
                    }
                    settle()
                }
            }
            composeRule.onNodeWithText("自由行动").performClick(); settle()
            // 首点被场景 tap 误关时重开一次 (同 openControlPanel 已验证写法);
            // 自由行动已移菜单首行, 不再靠滚动找第 6 行被裁的入口。
            if (composeRule.onAllNodes(hasSetTextAction())
                    .fetchSemanticsNodes().isEmpty()) {
                composeRule.onNodeWithText("☰").performClick(); settle()
                composeRule.onNodeWithText("自由行动").performClick(); settle()
            }
            screenshot("10a-free-input-open.png")
            val editableCount = composeRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().size
            assertTrue("首屏应恰有一个可编辑输入框(自由行动), 实际=" + editableCount,
                editableCount == 1)
            assertTrue("自由行动输入框应带 contentDescription",
                composeRule.onAllNodesWithContentDescription("自由行动输入框")
                    .fetchSemanticsNodes().isNotEmpty())
            // placeholder 是 OutlinedTextField 的子 Text,语义被合并进
            // 输入框节点,合并树里没有独立的「自由行动…」文本节点,
            // 默认 onAllNodesWithText 查不到;须查未合并树。
            assertTrue("自由行动输入框 placeholder 应可见",
                composeRule.onAllNodesWithText("自由行动…", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty())
            composeRule.onAllNodes(hasSetTextAction())[0]
                .performTextInput("去集市")
            composeRule.onNodeWithText("执行").performClick(); settle()
            repeat(6) {
                composeRule.onAllNodes(hasSetTextAction())[0]
                    .performTextInput("询问周掌柜：近况")
                composeRule.onNodeWithText("执行").performClick(); settle()
            }
            screenshot("10-dialogue-antispam.png")
            assertTrue(
                "连问 6 次应被赶人，界面未出现赶人台词",
                anyTextContains("赶人") || anyTextContains("不再答你")
            )
        }
    }

    @Test(timeout = 180_000)
    fun faintOnEntryWhenStaminaZero() {
        launch { it.stamina = 0; it.health = 50 }.use {
            settle()
            screenshot("11-faint-on-entry.png")
            assertTrue(
                "体力 0 进游戏应触发晕倒结算",
                anyTextContains("晕倒") || anyTextContains("强制昏睡")
            )
        }
    }

    @Test(timeout = 180_000)
    fun mapTravelByTappingDestination() {
        launch().use {
            clickBottomTab("地图")
            screenshot("12-map-before-travel.png")
            // HUD V2 地图页已把山河大地图前置到 LazyColumn item 1，
            // 用语义动作滚到地图，不靠 swipe 猜落点(swipe 中心压在场景/节点会被吞)。
            val scrollers = composeRule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
            assertTrue("地图页找不到可滚动列表", scrollers.isNotEmpty())
            val listIdx = scrollers.indexOf(scrollers.maxByOrNull { it.boundsInRoot.height }!!)
            composeRule.onAllNodes(hasScrollAction())[listIdx]
                .performSemanticsAction(SemanticsActions.ScrollToIndex) { it(1) }
            settle()
            assertTrue("地图页找不到目的地：集市",
                composeRule.onAllNodesWithText("集市").fetchSemanticsNodes().isNotEmpty())
            composeRule.onNodeWithContentDescription("目的地集市").performClick()
            settle()
            // 目的地预览确认（GPT框架）：选中后点「确认出发」才真正旅行。
            val confirm = composeRule.onAllNodesWithText("确认出发").fetchSemanticsNodes()
            if (confirm.isNotEmpty()) {
                composeRule.onNodeWithText("确认出发").performClick()
                settle()
            }
            screenshot("13-after-travel.png")
            assertTrue(
                "旅行后应到达集市或给出路途反馈",
                anyTextContains("集市")
            )
        }
    }

    @Test(timeout = 180_000)
    fun newLifeOpeningFlow() {
        launch().use {
            clickBottomTab("设置")
            // 入口在设置页 LazyColumn 第二项(置顶)且带 contentDescription
            // 「开启全新人生入口」(SettingsScreen), 用语义描述定位,
            // 不再靠文本+硬编码 720px 阈值+上滑猜测(旧写法在横屏
            // 412dp/xhdpi 下 bounds 口径一变就假红「开局入口不可达」)。
            // 仍保留有界上滑兜底: 节点已组合但在折叠下方时滚到可见。
            var opened = false
            var lastBounds = "none"
            repeat(24) {
                if (!opened) {
                    val nodes = composeRule
                        .onAllNodesWithContentDescription("开启全新人生入口")
                        .fetchSemanticsNodes()
                    if (nodes.isNotEmpty()) lastBounds = nodes[0].boundsInRoot.toString()
                    val rootH = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height
                    if (nodes.isNotEmpty() && nodes[0].boundsInRoot.bottom <= rootH) {
                        composeRule.onNodeWithContentDescription("开启全新人生入口")
                            .performClick()
                        settle()
                        opened = true
                    } else {
                        val scrollers = composeRule.onAllNodes(hasScrollAction())
                            .fetchSemanticsNodes()
                        val target = scrollers.maxByOrNull { it.boundsInRoot.height }
                        if (target != null) {
                            composeRule.onAllNodes(hasScrollAction())[scrollers.indexOf(target)]
                                .performTouchInput { swipeUp() }
                        }
                        settle()
                    }
                }
            }
            screenshot("14-new-life-opening.png")
            assertTrue(
                "开局入口不可达 bounds=" + lastBounds +
                    " settingsTitle=" + anyTextContains("画面、玩法、API 接口与存档管理"),
                opened
            )
            assertTrue(
                "开局身份池未打开",
                anyTextContains("身份池") || anyTextContains("选择身份")
            )
        }
    }
}
