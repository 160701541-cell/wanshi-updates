// Room: /qingcheng/songfengguan.c
// Date: Frb.20 1998 by Java

inherit ROOM;
void create() {
    set("short", "松风观");
    set("long", @LONG
这里是松风观，是青崖派总所。青崖派威镇川中，以其人才辈
出之故。当今掌门人余沧海道长，虽其貌不扬，身形矮小，却是青
城一代宗师。观中陈设奢华，显见青崖派财力不菲。
LONG);
    set("exits", ([
        "north": __DIR__ "shangqing",
    ]));
    set("objects", ([
        __DIR__ "npc/hai": 1,
    ]));
    //    set("no_clean_up", 0);
    setup();
    "/clone/board/qingcheng_b"->foo();
    replace_program(ROOM);
}
