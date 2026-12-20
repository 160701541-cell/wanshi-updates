package com.wanshi.game

import com.wanshi.game.render3d.DomesticAnimalMesh
import com.wanshi.game.render3d.PersonMeshV2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 人物动物 V2 回归: 家畜真模型+动作契约, 人物差异化五部件。 */
class CharAnimalMeshTest {

    @Test fun domesticAnimalsHavePartsPivotsAndGlb() {
        for (kind in listOf("chicken", "rooster", "dog", "pig")) {
            val built = DomesticAnimalMesh.build(kind, seed = 42)
            assertTrue("$kind parts=${built.glbs.size}", built.glbs.size >= 6)
            assertEquals(built.glbs.size, built.pivots.size)
            built.glbs.forEach { assertEquals("glTF", String(it.copyOfRange(0, 4))) }
            // 最后一部件恒地面接触影 (轴4), 与控制器 syncBeasts 契约一致
            assertEquals(4f, built.pivots.last()[6], 0.001f)
            // 头部件存在 (轴3): 啄食/低头动作
            assertTrue("$kind head", built.pivots.any { it[6] == 3f })
            // 腿部件存在 (轴0): 步态摆动
            assertTrue("$kind legs", built.pivots.count { it[6] == 0f } >= 2)
        }
        // 狗/猪尾巴摇摆 (轴2), 鸡翼扇 (轴1)
        assertTrue(DomesticAnimalMesh.build("dog", 1).pivots.any { it[6] == 2f })
        assertTrue(DomesticAnimalMesh.build("pig", 1).pivots.any { it[6] == 2f })
        assertTrue(DomesticAnimalMesh.build("chicken", 1).pivots.any { it[6] == 1f })
    }

    @Test fun domesticCoatsVaryBySeed() {
        for (kind in listOf("chicken", "dog", "pig")) {
            val coats = (1..24).map { DomesticAnimalMesh.coat(kind, it).body }.distinct()
            assertTrue("$kind coats=${coats.size}", coats.size >= 3)
        }
    }

    @Test fun headDipCycles() {
        var sawLow = false; var sawHigh = false
        for (i in 0..200) {
            val d = DomesticAnimalMesh.headDip("chicken", i * 0.05f, 7)
            assertTrue(d in 0f..1f)
            if (d > 0.8f) sawLow = true
            if (d < 0.1f) sawHigh = true
        }
        assertTrue(sawLow && sawHigh)
    }

    @Test fun personV2FivePartsAndVariation() {
        val a = PersonMeshV2.buildPersonParts(0xFF5A6E7E, 0xFFD8B878, "斗笠", 1f, true,
            variantSeed = 101)
        assertEquals(5, a.size)
        a.forEach { assertEquals("glTF", String(it.copyOfRange(0, 4))) }
        // 同身份不同 seed: 衣纹/配饰派生不同, 网格字节不得全同
        val variants = (1..12).map {
            PersonMeshV2.buildPersonParts(0xFF5A6E7E, 0xFFD8B878, "幞头", 1f, false,
                variantSeed = it * 37)[0].size
        }.distinct()
        assertTrue("variants=$variants", variants.size >= 4)
        // 男女/帽型不崩
        for (hat in listOf("斗笠", "官帽", "儒巾", "幞头", "道髻", "束发", "白发", "光头", "总角", "发髻"))
            assertEquals(5, PersonMeshV2.buildPersonParts(0xFF5A6E7E, 0xFFD8B878, hat, 0.9f,
                false, female = hat == "发髻", variantSeed = 5, weapon = hat == "束发").size)
    }
}
