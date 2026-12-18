#!/usr/bin/env python3
"""《万世》聚落自动发展规划: 小破村→村→镇→县→府→国都。

用户拍板(2026-12-18): 聚落不是 1+1 手摆, 游戏里必须自动规划自动扩建——
从一个小破村发展到一个国家, 每一步怎么长, 规则先定死, 图纸分级扩建。

核心原则:
1. 升级不是改个名字: 人口/经济/粮食/治安/行政五道门槛全过, 且连续
   达标满 sustain_years 游戏年(防一年丰收就升县), 才触发扩建图纸。
2. 扩建不是瞬间变城: 规划预留地→道路排水→公共建筑→住宅街区→市场
   →城墙, 分期施工队列, 每期吃料单 BOM 的材料+劳力+时间, 料从
   materials.json 生产线来, 账可查。旧核心保留原地升级材料
   (茅草→青瓦、夯土→青砖), 不推倒重摆, 不瞬移建筑。
3. 扩建沿路沿河成扇/成环: 新街区贴主路与河岸长, 入口接路网,
   田地外推不被住宅吞掉(田近水门禁沿用 city_plan), 富近轴贫靠边
   的分层在每一级图纸里都成立。
4. 能升能降: 战乱/饥荒/人口流失跌破降级线(升级线 60%, 迟滞防抖)
   且持续 2 年, 服务降级、地块荒废、城墙失修——历史不删, 破败可见。
5. 国都不是大号县城: 需府级+朝廷定都令+漕运/官道枢纽, 多一层
   皇城/宫城分区与东西市, 图纸单独规格。
6. 性能: 每级图纸登记 extent/chunk 流式加载规格, 国都也不全量
   常驻; DrawCall 按 (kind,材料) 合批估算守 160 预算(近景 chunk)。

用法:
  settlement_growth.py levels                 # 分级规格表
  settlement_growth.py evaluate state.json    # 判定能否升级/差什么
  settlement_growth.py expand --from 2 --seed 1 --out plans/growth_town_county.json
  settlement_growth.py simulate --seed 1 --years 120   # 小破村一路长到国都
  settlement_growth.py batch                  # 多种子回归门禁
"""
import argparse, json, math, os, random, sys

HERE = os.path.dirname(os.path.abspath(__file__))

# 分级规格: 户数为主口径(游戏压缩尺度, 1户≈4.5人), 经济单位文/年
# (1000文=1两银)。thresholds=升入本级门槛; plan=本级图纸规格。
LEVELS = [
    dict(level=0, id="hamlet", name="小破村",
         thresholds=dict(households=0, population=0, tax_wen=0, trade_wen=0,
                         grain_months=0, security=0, admin=0),
         plan=dict(extent_m=[220, 180], zones=["居住", "农田", "河岸"],
                   main_road=dict(width=4, material="earth_road"),
                   shops=2, stalls=4, houses=24, public=["水井", "土地庙"],
                   wall=None, lights=18, chunk_m=128,
                   housing_mix=dict(rich=0.0, mid=0.15, poor=0.55, destitute=0.30))),
    dict(level=1, id="village", name="村",
         thresholds=dict(households=40, population=180, tax_wen=60000,
                         trade_wen=120000, grain_months=3, security=40, admin=1),
         plan=dict(extent_m=[320, 260], zones=["商业街", "居住", "工坊", "农田", "河岸"],
                   main_road=dict(width=5, material="earth_road"),
                   shops=5, stalls=8, houses=70, public=["水井", "祠堂", "磨坊", "铁匠坊"],
                   wall=None, lights=45, chunk_m=128,
                   housing_mix=dict(rich=0.05, mid=0.25, poor=0.50, destitute=0.20))),
    dict(level=2, id="town", name="镇",
         thresholds=dict(households=120, population=540, tax_wen=250000,
                         trade_wen=800000, grain_months=4, security=50, admin=1),
         plan=dict(extent_m=[480, 360],
                   zones=["商业街", "集市", "祠堂广场", "居住", "工坊", "农田", "河岸"],
                   main_road=dict(width=7, material="stone_slab"),
                   shops=16, stalls=24, houses=190,
                   public=["祠堂", "广场", "客栈", "药铺", "牌坊", "石拱桥", "义仓"],
                   wall=None, lights=140, chunk_m=128,
                   housing_mix=dict(rich=0.10, mid=0.35, poor=0.42, destitute=0.13))),
    dict(level=3, id="county", name="县",
         thresholds=dict(households=400, population=1800, tax_wen=1200000,
                         trade_wen=4000000, grain_months=6, security=60, admin=2),
         plan=dict(extent_m=[760, 580],
                   zones=["县衙", "商业街", "集市", "居住坊", "工坊", "仓储", "农田", "河岸"],
                   main_road=dict(width=9, material="stone_slab"),
                   shops=48, stalls=60, houses=620,
                   public=["县衙", "县学", "城隍庙", "粮仓", "驿站", "医馆", "酒楼", "当铺"],
                   wall=dict(kind="土城墙+四门", material="rammed_earth"), lights=420,
                   chunk_m=128,
                   housing_mix=dict(rich=0.14, mid=0.42, poor=0.36, destitute=0.08))),
    dict(level=4, id="prefecture", name="府",
         thresholds=dict(households=1200, population=5400, tax_wen=5000000,
                         trade_wen=20000000, grain_months=8, security=70, admin=3),
         plan=dict(extent_m=[1200, 920],
                   zones=["府衙", "商业街", "东西市", "居住坊", "工坊", "仓储", "码头", "农田", "河岸"],
                   main_road=dict(width=12, material="stone_slab"),
                   shops=140, stalls=160, houses=1900,
                   public=["府衙", "府学书院", "大寺", "粮仓群", "驿站", "医馆群",
                           "戏楼", "钱庄", "镖局", "码头"],
                   wall=dict(kind="砖城墙+城楼+护城河", material="brick_blue"),
                   lights=1200, chunk_m=128,
                   housing_mix=dict(rich=0.18, mid=0.48, poor=0.29, destitute=0.05))),
    dict(level=5, id="capital", name="国都",
         thresholds=dict(households=3500, population=15750, tax_wen=20000000,
                         trade_wen=90000000, grain_months=12, security=80, admin=4),
         plan=dict(extent_m=[2000, 1600],
                   zones=["宫城", "皇城", "东西市", "居住坊", "工坊", "仓储", "码头", "农田", "河岸"],
                   main_road=dict(width=16, material="stone_slab"),
                   shops=420, stalls=480, houses=5600,
                   public=["宫城", "六部衙署", "国子监", "太庙", "太医院", "大粮仓",
                           "驿站总站", "钱庄总号", "戏楼群", "码头群"],
                   wall=dict(kind="内外双城墙+瓮城+护城河", material="brick_blue"),
                   lights=3600, chunk_m=128,
                   housing_mix=dict(rich=0.22, mid=0.52, poor=0.23, destitute=0.03))),
]
ADMIN_NAME = {0: "无官府(乡老自治)", 1: "里正/镇长", 2: "县令", 3: "知府", 4: "朝廷定都"}
SUSTAIN_YEARS = 3        # 连续达标年数才触发升级
DOWNGRADE_RATIO = 0.6    # 跌破升级线 60% 且持续 2 年才降级(迟滞)
DOWNGRADE_YEARS = 2
OCCUPANCY_TRIGGER = 0.85  # 住宅入住率超 85% 才值得扩住宅街区


def level_by_id(lv):
    return LEVELS[lv]


def blockers(state, target_level):
    """返回升入 target_level 还差什么(空=全过)。state 字段见模块头。"""
    t = LEVELS[target_level]["thresholds"]
    out = []
    checks = [("households", "户数"), ("population", "人口"), ("tax_wen", "年税(文)"),
              ("trade_wen", "年商贸额(文)"), ("grain_months", "粮仓可支月数"),
              ("security", "治安"), ("admin", "行政等级")]
    for key, label in checks:
        have, need = state.get(key, 0), t[key]
        if have < need:
            out.append(dict(metric=key, label=label, have=have, need=need,
                            gap=need - have))
    if state.get("occupancy", 1.0) < OCCUPANCY_TRIGGER:
        out.append(dict(metric="occupancy", label="住宅入住率",
                        have=state["occupancy"], need=OCCUPANCY_TRIGGER,
                        gap=round(OCCUPANCY_TRIGGER - state["occupancy"], 3)))
    if target_level == 5 and not state.get("capital_decree"):
        out.append(dict(metric="capital_decree", label="朝廷定都令",
                        have=0, need=1, gap=1))
    if target_level >= 3 and not state.get("road_link"):
        out.append(dict(metric="road_link", label="官道/漕运连通",
                        have=0, need=1, gap=1))
    return out


def evaluate(state):
    """判定: 当前级、下一级、差什么、是否触发扩建、是否降级预警。"""
    cur = state["level"]
    res = dict(level=cur, name=LEVELS[cur]["name"], next=None,
               blockers=[], trigger_expansion=False, downgrade_warning=False)
    if cur < 5:
        res["next"] = LEVELS[cur + 1]["name"]
        res["blockers"] = blockers(state, cur + 1)
        res["trigger_expansion"] = (not res["blockers"] and
                                    state.get("years_at_threshold", 0) >= SUSTAIN_YEARS)
        if not res["blockers"] and not res["trigger_expansion"]:
            res["note"] = (f"指标已达标, 还需连续保持 "
                           f"{SUSTAIN_YEARS - state.get('years_at_threshold', 0)} 年才触发扩建")
    if cur > 0:
        t = LEVELS[cur]["thresholds"]
        below = [k for k in ("households", "population", "tax_wen")
                 if state.get(k, 0) < t[k] * DOWNGRADE_RATIO]
        res["downgrade_warning"] = bool(below) and \
            state.get("years_below", 0) >= DOWNGRADE_YEARS
        res["below_metrics"] = below
    return res


# 扩建分期: 顺序定死, 每期材料按新增地块估算进 BOM, 施工吃劳力与时间
PHASES = [
    ("reserve", "规划预留地", "按新级图纸圈地, 农田外推置换, 禁止抢建"),
    ("roads", "道路排水", "主路拓宽换石板, 新街区巷道+排水沟先行"),
    ("public", "公共建筑", "衙署/学堂/庙宇/粮仓先立, 行政与服务跟上"),
    ("housing", "住宅街区", "沿路沿河成排扩, 贫富材料分层, 入口接路"),
    ("market", "市场店面", "店面摊位按商贸额配比, 招牌灯笼光源位齐全"),
    ("wall", "城墙防务", "县级起筑墙开门, 府级砖墙护城河, 国都双墙"),
]
# 每新增一户的平均料耗(对齐 city_plan 住户材料口径的均值)与单价查 materials.json
HOUSE_BOM = {"rammed_earth": 18, "plaster_white": 22, "brick_blue": 14,
             "tile_roof": 55, "thatch": 12, "wood_beam": 1.6, "wood_plank": 10,
             "paper_window": 4, "lantern": 1, "stone_foundation": 5}
SHOP_BOM = {"plaster_white": 85, "tile_roof": 105, "wood_beam": 2.4,
            "wood_plank": 26, "cloth_awning": 12, "paper_sign": 3,
            "paper_window": 6, "lantern": 2, "stone_foundation": 6}


def material_prices():
    with open(os.path.join(HERE, "materials.json"), encoding="utf-8") as f:
        return {m["id"]: m for m in json.load(f)["materials"]}


def expansion_plan(from_level, seed=1):
    """生成 from→from+1 的扩建图纸增量: 新增分区/道路/地块/分期料单。"""
    assert 0 <= from_level < 5, "已是国都, 无下一级"
    a, b = LEVELS[from_level], LEVELS[from_level + 1]
    rng = random.Random(seed * 100 + from_level)
    pa, pb = a["plan"], b["plan"]
    d_houses = pb["houses"] - pa["houses"]
    d_shops = pb["shops"] - pa["shops"]
    d_stalls = pb["stalls"] - pa["stalls"]
    # 扩建方向: 沿主路两端+河岸扇形, 种子决定主扩向, 旧核心不动
    direction = rng.choice(["east", "west", "both"])
    phases = []
    mats = material_prices()
    for pid, pname, desc in PHASES:
        if pid == "wall" and not pb["wall"]:
            continue
        bom = {}
        if pid == "roads":
            length = (pb["extent_m"][0] - pa["extent_m"][0]) + pb["extent_m"][0] * 0.4
            bom[pb["main_road"]["material"]] = round(length * pb["main_road"]["width"], 1)
            bom["earth_road"] = round(d_houses * 14, 1)  # 巷道分摊
        elif pid == "public":
            for name in pb["public"]:
                if name not in pa["public"]:
                    bom["brick_blue"] = bom.get("brick_blue", 0) + 160
                    bom["tile_roof"] = bom.get("tile_roof", 0) + 220
                    bom["wood_beam"] = bom.get("wood_beam", 0) + 8
                    bom["stone_foundation"] = bom.get("stone_foundation", 0) + 30
                    bom["lantern"] = bom.get("lantern", 0) + 6
        elif pid == "housing":
            for mid, qty in HOUSE_BOM.items():
                bom[mid] = round(qty * d_houses, 1)
        elif pid == "market":
            for mid, qty in SHOP_BOM.items():
                bom[mid] = round(qty * d_shops, 1)
            bom["cloth_awning"] = bom.get("cloth_awning", 0) + d_stalls * 8
            bom["wood_plank"] = bom.get("wood_plank", 0) + d_stalls * 6
            bom["lantern"] = bom.get("lantern", 0) + d_stalls
        elif pid == "wall":
            perim = 2 * (pb["extent_m"][0] + pb["extent_m"][1]) * 0.8
            bom[pb["wall"]["material"]] = round(perim * 6, 1)  # 墙高6m截面折算
            bom["stone_foundation"] = round(perim * 2, 1)
            bom["wood_beam"] = round(perim * 0.05, 1)
        cost = sum(qty * mats[mid]["price_wen"] for mid, qty in bom.items())
        # 劳力: 每户新增约 40 工日分摊到各期; 工期按 200 工匠队估算
        labor = {"reserve": 200, "roads": d_houses * 6, "public": d_houses * 4,
                 "housing": d_houses * 22, "market": d_shops * 60 + d_stalls * 8,
                 "wall": d_houses * 8}.get(pid, 0)
        phases.append(dict(phase=pid, name=pname, desc=desc, bom=bom,
                           cost_wen=int(cost), labor_days=int(labor),
                           duration_months=round(max(1, labor / 200 / 26), 1)))
    total_cost = sum(p["cost_wen"] for p in phases)
    return dict(version=1, seed=seed, from_level=from_level, from_name=a["name"],
                to_level=from_level + 1, to_name=b["name"],
                direction=direction, old_core_preserved=True,
                extent_from=pa["extent_m"], extent_to=pb["extent_m"],
                new_zones=[z for z in pb["zones"] if z not in pa["zones"]],
                delta=dict(houses=d_houses, shops=d_shops, stalls=d_stalls,
                           lights=pb["lights"] - pa["lights"],
                           public_new=[n for n in pb["public"] if n not in pa["public"]],
                           wall=pb["wall"], main_road=pb["main_road"],
                           housing_mix=pb["housing_mix"]),
                phases=phases, total_cost_wen=total_cost,
                total_cost_taels=round(total_cost / 1000, 1),
                total_months=round(sum(p["duration_months"] for p in phases), 1),
                streaming=dict(chunk_m=pb["chunk_m"],
                               chunks=math.ceil(pb["extent_m"][0] / pb["chunk_m"]) *
                                      math.ceil(pb["extent_m"][1] / pb["chunk_m"]),
                               note="近景 chunk 全密度, 远景 LOD 合批; DrawCall 预算160/近景"),
                gates=["旧核心建筑不瞬移不推倒, 只升级材料",
                       "新街区入口接路网, 田地外推近水不被吞",
                       "有灯笼必有光源位(220000cd)",
                       "材料只选 materials.json, 料单可查账",
                       "分期施工: 道路排水未完不许建住宅"])


def simulate(seed=1, years=160):
    """小破村自动发展模拟: 人口/经济随粮食商贸治安增长, 达标触发升级。
    返回逐年状态与升级事件; 证明规则能一路长到国都且不跳级。"""
    rng = random.Random(seed)
    st = dict(level=0, households=22, population=99, tax_wen=18000,
              trade_wen=30000, grain_months=2, security=35, admin=0,
              occupancy=0.86, road_link=False, capital_decree=False,
              years_at_threshold=0, years_below=0)
    events, history = [], []
    for year in range(1, years + 1):
        # 增长驱动: 粮足+商贸+治安→迁入; 随机灾年(8%)人口经济受挫
        disaster = rng.random() < 0.08
        growth = 0.040 + min(0.03, st["trade_wen"] / 2e8) + \
            (0.012 if st["grain_months"] >= 6 else 0) + \
            (0.01 if st["security"] >= 60 else 0)
        if disaster:
            growth = -rng.uniform(0.02, 0.06)
        st["households"] = max(8.0, st["households"] * (1 + growth))
        st["population"] = int(st["households"] * 4.5)
        # 经济随规模与等级放大(市场/官道/码头解锁商贸乘数)
        mult = [1, 2.2, 4, 7, 12, 20][st["level"]]
        st["trade_wen"] = int(st["households"] * 3200 * mult *
                              (0.55 if disaster else 1.0))
        st["tax_wen"] = int(st["households"] * (1400 + st["level"] * 900) *
                            (0.6 if disaster else 1.0))
        st["grain_months"] = min(14, 3 + st["level"] * 2 +
                                 (2 if st["households"] > 100 else 0))
        st["security"] = min(92, 42 + st["level"] * 9 +
                             (8 if st["level"] >= 3 else 0))
        st["occupancy"] = min(0.97, 0.86 + st["level"] * 0.03)
        # 行政与连通随规模自动跟进(朝廷设官/修官道), 定都需府级后颁令
        if st["households"] >= 40:
            st["admin"] = max(st["admin"], 1)
        if st["households"] >= 400:
            st["admin"] = max(st["admin"], 2); st["road_link"] = True
        if st["households"] >= 1200:
            st["admin"] = max(st["admin"], 3)
        if st["level"] == 4 and st["households"] >= 3500:
            st["admin"] = 4; st["capital_decree"] = True
        ev = evaluate(st)
        if st["level"] < 5 and not ev["blockers"]:
            st["years_at_threshold"] += 1
        else:
            st["years_at_threshold"] = 0
        ev = evaluate(st)
        if ev["trigger_expansion"]:
            plan = expansion_plan(st["level"], seed)
            events.append(dict(year=year, from_name=plan["from_name"],
                               to_name=plan["to_name"],
                               households=int(st["households"]),
                               cost_taels=plan["total_cost_taels"],
                               months=plan["total_months"]))
            st["level"] += 1
            st["years_at_threshold"] = 0
        history.append(dict(year=year, level=st["level"],
                            households=int(st["households"]),
                            population=st["population"]))
        if st["level"] == 5 and year > (events[-1]["year"] if events else 0) + 5:
            break
    return dict(seed=seed, final_level=st["level"],
                final_name=LEVELS[st["level"]]["name"], events=events,
                final_state=dict(households=int(st["households"]),
                                 **{k: st[k] for k in
                                    ("population", "tax_wen", "trade_wen")}),
                years_run=history[-1]["year"] if history else 0)


def check_rules():
    """规则门禁: 门槛单调、图纸规模单调、扩建料单材料全登记、不跳级。"""
    errs = []
    mats = material_prices()
    for i in range(1, 6):
        for k in LEVELS[i]["thresholds"]:
            if LEVELS[i]["thresholds"][k] < LEVELS[i - 1]["thresholds"][k]:
                errs.append(f"L{i} 门槛 {k} 不单调")
        pa, pb = LEVELS[i - 1]["plan"], LEVELS[i]["plan"]
        for k in ("shops", "stalls", "houses", "lights"):
            if pb[k] <= pa[k]:
                errs.append(f"L{i} 图纸 {k} 未扩")
        if pb["extent_m"][0] <= pa["extent_m"][0]:
            errs.append(f"L{i} extent 未扩")
        mix = sum(pb["housing_mix"].values())
        if abs(mix - 1.0) > 0.01:
            errs.append(f"L{i} housing_mix 和={mix}")
        plan = expansion_plan(i - 1, seed=1)
        for ph in plan["phases"]:
            for mid in ph["bom"]:
                if mid not in mats:
                    errs.append(f"L{i-1}→L{i} {ph['phase']} 材料未登记 {mid}")
        order = [p["phase"] for p in plan["phases"]]
        if order.index("roads") > order.index("housing"):
            errs.append(f"L{i-1}→L{i} 分期顺序错: 住宅先于道路")
        if plan["total_cost_wen"] <= 0:
            errs.append(f"L{i-1}→L{i} 料单总价异常")
    # 不跳级: 小破村状态评估下一级只能是村
    st = dict(level=0, households=9999, population=99999, tax_wen=10**9,
              trade_wen=10**9, grain_months=12, security=99, admin=4,
              occupancy=0.99, road_link=True, capital_decree=True,
              years_at_threshold=99, years_below=0)
    if evaluate(st)["next"] != "村":
        errs.append("跳级门禁失效")
    return errs


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("levels")
    e = sub.add_parser("evaluate"); e.add_argument("file")
    x = sub.add_parser("expand"); x.add_argument("--from", dest="frm", type=int, required=True)
    x.add_argument("--seed", type=int, default=1); x.add_argument("--out")
    s = sub.add_parser("simulate"); s.add_argument("--seed", type=int, default=1)
    s.add_argument("--years", type=int, default=160)
    sub.add_parser("batch")
    a = ap.parse_args()
    if a.cmd == "levels":
        for lv in LEVELS:
            t, p = lv["thresholds"], lv["plan"]
            print(f"L{lv['level']} {lv['name']}: 户≥{t['households']} 人≥{t['population']} "
                  f"税≥{t['tax_wen']}文 商贸≥{t['trade_wen']}文 粮≥{t['grain_months']}月 "
                  f"治安≥{t['security']} 行政={ADMIN_NAME[t['admin']]} | "
                  f"图纸 {p['extent_m'][0]}x{p['extent_m'][1]}m 店{p['shops']} 摊{p['stalls']} "
                  f"宅{p['houses']} 灯{p['lights']} 墙={p['wall']['kind'] if p['wall'] else '无'}")
        return 0
    if a.cmd == "evaluate":
        with open(a.file, encoding="utf-8") as f:
            print(json.dumps(evaluate(json.load(f)), ensure_ascii=False, indent=1))
        return 0
    if a.cmd == "expand":
        plan = expansion_plan(a.frm, a.seed)
        print(f"{plan['from_name']}→{plan['to_name']} 方向={plan['direction']} "
              f"新增宅{plan['delta']['houses']} 店{plan['delta']['shops']} "
              f"摊{plan['delta']['stalls']} 灯{plan['delta']['lights']} "
              f"总价={plan['total_cost_taels']}两 工期≈{plan['total_months']}月")
        for ph in plan["phases"]:
            print(f"  {ph['name']}: {ph['cost_wen']//1000}两 劳力{ph['labor_days']}工日 "
                  f"≈{ph['duration_months']}月")
        if a.out:
            os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
            with open(a.out, "w", encoding="utf-8") as f:
                json.dump(plan, f, ensure_ascii=False, indent=1)
            print("wrote", a.out, os.path.getsize(a.out), "bytes")
        return 0
    if a.cmd == "simulate":
        r = simulate(a.seed, a.years)
        for ev in r["events"]:
            print(f"第{ev['year']}年 {ev['from_name']}→{ev['to_name']} "
                  f"(户{ev['households']}, 扩建{ev['cost_taels']}两, 工期≈{ev['months']}月)")
        print(f"终局 L{r['final_level']} {r['final_name']} "
              f"户{r['final_state']['households']} 人{r['final_state']['population']} "
              f"共{r['years_run']}年")
        return 0 if r["final_level"] == 5 else 1
    errs = check_rules()
    bad = 0
    for seed in range(1, 37):
        r = simulate(seed)
        lv = [0] + [LEVELS.index(next(x for x in LEVELS if x["name"] == e["to_name"]))
                    for e in r["events"]]
        if r["final_level"] != 5 or lv != sorted(lv) or len(set(lv)) != len(lv):
            bad += 1; print(seed, "未达国都或跳级", r["final_name"], lv)
    print(f"rules {'PASS' if not errs else 'FAIL ' + '; '.join(errs)}")
    print(f"batch {36-bad}/36 seeds 小破村→国都全程 PASS")
    return 0 if not errs and bad == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
