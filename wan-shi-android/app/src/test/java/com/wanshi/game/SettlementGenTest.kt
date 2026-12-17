package com.wanshi.game
import org.junit.Assert.*; import org.junit.Test
class SettlementGenTest{
 @Test fun tenSeedsZeroViolations(){(1..10).forEach{val s=SettlementGen.generate(it);assertTrue("seed$it ${s.violations}",s.violations.isEmpty())}}
 @Test fun tiersStandards(){SettlementGen.Tier.values().forEach{t->val s=SettlementGen.generate(42,t);assertTrue(s.population in t.pop);assertTrue(s.households in t.households);assertTrue(s.farmlandMu>0)}}
 @Test fun layoutsDiffer(){assertNotEquals(SettlementGen.generate(1).plots.map{it.x},SettlementGen.generate(2).plots.map{it.x})}
 @Test fun interiorsDiffer(){assertNotEquals(SettlementGen.Assets.interiorFor("私塾"),SettlementGen.Assets.interiorFor("医馆"));assertTrue(SettlementGen.Assets.templateCount>2000)}
 @Test fun qaFixes(){assertTrue(SettlementGen.QaFix.labelScale(0.1f)<=1.2f);assertEquals("积雪",SettlementGen.QaFix.surfaceFor("雪","春"));assertEquals(1,SettlementGen.QaFix.memoryCount(1,0))}
 @Test fun l1FormalVillageExact(){val v=SettlementGen.L1.generate(7)
  assertEquals(320,v.population);assertEquals(77,v.households);assertEquals(77,v.homes.size)
  assertEquals(8,v.publicBuildings.size);assertEquals(960.0,v.farmlandMu,0.01)
  assertTrue(v.builtRadiusM in 104.0..107.0);assertEquals(276,v.boarTotal);assertEquals(30,v.herds.size)
  assertTrue(v.nearestHerdM>=365.0);assertEquals(7,SettlementGen.L1.caravanCarts())
  assertTrue(SettlementGen.L1.landBudget().getValue("余量")>=0)
  assertTrue(SettlementGen.L1.drawCallTotal()<=50);assertTrue(v.violations.isEmpty())}
 @Test fun l1FiftyNineSeedsZeroViolations(){assertEquals(0,SettlementGen.L1.batchViolations(1..59))}
 @Test fun l1LayoutsDifferBySeed(){assertNotEquals(
  SettlementGen.L1.generate(1).homes.map{it.x},SettlementGen.L1.generate(2).homes.map{it.x})}
 @Test fun l1Assembly85PlacedInIsoScene(){val a=SettlementGen.L1.assembly(7)
  assertEquals(85,a.size);assertEquals(77,a.count{!it.public});assertEquals(8,a.count{it.public})
  assertEquals(mapOf("祠堂" to 1,"私塾" to 1,"医馆" to 1,"集市" to 1,"铁匠铺" to 1,"水井" to 3),
   a.filter{it.public}.groupingBy{it.kind}.eachCount())
  val r=SettlementGen.L1.BUILT_RADIUS_M*SettlementGen.L1.ISO_PER_METER+0.6
  a.forEach{p->assertTrue("出建成区 ${p.kind}",kotlin.math.hypot(p.centerX-8,p.centerY-8)<=r)
   assertTrue(p.dx>0&&p.dy>0)}
  // 入口落在主街线上（支巷连通前提）
  val (sa,sb)=SettlementGen.L1.streetIso(7)
  val vx=sb.first-sa.first;val vy=sb.second-sa.second;val len=kotlin.math.hypot(vx,vy)
  a.forEach{p->val d=kotlin.math.abs((p.entranceX-sa.first)*vy-(p.entranceY-sa.second)*vx)/len
   assertTrue("入口离主街 $d",d<0.01)}}
 @Test fun l1HomesAllVisiblyDistinct77(){for(seed in listOf(1,7,42,999,54321)){
  val homes=SettlementGen.L1.assembly(seed).filter{!it.public}
  assertEquals(77,homes.size)
  assertEquals("seed$seed 住宅签名须77/77唯一",77,homes.map{it.signature}.toSet().size)
  homes.forEach{assertTrue(it.wallMat in 0..4&&it.roofType in 0..3&&it.annex in 0..3)}}}
 @Test fun l1FarmlandStripsSum960(){val s=SettlementGen.L1.farmlandStrips()
  assertEquals(16,s.size);assertEquals(960.0,SettlementGen.L1.farmlandStripMu(),0.001)
  assertEquals(SettlementGen.L1.FARMLAND_MU,SettlementGen.L1.farmlandStripMu(),0.001)
  s.forEach{assertEquals(60.0,it.areaMu,0.001);assertTrue(it.crop in 0..3)}}
 @Test fun l1AssemblyDeterministicAndSeedVaries(){
  assertEquals(SettlementGen.L1.assembly(7),SettlementGen.L1.assembly(7))
  assertNotEquals(SettlementGen.L1.assembly(7).map{it.x},SettlementGen.L1.assembly(8).map{it.x})}
 @Test fun l1MoreSeedsZeroViolations(){assertEquals(0,SettlementGen.L1.batchViolations(100..159))}
}
