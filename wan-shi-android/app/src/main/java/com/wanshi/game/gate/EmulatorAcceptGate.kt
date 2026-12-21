package com.wanshi.game.gate

import kotlin.math.abs

/**
 * 模拟器验收门（队列2）：治 CI 绿冒充画面达标、截图缺帧/黑白紫屏/旧图复用/自动玩家没真走。
 * 纯逻辑 stage，未合入主源、未接 CI workflow。整批判定：任一硬伤整批打回，具名原因不静默。
 */
object EmulatorAcceptGate {
    enum class Scene { DAWN, NOON, DUSK, NIGHT_LOOK_UP, RAIN, VILLAGE_STREET, INTERIOR, SKILL_FEEDBACK }
    enum class Verdict { PASS, REJECT }

    data class Shot(
        val scene: Scene,
        val widthPx: Int,
        val heightPx: Int,
        val fileBytes: Long,
        val meanLuma01: Double,     // 0..1 平均亮度
        val lumaStd01: Double,      // 0..1 亮度标准差（画面是否有内容）
        val purpleDominance01: Double, // 紫屏指标：品红占比
        val sha256Prefix: String,
        val capturedAtEpochSec: Long,
        val commitSha: String,
    )

    data class Run(
        val apkCommitSha: String,
        val runStartedAtEpochSec: Long,
        val nowEpochSec: Long,
        val shots: List<Shot>,
        val crashLogPresent: Boolean,
        val autoPlayerStepsDone: Int,
        val autoPlayerStepsTotal: Int,
        val frameP95Ms: Double,
        val drawCallBatches: Int,
        val unitTestsPassed: Int,
        val unitTestsTotal: Int,
        val unitTestRedNames: List<String> = emptyList(),
    )

    data class Result(val verdict: Verdict, val reasons: List<String>)

    const val MIN_W = 1280
    const val MIN_H = 720
    const val MIN_BYTES = 20_000L
    const val MAX_SHOT_AGE_SEC = 3600L
    const val MAX_P95_MS = 33.4          // 30fps 下限口径；60fps 目标另报不硬拒
    const val MAX_DRAW_CALLS = 50

    fun evaluate(r: Run): Result {
        val reasons = mutableListOf<String>()
        fun bad(cond: Boolean, name: String) { if (cond) reasons += name }

        bad(r.apkCommitSha.isBlank(), "APK_COMMIT_MISSING")
        bad(r.crashLogPresent, "CRASH_LOG_PRESENT")
        bad(r.autoPlayerStepsTotal <= 0, "AUTOPLAYER_NO_STEPS")
        bad(r.autoPlayerStepsDone < r.autoPlayerStepsTotal, "AUTOPLAYER_INCOMPLETE")
        bad(r.autoPlayerStepsDone < 0 || r.autoPlayerStepsDone > r.autoPlayerStepsTotal, "AUTOPLAYER_COUNT_INVALID")
        bad(r.unitTestsTotal <= 0, "UNIT_TESTS_NOT_RUN")
        bad(r.unitTestsPassed < r.unitTestsTotal, "UNIT_TESTS_RED")
        // 单测红被掩盖（历史坑）：passed==total 但红名单非空，或红了却没名单，都打回
        bad(r.unitTestsPassed < r.unitTestsTotal && r.unitTestRedNames.isEmpty(), "UNIT_TEST_RED_UNNAMED")
        bad(r.unitTestsPassed >= r.unitTestsTotal && r.unitTestRedNames.isNotEmpty(), "UNIT_TEST_RED_MASKED")
        bad(r.frameP95Ms.isNaN() || r.frameP95Ms.isInfinite() || r.frameP95Ms <= 0, "P95_INVALID")
        bad(r.frameP95Ms > MAX_P95_MS, "P95_OVER_BUDGET")
        bad(r.drawCallBatches < 0, "DRAW_CALLS_INVALID")
        bad(r.drawCallBatches > MAX_DRAW_CALLS, "DRAW_CALLS_OVER_BUDGET")
        bad(r.nowEpochSec < r.runStartedAtEpochSec, "CLOCK_SKEW")

        val byScene = r.shots.groupBy { it.scene }
        for (s in Scene.values()) {
            bad(byScene[s].isNullOrEmpty(), "SHOT_MISSING_${s.name}")
            bad((byScene[s]?.size ?: 0) > 1, "SHOT_DUPLICATE_SCENE_${s.name}")
        }
        // 同一帧图冒充多场景：hash 重复整批打回
        val hashes = r.shots.map { it.sha256Prefix }
        bad(hashes.any { it.isBlank() }, "SHOT_HASH_MISSING")
        bad(hashes.distinct().size != hashes.size, "SHOT_HASH_REUSED")

        for (sh in r.shots) {
            val p = sh.scene.name
            bad(sh.widthPx < MIN_W || sh.heightPx < MIN_H, "SHOT_TOO_SMALL_$p")
            bad(sh.widthPx <= sh.heightPx, "SHOT_NOT_LANDSCAPE_$p") // 横屏为主
            bad(sh.fileBytes < MIN_BYTES, "SHOT_FILE_TOO_SMALL_$p")
            bad(sh.meanLuma01.isNaN() || sh.lumaStd01.isNaN() || sh.purpleDominance01.isNaN(), "SHOT_STATS_NAN_$p")
            bad(sh.meanLuma01 < 0.0 || sh.meanLuma01 > 1.0 || sh.lumaStd01 < 0.0 || sh.lumaStd01 > 1.0, "SHOT_STATS_RANGE_$p")
            bad(sh.meanLuma01 < 0.02 && sh.lumaStd01 < 0.01, "SHOT_BLACK_SCREEN_$p")
            bad(sh.meanLuma01 > 0.98 && sh.lumaStd01 < 0.01, "SHOT_WHITE_SCREEN_$p")
            bad(sh.lumaStd01 < 0.005, "SHOT_FLAT_NO_CONTENT_$p")
            bad(sh.purpleDominance01 > 0.5, "SHOT_PURPLE_SCREEN_$p")
            // 夜里仰望允许暗，但不能全黑无星：亮度下限更低、仍须有内容方差
            if (sh.scene == Scene.NIGHT_LOOK_UP) {
                bad(sh.meanLuma01 < 0.005, "NIGHT_TOO_BLACK_NO_LIGHT")
            }
            bad(sh.commitSha != r.apkCommitSha, "SHOT_COMMIT_MISMATCH_$p")
            bad(sh.capturedAtEpochSec < r.runStartedAtEpochSec, "SHOT_STALE_BEFORE_RUN_$p")
            bad(abs(r.nowEpochSec - sh.capturedAtEpochSec) > MAX_SHOT_AGE_SEC, "SHOT_TOO_OLD_$p")
        }
        return Result(if (reasons.isEmpty()) Verdict.PASS else Verdict.REJECT, reasons)
    }
}
