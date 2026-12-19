package com.wanshi.game.audio

import com.wanshi.game.GameState
import com.wanshi.game.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 线14 音频接线验收：事件映射、场景全覆盖、目录/合成一致性（防 init 崩）。 */
class AudioBridgeTest {

@Test
fun commandMappingCoversMainActionClasses() {
assertEquals("combat_hit", AudioBridge.eventTypeForCommand("攻击野猪", true))
assertEquals("npc_greeting", AudioBridge.eventTypeForCommand("询问掌柜", true))
assertEquals("tool_use", AudioBridge.eventTypeForCommand("上山采药", true))
assertEquals("player_footstep", AudioBridge.eventTypeForCommand("前往集市", true))
assertEquals("item_interact", AudioBridge.eventTypeForCommand("购买干粮", true))
assertNull(AudioBridge.eventTypeForCommand("发呆", true))
assertNull(AudioBridge.eventTypeForCommand("攻击野猪", false))
}

@Test
fun milestoneBeatsOrdinaryCue() {
assertEquals("level_up", AudioBridge.milestoneEvent("你成功突破到炼气二层"))
assertEquals("quest_done", AudioBridge.milestoneEvent("成就解锁：初入江湖"))
assertNull(AudioBridge.milestoneEvent("你走在村道上"))
}

@Test
fun everyRoutedSceneExistsInCatalog() {
val sceneIds = AudioCueCatalog.scenes.map { it.id}.toSet()
for (kind in Weather.Kind.values()) {
for (hour in listOf(0, 6, 12, 18, 23)) {
for (loc in listOf("柳溪镇", "客栈", "后山林地", "丹房")) {
val routed = AudioSceneRouter.route(kind, hour, loc)
assertTrue("routed scene missing: $routed", routed in sceneIds)
}
}
}
}

@Test
fun catalogScenesAndSynthAreConsistent() {
// AudioDirector init 对场景引用缺失 cue 直接 require 崩：此处先拦。
val cueIds = AudioCueCatalog.allCues.map { it.id}.toSet()
assertEquals(cueIds.size, AudioCueCatalog.allCues.size)
AudioCueCatalog.scenes.forEach { scene ->
scene.ambienceCueIds.forEach { assertTrue(it in cueIds)}
scene.musicCueId?.let { assertTrue(it in cueIds)}
}
// 每个 cue 必须有合成规格且非静音（无分支=静音循环，听感=没接线）。
AudioCueCatalog.allCues.forEach { cue ->
assertTrue("no synth spec ${cue.id}", ProceduralAudio.supports(cue.id))
val pcm = ProceduralAudio.render(cue.id)
assertNotNull(cue.id, pcm)
assertTrue("silent cue ${cue.id}", ProceduralAudio.peak(pcm!!) > 0)
assertEquals(cue.loop, ProceduralAudio.isLoop(cue.id))
}
}

@Test
fun sceneForUsesStateWeatherHourLocation() {
val state = GameState()
state.hour = 23
state.location = "客栈"
val scene = AudioBridge.sceneFor(state)
assertTrue(scene in setOf("interior", "interior_rain"))
}
}
