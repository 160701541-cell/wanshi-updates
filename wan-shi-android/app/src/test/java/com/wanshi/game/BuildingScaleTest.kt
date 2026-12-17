package com.wanshi.game
import org.junit.Assert.*; import org.junit.Test
import kotlin.math.atan
/** 尺度断言 v0.4.0：策划 artJson 区间为唯一来源，人高1.7m锚定，不过不许出包。 */
class BuildingScaleTest{
 @Test fun plannerRangesHold(){
  val b=BuildingScale
  assertEquals(1.7,b.m(b.PERSON_H_U),0.001)
  // 层高 策划2.6-3.4m（正房墙高，含抖动0.95-1.10）
  assertTrue(b.m(b.HOME_WALL_U*0.95) in b.LAYER_H_M)
  assertTrue(b.m(b.HOME_WALL_U*1.10) in b.LAYER_H_M)
  // 门高 策划1.9-2.2m，高于人头1.7
  val doorH=b.m(b.HOME_WALL_U*b.DOOR_H_RATIO)
  assertTrue("门高$doorH",doorH in b.DOOR_H_M); assertTrue(doorH>1.7)
  // 门宽 缺项暂定0.9-1.1m（策划planId=2待核定）
  assertTrue(b.m(b.DOOR_HALF_W_U*2) in b.DOOR_W_M)
  // 出檐 策划0.4-0.9m / 台基0.15-0.6m
  assertTrue(b.m(b.EAVE_U) in b.EAVE_M); assertTrue(b.m(b.PLINTH_U) in b.PLINTH_M)
  // 屋顶坡度 策划24-38°：atan(脊升/半进深+出檐)
  val home=SettlementGen.L1.assembly(7).first{!it.public}
  val slope=Math.toDegrees(atan(b.HOME_ROOF_U/(home.dy/2+b.EAVE_U)))
  assertTrue("坡度$slope",slope in b.ROOF_SLOPE_DEG)
  // 面宽/进深 缺项暂定9-11/4.5-5.5m（assembly组装尺寸，含渲染抖动）
  assertTrue("面宽${b.m(home.dx)}",b.m(home.dx*0.93) in b.FACADE_M&&b.m(home.dx*1.03) in b.FACADE_M)
  assertTrue("进深${b.m(home.dy)}",b.m(home.dy*0.88) in b.DEPTH_M&&b.m(home.dy) in b.DEPTH_M)
  // 脊高 缺项暂定4.2-5.2m，脊/人=2.5-3
  val ridge=b.m(b.PLINTH_U+b.HOME_WALL_U+b.HOME_ROOF_U)
  assertTrue("脊高$ridge",ridge in b.RIDGE_M)
  assertTrue("脊人比${ridge/1.7}",ridge/1.7 in 2.5..3.0)
  // 院墙 缺项暂定1.8-2.2m / 厢房檐>=2.2m
  assertTrue(b.m(b.YARD_WALL_U) in b.YARD_WALL_M)
  assertTrue(b.m(b.HOME_WALL_U*b.ANNEX_EAVE_RATIO+b.PLINTH_U)>=2.2)
  // 公共建筑按等级放大
  assertTrue(b.PUBLIC_WALL_U>b.HOME_WALL_U&&b.ANCESTRAL_WALL_U>b.PUBLIC_WALL_U)
 }
}
