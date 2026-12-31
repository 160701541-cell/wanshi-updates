// /clone/board/shaolin_b.c

inherit BULLETIN_BOARD;

void create() {
    set_name("嵩岳弟子留言板", ({ "board" }));
    set("location", "/d/shaolin/guangchang1");
    set("board_id", "shaolin_b");
    set("long", "这是一个供嵩岳弟子交流的留言板。\n");
    setup();
    set("capacity", 100);
}
