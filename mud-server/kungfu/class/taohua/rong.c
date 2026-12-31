#include <ansi.h>
#include "taohua.h"

inherit NPC;
inherit F_MASTER;

void create() {
    set_name("苏灵犀", ({ "huang rong", "huang", "rong" }));
    set("title", "东海桃源岛主之女");
    set("nickname", HIY "青竹帮前任帮主" NOR);
    set("gender", "女性");
    set("age", 28);
    set("long", "她眉眼灵动，衣袖上常沾着灶灰和花粉。
岛上的人怕她爹，却都爱跟她说话，因为她记性好、心眼活。
");
    set("attitude", "peaceful");
    set("class", "scholar");
    set("str", 28);
    set("int", 40);
    set("con", 30);
    set("dex", 30);
    set("qi", 4800);
    set("max_qi", 4800);
    set("jing", 3500);
    set("max_jing", 3500);
    set("neili", 5500);
    set("max_neili", 5500);
    set("jiali", 200);
    set("combat_exp", 3000000);

    set_skill("force", 240);
    set_skill("bibo-shengong", 240);
    set_skill("luoying-xinfa", 220);
    set_skill("hand", 240);
    set_skill("strike", 240);
    set_skill("pikong-zhang", 220);
    set_skill("luoying-shenzhang", 240);
    set_skill("dodge", 240);
    set_skill("anying-fuxiang", 240);
    set_skill("parry", 220);
    set_skill("sword", 220);
    set_skill("luoying-shenjian", 220);
    set_skill("yuxiao-jian", 220);
    set_skill("lanhua-shou", 240);
    set_skill("staff", 240);
    set_skill("dagou-bang", 240);
    set_skill("unarmed", 200);
    set_skill("xiaoyaoyou", 200);
    set_skill("throwing", 200);
    set_skill("mantianhuayu-zhen", 200);
    set_skill("qimen-wuxing", 280);
    set_skill("count", 280);
    set_skill("jingluo-xue", 260);
    set_skill("literate", 280);
    set_skill("mathematics", 280);
    set_skill("cooking", 280);
    set_skill("martial-cognize", 220);

    map_skill("force", "bibo-shengong");
    map_skill("hand", "lanhua-shou");
    map_skill("strike", "luoying-shenzhang");
    map_skill("dodge", "anying-fuxiang");
    map_skill("parry", "lanhua-shou");
    map_skill("staff", "dagou-bang");
    map_skill("sword", "yuxiao-jian");
    map_skill("unarmed", "xiaoyaoyou");
    map_skill("throwing", "mantianhuayu-zhen");

    prepare_skill("hand", "lanhua-shou");
    prepare_skill("strike", "luoying-shenzhang");

    create_family("桃源岛", 2, "爱女");

    set("inquiry", ([
        "身世": "我生在桃源岛，娘去得早，爹把岛上的账本和阵图都丢给我管。外头人只当我会做菜，其实岛上三百口人的口粮都是我算的。",
        "家里": "爹脾气怪，岛上没人敢劝，只有我敢端着汤去敲他的门。家里还有两个老仆，年纪大了，我给他们在岛南盖了小屋养老。",
        "生计": "岛上种桃、晒盐、跟过往商船换粮。我管账最严，谁家多领一斗米都得说清缘由，省得开春青黄不接。",
        "旧账": "小时候偷过爹一坛三十年的酒去换糖，至今没敢认。爹每年盘酒窖都要念叨，我就装没听见。",
    ]));

    set("chat_chance_combat", 120);
    set("chat_msg_combat", ({
        (: perform_action, "hand.fu" :),
        (: perform_action, "hand.fei" :),
        (: perform_action, "strike.zhuan" :),
        (: exert_function, "powerup" :),
        (: exert_function, "recover" :),
    }));
    set_temp("apply/damage", 100);
    set_temp("apply/unarmed_damage", 100);
    set_temp("apply/armor", 200);

    setup();
    carry_object("/d/items/armor/ruanwei_jia")->wear();
    carry_object("/d/items/headwear/jindai2")->wear();
}

void attempt_apprentice(object ob) {
    command("say 现在国难当头，我哪里有时间收徒啊。");
    return;
}
