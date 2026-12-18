package com.wanshi.game.blackboard

/** 黑板15条移植组3：建筑细节/人物分模/步态防漂移参数（种子批量样本参数入源码，非手搓单个）。
 * 参照真机九图：建筑无细节、人物一个模子、动作僵尸漂移。预览图不入游戏，验收须真3D同街截图。 */
object SceneCharParams {
    data class Shop(val id:String,val type:String,val wealth:Int,val floors:Int,val floorHM:Float,val doorHM:Float,val roofSlopeDeg:Float,val detailCount:Int)
    data class CharVariant(val id:String,val archetype:String,val occupation:String,val heightM:Float,val shoulderRatio:Float,val headRatio:Float,val hair:String,val pattern:String,val hash:String)
    val shops=listOf(
        Shop("S1-1","糕饼铺",1,1,2.82f,2.1f,26.1f,17),
        Shop("S1-2","茶馆",1,1,2.77f,1.91f,37.2f,17),
        Shop("S1-3","酒肆",0,1,3.17f,1.93f,36.8f,18),
        Shop("S2-1","杂货铺",2,2,2.8f,2.19f,31.3f,19),
        Shop("S2-2","书坊",1,1,3.26f,2.16f,26.9f,18),
        Shop("S2-3","布庄",1,1,3.16f,1.97f,32.4f,19),
        Shop("S3-1","书坊",2,2,3.06f,1.97f,31.0f,19),
        Shop("S3-2","糕饼铺",1,1,3.09f,2.1f,27.9f,15),
        Shop("S3-3","药铺",1,1,3.26f,2.16f,30.6f,18),
        Shop("S4-1","茶馆",0,1,2.72f,2.14f,32.1f,16),
        Shop("S4-2","糕饼铺",2,2,2.75f,2.12f,32.8f,20),
        Shop("S4-3","铁匠铺",2,2,3.31f,2.02f,31.7f,20)
    )
    val characters=listOf(
        CharVariant("C01","修长","农户",1.846f,0.24f,0.124f,"发髻","条纹","3204170f52"),
        CharVariant("C02","魁梧","行商",1.814f,0.281f,0.131f,"束发","暗纹","42cf2d2568"),
        CharVariant("C03","清瘦","读书人",1.718f,0.223f,0.14f,"披发","素面","1e3d6848a8"),
        CharVariant("C04","魁梧","猎户",1.807f,0.291f,0.129f,"包头巾","圆点","4b1e921807"),
        CharVariant("C05","魁梧","落魄修士",1.867f,0.291f,0.133f,"短发","暗纹","ef169ac5b7"),
        CharVariant("C06","敦实","铁匠",1.634f,0.264f,0.148f,"双髻","素面","be402613fe"),
        CharVariant("C07","修长","茶馆掌柜",1.749f,0.248f,0.129f,"发髻","素面","6b04df7d03"),
        CharVariant("C08","敦实","渔妇",1.593f,0.276f,0.146f,"束发","暗纹","c169b2c309"),
        CharVariant("C09","清瘦","镖师",1.682f,0.232f,0.14f,"披发","条纹","9e58cc9eef"),
        CharVariant("C10","清瘦","药农",1.67f,0.237f,0.135f,"包头巾","圆点","6b9b7170c6"),
        CharVariant("C11","敦实","绣娘",1.606f,0.256f,0.148f,"短发","暗纹","67bb6ffce8"),
        CharVariant("C12","修长","老翁",1.77f,0.24f,0.122f,"双髻","条纹","a602b98463")
    )
    // 步态门禁：支撑脚世界滑移≈0、摆动净空0.13m、摆臂反相0.5周期、根速=步长×步频
    const val GAIT_STEP_LEN_M=0.72f; const val GAIT_STEP_FREQ_HZ=1.875f
    const val GAIT_CLEARANCE_M=0.13f; const val GAIT_BOB_M=0.035f; const val GAIT_ARM_PHASE=0.5f
    fun gaitRootSpeedMs()=GAIT_STEP_LEN_M*GAIT_STEP_FREQ_HZ
    fun shopsPass()=shops.size==12 && shops.all{it.detailCount>=12 && it.floorHM in 2.6f..3.4f && it.doorHM in 1.9f..2.2f && it.roofSlopeDeg in 24f..38f} && shops.map{it.wealth}.toSet().size==3
    fun charsPass()=characters.size==12 && characters.map{it.hash}.toSet().size==12 && characters.map{it.archetype}.toSet().size>=4 && (characters.maxOf{it.heightM}-characters.minOf{it.heightM})>=0.18f
}
