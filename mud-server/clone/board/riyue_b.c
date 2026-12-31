inherit BULLETIN_BOARD;

void create() {
    set_name("曜月神教弟子记事板", ({ "board" }));
    set("location", "/d/heimuya/chengdedian");
    set("board_id", "riyue_b");
    set("long", "这是一个专供曜月神教弟子使用的留言板。\n");
    setup();
    set("capacity", 100);
}
