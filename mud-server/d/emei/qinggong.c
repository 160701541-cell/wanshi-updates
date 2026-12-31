inherit ROOM;

void create() {
    set("short", "秀峨寝宫");
    set("long", @LONG
这是秀峨山金顶华藏庵外的一片小树林秀峨寝宫。
LONG);
    set("objects", ([
        CLASS_D("emei") + "/zhou": 1,
    ]));
    set("exits", ([
        "south": __DIR__ "xiaoshulin4",
    ]));
    setup();
    replace_program(ROOM);
}
