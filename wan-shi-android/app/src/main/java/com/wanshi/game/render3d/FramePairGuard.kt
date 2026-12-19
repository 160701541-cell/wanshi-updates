package com.wanshi.game.render3d

/**
 * 闪退边界线8: Filament beginFrame/endFrame 配对守卫 (纯逻辑, 可单测)。
 *
 * 根因链 (dsh 真机报告 FEngine::loop PostconditionPanic 累计24次, 狂点后必崩):
 * Filament Renderer.beginFrame 返回 true 后必须 endFrame 配对, 否则下一帧
 * beginFrame 在 native FEngine::loop 触发 PostconditionPanic -> SIGABRT。
 * 旧代码 Village 帧体 catch(Throwable) 包住 begin/render/end: render 或
 * sync 阶段抛异常时 endFrame 被跳过, 异常被吞看似没事, 下一帧 native 崩,
 * Java 层 catch 不到, bug 码只剩 native 栈。FilamentScene 帧体连 catch 都没有。
 *
 * 本守卫三件事, 两控制器共用 (同类整类清):
 * 1. 配对: begin 成功后无论 render 抛什么, finally 必 endFrame; endFrame
 *    自身抛异常只记录不外抛 (外抛会打断 Choreographer 回调链)。
 * 2. 重入: 帧进行中嵌套 doFrame (狂点切页 start/stop 交错、双 postFrameCallback)
 *    直接跳过, 禁止同一 Renderer 双 beginFrame。
 * 3. 连败熔断: 连续帧异常达阈值停渲染 (返回 false 给调用方落 failed 走
 *    Canvas 回退), 防每帧抛异常刷日志+持续 native 压力; 成功一帧清零。
 */
class FramePairGuard(private val maxConsecutiveFailures: Int = 30) {

    var inFrame: Boolean = false
        private set
    var consecutiveFailures: Int = 0
        private set
    var totalSkippedReentrant: Long = 0L
        private set
    var lastError: String? = null
        private set

    val tripped: Boolean get() = consecutiveFailures >= maxConsecutiveFailures

    /**
     * 执行一帧。begin 返回 false (swapchain 未就绪) 时不调 render/end, 不算失败。
     * @return true=已呈现; false=未呈现 (未就绪/重入跳过/异常/熔断)
     */
    fun runFrame(
        begin: () -> Boolean,
        render: () -> Unit,
        end: () -> Unit,
    ): Boolean {
        if (tripped) return false
        if (inFrame) {
            totalSkippedReentrant++
            return false
        }
        inFrame = true
        try {
            val began = try {
                begin()
            } catch (t: Throwable) {
                recordFailure(t)
                return false
            }
            if (!began) return false
            try {
                render()
                consecutiveFailures = 0
                return true
            } catch (t: Throwable) {
                recordFailure(t)
                return false
            } finally {
                // 配对铁律: begin 成功后 end 必达, 异常路径也不例外。
                try {
                    end()
                } catch (t: Throwable) {
                    recordFailure(t)
                }
            }
        } finally {
            inFrame = false
        }
    }

    private fun recordFailure(t: Throwable) {
        consecutiveFailures++
        lastError = "${t.javaClass.simpleName}: ${t.message ?: ""}"
    }

    /** start() 重入/恢复时复位熔断, 不清重入计数 (诊断留痕)。 */
    fun reset() {
        consecutiveFailures = 0
        lastError = null
        inFrame = false
    }
}
