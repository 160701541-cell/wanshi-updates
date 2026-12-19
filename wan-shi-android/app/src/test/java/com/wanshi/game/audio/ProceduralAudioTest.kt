package com.wanshi.game.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ProceduralAudioTest {
    @Test
    fun everyCatalogCueIsSynthesizableWithoutRawResources() {
        assertEquals(20, AudioCueCatalog.allCues.size)
        AudioCueCatalog.allCues.forEach { cue ->
            assertTrue("missing synth for ${cue.id}", ProceduralAudio.supports(cue.id))
            assertNotNull("null render for ${cue.id}", ProceduralAudio.render(cue.id))
        }
        assertTrue(ProceduralAudio.supports("village_ambience"))
        assertFalse(ProceduralAudio.supports("no_such_cue"))
        assertNull(ProceduralAudio.render("no_such_cue"))
    }

    @Test
    fun durationAndLoopFlagsFollowTheSynthRegistry() {
        AudioCueCatalog.cues.forEach { cue ->
            val pcm = ProceduralAudio.render(cue.id)!!
            assertEquals(ProceduralAudio.durationMs(cue.id), Math.round(pcm.size * 1000.0 / ProceduralAudio.SAMPLE_RATE).toInt())
            assertEquals(cue.loop, ProceduralAudio.isLoop(cue.id))
        }
    }

    @Test
    fun everyCueIsAudibleButNeverClipped() {
        AudioCueCatalog.cues.forEach { cue ->
            val pcm = ProceduralAudio.render(cue.id)!!
            val peak = ProceduralAudio.peak(pcm)
            assertTrue("${cue.id} is silent", peak > 3000)
            assertTrue("${cue.id} clips at $peak", peak <= 32767)
        }
    }

    @Test
    fun renderingIsDeterministic() {
        AudioCueCatalog.cues.forEach { cue ->
            val first = ProceduralAudio.render(cue.id)!!.copyOf()
            val second = ProceduralAudio.render(cue.id)!!
            assertArrayEquals(cue.id, first, second)
        }
    }

    @Test
    fun loopCuesFadeToSilenceAtBothEdges() {
        AudioCueCatalog.cues.filter { it.loop }.forEach { cue ->
            val pcm = ProceduralAudio.render(cue.id)!!
            assertTrue("${cue.id} head click", abs(pcm.first().toInt()) <= 64)
            assertTrue("${cue.id} tail click", abs(pcm.last().toInt()) <= 64)
        }
    }

    @Test
    fun cueDurationsMatchTheirRole() {
        AudioCueCatalog.cues.forEach { cue ->
            val ms = ProceduralAudio.durationMs(cue.id)
            when (cue.category) {
                AudioCategory.SFX -> assertTrue("${cue.id} sfx too long: $ms", ms in 100..1000)
                AudioCategory.AMBIENCE -> assertTrue("${cue.id} ambience too short: $ms", ms in 4000..8000)
                AudioCategory.MUSIC -> assertTrue("${cue.id} music too short: $ms", ms in 8000..20000)
            }
        }
    }

    @Test
    fun differentCuesProduceDifferentWaveforms() {
        val signatures = AudioCueCatalog.cues.associate { cue ->
            val pcm = ProceduralAudio.render(cue.id)!!
            val take = minOf(pcm.size, 2048)
            val sample = ShortArray(take) { pcm[it] }
            cue.id to sample.contentHashCode()
        }
        assertEquals(signatures.size, signatures.values.toSet().size)
    }
}
