// gangdao.c

#include <weapon.h>
inherit BLADE;

void create() {
    set_name("钢刀", ({ "iron blade", "blade", "dao" }));
    set_weight(7000);
    if (clonep())
        set_default_object(__FILE__);
    else {
        set("unit", "柄");
        set("long", "这是一柄亮晃晃的钢刀，普通官兵的常备武器。\n");
        set("value", 300);
        set("material", "steel");
        set("wield_msg", "$N「唰」的一声抽出一柄$n握在手中。\n");
        set("unwield_msg", "$N将手中的$n插回刀鞘。\n");
    }
    init_blade(25);
    setup();
}

// 制造产物带品质档持久（cailiao7）：只有带品质标记的产物
// autoload，普通同名物品旧行为不变；恢复走 cailiao_d 同一定档。
mixed query_autoload() {
    mixed q;
    q = query("cailiao/product_quality");
    return intp(q) ? "q" + q : 0;
}

void autoload(string param) {
    int q;
    if (param && sscanf(param, "q%d", q) == 1)
        load_object("/adm/daemons/cailiao_d")->apply_product_quality(this_object(), "gangdao", q);
}
