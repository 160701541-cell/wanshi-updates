package com.wanshi.game.gate

// 技能反馈门 stage（纯函数/状态机，未合入主源）
// 策划参数：体力上限100；站立恢复8/s、移动3/s、施放前摇0；输入缓冲窗150ms过期作废；
// 缓冲队列上限2（同技能只留最新）；前摇移动取消退50%体力、冷却减半；
// dt 钳 0..5000ms，NaN/Inf 按 0 处理（切后台/时钟异常不回满、不负冷却）。
enum class SkillEvent { CAST_START, HIT, COOLDOWN_READY, STAMINA_LOW, REJECTED_STAMINA, REJECTED_COOLDOWN, CANCELLED }

data class SkillDef(val id: String, val cooldownMs: Long, val staminaCost: Double, val castMs: Long)

class SkillGate(val maxStamina: Double = 100.0) {
    var stamina: Double = maxStamina; private set
    private val cooldownLeft = mutableMapOf<String, Long>()
    private var casting: SkillDef? = null
    private var castLeftMs: Long = 0
    private data class Buffered(val def: SkillDef, var ageMs: Long)
    private val buffer = mutableListOf<Buffered>()
    val events = mutableListOf<SkillEvent>()

    private fun saneDt(dtMs: Long): Long = when {
        dtMs < 0 -> 0
        dtMs > 5000 -> 5000
        else -> dtMs
    }
    fun saneStamina(v: Double): Double =
        if (v.isNaN() || v.isInfinite()) stamina else v.coerceIn(0.0, maxStamina)

    fun press(def: SkillDef): Boolean {
        if (casting != null || (cooldownLeft[def.id] ?: 0) > 0) {
            buffer.removeAll { it.def.id == def.id }
            if (buffer.size >= 2) buffer.removeAt(0)
            buffer.add(Buffered(def, 0))
            events += SkillEvent.REJECTED_COOLDOWN
            return false
        }
        return tryCast(def)
    }

    private fun tryCast(def: SkillDef): Boolean {
        if (stamina < def.staminaCost) { events += SkillEvent.REJECTED_STAMINA; return false }
        stamina = saneStamina(stamina - def.staminaCost)
        casting = def; castLeftMs = def.castMs
        cooldownLeft[def.id] = def.cooldownMs
        events += SkillEvent.CAST_START
        if (stamina < 20.0) events += SkillEvent.STAMINA_LOW
        if (def.castMs == 0L) finishCast()
        return true
    }

    private fun finishCast() { casting = null; castLeftMs = 0; events += SkillEvent.HIT }

    /** 前摇中移动取消：退 50% 体力、该技能冷却减半。非前摇返回 false。 */
    fun cancelByMove(): Boolean {
        val c = casting ?: return false
        stamina = saneStamina(stamina + c.staminaCost * 0.5)
        cooldownLeft[c.id] = (cooldownLeft[c.id] ?: 0) / 2
        casting = null; castLeftMs = 0
        events += SkillEvent.CANCELLED
        return true
    }

    fun tick(rawDtMs: Long, moving: Boolean) {
        val dt = saneDt(rawDtMs)
        // 冷却推进 + 就绪事件（只发一次）
        for ((id, left) in cooldownLeft.toMap()) {
            if (left <= 0) continue
            val nl = left - dt
            cooldownLeft[id] = if (nl < 0) 0 else nl
            if (nl <= 0) events += SkillEvent.COOLDOWN_READY
        }
        // 前摇推进
        if (casting != null) {
            castLeftMs -= dt
            if (castLeftMs <= 0) finishCast()
        }
        // 缓冲老化：150ms 过期作废（防动作缓冲永不过期）；未过期且可放则自动释放
        val it = buffer.iterator()
        while (it.hasNext()) {
            val b = it.next(); b.ageMs += dt
            if (b.ageMs > 150) { it.remove(); continue }
            if (casting == null && (cooldownLeft[b.def.id] ?: 0) <= 0) {
                it.remove(); tryCast(b.def); break
            }
        }
        // 体力恢复
        val rate = when { casting != null -> 0.0; moving -> 3.0; else -> 8.0 }
        stamina = saneStamina(stamina + rate * dt / 1000.0)
    }

    fun cooldownLeftMs(id: String): Long = cooldownLeft[id] ?: 0
    fun bufferedCount(): Int = buffer.size
    fun isCasting(): Boolean = casting != null
}
