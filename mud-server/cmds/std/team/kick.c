// team command: kick（队长踢人，原文件误抄 dismiss 已修）

void create() { seteuid(getuid()); }

int main(object me, string arg) {
    object *t;
    object ob;
    object *rest;

    if (!pointerp(t = me->query_team()) || !sizeof(t))
        return notify_fail("你现在并没有参加任何队伍。\n");
    if (!me->is_team_leader())
        return notify_fail("只有队伍领袖可以踢人。\n");
    if (!arg || !objectp(ob = present(arg, environment(me))) ||
        member_array(ob, t) == -1 || ob == me)
        return notify_fail("队里没有这个在场队员。\n");

    rest = t - ({ ob });
    ob->set_team(0);
    foreach (object m in rest)
        m->set_team(rest);
    message("team", me->name(1) + "将" + ob->name(1) + "请出了队伍。\n", t, me);
    tell_object(ob, "你被队长请出了队伍。\n");
    write("已将" + ob->name() + "请出队伍。\n");
    return 1;
}
