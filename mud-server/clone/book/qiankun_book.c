// qiankun-xinfa 移星换斗诀心法

#include <ansi.h>

inherit BOOK;

void setup() {}

void create() {
    set_name("羊皮", ({ "qiankunbook", "skin" }));
    set_weight(600);
    if (clonep())
        set_default_object(__FILE__);
    else {
        set("unit", "张");
        set("long", @LONG
这是一张羊皮，一面有毛，一面光滑。第一行是“明尊教圣
火心法，移星换斗诀”十一个字。原来这就是武林第一秘
籍《移星换斗诀》心法，相传来自西域山中老人所作。
LONG);
        set("material", "paper");
        set("skill", ([
            "name": "qiankun-danuoyi",
            "exp_required": 1000000,
            "jing_cost": 200,
            "difficulty": 45,
            "max_skill": 310,
            "need": ([ "sanscrit": 200 ]),
        ]));
    }
}
