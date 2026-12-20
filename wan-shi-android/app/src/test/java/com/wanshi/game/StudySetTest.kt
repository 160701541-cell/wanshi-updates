package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudySetTest {
    @Test fun drawerOpensTo38cmWithContents() {
        val s = StudySet.State()
        val r = StudySet.toggleDrawer(s, 0)
        assertTrue(r.ok)
        assertTrue(r.text.contains("铜钱五十文"))
        repeat(20) { StudySet.tickDrawers(s, 0.1f) }
        assertEquals(StudySet.DRAWER_MAX_OPEN_M, s.drawers[0].openM, 0.001f)
    }

    @Test fun drawerSlideIsAnimatedNotInstant() {
        val s = StudySet.State()
        StudySet.toggleDrawer(s, 0)
        StudySet.tickDrawers(s, 0.1f)
        assertTrue(s.drawers[0].openM in 0.01f..0.1f)
    }

    @Test fun lockedDrawerNeedsKeyOrPry() {
        val s = StudySet.State()
        assertFalse(StudySet.toggleDrawer(s, 2).ok)
        assertTrue(StudySet.toggleDrawer(s, 2, force = true).ok)
        assertEquals(1, s.drawers[2].pryMarks)
        assertFalse(s.drawers[2].locked)
    }

    @Test fun lockedDrawerOpensWithKeyNoMarks() {
        val s = StudySet.State()
        assertTrue(StudySet.toggleDrawer(s, 2, hasKey = true).ok)
        assertEquals(0, s.drawers[2].pryMarks)
    }

    @Test fun drawerTakePutAndTooFullCannotClose() {
        val s = StudySet.State()
        StudySet.toggleDrawer(s, 1)
        repeat(20) { StudySet.tickDrawers(s, 0.1f) }
        assertTrue(StudySet.takeFromDrawer(s, 1, "黄芪三钱").ok)
        assertFalse(StudySet.takeFromDrawer(s, 1, "黄芪三钱").ok)
        repeat(7) { StudySet.putIntoDrawer(s, 1, "杂物$it") }
        assertFalse(StudySet.toggleDrawer(s, 1).ok) // 太满关不上
    }

    @Test fun pourNeedsTiltAndWater() {
        val s = StudySet.State()
        assertFalse(StudySet.pour(s, 0, 10f, 2f).ok) // 倾斜不足
        val r = StudySet.pour(s, 0, 55f, 2f)
        assertTrue(r.ok)
        assertTrue(s.cupMl[0] > 50f)
        assertTrue(s.teapotMl < StudySet.TEAPOT_CAPACITY_ML)
        s.teapotMl = 0f
        assertFalse(StudySet.pour(s, 1, 55f, 2f).ok) // 空壶倒不出
    }

    @Test fun fullPotIsThreeCupsAndOverflowSpills() {
        val s = StudySet.State()
        StudySet.pour(s, 0, 65f, 10f)
        assertEquals(StudySet.CUP_CAPACITY_ML, s.cupMl[0], 0.1f)
        assertTrue(s.spillMl > 0f)
        StudySet.pour(s, 1, 65f, 10f)
        StudySet.pour(s, 2, 65f, 10f)
        assertEquals(0f, s.teapotMl, 0.1f)
    }

    @Test fun teaCoolsAndColdTeaGainsLess() {
        val s = StudySet.State()
        StudySet.pour(s, 0, 55f, 3f)
        val (_, hotGain) = StudySet.drinkTea(s, 0)
        StudySet.pour(s, 0, 55f, 3f)
        StudySet.tickCooling(s, 240f)
        assertTrue(s.teapotTempC < 45f)
        val (_, coldGain) = StudySet.drinkTea(s, 0)
        assertTrue(coldGain < hotGain)
    }

    @Test fun refillAndHeat() {
        val s = StudySet.State()
        s.teapotMl = 0f
        assertFalse(StudySet.heatTeapot(s).ok)
        StudySet.refillTeapot(s)
        assertEquals(StudySet.TEAPOT_CAPACITY_ML, s.teapotMl, 0.1f)
        assertTrue(StudySet.heatTeapot(s).ok)
        assertTrue(s.teapotTempC >= 90f)
    }

    @Test fun readBookPagesSimplifiedWithPlainAndUnlock() {
        val s = StudySet.State()
        val r1 = StudySet.readNextPage(s)
        assertTrue(r1.text.contains("人参"))
        assertTrue(r1.text.contains("白话"))
        assertTrue(r1.text.contains("采药成功率+10%"))
        assertEquals(2, s.knowledge)
        repeat(3) { StudySet.readNextPage(s) }
        assertEquals(4, s.bookPage)
        assertEquals(8, s.knowledge)
        assertTrue(s.unlocked.containsAll(listOf("人参", "黄芪", "当归", "甘草")))
        val done = StudySet.readNextPage(s)
        assertTrue(done.text.contains("读完了"))
        assertFalse(s.bookOpen)
    }

    @Test fun moveChairLegality() {
        val s = StudySet.State()
        val (bad, _) = StudySet.moveChair(s, 1.3f, -0.8f, 0f) // 顶书桌
        assertFalse(bad.ok)
        val (wall, _) = StudySet.moveChair(s, -2f, 0f, 0f) // 撞墙
        assertFalse(wall.ok)
        val (good, cost) = StudySet.moveChair(s, 0.6f, 0.5f, 0.5f)
        assertTrue(good.ok)
        assertTrue(cost >= 1)
        assertEquals(0.6f, s.chairDx, 0.001f)
    }

    @Test fun damageGradesAndRepair() {
        val s = StudySet.State()
        assertEquals(StudySet.DamageGrade.INTACT, StudySet.damageGrade(s, "茶壶"))
        StudySet.damage(s, "茶壶", 10)
        assertEquals(StudySet.DamageGrade.CRACKED, StudySet.damageGrade(s, "茶壶"))
        StudySet.damage(s, "茶壶", 12)
        assertEquals(StudySet.DamageGrade.CHIPPED, StudySet.damageGrade(s, "茶壶"))
        val r = StudySet.damage(s, "茶壶", 20)
        assertEquals(StudySet.DamageGrade.BROKEN, StudySet.damageGrade(s, "茶壶"))
        assertTrue(r.text.contains("碎"))
        assertTrue(StudySet.repair(s, "茶壶").ok)
        assertEquals(StudySet.DamageGrade.INTACT, StudySet.damageGrade(s, "茶壶"))
    }

    @Test fun dustAccumulatesFasterUnoccupiedAndCleaningWorks() {
        val lived = StudySet.State(); val empty = StudySet.State()
        StudySet.tickDust(lived, 10f, occupied = true, windowOpen = false)
        StudySet.tickDust(empty, 10f, occupied = false, windowOpen = true)
        assertTrue(empty.dust > lived.dust * 3f)
        assertTrue(StudySet.dustText(empty).contains("灰"))
        val before = empty.dust
        StudySet.clean(empty)
        assertTrue(empty.dust < before)
    }

    @Test fun encodeDecodeRoundTrip() {
        val s = StudySet.State()
        StudySet.toggleDrawer(s, 0)
        repeat(20) { StudySet.tickDrawers(s, 0.1f) }
        StudySet.takeFromDrawer(s, 0, "家书一封")
        StudySet.pour(s, 1, 55f, 2f)
        StudySet.readNextPage(s); StudySet.readNextPage(s)
        StudySet.moveChair(s, 0.6f, 0.5f, 0.5f)
        StudySet.damage(s, "花瓶", 25)
        StudySet.tickDust(s, 5f, occupied = false, windowOpen = true)
        val back = StudySet.decode(StudySet.encode(s))
        assertEquals(s.drawers[0].openM, back.drawers[0].openM, 0.001f)
        assertEquals(listOf("铜钱五十文"), back.drawers[0].contents)
        assertTrue(back.drawers[2].locked)
        assertEquals(s.teapotMl, back.teapotMl, 0.1f)
        assertEquals(s.cupMl[1], back.cupMl[1], 0.1f)
        assertEquals(2, back.bookPage)
        assertEquals(s.knowledge, back.knowledge)
        assertTrue(back.unlocked.contains("黄芪"))
        assertEquals(0.6f, back.chairDx, 0.001f)
        assertEquals(5, back.durability["花瓶"])
        assertEquals(s.dust, back.dust, 0.001f)
    }

    @Test fun decodeGarbageFallsBackToDefault() {
        val s = StudySet.decode(";;;===junk")
        assertEquals(StudySet.DRAWER_COUNT, s.drawers.size)
        assertEquals(StudySet.TEAPOT_CAPACITY_ML, s.teapotMl, 0.1f)
    }

    @Test fun snapshotReflectsState() {
        val s = StudySet.State()
        StudySet.toggleDrawer(s, 3)
        repeat(20) { StudySet.tickDrawers(s, 0.1f) }
        StudySet.readNextPage(s)
        val snap = StudySet.snapshot(s, teapotTiltDeg = 40f)
        assertEquals(StudySet.DRAWER_MAX_OPEN_M, snap.drawerOpenM[3], 0.001f)
        assertEquals(40f, snap.teapotTiltDeg, 0.001f)
        assertEquals(1f, snap.bookOpen01, 0.001f)
        assertEquals(1, snap.bookPage)
    }
}
