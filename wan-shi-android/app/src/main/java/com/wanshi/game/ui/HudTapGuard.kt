package com.wanshi.game.ui

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier

/**
 * HUD 点按交接点守卫（2026-12-18 点按闪退专线）。
 *
 * 大白话原理：按钮本身不会闪退，闪退发生在按钮把点击交给下一层时——
 * 引擎结算抛异常、存档编码抛异常、状态改完重组时算出 NaN/负尺寸，
 * 任何一处没人接，异常一路冒到系统，进程被杀，看起来就是"按一下就闪退"。
 * 交接点必须有隔离：单次点击的异常只废掉这一次点击，记录下来，
 * 不许带走整个游戏。根因仍靠记录的异常类型+标签定位，不靠吞掉装没事。
 */
object HudTapGuard {
    /** 最近一次被隔离的点击异常（标签+类型+消息），供反馈/bug码读取。 */
    @Volatile var lastError: String? = null
        private set

    /** 被隔离的点击异常累计次数。 */
    @Volatile var errorCount: Int = 0
        private set

    /** 隔离回显 sink：MainActivity 注册，捕获即中文回显+落面包屑；未注册时仅记 lastError。 */
    @Volatile private var errorSink: ((label: String, error: String) -> Unit)? = null

    fun registerErrorSink(sink: ((label: String, error: String) -> Unit)?) { errorSink = sink }

    /** 按窗口缓存 Debouncer（现用 300ms 一档），把已有 Debouncer 接通到真实点击。 */
    private val debouncers = HashMap<Long, Debouncer>()

    /**
     * 安全执行一次 HUD 点击。成功返回 true；抛异常返回 false 并记录，
     * 不向外抛。Error（如 OOM）不吞——那是系统级问题，吞了更危险。
     */
    fun safeTap(label: String, block: () -> Unit): Boolean {
        return try {
            block()
            true
        } catch (e: Exception) {
            errorCount++
            val err = e.javaClass.simpleName + ":" + (e.message ?: "")
            lastError = label + ":" + err
            // 隔离必须回显+面包屑（内存 lastError 进程死即丢）；sink 自己抛错不许二次带崩
            runCatching { errorSink?.invoke(label, err) }
            false
        }
    }

    /**
     * 带防抖的安全点击：debounceMs>0 时同 label 窗口内只放行第一次（狂点页签/菜单），
     * 开关类传 0 不防抖。被防抖忽略返回 false 且不回显（不是失败，是重复点击）。
     */
    fun safeOnClick(label: String, debounceMs: Long = 0L, block: () -> Unit): Boolean {
        if (debounceMs > 0L) {
            val d = synchronized(debouncers) { debouncers.getOrPut(debounceMs) { Debouncer(debounceMs) } }
            if (!synchronized(d) { d.tryAcquire(label, System.currentTimeMillis()) }) return false
        }
        return safeTap(label, block)
    }

    /**
     * 分数/比例净化：NaN、±Inf、负数、超1 全部钳到 [0,1]。
     * NaN 进 Compose fillMaxWidth/offset 会在布局期抛异常，
     * 且 coerceIn 对 NaN 无效（比较全为 false，原样放行），必须先判有限性。
     */
    fun sanitizeFraction(v: Float): Float =
        if (v.isNaN() || v.isInfinite()) 0f else v.coerceIn(0f, 1f)

    /** 尺寸净化：NaN/Inf/负数 -> 0，避免 Modifier.size 负值布局崩溃。 */
    fun sanitizeDp(v: Float): Float =
        if (v.isNaN() || v.isInfinite() || v < 0f) 0f else v

    /**
     * 狂点防抖：同一标签在窗口内只放行第一次。
     * 返回 true=放行，false=窗口内重复点击忽略。
     */
    class Debouncer(private val windowMs: Long = 300L) {
        private val lastMs = HashMap<String, Long>()
        fun tryAcquire(label: String, nowMs: Long): Boolean {
            val prev = lastMs[label]
            if (prev != null && nowMs - prev < windowMs) return false
            lastMs[label] = nowMs
            return true
        }
        fun reset() = lastMs.clear()
    }
}

/** 裸 clickable 的统一替代：隔离+防抖+回显全走 HudTapGuard，禁止再散写 .clickable {}。 */
fun Modifier.safeClickable(label: String, debounceMs: Long = 0L, onClick: () -> Unit): Modifier =
    clickable { HudTapGuard.safeOnClick(label, debounceMs, onClick) }
