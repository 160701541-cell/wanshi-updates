// /clone/board/henshan_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("雁回山弟子留言板", ({ "board" }));
    set("location", "/d/hengyang/zhurongdian");
    set("board_id", "henshan_b");
    set("long", "这是一个供雁回山门下交流的留言板。\n");
    setup();
    set("capacity", 100);
}
