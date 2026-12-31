// /clone/board/jianzong_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("莲峰剑宗弟子留言板", ({ "board" }));
    set("location", "/d/huashan/xiaowu");
    set("board_id", "jianzong_b");
    set("long", "这是一个供莲峰剑宗门下交流的留言板。\n");
    setup();
    set("capacity", 100);
}
