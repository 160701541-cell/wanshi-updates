package com.wanshi.game.core

/**
 * 系统注册表：所有玩法系统的固定登记处（架构治理第一批）。
 *
 * 新系统接入规范见 docs/development/ARCHITECTURE.md：
 * 在 systems/ 建纯逻辑文件后，必须在此注册一条，引擎与界面
 * 按分类读取，不再靠硬编码散落引用。注册表只存元数据，
 * 不持有状态、不做结算，结算仍归引擎统一入口。
 */
object SystemRegistry {

    enum class Category(val label: String) {
        CULTIVATION("修行"),
        COMBAT("战斗"),
        WORLD("世界"),
        SOCIETY("社会"),
        LIFE("人生"),
        DIALOGUE("对话"),
        EXTERNAL("外部接口")
    }

    data class Entry(
        val id: String,
        val name: String,
        val category: Category,
        val summary: String
    )

    private val entries = mutableListOf<Entry>()

    fun register(entry: Entry) {
        require(entry.id.isNotBlank()) { "系统 id 不能为空" }
        require(entries.none { it.id == entry.id }) { "系统 id 重复: ${entry.id}" }
        entries += entry
    }

    fun all(): List<Entry> = entries.toList()

    fun byCategory(category: Category): List<Entry> =
        entries.filter { it.category == category }

    fun find(id: String): Entry? = entries.firstOrNull { it.id == id }

    /** 内置系统清单：存量系统在此统一登记，新系统追加到对应分类。 */
    fun registerBuiltIns() {
        if (entries.isNotEmpty()) return
        // 修行
        register(Entry("cultivation", "修炼境界", Category.CULTIVATION, "十二层境界、突破、闭关"))
        register(Entry("martial", "武道体修", Category.CULTIVATION, "武道与体修双线、寿元映射"))
        register(Entry("techniques", "功法旁门", Category.CULTIVATION, "功法实体与十四旁门"))
        register(Entry("alchemy", "丹药法宝", Category.CULTIVATION, "炼丹、丹毒、法宝谱系"))
        register(Entry("paths", "多道修行", Category.CULTIVATION, "正/魔/鬼/妖/冥五道与机缘"))
        register(Entry("sect", "宗门师承", Category.CULTIVATION, "拜师、宗门任务、五门派"))
        // 战斗
        register(Entry("combat", "个人战斗", Category.COMBAT, "自走棋自动结算"))
        register(Entry("war", "军团国战", Category.COMBAT, "布阵、粮草、战争潜力"))
        register(Entry("ambush", "偷袭俘虏", Category.COMBAT, "路途偷袭与 NPC 处置"))
        register(Entry("stealth", "潜行", Category.COMBAT, "潜入与暴露"))
        // 世界
        register(Entry("world-clock", "世界时钟", Category.WORLD, "双轨时间、节令集市"))
        register(Entry("travel", "旅行区域", Category.WORLD, "九区域路线与路途风险"))
        register(Entry("seasons-weather", "季节天气", Category.WORLD, "四季、节庆、天气产能"))
        register(Entry("beasts", "妖兽生态", Category.WORLD, "兽群、猎妖、御兽、妖族"))
        register(Entry("secret-realms", "秘境", Category.WORLD, "六秘境周期开启与争夺"))
        register(Entry("jianghu", "世俗江湖", Category.WORLD, "武林门派、宗教、极端事件隐患"))
        // 社会
        register(Entry("economy", "市场经济", Category.SOCIETY, "供需定价、钱庄、田产、盐铁"))
        register(Entry("diplomacy", "势力外交", Category.SOCIETY, "关系矩阵、宣战、使节"))
        register(Entry("factions", "势力生灭", Category.SOCIETY, "门派创立、朝代更替"))
        register(Entry("nations", "国家制度", Category.SOCIETY, "五国制度与政宗关系"))
        register(Entry("territory", "领地沙盘", Category.SOCIETY, "无主之地、建村立国"))
        register(Entry("civics", "科举赋税", Category.SOCIETY, "考试、税制、继承"))
        // 人生
        register(Entry("life", "人生出身", Category.LIFE, "五出身、家庭、童年"))
        register(Entry("family", "家人关系", Category.LIFE, "家人实体与互动"))
        register(Entry("relationships", "关系网络", Category.LIFE, "亲近度、阈值事件、信用"))
        register(Entry("succession", "后代继承", Category.LIFE, "婚育、灵根遗传、绝代重开"))
        register(Entry("quests", "任务主线", Category.LIFE, "任务图、调查、主线卷章"))
        // 对话
        register(Entry("dialogue", "NPC 对话", Category.DIALOGUE, "多轮记忆、意愿、事实门控"))
        // 外部接口
        register(Entry("npc-api", "NPC 大模型接口", Category.EXTERNAL, "玩家自填 API，引擎框架约束"))
        register(Entry("online", "联机后端", Category.EXTERNAL, "共享时钟、云存档、PK 组队（建设中）"))
    }
}
