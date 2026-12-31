// /clone/board/taishan_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("岱岳弟子留言板", ({ "board" }));
    set("location", "/d/taishan/riguan");
    set("board_id", "taishan_b");
    set("long", "这是一个供岱岳门下交流的留言板。\n");
    setup();
    set("capacity", 100);
}
