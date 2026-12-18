package com.wanshi.game.blackboard

/** 黑板15条移植组5：物品真可用+HUD布局参数。显示价=成交价同源，材料不可用给原因。
 * 参照真机九图：物品不能用、系统界面不像正常游戏。验收须进游戏背包/商店/HUD截图。 */
object ItemHudEngine {
    const val SELL_RATIO=0.6f
    data class Item(val id:String,val name:String,val category:String,val priceBuy:Int,val priceSell:Int,val usable:Boolean,val useAction:String,val stackMax:Int,val consumeOnUse:Boolean){
        val displayPriceBuy get()=priceBuy; val displayPriceSell get()=priceSell
    }
    val items=listOf(
        Item("food_mantou","馒头","food",3,1,true,"eat",99,true),
        Item("food_shaobing","烧饼","food",5,3,true,"eat",99,true),
        Item("food_rougan","肉干","food",18,10,true,"eat",50,true),
        Item("food_jiu","米酒","food",12,7,true,"drink",20,true),
        Item("food_cha","粗茶","food",4,2,true,"drink",50,true),
        Item("food_lingguo","灵果","food",120,72,true,"eat",20,true),
        Item("med_jinchuang","金疮药","medicine",25,15,true,"apply",50,true),
        Item("med_huichun","回春丹","medicine",90,54,true,"take",30,true),
        Item("med_jiedu","解毒丸","medicine",40,24,true,"take",30,true),
        Item("med_buqi","补气散","medicine",60,36,true,"take",30,true),
        Item("med_tili","大力丸","medicine",35,21,true,"take",30,true),
        Item("med_ningxin","宁心香","medicine",45,27,true,"burn",20,true),
        Item("tool_futou","斧头","tool",80,48,true,"equip",1,false),
        Item("tool_chutou","锄头","tool",60,36,true,"equip",1,false),
        Item("tool_yugan","鱼竿","tool",50,30,true,"equip",1,false),
        Item("tool_huozhezi","火折子","tool",8,4,true,"use",10,false),
        Item("tool_shengzi","麻绳","tool",6,3,true,"use",50,false),
        Item("tool_denglong","灯笼","tool",20,12,true,"equip",1,false),
        Item("wpn_mujian","木剑","weapon",30,18,true,"equip",1,false),
        Item("wpn_tiedao","铁刀","weapon",150,90,true,"equip",1,false),
        Item("wpn_gong","猎弓","weapon",180,108,true,"equip",1,false),
        Item("arm_buyi","布衣","armor",40,24,true,"equip",1,false),
        Item("arm_pijia","皮甲","armor",220,132,true,"equip",1,false),
        Item("arm_mianao","棉袄","armor",70,42,true,"equip",1,false),
        Item("mat_mutou","木材","material",2,1,false,"",99,false),
        Item("mat_tiekuang","铁矿石","material",9,5,false,"",99,false),
        Item("mat_yaocao","药草","material",7,4,false,"",99,false),
        Item("mat_shoupo","兽皮","material",15,9,false,"",50,false),
        Item("mat_lingshi","下品灵石","material",100,60,true,"absorb",99,true),
        Item("mat_yan","粗盐","material",4,2,false,"",99,false),
        Item("book_sanzijing","三字经","book",15,9,true,"read",5,false),
        Item("book_nongshu","农书","book",35,21,true,"read",5,false),
        Item("book_tuna","吐纳诀","book",200,120,true,"read",1,false),
        Item("book_ditu","县境舆图","book",25,15,true,"read",1,false),
        Item("book_xin","家书","book",0,0,true,"read",1,false),
        Item("book_zhangben","账本","book",10,6,true,"read",5,false)
    )
    private val byId=items.associateBy{it.id}
    fun item(id:String)=byId[id]
    /** 买：返回(成功,扣文,原因)；显示价即成交价。 */
    fun buy(id:String,count:Int,money:Int):Triple<Boolean,Int,String>{val it=byId[id]?:return Triple(false,0,"无此物品"); if(it.priceBuy<=0)return Triple(false,0,"不可买卖"); val cost=it.priceBuy*count; return if(money<cost)Triple(false,0,"钱不够还差${cost-money}文") else Triple(true,cost,"买入${it.name}×$count")}
    fun sell(id:String,count:Int):Triple<Boolean,Int,String>{val it=byId[id]?:return Triple(false,0,"无此物品"); if(it.priceSell<=0)return Triple(false,0,"不可买卖"); return Triple(true,it.priceSell*count,"卖出${it.name}×$count")}
    fun use(id:String):Pair<Boolean,String>{val it=byId[id]?:return false to "无此物品"; return if(it.usable) true to "使用${it.name}:${it.useAction}" else false to "材料类不能直接使用:${it.name}"}
    // HUD归一化锚点：左摇杆/右普攻技能弧/右上地图菜单/左上状态/底部快捷栏，中央净空x0.30-0.70 y0.16-0.72
    data class HudEl(val name:String,val x:Float,val y:Float,val w:Float,val h:Float)
    val hud=listOf(HudEl("摇杆",0.02f,0.62f,0.18f,0.34f),HudEl("普攻",0.86f,0.66f,0.12f,0.20f),HudEl("技能弧",0.72f,0.52f,0.24f,0.18f),HudEl("小地图",0.86f,0.02f,0.12f,0.18f),HudEl("菜单",0.74f,0.02f,0.10f,0.10f),HudEl("状态条",0.02f,0.02f,0.24f,0.10f),HudEl("快捷栏",0.36f,0.90f,0.28f,0.08f),HudEl("帧率bug码",0.36f,0.01f,0.28f,0.04f))
    fun hudCenterClear()=hud.none{it.x<0.70f && it.x+it.w>0.30f && it.y<0.72f && it.y+it.h>0.16f}
}
