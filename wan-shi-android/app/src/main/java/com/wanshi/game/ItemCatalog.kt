package com.wanshi.game

import kotlin.math.absoluteValue

/**
 * Data-driven world item catalogue. Prices are regional reference values in silver taels,
 * not universal fixed sale prices; merchants and regions may later apply supply/demand modifiers.
 */
data class ItemDefinition(
    val name: String,
    val category: String,
    val basePrice: Int,
    val weight: Double,
    val rarity: String,
    val source: String,
    val use: String,
    val tradable: Boolean = true,
    val perishable: Boolean = false
)

object ItemCatalog {
    private val rows = """
粗粮饼|食物|2|0.3|常见|粮铺、农家|充饥|true|true
白面馒头|食物|3|0.2|常见|面铺|充饥|true|true
米饭|食物|2|0.3|常见|饭馆、农家|充饥|true|true
糙米|粮食|3|1.0|常见|粮行、农田|烹饪、储粮|true|false
白米|粮食|5|1.0|常见|粮行、农田|烹饪|true|false
小麦|粮食|3|1.0|常见|农田、粮行|磨粉|true|false
玉米|粮食|2|1.0|常见|农田|食用、饲料|true|false
黄豆|粮食|4|1.0|常见|农田、粮行|豆制品|true|false
绿豆|粮食|5|1.0|常见|农田、粮行|食用|true|false
红豆|粮食|5|1.0|常见|农田、粮行|食用|true|false
面粉|食材|4|1.0|常见|磨坊|烹饪|true|false
食盐|调料|6|0.5|常见|盐商|烹饪、腌制|true|false
粗糖|调料|8|0.5|常见|糖坊|烹饪|true|false
蜂蜜|食材|12|0.5|常见|蜂农、山林|食用、药用|true|true
菜油|食材|7|0.8|常见|油坊|烹饪|true|false
猪肉|肉类|8|0.8|常见|肉铺、猎户|烹饪|true|true
兽肉|肉类|5|0.8|常见|猎户、山林|烹饪|true|true
牛肉|肉类|12|0.8|少见|肉铺|烹饪|true|true
羊肉|肉类|11|0.8|少见|肉铺、牧户|烹饪|true|true
鸡肉|肉类|6|0.5|常见|农家、肉铺|烹饪|true|true
鸭肉|肉类|7|0.6|常见|农家、肉铺|烹饪|true|true
鹿肉|肉类|18|0.8|少见|猎户、山林|烹饪|true|true
兔肉|肉类|10|0.5|少见|猎户、山林|烹饪|true|true
鱼干|水产|9|0.3|常见|渔户、鱼行|储存、烹饪|true|false
鸡蛋|食材|2|0.1|常见|农家、蛋铺|烹饪|true|true
豆腐|食材|3|0.4|常见|豆腐坊|烹饪|true|true
豆干|食材|4|0.3|常见|豆腐坊|烹饪、储存|true|false
酸菜|食材|3|0.5|常见|农家、菜铺|烹饪|true|false
白菜|蔬菜|2|0.5|常见|菜农|烹饪|true|true
青菜|蔬菜|2|0.4|常见|菜农|烹饪|true|true
萝卜|蔬菜|2|0.6|常见|菜农|烹饪|true|true
土豆|蔬菜|3|0.6|常见|菜农|烹饪|true|true
南瓜|蔬菜|3|1.0|常见|菜农|烹饪|true|true
葱|调料|2|0.1|常见|菜农|调味|true|true
姜|调料|4|0.1|常见|菜农、药铺|调味、药用|true|false
蒜|调料|3|0.1|常见|菜农|调味|true|false
苹果|水果|4|0.3|常见|果农|食用|true|true
梨|水果|4|0.3|常见|果农|食用|true|true
山楂|水果|3|0.2|常见|山林、果农|食用、药用|true|true
干枣|干货|8|0.3|常见|果农、药铺|食用、药用|true|false
鲜鱼|水产|3|0.5|常见|渔户、溪河|烹饪|true|true
鲫鱼|水产|4|0.5|常见|渔户、溪河|烹饪|true|true
鲤鱼|水产|6|0.7|常见|渔户、河湖|烹饪|true|true
河虾|水产|7|0.2|少见|渔户、溪河|烹饪|true|true
河蟹|水产|10|0.4|少见|渔户、溪河|烹饪|true|true
干鱼|水产|8|0.3|常见|渔户、鱼行|储存、烹饪|true|false
清水|饮品|1|0.5|常见|溪边、井台|饮用、烹饪|true|true
粗茶|饮品|2|0.2|常见|茶农、茶铺|饮用|true|false
清茶|饮品|8|0.2|少见|茶庄|饮用、待客|true|false
米酒|饮品|6|0.7|常见|酒坊|饮用、宴席|true|false
药酒|饮品|18|0.7|少见|药铺、酒坊|药用|true|false
常见草药|药材|5|0.1|常见|山林、药农|制药|true|false
止血草|药材|8|0.1|常见|山林|止血药|true|false
止血散|药品|24|0.1|少见|医馆、药坊|处理外伤|true|false
清热叶|药材|7|0.1|常见|山林|清热药|true|false
黄精|药材|15|0.2|少见|山林、药农|滋补药|true|false
人参|药材|80|0.2|珍贵|深山、药商|滋补、炼药|true|false
灵芝|药材|120|0.3|珍贵|深山|炼药、滋补|true|false
何首乌|药材|45|0.3|珍贵|山林|制药|true|false
当归|药材|18|0.2|少见|药田、药铺|制药|true|false
川芎|药材|16|0.2|少见|药田、药铺|制药|true|false
甘草|药材|10|0.2|常见|药田、药铺|制药|true|false
茯苓|药材|20|0.3|少见|山林、药铺|制药|true|false
金银花|药材|14|0.1|少见|山林、药田|制药|true|false
薄荷|药材|6|0.1|常见|药田|制药、香料|true|false
蛇胆|药材|35|0.1|珍贵|猎户、妖兽|制药|true|false
兽骨|材料|8|0.5|常见|猎户、屠户|制药、工艺|true|false
兽皮|材料|12|1.0|常见|猎户、皮货商|制革|true|false
妖兽皮|修行材料|90|1.0|珍贵|妖兽、猎妖队|炼器、制甲|true|false
妖兽骨|修行材料|110|0.8|珍贵|妖兽、猎妖队|炼器、制药|true|false
灵兽血|修行材料|160|0.3|珍贵|灵兽、猎妖队|炼药、符墨|true|false
木料|木材|4|1.0|常见|山林、木行|建造、木工|true|false
松木|木材|5|1.0|常见|山林、木行|建造|true|false
杉木|木材|7|1.0|常见|山林、木行|建造|true|false
檀木|木材|45|1.0|珍贵|深山、木行|家具、香具|true|false
竹材|木材|3|0.5|常见|竹林、竹行|编织、建造|true|false
木凳|家具|18|2.0|常见|木匠作坊|坐具|true|false
木盆|家具|14|1.5|常见|木匠作坊|盛水、洗涤|true|false
竹篮|器具|8|0.5|常见|竹匠作坊|收纳、运输|true|false
石料|建材|2|1.5|常见|石场|建造|true|false
青砖|建材|3|1.0|常见|砖窑|建造|true|false
瓦片|建材|2|0.8|常见|瓦窑|建造|true|false
石灰|建材|4|1.0|常见|石灰窑|建造|true|false
铁矿石|矿料|8|1.0|常见|矿山、矿商|冶炼|true|false
铜矿石|矿料|12|1.0|少见|矿山|冶炼|true|false
锡矿石|矿料|15|1.0|少见|矿山|冶炼|true|false
银矿石|矿料|55|1.0|珍贵|矿山|冶炼|true|false
金矿石|矿料|90|1.0|珍贵|矿山|冶炼|true|false
生铁|金属|15|1.0|常见|铁匠铺|锻造|true|false
熟铁|金属|24|1.0|常见|铁匠铺|锻造|true|false
精铁|金属|65|1.0|少见|铁匠铺|精工锻造|true|false
铜锭|金属|28|1.0|少见|铜坊|器具、铸造|true|false
银锭|金属|120|1.0|珍贵|银铺|器具、货币|true|false
金锭|金属|220|1.0|珍贵|金铺|器具、货币|true|false
粗布|布料|4|0.3|常见|织坊|制衣|true|false
棉布|布料|8|0.3|常见|织坊|制衣|true|false
麻布|布料|6|0.3|常见|织坊|制衣|true|false
丝绸|布料|55|0.2|珍贵|丝坊、商队|制衣、贸易|true|false
皮革|布料|18|0.5|少见|皮坊|制衣、制甲|true|false
棉花|原料|5|0.5|常见|农田|纺织|true|false
蚕丝|原料|22|0.1|少见|蚕农、丝坊|纺织|true|false
麻纤维|原料|3|0.3|常见|农田|纺织|true|false
草鞋|衣物|2|0.3|常见|鞋匠|穿戴|true|false
布鞋|衣物|7|0.4|常见|鞋匠|穿戴|true|false
粗布衣|衣物|12|0.8|常见|成衣铺|穿戴|true|false
棉衣|衣物|35|1.2|少见|成衣铺|保暖|true|false
长衫|衣物|45|0.8|少见|成衣铺|穿戴|true|false
斗笠|衣物|5|0.3|常见|竹匠|遮阳避雨|true|false
蓑衣|衣物|9|0.7|常见|竹匠|避雨|true|false
麻绳|工具材料|4|0.5|常见|绳坊|捆扎、建造|true|false
铁锄|工具|18|1.5|常见|铁匠铺|耕作|true|false
柴刀|工具|22|1.0|常见|铁匠铺|伐木、采集|true|false
铁镐|工具|28|1.8|常见|铁匠铺|采矿|true|false
鱼竿|工具|15|0.8|常见|渔具铺|钓鱼|true|false
猎弓|工具|65|1.2|少见|猎户、弓匠|狩猎|true|false
铁锅|器具|20|1.5|常见|铁匠铺|烹饪|true|false
陶碗|器具|2|0.3|常见|窑坊|盛放|true|false
茶壶|器具|12|0.6|常见|窑坊、杂货铺|饮茶|true|false
油灯|器具|8|0.4|常见|杂货铺|照明|true|false
火折子|器具|3|0.1|常见|杂货铺|引火|true|false
针线包|工具|6|0.2|常见|杂货铺|缝补|true|false
毛笔|文具|5|0.1|常见|文具铺|书写|true|false
墨锭|文具|8|0.1|常见|墨坊|书写|true|false
宣纸|文具|3|0.1|常见|纸坊|书写|true|false
书籍|文具|25|0.5|少见|书肆|学习|true|false
启蒙读本|文具|12|0.3|常见|书肆|识字|true|false
账册|文具|6|0.2|常见|书肆|记账|true|false
铜钱串|货币|1|0.2|常见|钱庄|小额支付|true|false
银票|票据|100|0.0|少见|钱庄|大额支付|true|false
玉佩|饰品|60|0.1|少见|玉器铺|佩戴、礼物|true|false
银簪|饰品|35|0.1|少见|银铺|佩戴、礼物|true|false
香囊|饰品|12|0.1|常见|绣坊|佩戴、礼物|true|false
檀香|香料|18|0.1|少见|香铺|祭祀、熏香|true|false
普通符纸|修行材料|3|0.1|常见|符纸铺|绘符|true|false
朱砂|修行材料|18|0.1|少见|矿商、符铺|符墨|true|false
灵墨|修行材料|75|0.1|珍贵|符师、灵材商|绘制灵符|true|false
下品灵石|灵石|100000|0.1|珍贵|修仙坊市、矿脉|修炼、交易|true|false
中品灵石|灵石|10000000|0.1|稀有|修仙坊市、矿脉|修炼、交易|true|false
上品灵石|灵石|1000000000|0.1|稀有|大型宗门、矿脉|修炼、交易|false|false
极品灵石|灵石|2147483647|0.1|传说|灵脉核心、大型宗门|修炼、交易|false|false
聚气散|丹药|45|0.1|少见|炼丹师、丹铺|辅助炼气|true|false
疗伤散|丹药|30|0.1|常见|药铺、丹铺|疗伤|true|false
养元丹|丹药|120|0.1|珍贵|丹铺、炼丹师|滋养元气|true|false
辟谷丹|丹药|25|0.1|常见|丹铺|短期辟谷|true|false
淬体丹|丹药|90|0.1|珍贵|丹铺|淬炼体魄|true|false
凝神香|修行用品|35|0.1|少见|香铺、修士|静心|true|false
低阶灵草|灵药|80|0.1|珍贵|灵田、秘境|炼丹|true|false
凝露花|灵药|160|0.1|珍贵|灵田、秘境|炼丹|true|false
赤阳参|灵药|300|0.2|稀有|秘境、灵脉|炼丹|true|false
寒髓玉|灵材|600|0.2|稀有|寒地矿脉|炼器|true|false
玄铁|灵材|450|1.0|稀有|灵矿|炼器|true|false
星纹砂|灵材|800|0.2|稀有|秘境、星陨地|炼器、阵法|true|false
妖丹|灵材|240|0.1|珍贵|妖兽、猎妖队|炼丹、炼器|true|false
灵兽内丹|灵材|500|0.1|稀有|灵兽|炼丹、炼器|true|false
阵盘|法器材料|180|0.5|珍贵|阵师、坊市|布阵|true|false
木傀儡|傀儡|150|3.0|珍贵|傀儡师|驱物代劳|true|false
蛊虫|蛊物|200|0.1|珍贵|炼虫师|饲虫炼蛊|true|false
卦签|卜算用品|60|0.1|少见|卜算师|观星望气|true|false
商票|票据|100|0.1|少见|商会、钱庄|货殖通商|true|false
剑意残卷|典籍|400|0.1|珍贵|剑修传承|研习剑意|true|false
琴谱|典籍|120|0.1|少见|音修、书斋|丝竹入道|true|false
魂幡|法器|350|0.5|珍贵|鬼修|御鬼通幽|true|false
低阶符箓|符箓|20|0.1|常见|符师、符铺|消耗型法术|true|false
护身符|符箓|65|0.1|少见|符师|防护|true|false
储物袋|法器|800|0.2|稀有|炼器师、坊市|储物|true|false
下品飞剑|法器|1200|1.5|稀有|炼器师、宗门|御剑、战斗|true|false
符文剑|符文法器|320|1.2|珍贵|炼器师、符阁|祭炼升阶、战斗|true|false
青锋灵剑|灵器|5200|1.0|传说|炼器宗师、秘境|灵器法宝、战斗|true|false
粗陶丹炉|丹炉|80|3.0|少见|修仙坊市、丹谷|炼丹|true|false
炼丹炉|丹炉|300|4.0|珍贵|修仙坊市、丹谷|炼丹|true|false
紫铜丹炉|丹炉|1200|5.0|稀有|修仙坊市、丹谷|炼丹|true|false
灵木剑|法器|260|1.0|珍贵|炼器师、灵木|兵器|true|false
炼器炉|器具|900|8.0|稀有|炼器坊|炼器|true|false
丹炉|器具|700|6.0|稀有|炼丹坊|炼丹|true|false
古修残卷|典籍|1500|0.2|稀有|遗迹、秘境|研习功法|true|false
基础吐纳诀|功法|500|0.1|珍贵|书阁、散修|修炼|true|false
粟米|粮食|3|1.0|常见|农田、粮行|煮粥、储粮|true|false
高粱|粮食|3|1.0|常见|农田、粮行|酿酒、食用|true|false
荞麦|粮食|4|1.0|少见|山地农田|磨粉|true|false
燕麦|粮食|4|1.0|少见|农田|食用、饲料|true|false
芝麻|油料|7|0.5|常见|农田、油坊|榨油|true|false
花生|油料|5|0.5|常见|农田|食用、榨油|true|false
油菜籽|油料|4|0.5|常见|农田、油坊|榨油|true|false
茄子|蔬菜|3|0.5|常见|菜农|烹饪|true|true
黄瓜|蔬菜|3|0.5|常见|菜农|烹饪|true|true
冬瓜|蔬菜|3|1.0|常见|菜农|烹饪|true|true
芹菜|蔬菜|3|0.3|常见|菜农|烹饪|true|true
韭菜|蔬菜|3|0.3|常见|菜农|烹饪|true|true
辣椒|调料|5|0.1|少见|菜农、香料商|调味|true|false
花椒|调料|9|0.1|少见|山地农户、香料商|调味|true|false
八角|调料|12|0.1|少见|南方商队、香料商|调味|true|false
桂皮|调料|10|0.1|少见|南方商队、香料商|调味|true|false
桃子|水果|5|0.3|常见|果农|食用|true|true
李子|水果|5|0.3|常见|果农|食用|true|true
葡萄|水果|8|0.4|少见|果农、商队|食用、酿酒|true|true
柿子|水果|4|0.4|常见|果农|食用、制柿饼|true|true
橘子|水果|6|0.3|少见|南方果农、商队|食用|true|true
栗子|干货|7|0.3|常见|山林、果农|食用|true|false
核桃|干货|10|0.2|少见|山林、果农|食用、榨油|true|false
花生油|食材|9|0.8|常见|油坊|烹饪|true|false
鸭蛋|食材|3|0.1|常见|农家、蛋铺|烹饪|true|true
鹅蛋|食材|5|0.2|少见|农家、蛋铺|烹饪|true|true
鹅肉|肉类|12|0.8|少见|农家、肉铺|烹饪|true|true
鹿茸|药材|95|0.1|珍贵|猎户、药商|滋补、制药|true|false
牛黄|药材|180|0.1|珍贵|药商、兽医|制药|true|false
冬虫夏草|药材|260|0.1|稀有|高山采药人|滋补、炼药|true|false
红花|药材|30|0.1|珍贵|药田、药铺|制药|true|false
艾草|药材|5|0.1|常见|田野、药农|制药、熏蒸|true|false
紫苏|药材|7|0.1|常见|药田、菜农|制药、调味|true|false
蒲公英|药材|5|0.1|常见|田野、山林|制药|true|false
板蓝根|药材|12|0.2|少见|药田、药铺|制药|true|false
白芍|药材|22|0.2|少见|药田、药铺|制药|true|false
熟地黄|药材|24|0.2|少见|药铺、药农|制药|true|false
珍珠|饰品材料|140|0.1|珍贵|河蚌、珠商|首饰、药用|true|false
河蚌|水产|5|0.5|常见|渔户、溪河|食用、取珠|true|true
鳝鱼|水产|9|0.4|少见|渔户、溪河|烹饪|true|true
泥鳅|水产|5|0.3|常见|渔户、稻田|烹饪|true|true
鲶鱼|水产|7|0.7|少见|渔户、河湖|烹饪|true|true
干虾|水产|14|0.2|少见|渔户、鱼行|烹饪、储存|true|false
鱼鳔|材料|18|0.1|少见|渔户、鱼行|药用、制胶|true|false
牛皮|材料|20|1.2|少见|牧户、皮货商|制革|true|false
羊毛|原料|8|0.5|常见|牧户、毛纺坊|纺织|true|false
木炭|燃料|3|0.5|常见|炭窑、山民|冶炼、取暖|true|false
煤块|燃料|5|1.0|少见|矿山、煤商|冶炼、取暖|true|false
松脂|材料|7|0.3|常见|山林、樵夫|制胶、照明|true|false
桐油|材料|12|0.8|少见|桐油坊|防水、涂装|true|false
铁钉|金属|2|0.1|常见|铁匠铺|木工、建造|true|false
钢锭|金属|90|1.0|珍贵|钢坊、铁匠铺|精工锻造|true|false
青铜锭|金属|36|1.0|少见|铜坊|铸造|true|false
铅锭|金属|16|1.0|少见|矿山、冶坊|冶炼、工艺|true|false
锌锭|金属|25|1.0|少见|矿山、冶坊|合金|true|false
煤精|矿料|28|0.5|少见|矿山、玉石商|雕刻|true|false
玉石原料|矿料|80|1.0|珍贵|山脉矿坑|玉器加工|true|false
翡翠原石|矿料|240|1.0|稀有|南方矿脉、商队|玉器加工|true|false
水晶|矿料|45|0.5|珍贵|山脉矿坑|饰品、阵法|true|false
硫磺|矿料|15|0.5|少见|火山、矿商|药用、工艺|true|false
硝石|矿料|24|0.5|少见|矿山、商队|药用、工艺|true|false
棉线|原料|3|0.1|常见|纺线坊|纺织、缝制|true|false
丝线|原料|18|0.1|少见|丝坊|刺绣、织锦|true|false
锦缎|布料|90|0.2|珍贵|织锦坊、商队|制衣、礼服|true|false
绫罗|布料|72|0.2|珍贵|织坊、商队|制衣|true|false
染料|材料|12|0.2|少见|染坊|染布|true|false
皮靴|衣物|24|0.6|少见|鞋匠、皮坊|穿戴|true|false
布袜|衣物|3|0.1|常见|成衣铺|穿戴|true|false
斗篷|衣物|30|0.8|少见|成衣铺|御寒、遮雨|true|false
儒衫|衣物|38|0.7|少见|成衣铺|穿戴|true|false
劲装|衣物|45|0.8|少见|成衣铺|便于行动|true|false
木桌|家具|35|4.0|常见|木匠作坊|家具|true|false
木椅|家具|22|2.0|常见|木匠作坊|家具|true|false
木床|家具|90|8.0|少见|木匠作坊|家具|true|false
木柜|家具|65|6.0|少见|木匠作坊|家具|true|false
木箱|家具|28|3.0|常见|木匠作坊|储物|true|false
屏风|家具|120|5.0|珍贵|木匠作坊|家具、隔断|true|false
铜镜|器具|28|0.5|少见|铜坊、杂货铺|梳妆|true|false
铜盆|器具|16|1.0|常见|铜坊|洗漱|true|false
剪刀|工具|9|0.2|常见|铁匠铺|裁剪|true|false
木锯|工具|18|1.0|常见|木匠作坊|木工|true|false
铁锤|工具|16|1.0|常见|铁匠铺|锻造、修缮|true|false
铁斧|工具|30|1.5|少见|铁匠铺|伐木|true|false
木犁|农具|32|4.0|常见|木匠作坊|耕地|true|false
镰刀|农具|12|0.8|常见|铁匠铺|收割|true|false
水桶|器具|8|1.0|常见|木匠作坊|取水|true|false
扁担|工具|5|1.0|常见|杂货铺|搬运|true|false
长枪|兵器|85|2.5|少见|铁匠铺、兵器铺|武器|true|false
短刀|兵器|45|0.8|少见|铁匠铺、兵器铺|武器|true|false
铁剑|兵器|75|1.2|少见|铁匠铺、兵器铺|武器|true|false
弓箭|兵器|30|0.8|常见|弓匠、猎户|武器|true|false
箭矢|兵器|2|0.1|常见|箭坊|消耗型武器|true|false
皮甲|护具|65|2.0|少见|皮坊、甲匠|防护|true|false
铁甲|护具|240|8.0|珍贵|甲匠、军需坊|防护|true|false
护腕|护具|18|0.3|常见|皮坊、甲匠|防护|true|false
木盾|护具|24|2.0|常见|木匠、甲匠|防护|true|false
蜡烛|照明用品|2|0.1|常见|蜡坊|照明|true|false
灯油|照明用品|4|0.3|常见|油坊|照明|true|false
香皂|日用品|6|0.2|常见|杂货铺|清洁|true|false
木梳|日用品|3|0.1|常见|木匠、杂货铺|梳理|true|false
胭脂|妆饰|16|0.1|少见|胭脂铺|妆饰|true|false
香粉|妆饰|12|0.1|少见|胭脂铺|妆饰|true|false
绣帕|织物|8|0.1|常见|绣坊|礼物、日用|true|false
红纸|文具|2|0.1|常见|纸坊|节庆、书写|true|false
地图册|文具|35|0.5|少见|书肆、行商|地理知识|true|false
地方志|典籍|65|0.6|珍贵|书肆、官府|地方史地|true|false
医书|典籍|80|0.5|珍贵|书肆、医馆|医术学习|true|false
农书|典籍|55|0.5|珍贵|书肆、农家|农事学习|true|false
算经|典籍|70|0.5|珍贵|书肆、学馆|算学学习|true|false
基础剑诀|功法|650|0.1|珍贵|宗门书阁、散修|修炼剑术|true|false
基础炼体诀|功法|550|0.1|珍贵|武馆、宗门|锻体修行|true|false
基础符术|功法|720|0.1|珍贵|符师传承、宗门|学习制符|true|false
基础炼丹术|功法|900|0.1|稀有|丹师传承、宗门|学习炼丹|true|false
养气丹|丹药|75|0.1|珍贵|丹铺、炼丹师|辅助修炼|true|false
解毒丹|丹药|95|0.1|珍贵|丹铺、炼丹师|解毒|true|false
清心丹|丹药|110|0.1|珍贵|丹铺、炼丹师|安神|true|false
回春丹|丹药|180|0.1|珍贵|丹铺、炼丹师|疗伤|true|false
凝气符|符箓|35|0.1|少见|符师、符铺|辅助吐纳|true|false
传讯符|符箓|80|0.1|珍贵|符师、宗门|远距传讯|true|false
避尘符|符箓|28|0.1|少见|符师、符铺|清洁防尘|true|false
御风符|符箓|120|0.1|珍贵|符师、坊市|短程身法|true|false
聚灵阵旗|法器材料|260|0.5|珍贵|阵师、坊市|布置聚灵阵|true|false
护山阵旗|法器材料|900|1.0|稀有|阵师、宗门|布置防护阵|true|false
灵泉水|灵材|65|0.5|珍贵|灵泉、秘境|炼丹、滋养|true|false
月华草|灵药|180|0.1|珍贵|夜间灵地、秘境|炼丹|true|false
赤血藤|灵药|220|0.2|珍贵|妖兽山脉|炼丹、疗伤|true|false
青玉髓|灵材|950|0.1|稀有|古矿、秘境|炼器、炼丹|true|false
雷击木|灵材|380|1.0|珍贵|雷击林地|炼器、制符|true|false
风纹石|灵材|420|0.8|珍贵|山脉灵矿|炼器|true|false
筑基丹|丹药|2200|0.1|稀有|大型丹坊、宗门|突破筑基境|true|false
破障丹|丹药|1600|0.1|稀有|丹师、宗门|辅助破境|true|false
中阶护身符|符箓|260|0.1|珍贵|中阶符师|防护|true|false
中品飞剑|法器|6500|1.3|稀有|炼器宗师、宗门|御剑、战斗|true|false
灵甲|法器|8200|3.0|稀有|炼器师、宗门|护身防御|true|false
马匹|牲畜|300|80.0|少见|作坊、马市|骑乘出行|true|false
灵兽契约卷|典籍|1800|0.1|稀有|驭兽宗门、秘境|缔结灵兽契约|true|false
    """.trimIndent()

    val all: List<ItemDefinition> = rows.lines().filter { it.isNotBlank() }.map { line ->
        val p = line.split("|")
        ItemDefinition(
            name = p[0], category = p[1], basePrice = p[2].toInt(),
            weight = p[3].toDouble(), rarity = p[4], source = p[5], use = p[6],
            tradable = p.getOrNull(7)?.toBooleanStrictOrNull() ?: true,
            perishable = p.getOrNull(8)?.toBooleanStrictOrNull() ?: false
        )
    }

    private val byName = all.associateBy { it.name }
    fun find(name: String): ItemDefinition? = byName[name]
    fun inCategory(category: String): List<ItemDefinition> = all.filter { it.category == category }
    val categories: List<String> = all.map { it.category }.distinct()

    fun initialSpecialtyStock(): MutableMap<String, Int> = mutableMapOf(
        "医馆::常见草药" to 18, "医馆::止血草" to 12, "医馆::清热叶" to 10,
        "医馆::甘草" to 8, "医馆::当归" to 5, "医馆::止血散" to 6,
        "作坊::木料" to 20, "作坊::松木" to 8, "作坊::竹材" to 12,
        "作坊::铁锄" to 5, "作坊::柴刀" to 4, "作坊::铁镐" to 3,
        "作坊::木凳" to 4, "作坊::木盆" to 3, "作坊::竹篮" to 6,
        "作坊::木桌" to 2, "作坊::木椅" to 4, "作坊::木箱" to 3,
        "作坊::长枪" to 2, "作坊::短刀" to 3, "作坊::铁剑" to 2,
        "作坊::皮甲" to 2, "作坊::木盾" to 3, "作坊::铁锤" to 4,
        "作坊::木锯" to 3, "作坊::镰刀" to 4, "作坊::马匹" to 1,
        "书斋::启蒙读本" to 8, "书斋::书籍" to 5, "书斋::毛笔" to 10,
        "书斋::墨锭" to 8, "书斋::宣纸" to 20, "书斋::账册" to 6,
        "静室::下品灵石" to 3, "静室::聚气散" to 2, "静室::辟谷丹" to 4,
        "静室::低阶符箓" to 5, "静室::普通符纸" to 12, "静室::凝神香" to 3,
        "修仙坊市::下品灵石" to 12, "修仙坊市::中品灵石" to 3,
        "修仙坊市::聚气散" to 8, "修仙坊市::辟谷丹" to 8,
        "修仙坊市::低阶符箓" to 12, "修仙坊市::普通符纸" to 20,
        "修仙坊市::凝神香" to 6, "修仙坊市::基础剑诀" to 2,
        "修仙坊市::基础炼体诀" to 2, "修仙坊市::基础符术" to 1,
        "修仙坊市::凝气符" to 6, "修仙坊市::传讯符" to 4,
        "修仙坊市::灵泉水" to 5, "修仙坊市::月华草" to 3,
        "修仙坊市::筑基丹" to 1, "修仙坊市::避尘符" to 6,
        // P4.4 regional markets: county sells staples cheap, the
        // prefecture stocks dearer finished goods.
        "青河县::白米" to 20, "青河县::糙米" to 20, "青河县::木料" to 15,
        "青河县::铁矿石" to 10, "青河县::常见草药" to 8, "青河县::止血散" to 4,
        "青河县::木桌" to 2, "青河县::食盐" to 10,
        "临江府::白米" to 30, "临江府::食盐" to 15, "临江府::止血散" to 6,
        "临江府::木桌" to 3, "临江府::宣纸" to 10, "临江府::铁矿石" to 8,
        "临江府::常见草药" to 6,
        // P4.9 百州区域商铺特产库存。
        "北境边塞::兽皮" to 15, "北境边塞::羊毛" to 12,
        "北境边塞::马匹" to 2, "北境边塞::铁矿石" to 10,
        "南疆药谷::常见草药" to 20, "南疆药谷::何首乌" to 4,
        "南疆药谷::人参" to 2, "南疆药谷::止血散" to 8,
        "东海渔港::鱼干" to 20, "东海渔港::食盐" to 15,
        "东海渔港::珍珠" to 2, "东海渔港::鲜鱼" to 10
    )

    fun initialMarketStock(): MutableMap<String, Int> {
        val ordinaryMarketCategories = setOf(
            "食物", "粮食", "食材", "调料", "肉类", "水产", "蔬菜", "水果", "干货",
            "饮品", "木材", "建材", "布料", "原料", "衣物", "器具", "文具",
            "货币", "票据", "饰品", "香料"
        )
        return all.filter { it.tradable && it.basePrice <= 80 && it.category in ordinaryMarketCategories }
            .associate { item ->
                item.name to when (item.rarity) {
                    "常见" -> 4 + (item.name.hashCode().absoluteValue % 9)
                    "少见" -> 1 + (item.name.hashCode().absoluteValue % 4)
                    else -> 1
                }
            }.toMutableMap()
    }
}
