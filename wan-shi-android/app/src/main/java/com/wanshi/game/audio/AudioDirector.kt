package com.wanshi.game.audio

import com.wanshi.game.core.GameEventBus
import java.util.concurrent.Executor

enum class AudioCategory { MUSIC, AMBIENCE, SFX }

data class AudioCue(
    val id: String,
    val resourceName: String,
    val category: AudioCategory,
    val priority: Int = 0,
    val loop: Boolean = false,
    val maxConcurrent: Int = 4
) {
    init {
        require(id.isNotBlank() && resourceName.isNotBlank())
        require(priority >= 0)
        require(maxConcurrent > 0)
    }
}

data class AudioMix(
    val master: Float = 1f,
    val music: Float = 0.75f,
    val ambience: Float = 0.8f,
    val sfx: Float = 1f
) {
    init {
        listOf(master, music, ambience, sfx).forEach {
            require(it.isFinite() && it in 0f..1f)
        }
    }

    fun gain(category: AudioCategory): Float = master * when (category) {
        AudioCategory.MUSIC -> music
        AudioCategory.AMBIENCE -> ambience
        AudioCategory.SFX -> sfx
    }
}

/**
 * Platform boundary. Implementations must decode/load/play on their own
 * worker thread and treat missing resource names as a non-fatal false result.
 */
interface AudioBackend {
    fun play(cue: AudioCue, gain: Float): Boolean
    fun stopCategory(category: AudioCategory)
    fun setCategoryGain(category: AudioCategory, gain: Float)
    fun pause()
    fun resume()
    fun release()
}

data class AudioScene(
    val id: String,
    val ambienceCueIds: List<String>,
    val musicCueId: String? = null
) {
    init {
        require(id.isNotBlank())
        require(ambienceCueIds.distinct().size == ambienceCueIds.size)
    }
}

data class AudioEventResult(
    val accepted: Boolean,
    val playedCueIds: List<String>,
    val ignoredReason: String? = null
)

/**
 * Lifecycle-aware audio orchestration. All backend calls are dispatched to
 * the supplied executor, so synchronous GameEventBus listeners never decode
 * or play audio on the publishing thread.
 *
 * The owner must call close() when the game session/service is destroyed.
 */
private class SerialExecutor(private val delegate: Executor) : Executor {
    private val tasks = java.util.ArrayDeque<Runnable>()
    private var active: Runnable? = null

    override fun execute(command: Runnable) {
        synchronized(this) {
            tasks.addLast(Runnable {
                try {
                    command.run()
                } finally {
                    scheduleNext()
                }
            })
            if (active == null) scheduleNext()
        }
    }

    private fun scheduleNext() {
        synchronized(this) {
            active = tasks.pollFirst()
            active?.let(delegate::execute)
        }
    }
}

class AudioDirector(
    cues: Collection<AudioCue>,
    scenes: Collection<AudioScene>,
    private val backend: AudioBackend,
    audioExecutor: Executor,
    private val maxRememberedEvents: Int = 512
) : AutoCloseable {
    private val audioQueue = SerialExecutor(audioExecutor)
    private val cueById = cues.associateBy { it.id }
    // 闪退修复 code56: 场景引用缺失/错类 cue 时降级丢弃该引用, 不再 init 抛
    // IllegalArgumentException 带崩 MainActivity.onCreate (village_night 引
    // night_ambience 而调用方传未合并 cues 实证)。音频缺一层环境音可接受,
    // 启动即闪退不可接受; 目录完整性由单测守卫 (AudioCrashGuardTest)。
    private val sceneById = scenes.associate { scene ->
        scene.id to scene.copy(
            ambienceCueIds = scene.ambienceCueIds.filter {
                cueById[it]?.category == AudioCategory.AMBIENCE
            },
            musicCueId = scene.musicCueId?.takeIf {
                cueById[it]?.category == AudioCategory.MUSIC
            }
        )
    }
    private val seenEvents = LinkedHashMap<String, Unit>()
    @Volatile private var mix = AudioMix()
    @Volatile private var currentSceneId: String? = null
    @Volatile private var paused = false
    @Volatile private var closed = false
    private var eventSubscription: AutoCloseable? = null

    init {
        require(cueById.size == cues.size) { "Duplicate audio cue id" }
        require(sceneById.size == scenes.size) { "Duplicate audio scene id" }
        require(maxRememberedEvents > 0)
        // 场景 cue 引用已在 sceneById 构造时降级过滤, 此处不再 require 崩启动。
    }

    @Synchronized
    fun setMix(next: AudioMix) {
        checkOpen()
        mix = next
        AudioCategory.values().forEach { category ->
            val gain = mix.gain(category)
            audioQueue.execute { if (!closed) backend.setCategoryGain(category, gain) }
        }
    }

    @Synchronized
    fun setScene(sceneId: String): Boolean {
        checkOpen()
        val scene = sceneById[sceneId] ?: return false
        if (currentSceneId == sceneId) return true
        currentSceneId = sceneId
        audioQueue.execute {
            if (closed || paused) return@execute
            backend.stopCategory(AudioCategory.AMBIENCE)
            backend.stopCategory(AudioCategory.MUSIC)
            scene.ambienceCueIds.forEach { id ->
                cueById[id]?.let { backend.play(it, mix.gain(it.category)) }
            }
            scene.musicCueId?.let { id ->
                cueById[id]?.let { backend.play(it, mix.gain(it.category)) }
            }
        }
        return true
    }

    /** Attach one disposable subscription to the shared world event bus. */
    @Synchronized
    fun attachToEvents() {
        checkOpen()
        if (eventSubscription != null) return
        val listener = GameEventBus.Listener { event ->
            synchronized(this) {
                if (!closed) accept(event)
            }
        }
        eventSubscription = GameEventBus.subscribeAll(listener)
    }

    /** Map a deterministic game event into zero or one authored sound cue. */
    @Synchronized
    fun accept(event: GameEventBus.Event): AudioEventResult {
        checkOpen()
        // GameEventBus has no event UUID. Only dedupe events with a caller-supplied
        // detail token; blank-detail repetitive cues (e.g. footsteps) must not
        // collapse into one sound for the entire in-game day.
        val dedupeKey = event.detail.takeIf { it.isNotBlank() }?.let {
            listOf(event.type, event.sourceSystemId, event.day, it).joinToString("|")
        }
        if (dedupeKey != null && dedupeKey in seenEvents) {
            return AudioEventResult(false, emptyList(), "duplicate_event")
        }
        val cueId = EVENT_CUE_MAP[event.type]
            ?: return AudioEventResult(false, emptyList(), "unmapped_event")
        val cue = cueById[cueId]
            ?: return AudioEventResult(false, emptyList(), "missing_cue")
        if (dedupeKey != null) {
            seenEvents[dedupeKey] = Unit
            while (seenEvents.size > maxRememberedEvents) {
                seenEvents.remove(seenEvents.keys.first())
            }
        }
        if (paused) return AudioEventResult(true, emptyList(), "paused")
        audioQueue.execute {
            if (!closed && !paused) backend.play(cue, mix.gain(cue.category))
        }
        return AudioEventResult(true, listOf(cueId))
    }

    @Synchronized
    fun onPause() {
        if (closed || paused) return
        paused = true
        audioQueue.execute { if (!closed) backend.pause() }
    }

    @Synchronized
    fun onResume() {
        if (closed || !paused) return
        paused = false
        val scene = currentSceneId?.let(sceneById::get)
        audioQueue.execute {
            if (closed) return@execute
            backend.resume()
            if (scene != null) {
                backend.stopCategory(AudioCategory.AMBIENCE)
                backend.stopCategory(AudioCategory.MUSIC)
                scene.ambienceCueIds.forEach { id ->
                    cueById[id]?.let { backend.play(it, mix.gain(it.category)) }
                }
                scene.musicCueId?.let { id ->
                    cueById[id]?.let { backend.play(it, mix.gain(it.category)) }
                }
            }
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        eventSubscription?.close()
        eventSubscription = null
        audioQueue.execute { backend.release() }
        seenEvents.clear()
        currentSceneId = null
    }

    @Synchronized
    fun isPaused(): Boolean = paused

    @Synchronized
    fun isClosed(): Boolean = closed

    private fun checkOpen() {
        check(!closed) { "AudioDirector is closed" }
    }

    companion object {
        private val EVENT_CUE_MAP = mapOf(
            "player_footstep" to "footstep",
            "item_interact" to "interaction",
            "tool_use" to "tool",
            "combat_hit" to "combat_hit",
            "animal_call" to "animal_call",
            "npc_greeting" to "npc_greeting",
            "level_up" to "level_up",
            "quest_done" to "quest_done",
            "ui_click" to "ui_click",
            "thunder" to "thunder"
        )

        fun villageScenes(): List<AudioScene> = listOf(
            AudioScene("village_day", listOf("village_ambience", "wind_soft"), "village_theme"),
            AudioScene("woodland", listOf("forest_ambience", "wind_soft"), "woodland_theme"),
            AudioScene("interior", listOf("interior_ambience"), "interior_theme"),
            AudioScene("rain", listOf("rain_ambience", "wind_soft"), "rain_theme")
        )
    }
}
