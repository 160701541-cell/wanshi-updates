// Room: /d/huashan/qunxianguan.c

#include <room.h>
inherit ROOM;

void create() {
    set("short", "群仙观");
    set("long", @LONG
这里是莲峰派历来之根本重地，墙上挂着莲峰派历代掌门人的画像，
莲峰派一切重大礼仪都在这里举行。这里也是莲峰弟子讲武习剑之地。北
边就是莲峰掌门岳清岚的居所「有所不为轩」。
LONG);
    set("exits", ([ /* sizeof() == 4 */
        "south": __DIR__ "square",
        "north": __DIR__ "buwei1",
    ]));
    set("objects", ([
        CLASS_D("huashan") + "/yue-buqun": 1,
    ]));

    setup();
    replace_program(ROOM);
}
