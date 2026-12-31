#include <armor.h>
inherit CLOTH;

void create() {
    set_name("青布袍", ({ "qing bupao", "bupao", "pao" }));
    set_weight(3000);
    if (clonep())
        set_default_object(__FILE__);
    else {
        set("unit", "件");
        set("material", "cloth");
        set("armor_prop/armor", 1);
    }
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
        load_object("/adm/daemons/cailiao_d")->apply_product_quality(this_object(), "bupao", q);
}
