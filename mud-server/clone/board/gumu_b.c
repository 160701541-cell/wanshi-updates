// /clone/board/gumu_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("幽篁派弟子留言板", ({ "board" }));
    set("location", "/d/gumu/zhengting");
    set("board_id", "gumu_b");
    set("long", "这是一个供幽篁派门下交流的留言板。\n");
    setup();
    set("capacity", 100);
}
