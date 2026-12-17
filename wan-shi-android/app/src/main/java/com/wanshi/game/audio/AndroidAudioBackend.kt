package com.wanshi.game.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool

/**
 * Android platform backend. SoundPool handles short SFX/ambience; MediaPlayer
 * handles looping music. Missing raw resources are a safe no-op so the game
 * can ship before the licensed/original audio pack is populated.
 *
 * All public calls are expected to arrive through AudioDirector's serial
 * executor. The SoundPool load callback is synchronized independently.
 */
class AndroidAudioBackend(context: Context) : AudioBackend {
    private data class PendingPlay(val cue: AudioCue, val gain: Float, val sampleId: Int)
    private data class ActiveStream(
        val cueId: String,
        val category: AudioCategory,
        val gain: Float
    )

    private val appContext = context.applicationContext
    private val lock = Any()
    private val soundPool = SoundPool.Builder()
        .setMaxStreams(24)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val sampleIds = mutableMapOf<String, Int>()
    private val loadedSamples = mutableSetOf<Int>()
    private val pending = mutableMapOf<Int, MutableList<PendingPlay>>()
    private val activeStreams = linkedMapOf<Int, ActiveStream>()
    private val streamsByCue = mutableMapOf<String, MutableList<Int>>()
    private val musicPlayers = linkedMapOf<String, MediaPlayer>()
    private var released = false

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            synchronized(lock) {
                val waiting = pending.remove(sampleId).orEmpty()
                if (released) return@setOnLoadCompleteListener
                if (status != 0) {
                    sampleIds.entries.removeAll { it.value == sampleId }
                    return@setOnLoadCompleteListener
                }
                loadedSamples += sampleId
                waiting.forEach(::startSoundLocked)
            }
        }
    }

    override fun play(cue: AudioCue, gain: Float): Boolean = synchronized(lock) {
        if (released || !gain.isFinite()) return@synchronized false
        val resourceId = appContext.resources.getIdentifier(
            cue.resourceName, "raw", appContext.packageName
        )
        if (resourceId == 0) return@synchronized false

        if (cue.category == AudioCategory.MUSIC) {
            return@synchronized playMusicLocked(cue, resourceId, gain.coerceIn(0f, 1f))
        }

        val sampleId = sampleIds.getOrPut(cue.id) {
            soundPool.load(appContext, resourceId, cue.priority.coerceIn(0, 10))
        }
        if (sampleId == 0) {
            sampleIds.remove(cue.id)
            return@synchronized false
        }
        val request = PendingPlay(cue, gain.coerceIn(0f, 1f), sampleId)
        if (sampleId in loadedSamples) startSoundLocked(request)
        else pending.getOrPut(sampleId) { mutableListOf() }.add(request)
        true
    }

    private fun startSoundLocked(request: PendingPlay) {
        if (released) return
        val activeForCue = streamsByCue.getOrPut(request.cue.id) { mutableListOf() }
        while (activeForCue.size >= request.cue.maxConcurrent) {
            val oldest = activeForCue.firstOrNull() ?: break
            stopStreamLocked(oldest)
        }
        val streamId = soundPool.play(
            request.sampleId,
            request.gain,
            request.gain,
            request.cue.priority.coerceIn(0, 10),
            if (request.cue.loop) -1 else 0,
            1f
        )
        if (streamId != 0) {
            activeStreams[streamId] = ActiveStream(
                request.cue.id, request.cue.category, request.gain
            )
            streamsByCue.getOrPut(request.cue.id) { mutableListOf() }.add(streamId)
        }
    }

    private fun playMusicLocked(cue: AudioCue, resourceId: Int, gain: Float): Boolean {
        musicPlayers.remove(cue.id)?.let(::releasePlayer)
        val player = MediaPlayer.create(appContext, resourceId) ?: return false
        player.isLooping = cue.loop
        player.setVolume(gain, gain)
        player.setOnCompletionListener { completed ->
            synchronized(lock) {
                if (musicPlayers[cue.id] === completed) musicPlayers.remove(cue.id)
                releasePlayer(completed)
            }
        }
        try {
            player.start()
            musicPlayers[cue.id] = player
            return true
        } catch (_: IllegalStateException) {
            releasePlayer(player)
            return false
        }
    }

    override fun stopCategory(category: AudioCategory) {
        synchronized(lock) {
            if (released) return
            val streamIds = activeStreams.filterValues { it.category == category }.keys.toList()
            streamIds.forEach(::stopStreamLocked)
            pending.values.forEach { list -> list.removeAll { it.cue.category == category } }
            pending.entries.removeAll { it.value.isEmpty() }
            if (category == AudioCategory.MUSIC) {
                musicPlayers.values.toList().forEach(::releasePlayer)
                musicPlayers.clear()
            }
        }
    }

    override fun setCategoryGain(category: AudioCategory, gain: Float) {
        synchronized(lock) {
            if (released) return
            val safeGain = gain.coerceIn(0f, 1f)
            activeStreams.forEach { (streamId, info) ->
                if (info.category == category) {
                    soundPool.setVolume(streamId, safeGain, safeGain)
                    activeStreams[streamId] = info.copy(gain = safeGain)
                }
            }
            if (category == AudioCategory.MUSIC) {
                musicPlayers.values.forEach { it.setVolume(safeGain, safeGain) }
            }
        }
    }

    override fun pause() {
        synchronized(lock) {
            if (released) return
            soundPool.autoPause()
            musicPlayers.values.forEach { if (it.isPlaying) it.pause() }
        }
    }

    override fun resume() {
        synchronized(lock) {
            if (released) return
            soundPool.autoResume()
            musicPlayers.values.forEach {
                if (!it.isPlaying) {
                    try { it.start() } catch (_: IllegalStateException) { }
                }
            }
        }
    }

    override fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            activeStreams.keys.toList().forEach { soundPool.stop(it) }
            activeStreams.clear()
            streamsByCue.clear()
            pending.clear()
            musicPlayers.values.toList().forEach(::releasePlayer)
            musicPlayers.clear()
            sampleIds.clear()
            loadedSamples.clear()
            soundPool.release()
        }
    }

    private fun stopStreamLocked(streamId: Int) {
        soundPool.stop(streamId)
        val info = activeStreams.remove(streamId) ?: return
        streamsByCue[info.cueId]?.let { streams ->
            streams.remove(streamId)
            if (streams.isEmpty()) streamsByCue.remove(info.cueId)
        }
    }

    private fun releasePlayer(player: MediaPlayer) {
        try {
            if (player.isPlaying) player.stop()
        } catch (_: IllegalStateException) { }
        try { player.release() } catch (_: IllegalStateException) { }
    }
}
