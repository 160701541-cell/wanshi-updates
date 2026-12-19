package com.wanshi.game

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 紧急整改C(触摸误触)收口: 自动玩家真点流程(Robolectric 原生图形, 与 APK 同一份
 * MainActivity 代码, 横屏 915x412dp xhdpi)。用真实坐标触摸注入依次验证分区抢占:
 * 点摇杆/顶部栏/右侧小条区、拖动地面、双指、拖摇杆、面板展开时点地面 —— 全部
 * 不得穿透触发点地寻路(浮签出现「沿路前往」); 最后点空地必须正常寻路, 证明
 * 防误触没有把点地通道堵死。判定纯逻辑另见 TouchZonesTest。
 *
 * 运行: ./gradlew :app:testDebugUnitTest --tests "*TouchPartitionQaTest*"
 * 截图证据: build/qa-screenshots-touch/
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w915dp-h412dp-xhdpi")
class TouchPartitionQaTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var scenarioRef: ActivityScenario<MainActivity>? = null
    private val outDir: File =
        File(System.getProperty("wanshi.qa.out") ?: "build/qa-screenshots-touch")
            .apply { mkdirs() }

    private fun launch(): ActivityScenario<MainActivity> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("wanshi-save-backup", 0).edit().clear().commit()
        val editor = context.getSharedPreferences("wanshi-save-v2", 0).edit().clear()
        for ((key, value) in SaveCodec.encode(GameState())) {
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

    private fun settle() {
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.waitForIdle()
    }

    private fun screenshot(name: String) {
        val scenario = scenarioRef ?: error("screenshot before launch")
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(
                decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1),
                android.graphics.Bitmap.Config.ARGB_8888)
            decor.draw(android.graphics.Canvas(bitmap))
            FileOutputStream(File(outDir, name)).use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    /** 点地寻路是否已被触发(结果浮签)。 */
    private fun routeTriggered(): Boolean =
        composeRule.onAllNodesWithText("沿路前往", substring = true)
            .fetchSemanticsNodes().isNotEmpty() ||
            composeRule.onAllNodesWithText("那里走不通", substring = true)
                .fetchSemanticsNodes().isNotEmpty()

    /**
     * 手势注入选主根: 2026-12-18 CI 92c949a 全堆栈确诊——测试中途出现
     * 第二个语义根(698x822px, 疑弹窗/浮层窗口), onRoot() 因 isRoot 命中
     * 2 个节点抛 AssertionError, 重试无用(第二根不消失)。改选最宽的根
     * (主窗口 1830x824px)注入; 后续 assertFalse/assertTrue 判定不变,
     * 不掩盖真穿透。
     */
    private fun gesture(block: TouchInjectionScope.() -> Unit) {
        val roots = composeRule.onAllNodes(isRoot())
        val nodes = roots.fetchSemanticsNodes()
        check(nodes.isNotEmpty()) { "no semantics root" }
        val mainIdx = nodes.indices.maxByOrNull { nodes[it].boundsInRoot.width } ?: 0
        roots[mainIdx].performTouchInput(block)
    }

    /** 真实坐标点按(dp 坐标, xhdpi density=2)。 */
    private fun tapDp(xDp: Float, yDp: Float) {
        // down/up 之间推进事件时间: mainClock 暂停时同帧 down+up 在
        // Robolectric 下偶发 AssertionError (46ce9b5 CI 本行 91 红, flaky)。
        gesture {
            down(Offset(xDp * 2f, yDp * 2f))
            advanceEventTime(60)
            up()
        }
        settle()
    }

    @Test
    fun touchPartitionRealTapFlow() {
        launch().use {
            screenshot("01-home.png")
            assertFalse("开局不应已有寻路", routeTriggered())

            // 1. 纯点摇杆中心(未拖过 slop): 屏障消费, 不穿透成点地
            tapDp(46f, 412f - 50f)
            assertFalse("点摇杆穿透点地", routeTriggered())

            // 2. 点顶部状态栏: 不点地
            tapDp(457f, 20f)
            assertFalse("点顶部栏穿透点地", routeTriggered())

            // 3. 点右侧竖排小条区下方空隙(屏障未必覆盖, 靠排除区兜底): 不点地
            tapDp(915f - 26f, 290f)
            assertFalse("点右侧小条区穿透点地", routeTriggered())

            // 4. 拖动地面平移相机后松手: 不误触发点地
            // 手动 down/move/up 代替 swipe(duration): mainClock 暂停时
            // swipe 的时序注入在 Robolectric 下抛 AssertionError(115行, flaky)。
            gesture {
                down(Offset(0.40f * width, 0.50f * height))
                advanceEventTime(50)
                moveTo(Offset(0.51f * width, 0.50f * height))
                advanceEventTime(50)
                moveTo(Offset(0.62f * width, 0.50f * height))
                advanceEventTime(50)
                up()
            }
            settle()
            assertFalse("拖动松手误触发点地", routeTriggered())

            // 5. 双指先后落下再抬起: 不点地
            gesture {
                down(0, Offset(0.52f * width, 0.50f * height))
                advanceEventTime(50)
                down(1, Offset(0.68f * width, 0.50f * height))
                advanceEventTime(50)
                up(1)
                advanceEventTime(50)
                up(0)
            }
            settle()
            assertFalse("双指松手误触发点地", routeTriggered())

            // 6. 拖摇杆走动: 不点地, 且手势不卡死(后续点地仍可用, 见第 8 步)
            gesture {
                down(Offset(46f * 2f, (412f - 50f) * 2f))
                advanceEventTime(50)
                moveTo(Offset(66f * 2f, (412f - 50f) * 2f))
                advanceEventTime(50)
                moveTo(Offset(86f * 2f, (412f - 50f) * 2f))
                advanceEventTime(50)
                up()
            }
            settle()
            screenshot("02-after-joystick-drag.png")
            assertFalse("拖摇杆穿透点地", routeTriggered())

            // 7. 面板抢占: 打开菜单后点地面 = 点外关闭, 不寻路
            val burger = composeRule.onAllNodesWithText("☰").fetchSemanticsNodes()
            assertTrue("找不到菜单键", burger.isNotEmpty())
            composeRule.onAllNodesWithText("☰")[0].performClick(); settle()
            assertTrue("菜单未展开", composeRule.onAllNodesWithText("行囊")
                .fetchSemanticsNodes().isNotEmpty())
            screenshot("03-menu-open.png")
            tapDp(457f, 227f)
            assertTrue("点地面未关闭菜单", composeRule.onAllNodesWithText("行囊")
                .fetchSemanticsNodes().isEmpty())
            assertFalse("面板展开时点地面触发寻路", routeTriggered())

            // 8. 点空地必须正常点地(防误触不堵通道); 个别点可能点中行人,
            //    换几个空地点直到寻路浮签出现。
            //    camera-fix-1047: 旧点位中595/640两点落在右上展开区(x>485dp,y<340dp,
            //    IsoScene inOpenPanel 无条件不算场景tap)、275,247落在摇杆区
            //    (x<311dp,y>232dp), 三点结构性永不触发点地; camera-third 后NPC热区
            //    涨到约84dp(已封顶50dp)又拦截其余点位, 六点全灭。现点位全部位于
            //    SCENE_TAP/CAMERA 区且避开摇杆/展开/小地图区, 判定不变不放宽。
            val spots = listOf(
                457f to 227f, 320f to 185f, 457f to 145f,
                240f to 200f, 380f to 120f, 200f to 150f)
            var routed = false
            for ((x, y) in spots) {
                tapDp(x, y)
                if (routeTriggered()) { routed = true; break }
            }
            screenshot("04-after-ground-tap.png")
            assertTrue("点空地未触发点地寻路(通道被堵死)", routed)

            // 9. 王者世界式:点任务目标自动寻路
            val obj = composeRule.onAllNodesWithContentDescription("任务目标自动寻路")
            assertTrue("找不到任务目标条", obj.fetchSemanticsNodes().isNotEmpty())
            obj[0].performClick(); settle()
            assertTrue("点目标未自动寻路", routeTriggered())
            screenshot("05-objective-autopath.png")
        }
    }
}
