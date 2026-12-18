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
        assertEquals("劳作中", NpcBubble.label(agent(Crowd.CrowdAction.LABOR)))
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
