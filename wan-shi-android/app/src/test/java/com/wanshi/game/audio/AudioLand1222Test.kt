package com.wanshi.game.audio

import com.wanshi.game.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLand1222Test {

    @Test fun rainOutdoorRoutesRain() =
        assertEquals("rain", AudioSceneRouter.route(Weather.Kind.RAIN, 10, "柳溪镇"))

    @Test fun rainInteriorRoutesInteriorRain() =
        assertEquals("interior_rain", AudioSceneRouter.route(Weather.Kind.RAIN, 10, "客栈"))

    @Test fun nightVillageRoutesNight() =
        assertEquals("village_night", AudioSceneRouter.route(Weather.Kind.SUNNY, 23, "柳溪镇"))

    @Test fun dayVillageRoutesDay() =
        assertEquals("village_day", AudioSceneRouter.route(Weather.Kind.SUNNY, 10, "柳溪镇"))

    @Test fun woodlandNight() =
        assertEquals("woodland_night", AudioSceneRouter.route(Weather.Kind.CLOUDY, 2, "后山林"))

    @Test fun extraScenesReferenceExtraOrCatalogCues() {
        val ids = (AudioCueCatalog.cues + AudioSceneRouter.extraCues()).map { it.id }.toSet()
        AudioSceneRouter.extraScenes().forEach { scene ->
            scene.ambienceCueIds.forEach { assertTrue("$it missing", it in ids) }
            scene.musicCueId?.let { assertTrue("$it missing", it in ids) }
        }
    }

    @Test fun voiceQueueDucksAndDrains() {
        val ducked = mutableListOf<Boolean>()
        val spoken = mutableListOf<String>()
        val backend = object : VoiceBackend {
            override fun speak(line: VoiceLine, onDone: () -> Unit) { spoken += line.text; onDone() }
            override fun stop() {}
            override fun release() {}
        }
        val director = VoiceDirector(backend, onDucking = { ducked += it })
        director.enqueue(VoiceLine("npc1", "客官里面请"))
        director.enqueue(VoiceLine("npc2", "好嘞"))
        assertEquals(listOf("客官里面请", "好嘞"), spoken)
        assertEquals(false, ducked.last())
        assertEquals(0, director.pendingCount())
        director.close()
    }

    @Test fun voiceProfileByAge() {
        assertTrue(VoiceProfile.of(8, false).pitch > VoiceProfile.of(30, false).pitch)
        assertTrue(VoiceProfile.of(70, true).rate < VoiceProfile.of(30, true).rate)
    }
}
