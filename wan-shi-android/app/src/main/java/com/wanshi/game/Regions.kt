package com.wanshi.game

/**
 * P4.9 百州区域扩展：在柳溪镇/青河县/临江府/修仙坊市之外扩出
 * 北境边塞、南疆药谷、东海渔港三处可达区域，构成百州框架的
 * 第一批远方州郡。每区有自己的势力、治安、气候、特产与产能，
 * 价格走 P4.4 区域系数、路途走 P4.2 旅行风险、天气走 P4.5
 * 确定性推导（区域气候修正分布）。当地 NPC 的人设框架（性格、
 * 身世、目标）由引擎在此锁定，供 NPC API 组装，模型不得改写。
 */
object Regions {
    const val NORTH = "北境边塞"
    const val SOUTH = "南疆药谷"
    const val EAST = "东海渔港"

    val newRegions = listOf(NORTH, SOUTH, EAST)

    data class RegionDef(
        val name: String,
        val faction: String,
        /** 治安基线 0..100：影响路途风险与盘查（与 townSecurity 叠加取低）。 */
        val security: Int,
        val climate: String,
        val specialties: List<String>,
        /** 产能点 kind（与 SiteCapacity 一致）。 */
        val capacityKinds: List<String>,
        val merchantId: String
    )

    val defs: Map<String, RegionDef> = listOf(
        RegionDef(
            NORTH, "边军都护府", 35, "苦寒多雪",
            listOf("兽皮", "羊毛", "马匹", "铁矿石"),
            listOf("hunt", "mine"), "npc_border_merchant"
        ),
        RegionDef(
            SOUTH, "药谷百草堂", 55, "湿热多雨雾",
            listOf("人参", "灵芝", "何首乌", "常见草药"),
            listOf("herb"), "npc_valley_healer"
        ),
        RegionDef(
            EAST, "渔港商会", 60, "海风多雾",
            listOf("鲜鱼", "鱼干", "珍珠", "食盐"),
            listOf("fish"), "npc_port_merchant"
        )
    ).associateBy { it.name }

    fun isNewRegion(location: String): Boolean = location in defs

    fun defOf(location: String): RegionDef? = defs[location]

    /** 路途风险的区域治安修正：治安越差风险越高，钳制 0..20。 */
    fun securityRiskDelta(location: String): Int {
        val security = defs[location]?.security ?: return 0
        return ((60 - security) / 2).coerceIn(0, 20)
    }

    /** 引擎锁定的人设框架补充：性格、身世。目标在 PersonState.goal。 */
    data class Persona(val personality: String, val background: String)

    val personas: Map<String, Persona> = mapOf(
        "npc_border_merchant" to Persona(
            "豪爽粗粝、重信诺",
            "本名韩铁山，祖上三代在边塞贩皮货马匹，年轻时随军运粮九死一生，如今在边塞开皮货行，认钱更认人。"
        ),
        "npc_border_guard" to Persona(
            "沉默寡言、警惕外人",
            "本名罗铮，边军什长，守烽火台十二年，左眉一道刀疤是夜袭时留下的；家在青河县，三年未归。"
        ),
        "npc_valley_healer" to Persona(
            "温和疏离、惜字如金",
            "本名苏青囊，药谷百草堂传人，师从谷中老药师，辨百草、通药性，最恨拿药材哄抬价钱的人。"
        ),
        "npc_valley_picker" to Persona(
            "机灵好动、嘴甜",
            "本名阿篱，南疆山民之女，自幼随父进山采药，认得谷中每条药径，梦想攒钱去临江府开药铺。"
        ),
        "npc_port_merchant" to Persona(
            "精明圆滑、消息灵通",
            "本名沈潮生，东海渔港商会行首，靠一船鱼干起家，如今掌着港上大半收购行，海上陆上的消息都瞒不过他。"
        ),
        "npc_port_boatman" to Persona(
            "爽朗爱酒、重义气",
            "本名郑大橹，渔港船老大，跑了半辈子海，风浪里救过三船人，港上后生都喊他一声橹叔。"
        )
    )

    fun personaOf(person: PersonState): Persona? = personas[person.id]

    fun summary(state: GameState): String {
        val def = defs[state.location]
            ?: return "百州远方：北境边塞（皮货马匹）、南疆药谷（珍稀药材）、" +
                "东海渔港（渔获珍珠）皆可前往，特产价差需算路途成本。"
        return def.name + "：" + def.faction + "辖地，治安" + def.security +
            "，气候" + def.climate + "；特产" + def.specialties.joinToString("、") + "。"
    }
}
