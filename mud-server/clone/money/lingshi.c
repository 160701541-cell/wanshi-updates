// lingshi.c 下品灵石（万世修仙货币，钱庄折银十两）
// 保留 .c 扩展名：feature/banker.c 的 convert/withdraw/transfer 以
// file_size("/clone/money/" + 单位 + ".c") 校验货币，与 coin/silver 同例。
#include <ansi.h>
inherit MONEY;

void create() {
    set_name(HIC "下品灵石" NOR, ({ "lingshi", "lingshi_money" }));
    if (clonep())
        set_default_object(__FILE__);
    else {
        set("money_id", "lingshi");
        set("long", "一枚下品灵石，石中蕴着稀薄灵气，修士修炼、布阵都用得上。\n");
        set("unit", "些");
        set("base_value", 1000);
        set("base_unit", "枚");
        set("base_weight", 10);
    }
    set_amount(1);
}
