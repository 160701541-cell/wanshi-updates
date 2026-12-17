package com.wanshi.game.render3d

import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import kotlin.math.abs

/**
 * T11 真3D垂直切片页: 全屏 Filament 民居, 单指拖动旋转, 双指缩放。
 * 触摸分区防误触: 顶部返回按钮区独立消费, 不与场景手势抢夺;
 * 场景区只处理拖动/缩放, 无点击触发动作, 误触不产生游戏后果。
 *
 * 加载失败不自动 finish：原因和渲染后端都写在底部状态条上，
 * 这样模拟器/真机截一张图就能判读到底是不是真 3D，不用翻日志。
 */
class FilamentSliceActivity : ComponentActivity() {
    private var controller: FilamentSceneController? = null
    private var lastX = 0f
    private var lastY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val surface = SurfaceView(this)
        val root = FrameLayout(this)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))

        val title = TextView(this).apply {
            text = "传统民居 · 近观（单指拖动旋转 · 双指缩放）"
            setTextColor(0xFFF0E6D2.toInt())
            setBackgroundColor(0xB30D1210.toInt())
            setPadding(28, 14, 28, 14)
            textSize = 15f
        }
        root.addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        val back = Button(this).apply {
            text = "返回"
            setOnClickListener { finish() }
        }
        root.addView(back, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

        val statusBar = TextView(this).apply {
            text = "渲染中…"
            setTextColor(0xFFF0E6D2.toInt())
            setBackgroundColor(0xCC0D1210.toInt())
            setPadding(28, 16, 28, 16)
            textSize = 13f
        }
        root.addView(statusBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)

        val c = FilamentSceneController(this, surface).also { controller = it }
        val scaler = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                c.zoom(d.scaleFactor)
                return true
            }
        })
        surface.setOnTouchListener { _, ev ->
            scaler.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = ev.x; lastY = ev.y }
                MotionEvent.ACTION_MOVE -> {
                    if (ev.pointerCount == 1 && !scaler.isInProgress) {
                        val dx = ev.x - lastX
                        val dy = ev.y - lastY
                        if (abs(dx) + abs(dy) > 2f) c.orbit(dx * 0.25f, dy * 0.18f)
                        lastX = ev.x; lastY = ev.y
                    }
                }
            }
            true
        }

        try {
            c.start()
            statusBar.text = "渲染中：${c.statusText}"
            Log.i(TAG, statusBar.text.toString())
        } catch (e: ModelMissingException) {
            fail(statusBar, "模型文件缺失，无法渲染民居\nassets/${e.assetPath}", e)
        } catch (e: ModelInvalidException) {
            fail(statusBar, "模型无法读取：${e.detail}", e)
        } catch (e: Throwable) {
            fail(statusBar, "渲染器初始化失败：${e.javaClass.simpleName} ${e.message ?: ""}", e)
        }
    }

    private fun fail(statusBar: TextView, message: String, e: Throwable) {
        Log.e(TAG, message.replace('\n', ' '), e)
        statusBar.text = message
        statusBar.setTextColor(0xFFFF6B5E.toInt())
    }

    override fun onDestroy() {
        controller?.stop()
        controller = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "Wanshi3D"
    }
}
