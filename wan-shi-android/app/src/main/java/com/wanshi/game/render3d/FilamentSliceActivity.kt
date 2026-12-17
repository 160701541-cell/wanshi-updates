package com.wanshi.game.render3d

import android.os.Bundle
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
            text = "真3D样板 · 传统民居（拖动旋转 · 双指缩放）"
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
        try { c.start() } catch (e: Throwable) { android.util.Log.e("Wanshi3D","Filament start failed",e); android.widget.Toast.makeText(this,"真3D加载失败: "+e.message,android.widget.Toast.LENGTH_LONG).show(); finish() }
    }

    override fun onDestroy() {
        controller?.stop()
        controller = null
        super.onDestroy()
    }
}
