package com.wanshi.game.ui

import com.wanshi.game.Crowd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NpcBubbleTest {
    private fun agent(action: Crowd.CrowdAction, role: Crowd.Role = Crowd.Role.FARMER,
                      event: String = "", dialogue: String = "") = Crowd.Agent(
        seed = 1, name = "沈小满", role = role, stage = Crowd.LifeStage.ADULT,
        action = action, laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
        phase = 0f, bodyWidth = 1f, eventTag = event, dialogue = dialogue)

    @Test fun bubbleLabels() {
        val talk = NpcBubble.label(agent(Crowd.CrowdAction.TALK))!!
        assertTrue("真台词非状态词: $talk", talk != "交谈中" && talk.length >= 4)
        val labor = NpcBubble.label(agent(Crowd.CrowdAction.LABOR))!!
        assertTrue("内心话非状态词: $labor",
            labor !in setOf("劳作中", "扫雪中", "冒雨劳作", "摆摊中") && labor.length >= 5)
        val cry = NpcBubble.label(agent(Crowd.CrowdAction.WALK, Crowd.Role.VENDOR))!!
        assertTrue("吆喝显货品价格: $cry", cry != "吆喝中" && cry.contains("文"))
        assertEquals("赶集", NpcBubble.label(agent(Crowd.CrowdAction.WALK, event = "赶集")))
        // excerpt 取首句(以。！？；断句, 逗号不截断): 整句台词进气泡
        assertEquals("客官来啦，里边请", NpcBubble.label(agent(Crowd.CrowdAction.WALK, dialogue = "客官来啦，里边请。")))
        assertNull(NpcBubble.label(agent(Crowd.CrowdAction.WALK)))
    }

    @Test fun internalNamedTagNeverLeaksAsBubble() {
        // eventTag="命名" 只是名牌/点选的内部标记，不能当玩家可见气泡
        assertNull(NpcBubble.label(agent(Crowd.CrowdAction.WALK, event = "命名")))
        val talk = NpcBubble.label(agent(Crowd.CrowdAction.TALK, event = "命名"))
        assertTrue(talk == null || !talk.contains("命名"))
    }
}

class BubbleLayoutTest {
    @Test fun wrapKeepsFullTextNoTruncation() {
        val long = "客官里边请，今儿新到的粗布十二文一尺，量大还能再饶两文"
        val lines = BubbleLayout.wrap(long)
        assertEquals("换行拼接还原原文不丢字", long, lines.joinToString(""))
        assertTrue(lines.all { it.length <= 14 })
        assertTrue(lines.size >= 2)
        assertEquals(listOf("劳作中"), BubbleLayout.wrap("劳作中"))
    }

    @Test fun longDialogueLabelNotTruncated() {
        val a = Crowd.Agent(
            seed = 1, name = "沈小满", role = Crowd.Role.FARMER,
            stage = Crowd.LifeStage.ADULT, action = Crowd.CrowdAction.TALK,
            laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
            phase = 0f, bodyWidth = 1f, eventTag = "",
            dialogue = "这几日田里水不够，夜里还得去渠边守着放水才行。")
        val label = NpcBubble.label(a)!!
        assertTrue("全文显示不加省略号: $label", !label.contains("…") && label.length > 18)
    }

    @Test fun overlappingBubblesAreSeparated() {
        // 4 人挤在一起头顶锚点几乎同点: 摆放后两两不重叠
        val cands = (0 until 4).map {
            BubbleLayout.Candidate(500f + it * 10f, 600f, 300f, 54f, it)
        }
        val placed = BubbleLayout.place(cands, 1600f, 900f)
        assertEquals(4, placed.size)
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            val a = placed[i]; val b = placed[j]
            val overlap = a.left < b.left + b.w && a.left + a.w > b.left &&
                a.top < b.top + b.h && a.top + a.h > b.top
            assertTrue("bubble $i vs $j overlap", !overlap)
        }
    }

    @Test fun bubblesClampedInsideScreenAndOverflowHidden() {
        // 贴左右边缘: 横向钳制屏内不截断
        val edge = BubbleLayout.place(listOf(
            BubbleLayout.Candidate(10f, 600f, 300f, 54f, 0),
            BubbleLayout.Candidate(1590f, 600f, 300f, 54f, 1)), 1600f, 900f)
        assertTrue(edge.all { it.left >= 0f && it.left + it.w <= 1600f })
        // 屏顶空间不够时隐藏远者, 不叠画
        val many = (0 until 8).map {
            BubbleLayout.Candidate(500f, 200f, 300f, 54f, it)
        }
        val placed = BubbleLayout.place(many, 1600f, 900f)
        assertTrue("放不下隐藏: ${placed.size}", placed.size in 1..3)
        assertTrue(placed.all { it.top >= 8f })
    }
}

class NpcBubbleLogicTest {
    private fun agent(seed: Int, role: Crowd.Role,
                      action: Crowd.CrowdAction = Crowd.CrowdAction.WALK,
                      event: String = "") = Crowd.Agent(
        seed = seed, name = "测", role = role, stage = Crowd.LifeStage.ADULT,
        action = action, laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
        phase = 0f, bodyWidth = 1f, eventTag = event)

    private fun ctx(hour: Int, weather: String = "晴", place: String = "柳溪镇",
                    rel: String = "陌生") = NpcBubble.Context(hour, weather, place, rel)

    @Test fun nightVendorDoesNotSell() {
        for (seed in 0..9) for (hour in listOf(21, 23, 0, 2, 4)) {
            assertNull("夜里不卖货 seed=$seed hour=$hour",
                NpcBubble.label(agent(seed, Crowd.Role.VENDOR), 0f, ctx(hour, "雪")))
        }
        // 20时只收摊, 不吆喝货品价钱
        val closing = NpcBubble.label(agent(0, Crowd.Role.VENDOR), 0f, ctx(20))!!
        assertTrue(closing.contains("收摊") && !closing.contains("文"))
    }

    @Test fun friedDoughOnlyAtBreakfast() {
        for (seed in 0..19) for (hour in 0..23) for (t in listOf(0f, 6f, 12f)) {
            val s = NpcBubble.label(agent(seed, Crowd.Role.VENDOR), t, ctx(hour)) ?: continue
            if (s.contains("油条")) assertTrue("油条只在早市: ${hour}时 $s", hour in 5..9)
        }
    }

    @Test fun goodsAndPriceAlwaysCorrespond() {
        val priceOf = mapOf(
            "炊饼" to "三文", "豆腐脑" to "四文", "油条" to "三文", "麻花" to "五文",
            "馄饨" to "八文", "汤面" to "十文", "姜汤" to "两文", "糖人儿" to "五文",
            "青菜" to "五文", "白菜" to "五文", "萝卜" to "五文", "豆角" to "六文",
            "茄子" to "六文", "冬瓜" to "八文", "豆芽" to "四文", "粗布" to "十二文",
            "花布" to "十八文", "细布" to "十六文", "厚棉布" to "十四文",
            "草药" to "二十文", "金疮药" to "十五文", "灯笼" to "十五文",
            "油纸伞" to "二十五文", "鲜鱼" to "二十文", "咸鱼" to "十二文")
        for (seed in 0..29) for (hour in 5..20)
            for (weather in listOf("晴", "雨", "雪", "雾"))
                for (place in listOf("柳溪镇", "县城", "渔港", "边塞"))
                    for (t in listOf(0f, 6f, 12f)) {
                        val s = NpcBubble.label(agent(seed, Crowd.Role.VENDOR), t,
                            ctx(hour, weather, place)) ?: continue
                        for ((goods, price) in priceOf) {
                            if (s.contains(goods)) assertTrue(
                                "货价对应 $goods 应$price: $s", s.contains(price))
                        }
                        if (weather == "雪") assertTrue("雪天无凉茶露水: $s",
                            !s.contains("凉茶两文") && !s.contains("露水"))
                    }
    }

    @Test fun noMarketCryOutsideMarket() {
        for (place in listOf("镇外田地", "山林", "书斋", "古观")) {
            assertNull("$place 无集市吆喝",
                NpcBubble.label(agent(0, Crowd.Role.VENDOR), 0f, ctx(11, "晴", place)))
        }
        assertNull("夜里无赶集气泡",
            NpcBubble.label(agent(1, Crowd.Role.FARMER, event = "赶集"), 0f, ctx(23)))
        assertEquals("赶集",
            NpcBubble.label(agent(1, Crowd.Role.FARMER, event = "赶集"), 0f, ctx(11)))
    }

    @Test fun talkThreadIsCoherentSequence() {
        val a = agent(7, Crowd.Role.FARMER, Crowd.CrowdAction.TALK)
        // bubble-patch-0033: 雪天交谈改走语料 (寒天标签权重), 不再
        // 整段切硬编码话题串; 断言改为有句且冷却内不复读同一句。
        val lines = listOf(0f, 6f, 12f, 18f).map {
            NpcBubble.label(a, it, ctx(11, "雪"))!! }
        assertEquals("雪天语料冷却内不复读: $lines", 4, lines.toSet().size)
        val night = NpcBubble.label(a, 0f, ctx(21))!!
        assertTrue("夜谈不谈集市: $night", !night.contains("集市") && !night.contains("文"))
        // 深夜(23-4)睡了, 交谈气泡不出
        assertNull(NpcBubble.label(a, 0f, ctx(23)))
        assertNull(NpcBubble.label(a, 0f, ctx(2)))
    }

    @Test fun familiarRelationshipAddressed() {
        val s = NpcBubble.label(agent(1, Crowd.Role.VENDOR), 0f,
            ctx(11, "晴", "柳溪镇", "熟络"))!!
        assertTrue("熟络称老主顾: $s", s.contains("老主顾"))
        val stranger = NpcBubble.label(agent(1, Crowd.Role.VENDOR), 0f, ctx(11))!!
        assertTrue("陌生不称老主顾: $stranger", !stranger.contains("老主顾"))
    }
}


class RoutineScheduleTest {
    private fun agent(role: Crowd.Role, action: Crowd.CrowdAction,
                      routine: String = "", dialogue: String = "",
                      affinity: Int = 0) = Crowd.Agent(
        seed = 1, name = "测", role = role, stage = Crowd.LifeStage.ADULT,
        action = action, laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
        phase = 0f, bodyWidth = 1f, dialogue = dialogue,
        routine = routine, affinity = affinity)

    @Test fun deepNightMostSleepExceptionsAwake() {
        for (role in Crowd.Role.values()) for (hour in listOf(23, 0, 2, 3))
            for (roll in listOf(0f, 0.3f, 0.6f, 0.9f)) {
                val r = Crowd.routineOf(role, Crowd.LifeStage.ADULT, hour, roll)
                assertTrue("$role ${hour}时作息 $r",
                    r in setOf(Crowd.Routine.SLEEP, Crowd.Routine.PATROL,
                        Crowd.Routine.CULTIVATE, Crowd.Routine.ERRAND))
            }
        // 孩童老人深夜必睡, 不巡街不赶路
        for (stage in listOf(Crowd.LifeStage.CHILD, Crowd.LifeStage.OLD))
            assertEquals(Crowd.Routine.SLEEP,
                Crowd.routineOf(Crowd.Role.FARMER, stage, 1, 0.1f))
    }

    @Test fun daytimeRoutineByRole() {
        assertEquals(Crowd.Routine.MARKET,
            Crowd.routineOf(Crowd.Role.VENDOR, Crowd.LifeStage.ADULT, 10, 0.5f))
        assertEquals(Crowd.Routine.MARKET, // 午市不离摊
            Crowd.routineOf(Crowd.Role.VENDOR, Crowd.LifeStage.ADULT, 12, 0.5f))
        assertEquals(Crowd.Routine.MEAL,
            Crowd.routineOf(Crowd.Role.FARMER, Crowd.LifeStage.ADULT, 12, 0.5f))
        assertEquals(Crowd.Routine.NAP,
            Crowd.routineOf(Crowd.Role.ELDER, Crowd.LifeStage.OLD, 13, 0.5f))
        assertEquals(Crowd.Routine.PLAY,
            Crowd.routineOf(Crowd.Role.CHILD, Crowd.LifeStage.CHILD, 15, 0.5f))
        assertEquals(Crowd.Routine.STUDY,
            Crowd.routineOf(Crowd.Role.SCHOLAR, Crowd.LifeStage.ADULT, 9, 0.1f))
        // 21时孩童老人已睡
        assertEquals(Crowd.Routine.SLEEP,
            Crowd.routineOf(Crowd.Role.CHILD, Crowd.LifeStage.CHILD, 21, 0.1f))
    }

    @Test fun sleepingBubbleSilentEvenWithDialogue() {
        val sleeper = agent(Crowd.Role.CULTIVATOR, Crowd.CrowdAction.REST,
            routine = "睡觉", dialogue = "道友请留步。")
        assertNull(NpcBubble.label(sleeper, 0f, NpcBubble.Context(23)))
        assertNull(NpcBubble.label(sleeper, 0f, NpcBubble.Context(11)))
        // 深夜预置台词不出, 白天出
        val talker = agent(Crowd.Role.CULTIVATOR, Crowd.CrowdAction.TALK,
            dialogue = "道友请留步。")
        assertNull(NpcBubble.label(talker, 0f, NpcBubble.Context(2)))
        assertEquals("道友请留步",
            NpcBubble.label(talker, 0f, NpcBubble.Context(11)))
        // 夜巡/打坐醒着, 深夜有气泡且是人话(全时段禁状态词, 无深夜例外)
        val patrol = NpcBubble.label(
            agent(Crowd.Role.OFFICIAL, Crowd.CrowdAction.WALK, routine = "巡街"),
            0f, NpcBubble.Context(1))
        assertTrue("深夜巡街人话: $patrol", patrol in setOf(
            "夜里更得睁大眼，别出岔子", "这条街巡完就换班", "谁家灯还亮着，过去瞧瞧"))
        val meditate = NpcBubble.label(
            agent(Crowd.Role.CULTIVATOR, Crowd.CrowdAction.REST, routine = "打坐"),
            0f, NpcBubble.Context(1))
        assertTrue("深夜打坐人话: $meditate", meditate in setOf(
            "夜里清净，正好入定", "这一周天走完再起身", "杂念太多，慢慢收"))
    }

    @Test fun mealAndAffinityBubble() {
        val meal = NpcBubble.label(
            agent(Crowd.Role.FARMER, Crowd.CrowdAction.TALK, routine = "吃饭"),
            0f, NpcBubble.Context(12))!!
        assertTrue("午饭话: $meal", meal.contains("饭"))
        // 亲密度接线: 熟络商贩称老主顾, 无需调用方传 relationship
        val vendor = agent(Crowd.Role.VENDOR, Crowd.CrowdAction.LABOR,
            routine = "摆摊", affinity = 80)
        val cry = NpcBubble.label(vendor, 0f, NpcBubble.Context(11))!!
        assertTrue("亲密称老主顾: $cry", cry.contains("老主顾"))
    }
}

class NpcThoughtGreetTest {
    private fun agent(action: Crowd.CrowdAction, routine: String = "",
                      affinity: Int = 0, seed: Int = 1) = Crowd.Agent(
        seed = seed, name = "沈小满", role = Crowd.Role.FARMER,
        stage = Crowd.LifeStage.ADULT, action = action, laneY = 0.8f,
        x0 = 0.4f, x1 = 0.6f, speed = 0.01f, phase = 0f, bodyWidth = 1f,
        routine = routine, affinity = affinity)

    @Test fun statusLabelsGoneEverywhere() {
        val banned = setOf("打坐调息", "夜巡中", "巡街中", "玩耍中", "回家路上",
            "刚起身", "劳作中", "扫雪中", "冒雨劳作", "摆摊中", "歇息", "病卧", "被抱着")
        // hour 补深夜 0/23: 禁词全时段, 深夜醒着例外也不许状态词
        for (hour in listOf(11, 0, 23))
            for (r in listOf("打坐", "巡街", "玩耍", "回家", "晨起", "读书", "歇息", "赶路"))
                for (t in listOf(0f, 6f, 12f, 18f)) {
                    val s = NpcBubble.label(agent(Crowd.CrowdAction.REST, r), t,
                        NpcBubble.Context(hour = hour)) ?: continue
                    assertTrue("状态词泄漏 $r ${hour}时: $s", s !in banned && s.length >= 5)
                }
        for (act in listOf(Crowd.CrowdAction.LABOR, Crowd.CrowdAction.REST,
                           Crowd.CrowdAction.LIE, Crowd.CrowdAction.HELD)) {
            val s = NpcBubble.label(agent(act), 0f, NpcBubble.Context(hour = 11))!!
            assertTrue("状态词泄漏 $act: $s", s !in banned)
        }
    }

    @Test fun thoughtRotatesNotRepeats() {
        val lines = (0..5).map {
            NpcBubble.label(agent(Crowd.CrowdAction.LABOR), it * 6f,
                NpcBubble.Context(hour = 11))!!
        }
        assertTrue("轮换不复读: $lines", lines.toSet().size >= 3)
    }

    @Test fun greetOnlyWhenPlayerNearAndThrottled() {
        val a = agent(Crowd.CrowdAction.LABOR, affinity = 80, seed = 0)
        val near = NpcBubble.Context(hour = 11, playerDistM = 2f)
        val far = NpcBubble.Context(hour = 11, playerDistM = 20f)
        val nearLines = (0..7).map { NpcBubble.label(a, it * 6f, near)!! }
        val farLines = (0..7).map { NpcBubble.label(a, it * 6f, far)!! }
        // 近身 8 个 bucket 至多 2 次招呼(每4个1次), 其余内心话与远处同源
        assertTrue("近身有招呼", nearLines.any { it in setOf(
            "你来了，正念叨你呢", "来得正好，坐下说说话", "家里都好吧") })
        assertTrue("远处不隔空喊话", farLines.none { it.contains("你来了") })
        assertTrue("招呼不刷屏", nearLines.count { it.contains("你") } <= 3)
        // 夜里近身也不招呼
        val night = (0..7).map {
            NpcBubble.label(a, it * 6f, NpcBubble.Context(hour = 22, playerDistM = 2f))!!
        }
        assertTrue("夜里不招呼", night.none { it.contains("你来了") })
    }

    @Test fun sleepStillSilent() {
        assertNull(NpcBubble.label(agent(Crowd.CrowdAction.REST, "睡觉"), 0f,
            NpcBubble.Context(hour = 23, playerDistM = 1f)))
    }
}

class NpcBubbleIdempotentTest {

    private fun agent(seed: Int, dialogue: String = "") = Crowd.Agent(
        seed = seed, name = "测", role = Crowd.Role.FARMER,
        stage = Crowd.LifeStage.ADULT, action = Crowd.CrowdAction.TALK,
        laneY = 0.8f, x0 = 0.4f, x1 = 0.6f, speed = 0.01f,
        phase = 0f, bodyWidth = 1f, dialogue = dialogue)

    @Test fun sameBucketHundredCallsSameLine() {
        // 逐帧调用幂等: 同 bucket 连调 100 次同句 (旧版逐帧换句)
        val a = agent(9101)
        val ctx = NpcBubble.Context(hour = 11)
        val first = NpcBubble.label(a, 0f, ctx)
        repeat(100) { assertEquals(first, NpcBubble.label(a, 3f, ctx)) }
        // 跨 bucket 可换句且不与上一句相同 (90 秒冷却)
        val next = NpcBubble.label(a, 6f, ctx)
        assertTrue("跨bucket不复读: $first -> $next", next != first)
    }

    @Test fun presetDialogueRealmLeakBlocked() {
        val a = agent(9102, dialogue = "他已是筑基三层, 惹不起。")
        val s = NpcBubble.label(a, 0f, NpcBubble.Context(hour = 11))
        assertTrue("预置台词境界泄漏被拦: $s",
            s == null || !s.contains("筑基"))
    }

    @Test fun excludeLabelsReselectsWithinBucket() {
        val a = agent(9103)
        val ctx = NpcBubble.Context(hour = 11)
        val first = NpcBubble.label(a, 0f, ctx)!!
        val second = NpcBubble.label(a, 0f, ctx, setOf(first))
        assertTrue("同屏撞句重选或沉默: $first -> $second",
            second == null || second != first)
        // 重选不污染本 bucket 原句: 无排除再调仍是原句
        assertEquals(first, NpcBubble.label(a, 0f, ctx))
    }
}
