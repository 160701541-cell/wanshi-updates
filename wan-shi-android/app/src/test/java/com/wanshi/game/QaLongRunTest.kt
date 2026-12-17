package com.wanshi.game

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * QA 长期游玩模拟：自动玩家多世数十年。
 * 监控：崩溃、数值爆炸、死循环（时间不推进）、存档膨胀、纪事膨胀。
 */
class QaLongRunTest {

    /** 理性自动玩家：饿了吃饭、累了睡觉、没钱营生、有钱修炼读书、定期存档往返。 */
    private fun autoPlay(seed: Int, maxSteps: Int, targetYears: Int): QaHarness.RunReport {
        val rng = Random(seed)
        val state = GameState()
        val startYear = state.year
        val crashes = mutableListOf<String>()
        val samples = mutableListOf<String>()
        var violationCount = 0
        var deaths = 0
        var steps = 0
        var lastProgressStep = 0
        var lastYearMonth = state.year * 12 + state.month
        val work = listOf("读书", "采药", "钓鱼", "砍柴", "赶集", "探望家人", "习武", "修炼", "打听消息", "种田")
        var lastCmd = ""
        var sameCmdStreak = 0
        val travel = listOf("去集市", "去山林", "去溪边", "回柳溪镇", "去青河县", "去镇外田地")
        while (steps < maxSteps && state.year - startYear < targetYears) {
            val cmd = when {
                state.stamina < 25 -> "睡觉"
                state.hunger > 70 -> "吃饭"
                state.health < 35 -> "休息"
                steps % 4 == 3 -> "睡觉" // 定期推进时间，避免拒绝类行动原地打转
                steps % 97 == 0 -> travel[rng.nextInt(travel.size)]
                steps % 13 == 0 -> "打听消息"
                state.location == "山林" -> listOf("采药", "砍柴", "习武")[rng.nextInt(3)]
                state.location == "溪边" -> "钓鱼"
                state.location == "镇外田地" -> listOf("采药", "种田")[rng.nextInt(2)]
                else -> listOf("读书", "赶集", "探望家人", "习武", "修炼", "种田")[rng.nextInt(6)]
            }
            // 防卡死：同一指令连选5次（如没食物吃饭被拒）强制睡觉推进
            val effectiveCmd = if (cmd == lastCmd && sameCmdStreak >= 5) "睡觉" else cmd
            if (effectiveCmd == lastCmd) sameCmdStreak++ else { lastCmd = effectiveCmd; sameCmdStreak = 1 }
            try {
                WorldEngine.perform(state, effectiveCmd, seed = seed * 7919 + steps)
            } catch (t: Throwable) {
                crashes.add("step=$steps cmd=「$effectiveCmd」 year=${state.year} age=${state.age} ${t.javaClass.simpleName}: ${t.message}")
                break
            }
            steps++
            val vs = QaHarness.violations(state)
            if (vs.isNotEmpty()) {
                violationCount += vs.size
                if (samples.size < 20) samples.add("step=$steps cmd=「$cmd」 -> ${vs.take(3)}")
            }
            // 死循环检测：2000 步内年月必须推进
            val ym = state.year * 12 + state.month
            if (ym != lastYearMonth) {
                lastYearMonth = ym
                lastProgressStep = steps
            } else if (steps - lastProgressStep > 2000) {
                crashes.add("loc=${state.location} stamina=${state.stamina} health=${state.health} hunger=${state.hunger} silver=${state.silver} deadlock: no month progress for 2000 steps at step=$steps year=${state.year} month=${state.month}")
                break
            }
            // 定期存档往返（每 500 步）
            if (steps % 500 == 0) {
                val rt = QaHarness.saveRoundTripViolations(state)
                if (rt.isNotEmpty()) {
                    violationCount += rt.size
                    if (samples.size < 20) samples.add("step=$steps saveRoundTrip -> ${rt.take(3)}")
                }
            }
            if (state.dead) {
                deaths++
                val year = state.year
                val life = state.lifeNumber
                val fresh = GameState()
                fresh.year = year
                fresh.lifeNumber = life + 1
                state.restoreFrom(fresh)
            }
        }
        val saveBytes = try {
            SaveCodec.encode(state).values.sumOf { it.length }
        } catch (t: Throwable) {
            crashes.add("encode crash: ${t.message}"); -1
        }
        return QaHarness.RunReport(steps, crashes, samples, violationCount, deaths, state.age, state.year, saveBytes)
    }

    @Test
    fun autoPlayerThirtyYears() {
        val report = autoPlay(seed = 42, maxSteps = 150_000, targetYears = 30)
        println(
            "QA longrun30: steps=${report.steps} deaths=${report.deaths} " +
                "finalYear=${report.finalYear} finalAge=${report.finalAge} saveBytes=${report.saveBytes}"
        )
        assertTrue("crashes=${report.crashes}", report.crashes.isEmpty())
        assertTrue("violations=${report.violationSamples}", report.violationCount == 0)
        assertTrue("must reach 30 years: finalYear=${report.finalYear}", report.finalYear >= 1286 + 30)
        assertTrue("saveBytes=${report.saveBytes}", report.saveBytes in 0..2_000_000)
    }

    @Test
    fun autoPlayerMultiLifeDifferentSeeds() {
        for (seed in listOf(7, 99)) {
            val report = autoPlay(seed = seed, maxSteps = 40_000, targetYears = 15)
            println(
                "QA longrun seed=$seed: steps=${report.steps} deaths=${report.deaths} " +
                    "finalYear=${report.finalYear} saveBytes=${report.saveBytes}"
            )
            assertTrue("seed=$seed crashes=${report.crashes}", report.crashes.isEmpty())
            assertTrue("seed=$seed violations=${report.violationSamples}", report.violationCount == 0)
        }
    }

    @Test
    fun saveSizeStableAfterLongPlay() {
        val report = autoPlay(seed = 123, maxSteps = 20_000, targetYears = 10)
        assertTrue("crashes=${report.crashes}", report.crashes.isEmpty())
        // 长期游玩存档不得膨胀到 MB 级
        assertTrue("saveBytes=${report.saveBytes}", report.saveBytes in 0..1_000_000)
    }
}
