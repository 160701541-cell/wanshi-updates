package com.wanshi.game.gate

// 真机问题黑板15条销项门（stage，未合入）：样本/参数表/单测绿不销项，
// 必须同候选版本真机或模拟器证据，且检测先对旧版复现FAIL、修复后PASS。
object BlackboardGate {
    enum class Item {
        SUN_MOON_STARS, SKY_WEATHER, NIGHT_LIGHT, COLOR_PALETTE, TEXTURE_DETAIL,
        BUILDING_SCENE, CHARACTER_VARIETY, GAIT_NOT_ZOMBIE, NPC_NOT_DRIFT,
        INPUT_NO_TELEPORT, ACTIONS_ENOUGH, CULTIVATE_ACTION_PLACE, ITEMS_USABLE,
        UI_LAYOUT, CONTROLS_HUMAN,
    }
    enum class Kind { REAL_DEVICE, EMULATOR, SAMPLE, PARAM_TABLE, UNIT_TEST }
    data class Evidence(
        val item: Item, val kind: Kind, val versionCode: Int,
        val screenshotHash: String, val reproducedBefore: Boolean, val passAfter: Boolean,
    )
    data class Verdict(val pass: Boolean, val reasons: List<String>, val cleared: Int)

    const val MIN_UNIQUE_SHOTS = 8      // 8图验收：一张图冒充15条不销项
    const val MIN_FPS = 24.0

    fun judge(ev: List<Evidence>, targetVersion: Int, fpsP95: Double,
              crashCount: Int, blackFrames: Int): Verdict {
        val r = mutableListOf<String>()
        if (targetVersion <= 0) r += "候选版本号非法:$targetVersion"
        if (fpsP95.isNaN() || fpsP95.isInfinite()) r += "fps非法值"
        else if (fpsP95 < MIN_FPS) r += "帧率p95=${fpsP95}低于$MIN_FPS"
        if (crashCount < 0 || blackFrames < 0) r += "计数非法"
        if (crashCount > 0) r += "验收中闪退${crashCount}次整批打回"
        if (blackFrames > 0) r += "黑白紫屏${blackFrames}帧整批打回"

        val byItem = ev.groupBy { it.item }
        for ((item, list) in byItem) if (list.size > 1) r += "$item 重复证据${list.size}份"

        var cleared = 0
        val hashes = mutableSetOf<String>()
        for (item in Item.values()) {
            val e = byItem[item]?.firstOrNull()
            if (e == null) { r += "缺证据:$item"; continue }
            var ok = true
            if (e.kind != Kind.REAL_DEVICE && e.kind != Kind.EMULATOR) {
                r += "$item 证据为${e.kind}不销项(须真机/模拟器)"; ok = false
            }
            if (e.versionCode != targetVersion) {
                r += "$item 证据版本code${e.versionCode}≠候选code$targetVersion(旧图/错批)"; ok = false
            }
            if (e.screenshotHash.isBlank()) { r += "$item 无截图hash"; ok = false }
            else hashes += e.screenshotHash
            if (!e.reproducedBefore) { r += "$item 未先对旧版复现FAIL,检测无效"; ok = false }
            if (!e.passAfter) { r += "$item 修复后未PASS"; ok = false }
            if (ok) cleared++
        }
        if (hashes.size < MIN_UNIQUE_SHOTS)
            r += "独立截图仅${hashes.size}张不足${MIN_UNIQUE_SHOTS}图验收"
        // 任一理由即不销满；cleared 只数真证据，供如实报 X/15，不冒充全清
        return Verdict(r.isEmpty() && cleared == Item.values().size, r, cleared)
    }
}
