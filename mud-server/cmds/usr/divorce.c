// divorce.c 离婚（改走 hunyin 协商，防单方强离）
// 旧版无证婚人时输入两次即可单方草草离，配偶无从确认，
// 子嗣归属与财产也无从结算。现统一转 hunyin lihun 协商：
// 配偶亲自确认才离，安置银、子嗣归属、抚养费一次结清；
// 被拒可 hunyin tiaojie 报官/请族长调解。

inherit F_CLEAN_UP;

int main(object me, string arg) {
    seteuid(getuid());

    if (!mapp(me->query("couple")))
        return notify_fail("你现在好像是单身一人吧？\n");

    if (arg && arg == me->query("id"))
        return notify_fail("疯了...你真的疯了...\n");

    if (arg && arg != me->query("couple/id"))
        return notify_fail("这人和你现在并不是夫妻关系啊！\n");

    write("离婚须协商，不能单方草草离：hunyin lihun [me|ta] "
        "[安置银两数] 向配偶提出（me/ta 是未成年子嗣归你/配偶，"
        "银两是你给配偶的安置银），配偶 hunyin yes 确认才离；"
        "被拒可 hunyin tiaojie 报官/请族长调解。\n");
    return "/cmds/usr/hunyin"->main(me, "lihun");
}

int help(object me) {
    write(@HELP
指令格式 : divorce

离婚改走协商：divorce 直接向配偶提出协商离婚，
配偶 hunyin yes 确认才离。安置银、子嗣归属与抚养费
用 hunyin lihun [me|ta] [安置银两数] 谈，被拒可
hunyin tiaojie 报官/请族长调解，help hunyin 看全程。

see also : hunyin, engage
HELP);
    return 1;
}
