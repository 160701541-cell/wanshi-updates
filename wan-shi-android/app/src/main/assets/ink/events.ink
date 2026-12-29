// 《万世》事件叙事分片（预写库首批种子）
// 全量规划：106模板×3结果分支×2语气=636条×500字，knot+choice 原生分支。
// 数值铁律：脚本只提议，引擎结算。查账/扣款/落账全走 EXTERNAL 白名单
// （InkBridge.InkExternals.WHITELIST），fallback 函数供 inklecate 编译与
// 无引擎预览（Inky）使用，运行时由引擎绑定覆盖。

// batch5 编译修正：参数名改 p_*，原 npc_name/favor/grudge/trust 与 world_bible VAR 重名被 inklecate 拒。
EXTERNAL ledger_favor(p_npc)
EXTERNAL ledger_grudge(p_npc)
EXTERNAL ledger_trust(p_npc)
EXTERNAL player_silver()
EXTERNAL player_realm_tier()
EXTERNAL player_karma()
EXTERNAL spend_silver(amount, reason)
EXTERNAL apply_relation(p_npc, p_favor, p_grudge, p_trust, reason)

=== function ledger_favor(p_npc) ===
~ return favor
=== function ledger_grudge(p_npc) ===
~ return grudge
=== function ledger_trust(p_npc) ===
~ return trust
=== function player_silver() ===
~ return silver
=== function player_realm_tier() ===
~ return realm_tier
=== function player_karma() ===
~ return karma
=== function spend_silver(amount, reason) ===
~ return silver >= amount
=== function apply_relation(p_npc, p_favor, p_grudge, p_trust, reason) ===
~ return favor

// ===== 事件种子一：商队迟到（日常池，分支+账本条件+扣款校验）=====
=== event_caravan_late ===
# event:caravan_late # scene:market
米行的伙计愁眉苦脸：「青河县的商队三天没到了，盐和新米都断了货。客官要是往青河方向去，能不能顺路打听打听？」{ledger_favor("周掌柜") >= 50:周掌柜在旁边搭话：「这位是自己人，托他准没错。」}
* [答应顺路打听] -> caravan_accept
* {player_silver() >= 50} [出五十文雇脚夫去探路] -> caravan_hire
* [摇头走开] -> caravan_refuse

= caravan_accept
你应了下来。伙计千恩万谢，塞给你一包干粮：「路上小心，临河那段官道昨儿塌了半边，绕着走。」
~ apply_relation("周掌柜", 2, 0, 1, "答应打听商队")
-> DONE

= caravan_hire
{spend_silver(50, "雇脚夫探商队"):
    脚夫接了钱，拍着胸脯保证天黑前回来报信。伙计松了口气，连声道谢。
    ~ apply_relation("周掌柜", 3, 0, 2, "出钱雇脚夫探商队")
- else:
    你摸了摸钱袋，数目不够，只好作罢。伙计叹了口气：「那……再等等吧。」
}
-> DONE

= caravan_refuse
你摆摆手走开。伙计望着你的背影，嘟囔了一句，继续对着空荡荡的官道发愁。
-> DONE

// ===== 事件种子二：旧怨寻仇（账本驱动，粘性选项防刷）=====
=== event_grudge_confront ===
# event:grudge_confront # mood:hostile
{npc_name}堵在巷口，眼睛通红：「旧账，今天该算算了。」{ledger_grudge(npc_name) >= 60:他手里攥着家伙，显然不是来吵架的。|他嘴上凶，眼神却有些闪躲。}
+ [赔礼道歉，认下旧账] -> grudge_apologize
+ [亮出家伙，硬碰硬] -> grudge_fight
+ [转身就跑] -> grudge_flee

= grudge_apologize
你把话说软，又认了错。{npc_name}攥着家伙的手慢慢松了：「……算你还有点良心。这账，往后再说。」
~ apply_relation(npc_name, 0, -15, 0, "赔礼道歉化解旧怨")
-> DONE

= grudge_fight
# sfx:combat
话不投机，当场动起手来。巷子里鸡飞狗跳，惊动了半条街的人。（战斗结算归引擎，脚本只叙事。）
~ apply_relation(npc_name, -5, 10, -5, "与寻仇者动手")
-> DONE

= grudge_flee
你撒腿就跑，身后骂声追了半条街。跑得了和尚跑不了庙，这笔账，迟早还要算。
~ apply_relation(npc_name, 0, 5, -2, "逃避寻仇")
-> DONE

// ===== 事件种子三：坊市捡漏（境界门禁+业障提示）=====
=== event_market_bargain ===
# event:market_bargain # scene:market_cultivator
散修摊位角落里压着一块灰扑扑的石头，标价二十两。{player_realm_tier() >= 1:你神识一扫，石头里竟有微弱的灵气波动——是块蒙尘的灵材。|你看了半天，只觉得是块普通的石头。}
* {player_realm_tier() >= 1} [不动声色，买下它] -> bargain_buy
* [讨价还价] -> bargain_haggle
* [转身离开] -> DONE

= bargain_buy
{spend_silver(20, "坊市购灵材"):
    你付了钱，把石头揣进怀里。散修头也不抬，仿佛卖掉的真只是一块石头。
- else:
    钱袋不够二十两，你只能眼睁睁看着机缘溜走。
}
-> DONE

= bargain_haggle
「十两。」散修终于抬起眼皮：「不卖。识货的人，不还价。」{player_karma() >= 50:他多看了你一眼，像是嗅到了什么，往后挪了挪摊位。}
-> DONE

// ===== batch5 C路补齐：日常/关系/大势各一（模板id对齐 TextEventRegistry）=====
// 路由：daily-fire->event_daily_fire / rel-trust->event_rel_trust /
// hazard-famine->event_hazard_famine，映射表见 text/InkRouting.kt。
// 数值口径同种子：查账 ledger_*、扣款 spend_silver、落账 apply_relation，
// 全走 EXTERNAL 白名单，脚本不直接改账本变量。银两数目暂按「文」叙事，
// 与种子 bargain_buy「二十两」同字段单位不一，待引擎统一（见 README-C5）。

// ===== 事件四：邻里走水（日常池 daily-fire）=====
=== event_daily_fire ===
# event:daily_fire # tier:daily # scene:settlement # mood:urgent # sfx:fire
半夜里锣声大作，{npc_name}家灶房起了火，火舌已经舔上房檐。街坊们提着水桶乱作一团，{npc_name}抱着孩子站在院里，脸被烟熏得发黑。{ledger_favor(npc_name) >= 50:他一眼瞧见你，像抓住了主心骨：「你可来了，快帮我一把！」|{ledger_favor(npc_name) >= 20:他瞧见你，急得直招手：「搭把手，搭把手！」}}
* [挑水上房，压住火头] -> fire_bucket
* {player_silver() >= 30} [出三十文，雇脚夫排队传水] -> fire_hire
* {ledger_trust(npc_name) >= 40} [站出来招呼街坊，分工救火] -> fire_organize
* [火势太大，退到巷口观望] -> fire_watch

= fire_bucket
你一桶接一桶往火头上泼，衣裳湿透，眉毛都燎卷了。天亮时火总算压下去，灶房烧塌了半间，正屋保住了。{npc_name}拉着你的手，半天说不出话。
~ apply_relation(npc_name, 4, 0, 2, "邻里走水挑水救火")
-> DONE

= fire_hire
{spend_silver(30, "雇脚夫传水救火"):
    三十文撒出去，脚夫们排成人墙，水桶流水价传进院里，火势很快被压住。{npc_name}抹着汗连声道谢，说这钱他日后必还。
    ~ apply_relation(npc_name, 5, 0, 3, "出钱雇人救火")
- else:
    你摸了摸钱袋，数目不够，雇人的话到了嘴边又咽回去，只能自己提桶往前冲。
    ~ apply_relation(npc_name, 2, 0, 1, "钱不够仍上前救火")
}
-> DONE

= fire_organize
你扯着嗓子分派：青壮上房，老弱传水，妇人看住孩子别乱跑。乱哄哄的人群有了章法，水线一下子顺了。火灭后，街坊们看你的眼神都添了几分敬重。
~ apply_relation(npc_name, 4, 0, 4, "组织街坊救火")
-> DONE

= fire_watch
你退到巷口，眼看着火把灶房烧成一副空架子。{npc_name}抱着孩子站在废墟前，望了你一眼，什么也没说，转身去扒拉还能用的家当。
~ apply_relation(npc_name, -2, 3, -1, "邻里走水袖手观望")
-> DONE

// ===== 事件五：信任托付（关系阈值 rel-trust）=====
=== event_rel_trust ===
# event:rel_trust # tier:relation # scene:private # mood:solemn
入夜后{npc_name}悄悄上门，从怀里摸出一封封了火漆的信和一枚旧印，压低声音：「这东西放我这儿不稳妥。镇上我信得过的，只有你。」{ledger_trust(npc_name) >= 70:他把话说得极重，像是托付的不只是物件。|{ledger_favor(npc_name) < 20:他说完自己也有些迟疑，手指在信封上摩挲了半天。}}
* {player_silver() >= 100} [接下托付，再垫一百文盘缠] -> trust_accept_funded
* [接下信物，替他保管] -> trust_accept
* {ledger_favor(npc_name) >= 50} [婉言推辞，替他另想稳妥去处] -> trust_decline_kind
* [摇头拒绝，不沾这浑水] -> trust_refuse

= trust_accept_funded
{spend_silver(100, "信任托付垫盘缠"):
    你接过信物，又推过去一百文：「路上用，到了地头给我捎个信。」{npc_name}眼圈一红，重重拍了拍你的肩：「这份情，我记一辈子。」
    ~ apply_relation(npc_name, 3, 0, 5, "接下托付并垫盘缠")
- else:
    你想垫些盘缠，钱袋却不凑手，只好先把信物仔细收好：「东西在我这儿，你放心走。」{npc_name}点点头，神色仍旧郑重。
    ~ apply_relation(npc_name, 2, 0, 3, "接下托付保管信物")
}
-> DONE

= trust_accept
你把信物收进贴身处，答应除非他亲自来取，绝不假手他人。{npc_name}长出一口气，像是卸下了千斤担子。
~ apply_relation(npc_name, 2, 0, 3, "接下托付保管信物")
-> DONE

= trust_decline_kind
你没有接，却陪他把镇上几处稳妥地方一一盘算，末了指了条明路。{npc_name}虽有些失望，还是拱手道谢：「你肯替我想这一层，也够了。」
~ apply_relation(npc_name, 0, 0, 1, "婉拒托付并指明路")
-> DONE

= trust_refuse
你把信物推回去，话说得干脆。{npc_name}怔了半晌，默默收起东西，起身时腰背都佝偻了几分。有些门关上了，就再难打开。
~ apply_relation(npc_name, -5, 2, -8, "拒绝信任托付")
-> DONE

// ===== 事件六：饥荒（大势 hazard-famine，隐患积攒爆发，个人只能减轻）=====
=== event_hazard_famine ===
# event:hazard_famine # tier:grand # scene:settlement # mood:grim
旱了整整一季，{place_name}的粮价翻了三倍，镇口已经聚起逃荒的人。里正{npc_name}站在告示墙前，嗓子都喊哑了：「义仓的粮只够撑十天，各家有余粮的，先借出来救急！」{player_karma() >= 50:人群里有人认出你，低声议论着往后退了退。}{ledger_favor(npc_name) >= 50:{npc_name}望向你，眼里带着求告：「你说句话，镇上人听你的。」}
* {player_silver() >= 200} [出二百文，买粮充入义仓] -> famine_donate
* {ledger_trust(npc_name) >= 40} [帮里正清点义仓，定下分粮规矩] -> famine_organize
* [悄悄囤粮，先保自家] -> famine_hoard
* [饥荒非一人能挡，收拾行装离开] -> famine_leave

= famine_donate
{spend_silver(200, "饥荒买粮充义仓"):
    二百文换成一车粗粮，推进义仓时，排队的人群安静了一瞬，随即有人带头朝你作揖。粮不多，撑不了几天，可人心先稳住了。饥荒的势头非一人能逆，你能做的，是让这一镇人多撑一程。
    ~ apply_relation(npc_name, 6, 0, 4, "饥荒出资买粮充义仓")
- else:
    你报了数目，钱袋却凑不齐，只得把能拿出的都拿出来。{npc_name}接过去，叹道：「有这份心，就比什么都强。」
    ~ apply_relation(npc_name, 3, 0, 2, "饥荒尽力出资赈济")
}
-> DONE

= famine_organize
你陪{npc_name}把义仓的粮一斗斗过秤，定下老弱先领、壮丁减半、每日一放的规矩，又把账目贴在告示墙上。粮还是那些粮，抢粮的乱子却没闹起来。
~ apply_relation(npc_name, 4, 0, 5, "协助里正定分粮规矩")
-> DONE

= famine_hoard
你趁夜买进几袋粮藏进地窖。消息不知怎么传了出去，第二天街坊看你的眼神都变了。{npc_name}路过你家门口，脚步顿了顿，终究没说什么。
~ apply_relation(npc_name, -3, 2, -2, "饥荒囤粮自保")
-> DONE

= famine_leave
你收拾行装出了镇口。身后排队领粮的人群还在挪动，告示墙上的纸被风吹得哗哗响。这一镇人的饥荒，你终究没有留下来一起扛。
~ apply_relation(npc_name, -2, 0, -2, "饥荒时离镇避祸")
-> DONE
