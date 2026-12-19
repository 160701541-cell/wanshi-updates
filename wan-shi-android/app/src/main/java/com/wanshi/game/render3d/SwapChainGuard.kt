package com.wanshi.game.render3d

/**
 * WS-CRASH-61040E66 守卫（纯逻辑，可单测）：
 * v0.4.31/code53 OnePlus(PKR110) Android16 Vulkan native SIGABRT，
 * 面包屑 8 分钟内 scene-vanish/recovered 6 次（batches=86..151 非 0、
 * villageLoaded=true，即 swapChain=false 的 Surface detach），
 * 最后一次 detach 同秒崩在 oplus.view.bg 线程。
 *
 * 根因链：Filament 1.65 的 Engine.destroySwapChain() 不等驱动线程
 * （上游 v1.81 才改成等待 pending commands），旧代码在
 * onNativeWindowChanged/onDetachedFromSurface/stop 里裸销毁交换链，
 * 上一帧 Vulkan 提交还在驱动线程排队时销毁 ANativeWindow 绑定的
 * swapchain，ColorOS 后台回收 Surface 时 native abort。
 *
 * 本守卫只做两件事：
 * 1) detach 滚动计数进诊断（下次崩溃能数清 churn，不靠猜）；
 * 2) churn 熔断判定：窗口内 detach 过频时，下一次控制器启动
 *    强制 OpenGL 后端（Vulkan swapchain churn 是本次崩溃面，
 *    OpenGL 回退已有现成路径，绝不因熔断黑屏）。
 * 真正的同步修复在控制器：销毁交换链/资产/engine 前先
 * engine.flushAndWait()（1.65 API 已实查存在）。
 */
class SwapChainGuard(
    private val windowMs: Long = WINDOW_MS,
    private val churnLimit: Int = CHURN_LIMIT
) {
    private val detachTimesMs = ArrayDeque<Long>()

    var totalDetaches: Int = 0
        private set

    /** 记录一次 Surface detach，返回窗口内次数（含本次）。 */
    fun onDetach(nowMs: Long): Int {
        totalDetaches++
        detachTimesMs.addLast(nowMs)
        prune(nowMs)
        return detachTimesMs.size
    }

    /** 窗口内 detach 次数（不记录新事件）。 */
    fun detachesInWindow(nowMs: Long): Int {
        prune(nowMs)
        return detachTimesMs.size
    }

    /** churn 是否已达熔断线：下次启动应避开 Vulkan。 */
    fun shouldForceOpenGl(nowMs: Long): Boolean =
        detachesInWindow(nowMs) >= churnLimit

    private fun prune(nowMs: Long) {
        // 时钟回拨/极值不崩：只清严格早于窗口下界的记录
        val floor = nowMs - windowMs
        while (detachTimesMs.isNotEmpty() && detachTimesMs.first() < floor) {
            detachTimesMs.removeFirst()
        }
    }

    companion object {
        /** 本次崩溃 6 次 detach 约 8 分钟，窗口取 10 分钟覆盖同形态。 */
        const val WINDOW_MS: Long = 10L * 60L * 1000L

        /** 窗口内 ≥4 次 detach 即熔断 Vulkan（正常切页/切后台远低于此）。 */
        const val CHURN_LIMIT: Int = 4

        /**
         * 进程级单例：控制器随切页销毁重建，churn 计数必须跨控制器
         * 存活，熔断判定才对下一次 start() 生效。只在主线程访问
         * （UiHelper/Choreographer 回调同主线程），不加锁。
         */
        val processWide = SwapChainGuard()
    }
}
