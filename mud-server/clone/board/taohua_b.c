// /clone/board/taohua_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("桃源岛弟子留言板", ({ "board" }));
    set("location", "/d/taohua/dating");
    set("board_id", "taohua_b");
    set("long", "这是一个专供桃源岛弟子使用的留言板。\n");
    setup();
    set("capacity", 100);
}
