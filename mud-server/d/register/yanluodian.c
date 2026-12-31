#include <ansi.h>
#include <login.h>
#include <command.h>

inherit ROOM;

int is_chat_room() { return 1; }

int do_wash(string arg);
int do_born(string arg);
int do_shenshi(string arg);

// 出身家庭池已迁 adm/daemons/tootai_d，投胎命运随机定死

void create() {
    set("short", HIR "阎罗殿" NOR);
    set("long", HIR @LONG

                    阎         罗         殿

    阎罗殿内阴森恐怖，让人感觉到一阵阵刺骨的寒意，两旁列着牛头
马面，冥府狱卒，各个威严肃穆。十殿阎罗，尽皆在此，地藏王坐在大
堂之上，不怒自威，你的腿脚不禁都有些软了。这里是阴曹地府开局的
最后一站：鬼门关报到、奈何桥喝孟婆汤、判官殿查生死簿都走完了，
才轮到在此洗先天属性、投胎转世——生在什么人家由命运定，
选不了，功德业障只挪一挪概率。大殿角落有一个石头砌
成的池子，池中潭水清澈却不见底，不知道它究竟有多深。水池的旁边
有一个牌子(paizi)，你也许应该仔细看看(指令：look paizi)。

LONG NOR);
    set("no_fight", 1);
    set("item_desc", ([
        "paizi": "投胎乃人生大事，切记不可草率！\n\n阴曹四站：鬼门关报到、奈何桥喝孟婆汤、判官殿查生死簿、\n阎罗殿投胎。前三站没走完，洗属性投胎都不作数。\n出身选不了：生在哪个国家哪户人家、家境贫寒还是权贵、\n父母是谁，点投胎那一刻由命运随机定死，断线也不重掷。\n生死簿功德厚，好家境概率高些；业障重，苦出身概率高些；\n轮回继承点只能小幅挪概率，不能指定人家。\n在此先选先天属性(指令：washto)，再点投胎(指令：born)。\n"
    ]));
    set("exits", ([
        "south": "/d/register/yincao/panguandian",
    ]));
    set("objects", ([
        __DIR__ "npc/dizangwang": 1,
        "/d/death/npc/niutou": 1,
    ]));
    setup();
}

void init() {
    add_action("do_wash", "washto");
    add_action("do_born", "born");
    add_action("do_shenshi", "shenshi");
}

// 阴曹前三站没走完，阎罗殿的手续不作数（已选出身的老号除外）
int yincao_ready(object me) {
    if (me->query("reborn") || me->query("wanshi/origin"))
        return 1;
    return (int)me->query("yincao/step") >= 3;
}

int do_shenshi(string arg) {
    object me;
    mapping fate;

    if (!objectp(me = this_player()) || !userp(me))
        return 1;

    if (!yincao_ready(me))
        return notify_fail("地藏王摇头：阴曹前三站还没走完——"
            "鬼门关报到、奈何桥喝孟婆汤、判官殿查"
            "生死簿，走完了再来投胎。输入 yincao "
            "看走到哪一步。\n");

    fate = me->query("wanshi/fate");
    if (mapp(fate) && fate["rolled"]) {
        write(HIC "你的命运已经定死，不重掷：\n" +
            "/adm/daemons/tootai_d"->birth_text(fate) + "\n" NOR);
        return 1;
    }
    write(HIC "地藏王合上生死簿：这一世生在什么人家，选不了。"
        "点「投胎」那一刻，命运按你的功德业障加权随机定"
        "国家、家境、父母兄弟，定死落盘，断线也不重掷。"
        "功德厚好家境概率高些，业障重苦出身概率高些，"
        "都只是概率，不是保证。先洗先天属性，再投胎。\n" NOR);
    return 1;
}

int do_wash(string arg) {
    int tmpstr, tmpint, tmpcon, tmpdex;
    object me;
    mapping my;

    if (!objectp(me = this_player()) ||
        !userp(me))
        return 1;

    if (!yincao_ready(me))
        return notify_fail("忘忧池水纹丝不动：阴曹前三站还没走完——"
            "鬼门关报到、奈何桥喝孟婆汤、判官殿查"
            "生死簿，走完了再来洗先天属性。输入 "
            "yincao 看走到哪一步。\n");

    if (!arg || sscanf(arg, "%d %d %d %d", tmpstr, tmpint, tmpcon, tmpdex) != 4)
        return notify_fail("指令格式：washto <膂力> <悟性> <根骨> <身法>\n      如：washto 20 20 20 20\n属性帮助：help attribute\n");
    if (tmpstr > 30)
        return notify_fail("你所选择的膂力参数不能大于30。\n");
    if (tmpstr < 10)
        return notify_fail("你所选择的膂力参数不能小于10。\n");
    if (tmpint > 30)
        return notify_fail("你所选择的悟性参数不能大于30。\n");
    if (tmpint < 10)
        return notify_fail("你所选择的悟性参数不能小于10。\n");
    if (tmpcon > 30)
        return notify_fail("你所选择的根骨参数不能大于30。\n");
    if (tmpcon < 10)
        return notify_fail("你所选择的根骨参数不能小于10。\n");
    if (tmpdex > 30)
        return notify_fail("你所选择的身法参数不能大于30。\n");
    if (tmpdex < 10)
        return notify_fail("你所选择的身法参数不能小于10。\n");
    if ((tmpstr + tmpint + tmpcon + tmpdex) != 80)
        return notify_fail("你所选择的属性总和必须为80。\n");

    write(HIC "你跳入忘忧池，顿时被一股激流卷了进去。\n" NOR, me);

    my = me->query_entire_dbase();

    my["str"] = tmpstr;
    my["int"] = tmpint;
    my["con"] = tmpcon;
    my["dex"] = tmpdex;
    // 福缘接生死簿判词：功德厚者加、业障重者减，钳制 5..30
    my["kar"] = 5 + random(26) + (int)me->query("yincao/fuyuan");
    if (my["kar"] > 30)
        my["kar"] = 30;
    if (my["kar"] < 5)
        my["kar"] = 5;
    my["per"] = 5 + random(26);

    write(HIC "只听“啪”的一声，你被湿漉漉的抛了出来。\n" NOR, me);
    write(sprintf(HIY "\n你这次获得的四项先天天赋分别是：\n"
        "膂力：【 " HIG "%d" HIY " 】 "
        "悟性：【 " HIG "%d" HIY " 】 "
        "根骨：【 " HIG "%d" HIY " 】 "
        "身法：【 " HIG "%d" HIY " 】\n"
        "如果你满意，就去投胎(born)吧！方法如" HIR "<born>\n\n" NOR,
        tmpstr, tmpint, tmpcon, tmpdex));
    me->set_temp("washed", 1);

    return 1;
}

int do_born(string arg) {
    object me;
    object obj;
    object item;
    mapping fate;

    if (!objectp(me = this_player()) ||
        !userp(me))
        return 1;

    if (!yincao_ready(me))
        return notify_fail("牛头拦住你：阴曹前三站还没走完——"
            "鬼门关报到、奈何桥喝孟婆汤、判官殿查"
            "生死簿，走完了才轮到投胎。输入 yincao "
            "看走到哪一步。\n");

    if (!me->query_temp("washed") && !me->query("reborn"))
        return notify_fail("你先在忘忧池中洗一下(washto)，选择好天赋你再投胎也不迟啊！\n");

    if (arg)
        return notify_fail("地藏王摇头：投胎去哪里、"
            "生在什么人家，由命运定，选不了。直接点投胎(born)，"
            "功德业障只挪概率。\n");

    // 命运随机家庭：掷定即落盘，断线不重掷；老号已选出身的
    // 若命运未掷也走命运（已投胎者根本进不了这里，不受影响）
    fate = "/adm/daemons/tootai_d"->ensure_fate(me);
    if (!objectp(obj = find_object(fate["room"])))
        obj = load_object(fate["room"]);
    if (!objectp(obj)) {
        message_vision(CYN "牛头一呆，搔搔头说道：怎么好像有问题……\n" NOR, me);
        return 1;
    }
    me->set("startroom", fate["room"]);
    me->set("born", fate["country"] + "人氏");
    me->set("born_family", fate["origin"]);

    message_vision(HIC "牛头飞起一脚，将$N" HIC "踢了出去。\n" NOR, me);

    foreach (item in all_inventory(me))
        if (!item->query("armor_type") && !(item->query("id") == "heros book")) {
            if (item->is_character() || item->query("value"))
                item->move(environment(me));
            else
                destruct(item);
        }

    // 选择特殊技能
    if (!me->query("reborn")) {
        UPDATE_D->born_player(me);
    }

    // 万世命运家庭：身份/亲故/技能/安家钱随命运家境，只发一次
    if (!me->query("wanshi/newbie_grant")) {
        object coin = new("/clone/money/coin");

        coin->set_amount(fate["money"]);
        coin->move(me);
        me->set("wanshi/newbie_grant", fate["money"]);
    }
    if (!me->query("wanshi/origin_grant")) {
        if ((int)me->query_skill(fate["skill"], 1) < fate["skill_lv"])
            me->set_skill(fate["skill"], fate["skill_lv"]);
        me->set("wanshi/kin", fate["kin"]);
        me->set("wanshi/kin_id", fate["kin_id"]);
        me->set("wanshi/kin_room", fate["room_name"]);
        me->set("wanshi/kin_affinity", 60);
        me->set("wanshi/origin_grant", 1);
    }
    write(HIY + "/adm/daemons/tootai_d"->birth_text(fate) +
        "没钱了就去打零工(linggong)，一班五十文。查亲故用 qingu。\n" NOR);
    // 万世灵根：出生真随机定死隐藏（无灵根七成），测灵根只揭示
    "/adm/daemons/linggen_d"->ensure_born(me);
    // 阴曹四站走完，落档（前世因果判词随身带进这一世）
    me->set("yincao/step", 4);
    me->set("yincao/born_at", time());
    me->move(obj);
    me->set("mud_age", 0);
    me->set("age", 14);
    me->set("registered", 1);
    me->save();
    // 不弹 help 分页器（会吞掉玩家下一条点选指令），出生叙事即出生页

    message_vision("$N揉揉眼睛，迷惘的望着这个陌生的世界。\n", me);

    return 1;
}
