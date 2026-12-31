// /clone/board/baituo_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("雪鹫宫弟子留言板", ({ "board" }));
    set("location", "/d/lingjiu/dating");
    set("board_id", "lingjiu_b");
    set("long", "这是一个供雪鹫宫弟子交流的留言板。\n");
    setup();
    set("capacity", 100);
}
