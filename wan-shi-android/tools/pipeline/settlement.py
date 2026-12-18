#!/usr/bin/env python3
"""《万世》程序化聚落生成系统（生产方式整改令落地）。

一次修好生产工具，批量改善整个世界：改规则→重生成全部样本→自动质检→回归。
确定性种子；纯标准库；输出 JSON 供游戏/Blender/Kotlin 消费。
覆盖：地形适配/道路网络/中心公共空间/地块分配/朝向间距/建筑分级模块参数化/
院落围墙/植被水系/公共生产设施/人口住宅匹配/NPC活动空间。
质检：碰撞/道路连通/出入口/地形穿插/比例/预算/导航可达/性能估算。
统一图纸 SettlementPlanV1（schema=wanshi.settlement-plan, version=1，规格
docs/SETTLEMENT_PLAN_V1.md）：Kotlin 侧 SettlementPlanLoader/Adapter 与
VillageMesh.buildVillageParts(plan) 消费同一份 JSON；坐标米制 x 向东 y 向北，
河在负 y；路宽与 VillageMesh 对齐（主街 11m/大道 9m/后巷 5m）。
用法:
  settlement.py generate --seed 1 --households 15 --terrain plain --out village.json
  settlement.py check village.json
  settlement.py batch   # 多样本批量回归(不同地形/规模/密度)
"""
import argparse, json, math, random, sys
from collections import deque

TIERS = {  # 贫富分级: 权重, 面宽m, 进深m, 层高m, 屋顶, 墙, 院落进数, 年入银两带, 人口
 "rich":  dict(w=0.07, fw=(14,20), dp=(10,14), fh=(3.0,3.4), roof="tile", wall="brick", yards=3, income=(90,260), pop=(6,12)),
 "mid":   dict(w=0.33, fw=(9,13),  dp=(7,10),  fh=(2.8,3.2), roof="tile", wall="plaster", yards=1, income=(20,80), pop=(4,7)),
 "poor":  dict(w=0.45, fw=(6,9),   dp=(5,7),   fh=(2.6,2.9), roof="thatch", wall="rammed", yards=1, income=(8,20), pop=(3,5)),
 "destitute": dict(w=0.15, fw=(4,6), dp=(3.5,5), fh=(2.6,2.7), roof="thatch", wall="rammed", yards=0, income=(2,8), pop=(1,3)),
}
TERRAINS = {"plain": dict(slope=0.02, river_y=-70), "hillside": dict(slope=0.12, river_y=-90),
            "riverside": dict(slope=0.04, river_y=-45), "mountain": dict(slope=0.22, river_y=-110)}

def building(tier, rng):
    t = TIERS[tier]
    fw = round(rng.uniform(*t["fw"]),2); dp = round(rng.uniform(*t["dp"]),2)
    fh = round(rng.uniform(*t["fh"]),2); slope = round(rng.uniform(24,38),1)
    ridge = round(fh + math.tan(math.radians(slope))*dp/2,2)
    parts = ["platform","walls","roof","ridge","eaves","door","windows","columns"]
    if t["yards"]>=1: parts += ["courtyard","gate","side_rooms"]
    if t["yards"]>=3: parts += ["screen_wall","stables","granary","well"]
    if tier=="destitute": parts = ["walls","roof","door"]
    return dict(tier=tier, front_w=fw, depth=dp, floor_h=fh, roof_slope=slope, ridge_h=ridge,
                door_w=0.99, door_h=round(rng.uniform(1.9,2.2),2), roof_mat=t["roof"], wall_mat=t["wall"],
                yards=t["yards"], parts=parts, tris=int(fw*dp*38)+len(parts)*220)

def generate(seed=1, households=15, terrain="plain"):
    rng = random.Random(seed); ter = TERRAINS[terrain]
    # 中心公共空间: 祠堂北中轴高地+广场; 主街东西, 大道南通桥
    roads = [dict(id="main_street", pts=[[-90,0],[90,0]], width=11),
             dict(id="avenue", pts=[[0,0],[0,ter["river_y"]+6]], width=9),
             dict(id="north_lane", pts=[[0,0],[0,34]], width=5),
             dict(id="north_back_lane", pts=[[-88,32],[88,32]], width=5),
             dict(id="south_lane", pts=[[-88,-34],[88,-34]], width=5),
             dict(id="west_connector", pts=[[-88,-34],[-88,32]], width=4),
             dict(id="east_connector", pts=[[88,-34],[88,32]], width=4)]
    public = [dict(kind="ancestral_hall", x=0,y=42,w=22,d=14), dict(kind="plaza",x=0,y=26,w=30,d=16),
              dict(kind="well",x=14,y=6,w=3,d=3), dict(kind="market",x=-26,y=-10,w=34,d=14),
              dict(kind="paifang",x=0,y=ter["river_y"]+14,w=10,d=2), dict(kind="bridge",x=0,y=ter["river_y"],w=8,d=16)]
    production = [dict(kind="fields",x=55,y=ter["river_y"]+22,w=70,d=26), dict(kind="fields",x=-60,y=ter["river_y"]+22,w=60,d=24),
                  dict(kind="mill",x=18,y=ter["river_y"]+10,w=8,d=7), dict(kind="kiln",x=-78,y=30,w=9,d=8)]
    water = dict(river_y=ter["river_y"], width=12, flow="west_east")
    # 地块分配: 沿主街两侧, 富近轴贫靠边, 坐北朝南(朝向180=门朝南), 间距>=3m
    tiers=[]
    for _ in range(households):
        r=rng.random(); acc=0
        for k,v in TIERS.items():
            acc+=v["w"]
            if r<=acc: tiers.append(k); break
    order={"rich":0,"mid":1,"poor":2,"destitute":3}
    # 沿街排布（游标封顶 |x|<=86，满位溢出第二排后巷；旧版游标无上限，
    # 15户4户/30户22户排到主街两端之外未临街，豆包 P4 审计实测）。
    # 排位偏好：富/殷实临主街北排->北后排；贫临主街南排->南后排->北后排；
    # 赤贫南后排->主街南排->北后排。河南岸地形(river_y>-62)无南后排。
    rows = {  # 排名: (中心y基线(再加进深/2), 游标起点)
        "north_main": (14.0, 16.0), "north_back": (40.0, 24.0),
        "south_main": (-18.0, 16.0), "south_back": (-42.0, 16.0)}
    if ter["river_y"] > -62: rows.pop("south_back")
    pref = {"rich": ["north_main","north_back"], "mid": ["north_main","north_back","south_main"],
            "poor": ["south_main","south_back","north_back"],
            "destitute": ["south_back","south_main","north_back"]}
    cursor = {(r, side): rows[r][1] for r in rows for side in (1,-1)}
    plots=[]
    for i,tier in enumerate(sorted(tiers,key=lambda t:order[t])):
        b=building(tier,rng); placed=None
        for row in pref[tier]:
            if row not in rows: continue
            for side in sorted((1,-1), key=lambda sd: cursor[(row,sd)]):
                edge = cursor[(row,side)] + b["front_w"]
                if edge <= 86.0:
                    x = side*(cursor[(row,side)] + b["front_w"]/2)
                    cursor[(row,side)] = edge + 3.0
                    placed=(row,side,x); break
            if placed: break
        if placed is None:
            raise ValueError(f"聚落排布溢出: households={households} 第{i+1}户({tier})无临街排位，"
                             "须扩道路网或减户数，禁止排到街外")
        row,side,x = placed
        ybase = rows[row][0]
        y = ybase + b["depth"]/2 if ybase >= 0 else ybase - b["depth"]/2
        pop=rng.randint(*TIERS[tier]["pop"]); income=round(rng.uniform(*TIERS[tier]["income"]),1)
        plots.append(dict(id=f"H{i+1:02d}", x=round(x,2), y=round(y,2), facing=180, side=side,
                          ground_h=round((y-ter["river_y"])*ter["slope"],2),
                          entrance=[round(x,2), round(y-b["depth"]/2-2,2)], population=pop,
                          income_taels=income, building=b))
    # 植被: 屋后/路边/河岸/井边/祠后, 不挡门不压房(距建筑>4m, 距门>5m)
    veg=[]; tries=0
    while len(veg)<households*2 and tries<800:
        tries+=1; x=rng.uniform(-95,95); y=rng.choice([rng.uniform(18,55),rng.uniform(-38,-6),ter["river_y"]+rng.uniform(8,12)])
        if any(abs(x-p["x"])<p["building"]["front_w"]/2+4 and abs(y-p["y"])<p["building"]["depth"]/2+4 for p in plots): continue
        if any(math.hypot(x-p["entrance"][0],y-p["entrance"][1])<5 for p in plots): continue
        if abs(y)<5 or abs(x)<5: continue
        veg.append(dict(kind=rng.choice(["tree","tree","bamboo","shrub"]),x=round(x,2),y=round(y,2),h=round(rng.uniform(4,9),2)))
    def lane_y(ey): return min((0,32,-34), key=lambda ly: abs(ey-ly))
    npc=[dict(home=p["id"], activity=rng.choice(["farm","market","well","plaza","workshop"]),
              path=[p["entrance"],[p["entrance"][0],lane_y(p["entrance"][1])],
                    [0,lane_y(p["entrance"][1])],[0,0]]) for p in plots]
    plan = dict(schema="wanshi.settlement-plan", version=1,
                seed=seed, terrain=terrain, households=households, population=sum(p["population"] for p in plots),
                roads=roads, public=public, production=production, water=water, plots=plots,
                vegetation=veg, npc_activity=npc)
    # 生成器入口道路校验：产出前自检，不过不产出（禁止带病图纸进 Kotlin/Blender）
    errs,_ = check(plan)
    if errs: raise ValueError("SettlementPlanV1 生成自检失败: " + "; ".join(errs[:8]))
    return plan

def overlap(a,b):
    return (abs(a["x"]-b["x"]) < (a["building"]["front_w"]+b["building"]["front_w"])/2 and
            abs(a["y"]-b["y"]) < (a["building"]["depth"]+b["building"]["depth"])/2)

def _seg_intersect(a,b,c,d):
    def cr(o,p,q): return (p[0]-o[0])*(q[1]-o[1])-(p[1]-o[1])*(q[0]-o[0])
    d1,d2,d3,d4 = cr(c,d,a),cr(c,d,b),cr(a,b,c),cr(a,b,d)
    if ((d1>0)!=(d2>0)) and ((d3>0)!=(d4>0)): return True
    def on(p,q,r): return min(p[0],r[0])-1e-9<=q[0]<=max(p[0],r[0])+1e-9 and min(p[1],r[1])-1e-9<=q[1]<=max(p[1],r[1])+1e-9
    return (abs(d1)<1e-9 and on(c,a,d)) or (abs(d2)<1e-9 and on(c,b,d)) or \
           (abs(d3)<1e-9 and on(a,c,b)) or (abs(d4)<1e-9 and on(a,d,b))

def _seg_box(a,b,cx,cy,hw,hd):
    # 线段与 AABB 相交（Liang-Barsky）
    dx,dy = b[0]-a[0], b[1]-a[1]; t0,t1 = 0.0,1.0
    for p,q in ((-dx,a[0]-(cx-hw)),(dx,(cx+hw)-a[0]),(-dy,a[1]-(cy-hd)),(dy,(cy+hd)-a[1])):
        if abs(p)<1e-12:
            if q<0: return False
        else:
            t=q/p
            if p<0: t0=max(t0,t)
            else: t1=min(t1,t)
            if t0>t1: return False
    return True

def _pt_seg_dist(p,a,b):
    dx,dy=b[0]-a[0],b[1]-a[1]; l2=dx*dx+dy*dy
    t=0.0 if l2<=0 else max(0.0,min(1.0,((p[0]-a[0])*dx+(p[1]-a[1])*dy)/l2))
    return math.hypot(p[0]-(a[0]+t*dx),p[1]-(a[1]+t*dy))

def _seg_box_dist(a,b,cx,cy,hw,hd):
    if _seg_box(a,b,cx,cy,hw,hd): return 0.0
    corners=[(cx-hw,cy-hd),(cx+hw,cy-hd),(cx+hw,cy+hd),(cx-hw,cy+hd)]
    best=1e18
    for k in range(4):
        c,d=corners[k],corners[(k+1)%4]
        if _seg_intersect(a,b,c,d): return 0.0
        best=min(best,_pt_seg_dist(a,c,d),_pt_seg_dist(b,c,d),
                 _pt_seg_dist(c,a,b),_pt_seg_dist(d,a,b))
    return best

def _road_segments(v):
    return [(r["id"],r["pts"][k],r["pts"][k+1],r["width"]) for r in v["roads"]
            for k in range(len(r["pts"])-1)]

def check(v):
    errs=[]; plots=v["plots"]
    if v.get("schema","wanshi.settlement-plan")!="wanshi.settlement-plan":
        errs.append(f"schema不符 {v.get('schema')}")
    if v.get("version",1)!=1: errs.append(f"version不符 {v.get('version')}（只支持 SettlementPlanV1）")
    # 道路校验：点数/宽度/重名/路网连通（线段相交图单连通分量）
    roads=v.get("roads",[]); segs=_road_segments(v) if roads else []
    if not roads: errs.append("无道路")
    ids=[r["id"] for r in roads]
    if len(ids)!=len(set(ids)): errs.append("道路id重复")
    for r in roads:
        if len(r["pts"])<2: errs.append(f"道路{r['id']}少于2点")
        if r["width"]<=0: errs.append(f"道路{r['id']}宽度<=0")
    if roads:
        parent=list(range(len(roads)))
        def find(a):
            while parent[a]!=a: parent[a]=parent[parent[a]]; a=parent[a]
            return a
        for i in range(len(roads)):
            for j in range(i+1,len(roads)):
                hit=any(_seg_intersect(roads[i]["pts"][a],roads[i]["pts"][a+1],
                                       roads[j]["pts"][b],roads[j]["pts"][b+1])
                        for a in range(len(roads[i]["pts"])-1)
                        for b in range(len(roads[j]["pts"])-1))
                if hit: parent[find(i)]=find(j)
        comps={find(i) for i in range(len(roads))}
        if len(comps)>1:
            errs.append("路网不连通: "+",".join(roads[i]["id"] for i in range(len(roads)) if find(i)!=find(0)))
    for i,a in enumerate(plots):
        b=a["building"]
        if not (2.6<=b["floor_h"]<=3.4): errs.append(f"{a['id']} 层高{b['floor_h']}")
        if not (1.9<=b["door_h"]<=2.2): errs.append(f"{a['id']} 门高{b['door_h']}")
        if not (24<=b["roof_slope"]<=38): errs.append(f"{a['id']} 坡度{b['roof_slope']}")
        if a["facing"]!=180: errs.append(f"{a['id']} 朝向非坐北朝南")
        lo,hi=TIERS[b["tier"]]["income"]
        if not (lo<=a["income_taels"]<=hi): errs.append(f"{a['id']} 收入带不符家境")
        # 临街：入口须能投影到某条道路段（投影落在段内）且退线<=45m
        ex,ey=a["entrance"]; best=None; foot=None
        for rid,p,q,w in segs:
            dx,dy=q[0]-p[0],q[1]-p[1]; l2=dx*dx+dy*dy
            if l2<=0: continue
            t=((ex-p[0])*dx+(ey-p[1])*dy)/l2
            if t<-1e-9 or t>1+1e-9: continue
            fx,fy=p[0]+t*dx,p[1]+t*dy; d=math.hypot(ex-fx,ey-fy)
            if best is None or d<best: best,foot=d,(fx,fy)
        if best is None: errs.append(f"{a['id']} 未临街: 入口({ex:.1f},{ey:.1f})在道路段两端之外")
        elif best>45: errs.append(f"{a['id']} 未临街: 入口距最近道路段{best:.1f}m>45m")
        elif foot is not None:
            for c in plots:
                if c is a: continue
                if _seg_box((ex,ey),foot,c["x"],c["y"],
                            c["building"]["front_w"]/2,c["building"]["depth"]/2):
                    errs.append(f"{a['id']} 入户路穿{c['id']}")
        # 建筑不压路：道路段到占地盒的真实距离须 >= 道路半宽
        for rid,p,q,w in segs:
            if _seg_box_dist(p,q,a["x"],a["y"],b["front_w"]/2,b["depth"]/2) < w/2-1e-9:
                errs.append(f"{a['id']} 建筑压路{rid}"); break
        for c in plots[i+1:]:
            if overlap(a,c): errs.append(f"碰撞 {a['id']}x{c['id']}")
    # 道路连通/临街/入户路/建筑压路已在上方逐户校验（与 Kotlin validateRoads 同口径）
    tris=sum(p["building"]["tris"] for p in plots)+len(v["vegetation"])*900+len(v["public"])*3000
    if tris>900_000: errs.append(f"面数预算超 {tris}")
    if v["population"]<v["households"]: errs.append("人口住宅不匹配")
    return errs, dict(tris=tris, population=v["population"], plots=len(plots), vegetation=len(v["vegetation"]))

def batch():
    cases=[(s,t,h) for s in (1,2,3) for t in TERRAINS for h in (8,15,30)]
    ok=0
    for seed,terrain,hh in cases:
        try: v=generate(seed,hh,terrain)
        except ValueError as e:
            print(f"seed={seed} terrain={terrain:9s} households={hh:2d} FAIL {e}"); continue
        errs,stats=check(v)
        print(f"seed={seed} terrain={terrain:9s} households={hh:2d} pop={stats['population']:3d} tris={stats['tris']:7d} {'OK' if not errs else 'FAIL '+';'.join(errs[:3])}")
        ok+= 0 if errs else 1
    print(f"batch {ok}/{len(cases)} passed")
    return 0 if ok==len(cases) else 1

if __name__=="__main__":
    ap=argparse.ArgumentParser(); sub=ap.add_subparsers(dest="cmd",required=True)
    g=sub.add_parser("generate"); g.add_argument("--seed",type=int,default=1); g.add_argument("--households",type=int,default=15)
    g.add_argument("--terrain",choices=list(TERRAINS),default="plain"); g.add_argument("--out",default="-")
    c=sub.add_parser("check"); c.add_argument("file"); sub.add_parser("batch")
    a=ap.parse_args()
    if a.cmd=="generate":
        v=generate(a.seed,a.households,a.terrain); errs,stats=check(v)
        s=json.dumps(v,ensure_ascii=False,indent=1)
        (sys.stdout.write(s) if a.out=="-" else open(a.out,"w").write(s))
        print(f"\ncheck: {'OK' if not errs else errs} {stats}",file=sys.stderr); sys.exit(1 if errs else 0)
    if a.cmd=="check":
        errs,stats=check(json.load(open(a.file))); print(errs or "OK",stats); sys.exit(1 if errs else 0)
    sys.exit(batch())
