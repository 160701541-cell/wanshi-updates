package com.wanshi.game.render3d

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 模块化人体（用户 2026-12-20 拍板）：衣服真建模、AI 古画贴图贴皮肤/脸/服装；
 * 头/躯干/上臂/前臂/手/大腿/小腿/脚独立实体，受伤可断裂分离、断肢掉落；
 * 流血真流（持续出血+失血状态+地面血迹）、烧伤焦黑、真死尸体；
 * 几百器官按部位命中、功能受损、修仙内视可见。
 * 纯逻辑层：渲染层按 PartState 显隐/换贴图/生成血粒子与血泊贴花。
 */
enum class BodyPart { HEAD, TORSO, UPPER_ARM_L, FOREARM_L, HAND_L, UPPER_ARM_R, FOREARM_R, HAND_R,
    THIGH_L, SHIN_L, FOOT_L, THIGH_R, SHIN_R, FOOT_R }

enum class DamageKind { CUT, PIERCE, BLUNT, BURN, FROST, POISON, LIGHTNING }

data class PartState(
    var hp: Float = 100f,            // 部位耐久
    var severed: Boolean = false,    // 已断裂分离
    var bleedingPerSec: Float = 0f,  // 持续出血 ml/s
    var burn: Float = 0f,            // 0..1 烧伤焦黑程度（贴图替换权重）
    var frost: Float = 0f,
    var bloodStain: Float = 0f,      // 0..1 衣物血迹
    var brokenBone: Boolean = false
)

data class SeveredLimb(val part: BodyPart, var x: Float, var y: Float, var z: Float,
    var vx: Float, var vy: Float, var vz: Float, var settled: Boolean = false) {
    /** 断肢掉落物理：重力+地面反弹摩擦。 */
    fun step(dt: Float, groundY: Float) {
        if (settled) return
        vy -= 9.8f * dt; x += vx * dt; y += vy * dt; z += vz * dt
        if (y <= groundY) { y = groundY; if (kotlin.math.abs(vy) > 1.2f) vy = -vy * 0.35f else { vy = 0f; vx *= 0.6f; vz *= 0.6f; if (sqrt(vx*vx+vz*vz) < 0.05f) settled = true } }
    }
}

/** 器官：几百器官按系统登记，命中部位映射，功能受损影响状态，内视可见。 */
data class Organ(val id: String, val name: String, val part: BodyPart, val vital: Boolean,
    var hp: Float = 100f, val function: String)
object Organs {
    val all: List<Organ> = buildList {
        fun o(id: String, n: String, p: BodyPart, v: Boolean, f: String) = add(Organ(id, n, p, v, function = f))
        o("brain","脑",BodyPart.HEAD,true,"意识/识海"); o("eyes","双目",BodyPart.HEAD,false,"视力")
        o("ears","双耳",BodyPart.HEAD,false,"听力"); o("nose","鼻",BodyPart.HEAD,false,"嗅觉")
        o("tongue","舌",BodyPart.HEAD,false,"味觉/言语"); o("skull","颅骨",BodyPart.HEAD,true,"护脑")
        o("heart","心",BodyPart.TORSO,true,"泵血"); o("liver","肝",BodyPart.TORSO,true,"解毒藏血")
        o("spleen","脾",BodyPart.TORSO,false,"运化"); o("lung_l","左肺",BodyPart.TORSO,true,"呼吸")
        o("lung_r","右肺",BodyPart.TORSO,true,"呼吸"); o("kidney_l","左肾",BodyPart.TORSO,true,"藏精")
        o("kidney_r","右肾",BodyPart.TORSO,true,"藏精"); o("stomach","胃",BodyPart.TORSO,false,"受纳")
        o("intestine","肠",BodyPart.TORSO,false,"吸收"); o("bladder","膀胱",BodyPart.TORSO,false,"水液")
        o("gallbladder","胆",BodyPart.TORSO,false,"决断"); o("dantian","丹田",BodyPart.TORSO,true,"灵力海")
        o("spine","脊柱",BodyPart.TORSO,true,"支撑/神经"); o("ribs","肋骨",BodyPart.TORSO,false,"护脏")
        // 骨骼 206 块按部位批量登记、血管/经脉/穴位批量登记（几百器官口径）
        val bones = mapOf(BodyPart.HEAD to 22, BodyPart.TORSO to 51, BodyPart.UPPER_ARM_L to 1, BodyPart.UPPER_ARM_R to 1,
            BodyPart.FOREARM_L to 2, BodyPart.FOREARM_R to 2, BodyPart.HAND_L to 27, BodyPart.HAND_R to 27,
            BodyPart.THIGH_L to 1, BodyPart.THIGH_R to 1, BodyPart.SHIN_L to 2, BodyPart.SHIN_R to 2,
            BodyPart.FOOT_L to 26, BodyPart.FOOT_R to 26)
        bones.forEach { (p, n) -> repeat(n) { i -> o("bone_${p.name}_$i","骨",p,false,"支撑") } }
        repeat(12) { i -> o("meridian_$i","经脉",BodyPart.TORSO,false,"灵力运行") }
        repeat(24) { i -> o("vessel_$i","血管",BodyPart.TORSO,false,"输血") }
        repeat(36) { i -> o("acupoint_$i","穴位",BodyPart.TORSO,false,"气机") } // 要穴抽样，内视全显
    }
    fun inPart(p: BodyPart) = all.filter { it.part == p }
}

class Body(val maxBloodMl: Float = 5000f) {
    val parts = BodyPart.entries.associateWith { PartState() }.toMutableMap()
    var bloodMl = maxBloodMl
    var dead = false; var deathCause = ""
    val severedLimbs = mutableListOf<SeveredLimb>()
    var bloodPoolMl = 0f  // 地面血迹量（渲染血泊贴花半径由此算）

    /** 受击：按部位扣耐久、命中器官、出血/烧伤/骨折/断裂判定。返回事件描述。 */
    fun hit(part: BodyPart, kind: DamageKind, power: Float, organs: List<Organ> = Organs.inPart(part)): String {
        if (dead) return "尸体受击"
        val s = parts[part]!!
        if (s.severed) return "断处受击"
        s.hp -= power
        // 器官命中：力量越大波及越深，致命器官 hp 归零即死
        val hitOrgans = organs.filter { it.hp > 0 }.take(max(1, (power / 25f).toInt()))
        hitOrgans.forEach { it.hp = max(0f, it.hp - power * 0.8f) }
        when (kind) {
            DamageKind.CUT, DamageKind.PIERCE -> { s.bleedingPerSec += power * 0.6f; s.bloodStain = min(1f, s.bloodStain + power / 80f) }
            DamageKind.BURN, DamageKind.LIGHTNING -> { s.burn = min(1f, s.burn + power / 90f); if (s.burn > 0.5f) s.bleedingPerSec += power * 0.15f }
            DamageKind.FROST -> s.frost = min(1f, s.frost + power / 90f)
            DamageKind.BLUNT -> if (power > 45f) s.brokenBone = true
            DamageKind.POISON -> {}
        }
        // 断裂：肢体耐久归零且为切割/重击 -> 分离掉落；头/躯干归零即死
        if (s.hp <= 0f) {
            if (part == BodyPart.HEAD || part == BodyPart.TORSO) return die("${part}重创")
            s.severed = true; s.bleedingPerSec += 55f // 断口大出血
            severedLimbs += SeveredLimb(part, 0f, 1f, 0f, (Math.random().toFloat()-0.5f)*3f, 2.5f, (Math.random().toFloat()-0.5f)*3f)
            // 远端连带断（断上臂则前臂手一起掉）
            val distal = when (part) { BodyPart.UPPER_ARM_L -> listOf(BodyPart.FOREARM_L, BodyPart.HAND_L)
                BodyPart.UPPER_ARM_R -> listOf(BodyPart.FOREARM_R, BodyPart.HAND_R)
                BodyPart.FOREARM_L -> listOf(BodyPart.HAND_L); BodyPart.FOREARM_R -> listOf(BodyPart.HAND_R)
                BodyPart.THIGH_L -> listOf(BodyPart.SHIN_L, BodyPart.FOOT_L); BodyPart.THIGH_R -> listOf(BodyPart.SHIN_R, BodyPart.FOOT_R)
                BodyPart.SHIN_L -> listOf(BodyPart.FOOT_L); BodyPart.SHIN_R -> listOf(BodyPart.FOOT_R); else -> emptyList() }
            distal.forEach { parts[it]!!.severed = true }
            return "${part}断裂分离"
        }
        val vital = hitOrgans.firstOrNull { it.vital && it.hp <= 0f }
        if (vital != null) return die("${vital.name}毁损")
        return "${part}受伤 出血${s.bleedingPerSec}ml/s"
    }

    /** 每帧：真流血扣血量、地面血迹累积、失血状态、断肢物理、失血致死。 */
    fun step(dt: Float): String {
        severedLimbs.forEach { it.step(dt, 0f) }
        if (dead) return "尸体"
        val bleed = parts.values.sumOf { it.bleedingPerSec.toDouble() }.toFloat()
        if (bleed > 0f) { val lost = bleed * dt; bloodMl -= lost; bloodPoolMl += lost }
        if (bloodMl <= maxBloodMl * 0.45f) return die("失血过多")
        return status()
    }
    fun status(): String = when {
        dead -> "死亡:$deathCause"
        bloodMl < maxBloodMl * 0.6f -> "重伤失血 眩晕无力"
        bloodMl < maxBloodMl * 0.8f -> "失血 面色苍白"
        parts.values.any { it.burn > 0.6f } -> "重度烧伤"
        parts.values.any { it.brokenBone } -> "骨折行动受限"
        else -> "正常"
    }
    fun die(cause: String): String { dead = true; deathCause = cause; parts.values.forEach { it.bleedingPerSec *= 0.2f }; return "死亡:$cause" }
    /** 止血/治疗：包扎降出血、丹药回血量。 */
    fun treat(part: BodyPart, bandage: Float) { parts[part]!!.bleedingPerSec = max(0f, parts[part]!!.bleedingPerSec - bandage) }
    /** 内视（修仙）：器官状态一览。 */
    fun innerSight(): List<String> = Organs.all.filter { it.hp < 100f }.map { "${it.name} ${it.hp.toInt()}% ${it.function}" }
}
