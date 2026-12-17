package com.wanshi.game.core

/**
 * 事件总线：跨系统通知的唯一通道（架构治理第一批）。
 *
 * 规范：系统间禁止直接互相调用改状态；发生事情发事件，
 * 关心者订阅。状态结算（资产守恒、关系、战斗）仍归引擎
 * 统一入口，事件只做通知与纪事，不携带可变状态引用。
 * 纯 Kotlin、确定性：同序发布同序送达，便于测试与回放。
 */
object GameEventBus {

    data class Event(
        val type: String,
        val sourceSystemId: String,
        val day: Long,
        val detail: String = ""
    )

    fun interface Listener {
        fun onEvent(event: Event)
    }

    private val listeners = mutableMapOf<String, MutableList<Listener>>()
    private val anyListeners = mutableListOf<Listener>()

    /** 可释放订阅句柄：close() 后不再收到事件（音频等生命周期组件用）。 */
    class Subscription internal constructor(private val onClose: () -> Unit) : AutoCloseable {
        private var closed = false
        override fun close() {
            if (closed) return
            closed = true
            onClose()
        }
    }

    fun subscribe(type: String, listener: Listener): Subscription {
        listeners.getOrPut(type) { mutableListOf() } += listener
        return Subscription { listeners[type]?.remove(listener) }
    }

    fun subscribeAll(listener: Listener): Subscription {
        anyListeners += listener
        return Subscription { anyListeners.remove(listener) }
    }

    fun publish(event: Event) {
        listeners[event.type]?.toList()?.forEach { it.onEvent(event) }
        anyListeners.toList().forEach { it.onEvent(event) }
    }

    /** 测试与新存档时清空订阅，避免跨局串扰。 */
    fun clear() {
        listeners.clear()
        anyListeners.clear()
    }

    fun listenerCount(type: String): Int = listeners[type]?.size ?: 0

    fun anyListenerCount(): Int = anyListeners.size
}
