package com.wanshi.game.audio

import com.wanshi.game.core.GameEventBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class AudioDirectorTest {
    private class ImmediateExecutor : Executor {
        override fun execute(command: Runnable) = command.run()
    }

    private class FakeBackend : AudioBackend {
        val played = mutableListOf<String>()
        val stopped = mutableListOf<AudioCategory>()
        val gains = mutableMapOf<AudioCategory, Float>()
        var pauses = 0
        var resumes = 0
        var releases = 0
        override fun play(cue: AudioCue, gain: Float): Boolean {
            played += cue.id
            return true
        }
        override fun stopCategory(category: AudioCategory) { stopped += category }
        override fun setCategoryGain(category: AudioCategory, gain: Float) { gains[category] = gain }
        override fun pause() { pauses++ }
        override fun resume() { resumes++ }
        override fun release() { releases++ }
    }

    private fun cues() = listOf(
        AudioCue("village_ambience", "village", AudioCategory.AMBIENCE, loop = true),
        AudioCue("wind_soft", "wind", AudioCategory.AMBIENCE, loop = true),
        AudioCue("forest_ambience", "forest", AudioCategory.AMBIENCE, loop = true),
        AudioCue("interior_ambience", "interior", AudioCategory.AMBIENCE, loop = true),
        AudioCue("rain_ambience", "rain", AudioCategory.AMBIENCE, loop = true),
        AudioCue("footstep", "footstep", AudioCategory.SFX),
        AudioCue("interaction", "interaction", AudioCategory.SFX),
        AudioCue("tool", "tool", AudioCategory.SFX),
        AudioCue("combat_hit", "combat_hit", AudioCategory.SFX),
        AudioCue("animal_call", "animal", AudioCategory.SFX),
        AudioCue("npc_greeting", "greeting", AudioCategory.SFX),
        AudioCue("village_theme", "village_theme", AudioCategory.MUSIC, loop = true),
        AudioCue("woodland_theme", "woodland_theme", AudioCategory.MUSIC, loop = true),
        AudioCue("interior_theme", "interior_theme", AudioCategory.MUSIC, loop = true),
        AudioCue("rain_theme", "rain_theme", AudioCategory.MUSIC, loop = true)
    )

    @Test
    fun sceneSwitchStopsOldAmbienceBeforeStartingNewScene() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        assertTrue(director.setScene("village_day"))
        assertTrue(director.setScene("woodland"))
        assertEquals(4, backend.stopped.size)
        assertEquals(
            listOf("village_ambience", "wind_soft", "village_theme",
                "forest_ambience", "wind_soft", "woodland_theme"),
            backend.played
        )
    }

    @Test
    fun repeatedSceneDoesNotStackAmbience() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        director.setScene("interior")
        director.setScene("interior")
        assertEquals(2, backend.played.size)
    }

    @Test
    fun gameEventsAreDeduplicated() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        val event = GameEventBus.Event("player_footstep", "player", 12, "step-4")
        assertTrue(director.accept(event).accepted)
        assertFalse(director.accept(event).accepted)
        assertEquals(listOf("footstep"), backend.played)
    }

    @Test
    fun repetitiveBlankDetailCuesAreNotSuppressedForTheWholeDay() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        val footstep = GameEventBus.Event("player_footstep", "player", 12, "")
        assertTrue(director.accept(footstep).accepted)
        assertTrue(director.accept(footstep).accepted)
        assertEquals(listOf("footstep", "footstep"), backend.played)
    }

    @Test
    fun unmappedEventsAreIgnoredWithoutCrashing() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        assertEquals("unmapped_event", director.accept(
            GameEventBus.Event("unknown", "world", 1, "")
        ).ignoredReason)
        assertTrue(backend.played.isEmpty())
    }

    @Test
    fun pauseResumeRestoresCurrentScene() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        director.setScene("rain")
        director.onPause()
        assertTrue(director.isPaused())
        director.onResume()
        assertFalse(director.isPaused())
        assertEquals(1, backend.pauses)
        assertEquals(1, backend.resumes)
        assertEquals(4, backend.stopped.size)
    }

    @Test
    fun mixGainIsAppliedPerCategory() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        director.setMix(AudioMix(master = 0.5f, music = 0.2f, ambience = 0.8f, sfx = 0.4f))
        assertEquals(0.4f, backend.gains[AudioCategory.AMBIENCE]!!)
        assertEquals(0.2f, backend.gains[AudioCategory.SFX]!!)
    }

    @Test
    fun cueManifestHasUniqueIdsAndDeclaresMissingResourcesExplicitly() {
        assertEquals(AudioCueCatalog.cues.size, AudioCueCatalog.cues.map { it.id }.toSet().size)
        assertEquals(7, AudioCueCatalog.scenes.size)
        assertEquals(AudioCueCatalog.cues.map { it.resourceName }.distinct(),
            AudioCueCatalog.cues.map { it.resourceName })
        assertEquals(AudioCueCatalog.allCues.map { it.resourceName }.distinct(),
            AudioCueCatalog.missingRawResources(emptySet()))
    }

    @Test
    fun eventBusSubscriptionIsReleasedWithDirector() {
        GameEventBus.clear()
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        director.attachToEvents()
        assertEquals(1, GameEventBus.anyListenerCount())
        GameEventBus.publish(GameEventBus.Event("player_footstep", "player", 2, "step-a"))
        assertEquals(listOf("footstep"), backend.played)
        director.close()
        assertEquals(0, GameEventBus.anyListenerCount())
        GameEventBus.publish(GameEventBus.Event("player_footstep", "player", 2, "step-b"))
        assertEquals(listOf("footstep"), backend.played)
        GameEventBus.clear()
    }

    @Test
    fun closeReleasesBackendAndRejectsFurtherCommands() {
        val backend = FakeBackend()
        val director = AudioDirector(cues(), AudioDirector.villageScenes(), backend, ImmediateExecutor())
        director.close()
        assertEquals(1, backend.releases)
        assertTrue(director.isClosed())
        var rejected = false
        try {
            director.setScene("village_day")
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue(rejected)
    }
}
