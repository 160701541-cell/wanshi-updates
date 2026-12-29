package com.wanshi.game.audio

import com.wanshi.game.ActionOutcome
import com.wanshi.game.GameState
import com.wanshi.game.Weather
import com.wanshi.game.core.GameEventBus
import java.lang.ref.WeakReference

/**
 * 音频接线桥（线14）：修复「AudioDirector 已挂事件总线、但全仓零 publish，
 * SFX 全死；AudioSceneRouter 落仓零调用、环境音永远 village_day」。
 *
 * MainActivity 创建 director 后 register()，runAction 结算后 onAction()：
 * 1) 按命令类别 publish 事件 -> AudioDirector.EVENT_CUE_MAP 出声；
 * 2) 按天气/时辰/地点 route 场景，变化才 setScene（同 id 幂等）。
 * 全部 runCatching：音频任何异常不许带崩游戏（闪退门禁）。
 * detail 留空：重复类 cue（脚步等）不被同日去重吞掉。
 */
object AudioBridge {

    private var directorRef: WeakReference<AudioDirector>? = null
    private var lastSceneId: String? = null
    private var lastFootstepMs: Long = 0L

    fun register(director: AudioDirector) {
        directorRef = WeakReference(director)
        lastSceneId = null
    }

    /** 设置页音量真接线: 主/音乐/音效 -> AudioDirector.setMix (环境音随主音量)。 */
    fun setVolumes(master: Float, music: Float, sfx: Float) {
        runCatching {
            directorRef?.get()?.setMix(AudioMix(
                master = master.coerceIn(0f, 1f),
                music = music.coerceIn(0f, 1f),
                ambience = 0.8f,
                sfx = sfx.coerceIn(0f, 1f)))
        }
    }

    fun unregister() {
        directorRef = null
        lastSceneId = null
    }

    /** 命令 -> 事件类型（纯函数可单测）；无匹配返回 null 不出声。 */
    fun eventTypeForCommand(command: String, success: Boolean): String? {
        if (!success) return null
        val c = command.trim()
        return when {
            COMBAT_KEYS.any { c.contains(it) } -> "combat_hit"
            TALK_KEYS.any { c.contains(it) } -> "npc_greeting"
            TOOL_KEYS.any { c.contains(it) } -> "tool_use"
            MOVE_KEYS.any { c.contains(it) } -> "player_footstep"
            ITEM_KEYS.any { c.contains(it) } -> "item_interact"
            else -> null
        }
    }

    /** 结算文本 -> 里程碑事件（突破/成就），优先于普通命令音。 */
    fun milestoneEvent(message: String): String? = when {
        message.contains("突破") || message.contains("境界提升") -> "level_up"
        message.contains("成就解锁") || message.contains("任务完成") -> "quest_done"
        else -> null
    }

    fun sceneFor(state: GameState): String =
        AudioSceneRouter.route(Weather.of(state), state.hour, state.location)

    fun onAction(state: GameState, command: String, outcome: ActionOutcome) {
        runCatching {
            val type = milestoneEvent(outcome.message)
                ?: eventTypeForCommand(command, outcome.success)
            if (type != null) {
                GameEventBus.publish(
                    GameEventBus.Event(type, "audio-bridge", state.day.toLong())
                )
            }
            refreshScene(state)
        }
    }

    /** 天气/时辰/地点变化时切环境音；时钟推进与移动循环可高频调用，内部去重。 */
    fun refreshScene(state: GameState) {
        runCatching {
            val director = directorRef?.get() ?: return
            val sceneId = sceneFor(state)
            if (sceneId != lastSceneId && director.setScene(sceneId)) {
                lastSceneId = sceneId
            }
        }
    }

    /** 摇杆移动脚步声：节流 340ms，避免狂点/高帧刷爆 SoundPool。 */
    fun footstep(state: GameState, nowMs: Long = System.currentTimeMillis()) {
        if (nowMs - lastFootstepMs < 340L) return
        lastFootstepMs = nowMs
        runCatching {
            GameEventBus.publish(
                GameEventBus.Event("player_footstep", "audio-bridge", state.day.toLong())
            )
        }
    }

    private val COMBAT_KEYS = listOf("攻击", "战斗", "出招", "施展", "击杀", "迎战", "偷袭", "比武")
    private val TALK_KEYS = listOf("交谈", "询问", "打招呼", "拜访", "闲聊", "请教", "搭话")
    private val TOOL_KEYS = listOf("砍", "挖", "采矿", "采药", "耕", "钓鱼", "锻造", "炼丹", "打铁", "伐木", "狩猎")
    private val MOVE_KEYS = listOf("前往", "赶路", "去往", "出发", "进城", "回村", "上山", "下山")
    private val ITEM_KEYS = listOf("购买", "出售", "使用", "服用", "装备", "拾取", "吃", "喝", "赠送", "交易")
}
