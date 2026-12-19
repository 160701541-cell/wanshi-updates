package com.wanshi.game.audio

/**
 * 配音层（施工线18）：NPC 台词朗读队列 + 环境音 ducking。
 * 现状根因：全仓无 TTS/配音代码，npc_greeting 只是一声合成音，台词无声。
 *
 * 设计：引擎只发 VoiceLine（谁、说什么、声线参数），后端实现朗读；
 * Android 实现用系统 TextToSpeech（免费离线，见 patch.txt 的 AndroidVoiceBackend 骨架），
 * 后续可换 Edge TTS 预生成音频文件走同一接口，引擎侧不改。
 * 朗读期间 duck 环境音/音乐到 35%，读完恢复——靠 AudioDirector.setMix 实现，
 * 本类不直接碰后端，避免双写者。
 */
data class VoiceProfile(
    val pitch: Float = 1.0f,      // 0.5..2.0，老人低、孩童高
    val rate: Float = 1.0f,       // 0.5..2.0
    val genderHint: String = ""   // "female"/"male"/""，后端选声线用
) {
    init {
        require(pitch.isFinite() && pitch in 0.5f..2.0f)
        require(rate.isFinite() && rate in 0.5f..2.0f)
    }

    companion object {
        /** 按年龄/性别粗分声线，NPC 生成时落字段，后续精细化只改这里。 */
        fun of(age: Int, female: Boolean): VoiceProfile = when {
            age < 14 -> VoiceProfile(pitch = 1.5f, rate = 1.05f, genderHint = if (female) "female" else "male")
            age >= 60 -> VoiceProfile(pitch = 0.75f, rate = 0.85f, genderHint = if (female) "female" else "male")
            female -> VoiceProfile(pitch = 1.15f, rate = 1.0f, genderHint = "female")
            else -> VoiceProfile(pitch = 0.9f, rate = 1.0f, genderHint = "male")
        }
    }
}

data class VoiceLine(val speakerId: String, val text: String, val profile: VoiceProfile = VoiceProfile()) {
    init { require(text.isNotBlank()) }
}

interface VoiceBackend {
    /** 朗读一句，读完回调 onDone（失败也必须回调，否则队列卡死）。 */
    fun speak(line: VoiceLine, onDone: () -> Unit)
    fun stop()
    fun release()
}

class VoiceDirector(
    private val backend: VoiceBackend,
    private val onDucking: (ducked: Boolean) -> Unit,
    private val maxQueue: Int = 8
) : AutoCloseable {
    private val queue = ArrayDeque<VoiceLine>()
    private var speaking = false
    private var closed = false

    init { require(maxQueue > 0) }

    /** 新台词入队；队列满丢最旧（玩家连点对话时不积压过期台词）。 */
    @Synchronized
    fun enqueue(line: VoiceLine) {
        if (closed) return
        while (queue.size >= maxQueue) queue.removeFirst()
        queue.addLast(line)
        pumpLocked()
    }

    /** 跳过当前句（玩家点下一句）。 */
    @Synchronized
    fun skip() {
        if (closed) return
        backend.stop()
        speaking = false
        pumpLocked()
    }

    @Synchronized
    fun clear() {
        queue.clear()
        if (speaking) { backend.stop(); speaking = false; onDucking(false) }
    }

    private fun pumpLocked() {
        if (speaking || closed) return
        val next = queue.removeFirstOrNull()
        if (next == null) { onDucking(false); return }
        speaking = true
        onDucking(true)
        backend.speak(next) {
            synchronized(this) {
                speaking = false
                pumpLocked()
            }
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        queue.clear()
        backend.stop()
        backend.release()
        onDucking(false)
    }

    @Synchronized
    fun pendingCount(): Int = queue.size + if (speaking) 1 else 0
}
