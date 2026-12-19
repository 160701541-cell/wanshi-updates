package com.wanshi.game.audio

/** Resource manifest. Files are expected under app/src/main/res/raw/ (without extension). */
object AudioCueCatalog {
    val cues = listOf(
        AudioCue("village_ambience", "village_ambience", AudioCategory.AMBIENCE, priority = 2, loop = true),
        AudioCue("wind_soft", "wind_soft", AudioCategory.AMBIENCE, priority = 1, loop = true),
        AudioCue("forest_ambience", "forest_ambience", AudioCategory.AMBIENCE, priority = 2, loop = true),
        AudioCue("interior_ambience", "interior_ambience", AudioCategory.AMBIENCE, priority = 2, loop = true),
        AudioCue("rain_ambience", "rain_ambience", AudioCategory.AMBIENCE, priority = 3, loop = true),
        AudioCue("footstep", "footstep", AudioCategory.SFX, priority = 4, maxConcurrent = 8),
        AudioCue("interaction", "interaction", AudioCategory.SFX, priority = 5),
        AudioCue("tool", "tool", AudioCategory.SFX, priority = 4),
        AudioCue("combat_hit", "combat_hit", AudioCategory.SFX, priority = 8, maxConcurrent = 3),
        AudioCue("animal_call", "animal_call", AudioCategory.SFX, priority = 5, maxConcurrent = 3),
        AudioCue("npc_greeting", "npc_greeting", AudioCategory.SFX, priority = 5),
        AudioCue("village_theme", "village_theme", AudioCategory.MUSIC, priority = 1, loop = true),
        AudioCue("woodland_theme", "woodland_theme", AudioCategory.MUSIC, priority = 1, loop = true),
        AudioCue("interior_theme", "interior_theme", AudioCategory.MUSIC, priority = 1, loop = true),
        AudioCue("rain_theme", "rain_theme", AudioCategory.MUSIC, priority = 1, loop = true)
    )

    // 线14: 合并路由层新增 cue/场景，否则 village_night 等场景引用缺失 cue 致 init 崩。
    val allCues: List<AudioCue> = (cues + AudioSceneRouter.extraCues()).distinctBy { it.id }
    val scenes = AudioDirector.villageScenes() + AudioSceneRouter.extraScenes()

    fun missingRawResources(availableNames: Set<String>): List<String> =
        allCues.map { it.resourceName }.filterNot { it in availableNames }.distinct()
}
