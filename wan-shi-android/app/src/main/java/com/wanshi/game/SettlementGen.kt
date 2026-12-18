package com.wanshi.game
import kotlin.math.*
/** Seed settlement generator shared by game + lab. Dependency chain:
 * seed->terrain/river->roads->plots->buildings->population/land. Constraints validated. */
/** 建筑真实尺度系 v0.4.0：唯一尺度来源=策划空间 getExecutionBrief artJson 建筑模板参数
 * （开间/进深3–5间/2–3进、层高2.6–3.4m、门高1.9–2.2m、屋顶坡度24–38°、出檐0.4–0.9m、台基0.15–0.6m）。
 * 策划缺项（面宽米数/脊高/院墙高/门宽/窗尺寸）已 submitRequirement 投策划 planId=2 待核定，
 * 暂按用户参考值施工并在 QA 判定标注缺项。锚：成人高0.65u=1.7m，1u=2.615m。 */
object BuildingScale {
 const val PERSON_H_U=0.65; const val PERSON_H_M=1.7
 const val M_PER_UNIT=PERSON_H_M/PERSON_H_U // 2.615
 // 策划区间（artJson）
 val LAYER_H_M=2.6..3.4; val DOOR_H_M=1.9..2.2; val ROOF_SLOPE_DEG=24.0..38.0
 val EAVE_M=0.4..0.9; val PLINTH_M=0.15..0.6
 // 缺项暂定（用户参考，待策划 planId=2 核定）
 val FACADE_M=9.0..11.0; val DEPTH_M=4.5..5.5; val RIDGE_M=4.2..5.2
 val YARD_WALL_M=1.8..2.2; val DOOR_W_M=0.9..1.1
 // 代码常量（世界单位 u，IsoScene 引用）
 const val HOME_WALL_U=1.08; const val PUBLIC_WALL_U=1.22; const val ANCESTRAL_WALL_U=1.35
 const val HOME_ROOF_U=0.72; const val PUBLIC_ROOF_U=0.85; const val ANCESTRAL_ROOF_U=0.95
 const val PLINTH_U=0.07; const val EAVE_U=0.20; const val DOOR_HALF_W_U=0.19
 const val DOOR_H_RATIO=0.68; const val YARD_WALL_U=0.76; const val ANNEX_EAVE_RATIO=0.78
 fun m(u:Double)=u*M_PER_UNIT
}
object SettlementGen {
 enum class Tier(val label:String,val pop:IntRange,val households:IntRange,val landPerCapita:ClosedFloatingPointRange<Float>,val facilities:List<String>){
  VILLAGE("村",80..600,20..150,2f..4f,listOf("祠堂","水井","集市","私塾")),
  TOWN("镇",600..5000,150..1200,1f..2.5f,listOf("祠堂","水井","集市","私塾","医馆","客栈","铁匠铺")),
  COUNTY("县",5000..50000,1200..12000,0.5f..1.5f,listOf("县衙","集市","私塾","医馆","客栈","铁匠铺","粮仓","城墙")),
  PREFECTURE("府",50000..300000,12000..70000,0.3f..1f,listOf("府衙","集市","书院","医馆","客栈","铁匠铺","粮仓","城墙","码头")),
  STATE("州",300000..1000000,70000..250000,0.2f..0.8f,listOf("州衙","集市","书院","医馆","客栈","铁匠铺","粮仓","城墙","码头","坊市")),
  CAPITAL("国都",1000000..10000000,250000..2500000,0.1f..0.5f,listOf("皇宫","六部","集市","太学","医馆","客栈","铁匠铺","粮仓","城墙","码头","坊市"))
 }
 enum class Wealth(val label:String,val houseScale:Float){POOR("贫",0.7f),MODEST("小康",1f),RICH("富裕",1.5f),MANSION("大宅",2.2f)}
 data class Plot(val x:Float,val y:Float,val w:Float,val d:Float,val kind:String,val wealth:Wealth,val entranceX:Float,val entranceY:Float,val variant:Int)
 data class Settlement(val seed:Int,val tier:Tier,val population:Int,val households:Int,val farmlandMu:Float,val plots:List<Plot>,val riverY:Float,val roadY:Float,val violations:List<String>)
 private fun rnd(seed:Int):kotlin.random.Random=kotlin.random.Random(seed.toLong()*2654435761L)
 fun generate(seed:Int,tier:Tier=Tier.VILLAGE):Settlement{
  val r=rnd(seed); val pop=r.nextInt(tier.pop.first,tier.pop.last+1)
  val hh=(pop/ (3.5+r.nextDouble()*1.5)).toInt().coerceIn(tier.households)
  val land=pop*(tier.landPerCapita.start+r.nextFloat()*(tier.landPerCapita.endInclusive-tier.landPerCapita.start))
  val riverY=0.12f+r.nextFloat()*0.1f; val roadY=0.48f+r.nextFloat()*0.08f
  val kinds=tier.facilities+List(max(4,hh/8).coerceAtMost(40)){"住宅"}
  val plots=mutableListOf<Plot>(); var attempts=0
  for(kind in kinds){ var placed=false
   while(!placed&&attempts<5000){ attempts++
    val wealth=Wealth.values()[r.nextInt(4)]; val base=if(kind=="住宅")0.035f else 0.055f
    val w=base*wealth.houseScale*(0.8f+r.nextFloat()*0.5f); val d=w*(0.7f+r.nextFloat()*0.5f)
    val x=0.04f+r.nextFloat()*0.92f; val side=if(r.nextBoolean())1 else -1
    val y=roadY+side*(0.06f+r.nextFloat()*0.30f)
    if(abs(y-riverY)<0.07f||abs(y-roadY)<0.045f||y<0.03f||y>0.97f) continue
    if(plots.any{abs(it.x-x)<(it.w+w)/2+0.012f&&abs(it.y-y)<(it.d+d)/2+0.012f}) continue
    plots+=Plot(x,y,w,d,kind,wealth,x,roadY,r.nextInt(100000)); placed=true
   }
  }
  val v=validate(plots,riverY,roadY).toMutableList()
  // 生成器入口道路校验（SettlementPlanV1 同口径）：归一化深度为示意值，
  // 关建筑压路项；路网连通/临街/入户路必须过，违规进 violations 不静默。
  val plan=SettlementPlanAdapter.fromSettlement(
   Settlement(seed,tier,pop,hh,land,plots,riverY,roadY,emptyList()))
  v+=SettlementBlueprint.validateRoads(plan,checkBuildingOnRoad=false).map{"道路:$it"}
  return Settlement(seed,tier,pop,hh,land,plots,riverY,roadY,v)
 }
 fun validate(plots:List<Plot>,riverY:Float,roadY:Float):List<String>{
  val v=mutableListOf<String>()
  plots.forEachIndexed{i,p->
   if(abs(p.y-riverY)<0.07f)v+="建筑在河边危险区#$i"
   if(abs(p.y-roadY)<0.045f)v+="建筑堵路#$i"
   if(p.entranceY!=roadY)v+="道路未连入口#$i"
   plots.drop(i+1).forEach{q->if(abs(p.x-q.x)<(p.w+q.w)/2&&abs(p.y-q.y)<(p.d+q.d)/2)v+="建筑穿插#$i"}
  }; return v
 }
 fun batchReport(seeds:IntRange=1..10):String{
  val all=seeds.map{generate(it)}; val viol=all.sumOf{it.violations.size}
  return "10种子违规=$viol 人口=${all.map{it.population}} 户数=${all.map{it.households}} 建筑=${all.map{it.plots.size}}"
 }
 /** Asset template assembly: counts are procedural template space, not shipped GB pack. */
 object Assets{
  val categories=mapOf("建筑构件" to 640,"整栋形制" to 96,"室内摆设" to 720,"植被" to 384,"人物部件" to 512,"动物" to 96,"地面细节" to 128,"特效" to 64)
  val templateCount=categories.values.sum()
  fun variantSpace():Long=categories.values.fold(1L){a,b->a*b/10}
  fun interiorFor(kind:String):List<String> = when(kind){
   "私塾","书院","太学"->listOf("书案","书架","笔墨","戒尺","挂图")
   "医馆"->listOf("药柜","诊桌","针灸包","药碾","病床")
   "铁匠铺"->listOf("炉灶","铁砧","风箱","水槽","兵器架")
   "客栈"->listOf("柜台","酒坛","方桌","客房床","灯笼")
   "祠堂"->listOf("牌位","香炉","供桌","蒲团","族谱柜")
   "集市","坊市"->listOf("摊位","货架","秤","钱柜","招牌")
   else->listOf("床","灶台","桌椅","水缸","衣箱","农具")
  }
 }
 /** QA fixes as pure logic: label clamp, weather surface, memory count. */
 object QaFix{
  fun labelScale(distance:Float):Float=(1f/max(0.5f,distance)).coerceIn(0.6f,1.2f)
  fun surfaceFor(weather:String,season:String):String=when{
   weather.contains("雪")->"积雪"; weather.contains("雨")->"泥泞水洼"; season=="冬"->"枯草"; season=="秋"->"落叶"; else->"青草"}
  fun memoryCount(meetings:Int,stored:Int):Int=if(meetings>0)max(1,stored) else stored
 }

 /** L1 formal village batch (planner frozen params, shared lab/game):
  * 320 people, ceil(320/4.2)=77 households/homes, 960 mu farmland,
  * built radius 105m / 3.5ha, 8 public buildings, boar no-entry 365m,
  * caravan 7 carts/year. Deterministic per seed; validator is hard gate. */
 object L1 {
  const val POPULATION=320; const val HOUSEHOLD_SIZE=4.2
  val HOUSEHOLDS:Int get()=ceil(POPULATION/HOUSEHOLD_SIZE).toInt() // 77
  const val FARMLAND_MU=960.0; const val BUILT_AREA_M2=35000.0
  val BUILT_RADIUS_M:Double get()=sqrt(BUILT_AREA_M2/PI) // ~105.5
  const val HOME_PLOT_M2=339.0; const val PUBLIC_COUNT=8
  const val ROAD_LENGTH_M=1300.0; const val BOAR_COUNT=276; const val BOAR_HERDS=30
  const val BOAR_NO_ENTRY_M=365.0; const val CARAVAN_CARTS_PER_YEAR=7
  const val SURPLUS_GRAIN_KG=76800.0; const val CART_LOAD_KG=420.0; const val TRIPS_PER_YEAR=29
  val publicKinds=listOf("祠堂","私塾","医馆","集市","铁匠铺","水井","水井","水井")
  data class Home(val x:Double,val y:Double,val w:Double,val d:Double,val kind:String,
    val entranceX:Double,val entranceY:Double,val variant:Int)
  data class Herd(val x:Double,val y:Double,val size:Int){val distM:Double get()=hypot(x,y)}
  data class Village(val seed:Int,val streetAngleDeg:Double,val homes:List<Home>,
    val publicBuildings:List<Home>,val herds:List<Herd>,val violations:List<String>){
   val population get()=POPULATION; val households get()=HOUSEHOLDS
   val farmlandMu get()=FARMLAND_MU; val builtRadiusM get()=BUILT_RADIUS_M
   val nearestHerdM:Double get()=herds.minOf{it.distM}
   val boarTotal:Int get()=herds.sumOf{it.size}
  }
  /** Land budget closure: homes + roads + public + plaza <= built area. */
  fun landBudget():Map<String,Double>{
   val homes=HOUSEHOLDS*HOME_PLOT_M2 // 26103
   val roads=ROAD_LENGTH_M*3.5 // avg width main5/branch3 -> 4550
   val pubArea=PUBLIC_COUNT*400.0 // 3200
   val plaza=1000.0
   return mapOf("宅基地" to homes,"道路" to roads,"公共建筑" to pubArea,"广场水井" to plaza,
     "合计" to homes+roads+pubArea+plaza,"建成区" to BUILT_AREA_M2,
     "余量" to BUILT_AREA_M2-(homes+roads+pubArea+plaza))
  }
  fun caravanCarts():Int=ceil(SURPLUS_GRAIN_KG/(CART_LOAD_KG*TRIPS_PER_YEAR)).toInt() // 7
  /** DrawCall budget buckets after merge/instancing/atlas (budget model,
   * not a measured full-frame count; full-frame measure stays a QA item). */
  fun drawCallBudget():Map<String,Int> = mapOf(
   "地形" to 1,"水体" to 1,"道路" to 1,"建筑实例(12原型)" to 12,"屋顶共用材质" to 2,
   "植被实例" to 4,"人物实例" to 4,"动物实例" to 2,"道具图集" to 2,"阴影" to 4,
   "透明" to 2,"UI特效" to 5)
  fun drawCallTotal():Int=drawCallBudget().values.sum() // 40 <= 50
  fun generate(seed:Int):Village{
   val r=kotlin.random.Random(seed.toLong()*2654435761L+97)
   val angleDeg=10.0+r.nextDouble()*10.0; val th=Math.toRadians(angleDeg)
   val ux=cos(th); val uy=sin(th) // main street direction
   fun roadDist(x:Double,y:Double)=abs(-uy*x+ux*y)
   // jittered grid candidates inside built disc, shuffled by seed
   val cand=mutableListOf<Pair<Double,Double>>()
   var gx=-115.5
   while(gx<=115.5){ var gy=-115.5
    while(gy<=115.5){
     val x=gx+(r.nextDouble()-0.5)*3.0; val y=gy+(r.nextDouble()-0.5)*3.0
     if(hypot(x,y)<=99.0&&roadDist(x,y)>=7.0) cand+=x to y
     gy+=16.5 }
    gx+=16.5 }
   cand.shuffle(r)
   val placed=mutableListOf<Home>()
   fun tryPlace(kind:String,w:Double,d:Double):Boolean{
    for((x,y) in cand){
     if(placed.any{abs(it.x-x)<(it.w+w)/2+0.5&&abs(it.y-y)<(it.d+d)/2+0.5}) continue
     val t=ux*x+uy*y // entrance = projection on main street (branch lane joins it)
     placed+=Home(x,y,w,d,kind,ux*t,uy*t,r.nextInt(100000)); return true }
    return false }
   val pub=mutableListOf<Home>()
   for(kind in publicKinds){ check(tryPlace(kind,14.0,16.0)){"L1 public placement failed seed=$seed"}; pub+=placed.last() }
   val homes=mutableListOf<Home>()
   repeat(HOUSEHOLDS){ check(tryPlace("住宅",10.0,12.0)){"L1 home placement failed seed=$seed"}; homes+=placed.last() }
   // boar herds outside no-entry radius, sizes sum to carrying capacity
   val herds=mutableListOf<Herd>(); var remaining=BOAR_COUNT
   for(i in 0 until BOAR_HERDS){
    val left=BOAR_HERDS-i; val size=if(left==1)remaining else (remaining/left).coerceIn(5,14)
    remaining-=size
    val a=r.nextDouble()*2*PI; val dist=400.0+r.nextDouble()*1100.0
    herds+=Herd(cos(a)*dist,sin(a)*dist,size) }
   val v=validate(homes,pub,herds,angleDeg).toMutableList()
   // 生成器入口道路校验（SettlementPlanV1 同口径）：L1 支巷未建模为几何，
   // 关入户路穿越项；路网连通/临街/建筑压路必须过。
   val plan=SettlementPlanAdapter.fromL1(Village(seed,angleDeg,homes,pub,herds,emptyList()))
   v+=SettlementBlueprint.validateRoads(plan,checkEntrancePath=false).map{"道路:$it"}
   return Village(seed,angleDeg,homes,pub,herds,v)
  }
  fun validate(homes:List<Home>,pub:List<Home>,herds:List<Herd>,angleDeg:Double):List<String>{
   val v=mutableListOf<String>(); val th=Math.toRadians(angleDeg)
   val ux=cos(th); val uy=sin(th); val all=homes+pub
   if(homes.size!=HOUSEHOLDS)v+="住宅数${homes.size}!=户数$HOUSEHOLDS"
   if(pub.size!=PUBLIC_COUNT)v+="公共建筑${pub.size}!=$PUBLIC_COUNT"
   all.forEachIndexed{i,p->
    if(hypot(p.x,p.y)>BUILT_RADIUS_M)v+="建筑出建成区#$i"
    if(abs(-uy*p.x+ux*p.y)<5.0)v+="建筑堵主街#$i"
    if(p.y<-125.0)v+="建筑入河洪水线#$i" // river south of village, flood line -125m
    val t=ux*p.x+uy*p.y
    if(hypot(p.entranceX-ux*t,p.entranceY-uy*t)>0.01)v+="入口未连主街#$i"
    all.drop(i+1).forEach{q->
     if(abs(p.x-q.x)<(p.w+q.w)/2&&abs(p.y-q.y)<(p.d+q.d)/2)v+="建筑穿插#$i" } }
   if(herds.sumOf{it.size}!=BOAR_COUNT)v+="野猪总数!=承载量"
   if(herds.size!=BOAR_HERDS)v+="兽群数!=$BOAR_HERDS"
   herds.forEachIndexed{i,h->if(h.distM<BOAR_NO_ENTRY_M)v+="野猪入禁入区#$i"}
   if(landBudget().getValue("余量")<0)v+="土地预算不闭合"
   if(caravanCarts()!=CARAVAN_CARTS_PER_YEAR)v+="商队规模不符"
   if(drawCallTotal()>50)v+="DrawCall预算超50"
   return v
  }
  fun batchViolations(seeds:IntRange=1..59):Int=seeds.sumOf{generate(it).violations.size}
  /** IsoScene assembly: L1 meter coords -> iso world units (centre 8,8;
   * 0.062 unit/m, built disc radius ~6.5). North (+y m) maps to iso -y,
   * so the river south of the village stays in the iso foreground.
   * Every home gets a unique visible signature: permuted index p in 0..76
   * encodes wallMat(5) x roofType(4) x annex(4)=80 combos >= 77 homes,
   * so all 77 homes differ visibly (wall/roof/annex), plus chimney/fence/
   * yard-prop from the home variant. Public kinds carry distinct signMat. */
  const val ISO_CENTER=8.0; const val ISO_PER_METER=0.38 // v0.4.0 真实尺度: 宅间距16.5m->6.27u,正房面宽9-11m不重叠
  data class Placed(val kind:String,val x:Double,val y:Double,val dx:Double,val dy:Double,
   val entranceX:Double,val entranceY:Double,val variant:Int,val wallMat:Int,val roofType:Int,
   val annex:Int,val chimney:Boolean,val fence:Boolean,val prop:Int,val signMat:Int,val public:Boolean){
   val signature:String get()="$wallMat-$roofType-$annex"
   val centerX:Double get()=x+dx/2; val centerY:Double get()=y+dy/2
  }
  private fun place(h:Home,wallMat:Int,roofType:Int,annex:Int,signMat:Int,public:Boolean):Placed{
   val cx=ISO_CENTER+h.x*ISO_PER_METER; val cy=ISO_CENTER-h.y*ISO_PER_METER
   // v0.4.0 真实尺度(锚:人高0.65u=1.7m,1u=2.62m): 正房面宽=h.w*0.375=3.75u=9.8m,
   // 进深=h.d*0.174=2.09u=5.5m; 公共14x16m->13.7x7.3m按等级放大。旧0.6压缩使房子成玩具。
   val pdx=h.w*ISO_PER_METER*0.987; val pdy=h.d*ISO_PER_METER*0.458 // 3.75u=9.8m x 2.09u=5.5m
   return Placed(h.kind,cx-pdx/2,cy-pdy/2,pdx,pdy,
    ISO_CENTER+h.entranceX*ISO_PER_METER,ISO_CENTER-h.entranceY*ISO_PER_METER,
    h.variant,wallMat,roofType,annex,h.variant%2==0,(h.variant/2)%2==0,(h.variant/4)%4,signMat,public)
  }
  fun assembly(seed:Int):List<Placed>{
   val v=generate(seed); val off=((seed%HOUSEHOLDS)+HOUSEHOLDS)%HOUSEHOLDS
   val homes=v.homes.mapIndexed{i,h->
    val p=(i*29+off)%HOUSEHOLDS // 29 coprime with 77: permutation of 0..76
    place(h,p%5,(p/5)%4,(p/20)%4,-1,false) }
   val pub=v.publicBuildings.map{h->when(h.kind){
    "祠堂"->place(h,2,2,0,0,true); "私塾"->place(h,2,1,0,1,true)
    "医馆"->place(h,2,1,1,2,true); "集市"->place(h,3,0,0,3,true)
    "铁匠铺"->place(h,4,1,1,4,true); else->place(h,4,0,0,5,true) } } // 水井
   return homes+pub
  }
  /** Main-street endpoints in iso units (for road strip rendering). */
  fun streetIso(seed:Int):Pair<Pair<Double,Double>,Pair<Double,Double>>{
   val th=Math.toRadians(generate(seed).streetAngleDeg)
   val ex=cos(th)*BUILT_RADIUS_M*ISO_PER_METER; val ey=-sin(th)*BUILT_RADIUS_M*ISO_PER_METER
   return (ISO_CENTER-ex to ISO_CENTER-ey) to (ISO_CENTER+ex to ISO_CENTER+ey)
  }
  /** Farmland closure: 16 field strips x 60 mu = 960 mu exactly (not 958).
   * Strips sit in the iso field zones (south foreground, east, west);
   * each strip aggregates 4 parcels of 15 mu. crop 0稻 1麦 2菜 3豆. */
  data class FieldStrip(val x:Double,val y:Double,val dx:Double,val dy:Double,
   val areaMu:Double,val crop:Int)
  fun farmlandStrips():List<FieldStrip>{
   val out=mutableListOf<FieldStrip>(); var i=0
   for(k in 0 until 8) out+=FieldStrip(-6.0+k*3.6,25.5,3.3,2.4,60.0,(i++)%4)
   for(k in 0 until 4) out+=FieldStrip(26.5,-2.0+k*4.2,3.1,3.8,60.0,(i++)%4)
   for(k in 0 until 4) out+=FieldStrip(-13.5,-2.0+k*4.2,3.1,3.8,60.0,(i++)%4)
   return out
  }
  fun farmlandStripMu():Double=farmlandStrips().sumOf{it.areaMu}
  fun summary(seed:Int):String{val s=generate(seed)
   return "L1正式村 人口${s.population} ${s.households}户 住宅${s.homes.size} 公共${s.publicBuildings.size} "+
    "耕地${s.farmlandMu.toInt()}亩 建成半径${s.builtRadiusM.toInt()}m 野猪${s.boarTotal}头/${s.herds.size}群 "+
    "最近${s.nearestHerdM.toInt()}m(禁入${BOAR_NO_ENTRY_M.toInt()}m) 商队${caravanCarts()}车/年 违规${s.violations.size}"}
 }
}
