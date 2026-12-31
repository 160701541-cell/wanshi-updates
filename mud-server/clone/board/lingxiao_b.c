inherit BULLETIN_BOARD;

void create() {
    set_name("寒霄城弟子留言板", ({ "board" }));
    set("location", "/d/lingxiao/dadian");
    set("board_id", "lingxiao_b");
    set("long", "这是一个供寒霄城弟子交流的留言板。\n");
    setup();
    set("capacity", 100);
}
