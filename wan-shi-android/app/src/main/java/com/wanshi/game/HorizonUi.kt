package com.wanshi.game

/**
 * UI 超越设计（原创，非照抄成熟手游）核心逻辑，纯 Kotlin 可测。
 *
 * 《万世》独有卖点是庞大自转世界 + 多世轮回 + 有多大能力就有多大
 * 眼界。界面因此不该是静态皮肤，而应随角色眼界演进：
 * - 凡人：朴素乡里界面，只见本地动态（天气/集市/乡里事）；
 * - 入门（炼气/拜门派/声望）：鎏金渐显，解锁势力格局动态；
 * - 筑基以上：界面华丽层层开启，列国/战争/秘境大势入动态流；
 * - 结丹/元婴以上：棱彩/太初级饰纹与全信息层。
 * 世界动态流只呈现角色眼界内之事，世界自转但不越界剧透。
 */
object HorizonUi {

    data class Tier(
        val level: Int,
        val name: String,
        /** 主强调色 ARGB。 */
        val accentArgb: Long,
        /** 头像/面板描边宽度 dp（以 Float 表示供 UI 使用）。 */
        val borderDp: Float,
        /** 场景区高度 dp：眼界越高，世界在界面中占比越大。 */
        val sceneHeightDp: Int,
        /** 已解锁信息层。 */
        val layers: List<String>,
        /** 下一层解锁提示。 */
        val nextHint: String
    )

    data class FeedItem(val category: String, val text: String)

    data class SceneMood(val label: String, val tintArgb: Long, val tintAlpha: Float)

    /** 眼界层级 0..5：凡尘/入门/筑基/结丹/元婴/化神以上。 */
    fun tierLevel(state: GameState): Int {
        val realm = Cultivation.realmIndex(state)
        return when {
            realm >= 5 -> 5
            realm >= 4 -> 4
            realm >= 3 -> 3
            realm >= 2 -> 2
            realm >= 1 || Diplomacy.horizonLevel(state) >= 1 -> 1
            else -> 0
        }
    }

    fun tier(state: GameState): Tier = when (tierLevel(state)) {
        0 -> Tier(0, "凡尘", 0xFF9AA79D, 1f, 150,
            listOf("乡里动态"), "修行入门或拜入门派后，眼界渐开")
        1 -> Tier(1, "入门", 0xFFD8B878, 1.5f, 168,
            listOf("乡里动态", "势力格局"), "筑基后可窥列国大势")
        2 -> Tier(2, "筑基", 0xFFE8C98A, 2f, 180,
            listOf("乡里动态", "势力格局", "列国大势"), "结丹后战争与秘境尽入眼底")
        3 -> Tier(3, "结丹", 0xFFF0D9A0, 2.5f, 192,
            listOf("乡里动态", "势力格局", "列国大势", "战争秘境"), "元婴后界面饰纹进阶棱彩")
        4 -> Tier(4, "元婴", 0xFFC9A8FF, 3f, 204,
            listOf("乡里动态", "势力格局", "列国大势", "战争秘境", "棱彩饰纹"),
            "化神后太初全信息层开启")
        else -> Tier(5, "化神以上", 0xFFFFD76A, 3.5f, 216,
            listOf("乡里动态", "势力格局", "列国大势", "战争秘境", "棱彩饰纹", "太初全层"),
            "眼界已极，天下尽在掌握")
    }

    private val worldKeywords = listOf(
        "大战", "政变", "饥荒", "屠", "邪教", "血祭", "密林", "宗门战",
        "宣战", "同盟", "秘境", "朝代", "起义", "外交", "势力"
    )

    /**
     * 世界动态流：按眼界过滤。凡人只有时令天气与乡里纪事；
     * 入门起加势力格局；筑基起加列国；结丹起加战报与天下大事纪事。
     * 确定性、无副作用、去重、限量。
     */
    fun worldFeed(state: GameState, max: Int = 6): List<FeedItem> {
        val level = tierLevel(state)
        val items = mutableListOf<FeedItem>()
        items += FeedItem("时令", Seasons.summary(state) + Weather.summary(state))
        if (level >= 1) items += FeedItem("势力", Diplomacy.summary(state))
        if (level >= 2) items += FeedItem("列国", Nations.summary(state))
        if (level >= 3 && state.warLog.isNotEmpty()) {
            items += FeedItem("战报", state.warLog.last())
        }
        val journalItems = state.journal.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { entry ->
                if (level >= 3) worldKeywords.any { entry.contains(it) }
                else if (level >= 1) worldKeywords.take(8).any { entry.contains(it) }
                else !worldKeywords.any { entry.contains(it) }
            }
            .take(3)
            .map { FeedItem(if (level >= 1) "天下" else "乡里", it) }
            .toList()
        items += journalItems
        if (items.size < 2) {
            items += FeedItem(
                if (level == 0) "乡里" else "天下",
                if (level == 0) "乡里无事，日子照常过。天下再大，也与凡人无关——暂时。"
                else "天下大体相安，暗流在看不见处涌动。"
            )
        }
        return items.distinctBy { it.category + it.text }.take(max.coerceAtLeast(1))
    }

    /** 场景氛围：季节+天气+时辰决定色罩，场景随世界活起来。 */
    fun sceneMood(state: GameState): SceneMood {
        val season = Seasons.of(state).season
        val weather = Weather.of(state)
        val night = state.hour < 6 || state.hour >= 19
        val dusk = state.hour in 17..18
        return when {
            night -> SceneMood("夜幕", 0xFF0A1428, 0.45f)
            weather == Weather.Kind.SNOW -> SceneMood("冬雪", 0xFFE8F0F8, 0.18f)
            weather == Weather.Kind.RAIN -> SceneMood("雨幕", 0xFF2A3A4A, 0.30f)
            weather == Weather.Kind.FOG -> SceneMood("雾起", 0xFFB8C0B8, 0.22f)
            dusk -> SceneMood("暮色", 0xFF8A4A2A, 0.22f)
            season == Seasons.Season.SPRING -> SceneMood("春光", 0xFF7AB87A, 0.10f)
            season == Seasons.Season.SUMMER -> SceneMood("夏日", 0xFFF0D98A, 0.08f)
            season == Seasons.Season.AUTUMN -> SceneMood("秋意", 0xFFC98A4A, 0.14f)
            else -> SceneMood("冬日", 0xFFA8B8C8, 0.12f)
        }
    }

    /** 人生编年节点（时间轴数据层）：世数/年龄/境界/大事。 */
    fun chronicleNodes(state: GameState, max: Int = 8): List<String> {
        val head = "第" + state.lifeNumber + "世 · " + state.age + "岁 · " +
            Cultivation.realm(state).label
        val past = state.pastLifeSummary.takeIf { it.isNotBlank() }
            ?.let { listOf("前世：" + it) } ?: emptyList()
        return (listOf(head) + past + state.journal.take(max)).take(max + 1)
    }
}
