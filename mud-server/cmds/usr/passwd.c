// passwd.c

#include <getconfig.h>
#include <ansi.h>

inherit F_CLEAN_UP;

int main(object me, string arg) {
    object ob;

    if (me != this_player(1)) return 0;

    if (arg == "?") {
        write("特殊功能：SHUTDOWN、ADMIN。\n");
        return 1;
    }

    if (stringp(arg)) {
        if (!SECURITY_D->valid_grant(me, "(admin)")) {
            write("你没有权限修改别人的口令。\n");
            return 1;
        }

        if (wiz_level(me) < wiz_level(arg)) {
            write("你没有权限修改这个人的口令。\n");
            return 1;
        }

        seteuid(getuid());
        ob = find_player(arg);
        if (!ob) {
            ob = new(LOGIN_OB);
            ob->set("id", arg);
            if (!ob->restore()) {
                destruct(ob);
                return notify_fail("没有这个玩家。\n");
            }
            ob->set_temp("create_temp", 1);
        } else {
            ob = ob->query_temp("link_ob");
            while (ob && ob->is_character())
                ob = ob->query_temp("link_ob");
            if (!ob) {
                ob = new(LOGIN_OB);
                ob->set("id", arg);
                if (!ob->restore()) {
                    destruct(ob);
                    return notify_fail("这个人物缺少连接信息，请重新LOGIN。\n");
                }
                ob->set_temp("create_temp", 1);
            }
        }

        write("请输入(" + ob->query("id") + ")的新密码：");
        input_to("get_new_ad_pass", 1, ob);
        return 1;
    }

    ob = me->query_temp("link_ob");
    if (!ob)
        return notify_fail("你的人物缺少连接信息，请重新LOGIN。\n");

    while (ob && ob->is_character()) ob = ob->query_temp("link_ob");

    write("请先输入您现在的密码：");
    input_to("get_old_pass", 1, ob);
    return 1;
}

private void get_old_pass(string pass, object ob) {
    string old_pass;

    if (!objectp(ob)) {
        write("无法找到连接对象，此次操作中止了。\n");
        return;
    }

    write("\n");
    old_pass = ob->query("password");
    if (!stringp(old_pass) || (crypt(pass, old_pass) != old_pass &&
        oldcrypt(pass, old_pass) != old_pass)) {
        old_pass = ob->query("ad_password");
        if (!stringp(old_pass) || (crypt(pass, old_pass) != old_pass &&
            oldcrypt(pass, old_pass) != old_pass)) {
            write(HIR "密码错误！\n" NOR);
            return;
        }
    }
    write("请输入新密码(至少五位，直接回车取消)：");
    input_to("get_new_pass", 1, ob);
}

string trans_char(int c) {
    return sprintf("%c ", c);
}

private void get_new_pass(string pass, object ob) {

    if (!objectp(ob)) {
        write("无法找到连接对象，此次操作中止了。\n");
        return;
    }

    if (pass == "") {
        write("操作取消了。\n");
        return;
    }

    if (strlen(pass) < 5) {
        write("对不起，密码至少要五位，请重新输入：");
        input_to("get_new_pass", 1, ob);
        return;
    }

    write("\n请再输入一次新密码：");
    input_to("confirm_new_pass", 1, ob, crypt(pass, 0));
}

private void confirm_new_pass(string pass, object ob, string new_pass) {
    object me;

    if (!objectp(ob)) {
        write("无法找到连接对象，此次操作中止了。\n");
        return;
    }

    write("\n");
    if (crypt(pass, new_pass) != new_pass) {
        write("对不起，您两次输入的并不相同，请重新输入你的新密码：");
        input_to("get_new_pass", 1, ob);
        return;
    }

    seteuid(getuid());
    if (!ob->set("password", new_pass)) {
        write("密码变更失败！\n");
        return;
    }
    ob->set("ad_password", new_pass);

    ob->save();
    me = this_player();
    log_file("static/passwd", sprintf("%s %s's normal passwd changed by %s(%s)\n",
        log_time(),
        ob->query("id"),
        geteuid(me),
        interactive(me) ? query_ip_name(me) : 0,
        ctime(time())));

    write("密码变更成功，下次登录用新密码。\n");
}

private void get_new_ad_pass(string pass, object ob) {

    if (!objectp(ob)) {
        write("无法找到连接对象，此次操作中止了。\n");
        return;
    }

    if (pass == "") {
        write("操作取消了。\n");
        return;
    }

    if (strlen(pass) < 5) {
        write(HIR "\n对不起，密码至少要五位。\n\n" NOR);
        write("请重新输入新密码：");
        input_to("get_new_ad_pass", 1, ob);
        return;
    }

    write("\n请再输入一次新密码：");
    input_to("confirm_new_ad_pass", 1, ob, crypt(pass, 0));
}

private void confirm_new_ad_pass(string pass, object ob, string new_pass) {
    object me;
    // object body;
    // string email;
    // string msg;

    if (!objectp(ob)) {
        write("无法找到连接对象，此次操作中止了。\n");
        return;
    }

    write("\n");
    if (crypt(pass, new_pass) != new_pass) {
        write("对不起，您两次输入的并不相同，请重新输入新密码：");
        input_to("get_new_ad_pass", 1, ob);
        return;
    }

    seteuid(getuid());
    if (!ob->set("ad_password", new_pass)) {
        write("密码变更失败！\n");
        return;
    }
    ob->set("password", new_pass);

    ob->save();
    me = this_player();
    log_file("static/passwd", sprintf("%s %s's super passwd changed by %s(%s)\n",
        log_time(),
        ob->query("id"),
        geteuid(me),
        interactive(me) ? query_ip_name(me) : 0,
        ctime(time())));

    write("密码变更成功。\n");
    if (ob->query_temp("create_temp"))
        destruct(ob);
    return;
}

int help(object me) {
    write(@HELP
指令格式 : passwd <玩家>

这个指令可以修改你的人物密码。如果是巫师，可以使用这个命令来
修改他人的密码。

HELP);
    return 1;
}
