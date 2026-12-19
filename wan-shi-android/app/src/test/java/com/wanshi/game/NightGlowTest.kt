package com.wanshi.game.render3d

import kotlin.math.abs

/** 纯逻辑验收: kotlinc NightGlow.kt NightGlowTest.kt -include-runtime -d t.jar && java -jar t.jar */
fun main() {
    var fail = 0
    fun check(name: String, cond: Boolean, detail: String = "") {
        println((if (cond) "PASS " else "FAIL ") + name + if (detail.isEmpty()) "" else " $detail")
        if (!cond) fail++
    }
    val lantern = NightGlow.GlowSource(1, 0f, 3f, 0f, NightGlow.GlowKind.LANTERN)
    check("lantern noon off", NightGlow.litFactor(12f, lantern) == 0f)
    check("lantern dusk ramp", NightGlow.litFactor(18f, lantern) in 0.3f..0.7f,
        "=${NightGlow.litFactor(18f, lantern)}")
    check("lantern midnight full", NightGlow.litFactor(0f, lantern) == 1f)
    check("lantern dawn off", NightGlow.litFactor(6.5f, lantern) == 0f)

    val f20 = NightGlow.windowLitFraction(20f)
    val f2 = NightGlow.windowLitFraction(2f)
    val f12 = NightGlow.windowLitFraction(12f)
    check("windows 20h mostly lit", f20 > 0.8f, "=$f20")
    check("windows 2h mostly dark", f2 < 0.25f, "=$f2")
    check("windows noon dark", f12 == 0f, "=$f12")

    val hearth = NightGlow.GlowSource(2, 0f, 1f, 0f, NightGlow.GlowKind.HEARTH)
    check("hearth supper peak", NightGlow.litFactor(18.2f, hearth) > 0.9f)
    check("hearth ember night", NightGlow.litFactor(1f, hearth) in 0.15f..0.3f,
        "=${NightGlow.litFactor(1f, hearth)}")
    check("hearth noon off", NightGlow.litFactor(12f, hearth) == 0f)

    // flicker 有界
    var maxDev = 0f
    for (ms in 0L..10000L step 37) {
        val d = abs(NightGlow.flicker(ms, hearth) - 1f)
        if (d > maxDev) maxDev = d
    }
    check("flicker bounded by amp", maxDev <= 0.12f + 1e-6f, "maxDev=$maxDev")

    // 民居登记: 富户双檐灯+窗+灶=4, 赤贫单檐灯+窗=2
    val rich = NightGlow.houseSources(100, 7, 25f, -24f, 0f, 3, 42)
    val poor = NightGlow.houseSources(200, 8, -84f, 17f, 0.4f, 0, 43)
    check("rich house sources=4", rich.size == 4, "=${rich.size}")
    check("poor house sources=2", poor.size == 2, "=${poor.size}")
    val richLantern = rich.first { it.kind == NightGlow.GlowKind.LANTERN }
    // house() 富户: w=10.8, lx=-3.456, lz=4.05, topY-0.56=0.36+3.2-0.86=2.70
    check("rich lantern pos matches house()",
        abs(richLantern.x - (25f - 3.456f)) < 0.01f &&
        abs(richLantern.z - (-24f + 4.05f)) < 0.01f &&
        abs(richLantern.y - 2.70f) < 0.01f,
        "pos=${richLantern.x},${richLantern.y},${richLantern.z}")

    // rank: 预算封顶 + 同户<=2 + 白天全灭 + 叠加守恒
    val village = ArrayList<NightGlow.GlowSource>()
    var id = 0
    for (i in 0 until 12) {
        village += NightGlow.houseSources(id, i, i * 8f - 44f, -24f, 0f, 3, 100 + i)
        id += 4
    }
    val night = NightGlow.rank(village, 0f, -20f, 20f, 8, emptySet(), 1000L)
    check("rank budget cap 8", night.size == 8, "=${night.size}")
    check("rank per-house<=2",
        night.groupBy { it.source.houseId }.values.all { it.size <= 2 })
    check("rank noon empty",
        NightGlow.rank(village, 0f, -20f, 12f, 8, emptySet(), 1000L).isEmpty())
    val solo = NightGlow.rank(listOf(lantern), 0f, 0f, 0f, 4, emptySet(), 0L)
    val crowd = NightGlow.rank(
        (0 until 6).map { NightGlow.GlowSource(it, it * 2f, 3f, 0f, NightGlow.GlowKind.LANTERN) },
        0f, 0f, 0f, 6, emptySet(), 0L)
    check("overlap conservation: crowd total < 6x solo",
        crowd.sumOf { it.intensityCd.toDouble() } <
            6 * solo.first().intensityCd.toDouble(),
        "crowd=${crowd.sumOf { it.intensityCd.toDouble() }} solo=${solo.first().intensityCd}")

    // 发光层 GLB: 夜里有字节且 magic 正确, 白天 null
    val glb = NightGlow.buildGlowGlb(village, 20f)
    check("glow glb night non-null", glb != null && glb.size > 500, "bytes=${glb?.size}")
    check("glow glb magic glTF",
        glb != null && glb[0] == 0x67.toByte() && glb[1] == 0x6C.toByte() &&
        glb[2] == 0x54.toByte() && glb[3] == 0x46.toByte())
    check("glow glb noon null", NightGlow.buildGlowGlb(village, 12f) == null)
    val glb2 = NightGlow.buildGlowGlb(village, 2f)
    check("glow glb 2am smaller than 20h (windows out)",
        glb2 != null && glb != null && glb2.size < glb.size,
        "2am=${glb2?.size} 20h=${glb?.size}")

    println(if (fail == 0) "ALL PASS" else "$fail FAILURES")
    if (fail > 0) kotlin.system.exitProcess(1)
}
