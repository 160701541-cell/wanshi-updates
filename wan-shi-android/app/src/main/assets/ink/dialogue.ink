// 《万世》对话固定层分片（预写库首批种子）
// 全量规划：NPC开场白26职业×5关系档×3=390条/职业话术26×20=520条/
// 流言闲谈300条。固定桥段/开场白/职业话术转 ink；自由对话仍走智谱 GLM，
// ink 不解决答非所问（ink-eval）。940台词种子另见 dialogue-seeds.tsv，
// 经 SeedCorpus 注入离线混排，与本分片互补。
// 关系档口径与 NpcRelation.corpusTier 一致：陌生/点头之交/相识/熟络/亲近/至亲至信。

// batch5 C路：赠礼槽位（宿主 jump 前经 InkSession.syncVars 注入）。
// gift_tier 0..100 与 NpcActionReaction.GIFT_GIVEN 的 severity 同口径；
// EXTERNAL（ledger_*/apply_relation）声明在 events.ink，main.ink 的 INCLUDE
// 顺序为 world_bible->scenes->events->dialogue，本分片不可单独编译。
VAR gift_name = "薄礼"
VAR gift_tier = 0

// ===== 开场白种子：按关系档分支（favor 槽位由引擎注入）=====
=== dialogue_opening ===
# dialogue:opening
// batch5 编译修正：多条件分支须用 ink switch 块（{ 换行 - 条件:），
// 原 {favor>=80: ... - favor>=50: } 写法 inklecate 报 Expected '- else:'。
{
- favor >= 80:
    {&「哎哟，你可来了，快屋里坐！」{npc_name}满脸是笑，拉着{player_name}就往里让。|「正念叨你呢，饭刚上桌，一块儿吃。」{npc_name}添了副碗筷。}
- favor >= 50:
    {&「老弟来了，快坐快坐。」{npc_name}招呼得热络。|「今儿得闲？正好，陪我说说话。」{npc_name}搬来凳子。}
- favor >= 20:
    {&「哦，是你啊，坐吧。」{npc_name}点点头，态度熟络。|「今儿怎么有空过来？」{npc_name}放下手里的活。}
- favor > -20:
    {&「这位，有事？」{npc_name}停下手里的活，打量着来人。|「嗯？」{npc_name}抬起头，等着下文。}
- else:
    {npc_name}沉下脸：「你还敢来？」{grudge >= 60:他手已经按在了家伙上。}
}
-> DONE

// ===== 职业话术种子：农户/商贾/修士/猎户/读书人各轮换池 ======
=== dialogue_farmer ===
# dialogue:occupation_farmer
{&「今年雨水还算匀，庄稼有指望。」|「地里活还等着我呢，有话快说。」|「种地不能只看眼前长势，收成还得看后头的天气。」|「沟渠若堵了，低处田地先遭殃，得趁水小的时候清理。」}
-> DONE

=== dialogue_merchant ===
# dialogue:occupation_merchant
{&「我这摊子，童叟无欺。」|「买货先看成色，再看斤两，光听卖家说可不成。」|「价钱可以商量，货物成色和数量却不能含糊。」|「路上花费不止车马钱，脚夫、住店和损耗都得算进去。」}
-> DONE

=== dialogue_cultivator ===
# dialogue:occupation_cultivator
{&「大道无形，唯心自知。」|「根基未稳时，先把吐纳和作息练扎实，比急着求高阶术法强。」|「修行不只看境界，做过的事也会留下牵连。」|「此事涉及师门规矩，我不能替旁人作主。」}
-> DONE

=== dialogue_hunter ===
# dialogue:occupation_hunter
{&「山里水里，都有讲究。」|「看兽迹要分清新旧，光凭一处脚印不能断定附近有多少猎物。」|「山里各有时令，天气转坏时，我通常会早些下山。」|「那片山林我不熟，也不劝你贸然进去，先找熟路的人问清楚。」}
-> DONE

=== dialogue_scholar ===
# dialogue:occupation_scholar
{&「凡事须得按规矩办。」|「读书先把字句读通，再谈章法，不必一开始就求快。」|「考试日期须以官府告示为准，街头传言不能当真。」|「你我看法不同无妨，还是把依据摆出来再论高下。」}
-> DONE

// ===== 流言/市井闲谈种子（shuffle 随机池）=====
=== dialogue_rumor ===
# dialogue:rumor
{~「听说了吗？青河县的商队三天没到了，盐价怕是要涨。」|「镇东老槐树下夜里有人看见光，也不知是真是假。」|「青云宗今年收徒，听说要看灵根，镇上好几户都把孩子送去试了。」|「漕帮丢了两船货，衙门的人在码头查了好几天。」|「老陈头说今年秋汛邪性，河水到现在还涨着。」}
-> DONE

// ===== batch5 C路补齐：交谈开场（带选项）/论道/赠礼回应 =====
// 路由见 text/InkRouting.kt：chat_start->dialogue_chat_start、
// debate_dao->dialogue_debate_dao、PlayerAction.GIFT_GIVEN->dialogue_gift_response。
// 好感档口径同 dialogue_opening（80/50/20/-20）；查账优先 ledger_favor(npc_name)
// 引擎账本，favor 槽位为宿主同步的镜像，二者不一致时以账本为准。

// ===== 交谈开场：关系档开场白 + 话题选项 =====
=== dialogue_chat_start ===
# dialogue:chat_start
{
- ledger_favor(npc_name) >= 80:
    {npc_name}一见你就笑开了：「{player_name}，正念叨你呢，快坐，茶刚沏好。」
- ledger_favor(npc_name) >= 50:
    {npc_name}招呼得热络：「来了？坐坐坐，今儿得闲陪我说话了？」
- ledger_favor(npc_name) >= 20:
    {npc_name}点点头：「哦，是你啊。坐吧，今儿怎么有空过来？」
- ledger_favor(npc_name) > -20:
    {npc_name}停下手里的活，打量着你：「这位，有事？」
- else:
    {npc_name}沉下脸：「你还敢来？有话快说。」{ledger_grudge(npc_name) >= 60:他手已经按在了家伙上。}
}
* [闲聊几句家常] -> chat_smalltalk
* {ledger_trust(npc_name) >= 30} [打听镇上近况] -> chat_inquire
* [寒暄两句，告辞离开] -> chat_farewell

= chat_smalltalk
{&你们聊起今年的年景和街坊家的琐事，话头散漫，气氛却松快。|{npc_name}说起年轻时走南闯北的见闻，你听得入神，茶都凉了。|东家长西家短聊了半晌，临了{npc_name}还塞给你一把炒豆子。}
~ apply_relation(npc_name, 1, 0, 1, "闲聊家常")
-> DONE

= chat_inquire
{npc_name}压低声音：「近来镇上不太平，盐价涨了，夜里还有生面孔在码头转悠。你出门在外，多留个心眼。」{ledger_favor(npc_name) >= 50:他又补了一句：「这话我只跟你说，别往外传。」}
~ apply_relation(npc_name, 1, 0, 2, "打听近况得实言相告")
-> DONE

= chat_farewell
你拱手告辞。{ledger_favor(npc_name) >= 50:{npc_name}送到门口：「得空常来，别生分了。」|{npc_name}点点头，目送你走远，又低头忙自己的活去了。}
-> DONE

// ===== 论道：境界/好感双档分支（修士向，凡人亦可谈人生道理）=====
=== dialogue_debate_dao ===
# dialogue:debate_dao # mood:solemn
{
- player_realm_tier() >= 2:
    {npc_name}与你对坐品茗，话头渐渐转到修行上：「道友以为，境界高了，人心是更静，还是更乱？」
- player_realm_tier() >= 1:
    {npc_name}打量你片刻，缓缓道：「你既已入门，可想过修的是力，还是心？」
- else:
    {npc_name}笑道：「不谈仙家事，就说做人——你觉得人这一辈子，图个什么？」
}
{ledger_favor(npc_name) >= 50:他问得坦荡，显然把你当作可以交心的人。|{ledger_favor(npc_name) <= -20:他语气里带着试探，话里话外都在掂量你的分量。}}
* [坦陈己见，不藏不掖] -> dao_frank
* {ledger_favor(npc_name) >= 20} [虚心请教，执弟子礼] -> dao_humble
* [强辩到底，寸步不让] -> dao_argue

= dao_frank
你把心里话一句句说透，不夸大，也不遮掩。{npc_name}听完沉默良久，忽然击掌：「痛快！多少年没人跟我这样说话了。」
~ apply_relation(npc_name, 2, 0, 2, "论道坦陈己见")
-> DONE

= dao_humble
你放下身段，一句句请教。{npc_name}也不藏私，把自己摸索半生的心得掰开揉碎讲给你听，临了道：「肯低头的人，路才走得远。」
~ apply_relation(npc_name, 3, 0, 2, "论道虚心请教")
-> DONE

= dao_argue
你引经据典，步步紧逼。{ledger_favor(npc_name) >= 50:{npc_name}先是一愣，随即大笑：「好，好一张利嘴！今日算我输了半筹。」|{npc_name}脸色渐渐沉下来，端茶送客的意思已经很明显了。}
{
- ledger_favor(npc_name) >= 50:
    ~ apply_relation(npc_name, 1, 0, 1, "论道强辩得赏识")
- else:
    ~ apply_relation(npc_name, -2, 2, -1, "论道强辩伤和气")
}
-> DONE

// ===== 赠礼回应：旧怨拒收/贵重/好感档（落账与手搓 GIFT_GIVEN 同量级）=====
// 注意：本 knot 含 apply_relation 落账，宿主只能在真实赠礼时 jump 一次，
// 预览/重演/读档回放不得重复 jump，否则重复落账（引擎侧幂等未接，见 README-C5）。
=== dialogue_gift_response ===
# dialogue:gift_response
{
- ledger_grudge(npc_name) >= 50:
    {npc_name}冷笑一声，把{gift_name}推了回来：「黄鼠狼给鸡拜年。东西拿回去，旧账还没算清呢。」
- gift_tier >= 70:
    {npc_name}双手接过{gift_name}，又惊又喜：「这么贵重？我、我怎么好意思收……这份心意，我记下了。」
    ~ apply_relation(npc_name, 7, 0, 3, "赠贵重礼物")
- ledger_favor(npc_name) >= 50:
    {npc_name}笑着收下{gift_name}：「你我之间还讲究这个？不过……我很喜欢，谢谢你。」
    ~ apply_relation(npc_name, 5, 0, 2, "赠礼增进交情")
- ledger_favor(npc_name) >= 20:
    {npc_name}接过{gift_name}，态度明显热络了几分：「有心了，谢谢你。得空来家里坐坐。」
    ~ apply_relation(npc_name, 4, 0, 2, "赠礼增进交情")
- else:
    {npc_name}迟疑着接过{gift_name}，客气而疏远：「这……多谢了。无功不受禄，往后有事你说话。」
    ~ apply_relation(npc_name, 3, 0, 1, "赠礼增进交情")
}
-> DONE
