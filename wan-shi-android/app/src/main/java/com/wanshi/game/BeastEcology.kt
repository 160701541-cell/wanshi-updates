package com.wanshi.game

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 妖兽生态可见化与真结算（施工线22，隔离 stage）。
 *
 * 根因：旧 Beasts 只有群落数字 + 文字指令（猎妖/御兽/炼化），
 * 场景里渲染的只是 Ecology 的普通野兽（野兔/麋鹿/野猪…），
 * 苍狼/赤狐/玄水蛇/金背猿/裂风鹰/玄龟从不在世界里出现，
 * 境界/品阶/属性全是文本；settleDay 与食物、季节、灵压脱钩，
 * 绝迹靠取模凭空迁回 2 只。
 *
 * 本文件补两件可落仓的事，纯逻辑可单测、无新增存档字段：
 * 1) 可见个体 agents()：栖息地兽群按群落规模在领地内生成确定性
 *    个体，体型随物种/境界/品阶/年龄，属性灵光色与强度随境界，
 *    化形境成年个体呈化形，行为随季节/时辰/威胁（巡领地/觅食/
 *    饮水/育幼/威慑/躲避/蛰伏）。渲染层（Filament/IsoScene）
 *    直接消费坐标/体型/灵光/行为，不再只画普通野兽。
 * 2) 真结算 settleHerd()：有效容纳量由食物（forage）与灵压
 *    （矿脉/灵地吸引妖兽，设定原文）共同决定；繁殖有季节，
 *    过盛先扩散迁出并积攒隐患征兆（非随机突发兽潮），
 *    食物不足/严冬有死亡，绝迹仅在栖息地尚可时缓慢迁回。
 */
object BeastEcology {

    enum class Behavior(val label: String) {
        PATROL("巡领地"), FORAGE("觅食"), DRINK("饮水"),
        NURSE("育幼"), THREATEN("威慑"), FLEE("躲避"), HIBERNATE("蛰伏")
    }

    data class BeastAgent(
        val herdId: String, val species: String, val seed: Int,
        val x: Float, val y: Float,
        val ageYears: Float, val scale: Float,
        val realmIndex: Int, val gradeIndex: Int, val element: String,
        /** 兽形 / 化形（化形境成年个体）。 */
        val form: String,
        /** 属性灵光色（ARGB），渲染层作轮廓光/粒子色。 */
        val auraArgb: Long,
        /** 灵光强度 0..1，随境界/品阶，境界默认不可见时只露气势。 */
        val auraIntensity: Float,
        val territoryRadius: Float,
        val behavior: Behavior,
        val headDip: Float, val speedMult: Float, val withJuvenile: Boolean
    )

    /** 物种基础体型（相对人高倍率锚点）与寿命（年）。 */
    private fun baseScale(herdId: String): Float = when (herdId) {
        "fox" -> 0.7f; "snake" -> 0.8f; "ape" -> 1.2f
        "eagle" -> 0.9f; "turtle" -> 1.4f; else -> 1.0f
    }

    private fun lifespanYears(herd: Beasts.HerdDef): Float =
        18f + herd.realmIndex * 55f + herd.gradeIndex * 12f

    fun auraArgb(element: String): Long = when (element) {
        "火" -> 0xFFE4572EL; "水" -> 0xFF3A86FFL; "土" -> 0xFFB08968L
        "风" -> 0xFF7FB069L; "金" -> 0xFFF2C14EL; "木" -> 0xFF4C956CL
        else -> 0xFFADB5BDL
    }

    /** 灵压：灵地/矿脉吸引妖兽（设定原文），季节脉动，0..1。 */
    fun spiritPressureOf(habitat: String, absoluteDay: Long): Float {
        val base = when (habitat) {
            "南疆药谷" -> 0.85f; "东海渔港" -> 0.70f; "山林" -> 0.60f
            "溪边" -> 0.50f; "北境边塞" -> 0.45f; else -> 0.30f
        }
        val pulse = 0.12f * sin(absoluteDay / 360f * 6.283f)
        return (base + pulse).coerceIn(0f, 1f)
    }

    /**
     * 有效容纳量：名义容纳量 × 食物 × 灵压。
     * 食物枯竭时容纳量塌陷（兽群扩散/饿死），灵压高处聚兽。
     */
    fun effectiveCapacity(
        herd: Beasts.HerdDef, forage: Float, spiritPressure: Float
    ): Int {
        val f = forage.coerceIn(0f, 1f)
        val s = spiritPressure.coerceIn(0f, 1f)
        val factor = (0.35f + f * 0.85f) * (0.75f + s * 0.55f)
        return max(2, (herd.capacity * factor).toInt())
    }

    fun behaviorAt(
        herd: Beasts.HerdDef, seed: Int, ageYears: Float,
        month: Int, hour: Int, tSec: Float, threatDist: Float = 99f
    ): Behavior {
        val adult = ageYears > lifespanYears(herd) * 0.22f
        // 强者不躲人：凝丹以上近身威慑，弱兽才躲避（境界差可见）。
        if (threatDist < 1.1f) {
            return if (herd.realmIndex >= 2 && adult) Behavior.THREATEN
            else Behavior.FLEE
        }
        if (month in 11..12 || month == 1) {
            // 蛇/龟严冬蛰伏，其余多巡领地觅食。
            if (herd.id == "snake" || herd.id == "turtle") {
                val r0 = SceneDynamics.hash01(seed + (tSec / 20f).toInt() * 7919)
                if (r0 < 0.75f) return Behavior.HIBERNATE
            }
        }
        val slice = (tSec / 16f).toInt()
        val r = SceneDynamics.hash01(seed + slice * 104729)
        val breeding = month in 3..7
        val nightHunter = herd.id == "wolf" || herd.id == "fox" ||
            herd.id == "snake"
        val activeHour = if (nightHunter) hour >= 18 || hour < 5
        else hour in 5..19
        return when {
            breeding && adult && r < 0.20f -> Behavior.NURSE
            !activeHour && r < 0.45f -> Behavior.PATROL
            r < 0.42f -> Behavior.FORAGE
            r < 0.58f -> Behavior.DRINK
            else -> Behavior.PATROL
        }
    }

    /**
     * 当前地点可见妖兽个体。群落越大在场越多（封顶防批数爆炸），
     * 绝迹/非栖息地为零——猎到绝迹就真的看不见，不凭空刷怪。
     * 同 (种子,地点,日期) 必同批个体，逐年换代。
     */
    fun agents(
        state: GameState, worldSeed: Int,
        tSec: Float = 0f, threatDist: Float = 99f, maxAgents: Int = 10
    ): List<BeastAgent> {
        Beasts.ensure(state)
        val day = Relationships.absoluteDay(state)
        val out = mutableListOf<BeastAgent>()
        for (herd in Beasts.HERDS) {
            if (herd.habitat != state.location) continue
            val pop = Beasts.population(state, herd)
            if (pop <= 0) continue
            val want = min(4, max(1, pop / 10))
            // 领地中心：栖息地内确定性落点，避开场景正中聚落。
            val cSeed = worldSeed xor herd.id.hashCode() * 131
            fun ch(k: Int) = SceneDynamics.hash01(cSeed + k * 8191)
            val cx = 3f + ch(1) * 12f
            val cy = if (ch(2) < 0.5f) 2f + ch(3) * 3.5f
            else 12.5f + ch(3) * 3.5f
            val territory = 1.6f + herd.realmIndex * 0.55f +
                min(1.2f, pop / herd.capacity.toFloat())
            var placed = 0
            var tries = 0
            while (placed < want && tries < 24 && out.size < maxAgents) {
                val seed = cSeed + tries * 104729 + (day / 360).toInt() * 17
                fun h(k: Int) = SceneDynamics.hash01(seed + k * 31337)
                tries++
                val ang = h(1) * 6.283f
                val rad = territory * (0.25f + h(2) * 0.75f)
                val x = (cx + cos(ang) * rad).coerceIn(0.6f, 17.4f)
                val y = (cy + sin(ang) * rad).coerceIn(0.6f, 17.4f)
                val life = lifespanYears(herd)
                val age = life * (0.06f + h(3) * 0.88f)
                val growth = 1f - exp(-age / max(1f, life * 0.20f))
                val oldShrink = if (age > life * 0.88f) 0.92f else 1f
                val scale = (baseScale(herd.id) *
                    (1f + herd.realmIndex * 0.18f) *
                    (1f + herd.gradeIndex * 0.06f) *
                    (0.35f + growth * 0.65f) * oldShrink)
                    .coerceIn(0.25f, 2.4f)
                val behavior = behaviorAt(
                    herd, seed, age, state.month, state.hour, tSec, threatDist
                )
                val form = if (herd.realmIndex >= 3 &&
                    age > life * 0.30f && h(4) < 0.6f) "化形" else "兽形"
                out += BeastAgent(
                    herdId = herd.id, species = herd.species, seed = seed,
                    x = x, y = y, ageYears = age, scale = scale,
                    realmIndex = herd.realmIndex, gradeIndex = herd.gradeIndex,
                    element = herd.element, form = form,
                    auraArgb = auraArgb(herd.element),
                    auraIntensity = (0.15f + herd.realmIndex * 0.16f +
                        herd.gradeIndex * 0.05f).coerceIn(0f, 1f),
                    territoryRadius = territory, behavior = behavior,
                    headDip = when (behavior) {
                        Behavior.DRINK -> 0.9f; Behavior.FORAGE -> 0.65f
                        Behavior.NURSE -> 0.45f; Behavior.HIBERNATE -> 0.3f
                        else -> 0f
                    },
                    speedMult = when (behavior) {
                        Behavior.FLEE -> 3.4f; Behavior.PATROL -> 1.1f
                        Behavior.FORAGE -> 0.4f; Behavior.DRINK -> 0.15f
                        Behavior.NURSE -> 0.25f; else -> 0f
                    },
                    withJuvenile = behavior == Behavior.NURSE
                )
                placed++
            }
        }
        return out
    }

    data class SettleResult(
        val nextPop: Int, val births: Int, val deaths: Int,
        val dispersed: Int, val hazardDelta: Int, val note: String
    )

    /**
     * 单群落每日真结算（确定性）。繁殖季节+食物足则快，
     * 过盛扩散迁出并积攒隐患（征兆先行，非随机突发），
     * 食物塌陷/严冬死亡，绝迹仅栖息地尚可时缓慢迁回。
     */
    fun settleHerd(
        herd: Beasts.HerdDef, pop: Int, daySeed: Int, month: Int,
        forage: Float, spiritPressure: Float
    ): SettleResult {
        val cap = effectiveCapacity(herd, forage, spiritPressure)
        val cur = pop.coerceIn(0, herd.capacity)
        fun h(k: Int) = SceneDynamics.hash01(
            daySeed + herd.id.hashCode() * 31 + k * 8191
        )
        if (cur == 0) {
            // 绝迹迁回：栖息地食物尚可才有邻近种群渗入，缓慢且少。
            val canReturn = forage > 0.35f && spiritPressure > 0.35f
            return if (canReturn && h(1) < 0.012f) {
                SettleResult(2, 0, 0, 0, 0,
                    "生态·" + herd.species + "自远山迁回" + herd.habitat +
                        "，群落初复。")
            } else SettleResult(0, 0, 0, 0, 0, "")
        }
        var next = cur
        var births = 0
        var deaths = 0
        var dispersed = 0
        var hazard = 0
        // 繁殖：春夏育幼季间隔短，严冬近乎停滞；食物足间隔再缩。
        val breeding = month in 3..7
        val winter = month in 11..12 || month == 1
        if (cur < cap) {
            val interval = when {
                winter -> 21
                breeding && forage > 0.55f -> 6
                breeding -> 8
                forage > 0.55f -> 9
                else -> 13
            }
            if ((daySeed + herd.id.length * 7) % interval == 0) {
                births = 1
                next += 1
            }
        }
        // 死亡：食物塌陷或严冬低食物，弱群先减（不灭绝式清零）。
        val starving = forage < 0.22f || (winter && forage < 0.34f)
        if (starving && cur > 3 && h(2) < 0.06f) {
            deaths = 1
            next -= 1
        }
        // 过盛扩散：超有效容纳量部分迁出找新领地，积攒密林隐患。
        if (next > cap) {
            dispersed = min(next - cap, max(1, (next - cap + 9) / 10))
            next -= dispersed
            if (herd.habitat == "山林" || herd.habitat == "溪边") {
                hazard = 1
            }
        } else if (next > cap * 3 / 4 &&
            (herd.habitat == "山林" || herd.habitat == "溪边") &&
            daySeed % 12 == 0) {
            hazard = 1
        }
        val note = if (dispersed > 0 && h(3) < 0.25f) {
            "生态·" + herd.species + "群落过盛，数头离群扩散，" +
                herd.habitat + "周边兽迹渐密（隐患征兆）。"
        } else ""
        return SettleResult(
            next.coerceIn(0, herd.capacity), births, deaths,
            dispersed, hazard, note
        )
    }

    /** 隐患征兆文案：可观察先兆，玩家可猎妖压制，非随机突发。 */
    fun omen(state: GameState): String {
        Beasts.ensure(state)
        val risky = Beasts.HERDS.filter { herd ->
            val pop = Beasts.population(state, herd)
            pop > herd.capacity * 3 / 4
        }
        val sparse = Beasts.HERDS.filter { herd ->
            val pop = Beasts.population(state, herd)
            pop in 1 until max(2, herd.capacity / 4)
        }
        val parts = mutableListOf<String>()
        if (risky.isNotEmpty()) {
            parts += risky.joinToString("、") { it.species } +
                "群落过盛，兽迹向人烟处扩散，猎妖可压隐患"
        }
        if (sparse.isNotEmpty()) {
            parts += sparse.joinToString("、") { it.species } +
                "稀疏凋零，再猎恐绝迹伤妖族关系"
        }
        return if (parts.isEmpty()) "兽群安稳，无异动征兆。"
        else parts.joinToString("；") + "。"
    }
}
