package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 宗门建筑群：实体布局/比例/准入。 */
class SectComplexTest {

    @Test fun deterministicAndCompleteAxis() {
        val a = SectComplex.generate("qingyun", 42, 3, 64)
        val b = SectComplex.generate("qingyun", 42, 3, 64)
        assertEquals(a.halls.map { it.seed }, b.halls.map { it.seed })
        for (kind in listOf(SectComplex.Kind.GATE, SectComplex.Kind.TRAINING,
            SectComplex.Kind.MAIN_HALL, SectComplex.Kind.ANCESTOR,
            SectComplex.Kind.SCRIPTURE, SectComplex.Kind.MISSION)) {
            assertEquals(1, a.of(kind).size)
        }
        assertEquals(8, a.of(SectComplex.Kind.DORM).size)   // 64人/8
        assertEquals(4, a.of(SectComplex.Kind.ARRAY_EYE).size)
    }

    @Test fun noOverlapAndRealProportions() {
        for (grade in 0..3) {
            val c = SectComplex.generate("jianzong", 7, grade, 40)
            for (i in c.halls.indices) for (j in i + 1 until c.halls.size) {
                assertFalse("grade=$grade ${c.halls[i].kind}/${c.halls[j].kind}",
                    c.halls[i].overlaps(c.halls[j]))
            }
            for (hall in c.halls) {
                assertTrue(hall.floorHeightM in 2.6..3.4)
                assertTrue(hall.doorHeightM in 1.9..2.2)
                assertTrue(hall.roofSlopeDeg in 24.0..38.0)
            }
        }
    }

    @Test fun specialtyWorkshopAndAccess() {
        val dan = SectComplex.generate("dangu", 1, 2, 16)
        assertEquals(1, dan.of(SectComplex.Kind.ALCHEMY).size)
        assertEquals(0, dan.of(SectComplex.Kind.FORGE).size)
        val c = SectComplex.generate("qingyun", 1, 3, 16)
        val gate = c.of(SectComplex.Kind.GATE).first()
        val scripture = c.of(SectComplex.Kind.SCRIPTURE).first()
        val ancestor = c.of(SectComplex.Kind.ANCESTOR).first()
        assertTrue(c.canEnter(gate, 0))
        assertFalse(c.canEnter(scripture, 1))
        assertTrue(c.canEnter(scripture, 2))
        assertFalse(c.canEnter(ancestor, 2))
    }

    @Test fun gradeScalesVolume() {
        val small = SectComplex.generate("sanxiu", 3, 0, 8)
        val big = SectComplex.generate("qingyun", 3, 3, 8)
        assertTrue(big.of(SectComplex.Kind.MAIN_HALL).first().widthM >
            small.of(SectComplex.Kind.MAIN_HALL).first().widthM)
        assertEquals(3, SectComplex.gradeOf("qingyun"))
        assertEquals(0, SectComplex.gradeOf("sanxiu"))
    }
}
