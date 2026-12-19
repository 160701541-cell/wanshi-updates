package com.wanshi.game.audio

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 纯 Kotlin 程序化音频合成：不依赖任何外部音频素材（res/raw 为空也能出声）。
 * 所有 cue 在采样率 22050Hz、单声道、16bit PCM 下由确定性的伪随机与振荡器生成，
 * 同一 cueId 每次结果完全一致，便于单元测试与回放。
 */
object ProceduralAudio {
    const val SAMPLE_RATE = 22050

    private enum class Kind { AMBIENCE, SFX, MUSIC }

    private data class Spec(val durationMs: Int, val loop: Boolean, val kind: Kind)

    private data class Note(val freq: Float, val ms: Int)

    private val SPECS: Map<String, Spec> = mapOf(
        "village_ambience" to Spec(6000, true, Kind.AMBIENCE),
        "wind_soft" to Spec(5000, true, Kind.AMBIENCE),
        "forest_ambience" to Spec(6000, true, Kind.AMBIENCE),
        "interior_ambience" to Spec(5000, true, Kind.AMBIENCE),
        "rain_ambience" to Spec(6000, true, Kind.AMBIENCE),
        "footstep" to Spec(170, false, Kind.SFX),
        "interaction" to Spec(160, false, Kind.SFX),
        "tool" to Spec(300, false, Kind.SFX),
        "combat_hit" to Spec(260, false, Kind.SFX),
        "animal_call" to Spec(620, false, Kind.SFX),
        "npc_greeting" to Spec(380, false, Kind.SFX),
        "village_theme" to Spec(12000, true, Kind.MUSIC),
        "woodland_theme" to Spec(12000, true, Kind.MUSIC),
        "interior_theme" to Spec(12000, true, Kind.MUSIC),
        "rain_theme" to Spec(12000, true, Kind.MUSIC),
        "night_ambience" to Spec(6000, true, Kind.AMBIENCE),
        "thunder" to Spec(1400, false, Kind.SFX),
        "ui_click" to Spec(90, false, Kind.SFX),
        "quest_done" to Spec(520, false, Kind.SFX),
        "level_up" to Spec(760, false, Kind.SFX)
    )

    private val cache = ConcurrentHashMap<String, ShortArray>()

    fun cueIds(): Set<String> = SPECS.keys

    fun supports(cueId: String): Boolean = cueId in SPECS

    fun isLoop(cueId: String): Boolean = SPECS[cueId]?.loop ?: false

    fun durationMs(cueId: String): Int = SPECS[cueId]?.durationMs ?: 0

    fun render(cueId: String): ShortArray? {
        val spec = SPECS[cueId] ?: return null
        return cache.computeIfAbsent(cueId) { synthesize(it, spec) }
    }

    fun peak(samples: ShortArray): Int {
        var p = 0
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > p) p = a
        }
        return p
    }

    // 固定种子的线性同余噪声，保证跨平台、跨次运行完全可复现。
    private class Lcg(seed: Long) {
        private var state: Long = if (seed == 0L) 88172645463325252L else seed

        fun next(): Float {
            state = state * 6364136223846793005L + 1442695040888963407L
            val bits = ((state ushr 40) and 0xFFFFFFL).toInt()
            return bits / 8388607.5f - 1f
        }
    }

    private fun frames(ms: Int): Int = (ms.toLong() * SAMPLE_RATE / 1000L).toInt()

    private fun synthesize(cueId: String, spec: Spec): ShortArray {
        val out = FloatArray(frames(spec.durationMs))
        val seed = cueId.fold(1125899906842597L) { acc, ch -> acc * 131L + ch.code }
        when (cueId) {
            "village_ambience" -> {
                noiseBed(out, seed, 420f, 2)
                chirps(out, seed + 7, 5, 1700f)
            }
            "wind_soft" -> noiseBed(out, seed, 240f, 3)
            "forest_ambience" -> {
                noiseBed(out, seed, 600f, 2)
                chirps(out, seed + 3, 8, 2100f)
            }
            "interior_ambience" -> {
                noiseBed(out, seed, 130f, 1)
                creaks(out, seed + 5, 3)
            }
            "rain_ambience" -> rainBed(out, seed)
            "footstep" -> footstep(out, seed)
            "interaction" -> interaction(out)
            "tool" -> toolHit(out, seed)
            "combat_hit" -> combatHit(out, seed)
            "animal_call" -> animalCall(out)
            "npc_greeting" -> greeting(out)
            "village_theme" -> melody(out, VILLAGE_NOTES, 146.83f, 0.10f, 0.34f)
            "woodland_theme" -> melody(out, WOODLAND_NOTES, 110.0f, 0.12f, 0.32f)
            "interior_theme" -> melody(out, INTERIOR_NOTES, 130.81f, 0.10f, 0.28f)
            "rain_theme" -> melody(out, RAIN_NOTES, 98.0f, 0.12f, 0.30f)
            "night_ambience" -> { noiseBed(out, seed, 180f, 2); chirps(out, seed + 11, 9, 4200f) }
            "thunder" -> noiseBed(out, seed, 90f, 1)
            "ui_click" -> interaction(out)
            "quest_done" -> greeting(out)
            "level_up" -> greeting(out)
        }
        if (spec.loop) fadeEdges(out, frames(18))
        val target = when (spec.kind) {
            Kind.AMBIENCE -> 0.38f
            Kind.MUSIC -> 0.50f
            Kind.SFX -> 0.60f
        }
        return toPcm(out, target)
    }

    private fun normalizeUnit(buf: FloatArray): FloatArray {
        var p = 0f
        for (v in buf) {
            val a = abs(v)
            if (a > p) p = a
        }
        if (p <= 1e-6f) return buf
        val scale = 1f / p
        for (i in buf.indices) buf[i] *= scale
        return buf
    }

    // 低通滤波噪声 + 缓慢呼吸式起伏，作为风/村落/山林/室内的底噪。
    private fun noiseBed(out: FloatArray, seed: Long, cutoffHz: Float, lfoCycles: Int) {
        val n = out.size
        val tmp = FloatArray(n)
        val rng = Lcg(seed)
        val alpha = 1f - exp(-2.0 * PI * cutoffHz / SAMPLE_RATE).toFloat()
        var y = 0f
        val twoPi = 2.0 * PI
        for (i in 0 until n) {
            val x = rng.next()
            y += alpha * (x - y)
            val lfo = (0.65 + 0.35 * sin(twoPi * lfoCycles * i / n)).toFloat()
            tmp[i] = y * lfo
        }
        normalizeUnit(tmp)
        for (i in 0 until n) out[i] += tmp[i]
    }

    private fun rainBed(out: FloatArray, seed: Long) {
        val n = out.size
        val tmp = FloatArray(n)
        val rng = Lcg(seed)
        val alpha = 1f - exp(-2.0 * PI * 900.0 / SAMPLE_RATE).toFloat()
        var lp = 0f
        for (i in 0 until n) {
            val x = rng.next()
            lp += alpha * (x - lp)
            val dropRoll = rng.next()
            val drop = if (dropRoll > 0.996f) dropRoll - 0.996f else 0f
            tmp[i] = (x - lp) * 0.72f + drop * 40f
        }
        normalizeUnit(tmp)
        for (i in 0 until n) out[i] += tmp[i]
    }

    private fun chirps(out: FloatArray, seed: Long, count: Int, baseHz: Float) {
        val n = out.size
        val rng = Lcg(seed)
        for (c in 0 until count) {
            val len = frames(70 + ((rng.next() * 0.5f + 0.5f) * 80f).toInt())
            if (len <= 0 || len >= n) continue
            val maxStart = n - len - 1
            val start = (((rng.next() * 0.5f + 0.5f) * maxStart).toInt()).coerceIn(0, max(0, maxStart))
            val f0 = baseHz * (0.85f + 0.3f * (rng.next() * 0.5f + 0.5f))
            val f1 = f0 * 1.35f
            var phase = 0.0
            for (j in 0 until len) {
                val u = j.toFloat() / len
                val f = f0 + (f1 - f0) * u
                phase += 2.0 * PI * f / SAMPLE_RATE
                val env = sin(PI * u).pow(2)
                out[start + j] += (sin(phase) * env * 0.55).toFloat()
            }
        }
    }

    private fun creaks(out: FloatArray, seed: Long, count: Int) {
        val n = out.size
        val rng = Lcg(seed)
        for (c in 0 until count) {
            val len = frames(180)
            if (len >= n) continue
            val maxStart = n - len - 1
            val start = (((rng.next() * 0.5f + 0.5f) * maxStart).toInt()).coerceIn(0, max(0, maxStart))
            var phase = 0.0
            for (j in 0 until len) {
                val u = j.toFloat() / len
                val f = 170f - 50f * u
                phase += 2.0 * PI * f / SAMPLE_RATE
                val env = sin(PI * u).pow(2)
                out[start + j] += (sin(phase) * env * 0.5).toFloat()
            }
        }
    }

    private fun footstep(out: FloatArray, seed: Long) {
        val n = out.size
        val rng = Lcg(seed)
        var lp = 0f
        val dt = 1f / SAMPLE_RATE
        for (i in 0 until n) {
            val t = i * dt
            val thump = sin(2.0 * PI * 95.0 * t).toFloat() * exp(-t * 32f)
            val noise = rng.next() * exp(-t * 70f)
            lp += 0.35f * (noise - lp)
            out[i] = thump * 0.8f + lp * 0.9f
        }
    }

    private fun interaction(out: FloatArray) {
        val dt = 1f / SAMPLE_RATE
        for (i in out.indices) {
            val t = i * dt
            val env = exp(-t * 38f)
            out[i] = (sin(2.0 * PI * 620.0 * t).toFloat() + 0.4f * sin(2.0 * PI * 1240.0 * t).toFloat()) * env
        }
    }

    private fun toolHit(out: FloatArray, seed: Long) {
        val n = out.size
        val rng = Lcg(seed)
        val dt = 1f / SAMPLE_RATE
        val hits = intArrayOf(0, frames(130))
        for (h in hits) {
            if (h >= n) continue
            var lp = 0f
            val len = frames(150)
            for (j in 0 until len) {
                val idx = h + j
                if (idx >= n) break
                val t = j * dt
                val tone = sin(2.0 * PI * 240.0 * t).toFloat() * exp(-t * 30f)
                val noise = rng.next() * exp(-t * 90f)
                lp += 0.5f * (noise - lp)
                out[idx] += tone * 0.75f + lp * 0.6f
            }
        }
    }

    private fun combatHit(out: FloatArray, seed: Long) {
        val n = out.size
        val rng = Lcg(seed)
        val dt = 1f / SAMPLE_RATE
        var phase = 0.0
        var lp = 0f
        for (i in 0 until n) {
            val t = i * dt
            val f = 55.0 + 100.0 * exp(-t * 8f)
            phase += 2.0 * PI * f / SAMPLE_RATE
            val body = sin(phase).toFloat() * exp(-t * 18f)
            val noise = rng.next() * exp(-t * 45f)
            lp += 0.45f * (noise - lp)
            out[i] = body + lp * 0.55f
        }
    }

    private fun animalCall(out: FloatArray) {
        val n = out.size
        val starts = intArrayOf(0, frames(280))
        val lens = intArrayOf(frames(220), frames(280))
        val fStarts = floatArrayOf(900f, 1100f)
        val fEnds = floatArrayOf(1500f, 1700f)
        for (k in starts.indices) {
            var phase = 0.0
            for (j in 0 until lens[k]) {
                val idx = starts[k] + j
                if (idx >= n) break
                val u = j.toFloat() / lens[k]
                val f = fStarts[k] + (fEnds[k] - fStarts[k]) * u
                phase += 2.0 * PI * f / SAMPLE_RATE
                val env = sin(PI * u).pow(2)
                out[idx] += (sin(phase) * env * 0.85).toFloat()
            }
        }
    }

    private fun greeting(out: FloatArray) {
        val n = out.size
        val dt = 1f / SAMPLE_RATE
        val notes = intArrayOf(0, frames(160))
        val freqs = floatArrayOf(523.25f, 659.25f)
        for (k in notes.indices) {
            val start = notes[k]
            val len = frames(200)
            for (j in 0 until len) {
                val idx = start + j
                if (idx >= n) break
                val t = j * dt
                val f = freqs[k].toDouble()
                val tone = sin(2.0 * PI * f * t).toFloat() + 0.3f * sin(4.0 * PI * f * t).toFloat()
                out[idx] += tone * exp(-t * 12f)
            }
        }
    }

    private fun melody(out: FloatArray, notes: List<Note>, droneHz: Float, droneGain: Float, pluck: Float) {
        val n = out.size
        var pos = 0
        for (note in notes) {
            val len = frames(note.ms)
            if (pos >= n) break
            if (note.freq > 0f) {
                val durSec = len.toFloat() / SAMPLE_RATE
                val limit = minOf(len, n - pos)
                for (j in 0 until limit) {
                    val t = j.toFloat() / SAMPLE_RATE
                    val attack = minOf(1f, t / 0.008f)
                    val decay = exp(-3.2f * t / durSec)
                    val w = 2.0 * PI * note.freq
                    val tone = (sin(w * t) * 0.7 + sin(2.0 * w * t) * 0.22 + sin(3.0 * w * t) * 0.08).toFloat()
                    out[pos + j] += tone * attack * decay * pluck
                }
            }
            pos += len
        }
        val durSec = n.toFloat() / SAMPLE_RATE
        val droneFreq = Math.round(droneHz * durSec).toFloat() / durSec
        for (i in 0 until n) {
            val t = i.toFloat() / SAMPLE_RATE
            val mod = (0.75 + 0.25 * sin(2.0 * PI * 0.25 * t)).toFloat()
            val w = 2.0 * PI * droneFreq
            val tone = (sin(w * t) * 0.7 + sin(2.0 * w * t) * 0.2).toFloat()
            out[i] += tone * droneGain * mod
        }
    }

    private fun fadeEdges(out: FloatArray, edge: Int) {
        val n = out.size
        val e = minOf(edge, n / 4)
        if (e <= 0) return
        for (i in 0 until e) {
            val g = i.toFloat() / e
            out[i] *= g
            out[n - 1 - i] *= g
        }
    }

    private fun toPcm(out: FloatArray, targetPeak: Float): ShortArray {
        var p = 0f
        for (v in out) {
            val a = abs(v)
            if (a > p) p = a
        }
        val scale = if (p > 1e-6f) targetPeak / p else 0f
        return ShortArray(out.size) { i ->
            val v = (out[i] * scale).coerceIn(-1f, 1f)
            (v * 32767f).roundToInt().toShort()
        }
    }

    // 五声音阶旋律（宫商角徵羽），单位 Hz / 毫秒；总时长不足 12s 的部分留白。
    private val VILLAGE_NOTES = listOf(
        Note(293.66f, 900), Note(329.63f, 300), Note(369.99f, 300), Note(440.0f, 900),
        Note(493.88f, 300), Note(440.0f, 300), Note(369.99f, 600), Note(329.63f, 300),
        Note(293.66f, 900), Note(369.99f, 300), Note(440.0f, 600), Note(493.88f, 600),
        Note(587.33f, 900), Note(493.88f, 300), Note(440.0f, 300), Note(369.99f, 600),
        Note(329.63f, 300), Note(293.66f, 1200), Note(0f, 1800)
    )

    private val WOODLAND_NOTES = listOf(
        Note(220.0f, 900), Note(246.94f, 300), Note(293.66f, 600), Note(329.63f, 300),
        Note(392.0f, 1200), Note(329.63f, 300), Note(293.66f, 300), Note(246.94f, 600),
        Note(220.0f, 900), Note(293.66f, 300), Note(329.63f, 600), Note(392.0f, 600),
        Note(440.0f, 900), Note(392.0f, 300), Note(329.63f, 300), Note(293.66f, 600),
        Note(246.94f, 300), Note(220.0f, 1500), Note(0f, 2100)
    )

    private val INTERIOR_NOTES = listOf(
        Note(261.63f, 1200), Note(293.66f, 600), Note(329.63f, 600), Note(392.0f, 1200),
        Note(440.0f, 600), Note(392.0f, 600), Note(329.63f, 1200), Note(293.66f, 600),
        Note(261.63f, 1200), Note(329.63f, 600), Note(392.0f, 600), Note(440.0f, 1200),
        Note(392.0f, 600), Note(329.63f, 600), Note(293.66f, 600), Note(261.63f, 1500)
    )

    private val RAIN_NOTES = listOf(
        Note(392.0f, 600), Note(440.0f, 600), Note(523.25f, 900), Note(440.0f, 300),
        Note(392.0f, 600), Note(329.63f, 600), Note(293.66f, 1200), Note(392.0f, 300),
        Note(440.0f, 300), Note(523.25f, 600), Note(587.33f, 600), Note(523.25f, 300),
        Note(440.0f, 300), Note(392.0f, 900), Note(329.63f, 300), Note(293.66f, 1500),
        Note(0f, 900)
    )
}
