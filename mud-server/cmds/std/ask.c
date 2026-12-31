// ask.c

#include <ansi.h>

inherit F_CLEAN_UP;

string query_inquiry(object me, object ob);

// 台词记忆调制：NPC 按与玩家的关系分档答话，并记得玩家做过的事。
// 关系账在玩家档 ziyou/rel/<npc id>（自由动作请客送礼借钱偷窃等增减），
// 记忆事件在 ziyou/mem/<npc id>（最近一件），攀谈次数 ziyou/talks，
// 欠账 ziyou/debt，交心私事 ziyou/secret。分档：>=30 至交恩人、
// >=10 熟人、<=-20 仇人（私事话题拒绝）、<=-5 冷脸，其余生人常答。
string npc_key(object ob) {
    return replace_string((string)ob->query("id"), " ", "_");
}

int is_private_topic(string topic) {
    return topic == "家里" || topic == "旧账" || topic == "身世" || topic == "生计";
}

// 返回调制后的答话；仇人问私事返回 0 表示拒绝答话
string modulate_answer(object me, object ob, string topic, string msg) {
    string key;
    string mem;
    string pre;
    string post;
    int rel;
    int talks;
    int asked;

    key = npc_key(ob);
    rel = (int)me->query("ziyou/rel/" + key);
    talks = (int)me->query("ziyou/talks/" + key);
    mem = me->query("ziyou/mem/" + key);
    asked = (int)me->query("ziyou/asked/" + key + "/" + topic);
    me->add("ziyou/asked/" + key + "/" + topic, 1);
    me->add("ziyou/asked_total/" + key, 1);
    me->save();

    if (rel <= -20 && is_private_topic(topic))
        return 0;

    if (rel >= 30)
        pre = "（哟，是" + me->query("name") + "啊，快坐快坐，咱俩谁跟谁。）";
    else if (rel >= 10 || talks >= 3)
        pre = "（是熟人了，" + me->query("name") + "，这话我跟你直说。）";
    else if (rel <= -20)
        pre = "（" + ob->name() + "冷着脸，话里带刺。）";
    else if (rel <= -5)
        pre = "（" + ob->name() + "不太想搭理你，勉强开口。）";
    else
        pre = "";

    post = "";
    if (asked >= 1)
        post += "（这话你上回问过我，我还是这么说。）";
    if (stringp(mem) && mem != "") {
        if (mem == "请客吃饭")
            post += "（上回你请我吃的那顿，我记着你的好。）";
        else if (mem == "送礼")
            post += "（你送我的东西我还收着呢，够意思。）";
        else if (mem == "还钱")
            post += "（你借钱按时还，是个守信的人。）";
        else if (mem == "雇短工")
            post += "（给你干活那阵子，工钱没拖欠过。）";
        else if (mem == "交心私事")
            post += "（我那点私事只跟你说过，你可别往外传。）";
        else if (mem == "偷窃被抓")
            post += "（上回你伸手摸我钱袋的事，我可没忘。）";
    }
    if ((int)me->query("ziyou/debt/" + key) > 0)
        post += "（对了，你还欠我二百文，记得还。）";
    if (rel >= 30)
        post += "（往后有事尽管来找我。）";
    else if (rel <= -20)
        post += "（问完了就走吧，少在我跟前晃。）";

    return pre + msg + post;
}

string *msg_dunno = ({
    CYN "$n" CYN "摇摇头，说道：“没听说过，没听说过。”\n" NOR,
    CYN "$n" CYN "疑惑地看着$N" CYN "，摇了摇头。\n" NOR,
    CYN "$n" CYN "睁大眼睛望着$N" CYN "，显然不知道$P" CYN "在说什么。\n" NOR,
    CYN "$n" CYN "耸了耸肩，很抱歉地说：“对不起，无可奉告。”\n" NOR,
    CYN "$n" CYN "说道：“嗯……这我可不清楚，你最好问问别人吧。”\n" NOR,
    CYN "$n" CYN "想了一会儿，说道：“对不起，你问的事我实在没有印象。”\n" NOR,
    CYN "$n" CYN "看着$N" CYN "，皱了皱眉头，说道：“我从没听说过这事，你去问别人吧。”\n" NOR,
});

int main(object me, string arg) {
    string dest, topic, msg;
    object ob;
    //mapping inquiry;
    object env;
    mixed info;

    seteuid(getuid());

    if (!arg)
        return notify_fail("你要问谁什么事？\n");

    if (sscanf(arg, "%s about %s", dest, topic) != 2 &&
        sscanf(arg, "%s %s", dest, topic) != 2)
        return notify_fail("你要问谁什么事？\n");

    env = environment(me);
    if (info = env->query("no_say")) {
        if (stringp(info)) {
            write(info);
            return 1;
        }

        write("这个地方不能讲话。\n");
        return 1;
    }

    if (!objectp(ob = present(dest, env)))
        return notify_fail("这里没有这个人。\n");

    if (me->ban_say(1) && playerp(ob))
        return 0;

    if (!ob->is_character()) {
        message_vision("$N对着$n自言自语....\n", me, ob);
        return 1;
    }

    if (ob == me) {
        message_vision("$N自己自言自语。\n", me);
        return 1;
    }

    if (me->query("jing") < 30 && !playerp(ob) && !me->is_ghost()) {
        write("你现在的精神不太好，没法和别人套瓷。\n");
        return 1;
    }

    if (!ob->query("can_speak")) {
        message_vision(CYN "$N" CYN "向$n" CYN
            "打听有关『" HIG +
            topic + NOR CYN "』"
            "的消息，但是$p显然听不懂人话。\n" NOR,
            me, ob);
        return 1;
    }

    if (!INQUIRY_D->parse_inquiry(me, ob, topic))
        message_vision(CYN "$N" CYN "向$n" CYN "打听有关『" HIG +
            topic + NOR CYN "』的消息。\n" NOR,
            me, ob);

    if (!living(ob)) {
        message_vision("但是很显然的，$n现在的状况没有办法给$N任何答覆。\n",
            me, ob);
        return 1;
    }

    if (playerp(ob) || ob->is_chatter()) {
        ob->set_temp("ask_you", me->query("id"));
        return 1;
    }

    if (!me->is_ghost())
        me->receive_damage("jing", 10 + random(10));
    // 前世旧账相认：故人后人问前世/旧账/因果
    if (msg = "/adm/daemons/yincao_d"->past_answer(me, ob, topic)) {
        message_vision(CYN "$N说道：" + msg + "\n" NOR, ob);
        return 1;
    }
    if (msg = ob->query("inquiry/" + topic) ||
        msg = ob->accept_ask(me, topic)) {
        if (stringp(msg)) {
            string tuned;

            tuned = modulate_answer(me, ob, topic, msg);
            if (!tuned) {
                message_vision(CYN "$N冷笑一声，说道：“咱俩的账还没算清，"
                    "少来套我的私事。”\n" NOR, ob);
                return 1;
            }
            message_vision(CYN "$N说道：" + tuned + "\n" NOR, ob);
            return 1;
        }
    } else if (topic == "all") {
        query_inquiry(me, ob);
        return 1;
    } else if (topic == "quest") {
        if (QUEST_D->completeQuest(ob, me))
            return 1;
        return QUEST_D->askQuest(ob, me);
    } else if (msg = "/adm/daemons/jiuci_d"->answer(me, ob, topic)) {
        // 旧台词库兜底：DialogueCorpusPack/TextNpcReply 按职业话题关系档抽答
        string tuned;

        tuned = modulate_answer(me, ob, topic, msg);
        if (!tuned) {
            message_vision(CYN "$N冷笑一声，说道：“咱俩的账还没算清，"
                "少来套我的私事。”\n" NOR, ob);
            return 1;
        }
        message_vision(CYN "$N说道：" + tuned + "\n" NOR, ob);
        return 1;
    } else
        message_vision(element_of(msg_dunno), me, ob);

    return 1;
}

// 从 npc 身上读取 inquiry
string query_inquiry(object me, object ob) {
    int i = 0;
    mapping inq;
    string str = "", *indexs;

    if (mapp(inq = ob->query("inquiry"))) {
        indexs = keys(inq);
        for (i = 0; i < sizeof(indexs); i++) {
            //str += HIB + indexs[i] + " " NOR;
            str += HIY "  第" + chinese_number(i + 1) + "条：" HIG + indexs[i] + "\n" NOR;
        }
        str = "有关于\n" + str + "这些事情，你若想知道的话可以问我！";
        tell_room(
            environment(me),
            CYN + ob->name() + "在" + me->name() + "耳边小声地说了些话。\n" NOR,
            ({ me, ob })
        );
        tell_object(me, GRN + ob->name() + "在你的耳边悄声说道：" + str + "\n" NOR);
        return "\n";
    }
    tell_object(me, ob->name(1) + "对你说道：实在是对不起，我什么也不知道呀！\n");
    return "\n";
}

int help(object me) {
    write(@HELP
指令格式: ask <someone> about <something>

这个指令在解谜时很重要, 通常必须藉由此一指令才能
获得进一步的资讯。
预设的询问主题:
        here
        name
        all
        clue
        rumor

其中的about可以省略。
HELP);
    return 1;
}
