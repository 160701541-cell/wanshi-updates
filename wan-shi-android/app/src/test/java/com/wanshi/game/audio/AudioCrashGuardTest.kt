package com.wanshi.game.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

/**
 * code56 闪退回归守卫。
 * 根因: MainActivity 传 cues=AudioCueCatalog.cues(15, 无 night_ambience)
 * 却传 scenes=AudioCueCatalog.scenes(含 village_night 引 night_ambience),
 * AudioDirector init require 抛 IllegalArgumentException 崩 onCreate,
 * 真机与模拟器全新安装均进不去 (AudioDirector.kt:126)。
 */
class AudioCrashGuardTest {
    private class ImmediateExecutor : Executor {
        override fun execute(command: Runnable) = command.run()
    }

    private class FakeBackend : AudioBackend {
        val played = mutableListOf<String>()
        override fun play(cue: AudioCue, gain: Float): Boolean { played += cue.id; return true }
        override fun stopCategory(category: AudioCategory) {}
        override fun setCategoryGain(category: AudioCategory, gain: Float) {}
        override fun pause() {}
        override fun resume() {}
        override fun release() {}
    }

    @Test
    fun mainActivityCatalogCombinationConstructsAndPlaysVillageNight() {
        val backend = FakeBackend()
        // 与 MainActivity 完全相同的构造组合, 此前在此行崩。
        val director = AudioDirector(
            cues = AudioCueCatalog.allCues,
            scenes = AudioCueCatalog.scenes,
            backend = backend,
            audioExecutor = ImmediateExecutor()
        )
        assertTrue(director.setScene("village_day"))
        assertTrue(director.setScene("village_night"))
        assertTrue("night_ambience 应真播放, played=${backend.played}",
            "night_ambience" in backend.played)
        assertTrue(director.setScene("woodland_night"))
        assertTrue(director.setScene("interior_rain"))
        director.close()
    }

    @Test
    fun everySceneCueExistsInAllCuesWithRightCategory() {
        val byId = AudioCueCatalog.allCues.associateBy { it.id }
        assertEquals("allCues id 必须唯一",
            AudioCueCatalog.allCues.size, byId.size)
        AudioCueCatalog.scenes.forEach { scene ->
            scene.ambienceCueIds.forEach { id ->
                assertEquals("场景 ${scene.id} 环境 cue $id 缺失/错类",
                    AudioCategory.AMBIENCE, byId[id]?.category)
            }
            scene.musicCueId?.let { id ->
                assertEquals("场景 ${scene.id} 音乐 cue $id 缺失/错类",
                    AudioCategory.MUSIC, byId[id]?.category)
            }
        }
    }

    @Test
    fun missingOrWrongCategoryCueDegradesInsteadOfCrashing() {
        val backend = FakeBackend()
        // 旧崩溃组合本身: 未合并 cues + 合并 scenes, 守卫后不得崩。
        val director = AudioDirector(
            cues = AudioCueCatalog.cues,
            scenes = AudioCueCatalog.scenes,
            backend = backend,
            audioExecutor = ImmediateExecutor()
        )
        assertTrue(director.setScene("village_night"))
        assertTrue("缺失的 night_ambience 应被丢弃而非崩, played=${backend.played}",
            "night_ambience" !in backend.played)
        assertTrue("同场景存在的 wind_soft 应照常播", "wind_soft" in backend.played)
        director.close()

        // 错类引用 (SFX 当环境音 / AMBIENCE 当音乐) 同样降级丢弃。
        val backend2 = FakeBackend()
        val director2 = AudioDirector(
            cues = AudioCueCatalog.allCues,
            scenes = listOf(AudioScene("bad", listOf("footstep", "wind_soft"), "rain_ambience")),
            backend = backend2,
            audioExecutor = ImmediateExecutor()
        )
        assertTrue(director2.setScene("bad"))
        assertEquals(listOf("wind_soft"), backend2.played)
        director2.close()
    }

    @Test
    fun proceduralAudioSupportsEveryCatalogCue() {
        AudioCueCatalog.allCues.forEach { cue ->
            assertTrue("ProceduralAudio 缺 cue ${cue.id}, 播了也无声",
                ProceduralAudio.supports(cue.id))
        }
    }
}
