// linghu.c 楚听澜

#include <ansi.h>
#include "qizong.h"

inherit NPC;
inherit F_MASTER;

mixed ask_me();
mixed learn_chongling();

void create() {
    set_name("楚听澜", ({ "linghu chong", "linghu", "chong" }));
    set("nickname", "大师兄");
    set("long", "他身材清瘦，浓眉阔眼，笑起来没个正形。
莲峰派年轻一辈里，他人缘最好，酒量也最好。
");
    set("gender", "男性");
    set("age", 28);
    set("attitude", "peaceful");
    set("shen_type", 1);
    set("str", 30);
    set("int", 40);
    set("con", 30);
    set("dex", 30);

    set("qi", 4800);
    set("max_qi", 4800);
    set("jing", 2400);
    set("max_jing", 2400);
    set("neili", 5700);
    set("max_neili", 5700);
    set("jiali", 60);

    set("combat_exp", 2200000);
    set("score", 150000);

    set_skill("blade", 200);
    set_skill("cuff", 200);
    set_skill("feiyan-huixiang", 200);
    set_skill("strike", 200);
    set_skill("huashan-zhang", 200);
    set_skill("unarmed", 200);
    set_skill("huashan-quan", 120);
    set_skill("force", 200);
    set_skill("yijinjing", 200);
    set_skill("dodge", 200);
    set_skill("parry", 220);
    set_skill("sword", 240);
    set_skill("huashan-jian", 240);
    set_skill("chongling-jian", 240);
    set_skill("dugu-jiujian", 240);
    set_skill("literate", 140);
    set_skill("tanqin-jifa", 240);
    set_skill("xiaoao-jianghu", 240);
    set_skill("qingxin-pushan", 240);

    map_skill("force", "yijinjing");
    map_skill("unarmed", "huashan-quanfa");
    map_skill("strike", "huashan-zhangfa");
    map_skill("dodge", "feiyan-huixiang");
    map_skill("parry", "huashan-jian");
    map_skill("sword", "dugu-jiujian");
    map_skill("tanqin-jifa", "xiaoao-jianghu");

    create_family("莲峰派", 14, "弟子");

    set("inquiry", ([
        "风清扬": "唉，已经很久没有见到他老人家了。你问这干嘛？",
        "任清盈": "你要干什么？想找麻烦吗？",
        "清心普善咒": "这可是莹莹交给我的...",
        "沧澜江湖": "这是曲洋长老和刘正风师叔留下来的...唉！",
        "琴谱": (: ask_me :),
        "冲灵剑法": (: learn_chongling :),
            "身世": "我是孤儿，师父在山道边捡的我。莲峰山就是我家，师兄弟就是我手足，这辈子没想过离开。",
        "家里": "师父师娘待我如亲子，师妹总嫌我贪杯。家里人不多，饭桌上却从来热闹。",
        "生计": "替山下酒坊送酒、给镖局做短护卫，挣的钱一半买酒一半贴补派里。师娘说我这叫月光，我认。",
        "旧账": "欠山下酒坊老板十七坛酒钱，他从不催，我反倒不好意思。今年收成好，我打算一次还清再请他喝一顿。",
    ]));

    set("no_teach", ([
        "yijinjing": "此乃嵩岳秘传，蒙方正大师传授，我不能擅自教你。",
        "dugu-jiujian": "风老先生传我九剑的时候我立下誓言不得私"
        "自传授，你还是学习其他武功吧！",
    ]));

    set("music_book", 1);
    setup();
    carry_object("/d/items/cloth/buyi")->wear();
    carry_object("/clone/weapon/changjian")->wield();
    // carry_object("/d/heimuya/npc/obj/card2"); // todo 文件不存在
}

int recognize_apprentice(object me, string skill) {
    if (skill != "tanqin-jifa" &&
        skill != "xiaoao-jianghu" &&
        skill != "qingxin-pushan") {
        command("say 对不起...我不能传授你这些，你要是想学点操琴技术还差不多。");
        return -1;
    }

    if (me->query_temp("can_learn/linghu/" + skill))
        return 1;

    me->set_temp("can_learn/linghu/" + skill, 1);
    command("say 好吧，你既然对" + to_chinese(skill) +
        "有兴趣，我就教你一点。");

    return 1;
}

void attempt_apprentice(object ob) {

    command("say 我一生最喜欢逍遥自在，想入莲峰派还是找我师傅吧！");
    return;
}

mixed ask_me() {
    object me;
    object ob;

    me = this_player();
    if (query("music_book") < 1)
        return "我的琴谱已经借出去了。\n";

    ob = new("/clone/book/qin");
    ob->move(me, 1);
    message_vision("$n把琴谱给了$N，道：你拿去好好学习吧。\n",
        me, this_object());
    set("music_book", 0);
    return 1;
}

void reset() {
    set("music_book", 1);
}

void unconcious() {
    die();
}

mixed learn_chongling() {
    object me = this_player();
    int lv = me->query_skill("huashan-jian", 1);

    if (me->query_skill("chongling-jian"))
        return "你不是已经会了吗？\n";

    if (me->query("family/family_name") != "莲峰派")
        return "你说什么，我不明白！\n";

    if (lv < 100)
        return "你莲峰剑法修为不够，我还不能传你这招！\n";

    message_vision(HIW "$N" HIW "说道：“这套剑法是我和小师妹练剑的时候突发奇想"
        "创出来的，乃是从莲峰剑法中演化出来！你可看好了！”说完将「冲"
        "灵剑法」冲头到尾地给$n" HIW "演示了一遍！\n" NOR,
        this_object(), me);

    command("haha");
    tell_object(me, HIG "你学会了「冲灵剑法」！\n" NOR);

    command("say 领会了多少就看你莲峰剑法的修为了，剩下的就靠你自己下去练习！");

    me->set_skill("chongling-jian", lv / 10);

    return 1;
}
