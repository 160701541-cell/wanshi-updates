#!/usr/bin/env python3
"""万世人物生产工具:参数表(JSON)+种子 -> 低多边形几何(OBJ)+程序化布料贴图 -> 样本图。
真生成:每人由棱柱/锥台/低面球等几何体拼装(面数统计见 out/stats.json),
布料纹样与磨损(褪色/补丁/污渍/毛边)按参数程序化生成并以衣物掩膜贴回。
磨损 wear = clamp(0.55*贫富基数 + 0.35*职业使用频率 + 0.10*min(age,70)/70 + 种子抖动±0.05)
也可由参数表 wear 字段直接覆盖(0-1)。
用法: python3 char_generator.py [--sample-seed N --count 8]
"""
import json, math, random, os, argparse
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(ROOT, "out"); os.makedirs(f"{OUT}/obj", exist_ok=True); os.makedirs(f"{OUT}/textures", exist_ok=True)
SHEET_DIR = os.path.expanduser("~/workspace/your_files/char-tool"); os.makedirs(SHEET_DIR, exist_ok=True)
FB = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
FR = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
def font(sz, bold=False): return ImageFont.truetype(FB if bold else FR, sz)
def hx(c): return tuple(int(c[i:i+2], 16) for i in (1, 3, 5))
def mix(a, b, t): return tuple(int(a[i] + (b[i]-a[i])*t) for i in range(3))
def shade(c, f): return tuple(max(0, min(255, int(v*f))) for v in c)

SKIN = {"黝黑": (146, 96, 64), "麦色": (196, 144, 102), "中肤": (214, 164, 122),
        "白皙": (240, 205, 175), "冷白": (242, 216, 196)}
WEALTH_WEAR = {"赤贫": 0.85, "贫": 0.65, "中等": 0.40, "殷实": 0.25, "富户": 0.12}
JOB_USE = {"农户": 0.90, "猎户": 0.90, "农家女": 0.80, "落魄修士": 0.60,
           "行商": 0.50, "绣娘": 0.45, "读书人": 0.35, "富户夫人": 0.20}
def compute_wear(p, rng):
    if "wear" in p: return round(max(0.0, min(1.0, float(p["wear"]))), 2)
    w = 0.55*WEALTH_WEAR.get(p["wealth"], 0.4) + 0.35*JOB_USE.get(p["job"], 0.5) \
        + 0.10*min(p["age"], 70)/70 + rng.uniform(-0.05, 0.05)
    return round(max(0.0, min(1.0, w)), 2)

# ---------- 几何构建 ----------
class Mesh:
    def __init__(self): self.faces = []  # (pts3d, color, tag)
    def face(self, pts, color, tag="body"): self.faces.append((pts, color, tag))
    def cyl_y(self, cx, cz, y0, y1, rx0, rx1, rz0=None, rz1=None, color=(200,)*3, tag="body", seg=10):
        rz0 = rx0 if rz0 is None else rz0; rz1 = rx1 if rz1 is None else rz1
        ring = lambda y, rx, rz: [(cx+rx*math.cos(2*math.pi*i/seg), y, cz+rz*math.sin(2*math.pi*i/seg)) for i in range(seg)]
        a, b = ring(y0, rx0, rz0), ring(y1, rx1, rz1)
        for i in range(seg):
            j = (i+1) % seg; self.face([a[i], a[j], b[j], b[i]], color, tag)
        self.face(list(reversed(a)), color, tag); self.face(b, color, tag)
    def cyl_between(self, p1, p2, r1, r2, color, tag="body", seg=8):
        d = [p2[i]-p1[i] for i in range(3)]; L = math.sqrt(sum(v*v for v in d)) or 1
        d = [v/L for v in d]; ref = (0, 0, 1) if abs(d[2]) < 0.9 else (1, 0, 0)
        u = [d[1]*ref[2]-d[2]*ref[1], d[2]*ref[0]-d[0]*ref[2], d[0]*ref[1]-d[1]*ref[0]]
        ul = math.sqrt(sum(v*v for v in u)); u = [v/ul for v in u]
        v = [d[1]*u[2]-d[2]*u[1], d[2]*u[0]-d[0]*u[2], d[0]*u[1]-d[1]*u[0]]
        ring = lambda p, r: [tuple(p[k]+r*(math.cos(2*math.pi*i/seg)*u[k]+math.sin(2*math.pi*i/seg)*v[k]) for k in range(3)) for i in range(seg)]
        a, b = ring(p1, r1), ring(p2, r2)
        for i in range(seg):
            j = (i+1) % seg; self.face([a[i], a[j], b[j], b[i]], color, tag)
        self.face(list(reversed(a)), color, tag); self.face(b, color, tag)
    def sphere(self, c, r, color, tag="body", seg=10, rings=7):
        pts = []
        for ri in range(rings+1):
            phi = math.pi*ri/rings
            pts.append([(c[0]+r[0]*math.sin(phi)*math.cos(2*math.pi*i/seg), c[1]+r[1]*math.cos(phi),
                         c[2]+r[2]*math.sin(phi)*math.sin(2*math.pi*i/seg)) for i in range(seg)])
        for ri in range(rings):
            for i in range(seg):
                j = (i+1) % seg; self.face([pts[ri][i], pts[ri][j], pts[ri+1][j], pts[ri+1][i]], color, tag)
    def box(self, c, u, v, w, color, tag="body"):
        # u/v/w 为半边向量
        cs = [tuple(c[k]+s1*u[k]+s2*v[k]+s3*w[k] for k in range(3))
              for s1 in (-1, 1) for s2 in (-1, 1) for s3 in (-1, 1)]
        for idx in [(0,1,3,2),(4,6,7,5),(0,4,5,1),(2,3,7,6),(0,2,6,4),(1,5,7,3)]:
            self.face([cs[i] for i in idx], color, tag)
    def abox(self, cx, cy, cz, hx_, hy, hz, color, tag="body"):
        self.box((cx, cy, cz), (hx_,0,0), (0,hy,0), (0,0,hz), color, tag)
    def quad(self, pts, color, tag="body"): self.face(pts, color, tag)
    def disc_z(self, c, r, thick, color, tag="body", seg=12):
        self.cyl_between((c[0], c[1], c[2]-thick/2), (c[0], c[1], c[2]+thick/2), r, r, color, tag, seg)

def build(p):
    rng = random.Random(p["seed"])
    wear = compute_wear(p, rng)
    female = p["gender"] == "女"
    H = (1.60 if female else 1.70) + rng.uniform(-0.03, 0.03)
    if p["age"] < 18: H -= (18-p["age"])*0.025
    if p["age"] > 60: H -= (p["age"]-60)*0.004
    u = H/1.70
    bw = {"slim": 0.88, "normal": 1.0, "sturdy": 1.12, "plump": 1.22}[p["build"]]
    skin = mix(SKIN[p["skin"]], (255, 255, 255), rng.uniform(-0.03, 0.03))
    robe, trim, belt_c, hair_c = hx(p["palette"]["robe"]), hx(p["palette"]["trim"]), hx(p["palette"]["belt"]), hx(p["palette"]["hair"])
    m = Mesh(); A = {}
    long_robe = any(k in p["clothing"] for k in ("长袍", "长裙"))
    wide_sleeve = any(k in p["clothing"] for k in ("大袖", "长袍"))
    # 下装/裙袍
    waist_y, hip_y = 1.04*u, 0.90*u
    if long_robe:
        hem = (0.10 if female else 0.20)*u
        m.cyl_y(0, 0, hem, waist_y, (0.30 if female else 0.24)*u*bw, 0.155*u*bw,
                (0.22 if female else 0.18)*u*bw, 0.115*u*bw, robe, "robe", 12)
        m.cyl_y(0, 0, hem, hem+0.035*u, (0.305 if female else 0.245)*u*bw, (0.30 if female else 0.24)*u*bw,
                (0.225 if female else 0.185)*u*bw, (0.22 if female else 0.18)*u*bw, trim, "robe", 12)
        A["hem_y"] = hem
    else:
        for s in (-1, 1):
            m.cyl_between((s*0.09*u*bw, hip_y, 0), (s*0.11*u, 0.10*u, 0.01), 0.085*u*bw, 0.062*u, shade(robe, 0.82), "legs", 9)
            if "绑腿" in p["clothing"] or "绑腿" in p["shoes"]:
                for k in range(3):
                    y = (0.16+k*0.09)*u
                    m.cyl_y(s*0.108*u, 0.01, y, y+0.045*u, 0.068*u, 0.068*u, 0.068*u, 0.068*u, trim, "legs", 9)
        A["hem_y"] = 0.82*u
    # 躯干
    m.cyl_y(0, 0, (0.80*u if not long_robe else waist_y-0.04*u), 1.44*u,
            0.165*u*bw, 0.185*u*bw, 0.12*u*bw, 0.125*u*bw, robe, "robe", 12)
    belly = 1.18 if p["build"] == "plump" else 1.0
    m.sphere((0, 1.12*u, 0.02), (0.165*u*bw*belly, 0.17*u, 0.125*u*bw*belly), robe, "robe", 10, 6)
    # 交领 V + 内衬
    zf = 0.128*u*bw
    m.quad([(-0.085*u, 1.44*u, zf*0.92), (0.085*u, 1.44*u, zf*0.92), (0, 1.24*u, zf+0.012)], trim, "robe")
    for s in (-1, 1):
        m.quad([(s*0.095*u, 1.45*u, zf*0.9), (s*0.055*u, 1.45*u, zf*0.97), (s*0.012*u, 1.20*u, zf+0.016), (s*0.05*u, 1.20*u, zf+0.008)], shade(robe, 0.78), "robe")
    # 腰带
    belt_h = 0.085*u if "宽腰封" in p["belt"] else 0.055*u
    m.cyl_y(0, 0, waist_y-belt_h/2, waist_y+belt_h/2, 0.172*u*bw, 0.172*u*bw, 0.128*u*bw, 0.128*u*bw, belt_c, "belt", 12)
    if "玉带扣" in p["belt"]:
        m.abox(0, waist_y, 0.135*u*bw, 0.035*u, 0.028*u, 0.012, (150, 196, 170), "decor")
    elif "草绳" in p["belt"]:
        m.sphere((0.03*u, waist_y, 0.13*u*bw), (0.03*u, 0.025*u, 0.025*u), belt_c, "belt", 8, 5)
    else:
        m.abox(0, waist_y, 0.132*u*bw, 0.028*u, 0.022*u, 0.01, trim, "belt")
    for s in (-1, 1):  # 垂带
        m.abox(s*0.045*u, waist_y-0.11*u, 0.125*u*bw, 0.016*u, 0.11*u, 0.006, belt_c, "belt")
    A["waist"] = (0, waist_y, 0.14*u)
    # 手臂姿势(按职业)
    poses = {"读书人": ((-0.30, 0.98, 0.16), (0.16, 1.06, 0.24)),
             "落魄修士": ((-0.34, 0.96, 0.05), (0.30, 1.02, 0.10)),
             "行商": ((-0.32, 0.98, 0.08), (0.20, 1.04, 0.20)),
             "绣娘": ((-0.20, 0.98, 0.20), (0.14, 0.96, 0.22)),
             "富户夫人": ((-0.34, 0.96, 0.10), (0.24, 1.00, 0.18))}
    wl, wr = poses.get(p["job"], ((-0.33, 0.94, 0.06), (0.33, 0.94, 0.06)))
    wrists = {}
    for s, wpos in ((-1, wl), (1, wr)):
        sh = (s*0.185*u*bw, 1.40*u, 0); el = (s*0.27*u*bw, 1.16*u, 0.03*u)
        wr_ = (wpos[0]*u, wpos[1]*u, wpos[2]*u); wrists[s] = wr_
        sr = (0.098 if wide_sleeve else 0.068)*u*bw
        m.cyl_between(sh, el, sr*0.9, sr, robe, "robe", 9)
        if "短褐" in p["clothing"] or "短打" in p["clothing"]:
            m.cyl_between(el, wr_, 0.045*u, 0.038*u, skin, "body", 8)
            m.cyl_between(sh, el, sr*0.95, sr*1.05, robe, "robe", 9)
        else:
            m.cyl_between(el, wr_, sr, sr*1.12, robe, "robe", 9)
            cuff = tuple(wr_[k]+(el[k]-wr_[k])*0.18 for k in range(3))
            m.cyl_between(cuff, wr_, sr*1.14, sr*1.16, trim, "robe", 9)
        m.sphere(wr_, (0.042*u, 0.05*u, 0.042*u), skin, "body", 8, 6)
    # 鞋
    shoe_c = {"草鞋": (176, 148, 92), "草鞋绑腿": (176, 148, 92), "绣花鞋": (140, 52, 58),
              "皮靴": (74, 48, 32), "长靴": (40, 34, 30), "布鞋": (52, 52, 60)}.get(p["shoes"], (60, 50, 44))
    for s in (-1, 1):
        fx = s*0.11*u
        if "靴" in p["shoes"]:
            m.cyl_y(fx, 0.01, 0.05*u, (0.34 if "长靴" in p["shoes"] else 0.24)*u, 0.068*u, 0.072*u, 0.068*u, 0.072*u, shoe_c, "shoe", 9)
        m.box((fx, 0.035*u, 0.055*u), (0.052*u, 0, 0), (0, 0.032*u, 0), (0, 0, 0.105*u), shoe_c, "shoe")
        m.box((fx, 0.075*u, 0.155*u), (0.045*u, 0, 0), (0, 0.035*u, 0.02*u), (0, -0.01*u, 0.03*u), shoe_c, "shoe")  # 翘头
        if "绣花" in p["shoes"]:
            m.sphere((fx, 0.085*u, 0.13*u), (0.02*u, 0.012*u, 0.02*u), (232, 180, 90), "decor", 7, 5)
        if "草鞋" in p["shoes"]:
            for k in range(3):
                m.abox(fx, 0.072*u, (0.03+k*0.05)*u, 0.05*u, 0.006, 0.012*u, shade(shoe_c, 0.75), "shoe")
    A["feet"] = (0, 0.06*u, 0.1*u)
    # 头颈脸型
    m.cyl_y(0, 0, 1.42*u, 1.54*u, 0.05*u, 0.045*u, 0.05*u, 0.045*u, skin, "body", 9)
    face_r = {"方脸": (0.102, 0.112), "瓜子脸": (0.082, 0.112), "圆脸": (0.100, 0.104),
              "长脸": (0.084, 0.126), "圆润脸": (0.104, 0.108)}[p["face"]]
    frx = face_r[0]*u*(1+rng.uniform(-0.04, 0.04)); fry = face_r[1]*u
    head_c = (0, 1.615*u, 0.01)
    m.sphere(head_c, (frx, fry, frx*0.94), skin, "body", 12, 8)
    for s in (-1, 1): m.sphere((s*frx*0.98, 1.61*u, 0), (0.018*u, 0.028*u, 0.02*u), skin, "body", 7, 5)
    A["head"] = head_c; A["head_r"] = (frx, fry)
    # 头发基底(后移上移,脸部露出)
    m.sphere((0, 1.645*u, -0.028*u), (frx*1.06, fry*1.02, frx*1.02), hair_c, "hair", 12, 8)
    hair, acc = p["hair"], p["hair_accessory"]
    if "双髻" in hair:
        for s in (-1, 1):
            m.sphere((s*0.095*u, 1.71*u, -0.01), (0.05*u, 0.048*u, 0.05*u), hair_c, "hair", 9, 6)
            m.cyl_between((s*0.095*u, 1.745*u, 0.01), (s*0.13*u, 1.60*u, 0.03*u), 0.011*u, 0.016*u, (190, 44, 44), "decor", 6)
    elif "高髻" in hair:
        m.sphere((0, 1.76*u, -0.03*u), (0.075*u, 0.07*u, 0.07*u), hair_c, "hair", 10, 7)
        m.cyl_between((-0.11*u, 1.78*u, 0), (0.11*u, 1.80*u, 0.01), 0.008*u, 0.008*u, (216, 178, 84), "decor", 6)  # 金钗
        for s in (-1, 1):
            m.sphere((s*0.115*u, 1.79*u, 0.01), (0.02*u,)*3, (216, 178, 84), "decor", 8, 6)
            for k in range(3):  # 步摇垂珠
                m.sphere((s*0.125*u, (1.72-k*0.045)*u, 0.03*u), (0.011*u,)*3, (236, 220, 180), "decor", 7, 5)
    elif "盘发" in hair:
        m.sphere((0, 1.73*u, -0.045*u), (0.07*u, 0.055*u, 0.06*u), hair_c, "hair", 10, 7)
        m.cyl_between((-0.10*u, 1.75*u, -0.02*u), (0.10*u, 1.76*u, 0), 0.007*u, 0.007*u, (205, 210, 215), "decor", 6)  # 银簪
        for k in range(5):
            a = k/5*2*math.pi
            m.sphere((0.085*u+0.022*u*math.cos(a), 1.71*u+0.022*u*math.sin(a), 0.045*u), (0.016*u,)*3, (226, 140, 150), "decor", 7, 5)
        m.sphere((0.085*u, 1.71*u, 0.055*u), (0.013*u,)*3, (240, 210, 110), "decor", 7, 5)
    elif "高马尾" in hair:
        m.sphere((0, 1.73*u, -0.04*u), (0.05*u, 0.045*u, 0.05*u), hair_c, "hair", 9, 6)
        m.cyl_between((0, 1.74*u, -0.06*u), (0.03*u, 1.28*u, -0.16*u), 0.038*u, 0.02*u, hair_c, "hair", 8)
        m.cyl_between((-0.02*u, 1.76*u, -0.05*u), (-0.09*u, 1.42*u, -0.10*u), 0.014*u, 0.02*u, (150, 40, 44), "decor", 6)  # 发带
        m.cyl_y(0, -0.005*u, 1.685*u, 1.715*u, frx*1.07, frx*1.05, frx*1.0, frx*0.98, (52, 58, 68), "decor", 12)
    else:  # 发髻/束发
        m.sphere((0, 1.735*u, -0.03*u), (0.048*u, 0.045*u, 0.048*u), hair_c, "hair", 9, 6)
        pin_c = (150, 196, 170) if "玉簪" in acc else (120, 92, 60)
        m.cyl_between((-0.09*u, 1.75*u, -0.02*u), (0.09*u, 1.76*u, 0), 0.007*u, 0.007*u, pin_c, "decor", 6)
    if female and "双髻" not in hair:  # 长发后披
        m.cyl_y(0, -0.115*u, 1.02*u, 1.62*u, 0.09*u*bw, 0.08*u, 0.045*u, 0.05*u, hair_c, "hair", 10)
    if "草帽" in acc:
        m.cyl_y(0, 0, 1.705*u, 1.725*u, 0.235*u, 0.20*u, 0.235*u, 0.20*u, (196, 168, 104), "hat", 14)
        m.cyl_y(0, 0, 1.72*u, 1.80*u, 0.115*u, 0.075*u, 0.115*u, 0.075*u, (206, 178, 112), "hat", 12)
        m.cyl_y(0, 0, 1.715*u, 1.745*u, 0.12*u, 0.11*u, 0.12*u, 0.11*u, (140, 90, 60), "hat", 12)
    if "儒巾" in acc:
        m.abox(0, 1.735*u, -0.01*u, 0.085*u, 0.055*u, 0.085*u, (66, 76, 82), "hat")
        for s in (-1, 1):
            m.abox(s*0.13*u, 1.70*u, -0.06*u, 0.055*u, 0.012*u, 0.035*u, (66, 76, 82), "hat")
    if "头巾" in acc:
        m.cyl_y(0, -0.005*u, 1.66*u, 1.735*u, frx*1.10, frx*1.04, frx*1.04, frx*0.98, (110, 84, 58), "hat", 12)
        m.sphere((0.10*u, 1.70*u, -0.02*u), (0.03*u, 0.025*u, 0.025*u), (110, 84, 58), "hat", 8, 5)
        m.cyl_between((0.11*u, 1.69*u, -0.03*u), (0.15*u, 1.52*u, -0.06*u), 0.018*u, 0.024*u, (110, 84, 58), "hat", 6)
    if p["age"] >= 60:  # 花白胡须
        m.cyl_between((0, 1.545*u, 0.075*u), (0, 1.36*u, 0.10*u), 0.055*u, 0.018*u, (196, 192, 184), "hair", 9)
        m.sphere((0, 1.555*u, 0.08*u), (0.055*u, 0.03*u, 0.03*u), (196, 192, 184), "hair", 9, 6)
    # 装饰/道具
    dec = p["decorations"]
    if "玉佩" in dec:
        px = 0.13*u*bw
        m.cyl_between((px, waist_y, 0.11*u*bw), (px, waist_y-0.10*u, 0.135*u*bw), 0.006*u, 0.006*u, (150, 44, 44), "decor", 5)
        m.disc_z((px, waist_y-0.145*u, 0.14*u*bw), 0.038*u, 0.014*u, (140, 205, 175), "decor")
        m.disc_z((px, waist_y-0.145*u, 0.148*u*bw), 0.016*u, 0.016*u, (96, 160, 132), "decor")
        m.cyl_between((px, waist_y-0.18*u, 0.14*u*bw), (px, waist_y-0.27*u, 0.135*u*bw), 0.016*u, 0.006*u, (178, 52, 52), "decor", 7)
        A["jade"] = (px, waist_y-0.145*u, 0.14*u)
    if "香囊" in dec:
        px = -0.14*u*bw
        m.cyl_between((px, waist_y, 0.10*u*bw), (px, waist_y-0.07*u, 0.13*u*bw), 0.005*u, 0.005*u, (120, 80, 40), "decor", 5)
        m.sphere((px, waist_y-0.13*u, 0.135*u*bw), (0.045*u, 0.055*u, 0.032*u), (196, 92, 96), "decor", 10, 7)
        m.sphere((px, waist_y-0.075*u, 0.13*u*bw), (0.02*u, 0.016*u, 0.018*u), (216, 178, 84), "decor", 8, 5)
        m.cyl_between((px, waist_y-0.18*u, 0.135*u*bw), (px, waist_y-0.26*u, 0.13*u*bw), 0.014*u, 0.005*u, (216, 178, 84), "decor", 7)
    if "钱袋" in dec:
        px, py = 0.20*u, 1.04*u
        m.sphere((px, py-0.09*u, 0.20*u), (0.042*u, 0.05*u, 0.036*u), (122, 84, 44), "decor", 10, 7)
        m.cyl_y(px, 0.20*u, py-0.035*u, py+0.005*u, 0.028*u, 0.02*u, 0.024*u, 0.018*u, (96, 64, 34), "decor", 9)
        m.disc_z((px, py-0.09*u, 0.247*u), 0.02*u, 0.006, (216, 178, 84), "decor")
    if "书卷" in dec:
        c = (0.16*u, 1.08*u, 0.27*u)
        m.box(c, (0.075*u, 0.01*u, 0), (-0.01*u, 0.10*u, 0.01*u), (0, 0, 0.016*u), (238, 232, 214), "decor")
        m.box((c[0], c[1], c[2]+0.017*u), (0.078*u, 0.01*u, 0), (-0.01*u, 0.103*u, 0.01*u), (0, 0, 0.004*u), (84, 104, 118), "decor")
        for k in range(3):
            m.abox(c[0]+(-0.04+k*0.04)*u, c[1], c[2]+0.023*u, 0.008*u, 0.07*u, 0.003, (60, 60, 66), "decor")
    if "背篓" in dec:
        bx, bz = -0.23*u, -0.18*u
        m.cyl_y(bx, bz, 0.82*u, 1.28*u, 0.105*u, 0.14*u, 0.09*u, 0.115*u, (168, 132, 80), "basket", 11)
        m.cyl_y(bx, bz, 1.25*u, 1.31*u, 0.145*u, 0.15*u, 0.12*u, 0.125*u, (140, 106, 60), "basket", 11)
        for k in range(4):
            m.sphere((bx+(-0.06+k*0.042)*u, 1.34*u, bz+((k % 2)*0.05-0.02)*u), (0.045*u, 0.04*u, 0.045*u),
                     (96, 150, 72) if k % 2 else (128, 172, 84), "decor", 8, 6)
        m.cyl_between((-0.16*u, 1.42*u, 0.06*u), (0.10*u, 1.06*u, 0.135*u*bw), 0.016*u, 0.016*u, (110, 84, 52), "decor", 6)  # 背带
        A["basket"] = (bx, 1.05*u, bz)
    if "锄头" in dec:
        m.cyl_between((0.30*u, 0.92*u, 0.05*u), (0.42*u, 1.72*u, -0.05*u), 0.018*u, 0.016*u, (128, 96, 60), "decor", 7)
        m.box((0.44*u, 1.74*u, -0.05*u), (0.09*u, 0.015*u, 0), (0.01*u, 0.05*u, 0.02*u), (0, 0, 0.012*u), (110, 114, 120), "decor")
    if "弓箭" in dec:
        pts = []
        for k in range(9):
            t = -1 + k/4
            pts.append(((-0.28-0.17*(1-t*t))*u, (1.16+0.50*t)*u, -0.13*u))
        for a, b in zip(pts, pts[1:]): m.cyl_between(a, b, 0.013*u, 0.013*u, (104, 70, 40), "decor", 6)
        m.cyl_between(pts[0], pts[-1], 0.0035*u, 0.0035*u, (230, 224, 200), "decor", 4)
        m.cyl_between((0.16*u, 0.96*u, -0.14*u), (0.26*u, 1.42*u, -0.16*u), 0.045*u, 0.05*u, (122, 84, 50), "decor", 9)  # 箭壶
        for k in range(3):
            m.cyl_between((0.25*u+k*0.02*u, 1.40*u, -0.16*u), (0.28*u+k*0.025*u, 1.60*u, -0.17*u), 0.005*u, 0.005*u, (200, 180, 140), "decor", 4)
            m.sphere((0.28*u+k*0.025*u, 1.61*u, -0.17*u), (0.016*u, 0.022*u, 0.006), (226, 220, 200), "decor", 6, 4)
    if "佩剑" in dec:
        top = (-0.17*u, 1.06*u, 0.10*u); tip = (-0.52*u, 0.62*u, 0.02*u)
        d = [tip[i]-top[i] for i in range(3)]; L = math.sqrt(sum(v*v for v in d)); d = [v/L for v in d]
        mid = tuple((top[i]+tip[i])/2 for i in range(3))
        m.box(mid, tuple(d[i]*L/2 for i in range(3)), (0.008*u, 0.03*u, 0.012*u), (0.012*u, -0.008*u, 0.02*u), (44, 48, 56), "decor")
        m.cyl_between(top, (-0.10*u, 1.16*u, 0.13*u), 0.02*u, 0.018*u, (60, 44, 32), "decor", 8)
        m.disc_z((-0.165*u, 1.065*u, 0.105*u), 0.038*u, 0.012*u, (196, 164, 92), "decor")
        m.cyl_between((-0.10*u, 1.16*u, 0.13*u), (-0.06*u, 1.02*u, 0.16*u), 0.012*u, 0.004*u, (178, 52, 52), "decor", 6)
        A["sword"] = mid
    return m, A, {"wear": wear, "height_m": round(H, 3), "faces": len(m.faces), "u": u, "skin": skin}

# ---------- 布料纹样贴图(程序化) ----------
def pattern_tile(kind, base, trim, size=256, seed=0):
    img = Image.new("RGB", (size, size), base); d = ImageDraw.Draw(img, "RGBA")
    dark, light = shade(base, 0.72), mix(base, (255, 255, 255), 0.35)
    rng = random.Random(seed)
    for y in range(0, size, 3):  # 织纹
        d.line([(0, y), (size, y)], fill=(*shade(base, 0.94), 60))
    if kind == "floral":
        for gy in range(4):
            for gx in range(4):
                cx, cy = gx*64+32+(gy % 2)*20-10, gy*64+32
                for k in range(5):
                    a = k/5*2*math.pi
                    d.ellipse([cx+11*math.cos(a)-7, cy+11*math.sin(a)-7, cx+11*math.cos(a)+7, cy+11*math.sin(a)+7], fill=(*light, 170))
                d.ellipse([cx-5, cy-5, cx+5, cy+5], fill=(*trim, 200))
                d.line([(cx, cy+8), (cx-8, cy+24)], fill=(*dark, 150), width=2)
    elif kind == "cloud":
        for gy in range(4):
            for gx in range(4):
                cx, cy = gx*64+32, gy*64+32
                for r in (20, 13, 6): d.arc([cx-r, cy-r, cx+r, cy+r], 20, 320, fill=(*trim, 190), width=3)
    elif kind == "diamond":
        for i in range(-4, 9):
            d.line([(i*32, 0), (i*32+size, size)], fill=(*light, 110), width=2)
            d.line([(i*32, size), (i*32+size, 0)], fill=(*light, 110), width=2)
    elif kind == "stripe":
        for x in range(0, size, 28): d.rectangle([x, 0, x+9, size], fill=(*dark, 130))
    elif kind == "medallion":
        for gy in range(3):
            for gx in range(3):
                cx, cy = gx*86+43, gy*86+43
                for k in range(8):
                    a = k/8*2*math.pi
                    d.ellipse([cx+24*math.cos(a)-11, cy+24*math.sin(a)-11, cx+24*math.cos(a)+11, cy+24*math.sin(a)+11], fill=(*trim, 150))
                d.ellipse([cx-13, cy-13, cx+13, cy+13], fill=(*light, 190))
                d.ellipse([cx-5, cy-5, cx+5, cy+5], fill=(*trim, 220))
    elif kind == "dark_pattern":
        for gy in range(6):
            for gx in range(6):
                cx, cy = gx*43+21, gy*43+21
                d.polygon([(cx, cy-9), (cx+9, cy), (cx, cy+9), (cx-9, cy)], outline=(*dark, 120), width=2)
    elif kind == "patch":
        for _ in range(5):
            x, y = rng.randrange(0, 190), rng.randrange(0, 190)
            d.rectangle([x, y, x+52, y+44], fill=(*mix(base, (90, 110, 130), 0.55), 255), outline=(*dark, 255), width=2)
    return img

# ---------- 渲染:正交投影+画家算法+平面着色 ----------
YAW = 0.32
def project(pt, scale, ox, oy):
    x, y, z = pt
    xr = x*math.cos(YAW) + z*math.sin(YAW); zr = -x*math.sin(YAW) + z*math.cos(YAW)
    return (ox + xr*scale, oy - y*scale), zr
LIGHT = (-0.45, 0.75, 0.62); _ll = math.sqrt(sum(v*v for v in LIGHT)); LIGHT = tuple(v/_ll for v in LIGHT)
def face_shade(pts):
    a = [pts[1][i]-pts[0][i] for i in range(3)]; b = [pts[2][i]-pts[0][i] for i in range(3)]
    n = (a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])
    ln = math.sqrt(sum(v*v for v in n)) or 1
    return 0.70 + 0.42*abs(sum(n[i]/ln*LIGHT[i] for i in range(3)))

def render(p, W=640, Hpx=1060, scale=545):
    m, A, meta = build(p)
    ox, oy = W/2, Hpx-46
    img = Image.new("RGBA", (W, Hpx), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([ox-150, oy-16, ox+150, oy+22], fill=(60, 55, 45, 70))
    masks = {t: Image.new("L", (W, Hpx), 0) for t in ("robe", "cloth", "basket", "hat")}
    md = {t: ImageDraw.Draw(v) for t, v in masks.items()}
    items = []
    for pts, color, tag in m.faces:
        proj = [project(pt, scale, ox, oy) for pt in pts]
        items.append((sum(z for _, z in proj)/len(proj), [q for q, _ in proj], color, tag, pts))
    items.sort(key=lambda it: it[0])
    for _, poly, color, tag, pts in items:
        c = shade(color, face_shade(pts))
        d.polygon(poly, fill=(*c, 255), outline=(*shade(c, 0.72), 255))
        if tag in ("robe", "legs"):
            md["cloth"].polygon(poly, fill=255)
            if tag == "robe": md["robe"].polygon(poly, fill=255)
        if tag in masks: md[tag].polygon(poly, fill=255)
    # 纹样贴图贴回衣物掩膜
    robe_c, trim_c = hx(p["palette"]["robe"]), hx(p["palette"]["trim"])
    tile = pattern_tile(p["pattern"], robe_c, trim_c, 256, p["seed"])
    tile.save(f"{OUT}/textures/{p['pattern']}_seed{p['seed']}.png")
    pat = Image.new("RGBA", (W, Hpx), (0, 0, 0, 0))
    for ty in range(0, Hpx, 150):
        for tx in range(0, W, 150): pat.paste(tile.resize((150, 150)), (tx, ty))
    pat.putalpha(masks["robe"].point(lambda v: int(v*0.42)))
    img.alpha_composite(pat)
    # 篮筐编织/草帽纹理
    for tag, col in (("basket", (120, 92, 52)),) + ((("hat", (160, 132, 78)),) if "草帽" in p["hair_accessory"] else ()):
        lay = Image.new("RGBA", (W, Hpx), (0, 0, 0, 0)); ld = ImageDraw.Draw(lay)
        for y in range(0, Hpx, 16): ld.line([(0, y), (W, y)], fill=(*col, 80), width=3)
        for x in range(0, W, 17): ld.line([(x, 0), (x, Hpx)], fill=(*shade(col, 1.25), 70), width=2)
        lay.putalpha(masks[tag].point(lambda v: int(v*0.42))); img.alpha_composite(lay)
    apply_wear(img, masks, p, meta["wear"], A, scale, ox, oy)
    draw_face(img, p, A, scale, ox, oy)
    anchors_px = {k: project(v, scale, ox, oy)[0] for k, v in A.items() if isinstance(v, tuple) and len(v) == 3}
    return img, meta, anchors_px, m

def apply_wear(img, masks, p, wear, A, scale, ox, oy):
    """磨损:褪色(向灰米色漂移)+污渍+补丁(带针脚)+下摆毛边线头。wear=0 时不做任何处理。"""
    if wear <= 0.01: return
    W, Hpx = img.size; rng = random.Random(p["seed"]*7+int(wear*100))
    # 褪色
    faded = Image.new("RGBA", (W, Hpx), (196, 188, 168, int(255*wear*0.38)))
    faded.putalpha(masks["cloth"].point(lambda v: int(v*wear*0.38)))
    img.alpha_composite(faded)
    lay = Image.new("RGBA", (W, Hpx), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    bbox = masks["robe"].getbbox()
    if bbox:
        # 污渍
        for _ in range(int((wear**1.6)*16)):
            cx, cy = rng.uniform(bbox[0], bbox[2]), rng.uniform(bbox[1]+(bbox[3]-bbox[1])*0.35, bbox[3])
            r = rng.uniform(9, 34)*(0.5+wear)
            d.ellipse([cx-r, cy-r*0.65, cx+r, cy+r*0.65], fill=(96, 76, 52, int(70+90*wear)))
        # 补丁(带针脚虚线)
        patch_cols = [(104, 122, 140), (150, 128, 92), (122, 96, 110), (92, 116, 88)]
        placed, tries = 0, 0
        mask_px = masks["robe"].load()
        while placed < (round((wear-0.38)*9) if wear > 0.45 else 0) and tries < 300:
            tries += 1
            cx, cy = rng.uniform(bbox[0]+30, bbox[2]-30), rng.uniform(bbox[1]+(bbox[3]-bbox[1])*0.3, bbox[3]-26)
            if mask_px[int(cx), int(cy)] == 0: continue
            w_, h_ = rng.uniform(34, 58), rng.uniform(28, 46)
            col = patch_cols[placed % len(patch_cols)]
            d.rectangle([cx-w_/2, cy-h_/2, cx+w_/2, cy+h_/2], fill=(*col, 255))
            for x in range(int(cx-w_/2)+4, int(cx+w_/2)-3, 9):
                d.line([(x, cy-h_/2+4), (x+5, cy-h_/2+4)], fill=(240, 234, 214, 255), width=2)
                d.line([(x, cy+h_/2-4), (x+5, cy+h_/2-4)], fill=(240, 234, 214, 255), width=2)
            for y in range(int(cy-h_/2)+4, int(cy+h_/2)-3, 9):
                d.line([(cx-w_/2+4, y), (cx-w_/2+4, y+5)], fill=(240, 234, 214, 255), width=2)
                d.line([(cx+w_/2-4, y), (cx+w_/2-4, y+5)], fill=(240, 234, 214, 255), width=2)
            placed += 1
    lay.putalpha(Image.composite(lay.split()[3], Image.new("L", (W, Hpx), 0), masks["cloth"]))
    img.alpha_composite(lay)
    # 下摆毛边:锯齿线头
    if wear > 0.25 and bbox:
        d2 = ImageDraw.Draw(img); hem_y = oy - A["hem_y"]*scale
        for x in range(bbox[0]+14, bbox[2]-12, 13):
            ln = rng.uniform(4, 13)*wear
            d2.line([(x, hem_y-2), (x+rng.uniform(-3, 3), hem_y+ln)], fill=(210, 200, 176, 220), width=2)

def draw_face(img, p, A, scale, ox, oy):
    d = ImageDraw.Draw(img, "RGBA")
    (cx, cy), _ = project(A["head"], scale, ox, oy)
    rx, ry = A["head_r"][0]*scale, A["head_r"][1]*scale
    cx += rx*0.16  # 3/4 视角面部朝向
    female = p["gender"] == "女"; old = p["age"] >= 55
    ink = (42, 30, 24, 255)
    for s in (-1, 1):
        ex = cx + s*rx*0.38; ey = cy - ry*0.08
        d.ellipse([ex-rx*0.13, ey-ry*0.075, ex+rx*0.13, ey+ry*0.075], fill=(248, 244, 238, 255))
        d.ellipse([ex-rx*0.055, ey-ry*0.07, ex+rx*0.055, ey+ry*0.07], fill=ink)
        brow_y = ey - ry*0.30
        lift = ry*0.06 if (p["job"] == "落魄修士") else 0
        d.line([(ex-rx*0.17, brow_y+lift*(1 if s < 0 else -0.4)), (ex+rx*0.17, brow_y-lift*(1 if s > 0 else -0.4))],
               fill=ink, width=max(3, int(rx*0.09)))
        if old:  # 眼袋/皱纹
            d.arc([ex-rx*0.16, ey+ry*0.02, ex+rx*0.16, ey+ry*0.30], 15, 165, fill=(120, 88, 66, 200), width=2)
    d.line([(cx, cy+ry*0.02), (cx-rx*0.07, cy+ry*0.34)], fill=(150, 104, 76, 255), width=3)  # 鼻
    d.line([(cx-rx*0.08, cy+ry*0.36), (cx+rx*0.08, cy+ry*0.36)], fill=(150, 104, 76, 200), width=2)
    lip = (178, 84, 88, 255) if female else (146, 96, 82, 255)
    mw = rx*(0.20 if female else 0.24)
    d.arc([cx-mw, cy+ry*0.42, cx+mw, cy+ry*0.68], 15, 165, fill=lip, width=max(3, int(rx*0.08)))
    if female and p["age"] < 45:
        for s in (-1, 1):
            d.ellipse([cx+s*rx*0.55-rx*0.20, cy+ry*0.18, cx+s*rx*0.55+rx*0.20, cy+ry*0.42], fill=(232, 140, 130, 90))
    if old:
        for k in range(2):
            yy = cy-ry*(0.52+k*0.16)
            d.arc([cx-rx*0.5, yy-ry*0.18, cx+rx*0.5, yy+ry*0.18], 200, 340, fill=(130, 96, 72, 190), width=2)
    if p["job"] == "猎户":  # 胡茬
        d.pieslice([cx-rx*0.72, cy+ry*0.05, cx+rx*0.72, cy+ry*1.05], 20, 160, fill=(52, 40, 30, 70))

def export_obj(m, path):
    verts, index, lines = [], {}, []
    def vid(pt):
        k = tuple(round(v, 4) for v in pt)
        if k not in index: index[k] = len(verts)+1; verts.append(k)
        return index[k]
    face_lines = []
    for pts, color, tag in m.faces:
        ids = [vid(pt) for pt in pts]
        for i in range(1, len(ids)-1):
            face_lines.append(f"f {ids[0]} {ids[i]} {ids[i+1]}  # {tag} rgb{color}")
    with open(path, "w") as f:
        f.write("# wanshi char tool procedural low-poly\n")
        for v in verts: f.write(f"v {v[0]} {v[1]} {v[2]}\n")
        f.write("\n".join(face_lines))
    return len(verts)

# ---------- 样本图 ----------
def panel_bg(d, box, top=(238, 242, 240), bot=(214, 222, 214)):
    x0, y0, x1, y1 = box
    for y in range(y0, y1):
        d.line([(x0, y), (x1, y)], fill=mix(top, bot, (y-y0)/(y1-y0)))
    d.rectangle(box, outline=(150, 158, 148), width=2)

def make_sheet(chars):
    rendered = []
    for p in chars:
        img, meta, anchors, mesh = render(p)
        nv = export_obj(mesh, f"{OUT}/obj/seed{p['seed']}_{p['name']}.obj")
        meta["verts"] = nv; rendered.append((p, img, meta, anchors))
    # 磨损对比:同一人物(农家少女 seed606) wear 0 vs 0.8,其余参数全同
    base = next(p for p in chars if p["seed"] == 606)
    cmp_imgs = []
    for w in (0.0, 0.8):
        q = dict(base); q["wear"] = w
        img, meta, anchors, _ = render(q); cmp_imgs.append((w, img, meta))
    W, H = 2560, 1920
    sheet = Image.new("RGB", (W, H), (246, 244, 238)); d = ImageDraw.Draw(sheet)
    d.rectangle([0, 0, W, 104], fill=(38, 46, 52))
    d.text((36, 18), "《万世》人物生产工具 · 种子批量样本", font=font(42, True), fill=(244, 240, 228))
    d.text((36, 70), "参数表 characters.json(schema wanshi-char-params/v1)+ seed → 低多边形几何(OBJ)+ 程序化布料纹样/磨损 → 渲染    非手画单个:8 人同一管线批量生成",
           font=font(21), fill=(196, 206, 200))
    d.text((W-560, 24), "Filament 低多边形真3D 目标风格", font=font(22, True), fill=(216, 190, 120))
    d.text((W-560, 58), "告别一个模子:年龄/职业/贫富全驱动外观", font=font(20), fill=(196, 206, 200))
    # 主排 8 人
    pw = W//8
    for i, (p, img, meta, anchors) in enumerate(rendered):
        x0 = i*pw
        panel_bg(d, (x0+6, 116, x0+pw-6, 742))
        thumb = img.resize((int(640*0.60), int(1060*0.60)))
        sheet.paste(thumb, (x0+pw//2-thumb.width//2, 742-thumb.height+8), thumb)
        d = ImageDraw.Draw(sheet)
        lines = [(f"{p['name']}  seed={p['seed']}  wear={meta['wear']:.2f}", True, (30, 40, 44)),
                 (f"{p['age']}岁 {p['gender']} · {p['job']} · {p['wealth']} · 高{meta['height_m']:.2f}m", False, (70, 76, 72)),
                 (f"{p['skin']}肤 · {p['face']} · {p['hair']}", False, (70, 76, 72)),
                 (f"发饰:{p['hair_accessory']}", False, (70, 76, 72)),
                 (f"{p['clothing']} · {p['fabric']}/{p['pattern']}", False, (70, 76, 72)),
                 (f"{p['belt']} · {p['shoes']}", False, (70, 76, 72)),
                 (f"装饰:{'、'.join(p['decorations'])} · {meta['faces']}面", False, (120, 84, 40))]
        for k, (t, bold, col) in enumerate(lines):
            d.text((x0+14, 752+k*27), t, font=font(19, bold), fill=col)
    # 磨损对比区
    d.rectangle([16, 962, 1010, 1836], outline=(150, 120, 80), width=3)
    d.rectangle([16, 962, 1010, 1018], fill=(92, 72, 44))
    d.text((34, 972), "磨损度系统对比:同一人物 seed=606 农家少女(其余参数全同)", font=font(25, True), fill=(250, 244, 228))
    for k, (w, img, meta) in enumerate(cmp_imgs):
        x0 = 30+k*492
        panel_bg(d, (x0, 1030, x0+470, 1606), (240, 242, 238), (218, 222, 210))
        thumb = img.resize((int(640*0.545), int(1060*0.545)))
        sheet.paste(thumb, (x0+235-thumb.width//2, 1606-thumb.height+6), thumb)
        d = ImageDraw.Draw(sheet)
        lab = "wear = 0.00  新衣:色正、无补丁无污渍" if w == 0 else "wear = 0.80  旧衣:褪色+4补丁+污渍+毛边"
        d.rectangle([x0+10, 1616, x0+460, 1662], fill=(38, 46, 52) if w == 0 else (128, 72, 40))
        d.text((x0+24, 1624), lab, font=font(22, True), fill=(250, 246, 236))
    d.text((34, 1680), "wear 公式:0.55×贫富基数(赤贫.85/贫.65/中等.40/殷实.25/富户.12)", font=font(21), fill=(60, 58, 50))
    d.text((34, 1714), "        + 0.35×职业使用频率(农猎.90/农家女.80/修士.60/商.50/绣.45/书.35/夫人.20)", font=font(21), fill=(60, 58, 50))
    d.text((34, 1748), "        + 0.10×min(年龄,70)/70 + 种子抖动±0.05,可由参数 wear 直接覆盖", font=font(21), fill=(60, 58, 50))
    wear_list = "  ".join(f"{p['name']}{meta['wear']:.2f}" for p, _, meta, _ in rendered)
    d.text((34, 1788), f"本批自动 wear:{wear_list}", font=font(19, True), fill=(128, 72, 40))
    # 近看特写 2x2
    d.text((1046, 966), "近看特写(自高清单人渲染裁切放大,标注=参数来源字段)", font=font(25, True), fill=(38, 46, 52))
    by_seed = {p["seed"]: (p, img, meta, anchors) for p, img, meta, anchors in rendered}
    crops = [(808, "head", 300, "① 脸/发型/发饰:55岁圆润脸·高髻·金钗步摇·皱纹"),
             (303, "waist", 265, "② 衣料/腰带/装饰:绸缎云纹·玉带扣·玉佩·钱袋"),
             (101, "basket", 330, "③ 背篓/补丁/腰带:粗麻patch纹样·背篓青菜·草绳腰带"),
             (707, "sword", 380, "④ 佩剑/劲装/长靴:菱纹diamond·佩剑剑穗·高马尾发带")]
    cw, chh = 736, 402
    for idx, (seed, anchor, half, cap) in enumerate(crops):
        p, img, meta, anchors = by_seed[seed]
        cx, cy = anchors[anchor]
        box = (int(max(0, cx-half*0.92)), int(max(0, cy-half*0.62)), int(min(img.width, cx+half*0.92)), int(min(img.height, cy+half*0.62)))
        crop = img.crop(box)
        bg = Image.new("RGB", crop.size, (232, 236, 230)); bg.paste(crop, (0, 0), crop)
        bg = bg.resize((cw, chh-44))
        x0 = 1046+(idx % 2)*(cw+18); y0 = 1010+(idx//2)*(chh+16)
        sheet.paste(bg, (x0, y0)); d = ImageDraw.Draw(sheet)
        d.rectangle([x0, y0, x0+cw, y0+chh-44], outline=(150, 158, 148), width=2)
        d.rectangle([x0, y0+chh-44, x0+cw, y0+chh], fill=(38, 46, 52))
        d.text((x0+14, y0+chh-36), cap, font=font(21, True), fill=(244, 240, 228))
    d.text((36, 1862), "参数来源:~/workspace/wanshi-char-tool/characters.json 每人一行(seed/年龄/性别/职业/贫富/肤色/脸型/发型/发饰/款式/布料/纹样/腰带/鞋/装饰/wear) · 生成器 char_generator.py · 几何 out/obj/*.obj · 纹样 out/textures/*.png",
           font=font(20), fill=(90, 92, 86))
    out_path = f"{SHEET_DIR}/char-samples.png"
    sheet.save(out_path)
    stats = [{"seed": p["seed"], "name": p["name"], "wear": meta["wear"], "height_m": meta["height_m"],
              "faces": meta["faces"], "verts": meta["verts"]} for p, _, meta, _ in rendered]
    stats.append({"wear_compare": "seed606 wear0 vs wear0.8", "faces": cmp_imgs[0][2]["faces"]})
    json.dump(stats, open(f"{OUT}/stats.json", "w"), ensure_ascii=False, indent=1)
    print("sheet:", out_path); print(json.dumps(stats, ensure_ascii=False))
    return out_path

POOLS = {"job_wealth": [("农户", "贫"), ("绣娘", "殷实"), ("行商", "富户"), ("读书人", "中等"),
                        ("猎户", "贫"), ("农家女", "贫"), ("落魄修士", "中等"), ("富户夫人", "富户")]}
def sample_chars(seed, count, templates):
    rng = random.Random(seed); out = []
    for i in range(count):
        t = dict(rng.choice(templates)); t["seed"] = rng.randrange(1, 10**6)
        t["age"] = max(12, min(75, t["age"]+rng.randint(-8, 8))); t["name"] = f"样本{i+1}-{t['job']}"
        out.append(t)
    json.dump(out, open(f"{OUT}/generated_params_seed{seed}.json", "w"), ensure_ascii=False, indent=1)
    return out

if __name__ == "__main__":
    ap = argparse.ArgumentParser(); ap.add_argument("--sample-seed", type=int); ap.add_argument("--count", type=int, default=8)
    args = ap.parse_args()
    data = json.load(open(f"{ROOT}/characters.json"))
    chars = sample_chars(args.sample_seed, args.count, data["characters"]) if args.sample_seed else data["characters"]
    make_sheet(chars)
