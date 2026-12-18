package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 接线批单测: 气泡语料选取 + 背包十件使用/装备/卖出/存档。 */
class WiringBatchTest {

    @Test fun bubbleSelectRotatesAndNoPlaceholder() {
        val recent = ArrayDeque<String>()
        val seen = mutableListOf<String>()
        for (bucket in 0 until 100) {
            val hit = DialogueCorpusPack.bubbleSelect(
                "农户", "陌生", "白日", "", "", "温饱",
                seed = 42, bucket = bucket, recentIds = recent.toList(),
                place = "柳溪镇")
            assertNotNull("农户陌生池不应为空 bucket=$bucket", hit)
            assertTrue("占位符残留: ${hit!!.second}",
                "{" !in hit.second && "这件货" !in hit.second && "这个价" !in hit.second)
            if (seen.isNotEmpty()) assertTrue("相邻不重 bucket=$bucket", hit.first != seen.last())
            seen.add(hit.first)
            recent.addLast(hit.first)
            while (recent.size > 3) recent.removeFirst()
        }
        assertTrue("100 bucket 去重>=10, 实际=${seen.toSet().size}", seen.toSet().size >= 10)
    }

    @Test fun bubbleSelectRelationshipGate() {
        // 陌生不得抽到只给熟络的句子: 抽中 id 的关系档必须含陌生
        for (bucket in 0 until 50) {
            val hit = DialogueCorpusPack.bubbleSelect(
                "农户", "陌生", "白日", "", "", "温饱",
                seed = 7, bucket = bucket, recentIds = emptyList(), place = "柳溪镇")!!
            val entry = DialogueCorpusPack.entries.first { it.id == hit.first }
            assertTrue("关系泄漏 ${entry.id}", "陌生" in entry.relationshipTiers)
        }
    }

    @Test fun itemUseTenSpecsChangeState() {
        val s = GameState()
        s.hunger = 80; s.health = 50; s.injuryLevel = 2
        listOf("粗粮饼", "白面馒头", "止血散", "疗伤散", "铁锄", "柴刀",
            "粗布衣", "棉衣", "短刀", "铁剑").forEach { s.inventory[it] = 2 }
        assertTrue(ItemUse.use(s, "粗粮饼").success); assertEquals(45, s.hunger)
        assertTrue(ItemUse.use(s, "白面馒头").success); assertEquals(15, s.hunger)
        assertTrue(ItemUse.use(s, "止血散").success)
        assertEquals(64, s.health); assertEquals(1, s.injuryLevel)
        assertTrue(ItemUse.use(s, "疗伤散").success); assertEquals(82, s.health)
        val atk0 = Combat.playerAttack(s) // 未装备: 持有最强铁剑+8
        assertTrue(ItemUse.equip(s, "铁剑").success)
        assertEquals("装备位为准不与持有叠加", atk0, Combat.playerAttack(s))
        assertTrue(ItemUse.equip(s, "短刀").success)
        assertEquals("换弱武器攻击真下降", atk0 - 2, Combat.playerAttack(s))
        assertTrue(ItemUse.equip(s, "棉衣").success)
        assertEquals(2, ItemUse.equippedDefenceBonus(s))
        assertTrue(ItemUse.unequip(s, "棉衣").success)
        assertEquals(0, ItemUse.equippedDefenceBonus(s))
    }

    @Test fun itemUseRejectsWithoutConsuming() {
        val s = GameState(); s.hunger = 0; s.health = 100; s.injuryLevel = 0
        s.inventory["粗粮饼"] = 1; s.inventory["止血散"] = 1
        assertTrue(!ItemUse.use(s, "粗粮饼").success)
        assertEquals(1, s.inventory["粗粮饼"])
        assertTrue(!ItemUse.use(s, "止血散").success)
        assertEquals(1, s.inventory["止血散"])
        assertTrue(!ItemUse.use(s, "不存在的物品").success)
    }

    @Test fun equippedSaveRoundTripAndLegacyEmpty() {
        val s = GameState()
        s.inventory["铁剑"] = 1; s.equippedWeapon = "铁剑"
        val encoded = SaveCodec.encode(s)
        assertEquals("铁剑", encoded["equippedWeapon"])
        val decoded = SaveCodec.decode(encoded)
        assertEquals("铁剑", decoded.state.equippedWeapon)
        // 旧档无装备键: 读入为空不崩
        val legacy = encoded - "equippedWeapon" - "equippedTool" - "equippedClothing"
        assertEquals("", SaveCodec.decode(legacy).state.equippedWeapon)
        // 坏档装备了没持有的: 清掉防幽灵加成
        val corrupt = encoded + ("equippedWeapon" to "短刀")
        assertEquals("", SaveCodec.decode(corrupt).state.equippedWeapon)
    }

    @Test fun bagFullOnlyBlocksNewKindBuy() {
        val s = GameState()
        s.inventory.clear()
        repeat(ItemUse.MAX_KINDS) { s.inventory["物品$it"] = 1 }
        assertTrue(ItemUse.bagFullForNewKind(s, "新种类"))
        s.inventory["粗粮饼"] = 1
        assertTrue(!ItemUse.bagFullForNewKind(s, "粗粮饼"))
    }
}
