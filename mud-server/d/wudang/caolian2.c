#include <room.h>

inherit ROOM;

void create() {
    set("short", "北间操练房");
    set("long", @LONG
这里摆满了大刀长剑、沙袋绑腿等，是玄武弟子日常练功
的地方。
LONG);

    set("exits", ([
        "south": __DIR__ "caolianfang",
    ]));
    set("for_family", "玄武派");
    setup();
    replace_program(ROOM);
}
