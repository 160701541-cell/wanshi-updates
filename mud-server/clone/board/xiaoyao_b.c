// /clone/board/wudang_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("云游派弟子留言板", ({ "board" }));
    set("location", "/d/xiaoyao/qingcaop");
    set("board_id", "xiaoy_b");
    set("long", "这是供云游派门下留言的板子.\n");
    setup();
    set("capacity", 100);
}
