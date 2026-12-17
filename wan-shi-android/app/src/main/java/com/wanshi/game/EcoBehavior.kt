package com.wanshi.game

import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.4.2 生态可见深化：动物个体行为（觅食/饮水/躲避/育幼/歇息/迁徙）
 * 与物候（季节→花期/叶色/落叶/积雪/候鸟/兽毛）。纯逻辑可单测，
 * 渲染层按 behavior 摆头/移位/带幼崽/疾奔，不砍个体数。
 * 行为按个体种子+时间分片确定性轮换；躲避由威胁距离触发
 * （玩家/捕食者靠近），饮水向水源方向移动，育幼的母兽身旁带幼崽。
 */
object EcoBehavior {

    enum class Behavior(val label: String) {
        FORAGE("觅食"), DRINK("饮水"), FLEE("躲避"),
        NURSE("育幼"), REST("歇息"), MIGRATE("迁徙"), SWIM("游弋")
    }

    data class Pose(
        val behavior: Behavior,
        /** 头部下探 0..1（觅食啄食/饮水低头）。 */
        val headDip: Float,
        /** 移动速度倍率（躲避疾奔>迁徙>觅食缓行>歇息0）。 */
        val speedMult: Float,
        /** 是否带幼崽（育幼母兽身旁小个体）。 */
        val withJuvenile: Boolean,
        /** 相对栖息点的偏移（世界单位），渲染层直接加。 */
        val offsetX: Float, val offsetY: Float
    )

    /**
     * 个体当前行为：时间以约14秒为一行为片，种子错相；
     * 威胁距离<1.2u 必躲避（食草/杂食），捕食者不躲人（除非极近）。
     * 春夏育幼概率高，冬季多歇息觅食，候鸟迁徙季飞行。
     */
    fun behaviorAt(
        agent: Ecology.AnimalAgent, tSec: Float, month: Int,
        threatDist: Float = 99f
    ): Behavior {
        val trophic = agent.def.trophic
        if (trophic == Ecology.Trophic.AQUATIC) return Behavior.SWIM
        if (trophic == Ecology.Trophic.AVIAN) return Behavior.MIGRATE
        if (threatDist < 1.2f && trophic != Ecology.Trophic.PREDATOR)
            return Behavior.FLEE
        if (threatDist < 0.45f) return Behavior.FLEE
        val slice = (tSec / 14f).toInt()
        val r = SceneDynamics.hash01(agent.seed + slice * 104729)
        val breeding = month in 3..7
        val adult = agent.ageYears > agent.def.lifespanYears * 0.25f &&
            agent.ageYears < agent.def.lifespanYears * 0.8f
        return when {
            breeding && adult && r < 0.22f -> Behavior.NURSE
            r < 0.30f -> Behavior.DRINK
            r < 0.68f -> Behavior.FORAGE
            r < 0.84f -> Behavior.REST
            else -> Behavior.FORAGE
        }
    }

    fun poseAt(
        agent: Ecology.AnimalAgent, tSec: Float, month: Int,
        threatDist: Float = 99f, waterDirX: Float = 0f, waterDirY: Float = 1f
    ): Pose {
        val b = behaviorAt(agent, tSec, month, threatDist)
        val ph = agent.seed % 17
        return when (b) {
            Behavior.FORAGE -> Pose(b,
                headDip = 0.55f + 0.45f * sin(tSec * 1.7f + ph).coerceAtLeast(0f),
                speedMult = 0.35f, withJuvenile = false,
                offsetX = sin(tSec * 0.14f + ph) * 0.55f,
                offsetY = cos(tSec * 0.11f + ph) * 0.35f)
            Behavior.DRINK -> Pose(b,
                headDip = 0.85f + 0.15f * sin(tSec * 0.9f + ph),
                speedMult = 0.15f, withJuvenile = false,
                offsetX = waterDirX * 0.7f + sin(tSec * 0.1f + ph) * 0.1f,
                offsetY = waterDirY * 0.7f)
            Behavior.FLEE -> Pose(b, headDip = 0f, speedMult = 3.2f,
                withJuvenile = false,
                offsetX = -waterDirX * (0.6f + 0.5f * sin(tSec * 2.2f + ph)),
                offsetY = -waterDirY * 0.5f + cos(tSec * 1.9f + ph) * 0.4f)
            Behavior.NURSE -> Pose(b,
                headDip = 0.4f + 0.3f * sin(tSec * 1.1f + ph).coerceAtLeast(0f),
                speedMult = 0.2f, withJuvenile = true,
                offsetX = sin(tSec * 0.09f + ph) * 0.3f,
                offsetY = cos(tSec * 0.08f + ph) * 0.22f)
            Behavior.REST -> Pose(b, headDip = 0.25f, speedMult = 0f,
                withJuvenile = false, offsetX = 0f, offsetY = 0f)
            Behavior.MIGRATE -> Pose(b, headDip = 0f, speedMult = 2.4f,
                withJuvenile = false,
                offsetX = sin(tSec * 0.22f + ph) * 1.6f,
                offsetY = cos(tSec * 0.17f + ph) * 0.8f)
            Behavior.SWIM -> Pose(b, headDip = 0f, speedMult = 0.8f,
                withJuvenile = false,
                offsetX = sin(tSec * 0.3f + ph) * 0.5f,
                offsetY = cos(tSec * 0.24f + ph) * 0.2f)
        }
    }

    /** 物候：月份→可见季节相（花/叶/雪/候鸟/田色），渲染与文案共用。 */
    data class Phenology(
        val month: Int, val label: String,
        /** 花期强度 0..1（春花点缀树冠）。 */
        val blossom: Float,
        /** 叶色：0嫩绿 1深绿 2金黄 3枯褐/落叶。 */
        val leafStage: Int,
        val leafFall: Float, val snowCover: Float,
        /** 候鸟在场比例。 */
        val migrantRatio: Float,
        /** 田野色相描述。 */
        val fieldLabel: String,
        val animalNote: String
    )

    fun phenology(month: Int): Phenology {
        val m = ((month - 1) % 12 + 12) % 12 + 1
        return when (m) {
            1 -> Phenology(m, "隆冬", 0f, 3, 1f, 0.8f, 0.04f, "雪覆冬麦", "野兽毛厚，少出洞")
            2 -> Phenology(m, "早春", 0.25f, 3, 0.8f, 0.35f, 0.25f, "冻土初融", "兽类开始求偶")
            3 -> Phenology(m, "仲春", 1f, 0, 0.1f, 0f, 0.85f, "春耕播种", "候鸟北归，兽类育幼")
            4 -> Phenology(m, "暮春", 0.7f, 0, 0f, 0f, 1f, "麦苗返青", "幼崽出洞觅食")
            5 -> Phenology(m, "初夏", 0.3f, 1, 0f, 0f, 1f, "稻秧插青", "母兽带崽饮水")
            6 -> Phenology(m, "盛夏", 0.1f, 1, 0f, 0f, 0.9f, "稻田深绿", "兽避暑近水")
            7 -> Phenology(m, "季夏", 0f, 1, 0f, 0f, 0.8f, "荷塘盛放", "幼兽渐壮")
            8 -> Phenology(m, "初秋", 0f, 1, 0.15f, 0f, 0.7f, "稻穗转黄", "兽类贴秋膘")
            9 -> Phenology(m, "仲秋", 0f, 2, 0.45f, 0f, 0.45f, "秋收金黄", "候鸟南迁")
            10 -> Phenology(m, "暮秋", 0f, 2, 0.8f, 0f, 0.2f, "收割后茬地", "兽储食过冬")
            11 -> Phenology(m, "初冬", 0f, 3, 1f, 0.25f, 0.08f, "冬麦出苗", "兽毛换厚")
            else -> Phenology(m, "仲冬", 0f, 3, 1f, 0.65f, 0.04f, "雪野寂静", "兽迹印雪")
        }
    }

    fun summary(state: GameState): String {
        val p = phenology(state.month)
        return "物候·" + p.label + "：" + p.fieldLabel + "，" + p.animalNote +
            "。街边林缘的野兽各有其事——觅食低头、近水饮水、母兽带崽，人近了便躲开。"
    }
}
