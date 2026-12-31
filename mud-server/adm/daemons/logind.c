// logind.c

#include <ansi.h>
#include <command.h>
#include <login.h>
#include <config.h>
#include <getconfig.h>
//#include "/u/mudren/mail_center/mail.h" // 包含读取邮件信息的函数

#define MUDLIST_CMD     "/cmds/usr/mudlist"
#define REBOOT_CMD      "/cmds/arch/reboot"

inherit F_DBASE;

nosave int wiz_lock_level = 0;

nosave string *movie;

string *banned_name = ({
    "你", "我", "他", "她", "它",
    "爸", "爷", "妈", "奶",
    "屎", "尿", "粪", "　",
});

string *banned_id = ({
    "admin", "all", "api", "arch", "auth",
    "cancel", "exit", "guest",
    "name", "new", "none",
    "quit", "root", "user", "wizard",
});

// 内部调用的函数
private void get_id(string arg, object ob);
private void get_passwd(string pass, object ob);
private void get_ad_passwd(string pass, object ob);
private void check_ok(object ob);
private void confirm_id(string yn, object ob);
private int resume_registration(object ob);
private void init_new_player(object user);

// 可以被外部调用的函数
object make_body(object ob);
varargs void enter_world(object ob, object user, int silent);
varargs void reconnect(object ob, object user, int silent);
object find_body(string name);
int check_legal_id(string arg);
int check_legal_name(string arg, int maxlen);

void create() {
    seteuid(ROOT_UID);
    set("channel_id", "连线精灵");
    set("name", HIW "连线精灵" HIM);
    if (intp(WIZ_LOCK_LEVEL))
        wiz_lock_level = WIZ_LOCK_LEVEL;
    else
        wiz_lock_level = 0;
}

void logon(object ob) {
    object *usr;
    int i, wiz_cnt, ppl_cnt, login_cnt;
    int iplimit;
    //int user_num;

    if (BAN_D->is_banned(query_ip_number(ob)) == 1) {
        write("你的地址在本 MUD 不受欢迎。\n");
        destruct(ob);
        return;
    }

    // write(CLR);
    color_cat(WELCOME);

    catch(MUDLIST_CMD->main());
    TIME_CMD->main();

    // if (! VERSION_D->is_version_ok() && ! VERSION_D->query_temp("operator"))
    //     write(HIY "现在本站正在同步版本，如果你不是巫师，请稍候再登录。\n\n" NOR);
    if (REBOOT_CMD->is_rebooting())
        write(HIY "现在本站正在准备重新启动，如果你不是巫师，请稍候再登录。\n\n" NOR);

    usr = users() + filter(children(LOGIN_OB), (: interactive :));
    wiz_cnt = 0;
    ppl_cnt = 0;
    login_cnt = 0;
    iplimit = 0;
    for (i = 0; i < sizeof(usr); i++) {
        if (query_ip_number(usr[i]) == query_ip_number(ob)) iplimit++;
        if (base_name(usr[i]) == LOGIN_OB) login_cnt++;
        else if (wizardp(usr[i])) {
            if (!usr[i]->query("env/invisible")) wiz_cnt++;
        } else ppl_cnt++;
    }

#if 0
    if (iplimit > 9) {
        write("对不起，" + LOCAL_MUD_NAME() + "限制相同ip多重登录。\n");
        destruct(ob);
        return;
    }
#endif

    if (iplimit > 1)
        printf("您所在的地址已有 " HIY "%d" NOR " 位玩家在线上。\n", iplimit - 1);

    printf("目前共有 " CYN "%d" NOR " 位巫师、"
        CYN "%d" NOR " 位玩家在线上，以及 "
        CYN "%d" NOR " 位使"
        "用者尝试连线中。\n\n", wiz_cnt, ppl_cnt, login_cnt);

    write("请输入账号(3到10个英文字母，新玩家自选一个即可)：");
    input_to("get_id", ob);
}

private void get_id(string arg, object ob) {
    object ppl;
    arg = trim(lower_case(arg));

    if (!check_legal_id(arg)) {
        write("请输入账号(3到10个英文字母，新玩家自选一个即可)：");
        input_to("get_id", ob);
        return;
    }

    // 离线发呆不占连接名额，原有离线修行仍计入。
    if (intp(MAX_USERS) && MAX_USERS > 0) {
        if ((string)SECURITY_D->get_status(arg) == "(player)" &&
            sizeof(filter_array(
                users(),
                (: interactive($1) || $1->query("doing") :)
            )) >= MAX_USERS) {
            ppl = find_body(arg);
            // 已在场的角色仍可重连。
            if (!ppl) {
                write("对不起，" + LOCAL_MUD_NAME() +
                    "的使用者已经太多了，请待会再来。\n");
                destruct(ob);
                return;
            }
        }
    }

    if (wiz_level(arg) < 1) {
        // if (! VERSION_D->is_version_ok() && ! VERSION_D->query_temp("operator"))
        // {
        //     write("现在本站正在同步版本中，暂时不能登录，请稍候再尝试。\n");
        //     destruct(ob);
        //     return;
        // }
        if (REBOOT_CMD->is_rebooting() && !find_player(arg)) {
            write("现在本站正准备重新启动，暂时不能登录，请稍候再尝试。\n");
            destruct(ob);
            return;
        }
    }

    if ((string)ob->set("id", arg) != arg) {
        write("Failed setting user name.\n");
        destruct(ob);
        return;
    }

    // if (arg == "new" || arg == "guest")
    // {
    //     // If guest, refuse them create the character.
    //     confirm_id("no", ob);
    //     return;
    // }

    if (file_size(ob->query_save_file() + __SAVE_EXTENSION__) >= 0) {
        if (ob->restore()) {
            write("请输入密码：");
            input_to("get_passwd", 1, ob);
            return;
        }
        write("您的人物储存档出了一些问题，请利用 guest 人物通知巫师处理。\n");
        destruct(ob);
        return;
    }

    write(HIG "\n这是新账号[" HIY + (string)ob->query("id") + HIG "]，三步建好："
        "设一个密码、起中文角色名、选性别。不用邮箱，也没有第二个密码。\n" NOR);
    write("请设置密码(至少五位)：");
    input_to("new_password", 1, ob);
}

nomask int matches_password(string str, string password) {
    if (password[0..2] == "$6$")
        return crypt(str, password) == password;
    else
        return oldcrypt(str, password) == password || crypt(str, password) == password;
}

private void get_passwd(string pass, object ob) {
    string ad_pass;
    string my_pass;

    my_pass = ob->query("password");
    ad_pass = ob->query("ad_password");
    // if (!stringp(my_pass) || crypt(pass, my_pass) != my_pass)
    if (!stringp(my_pass) || !matches_password(pass, my_pass)) {
        // if (!stringp(ad_pass) || crypt(pass, ad_pass) != ad_pass)
        if (!stringp(ad_pass) || !matches_password(pass, ad_pass)) {
            write("密码错误！\n");
            destruct(ob);
            return;
        }
        // 单密码制：旧版备用密码也能直接登录，后台同步为唯一密码，
        // 不再强制重置，避免玩家在双密码之间循环。
        if (ad_pass[0..2] != "$6$")
            ad_pass = crypt(pass, 0);
        ob->set("ad_password", ad_pass);
        ob->set("password", ad_pass);
        ob->save();
        if (resume_registration(ob))
            return;
        check_ok(ob);
        return;
    }
    // 升级老玩家的登录密码
    if (my_pass[0..2] != "$6$") {
        ob->set("password", crypt(pass, 0));
    }
    if (!stringp(ad_pass)) {
        // 单密码制：后台把管理密码字段同步为登录密码，不再问玩家。
        ob->set("ad_password", ob->query("password"));
    }
    if (resume_registration(ob))
        return;
    check_ok(ob);
}

// 注册中途断线续走：账号已落盘但人物还没建好时，接着问缺的那一步，
// 不从头注册。人物存档已存在则返回 0，走正常登录。
private int resume_registration(object ob) {
    string id;

    id = ob->query("id");
    if (file_size(sprintf(DATA_DIR "user/%c/%s", id[0], id) +
        __SAVE_EXTENSION__) >= 0)
        return 0;
    if (!stringp(ob->query("surname")) || !stringp(ob->query("purename"))) {
        write(HIG "\n账号已建好，接着上次：请输入中文角色名"
            "(二到四个汉字，如心魇说)：" NOR);
        input_to("get_full_name", ob);
        return 1;
    }
    write(HIG "\n账号已建好，接着上次选性别：男性输" HIY " m" NOR +
        HIG "，女性输" HIY " f" NOR + HIG "（也可直接输男或女）：" NOR);
    input_to("get_gender", ob);
    return 1;
}

private void check_ok(object ob) {
    object user;

    // Check if we are already playing.
    user = find_body(ob->query("id"));
    if (user) {
        if (user->is_net_dead()) {
            reconnect(ob, user);
            return;
        }
        write(WHT "\n您要将另一个连线中的相同人物赶出去，取而代之吗？(" HIY "y/n" NOR + WHT ")" NOR);
        input_to("confirm_relogin", ob, user);
        return;
    }

    user = MESSAGE_D->find_chatter(ob->query("id"));
    if (objectp(user)) {
        write("你把正在聊天的ID踢了出去。\n");
        MESSAGE_D->user_logout(user, user->name(1) + "从" +
            query_ip_number(ob) + "连线进入世界，把你踢了出去。\n");
    }

    if (objectp(user = make_body(ob))) {
        if (user->restore()) {
            mixed err;
            string msg;

            log_file("usage", sprintf("%s(%s) loggined from %s (%s)\n",
                user->query("name"), user->query("id"),
                query_ip_number(ob), ctime(time())));

            if (ob->query("last_on") <= time() &&
                ob->query("last_on") > time() - 30 &&
                !wiz_level(user)) {
                write(WHT "\n你距上次退出只有" HIY + chinese_number(time() - ob->query("last_on")) +
                    NOR + WHT "秒钟，请稍候再登录。\n" NOR);
                destruct(user);
                destruct(ob);
                return;
            }

            user->set_temp("logon_time", time());
            if (err = catch(enter_world(ob, user))) {
                user->set_temp("error", err);
                msg = HIR "\n进入这个世界时出了一些问题，需要和巫师联系处理。\n\n" NOR;
                if (mapp(err))
                    msg += MASTER_OB->standard_trace(err, 1);
                user->set_temp("error_message", msg);
                tell_object(user, msg);
            }
            return;
        } else {
            destruct(user);
            write(HIR "\n无法读取你的数据档案，您需要和巫师联系。\n" NOR);
            if (CONFIG_D->query_int("ask_recreate")) {
                write(WHT "你可以选择重新创造玩家(y/n)：" NOR);
                input_to("create_new_player", ob);
            } else
                destruct(ob);
        }
    } else
        write(HIR "无法创建该玩家，你可以尝试重新登录或是和巫师联系。\n" NOR);
}

private void create_new_player(string yn, object ob) {
    if (yn != "y" && yn != "Y") {
        write("\n那好吧，本次连接登录失败了。");
        destruct(ob);
        return;
    }

    write(HIW "\n现在开始重新创造 " HIY + ob->query("id") +
        HIW " 这个玩家。\n" NOR);
    confirm_id(yn, ob);
}

private void confirm_relogin(string yn, object ob, object user) {
    object old_link;

    if (!yn || yn == "") {
        write(WHT "\n您要将另一个连线中的相同人物赶出去，取而代之吗？(" HIY "y/n" NOR + WHT ")" NOR);
        input_to("confirm_relogin", ob, user);
        return;
    }

    if (yn[0] != 'y' && yn[0] != 'Y') {
        write("好吧，欢迎下次再来。\n");
        destruct(ob);
        return;
    }

    if (user) {
        tell_object(user, "有人从别处( " + query_ip_number(ob) + " )连线取代你所控制的人物。\n");
        log_file("usage", sprintf("%s(%s) replaced by %s (%s)\n",
            user->query("name"), user->query("id"),
            query_ip_number(ob), ctime(time())));

        // Kick out tho old player.
        old_link = user->query_temp("link_ob");
        if (old_link) {
            exec(old_link, user);
            destruct(old_link);
        }
    } else {
        write("在线玩家断开了连接，你需要重新登陆。\n");
        destruct(ob);
        return;
    }

    reconnect(ob, user);
}

private void confirm_id(string yn, object ob) {
    // 旧入口保留兼容：新账号已在 get_id 直接进入设密码流程。
    write("请设置密码(至少五位)：");
    input_to("new_password", 1, ob);
}

private void get_full_name(string arg, object ob) {
    string surname;
    string purename;
    string result;
    int len;

    arg = trim(arg);
    len = strlen(arg);
    if (len < 2 || len > 4 || !check_legal_name(arg, 4)) {
        write("请输入中文角色名(二到四个汉字，如心魇说)：");
        input_to("get_full_name", ob);
        return;
    }
    if (stringp(result = NAME_D->invalid_new_name(arg))) {
        write("对不起，" + result);
        write("请输入中文角色名(二到四个汉字，如心魇说)：");
        input_to("get_full_name", ob);
        return;
    }
    // 存档仍分 surname/purename 两字段，后台自动拆，玩家只输全名一次。
    if (len == 4) {
        surname = arg[0..1];
        purename = arg[2..3];
    } else {
        surname = arg[0..0];
        purename = arg[1..len - 1];
    }
    ob->set("surname", surname);
    ob->set("purename", purename);
    ob->save();
    write(WHT "角色名「" HIY + arg + WHT "」。最后选性别：男性输" HIY " m" NOR +
        WHT "，女性输" HIY " f" NOR + WHT "（也可直接输男或女）：" NOR);
    input_to("get_gender", ob);
}

private void new_password(string pass, object ob) {
    write("\n");
    if (strlen(pass) < 5) {
        write("密码至少要五位，请重新设置密码：");
        input_to("new_password", 1, ob);
        return;
    }
    ob->set_temp("password", crypt(pass, 0));
    write("请再输入一次密码确认：");
    input_to("confirm_password", 1, ob);
}

private void confirm_password(string pass, object ob) {
    // mapping my;
    string old_pass;

    write("\n");
    old_pass = ob->query_temp("password");
    if (!matches_password(pass, old_pass)) {
        write(HIR "\n两次输入的密码不同，请重新设置密码：" NOR);
        input_to("new_password", 1, ob);
        return;
    }

    ob->set("password", old_pass);
    // 单密码制：管理密码字段后台同步同一密码，玩家永远只记一个。
    ob->set("ad_password", old_pass);
    if (ob->query_temp("reset_password")) {
        // 这是用户修改自己的密码分支流程，不是创建
        // 用户分支，因此转移到 check_ok 函数继续执
        // 行。
        ob->save();
        check_ok(ob);
        return;
    }
    ob->save();
    write(HIG "\n密码设好了。请输入中文角色名(二到四个汉字，如心魇说)，"
        "这个名字代表你的人物，以后不能更改：" NOR);
    input_to("get_full_name", ob);
}

private void get_gender(string gender, object ob) {
    object user;

    write("\n");
    if (gender == "") {
        write(WHT "选性别：男性输" HIY " m" NOR + WHT "，女性输" HIY " f" NOR +
            WHT "（也可直接输男或女）：" NOR);
        input_to("get_gender", ob, user);
        return;
    }

    if (gender[0] == 'm' || gender[0] == 'M' || gender == "男" || gender == "男性")
        ob->set_temp("gender", "男性");
    else if (gender[0] == 'f' || gender[0] == 'F' || gender == "女" || gender == "女性")
        ob->set_temp("gender", "女性");
    else {
        write(WHT "选性别：男性输" HIY " m" NOR + WHT "，女性输" HIY " f" NOR +
            WHT "（也可直接输男或女）：" NOR);
        input_to("get_gender", ob, user);
        return;
    }

    if (find_body(ob->query("id"))) {
        write(HIR "这个玩家现在已经登录到这个世界上了，请"
            "退出重新连接。\n" NOR);
        destruct(ob);
        return;
    }

    ob->set("body", USER_OB);
    if (!objectp(user = make_body(ob))) {
        write(HIR "\n你无法登录这个新的人物，请重新选择。\n" NOR);
        destruct(ob);
        return;
    }
    user->set("str", 14);
    user->set("dex", 14);
    user->set("con", 14);
    user->set("int", 14);
    user->set("per", 20);
    user->set("gender", ob->query_temp("gender"));
    ob->set("registered", 0);
    user->set("registered", 0);
    // log_file("usage", sprintf("%s(%s) was created from %s (%s)\n",
    //         user->query("name"), user->query("id"),
    //         query_ip_number(ob), ctime(time())));
    init_new_player(user);
    enter_world(ob, user);
    write("\n");
}

object make_body(object ob) {
    string err;
    object user;
    //int n;

    if (!is_root(previous_object())) {
        log_file("static/security",
            sprintf("%s try to create player(%s) on %s.\n",
                (string)geteuid(previous_object()),
                (string)ob->query("id"),
                ctime(time())));
        write("你没有权限创建玩家。\n");
        return 0;
    }

    user = new(USER_OB);
    if (!user) {
        write("现在可能有人正在修改使用者对象的程序，无法进行复制。\n");
        write(err + "\n");
        return 0;
    }
    // 设置玩家对象ID
    seteuid(ob->query("id"));
    export_uid(user);
    export_uid(ob);
    seteuid(getuid());

    user->set("id", ob->query("id"));
    user->set("surname", ob->query("surname"));
    user->set("purename", ob->query("purename"));
    user->set_name(0, ({ ob->query("id") }));
    return user;
}

private void init_new_player(object user) {
    // 初始化必要属性
    user->set("title", "普通百姓");
    user->set("birthday", time());
    user->set("potential", 99);
    user->set("food", (user->query("str") + 10) * 10);
    user->set("water", (user->query("str") + 10) * 10);
    user->set("channels", ({ "chat", "rumor", "party",
        "bill", "sing", "family", "rultra" }));

    // 记录名字
    NAME_D->map_name(user->query("name"), user->query("id"));
    // 设置必要的环境参数
    user->set("env/auto_regenerate", 1);
    user->set("env/auto_get", 1);
    user->set("env/wimpy", 60);
    user->set("env/no_autoultra", 1);
    // 缓存到数据库
    if (env("CACHE_DATA")) {
        CACHE_D->insert(user, time());
    }
}

varargs void enter_world(object ob, object user, int silent) {
    object cloth, shoe;
    string startroom;
    string ipname;
    // int new_mail_n;
    object sob;  // 检查身上物品是否过多，查询是否有作弊嫌疑
    int i;
    string *sobs = ({
        "xisui xiandan",
        "wuji xiandan",
        "tonghui xiandan",
        "zhuyuan xiandan",
        "wuhua guo",
    });

    if (!is_root(previous_object()))
        return;

    user->set_temp("link_ob", ob);
    ob->set_temp("body_ob", user);
    ob->set("registered", user->query("registered"));
    if (interactive(ob)) exec(user, ob);

    write("\n目前权限：" + wizhood(user) + "\n");

    user->setup();
    if (user->query("age") == 14) {
        user->set("food", user->max_food_capacity());
        user->set("water", user->max_water_capacity());
    }

    // In case of new player, we save them here right aftre setup
    // compeleted.
    user->set("last_save", time());
    user->save();
    ob->save();

    // check the user
    UPDATE_D->check_user(user);

    if (wizhood(user) == "(player)") {
        if (user->query("class") == "bonze") {
            if (user->query("gender") == "女性") {
                cloth = new("/clone/cloth/ni-cloth.c");
                shoe = new("/clone/cloth/ni-xie.c");
            } else {
                cloth = new("/clone/cloth/seng-cloth.c");
                shoe = new("/clone/cloth/seng-xie.c");
            }
        } else {
            if (user->query("class") == "taoist") {
                if (user->query("gender") == "女性") {
                    cloth = new("/clone/cloth/daogu-cloth.c");
                    shoe = new("/clone/cloth/dao-xie.c");
                } else {
                    cloth = new("/clone/cloth/dao-cloth.c");
                    shoe = new("/clone/cloth/dao-xie.c");
                }
            } else {
                if (user->query("gender") == "女性") {
                    shoe = new("/clone/cloth/female-shoe.c");
                    cloth = new(sprintf("/clone/cloth/female%d-cloth.c", 1 + random(8)));
                } else {
                    shoe = new("/clone/cloth/male-shoe.c");
                    cloth = new(sprintf("/clone/cloth/male%d-cloth.c", 1 + random(8)));
                }
            }
        }

        cloth->move(user);
        catch(cloth->wear());
        shoe->move(user);
        catch(shoe->wear());
    } else {
        if (user->query("gender") == "女性") {
            cloth = new("/clone/cloth/yunshang");
            cloth->move(user);
            cloth->wear();
        } else {
            cloth = new("/clone/cloth/jinduan");
            shoe = new("/clone/cloth/xianlv");
            cloth->move(user);
            cloth->wear();
            shoe->move(user);
            shoe->wear();
        }
    }

    if (cloth && (!environment(cloth) || !cloth->query("equipped")))
        destruct(cloth);

    if (shoe && (!environment(shoe) || !shoe->query("equipped")))
        destruct(shoe);

    if (!silent) {
        string term_type;

        color_cat(MOTD);

        write("你连线进入" + LOCAL_MUD_NAME() + "。\n");
        if (term_type = ob->query_temp("terminal_type")) {
            write("客户端版本为 " + term_type + "。\n");
            user->set_temp("terminal_type", term_type);
        }
        write("\n");
        // 16岁以后再选天性（未投胎的新魂先走完阴曹地府开局）
        if (!stringp(user->query("character")) && user->query("age") >= 16 &&
            stringp(user->query("born"))) {
            if (user->is_ghost())
                user->reincarnate();
            user->set("startroom", REGISTER_ROOM);
        } else if (!stringp(user->query("born"))) {
            // 阴曹地府开局：鬼门关报到、奈何桥喝汤、判官殿查簿、
            // 阎罗殿投胎，按 yincao/step 断线续走；已选出身的
            // 老未投胎号直接回阎罗殿，不打回重走。
            int yincao_step = (int)user->query("yincao/step");

            if (user->is_ghost())
                user->reincarnate();
            if (yincao_step >= 3 || user->query("wanshi/origin"))
                user->set("startroom", BORN_ROOM);
            else if (yincao_step == 2)
                user->set("startroom", "/d/register/yincao/panguandian");
            else if (yincao_step == 1)
                user->set("startroom", "/d/register/yincao/naiheqiao");
            else
                user->set("startroom", "/d/register/yincao/guimenguan");
        }

        if (user->is_in_prison())
            startroom = user->query_prison();
        else if (user->is_ghost())
            startroom = DEATH_ROOM;
        else if (!stringp(startroom = user->query("startroom")) ||
            (file_size(startroom + ".c") < 0 &&
                file_size(startroom + ".lpc") < 0))
            startroom = START_ROOM;

        if (!catch(load_object(startroom)))
            user->move(startroom);
        else {
            user->move(START_ROOM);
            startroom = START_ROOM;
            user->set("startroom", START_ROOM);
        }
        tell_room(startroom, user->query("name") +
            "连线进入这个世界。\n", ({ user }));
    }

    if (ob->query("registered")) {
        if (!(ob->query("login_times"))) {
            write(NOR "\n欢迎回到" + LOCAL_MUD_NAME() + "。\n");
            // show rules
            color_cat(UNREG_MOTD);
            ob->set("login_times", 1);
            CHANNEL_D->do_channel(
                this_object(),
                "chat",
                "欢迎新玩家" + user->short() + "来到" + LOCAL_MUD_NAME() + "。"
            );
        } else {
            ob->add("login_times", 1);
            write(NOR "\n你是第 " + ob->query("login_times") + " 次光临" + LOCAL_MUD_NAME() + "。\n");
            write("\n你上次是 " + HIG + ctime(ob->query("last_on")) + NOR + " 从 " + HIR +
                ob->query("last_from") + NOR + " 连接的。\n");
        }
    }

    // 检查同盟情况
    "/cmds/usr/league"->main(this_player(), "check");

    for (i = 0; i < sizeof(sobs); i++) {
        if (wizardp(this_player())) break;

        if (objectp(sob = present(sobs[i], this_player()))) {
            if (sob->query_amount() > 99)
                log_file("warning", this_player()->name() + "(" +
                    this_player()->query("id") + ") has more than" + " " +
                    sob->query_amount() + " " + sobs[i] + "\n");

            if (sob->query_amount() > 999) {
                log_file("logind_throw", this_player()->name() + " had been throwed by 连线精灵。\n");
                this_player()->get_into_prison(this_object(), 0, 144400);
                break;
            }
        }
    }
    // 针对老玩家的提醒
    // if (ob->query("ad_password")[0..2] != "$6$")
    // {
    //     tell_object(this_player(), HBRED "\n你的管理密码没有升级为SHA512加密，为了账号安全请使用" HIY " passwd " NOR HBRED "修改管理密码。" NOR "\n");
    // }
    /*
    // 检查是否有新邮件未读
    new_mail_n = get_info(user->query("id"), "newmail", "", 0);

    if (new_mail_n)
        tell_object(user, HIG"【万世邮件系统】：你有 "
                    HIY + new_mail_n + HIG " 封新邮件，请到邮件中心查阅！\n" NOR);
    */
    CHANNEL_D->do_channel(this_object(), "sys",
        sprintf("%s(%s)由[%s]连线进入。",
            user->name(), user->query("id"),
            (ipname = query_ip_number(user)) ? ipname : "未知地点"));

#if INSTALL_EXAMINE
    EXAMINE_D->examine_player(user);
#endif

    if (wizhood(user) != "(admin)" &&
        EXAMINE_D->query("log_by/" + user->query("id")))
        user->start_log();

    // notice user the user of this mud
    NEWS_D->prompt_user(user);

    if ((user->query("qi") < 0 || user->query("jing") < 0) && living(user))
        user->unconcious();
}

varargs void reconnect(object ob, object user, int silent) {
    //int new_mail_n;
    object sob;  // 检查身上物品，是否有作弊嫌疑
    int i;
    string *sobs = ({
        "xisui xiandan",
        "wuji xiandan",
        "tonghui xiandan",
        "zhuyuan xiandan",
        "wuhua guo",
    });

    user->set_temp("link_ob", ob);
    ob->set_temp("body_ob", user);
    exec(user, ob);

    user->reconnect();


    if (!silent && (!wizardp(user) || !user->query("env/invisible"))) {
        tell_room(environment(user), user->query("name") + "重新连线回到这个世界。\n",
            ({ user }));
    }

    // 检查同盟情况
    "/cmds/usr/league"->main(this_player(), "check");

    for (i = 0; i < sizeof(sobs); i++) {
        if (wizardp(this_player())) break;

        if (objectp(sob = present(sobs[i], this_player()))) {
            if (sob->query_amount() > 50)
                log_file("warning", this_player()->name() + "(" +
                    this_player()->query("id") + ") has more than" + " " +
                    sob->query_amount() + " " + sobs[i] + "\n");
            if (sob->query_amount() > 100) {
                log_file("logind_throw", this_player()->name() + " had been throwed by 连线精灵。\n");
                this_player()->get_into_prison(this_object(), 0, 144400);
                break;
            }
        }
    }

    // tell_object(this_player(), HIG "\n今后请使用" HIY " wenxuan " HIG "命令查阅游戏的文章选集。\n\n");
    /*
    // 检查是否有新邮件未读
    new_mail_n = get_info(user->query("id"), "newmail", "", 0);

    if (new_mail_n)
        tell_object(this_player(), HIG"【万世邮件系统】：你有 "
                    HIY + new_mail_n + HIG " 封新邮件，请到邮件中心查阅！\n" NOR);
    */
    CHANNEL_D->do_channel(this_object(), "sys",
        sprintf("%s(%s)由[%s]重新连线进入。", user->query("name"),
            user->query("id"), query_ip_number(user)));
}

int check_legal_id(string id) {
    int i;
    /*
    if (id == "all")
    {
        write(WHT "\n对不起，[" HIC "all" NOR + WHT "]这个词有着特"
              "殊的含意，不能用做账号。\n" NOR);
        return 0;
    }
    */
    if (member_array(id, banned_id) != -1) {
        write("对不起，" HIC "“" + id + "”" NOR "这个词有着特"
            "殊的含意，不能用做账号。\n");
        return 0;
    }

    i = strlen(id);

    if ((i < 3) || (i > 10)) {
        write(WHT "\n对不起，你的账号必须是" HIY " 3 " NOR +
            WHT "到" HIY " 10 " NOR + WHT "个英文字母。\n" NOR);
        return 0;
    }

    while (i--) {
        if (id[i] < 'a' || id[i] > 'z') {
            write(WHT "\n对不起，你的账号只能用英文字母。\n" NOR);
            return 0;
        }
    }

    return 1;
}

int check_legal_name(string name, int maxlen) {
    int i;

    i = strlen(name);

    if (!is_chinese(name)) {
        write(WHT "对不起，请您用「" HIY "中文" NOR + WHT
            "」取名字。\n" NOR);
        return 0;
    }

    if ((i < 1) || (i > maxlen)) {
        write(WHT "对不起，你的中文姓名不能太长。\n" NOR);
        return 0;
    }

    if (member_array(name, banned_name) % 2 == 0) {
        write(WHT "对不起，这种姓名会造成其他人的困扰。\n" NOR);
        return 0;
    }

    return 1;
}

object find_body(string name) {
    return find_player(name);
}

int set_wizlock(int level) {
    if (wiz_level(this_player(1)) <= level)
        return 0;

    if (geteuid(previous_object()) != ROOT_UID)
        return 0;

    wiz_lock_level = level;
    return 1;
}
