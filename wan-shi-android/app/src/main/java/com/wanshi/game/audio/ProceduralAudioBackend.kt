package com.wanshi.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * 基于程序化 PCM 的 Android 播放后端：直接使用 ProceduralAudio 生成的采样，
 * 不依赖 res/raw 音频文件。短音效/环境声/音乐统一用 MODE_STATIC 的 AudioTrack，
 * 循环 cue 用 setLoopPoints 原地循环，避免额外解码线程。
 *
 * 所有公开调用仍应由 AudioDirector 的串行 Executor 派发。
 */
class ProceduralAudioBackend : AudioBackend {
    private class Active(
        val cueId: String,
        val category: AudioCategory,
        val track: AudioTrack,
        var gain: Float,
        val frameCount: Int,
        val looping: Boolean
    )

    private val lock = Any()
    private val active = LinkedHashMap<Long, Active>()
    private var nextHandle = 1L
    private var paused = false
    private var released = false

    override fun play(cue: AudioCue, gain: Float): Boolean = synchronized(lock) {
        if (released || !gain.isFinite()) return false
        pruneCompletedOneShotsLocked()
        // v0.4.4 资产管线：优先播放 assets/audio/<cue>.wav 真文件，缺失回退程序合成
        val pcm = com.wanshi.game.AssetPack.audioPcm(cue.id)
            ?: ProceduralAudio.render(cue.id) ?: return false
        val safeGain = gain.coerceIn(0f, 1f)
        stopExcessLocked(cue)
        val track = createTrack(pcm, cue.loop) ?: return false
        try {
            track.setVolume(safeGain)
            if (!paused) track.play()
        } catch (_: IllegalStateException) {
            try { track.release() } catch (_: Exception) { }
            return false
        }
        active[nextHandle++] = Active(cue.id, cue.category, track, safeGain, pcm.size, cue.loop)
        return true
    }

    // MODE_STATIC one-shots do not release themselves. Reap completed SFX
    // before allocating another track so rapid footsteps cannot retain old AudioTracks.
    private fun pruneCompletedOneShotsLocked() {
        val finished = active.entries
            .filter { (_, info) ->
                !info.looping && info.category == AudioCategory.SFX &&
                    (info.track.playState == AudioTrack.PLAYSTATE_STOPPED ||
                        info.track.playbackHeadPosition >= info.frameCount)
            }
            .map { it.key }
        finished.forEach(::stopEntryLocked)
    }

    private fun stopExcessLocked(cue: AudioCue) {
        val sameCue = active.entries.filter { it.value.cueId == cue.id }
        if (cue.category == AudioCategory.MUSIC || cue.category == AudioCategory.AMBIENCE) {
            sameCue.forEach { stopEntryLocked(it.key) }
            return
        }
        var over = sameCue.size - (cue.maxConcurrent - 1)
        for (entry in sameCue) {
            if (over <= 0) break
            stopEntryLocked(entry.key)
            over--
        }
    }

    private fun createTrack(pcm: ShortArray, loop: Boolean): AudioTrack? {
        return try {
            val minBuffer = AudioTrack.getMinBufferSize(
                ProceduralAudio.SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferBytes = maxOf(minBuffer, pcm.size * 2)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(ProceduralAudio.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            val written = track.write(pcm, 0, pcm.size)
            if (written < 0) {
                track.release()
                return null
            }
            if (loop) track.setLoopPoints(0, pcm.size, -1)
            track
        } catch (_: Exception) {
            null
        }
    }

    override fun stopCategory(category: AudioCategory) {
        synchronized(lock) {
            if (released) return
            val ids = active.entries.filter { it.value.category == category }.map { it.key }
            ids.forEach(::stopEntryLocked)
        }
    }

    override fun setCategoryGain(category: AudioCategory, gain: Float) {
        synchronized(lock) {
            if (released) return
            val safeGain = gain.coerceIn(0f, 1f)
            active.values.forEach { info ->
                if (info.category == category) {
                    info.gain = safeGain
                    try { info.track.setVolume(safeGain) } catch (_: IllegalStateException) { }
                }
            }
        }
    }

    override fun pause() {
        synchronized(lock) {
            if (released || paused) return
            paused = true
            active.values.forEach { info ->
                try {
                    if (info.track.playState == AudioTrack.PLAYSTATE_PLAYING) info.track.pause()
                } catch (_: IllegalStateException) { }
            }
        }
    }

    override fun resume() {
        synchronized(lock) {
            if (released || !paused) return
            paused = false
            active.values.forEach { info ->
                try {
                    if (info.track.playState == AudioTrack.PLAYSTATE_PAUSED) info.track.play()
                } catch (_: IllegalStateException) { }
            }
        }
    }

    override fun release() {
        synchronized(lock) {
            if (released) return
            released = true
            active.keys.toList().forEach(::stopEntryLocked)
            active.clear()
        }
    }

    private fun stopEntryLocked(handle: Long) {
        val info = active.remove(handle) ?: return
        try { info.track.stop() } catch (_: IllegalStateException) { }
        try { info.track.release() } catch (_: Exception) { }
    }
}
