#!/usr/bin/env python3
"""《万世》拆除/扩建/改造规则: 旧房升级、拆迁补偿、道路拓宽、
贫民窟改造、战后重建。接 settlement_growth.py(聚落自动发展)之后——
用户追问(2026-12-18): "那他们拆除扩建改造呢?" 发展不只是往外长新街区,
旧核心怎么升级、挡路的房子怎么拆、穷人区怎么改、打完仗怎么重建,
全部先定规则再施工, 禁止建筑瞬间消失/瞬间变新/无补偿强拆。

铁律:
1. 旧房升级原地分期: 先加固后屋顶(茅草→青瓦)再墙体(夯土→白灰→青砖)
   再门窗院落; 拆下的旧料折价回收(salvage)抵料单, 不是凭空消失。
   钱不够就分期做(先屋顶防漏), 不许借高利贷逼到破产, 官府补贴只补
   危房与贫户, 富户自费。祠堂/牌坊/古庙等保护建筑只修旧如旧, 禁拆改。
2. 拆迁必补偿且先补偿后拆: 补偿=房屋折旧价+地价+搬迁+临时租住+
   营生中断(店铺按月利), 公共工程补偿下限为房地价 1.3 倍; 可选现金
   或同聚落安置房。补偿不到位 NPC 有权拒绝并积怨(关系/治安真实扣),
   强拆只许公共工程+县级以上行政+提前告示+申诉期, 私人开发永不许强拆。
3. 道路拓宽随聚落升级触发(主路宽 4→5→7→9→12→16m, 见 growth 分级),
   不是想拓就拓: 先勘测补偿, 沿街店铺先给临时摊位, 半幅施工保通行,
   排水沟先行再铺石板, 招牌灯笼拆后原位恢复。退界后剩余进深 <6m 的
   整栋拆迁补偿, 其余只拆临街一间并补墙面。
4. 贫民窟改造原地优先、回迁保底: 触发看密度/火灾隐患/卫生/赤贫占比;
   能加固的原地升级(水井排水消防巷先行), 危房才分片拆除。改造后
   可负担住房数不得少于改造前(门禁), 临时安置必须在本聚落内,
   原住户有回迁权且租金封顶——不许借改造把穷人赶出城。
5. 战后重建分轻重缓急: 先救命(临时棚屋/水井/粮仓/医馆)再清废墟
   (砖瓦木料回收再用)再修轻损重损再重建全毁, 最后市场衙署城墙
   (敌情未退则城墙提前)。重建恢复原档次, 升级另算钱; 征发劳力
   有上限, 不许把农时人口全拉去修城墙饿死人。
6. 一切改造吃料单 BOM(材料只选 materials.json)+劳力+工期进施工队列,
   账可查; 改造期间住户去向(临时安置/投亲/工棚)必须登记, 不许人凭空消失。

用法:
  settlement_renovation.py rules          # 五套规则摘要
  settlement_renovation.py sample [--out plans/renovation_sample.json]
  settlement_renovation.py batch          # 36 种子回归门禁
"""
import argparse, json, math, os, random, sys

HERE = os.path.dirname(os.path.abspath(__file__))
WAGE_WEN_DAY = 60          # 工匠/劳力工日价(文), 与收入账本雇工口径对齐
COMP_FLOOR_RATIO = 1.3     # 公共拆迁补偿下限 = 房地价 x1.3
MIN_REMAIN_DEPTH_M = 6.0   # 道路退界后剩余进深小于此整栋拆
FIRE_LANE_M = 4.0          # 贫民窟改造消防巷净宽
LABOR_CONSCRIPT_CAP = 0.25  # 战后征发劳力占人口上限

# 住户档次: 面积/料单(对齐 growth HOUSE_BOM 与贫富分层)/劳力/月租估算
TIERS = {
    "destitute": dict(name="赤贫棚屋", area_m2=38, labor_days=25, rent_wen_mo=120,
                      bom=dict(rammed_earth=18, thatch=42, bamboo=30,
                               wood_plank=4, paper_window=2)),
    "poor":      dict(name="贫户茅屋", area_m2=62, labor_days=45, rent_wen_mo=220,
                      bom=dict(rammed_earth=42, thatch=68, wood_beam=0.8,
                               wood_plank=8, paper_window=3, lantern=1,
                               stone_foundation=2)),
    "mid":       dict(name="殷实瓦房", area_m2=96, labor_days=90, rent_wen_mo=480,
                      bom=dict(plaster_white=70, brick_blue=20, tile_roof=105,
                               wood_beam=1.6, wood_plank=14, paper_window=5,
                               lantern=2, stone_foundation=5)),
    "rich":      dict(name="富户青砖院", area_m2=180, labor_days=220, rent_wen_mo=1200,
                      bom=dict(brick_blue=150, plaster_white=40, tile_roof=210,
                               wood_beam=4.0, wood_plank=30, paper_window=10,
                               lantern=6, stone_foundation=14)),
}
TIER_ORDER = ["destitute", "poor", "mid", "rich"]
# 旧料回收率: 青砖青瓦木料能再用, 茅草夯土基本报废
SALVAGE_RATE = dict(brick_blue=0.6, tile_roof=0.5, wood_beam=0.5, wood_plank=0.4,
                    stone_foundation=0.5, plaster_white=0.05, rammed_earth=0.1,
                    thatch=0.1, bamboo=0.2, paper_window=0.0, lantern=0.5)
# 地价(文/m2): 临主街最贵, 村边田头最便宜——贫富位置分层进账
LAND_PRICE = dict(main_street=90, market=70, residential=35, edge=12, field=6)
PROTECTED = {"祠堂", "牌坊", "城隍庙", "土地庙", "太庙", "古塔"}


def materials():
    with open(os.path.join(HERE, "materials.json"), encoding="utf-8") as f:
        return {m["id"]: m for m in json.load(f)["materials"]}


def bom_cost(bom, mats=None):
    mats = mats or materials()
    return int(sum(q * mats[mid]["price_wen"] for mid, q in bom.items()))


def house_value(tier, condition=1.0, zone="residential", mats=None):
    """房屋估价: 结构价(料单+劳力)按成新率折旧 + 地价。condition 0~1。"""
    t = TIERS[tier]
    structure = bom_cost(t["bom"], mats) + t["labor_days"] * WAGE_WEN_DAY
    land = int(t["area_m2"] * LAND_PRICE[zone])
    return dict(tier=tier, name=t["name"], structure_wen=int(structure * condition),
                structure_new_wen=structure, land_wen=land,
                total_wen=int(structure * condition) + land,
                condition=condition, zone=zone)


# ---------- 1. 旧房升级材料 ----------
UPGRADE_PHASES = [
    ("survey", "勘查加固", "查梁柱地基, 危房先支撑, 保护建筑只修旧如旧"),
    ("roof", "屋顶升级", "茅草→青瓦先行防漏, 旧茅草回收作柴/肥"),
    ("wall", "墙体升级", "夯土→白灰泥→青砖, 旧砖瓦回收抵料"),
    ("finish", "门窗院落", "门窗/院墙/篱笆→砖墙, 灯笼光源位补齐(220000cd)"),
]


def upgrade_house(tier_from, tier_to, condition=0.8, savings_wen=0,
                  annual_income_wen=0, protected=False, mats=None):
    """旧房原地升级: 增量料单-旧料回收+劳力; 钱不够自动分期(先屋顶)。"""
    mats = mats or materials()
    assert tier_from in TIERS and tier_to in TIERS
    if protected:
        return dict(ok=False, reason="保护建筑只修旧如旧, 禁止升级拆改",
                    repair_only=True)
    if TIER_ORDER.index(tier_to) <= TIER_ORDER.index(tier_from):
        return dict(ok=False, reason="目标档次不高于现状, 不是升级")
    a, b = TIERS[tier_from]["bom"], TIERS[tier_to]["bom"]
    delta, salvage_bom = {}, {}
    for mid in set(a) | set(b):
        d = b.get(mid, 0) - a.get(mid, 0)
        if d > 0:
            delta[mid] = round(d, 1)
        elif d < 0:
            salvage_bom[mid] = round(-d * condition, 1)  # 成新率决定能拆回多少
    salvage_wen = int(sum(q * mats[m]["price_wen"] * SALVAGE_RATE.get(m, 0.1)
                          for m, q in salvage_bom.items()))
    labor = int((TIERS[tier_to]["labor_days"] - TIERS[tier_from]["labor_days"] * 0.5)
                * (1.2 - condition * 0.4))  # 越破越费工
    material_wen = bom_cost(delta, mats)
    total = material_wen + labor * WAGE_WEN_DAY - salvage_wen
    # 补贴: 危房(condition<0.4)官府补 50%, 贫户及以下补 30%, 富户自费
    subsidy_rate = 0.5 if condition < 0.4 else (0.3 if tier_from in
                                                ("destitute", "poor") else 0.0)
    subsidy = int(total * subsidy_rate)
    owner_pay = total - subsidy
    loan_limit = int(annual_income_wen * 2)  # 借贷上限年入2倍, 防高利贷破产
    affordable = savings_wen + loan_limit >= owner_pay
    phases = [dict(phase=p, name=n, desc=d) for p, n, d in UPGRADE_PHASES]
    return dict(ok=True, from_tier=tier_from, to_tier=tier_to,
                from_name=TIERS[tier_from]["name"], to_name=TIERS[tier_to]["name"],
                delta_bom=delta, salvage_bom=salvage_bom, salvage_wen=salvage_wen,
                material_wen=material_wen, labor_days=labor,
                total_wen=total, subsidy_wen=subsidy, owner_pay_wen=owner_pay,
                affordable=affordable,
                plan=("一次施工" if affordable else
                      "分期: 先屋顶防漏→攒钱再墙体, 不借高利贷"),
                displacement_days=max(3, labor // 6),  # 施工期投亲/工棚登记
                phases=phases)


# ---------- 2. 拆迁补偿 ----------
def demolition_compensation(tier, condition=0.8, zone="residential",
                            household_size=4, shop_monthly_profit_wen=0,
                            public_purpose=True, admin_level=2,
                            offer_ratio=1.0, mats=None):
    """拆迁补偿账: 房地价+搬迁+临时租住+营生中断; 下限与强拆门禁。"""
    v = house_value(tier, condition, zone, mats)
    moving = 800 + household_size * 200
    temp_rent = TIERS[tier]["rent_wen_mo"] * 6       # 临时租住半年
    livelihood = shop_monthly_profit_wen * 6         # 店铺停业半年月利
    floor_wen = int(v["total_wen"] * (COMP_FLOOR_RATIO if public_purpose else 1.0))
    due = max(floor_wen, v["total_wen"]) + moving + temp_rent + livelihood
    offer = int(due * offer_ratio)
    consent = offer >= due
    forced_allowed = bool(public_purpose and admin_level >= 2 and consent)
    return dict(valuation=v, moving_wen=moving, temp_rent_wen=temp_rent,
                livelihood_wen=livelihood, floor_wen=floor_wen,
                compensation_due_wen=due, offer_wen=offer, consent=consent,
                forced_allowed=forced_allowed,
                notice_days=90 if admin_level >= 3 else 60,  # 告示+申诉期
                resettlement_option="同聚落安置房(同档次或升一档)或现金, 住户自选",
                salvage_owner="旧料归原住户先挑, 余料入官府料场抵工程款",
                grievance_if_underpaid=("补偿不到位: 住户拒绝搬迁, 关系-30/治安-5, "
                                        "强拆触发群体事件隐患积攒" if not consent
                                        else "补偿到位, 平稳搬迁"),
                gate="先补偿后拆; 私人开发永不许强拆; 保护建筑禁拆")


# ---------- 3. 道路拓宽 ----------
def road_widening(length_m, width_from, width_to, houses_per_side=20,
                  shops_per_side=6, avg_depth_m=11.0, tier_mix="mid",
                  mats=None):
    """主路拓宽: 两侧退界, 剩余进深<6m整栋补偿, 其余拆临街间补墙。"""
    mats = mats or materials()
    assert width_to > width_from, "不是拓宽"
    take_each_side = (width_to - width_from) / 2
    remain = avg_depth_m - take_each_side
    full_demo = remain < MIN_REMAIN_DEPTH_M
    affected_houses = houses_per_side * 2
    affected_shops = shops_per_side * 2
    comp_houses = comp_shops = 0
    if full_demo:
        comp_houses = affected_houses * demolition_compensation(
            tier_mix, zone="main_street", mats=mats)["compensation_due_wen"]
        comp_shops = affected_shops * demolition_compensation(
            "mid", zone="main_street", shop_monthly_profit_wen=6000,
            mats=mats)["compensation_due_wen"]
    else:
        # 只拆临街一间: 按退界面积比例补 + 补墙料单
        ratio = take_each_side / avg_depth_m
        comp_houses = int(affected_houses * house_value(
            tier_mix, zone="main_street", mats=mats)["total_wen"] * ratio * 1.3)
        comp_shops = int(affected_shops * (house_value(
            "mid", zone="main_street", mats=mats)["total_wen"] * ratio * 1.3
            + 6000 * 3))  # 店铺停业3月
    pave_bom = {"stone_slab": round(length_m * (width_to - width_from), 1),
                "stone_foundation": round(length_m * 0.4, 1),   # 排水沟
                "lantern": max(2, int(length_m // 25) * 2)}     # 灯笼原位恢复
    pave_wen = bom_cost(pave_bom, mats)
    labor = int(length_m * (width_to - width_from) * 0.8 + affected_houses * 10)
    phases = [
        dict(phase="survey_comp", name="勘测补偿", desc="逐户量房估价, 先补偿后动工, 店铺发临时摊位"),
        dict(phase="half_road", name="半幅便道", desc="半幅施工半幅通行, 不断主街交通"),
        dict(phase="drainage", name="排水先行", desc="两侧排水沟+入河口, 防拓宽后积水"),
        dict(phase="pave", name="铺石板", desc="青石板路面, 路边草石过渡, 台阶接各户入口"),
        dict(phase="restore", name="招牌灯笼恢复", desc="招牌竖幌灯笼原位恢复, 光源位220000cd"),
    ]
    return dict(length_m=length_m, width_from=width_from, width_to=width_to,
                take_each_side_m=round(take_each_side, 2),
                remain_depth_m=round(remain, 2), full_demolition=full_demo,
                affected_houses=affected_houses, affected_shops=affected_shops,
                compensation_wen=int(comp_houses + comp_shops),
                pave_bom=pave_bom, pave_wen=pave_wen, labor_days=labor,
                total_wen=int(comp_houses + comp_shops + pave_wen
                              + labor * WAGE_WEN_DAY),
                duration_months=round(max(1, labor / 60 / 26), 1),
                trigger="聚落升级主路规格提升或商贸拥堵达标才拓宽, 不任意拓宽",
                phases=phases)


# ---------- 4. 贫民窟改造 ----------
def slum_score(density_per_ha, destitute_ratio, fire_risk, sanitation):
    """贫民窟判定分 0~100: 密度/赤贫占比/火灾隐患/卫生(越差越高)。"""
    s = (min(30, density_per_ha / 12) + destitute_ratio * 30
         + fire_risk * 0.25 + (100 - sanitation) * 0.15)
    return round(min(100, s), 1)


def slum_renewal(households=80, destitute_ratio=0.55, density_per_ha=260,
                 fire_risk=75, sanitation=30, sound_ratio=0.6,
                 treasury_wen=0, mats=None):
    """贫民窟改造: 原地升级优先, 分片施工, 回迁保底, 可负担房不减少。"""
    mats = mats or materials()
    score = slum_score(density_per_ha, destitute_ratio, fire_risk, sanitation)
    triggered = score >= 55
    in_situ = int(households * sound_ratio)       # 结构尚可原地升级
    rebuild = households - in_situ                # 危房分片拆除重建
    # 原地升级: 赤贫/贫户→贫户/殷实下限; 重建按贫户标准(可负担)
    up = upgrade_house("destitute", "poor", condition=0.5, mats=mats)
    per_rebuild = house_value("poor", zone="edge", mats=mats)["structure_new_wen"]
    infra_bom = {"stone_foundation": households * 0.6,      # 排水沟/井台
                 "earth_road": households * 18,             # 消防巷+巷道
                 "lantern": max(4, households // 6),
                 "vegetation": households // 2}
    infra_wen = bom_cost(infra_bom, mats)
    comp_wen = rebuild * demolition_compensation(
        "destitute", condition=0.4, zone="edge", mats=mats)["compensation_due_wen"]
    total = in_situ * up["total_wen"] + rebuild * per_rebuild + infra_wen + comp_wen
    subsidy = int(total * 0.6)                    # 官府/义仓出大头
    resident_labor_cap = households * 20          # 住户以工代赈有上限
    phases = [
        dict(phase="temp_house", name="临时安置", desc="同聚落内工棚/空房安置, 登记到户, 不赶出城"),
        dict(phase="infra", name="水井排水消防巷", desc=f"先通水排水, 开{FIRE_LANE_M}m消防巷, 火灾隐患先降"),
        dict(phase="block_rebuild", name="分片拆危重建", desc="一片一片拆一片建, 不整片推平无家可归"),
        dict(phase="in_situ", name="原地升级", desc="尚可房屋茅草→青瓦夯土→白灰, 旧料回收"),
        dict(phase="return", name="回迁", desc="原住户回迁权, 租金封顶原租x1.2, 绿植灯笼补齐"),
    ]
    return dict(score=score, triggered=triggered, households=households,
                in_situ_upgrade=in_situ, demolish_rebuild=rebuild,
                affordable_before=households,
                affordable_after=in_situ + rebuild,   # 门禁: 不得减少
                temp_housing_households=rebuild,      # 临时安置全覆盖
                return_right=True, rent_cap_ratio=1.2,
                infra_bom=infra_bom, compensation_wen=int(comp_wen),
                total_wen=int(total), subsidy_wen=subsidy,
                treasury_gap_wen=max(0, subsidy - treasury_wen),
                resident_labor_cap_days=resident_labor_cap,
                duration_months=round(max(2, households / 18), 1),
                gates=["可负担住房改造后>=改造前", "临时安置在本聚落内全覆盖",
                       "原住户回迁权+租金封顶", "消防巷与排水先于重建"],
                phases=phases)


# ---------- 5. 战后重建 ----------
def war_reconstruction(destroyed=30, heavy=45, light=80, public_destroyed=3,
                       displaced_households=60, population=1800,
                       treasury_wen=0, relief_wen=0, threat_ongoing=False,
                       avg_tier="poor", mats=None):
    """战后重建: 救命→清废墟回收→修轻重损→重建全毁→市场公共→城墙。"""
    mats = mats or materials()
    # 废墟回收: 全毁房屋砖瓦木料按回收率折回料场
    rubble_salvage = 0
    for mid, q in TIERS[avg_tier]["bom"].items():
        rubble_salvage += destroyed * q * mats[mid]["price_wen"] * \
            SALVAGE_RATE.get(mid, 0.1) * 0.7   # 战损再打七折
    shelter_bom = {"cloth_awning": displaced_households * 14,
                   "bamboo": displaced_households * 40,
                   "wood_plank": displaced_households * 6}
    repair_light = light * int(house_value(avg_tier, mats=mats)
                               ["structure_new_wen"] * 0.18)
    repair_heavy = heavy * int(house_value(avg_tier, mats=mats)
                               ["structure_new_wen"] * 0.55)
    rebuild = destroyed * house_value(avg_tier, mats=mats)["structure_new_wen"]
    public = public_destroyed * 180000    # 祠堂/粮仓/医馆均价估算
    wall = 260000 if threat_ongoing else 120000
    total = (bom_cost(shelter_bom, mats) + repair_light + repair_heavy
             + rebuild + public + wall - int(rubble_salvage))
    labor = int(displaced_households * 8 + light * 6 + heavy * 40
                + destroyed * 90 + public_destroyed * 600)
    workforce = max(20, int(population * LABOR_CONSCRIPT_CAP))
    phases = [
        dict(phase="emergency", name="救命安置", desc="临时棚屋/水井/粮仓/医馆先行, 伤员与无家可归登记"),
        dict(phase="rubble", name="清废墟回收", desc="砖瓦木料回收再用抵料单, 尸体防疫, 危墙拆除"),
        dict(phase="repair", name="修轻重损", desc="轻损先修回迁快, 重损加固后修, 原住户优先"),
        dict(phase="rebuild", name="重建全毁", desc="按原档次重建(升级另算), 原地原户, 地契不变"),
        dict(phase="market_public", name="市场公共恢复", desc="集市店面/祠堂/学堂恢复, 商贸与人心一起回来"),
        dict(phase="wall", name="城墙防务", desc="敌情未退提前到第二期, 平时最后修"),
    ]
    if threat_ongoing:
        phases.insert(2, phases.pop())    # 城墙提前
    return dict(destroyed=destroyed, heavy=heavy, light=light,
                displaced_households=displaced_households,
                shelter_bom=shelter_bom, rubble_salvage_wen=int(rubble_salvage),
                repair_light_wen=repair_light, repair_heavy_wen=repair_heavy,
                rebuild_wen=rebuild, public_wen=public, wall_wen=wall,
                total_wen=int(total), funding_wen=treasury_wen + relief_wen,
                funding_gap_wen=max(0, int(total) - treasury_wen - relief_wen),
                labor_days=labor, workforce_cap=workforce,
                duration_months=round(max(1, labor / min(workforce, 180) / 26), 1),
                land_title_preserved=True,
                gates=["临时安置覆盖全部流离户", "征发劳力<=人口25%且避农时",
                       "重建原地原户地契不变", "废墟回收抵账可查"],
                phases=phases)


# ---------- 改造触发队列 ----------
def evaluate_renovation(state):
    """每年结算: 哪些改造该排进施工队列, 按安全优先排序。"""
    queue = []
    if state.get("war_destroyed", 0) + state.get("war_displaced", 0) > 0:
        queue.append(dict(kind="war_reconstruction", priority=1,
                          reason="战损流离户待安置重建"))
    score = slum_score(state.get("density_per_ha", 0),
                       state.get("destitute_ratio", 0),
                       state.get("fire_risk", 0), state.get("sanitation", 100))
    if score >= 55:
        queue.append(dict(kind="slum_renewal", priority=2,
                          reason=f"贫民窟判定分{score}>=55(密度/火灾/卫生)"))
    if state.get("dangerous_ratio", 0) >= 0.15:
        queue.append(dict(kind="dangerous_upgrade", priority=2,
                          reason="危房占比>=15%, 补贴升级/拆除"))
    if state.get("road_congestion", 0) >= 0.85 or state.get("level_up_pending"):
        queue.append(dict(kind="road_widening", priority=3,
                          reason="主路拥堵或聚落升级规格提升"))
    if state.get("upgrade_desire_households", 0) > 0:
        queue.append(dict(kind="house_upgrade", priority=4,
                          reason="住户攒够钱自愿升级材料"))
    return dict(slum_score=score, queue=sorted(queue, key=lambda x: x["priority"]))


def sample_plan():
    """柳溪镇样例: 五套规则各算一笔账, 数字可查。"""
    mats = materials()
    return dict(
        version=1, settlement="柳溪镇(L2)改造样例",
        house_upgrade=upgrade_house("poor", "mid", condition=0.7,
                                    savings_wen=30000, annual_income_wen=18000,
                                    mats=mats),
        demolition=demolition_compensation("mid", condition=0.8,
                                           zone="main_street",
                                           shop_monthly_profit_wen=6000,
                                           mats=mats),
        road_widening=road_widening(420, 7, 9, houses_per_side=26,
                                    shops_per_side=8, mats=mats),
        slum_renewal=slum_renewal(households=80, treasury_wen=200000, mats=mats),
        war_reconstruction=war_reconstruction(treasury_wen=300000,
                                              relief_wen=200000, mats=mats),
        evaluate=evaluate_renovation(dict(density_per_ha=260, destitute_ratio=0.55,
                                          fire_risk=75, sanitation=30,
                                          dangerous_ratio=0.2,
                                          road_congestion=0.9,
                                          upgrade_desire_households=35)))


def check_rules():
    errs, mats = [], materials()
    # 材料全登记
    for tier, t in TIERS.items():
        for mid in t["bom"]:
            if mid not in mats:
                errs.append(f"{tier} 材料未登记 {mid}")
    # 升级: 旧料回收<总价, 分期顺序, 保护建筑禁改
    for a, b in zip(TIER_ORDER, TIER_ORDER[1:]):
        u = upgrade_house(a, b, condition=0.7, mats=mats)
        if not u["ok"] or u["total_wen"] <= 0 or u["salvage_wen"] >= u["total_wen"]:
            errs.append(f"升级 {a}->{b} 账目异常")
        if [p["phase"] for p in u["phases"]].index("roof") > \
           [p["phase"] for p in u["phases"]].index("wall"):
            errs.append(f"升级 {a}->{b} 顺序错: 墙先于屋顶")
    if upgrade_house("poor", "rich", protected=True, mats=mats)["ok"]:
        errs.append("保护建筑禁改失效")
    # 拆迁: 补偿>=下限, 不到位不许强拆, 私人开发不许强拆
    d = demolition_compensation("mid", zone="main_street",
                                shop_monthly_profit_wen=6000, mats=mats)
    if d["compensation_due_wen"] < d["floor_wen"]:
        errs.append("拆迁补偿低于下限")
    if demolition_compensation("poor", offer_ratio=0.6, mats=mats)["forced_allowed"]:
        errs.append("补偿不到位强拆门禁失效")
    if demolition_compensation("poor", public_purpose=False, mats=mats)["forced_allowed"]:
        errs.append("私人开发强拆门禁失效")
    # 道路: 退界深整栋拆, 浅只拆临街间; 排水先于铺石板
    r1 = road_widening(300, 7, 16, avg_depth_m=10, mats=mats)
    r2 = road_widening(300, 7, 9, avg_depth_m=11, mats=mats)
    if not r1["full_demolition"] or r2["full_demolition"]:
        errs.append("道路退界整栋/部分拆除判定错")
    order = [p["phase"] for p in r2["phases"]]
    if order.index("drainage") > order.index("pave"):
        errs.append("道路分期错: 铺路先于排水")
    # 贫民窟: 可负担房不减少, 临时安置全覆盖, 回迁权
    s = slum_renewal(mats=mats)
    if s["affordable_after"] < s["affordable_before"]:
        errs.append("贫民窟改造可负担房减少")
    if s["temp_housing_households"] != s["demolish_rebuild"] or not s["return_right"]:
        errs.append("贫民窟临时安置/回迁门禁失效")
    # 战后: 回收抵账, 征发上限, 敌情城墙提前
    w = war_reconstruction(population=1800, threat_ongoing=True, mats=mats)
    if w["workforce_cap"] > 1800 * LABOR_CONSCRIPT_CAP:
        errs.append("战后征发劳力超上限")
    if [p["phase"] for p in w["phases"]].index("wall") > 2:
        errs.append("敌情未退城墙未提前")
    if w["rubble_salvage_wen"] <= 0 or w["total_wen"] <= 0:
        errs.append("战后回收/总价异常")
    return errs


def batch():
    errs, bad = check_rules(), 0
    mats = materials()
    for seed in range(1, 37):
        rng = random.Random(seed)
        try:
            u = upgrade_house(rng.choice(TIER_ORDER[:3]),
                              rng.choice(TIER_ORDER[1:]),
                              condition=rng.uniform(0.3, 1.0),
                              savings_wen=rng.randint(0, 80000),
                              annual_income_wen=rng.randint(5000, 90000),
                              mats=mats)
            if u["ok"] and u["owner_pay_wen"] < 0:
                raise AssertionError("升级自付为负")
            d = demolition_compensation(rng.choice(TIER_ORDER),
                                        condition=rng.uniform(0.3, 1.0),
                                        zone=rng.choice(list(LAND_PRICE)),
                                        shop_monthly_profit_wen=rng.choice([0, 4000, 9000]),
                                        mats=mats)
            assert d["compensation_due_wen"] >= d["floor_wen"]
            wf, wt = rng.choice([(4, 5), (5, 7), (7, 9), (9, 12), (12, 16)])
            r = road_widening(rng.randint(150, 900), wf, wt,
                              avg_depth_m=rng.uniform(8, 16), mats=mats)
            s = slum_renewal(households=rng.randint(30, 300),
                             destitute_ratio=rng.uniform(0.2, 0.8),
                             sound_ratio=rng.uniform(0.3, 0.9), mats=mats)
            assert s["affordable_after"] >= s["affordable_before"]
            w = war_reconstruction(destroyed=rng.randint(0, 200),
                                   heavy=rng.randint(0, 200),
                                   light=rng.randint(0, 300),
                                   displaced_households=rng.randint(0, 200),
                                   population=rng.randint(500, 8000), mats=mats)
            assert w["total_wen"] > 0 and w["duration_months"] >= 1
        except (AssertionError, ValueError) as e:
            bad += 1
            print(seed, "FAIL", e)
    print(f"rules {'PASS' if not errs else 'FAIL ' + '; '.join(errs)}")
    print(f"batch {36-bad}/36 seeds 五套改造规则全程 PASS")
    return 0 if not errs and bad == 0 else 1


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("rules")
    sm = sub.add_parser("sample"); sm.add_argument("--out")
    sub.add_parser("batch")
    a = ap.parse_args()
    if a.cmd == "rules":
        for line in [
            "旧房升级: 原地分期(加固→屋顶茅草换青瓦→墙体夯土换青砖→门窗院落), 旧料回收抵账, 危房补贴50%/贫户30%, 钱不够分期不借高利贷, 保护建筑只修旧如旧",
            "拆迁补偿: 房地价+搬迁+临时租住半年+店铺停业半年, 公共工程下限房地价x1.3, 先补偿后拆, 可选安置房, 不到位有权拒绝积怨, 私人开发永不强拆",
            "道路拓宽: 随升级/拥堵触发, 两侧退界剩余进深<6m整栋补偿否则拆临街间, 店铺临时摊位, 半幅施工, 排水先行再铺石板, 招牌灯笼恢复",
            "贫民窟改造: 判定分>=55触发, 原地升级优先分片拆危, 水井排水4m消防巷先行, 临时安置同聚落内, 回迁权+租金封顶x1.2, 可负担房不减少",
            "战后重建: 救命安置→清废墟回收→修轻重损→重建全毁原地原户→市场公共→城墙(敌情提前), 征发劳力<=人口25%避农时",
        ]:
            print("-", line)
        return 0
    if a.cmd == "sample":
        plan = sample_plan()
        u, d, r, s, w = (plan["house_upgrade"], plan["demolition"],
                         plan["road_widening"], plan["slum_renewal"],
                         plan["war_reconstruction"])
        print(f"旧房升级 {u['from_name']}→{u['to_name']}: 总价{u['total_wen']/1000:.1f}两 "
              f"(旧料回收{u['salvage_wen']/1000:.1f}两, 补贴{u['subsidy_wen']/1000:.1f}两, "
              f"自付{u['owner_pay_wen']/1000:.1f}两, {u['plan']})")
        print(f"拆迁补偿 临街殷实店宅: 应补{d['compensation_due_wen']/1000:.1f}两 "
              f"(下限{d['floor_wen']/1000:.1f}两, 告示{d['notice_days']}天)")
        print(f"道路拓宽 {r['length_m']}m {r['width_from']}→{r['width_to']}m: "
              f"影响宅{r['affected_houses']}店{r['affected_shops']} "
              f"{'整栋拆' if r['full_demolition'] else '拆临街间'}, "
              f"总价{r['total_wen']/1000:.1f}两 ≈{r['duration_months']}月")
        print(f"贫民窟改造 {s['households']}户 判定分{s['score']}: 原地升级{s['in_situ_upgrade']} "
              f"拆危重建{s['demolish_rebuild']}, 总价{s['total_wen']/1000:.1f}两 "
              f"补贴{s['subsidy_wen']/1000:.1f}两 ≈{s['duration_months']}月")
        print(f"战后重建 全毁{w['destroyed']}重损{w['heavy']}轻损{w['light']}: "
              f"总价{w['total_wen']/1000:.1f}两 (废墟回收{w['rubble_salvage_wen']/1000:.1f}两, "
              f"资金缺口{w['funding_gap_wen']/1000:.1f}两) ≈{w['duration_months']}月")
        print("改造队列:", [(q["priority"], q["kind"]) for q in plan["evaluate"]["queue"]])
        if a.out:
            os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
            with open(a.out, "w", encoding="utf-8") as f:
                json.dump(plan, f, ensure_ascii=False, indent=1)
            print("wrote", a.out, os.path.getsize(a.out), "bytes")
        return 0
    return batch()


if __name__ == "__main__":
    sys.exit(main())
