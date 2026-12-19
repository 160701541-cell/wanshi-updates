package com.wanshi.game.audio

import com.wanshi.game.Weather

/**
 * 环境音场景路由（施工线18）：天气/时辰/地点 -> AudioScene id。
 * 纯函数、确定性，可单测。修复根因：MainActivity 写死 setScene("village_day")，
 * 雨夜室内永远播白天村庄环境音（黑板：无天气/夜晚缺光源的听觉对应面）。
 *
 * 调用方在世界时钟推进/地点变化/天气变化时调 route()，结果变化才 setScene，
 * AudioDirector.setScene 同 id 已幂等，重复调用无副作用。
 */
object AudioSceneRouter {

    /** 室内地点关键词（与 scheduledLocation 的地点命名对齐，新增地点在此登记）。 */
    private val INTERIOR_KEYS = listOf("屋", "房", "店", "馆", "寺", "庙", "祠", "衙", "学堂", "酒楼", "客栈", "室内", "洞府", "丹房")
    private val WOODLAND_KEYS = listOf("林", "山", "野", "谷", "岭", "坡", "河", "湖", "田", "园")

    fun isNight(hour: Int): Boolean = hour !in 6..18

    fun route(weather: Weather.Kind, hour: Int, location: String): String {
        // 雨雪优先于地点：室内听雨走 interior_rain（新增场景），室外走 rain。
        val interior = INTERIOR_KEYS.any { location.contains(it) }
        return when {
            weather == Weather.Kind.RAIN || weather == Weather.Kind.SNOW ->
                if (interior) "interior_rain" else "rain"
            interior -> "interior"
            WOODLAND_KEYS.any { location.contains(it) } ->
                if (isNight(hour)) "woodland_night" else "woodland"
            isNight(hour) -> "village_night"
            else -> "village_day"
        }
    }

    /** 新增场景定义，与 AudioDirector.villageScenes() 合并后传入构造器。 */
    fun extraScenes(): List<AudioScene> = listOf(
        AudioScene("village_night", listOf("night_ambience", "wind_soft"), "village_theme"),
        AudioScene("woodland_night", listOf("night_ambience", "forest_ambience"), "woodland_theme"),
        AudioScene("interior_rain", listOf("interior_ambience", "rain_ambience"), "rain_theme")
    )

    /** 新增 cue 定义，与 AudioCueCatalog.cues 合并；ProceduralAudio 须同步加 SPECS（见 patch.txt）。 */
    fun extraCues(): List<AudioCue> = listOf(
        AudioCue("night_ambience", "night_ambience", AudioCategory.AMBIENCE, priority = 2, loop = true),
        AudioCue("thunder", "thunder", AudioCategory.SFX, priority = 6, maxConcurrent = 2),
        AudioCue("ui_click", "ui_click", AudioCategory.SFX, priority = 3, maxConcurrent = 4),
        AudioCue("quest_done", "quest_done", AudioCategory.SFX, priority = 7),
        AudioCue("level_up", "level_up", AudioCategory.SFX, priority = 8)
    )
}
