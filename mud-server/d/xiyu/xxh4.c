inherit ROOM;

void create() {
    set("short", "毒星海");
    set("long", @LONG
这里是毒星海边。说是海，其实是片湖泊和沼泽，地形十
分险恶。这里通向毒星海的深处。西面有一条新铺的石头路。
LONG);
    set("objects", ([
        __DIR__ "npc/haoshou": 1,
    ]));
    set("exits", ([
        "southeast": __DIR__ "xxh2",
        "northeast": __DIR__ "xxh5",
        "west": __DIR__ "xxh6",
    ]));
    set("outdoors", "xingxiu");
    setup();
    replace_program(ROOM);

}
