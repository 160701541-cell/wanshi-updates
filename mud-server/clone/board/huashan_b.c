// /clone/board/huashan_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("莲峰弟子留言板", ({ "board" }));
    set("location", "/d/huashan/buwei3");
    set("board_id", "huashan_b");
    set("long", "这是一个供莲峰门下交流的留言板。\n");
    setup();
    set("capacity", 100);
}
