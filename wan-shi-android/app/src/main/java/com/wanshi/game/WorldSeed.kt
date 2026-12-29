package com.wanshi.game

import kotlin.random.Random

/**
 * 世界种子（batch6 分片4：引擎暴露 + 文字层对齐）。
 *
 * 此前文字层（百州百国/机会牌/秘境/人口/NPC 分片）用 MainActivity
 * 写死的固定种子 20261229 自洽生成，引擎没有世界种子概念：所有存档、
 * 所有新人生看到的是同一个世界，且生成国名与引擎 dynastyName
 * （朝代更替后会变）对不上。本文件把种子收归引擎 GameState：
 *
 * - [GameState.worldSeed] 是唯一真相源，存档键 [SAVE_KEY]（SaveCodec
 *   钩子见 batch6/work-seed/README.md，SaveCodec 源文件不在 batch2/
 *   batch4 副本内）。
 * - 老存档没有该键 → decode 缺省 [UNSET]=0 → [migrateLegacy] 落
 *   [LEGACY_SEED]=20261229，即文字层此前写死的固定种子，老玩家
 *   已看到的世界（州/国/牌/人口）逐字不变。
 * - 新开局（全新人生/新档）[assignForNewLife] freshWorld=true 生成
 *   随机种子；转世（魂穿/身穿/夺舍/后代承继）是同一个世界，
 *   freshWorld=false 保留上一世种子，不换世界。
 * - 随机种子恒为正数且避开 [UNSET] 与 [LEGACY_SEED]：新世界不会
 *   误撞老固定世界，存档里 0 永远只表示「未设置/老档待迁移」。
 *
 * 文字层同名常量 TextWorld.LEGACY_WORLD_SEED 必须与 [LEGACY_SEED]
 * 一致（两层不互相 import 避免包依赖环，verify 测试断言相等）。
 */
object WorldSeed {

    /** 未设置哨兵：老存档缺键 / GameState 刚构造未开局。 */
    const val UNSET: Long = 0L

    /** 老存档迁移种子 = 文字层此前写死的 TEXT_WORLD_SEED。 */
    const val LEGACY_SEED: Long = 20261229L

    /** SaveCodec 存档键名（encode 写、decode 读，见 README 钩子）。 */
    const val SAVE_KEY: String = "worldSeed"

    /**
     * 存储值 → 实际生成用种子。0（未设置/老档）解析为固定老种子，
     * 保证任何路径下文字层拿到的都不是 0 号世界、且老世界不变；
     * 其余值原样（负数也原样尊重，不擅自改写已有存档的种子）。
     */
    fun resolveStored(stored: Long): Long =
        if (stored == UNSET) LEGACY_SEED else stored

    /** 宿主喂给文字层（TextHostState.worldSeed / 机会牌种子）的真值。 */
    fun effectiveSeed(state: GameState): Long = resolveStored(state.worldSeed)

    /**
     * 老存档迁移：种子未设置时落固定老种子并返回 true（调用方随后
     * save() 即把键写进存档，迁移只发生一次）；已有种子不动返回
     * false。幂等，可在每次读档后无条件调用。
     */
    fun migrateLegacy(state: GameState): Boolean {
        if (state.worldSeed != UNSET) return false
        state.worldSeed = LEGACY_SEED
        return true
    }

    /**
     * 新世界随机种子：时间与随机源混合后取正数，避开哨兵与老种子。
     * [random]/[nowMs] 可注入以便测试确定性复现；生产默认真随机。
     */
    fun generateNewSeed(
        random: Random = Random.Default,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        var seed = (nowMs xor random.nextLong() xor
            (random.nextLong() shl 21)) and Long.MAX_VALUE
        while (seed == UNSET || seed == LEGACY_SEED) {
            seed = random.nextLong() and Long.MAX_VALUE
        }
        return seed
    }

    /**
     * 新开局入口（MainActivity.startNewLife 在 NewLifeCore.start 之后
     * 调用，钩子片段见 README）：NewLifeCore 内部 restoreFrom(新
     * GameState) 会把 worldSeed 抹回 0，故上一世种子须由调用方在
     * start 之前捕获并以 [previousSeed] 传入。
     *
     * - freshWorld=true（全新人生/清档新开）：生成随机新种子。
     * - freshWorld=false（魂穿/身穿/夺舍/后代承继）：同世界续命，
     *   保留 [previousSeed]；上一世本身是老档（0）则落老种子，
     *   世界仍不变。
     */
    fun assignForNewLife(
        state: GameState,
        freshWorld: Boolean,
        previousSeed: Long,
        seedProvider: () -> Long = { generateNewSeed() }
    ): Long {
        state.worldSeed = if (freshWorld) {
            val generated = seedProvider()
            // 防御：注入的 provider 若给出哨兵/老种子，换真随机，
            // 不让新世界静默退回老固定世界。
            if (generated == UNSET || generated == LEGACY_SEED) {
                generateNewSeed()
            } else generated
        } else {
            resolveStored(previousSeed)
        }
        return state.worldSeed
    }
}
