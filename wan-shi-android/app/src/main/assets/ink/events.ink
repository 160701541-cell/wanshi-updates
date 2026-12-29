// 《万世》事件叙事分片（预写库首批种子）
// 全量规划：106模板×3结果分支×2语气=636条×500字，knot+choice 原生分支。
// 数值铁律：脚本只提议，引擎结算。查账/扣款/落账全走 EXTERNAL 白名单
// （InkBridge.InkExternals.WHITELIST），fallback 函数供 inklecate 编译与
// 无引擎预览（Inky）使用，运行时由引擎绑定覆盖。

EXTERNAL ledger_favor(npc_name)
EXTERNAL ledger_grudge(npc_name)
EXTERNAL ledger_trust(npc_name)
EXTERNAL player_silver()
EXTERNAL player_realm_tier()
EXTERNAL player_karma()
EXTERNAL spend_silver(amount, reason)
EXTERNAL apply_relation(npc_name, favor, grudge, trust, reason)

=== function ledger_favor(npc_name) ===
~ return favor
=== function ledger_grudge(npc_name) ===
~ return grudge
=== function ledger_trust(npc_name) ===
~ return trust
=== function player_silver() ===
~ return silver
=== function player_realm_tier() ===
~ return realm_tier
=== function player_karma() ===
~ return karma
=== function spend_silver(amount, reason) ===
~ return silver >= amount
=== function apply_relation(npc_name, favor, grudge, trust, reason) ===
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
