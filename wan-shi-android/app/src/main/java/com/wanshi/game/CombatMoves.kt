package com.wanshi.game

/** T06 招式目录接线 (combat-land-1222): 66招进主线结算。
 * 拳掌/刀法/剑法/枪法/身法/防御/内功/五行法术各8 + 兽类1 + 军伍1。
 * 门槛真校验: 武器/体力/修为(martialPower+cultivation)/距离;
 * 结算真生效: 伤害/命中/护持/治疗/控制进 Combat.resolveFight 与 npcAttack 同一套。 */
object CombatMoves {
    enum class Kind { STRIKE, STEP, GUARD, HEAL, CONTROL }
    data class Move(
        val id: String, val name: String, val category: String, val kind: Kind,
        val staminaCost: Int, val minRange: Int, val maxRange: Int,
        val minPower: Int, val weapons: Set<String>,
        val damageBonus: Int, val hitBonus: Int, val guardBonus: Int,
        val heal: Int, val controlChance: Int, val note: String
    )
    private fun m(id:String,name:String,cat:String,kind:Kind,stam:Int,minR:Int,maxR:Int,
        power:Int,weapons:String,dmg:Int,hit:Int,guard:Int,heal:Int,ctrl:Int,note:String="") =
        Move(id,name,cat,kind,stam,minR,maxR,power,
            if (weapons.isEmpty()) emptySet() else weapons.split("|").toSet(),
            dmg,hit,guard,heal,ctrl,note)
    val all: List<Move> = listOf(
        m("FIST1","直拳","拳掌",Kind.STRIKE,2,1,1,0,"",0,0,0,0,0,"普通拳"),
        m("FIST2","冲拳","拳掌",Kind.STRIKE,3,1,1,0,"",2,1,0,0,0,""),
        m("FIST3","劈掌","拳掌",Kind.STRIKE,4,1,1,20,"",4,2,0,0,0,""),
        m("FIST4","推掌","拳掌",Kind.STRIKE,5,1,1,60,"",6,3,0,0,0,""),
        m("FIST5","擒拿手","拳掌",Kind.CONTROL,6,1,1,150,"",0,0,0,0,45,""),
        m("FIST6","铁砂掌","拳掌",Kind.STRIKE,7,1,1,350,"",10,5,0,0,0,""),
        m("FIST7","崩拳","拳掌",Kind.STRIKE,8,1,1,800,"",12,6,0,0,0,""),
        m("FIST8","排云掌","拳掌",Kind.STRIKE,9,1,1,1800,"",14,7,0,0,0,""),
        m("BLADE1","劈柴刀法","刀法",Kind.STRIKE,2,1,1,0,"柴刀|短刀",0,0,0,0,0,""),
        m("BLADE2","横斩","刀法",Kind.STRIKE,3,1,1,0,"柴刀|短刀",2,1,0,0,0,""),
        m("BLADE3","撩刀","刀法",Kind.STRIKE,4,1,1,20,"柴刀|短刀",4,2,0,0,0,""),
        m("BLADE4","快刀连斩","刀法",Kind.STRIKE,5,1,1,60,"柴刀|短刀",6,3,0,0,0,""),
        m("BLADE5","破风刀","刀法",Kind.STRIKE,6,1,1,150,"柴刀|短刀",8,4,0,0,0,""),
        m("BLADE6","滚刀式","刀法",Kind.STRIKE,7,1,1,350,"柴刀|短刀",10,5,0,0,0,""),
        m("BLADE7","断岳刀","刀法",Kind.STRIKE,8,1,1,800,"柴刀|短刀",12,6,0,0,0,""),
        m("BLADE8","夜战八方","刀法",Kind.STRIKE,9,1,1,1800,"柴刀|短刀",14,7,0,0,0,""),
        m("SWORD1","刺剑","剑法",Kind.STRIKE,2,1,1,0,"铁剑|下品飞剑|青锋灵剑",0,0,0,0,0,""),
        m("SWORD2","挑剑","剑法",Kind.STRIKE,3,1,1,0,"铁剑|下品飞剑|青锋灵剑",2,1,0,0,0,""),
        m("SWORD3","回风剑","剑法",Kind.STRIKE,4,1,1,20,"铁剑|下品飞剑|青锋灵剑",4,2,0,0,0,""),
        m("SWORD4","连环三剑","剑法",Kind.STRIKE,5,1,1,60,"铁剑|下品飞剑|青锋灵剑",6,3,0,0,0,""),
        m("SWORD5","破甲剑","剑法",Kind.STRIKE,6,1,1,150,"铁剑|下品飞剑|青锋灵剑",8,4,0,0,0,""),
        m("SWORD6","御剑式","剑法",Kind.STRIKE,7,1,1,350,"铁剑|下品飞剑|青锋灵剑",10,5,0,0,0,""),
        m("SWORD7","青锋斩","剑法",Kind.STRIKE,8,1,1,800,"铁剑|下品飞剑|青锋灵剑",12,6,0,0,0,""),
        m("SWORD8","万剑归宗式","剑法",Kind.STRIKE,9,1,1,1800,"铁剑|下品飞剑|青锋灵剑",14,7,0,0,0,""),
        m("SPEAR1","扎枪","枪法",Kind.STRIKE,2,1,2,0,"长枪",0,0,0,0,0,""),
        m("SPEAR2","拦拿枪","枪法",Kind.STRIKE,3,1,2,0,"长枪",2,1,0,0,0,""),
        m("SPEAR3","回马枪","枪法",Kind.STRIKE,4,1,2,20,"长枪",4,2,0,0,0,""),
        m("SPEAR4","梨花枪","枪法",Kind.STRIKE,5,1,2,60,"长枪",6,3,0,0,0,""),
        m("SPEAR5","锁喉枪","枪法",Kind.STRIKE,6,1,2,150,"长枪",8,4,0,0,0,""),
        m("SPEAR6","暴雨梨花","枪法",Kind.STRIKE,7,1,2,350,"长枪",10,5,0,0,0,""),
        m("SPEAR7","破阵枪","枪法",Kind.STRIKE,8,1,2,800,"长枪",12,6,0,0,0,""),
        m("SPEAR8","龙胆枪","枪法",Kind.STRIKE,9,1,2,1800,"长枪",14,7,0,0,0,""),
        m("STEP1","侧闪","身法",Kind.STEP,2,1,1,0,"",0,0,2,0,0,""),
        m("STEP2","疾退","身法",Kind.STEP,3,1,1,0,"",0,0,4,0,0,""),
        m("STEP3","游身步","身法",Kind.STEP,4,1,1,20,"",0,0,6,0,0,""),
        m("STEP4","燕子抄水","身法",Kind.STEP,5,1,1,60,"",0,0,8,0,0,""),
        m("STEP5","幻影步","身法",Kind.STEP,6,1,1,150,"",0,0,10,0,0,""),
        m("STEP6","踏雪无痕","身法",Kind.STEP,7,1,1,350,"",0,0,12,0,0,""),
        m("STEP7","缩地步","身法",Kind.STEP,8,1,1,800,"",0,0,14,0,0,""),
        m("STEP8","凌波微步式","身法",Kind.STEP,9,1,1,1800,"",0,0,16,0,0,""),
        m("GUARD1","格挡","防御",Kind.GUARD,2,1,1,0,"",0,0,2,0,0,""),
        m("GUARD2","卸力","防御",Kind.GUARD,3,1,1,0,"",0,0,4,0,0,""),
        m("GUARD3","铁布衫式","防御",Kind.GUARD,4,1,1,20,"",0,0,6,0,0,""),
        m("GUARD4","护体罡气","防御",Kind.GUARD,5,1,1,60,"",0,0,8,0,0,""),
        m("GUARD5","金钟罩式","防御",Kind.GUARD,6,1,1,150,"",0,0,10,0,0,""),
        m("GUARD6","反震式","防御",Kind.GUARD,7,1,1,350,"",0,0,12,0,0,""),
        m("GUARD7","不坏金身式","防御",Kind.GUARD,8,1,1,800,"",0,0,14,0,0,""),
        m("GUARD8","玄武护体","防御",Kind.GUARD,9,1,1,1800,"",0,0,16,0,0,""),
        m("INNER1","运气疗伤","内功",Kind.HEAL,2,1,1,0,"",0,0,0,4,0,""),
        m("INNER2","吐纳回气","内功",Kind.HEAL,3,1,1,0,"",0,0,0,7,0,""),
        m("INNER3","真气护脉","内功",Kind.HEAL,4,1,1,20,"",0,0,0,10,0,""),
        m("INNER4","内力震荡","内功",Kind.HEAL,5,1,1,60,"",0,0,0,13,0,""),
        m("INNER5","疗伤圣手式","内功",Kind.HEAL,6,1,1,150,"",0,0,0,16,0,""),
        m("INNER6","洗髓式","内功",Kind.HEAL,7,1,1,350,"",0,0,0,19,0,""),
        m("INNER7","先天真气","内功",Kind.HEAL,8,1,1,800,"",0,0,0,22,0,""),
        m("INNER8","九阳护体式","内功",Kind.HEAL,9,1,1,1800,"",0,0,0,25,0,""),
        m("ELEMENT1","火球术","五行法术",Kind.STRIKE,2,1,3,50,"",0,0,0,0,0,"修士火法"),
        m("ELEMENT2","水箭术","五行法术",Kind.STRIKE,3,1,3,80,"",2,1,0,0,0,""),
        m("ELEMENT3","土墙术","五行法术",Kind.CONTROL,4,1,3,120,"",0,0,0,0,35,""),
        m("ELEMENT4","金刃术","五行法术",Kind.STRIKE,5,1,3,200,"",6,3,0,0,0,""),
        m("ELEMENT5","藤蔓缠绕","五行法术",Kind.CONTROL,6,1,3,350,"",0,0,0,0,45,""),
        m("ELEMENT6","烈焰掌","五行法术",Kind.STRIKE,7,1,3,600,"",10,5,0,0,0,""),
        m("ELEMENT7","寒冰刺","五行法术",Kind.STRIKE,8,1,3,1000,"",12,6,0,0,0,""),
        m("ELEMENT8","雷击术","五行法术",Kind.STRIKE,9,1,3,1800,"",14,7,0,0,0,""),
        m("BEAST1","野兽爪击","兽类",Kind.STRIKE,3,1,1,0,"",4,5,0,0,0,"NPC:野兽"),
        m("ARMY1","守卫打击","军伍",Kind.STRIKE,4,1,1,0,"",5,5,2,0,10,"NPC:守卫"),
    )
    init { require(all.size == 66 && all.map { it.id }.distinct().size == 66) }
    fun byId(id: String): Move? = all.firstOrNull { it.id == id }
    /** 输入含招式名(或别名)即选招; 强攻/游斗映射默认招。 */
    fun parse(input: String): Move? =
        all.firstOrNull { input.contains(it.name) || (it.note.isNotEmpty() && !it.note.startsWith("NPC") && input.contains(it.note)) }
    fun powerOf(state: GameState): Int = state.martialPower + state.cultivation
    /** 门槛拒绝原因, null=可用。先校验后扣费, 拒绝不扣体力。 */
    fun rejection(state: GameState, move: Move, weapon: String, distance: Int): String? = when {
        move.weapons.isNotEmpty() && weapon !in move.weapons ->
            "「" + move.name + "」需武器" + move.weapons.joinToString("/") + "，你现持" + weapon + "，使不出来。"
        powerOf(state) < move.minPower ->
            "「" + move.name + "」修为门槛" + move.minPower + "，你现有" + powerOf(state) + "，火候未到。"
        state.stamina < move.staminaCost + Combat.MIN_STAMINA ->
            "体力不足以使「" + move.name + "」（需" + move.staminaCost + "，现有" + state.stamina + "）。"
        distance !in move.minRange..move.maxRange ->
            "距离" + distance + "不在「" + move.name + "」范围" + move.minRange + "-" + move.maxRange + "内。"
        else -> null
    }
    fun available(state: GameState, weapon: String): List<Move> =
        all.filter { it.category != "兽类" && it.category != "军伍" &&
            rejection(state, it, weapon, it.minRange) == null }
    /** 无指定招式时按武器选已解锁的最高阶攻击招, 保证技能栏/普攻同源。 */
    fun defaultFor(state: GameState, weapon: String): Move =
        available(state, weapon).filter { it.kind == Kind.STRIKE }
            .maxByOrNull { it.minPower } ?: byId("FIST1")!!
    /** NPC 与玩家同一套招式结算 (规则对称)。 */
    fun npcMove(occupation: String): Move = when (occupation) {
        "猎户" -> byId("BLADE3")!!
        "修士", "修士商贩" -> byId("ELEMENT1")!!
        "工匠" -> byId("FIST3")!!
        else -> byId("FIST1")!!
    }
    fun foeMove(foe: Combat.Foe): Move =
        if (foe == Combat.Foe.BEAST) byId("BEAST1")!! else byId("ARMY1")!!
}

