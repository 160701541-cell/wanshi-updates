package com.wanshi.game

import kotlin.math.min

/**
 * Non-main-quest life events rooted in the character's origin, family and
 * childhood. Each event has a condition, a concrete result and a journal
 * entry, and fires once: fired ids share the persisted
 * [GameState.relationshipEvents] store (life_* ids), so reloading or
 * repeating the triggering action cannot farm them.
 *
 * WorldEngine calls [check] after every successful action, alongside
 * RelationshipEvents.
 */
object LifeEvents {
    private fun daysElapsed(state: GameState): Int =
        (state.year - 1286) * 360 + (state.month - 1) * 30 + state.day

    private fun member(state: GameState, relation: String): FamilyMember? =
        state.family.firstOrNull { it.relation == relation && it.alive }

    fun check(state: GameState): List<String> {
        val fired = mutableListOf<String>()
        fun fire(id: String, condition: Boolean, text: () -> String) {
            if (!condition || id in state.relationshipEvents) return
            state.relationshipEvents.add(id)
            val entry = text()
            state.journal.add(0, entry)
            while (state.journal.size > 200) state.journal.removeAt(state.journal.lastIndex)
            fired += entry
        }

        // Origin household events, once the new life has settled a few days.
        val settled = daysElapsed(state) >= 3
        fire("life_farmer_father_weather", settled && state.background == "农户人家" &&
            (member(state, "父亲")?.affinity ?: 0) >= 70) {
            state.herbalism += 1
            "父亲拉着你在田埂上看云，把小时候教你的看天时又念了一遍：" +
                "云往东，一场空。你忽然对草木时令又通透了几分，药学+1。"
        }
        fire("life_merchant_mother_credit", settled && state.background == "行商之家" &&
            state.silver < 20 && (member(state, "母亲")?.affinity ?: 0) >= 80) {
            state.silver += 15
            "母亲见你手头拮据，从柜台下摸出十五两银子推过来：" +
                "「自家铺子的周转钱，先拿去用，赚了再还。」"
        }
        fire("life_scholar_sister_paper", settled && state.background == "读书人家" &&
            state.literacy >= 20 && (member(state, "姐姐")?.affinity ?: 0) >= 75) {
            // 人生事件赠物饱和(1575):脏档宣纸MAX再+2回绕为负,
            // 一次性事件已耗赠物反消失;饱和于MAX,正常值与负脏值逐值不变。
            val ownedPaper = state.inventory["宣纸"] ?: 0
            state.inventory["宣纸"] =
                if (ownedPaper > Int.MAX_VALUE - 2) Int.MAX_VALUE else ownedPaper + 2
            "姐姐抄完一卷书，把剩下的宣纸分了你两张：" +
                "「你的字有长进，别浪费了这纸。」获得宣纸×2。"
        }
        fire("life_hunter_brother_game", settled && state.background == "猎户之家" &&
            (member(state, "弟弟")?.visits ?: 0) >= 1) {
            // 人生事件赠物饱和(1575):脏档兽肉MAX再+1回绕为负,同上饱和。
            val ownedMeat = state.inventory["兽肉"] ?: 0
            state.inventory["兽肉"] =
                if (ownedMeat > Int.MAX_VALUE - 1) Int.MAX_VALUE else ownedMeat + 1
            "弟弟兴冲冲地跑回来，肩上扛着一只野兔，非要分你一半：" +
                "「哥/姐你看，我也能打猎了！」获得兽肉×1。"
        }
        fire("life_cultivator_sister_qi", settled && state.background == "落魄修士旁支" &&
            state.cultivation >= 2 && (member(state, "妹妹")?.affinity ?: 0) >= 85) {
            state.cultivation += 1
            "妹妹坐在祠堂门槛上，忽然指着空气说那里有光在流动。" +
                "你顺着她指的方向吐纳，竟捕捉到一丝灵机，修行积累+1。"
        }
        fire("life_ordinary_mother_meal", daysElapsed(state) >= 5 &&
            state.background !in LifeBackgrounds.origins &&
            (member(state, "母亲")?.affinity ?: 0) >= 80) {
            state.health = min(100, state.health + 5)
            "母亲做了一桌家常菜，絮絮叨叨问你近来的日子。" +
                "吃饱喝足，你的气血恢复了些。"
        }

        // Childhood echoes: old experiences resurface once the related
        // skill has grown enough to understand them.
        fire("life_childhood_herbs", state.herbalism >= 5 &&
            state.childhood.any { it.title.contains("草药") || it.description.contains("草药") }) {
            state.herbalism += 1
            "你想起童年跟着家人辨认草药的情景，当年记混的几味药性，今日忽然全对上了。药学+1。"
        }
        fire("life_childhood_books", state.literacy >= 30 &&
            state.childhood.any { it.title.contains("书") || it.description.contains("读书") }) {
            state.literacy += 1
            "你想起童年读过的那半部书，旧时囫囵吞下的句子，如今读出了新的意思。学识+1。"
        }
        fire("life_childhood_qi", state.cultivation >= 5 &&
            state.childhood.any { it.title.contains("祠堂") || it.description.contains("灵石") }) {
            state.cultivation += 1
            "你想起童年在祠堂里照着残卷吐纳的夜晚，那点微热的感觉与今日的灵机重合了。修行积累+1。"
        }

        // Whole-household gathering once everyone has been visited and
        // relations are warm.
        val living = state.family.filter { it.alive }
        fire("life_family_gathering", living.isNotEmpty() &&
            living.sumOf { it.visits } >= 4 && living.all { it.affinity >= 70 }) {
            state.health = min(100, state.health + 5)
            state.stamina = min(100, state.stamina + 10)
            "难得一家人聚齐，围坐一桌说说笑笑，连平日话少的人都多喝了两杯。" +
                "你久违地睡了个踏实觉，气血与体力都恢复了些。"
        }
        return fired
    }
}
