#define GMCP_LOG 50

nosave string *gmcp_log = ({});

// msp_oob("!!SOUND(10001.wav L=1 V=100 U=https://mud.ren/storage/wav/)");
void msp_oob(string req) {
#if efun_defined(telnet_msp_oob)
    efun::telnet_msp_oob(req);
#else
    receive("<当前驱动不支持efun telnet_msp_oob()>\n");
#endif
}

protected int dump_gmcp_log() {
    write(implode(gmcp_log, "\n") + "\n");
    return 1;
}

private void log_gmcp(string msg) {
    gmcp_log = gmcp_log[<GMCP_LOG..] + ({ msg });
}

void send_gmcp(string gmcp) {
    efun::send_gmcp(gmcp);
}

varargs void sendGMCP(mapping data, mixed *modules...) {
    if (!has_gmcp())
        return;

    if (!mapp(data) || !sizeof(modules)) {
        return;
    } else {
        string msg = implode(modules, ".");
        catch(msg += " " + json_encode(data));
        log_gmcp("Sending: " + msg);
        send_gmcp(msg);
    }
}

private void gmcp_enable() {
    message("system", "<GMCP negotiation enabled>\n", this_object());
    sendGMCP(([ "mud_name": MUD_NAME ]), "Core", "Hello");
}

protected void init_gmcp() {
    if (!has_gmcp())
        return;
    gmcp_enable();

    // Mudlet Client
    if (env("GUI")) {
        sendGMCP(([ "version": env("GUI.version"), "url": env("GUI.url") ]), "Client", "GUI");
    }
    if (sizeof(env("Map"))) {
        sendGMCP(([ "url": env("Map") ]), "Client", "Map");
    }

    if (wizardp(this_player())) {
        add_action("dump_gmcp_log", "gmcp_log");
    }
}


// 万世点选客户端：物品类别（行囊分类格子/物品菜单用）
private string item_cat(object o) {
    if (o->query("money_id") == "lingshi")
        return "lingshi";
    if (o->query("money_id"))
        return "money";
    if (o->query("weapon_type") || o->query("armor_type"))
        return "equip";
    if (mapp(o->query("skill")))
        return "book";
    if (inherits("/inherit/medicine/pill", o) || inherits("/inherit/medicine/powder", o))
        return "med";
    if (o->query("food_remaining") || mapp(o->query("liquid")))
        return "food";
    return "stuff";
}


// 万世身份职业：显式 wanshi/identity 优先，其次按灵根境界/门派/出身推断；可叠加
private mapping identity_info(object ob) {
    string *ids = ({});
    string primary = "";
    mixed explicit = ob->query("wanshi/identity");
    string family = ob->query("family/family_name") || "";
    string born = (ob->query("born") || "") + (ob->query("born_family") || "");
    if (stringp(explicit) && explicit != "")
        ids += ({ explicit });
    else if (arrayp(explicit))
        ids += explicit;
    // 修行叠加：测过灵根或入青冥宗即修士（农户拜师后布局随之变）
    if ((ob->query("linggen/element") || family == "青冥宗") &&
        member_array("cultivator", ids) < 0)
        ids += ({ "cultivator" });
    else if (family != "" && member_array("wu", ids) < 0)
        ids += ({ "wu" });
    // 有官职即官员差役叠加（科举授官/官宦出身领授后布局随之变）
    if (ob->query("wanshi/guanzhi") && member_array("official", ids) < 0)
        ids += ({ "official" });
    // 有军籍即士卒叠加（军营入伍后布局随之变，退伍即去）
    if ((int)ob->query("junying/rank") && member_array("soldier", ids) < 0)
        ids += ({ "soldier" });
    if (!sizeof(ids)) {
        if (strsrch(born, "商") >= 0 || strsrch(born, "贾") >= 0)
            ids = ({ "merchant" });
        else if (strsrch(born, "书") >= 0 || strsrch(born, "儒") >= 0)
            ids = ({ "scholar" });
        else if (strsrch(born, "猎") >= 0)
            ids = ({ "hunter" });
        else if (strsrch(born, "官") >= 0 || strsrch(born, "吏") >= 0)
            ids = ({ "official" });
        else if (strsrch(born, "匠") >= 0 || strsrch(born, "工") >= 0)
            ids = ({ "artisan" });
        else if (strsrch(born, "农") >= 0 || strsrch(born, "田") >= 0)
            ids = ({ "farmer" });
        else
            ids = ({ "pingmin" });
    }
    primary = ids[0];
    // 已修行者主身份切修士，原出身保留在叠加列表
    if (member_array("cultivator", ids) >= 0 && !stringp(explicit))
        primary = "cultivator";
    return ([
        "identity": primary,
        "identities": ids,
        "profession": primary,
        "family": family,
        "realm_layer": (int)ob->query("xiuxian/layer"),
        "linggen": ob->query("linggen/element") || "",
        "source": explicit ? "explicit" : "inferred",
    ]);
}

// 万世人物属性页：先天六维/灵根/境界寿元/身份亲故/声望功名官职/关系要点
// 全部读真实字段；未测灵根、未引气、无功名官职如实下发空值，客户端显示未测/未习得
private string realm_name_of(int layer) {
    string *tiers = ({ "炼气", "筑基", "金丹", "元婴", "化神", "炼虚",
        "合体", "大乘", "渡劫", "飞升", "真仙", "金仙", "太乙",
        "大罗", "准圣", "圣人", "天道", "鸿蒙" });
    string *nums = ({ "一", "二", "三", "四", "五", "六", "七", "八",
        "九", "十", "十一", "十二" });
    if (layer <= 0)
        return "引气";
    if (layer > 216)
        layer = 216;
    return tiers[(layer - 1) / 12] + nums[(layer - 1) % 12] + "层";
}

private mapping attrs_info(object ob) {
    int layer = (int)ob->query("xiuxian/layer");
    int lifespan;
    int sw = (int)ob->query("wanshi/shengwang");
    string sw_tier;
    mapping rel = ob->query("ziyou/rel") || ([]);
    mapping relname = ob->query("ziyou/relname") || ([]);
    mixed *relations = ({});
    string *keys;
    int i, j;

    if (layer < 0)
        layer = 0;
    if (layer > 216)
        layer = 216;
    // 寿元公式与 tupo.lpc lifespan_of 同口径
    if (layer >= 13)
        lifespan = 250 + (layer - 13) * 10;
    else if (layer >= 1)
        lifespan = 90 + layer * 5;
    else
        lifespan = 90;
    // 声望名头与 shengwang.lpc 同口径
    if (sw >= 100)
        sw_tier = "江湖名宿";
    else if (sw >= 60)
        sw_tier = "名动一方";
    else if (sw >= 30)
        sw_tier = "小有名气";
    else if (sw >= 10)
        sw_tier = "初露锋芒";
    else
        sw_tier = "无名小卒";
    // 关系要点：按交情绝对值取前八，名字读 relname 账本
    keys = keys(rel);
    for (i = 0; i < sizeof(keys); i++)
        for (j = i + 1; j < sizeof(keys); j++)
            if (((int)rel[keys[j]] < 0 ? -(int)rel[keys[j]] : (int)rel[keys[j]]) >
                ((int)rel[keys[i]] < 0 ? -(int)rel[keys[i]] : (int)rel[keys[i]])) {
                string tmp = keys[i];
                keys[i] = keys[j];
                keys[j] = tmp;
            }
    for (i = 0; i < sizeof(keys) && i < 8; i++)
        relations += ({ ([ "name": relname[keys[i]] || keys[i],
            "value": (int)rel[keys[i]]]) });

    return ([
        "name": remove_ansi(ob->query("name") || ""),
        "age": (int)ob->query("age"),
        "gender": ob->query("gender") || "",
        // 先天六维：base 为洗属性落盘值，eff 为含武功加成的现值
        "str": (int)ob->query("str"), "str_eff": ob->query_str(),
        "int": (int)ob->query("int"), "int_eff": ob->query_int(),
        "con": (int)ob->query("con"), "con_eff": ob->query_con(),
        "dex": (int)ob->query("dex"), "dex_eff": ob->query_dex(),
        "kar": (int)ob->query("kar"),
        "per": (int)ob->query("per"), "per_eff": ob->query_per(),
        // 灵根出生定死隐藏：未测不下发属性品阶防泄底，
        // 测后 has=0 即无灵根，element/grade 为空串
        "linggen_tested": ob->query("linggen/tested_at") ? 1 : 0,
        "linggen_has": ob->query("linggen/tested_at") &&
        ob->query("linggen/element") ? 1 : 0,
        "linggen_element": ob->query("linggen/tested_at") ?
        (ob->query("linggen/element") || "") : "",
        "linggen_grade": ob->query("linggen/tested_at") ?
        (ob->query("linggen/grade") || "") : "",
        // 境界寿元：未引气 realm 为空串
        "realm": ob->query("xiuxian/realm") || "",
        "realm_name": ob->query("xiuxian/realm") ? realm_name_of(layer) : "",
        "layer": layer,
        "lifespan": lifespan,
        "lifespan_left": lifespan - (int)ob->query("age"),
        // 身份出身亲故
        "identity": identity_info(ob),
        "origin": ob->query("wanshi/origin") || "",
        "born": ob->query("born") || "",
        "family": ob->query("family/family_name") || "",
        "kin": ob->query("wanshi/kin") || "",
        "kin_room": ob->query("wanshi/kin_room") || "",
        "kin_affinity": (int)ob->query("wanshi/kin_affinity"),
        "couple": ob->query("couple/name") || "",
        "jiazu": ob->query("jiazu/name") || "",
        "bangpai": ob->query("bangpai/name") || "",
        // 声望功名官职
        "shengwang": sw,
        "shengwang_tier": sw_tier,
        "keju_rank": ob->query("wanshi/keju_rank") || "",
        "guanzhi": ob->query("wanshi/guanzhi") || "",
        "relations": relations,
    ]);
}

// gmcp - provides an interface to GMCP data received from the client
void gmcp(string req) {
    log_gmcp("Received: " + req);
    // todo 处理客户端请求
    if (req == "Char.Vitals.Get") {
        object ob = this_object();
        mapping my = ob->query_entire_dbase() || ([]);
        // 万世状态条分阶段：凡人只有体力/气血/饱食/口渴/精神；
        // 习武（有师门或学过武功）解锁内力；测灵根拜宗门引气后
        // 解锁灵力（炼气）/法力（筑基起），金丹起再解锁神识。
        int layer = (int)ob->query("xiuxian/layer");
        if (!layer)
            layer = 0;
        int stage_rank;
        string stage;
        mapping skills = ob->query_skills() || ([]);
        if (ob->query("xiuxian/realm")) {
            stage = "xiuxian";
            stage_rank = 2;
        } else if (ob->query("family/family_name") || sizeof(skills)) {
            stage = "wuxia";
            stage_rank = 1;
        } else {
            stage = "mortal";
            stage_rank = 0;
        }
        // 解锁提示只弹一次，落盘防重连重复
        if (stage_rank > (int)ob->query("vitals/stage_rank")) {
            ob->set("vitals/stage_rank", stage_rank);
            if (stage == "wuxia")
                tell_object(ob, "你感到丹田一热，一股暖流顺着经脉游走——内力解锁了。\n");
            else if (stage == "xiuxian")
                tell_object(ob, "你感到丹田一热，天地灵气丝丝缕缕汇入体内——灵力解锁了。\n");
        }
        // 精神（精力）池保底：老号 max_jingli 为 0，凡人也要有精神条
        if ((int)ob->query("max_jingli") < 100) {
            ob->set("max_jingli", 100);
            if (!(int)ob->query("jingli"))
                ob->set("jingli", 100);
            my = ob->query_entire_dbase() || ([]);
        }
        // 很奇怪的问题, 得加` || 0`, 否则对0值客户端可能是<userdata 1>
        mapping data = ([
            "stage": stage,
            "layer": layer,
            "hp": my["qi"] || 0,
            "max_hp": my["max_qi"] || 0,
            "jing": my["jing"] || 0,
            "max_jing": my["max_jing"] || 0,
            // 体力即精气池：差事劳作消耗，吃饭休息恢复（现有系统）
            "tili": my["jing"] || 0,
            "max_tili": my["max_jing"] || 0,
            // 精神即精力池
            "jingshen": my["jingli"] || 0,
            "max_jingshen": my["max_jingli"] || 0,
            "jingli": my["jingli"] || 0,
            "max_jingli": my["max_jingli"] || 0,
            "neili": my["neili"] || 0,
            "max_neili": my["max_neili"] || 0,
            // 灵力/法力与内力同池（引气诀修炼所得），按境界换名
            "lingli": my["neili"] || 0,
            "max_lingli": my["max_neili"] || 0,
            "lingli_name": layer >= 13 ? "法力" : "灵力",
            // 神识金丹（layer 25）起解锁，取精力池
            "shenshi": layer >= 25 ? (my["jingli"] || 0) : 0,
            "max_shenshi": layer >= 25 ? (my["max_jingli"] || 0) : 0,
            "food": my["food"] || 0,
            "max_food": ob->max_food_capacity(),
            "water": my["water"] || 0,
            "max_water": ob->max_water_capacity(),
            "exp": my["combat_exp"] || 0,
            "pot": (int)ob->query("potential") - (int)ob->query("learned_points"),
        ]);
        sendGMCP(data, "Char", "Vitals");
    } else if (req == "World.Armies.Get") {
        // 大军舆图：节点坐标/道路/军队位置下发，客户端 canvas 画旗帜
        sendGMCP(load_object("/adm/daemons/dajun_d")->gmcp_data(),
            "World", "Armies");
    } else if (req == "Char.Cailiao.Get") {
        // 材料仓库各档库存下发（点选取出选品质档/数量，万世叠加）
        sendGMCP(load_object("/adm/daemons/cailiao_d")->gmcp_data(
            this_object()), "Char", "Cailiao");
    } else if (req == "Char.Identity.Get") {
        sendGMCP(identity_info(this_object()), "Char", "Identity");
    } else if (req == "Char.Attrs.Get") {
        sendGMCP(attrs_info(this_object()), "Char", "Attrs");
    } else if (req == "Char.Items.Get") {
        // 万世行囊：身上物品结构化下发（分类格子点选）
        object *inv = all_inventory(this_object());
        mixed *items = ({});
        foreach (object o in inv) {
            if (sizeof(items) >= 100)
                break;
            items += ({ ([ "name": remove_ansi(o->short() || o->query("name") || ""),
                "id": o->query("id") || "", "cat": item_cat(o),
                "equipped": o->query("equipped") ? 1 : 0,
                "count": (int)o->query_amount() || 1 ]) });
        }
        sendGMCP(([ "items": items ]), "Char", "Items");
    } else if (req == "Room.Info.Get") {
        object ob = environment(this_object());
        object *inv;
        mixed *occupants;
        int occupant_count;
        mixed *items;
        mapping room_info;

        // 点选客户端：在场人物/物品随房间信息下发，点击生成指令（万世叠加）
        inv = ob ? all_inventory(ob) : ({});
        occupants = ({});
        occupant_count = 0;
        items = ({});
        foreach (object o in inv) {
            if (o == this_object() || !this_object()->visible(o))
                continue;
            if (o->is_character()) {
                occupant_count++;
                if (sizeof(occupants) < 30)
                    occupants += ({ ([ "name": remove_ansi(o->short() || o->query("name") || ""),
                        "id": o->query("id") || "",
                        "gender": o->query("gender") || "",
                        "title": remove_ansi(o->query("title") || ""),
                        "family": o->query("family/family_name") || "",
                        "player": userp(o) ? 1 : 0 ]) });
            } else if (sizeof(items) < 30) {
                items += ({ ([ "name": remove_ansi(o->short() || o->query("name") || ""),
                    "id": o->query("id") || "", "cat": item_cat(o) ]) });
            }
        }
        mapping hier = load_object("/adm/daemons/hierarchy_d")->info_of_room(ob);
        // 区域格子图：相邻房间名/地形 + 远处地点列表（mapfix-pilot）
        mapping exit_names = ([]);
        mapping exit_terrain = ([]);
        if (ob) {
            mapping ex = ob->query("exits") || ([]);
            foreach (string dir, string tgt in ex) {
                object troom = load_object(tgt);
                if (troom) {
                    exit_names[dir] = remove_ansi(troom->query("short") || "");
                    exit_terrain[dir] = troom->query("terrain") || "town";
                }
            }
        }
        room_info = ([
            "hierarchy": hier ? load_object("/adm/daemons/hierarchy_d")->path_string(hier) : "",
            "zhou": hier ? hier["zhou"] : "",
            "country_name": hier ? hier["country_name"] : "",
            "fu": hier ? hier["fu"] : "",
            "xian": hier ? hier["xian"] : "",
            "zhen": hier ? hier["zhen"] : "",
            "cun": hier ? hier["cun"] : "",
            "level": hier ? hier["level"] : "",
            "name": remove_ansi(ob->query("short") || ob->query("name") || ""),
            "exits": keys(ob->query("exits") || ([])),
            "area": ob->query("outdoors") || explode(base_name(ob), "/")[1],
            "hash": hash("md5", base_name(ob)),
            "occupants": occupants,
            "occupant_count": occupant_count,
            "items": items,
            "terrain": ob ? (ob->query("terrain") || "town") : "town",
            "exit_names": exit_names,
            "exit_terrain": exit_terrain,
            "places": keys(load_object("/adm/daemons/hierarchy_d")->station_map()),
            "month": NATURE_D->query_month(), "hour": NATURE_D->query_hour(),
            // 场景视图试点：房间可 set("scene", 类型) 覆盖客户端分类；
            // 天气取 NATURE_D 当日天时描述，客户端据此上雨雪雾滤镜
            "scene": ob ? (ob->query("scene") || "") : "",
            "weather_desc": remove_ansi(NATURE_D->outdoor_room_description()),
            "country": hier ? hier["country"] : "",
            "home": this_object()->query("jiayuan/site") || "",
            // 自由动作水源口径与服务端同一判定，客户端据此置灰
            "can_diaoyu": load_object("/cmds/usr/ziyou")->water_place(
                this_object(), "fish") ? 1 : 0,
            "can_dashui": load_object("/cmds/usr/ziyou")->water_place(
                this_object(), "water") ? 1 : 0,
            // 砍柴林地口径与服务端同一判定，客户端据此置灰
            "can_kanchai": load_object("/cmds/usr/ziyou")->wood_place(
                this_object()) ? 1 : 0
        ]);
        sendGMCP(room_info, "Room", "Info");
        // 音效示例
        if (room_info["name"] == "树林") {
            msp_oob("!!SOUND(10001.wav L=1 V=100 U=https://mud.ren/storage/wav/)");
        } else {
            msp_oob("!!SOUND(Off)");
        }
    }
}
