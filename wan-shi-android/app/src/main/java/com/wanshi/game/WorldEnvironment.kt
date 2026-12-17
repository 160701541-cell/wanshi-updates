package com.wanshi.game

/**
 * Read-only scene descriptions shown before the player acts.
 * These are authored, visible landmarks—not hidden inventory or guaranteed quest clues.
 */
data class LocationProfile(
    val description: String,
    val visibleDetails: List<String>,
    val commonActivities: List<String>
)

object WorldEnvironment {
    private val profiles = mapOf(
        "柳溪镇" to LocationProfile(
            "一座依溪而建的寻常小镇。青石主街连接民居、茶棚与几处店铺，早晚人流最密。",
            listOf("青石街道与沿街民居", "街口茶棚、挑担小贩", "通往田地、溪边和山林的土路"),
            listOf("打听消息", "拜访熟人", "前往集市")
        ),
        "集市" to LocationProfile(
            "镇上的露天集市。摊位随时辰开合，粮食、布匹、杂货和山货混杂叫卖。",
            listOf("粮食与杂货摊", "布匹、陶器和农具摊", "供人歇脚的棚架"),
            listOf("买卖货物", "打听行情", "与商贩交谈")
        ),
        "镇外田地" to LocationProfile(
            "镇外成片的田垄与药圃。田间有灌溉沟渠，远处能看见几间简陋农舍。",
            listOf("分畦耕种的农田", "林婶照料的药圃", "通往溪边和山林的田埂小路"),
            listOf("采药", "查看农事", "寻找林婶")
        ),
        "溪边" to LocationProfile(
            "溪水绕过浅滩与旧渡口，岸边散落卵石，水声盖过远处人语。",
            listOf("旧渡口与石阶", "浅水、卵石和芦苇", "渔网、木桩与临时系船处"),
            listOf("钓鱼", "观察水流", "检查岸边")
        ),
        "山林" to LocationProfile(
            "林木渐密，山径在灌木与乱石间延伸。越往深处走，越少见人迹。",
            listOf("林间旧道", "枯木、灌木与常见草药", "猎户留下的简易痕迹"),
            listOf("采药", "伐木", "采矿", "狩猎", "追踪脚印")
        ),
        "山中古观" to LocationProfile(
            "一座年久失修的道观藏在山坳里。院墙斑驳，殿门半掩，周围异常安静。",
            listOf("斑驳院墙与半掩殿门", "偏殿和后院轮廓", "通向山林的隐蔽小径"),
            listOf("观察院墙", "潜入古观", "敲门求见")
        ),
        "医馆" to LocationProfile(
            "临街的小医馆，药柜靠墙排列，柜台上放着称药戥子与纸包。",
            listOf("分格药柜", "诊桌、药秤和煎药器具", "后院晾药架"),
            listOf("求医问诊", "买卖药材", "制作止血散")
        ),
        "作坊" to LocationProfile(
            "木屑与刨花散在地面，墙边立着木料，几件未完工的家具靠墙摆放。",
            listOf("木工案台与手工具", "待加工木料", "木凳、木盆等半成品"),
            listOf("制作家具", "购买工具", "找木匠")
        ),
        "书斋" to LocationProfile(
            "一间安静的书铺兼私塾，窗边摆着书案，墙上挂着字帖。",
            listOf("书案、笔墨与纸张", "经史启蒙读本", "供学生习字的长桌"),
            listOf("读书", "购买书籍", "请教读书人")
        ),
        "静室" to LocationProfile(
            "坊间修士暂作清修与接待之处。室内陈设简朴，空气里有淡淡的焚香气味。",
            listOf("蒲团与矮几", "香炉和符纸匣", "隔开内外的木屏风"),
            listOf("吐纳修炼", "询问修行之事", "查看符纸")
        ),
        "住处" to LocationProfile(
            "一处简朴的落脚居所。屋内有床铺、桌凳和存放随身物件的角落。",
            listOf("床铺与被褥", "桌凳、茶盏和水壶", "放置行囊的木箱"),
            listOf("休息", "睡觉", "整理行囊")
        ),
        "青河县" to LocationProfile(
            "比柳溪镇繁华得多的县城。街巷纵横，商铺林立，往来行人中不乏外地客商。",
            listOf("县城主街与客栈", "车马行和货运行", "通往坊市与临江府的道路"),
            listOf("打听县城消息", "寻找客栈", "前往修仙坊市")
        ),
        "修仙坊市" to LocationProfile(
            "青河县附近的修士交易区。摊位上摆着灵材与符箓，凡人商贩与修士都谨慎行事。",
            listOf("灵材与符箓摊位", "鉴货柜台和坊市告示", "玄市执事所在的柜台"),
            listOf("买卖修行物资", "询问玄市执事", "打听灵材来源")
        ),
        "北境边塞" to LocationProfile(
            "大晟北境的边塞重镇，烽火台与皮货行并立，风里带着雪沫与马粪味，守军与商队在此交汇。",
            listOf("烽火台与边墙", "皮货行与马市", "通往青河县的官道"),
            listOf("买卖皮货马匹", "狩猎采矿", "打听边军消息")
        ),
        "南疆药谷" to LocationProfile(
            "群山环抱的湿热药谷，瘴气与药香交织，百草堂的药圃沿溪铺开，采药人清晨便入山。",
            listOf("百草堂与药圃", "瘴气弥漫的药径", "通往山林的山道"),
            listOf("采药", "求医问药", "买卖珍稀药材")
        ),
        "东海渔港" to LocationProfile(
            "东海之滨的渔港，渔船与货船挤满码头，鱼腥与海风扑面，收购行与酒肆彻夜有人。",
            listOf("渔船码头与收购行", "晒鱼场与盐仓", "通往临江府的驿路"),
            listOf("捕鱼", "买卖渔获珍珠", "打听海上消息")
        ),
        "临江府" to LocationProfile(
            "临江而建的府城，码头、商道与官署汇聚于此，街市规模远胜县镇。",
            listOf("临江码头与货船", "府城街市", "官署和客商聚集的驿路"),
            listOf("打听府城消息", "寻找商路", "拜访城中人物")
        )
    )

    fun profile(location: String): LocationProfile = profiles[location] ?: LocationProfile(
        "此处尚无完整的场景记录。你可以先观察周围，再决定下一步行动。",
        listOf("尚未记录具体地标"),
        listOf("观察环境", "询问当地人")
    )
}
