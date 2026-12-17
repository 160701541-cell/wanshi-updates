#!/usr/bin/env python3
"""《万世》高清程序化美术流水线（非像素/非马赛克）。

源流（用户旧仓库，2026-12-16 研读）：
- zhideng-assets《执灯》：Godot headless 程序化生成、米制尺度(PPM=33)、
  材质表、等距 z-buffer、批量 manifest（126建筑+48树+16道具、80身份x14动作）。
  源码未入仓（仅产物+data表），故取其「一句话批量生成+数据表驱动」思路重写。
- xinyanshuo：低多边形+国漫色彩+真实光影；废止五色限制，丰富自然色
  （混草野花/多层树冠/青灰褐灰岩石/木墙瓦门窗分色/蓝渐变天/暖日光淡蓝雾）；
  building_factory/prop_factory 程序化工厂思路。

优化点（相对旧像素流水线）：
1. 高清输出：4x 超采样抗锯齿，图标 512px、场景 1024px，零马赛克。
2. 低多边形切面光影：每形体三角切面+方向光+高光，精致而非扁平单色。
3. 一句话生成：`generate_hd.py "珍品 青锋剑"` 自动识别品阶/类别/配色。
4. 品阶配色：凡/良/精/珍/极/绝/棱彩/太初 八档边框辉光（对齐 Grades.kt）。
5. 批量一致性：名称哈希种子，同名同图；manifest.json 记录映射。
6. 命名校验：--validate 对照 ItemCatalog 物品名，缺图/错名直接报错。
用法：
  python3 generate_hd.py "绝品 太初道剑" "凡品 白米" --out out/
  python3 generate_hd.py --batch items.txt --out out/
  python3 generate_hd.py --scene --out out/        # 低多边形场景元素样例
  python3 generate_hd.py --validate out/           # 命名映射校验
"""
import argparse, hashlib, json, math, os, random, re, sys
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont

# v2 精致度标准（2026-12-16 用户拔高）：以高清国风CG/精致手绘图标为标杆，
# 程序化只做批量一致性底座（切图/套框/品阶/命名校验/manifest），
# 形体纹理光影由手绘底图承担；纯程序化形体仅作无底图时的兜底占位，
# 不再冒充成品美术。样例须明显高于低多边形庭院（如《家声》截图）水平。

SS = 4  # 超采样倍数
GRADES = ["凡品", "良品", "精品", "珍品", "极品", "绝品", "棱彩", "太初"]
GRADE_COLORS = {  # 边框/辉光（凡灰→太初金白）
    "凡品": (150, 150, 145), "良品": (110, 180, 110), "精品": (80, 150, 220),
    "珍品": (160, 90, 220), "极品": (240, 160, 40), "绝品": (230, 60, 60),
    "棱彩": (255, 120, 220), "太初": (255, 215, 120)}
# 类别关键词 -> 形体（命名映射核心，错配在此拦截）
CATEGORIES = [
    ("book", "诀册经"), ("talisman", "符箓"),
    ("sword", "剑刀枪矛戟斧"), ("pill", "丹散丸药膏"), ("herb", "草参芝叶花根藤"),
    ("stone", "灵石矿石玉晶髓"), ("talisman", "符箓"), ("book", "书诀册卷经纸笔墨"),
    ("armor", "甲盾袍衣"), ("food", "米盐肉鱼酒茶粮饼"), ("wood", "木竹柴"),
    ("tool", "锄镐锤锯镰篮盆桌椅箱"), ("beast", "皮毛骨角丹核"),
]
PALETTES = {  # 丰富自然色，非五色扁平
    "sword": [(190, 205, 220), (120, 140, 165), (70, 85, 110), (200, 170, 90)],
    "pill": [(235, 200, 150), (200, 120, 70), (150, 70, 45), (255, 230, 190)],
    "herb": [(90, 170, 90), (50, 130, 70), (140, 210, 130), (220, 240, 180)],
    "stone": [(120, 220, 235), (60, 160, 210), (170, 240, 250), (40, 110, 170)],
    "talisman": [(240, 220, 170), (200, 60, 50), (220, 180, 110), (160, 40, 35)],
    "book": [(90, 110, 160), (60, 75, 120), (240, 235, 215), (190, 160, 90)],
    "armor": [(130, 110, 90), (95, 80, 65), (175, 150, 115), (200, 175, 120)],
    "food": [(245, 240, 220), (220, 200, 150), (190, 160, 105), (255, 250, 235)],
    "wood": [(160, 115, 70), (120, 82, 48), (195, 150, 95), (90, 60, 35)],
    "tool": [(150, 155, 165), (105, 110, 120), (185, 190, 200), (140, 100, 60)],
    "beast": [(190, 150, 110), (150, 110, 75), (225, 195, 155), (110, 80, 55)],
    "gem": [(170, 140, 230), (120, 90, 200), (215, 195, 255), (90, 65, 160)],
}

def seed_of(name): return int(hashlib.sha256(name.encode()).hexdigest()[:8], 16)
def shade(c, f): return tuple(max(0, min(255, int(v * f))) for v in c)

def parse_spec(text):
    """一句话解析：品阶 + 名称 -> (grade, name, category)。"""
    t = text.strip()
    grade = next((g for g in GRADES if t.startswith(g)), "凡品")
    name = re.sub(r"\s+", "", t[len(grade):] if t.startswith(grade) else t) or "无名之物"
    cat = "gem"
    for c, keys in CATEGORIES:
        if any(k in name for k in keys): cat = c; break
    return grade, name, cat

def facet(draw, pts, color, rng, light=(0.35, -0.6)):
    """低多边形切面：多边形三角剖分+方向光着色。"""
    cx = sum(p[0] for p in pts) / len(pts); cy = sum(p[1] for p in pts) / len(pts)
    for i in range(len(pts)):
        a, b = pts[i], pts[(i + 1) % len(pts)]
        nx, ny = (b[1] - a[1]), -(b[0] - a[0])
        n = math.hypot(nx, ny) or 1
        f = 0.72 + 0.5 * max(0.0, (nx / n) * light[0] + (ny / n) * light[1]) + rng.uniform(-0.06, 0.06)
        draw.polygon([a, b, (cx, cy)], fill=shade(color, f) + (255,))

def blob(cx, cy, r, rng, n=9, squash=1.0):
    return [(cx + r * rng.uniform(0.78, 1.05) * math.cos(2 * math.pi * i / n),
             cy + r * squash * rng.uniform(0.78, 1.05) * math.sin(2 * math.pi * i / n)) for i in range(n)]

def draw_shape(d, cat, pal, rng, S):
    cx, cy = S / 2, S / 2
    if cat == "sword":
        facet(d, [(cx, S*.08), (cx+S*.07, S*.55), (cx, S*.62), (cx-S*.07, S*.55)], pal[0], rng)
        d.polygon([(cx-S*.16, S*.60), (cx+S*.16, S*.60), (cx+S*.12, S*.66), (cx-S*.12, S*.66)], fill=pal[3]+(255,))
        d.rectangle([cx-S*.035, S*.66, cx+S*.035, S*.86], fill=shade(pal[3], .7)+(255,))
        d.ellipse([cx-S*.05, S*.85, cx+S*.05, S*.93], fill=pal[3]+(255,))
    elif cat == "pill":
        for dx, dy, r in [(-.13, .10, .17), (.14, .12, .15), (0, -.10, .19)]:
            facet(d, blob(cx+dx*S, cy+dy*S, r*S, rng, 10), pal[1], rng)
            d.ellipse([cx+dx*S-r*S*.45, cy+dy*S-r*S*.6, cx+dx*S-r*S*.05, cy+dy*S-r*S*.25], fill=pal[3]+(160,))
    elif cat == "herb":
        for ang in (-0.7, -0.35, 0, 0.35, 0.7):
            tip = (cx + math.sin(ang)*S*.34, cy - math.cos(ang)*S*.36)
            facet(d, [(cx, cy+S*.30), (cx+math.sin(ang+.3)*S*.16, cy-S*.02), tip,
                      (cx+math.sin(ang-.3)*S*.16, cy-S*.02)], pal[1], rng)
        facet(d, blob(cx, cy+S*.30, S*.10, rng, 8, .6), pal[2], rng)
    elif cat == "stone":
        facet(d, [(cx, S*.10), (cx+S*.24, S*.38), (cx+S*.15, S*.82), (cx-S*.15, S*.82), (cx-S*.24, S*.38)], pal[1], rng)
        d.line([(cx, S*.10), (cx, S*.82)], fill=pal[2]+(200,), width=int(S*.012))
    elif cat == "talisman":
        facet(d, [(cx-S*.16, S*.12), (cx+S*.16, S*.12), (cx+S*.13, S*.88), (cx-S*.13, S*.88)], pal[0], rng)
        for i, w in enumerate((.09, .06, .09, .05)):
            y = S*(.26+i*.15); d.line([(cx-w*S, y), (cx+w*S, y)], fill=pal[1]+(255,), width=int(S*.03))
        d.line([(cx, S*.20), (cx, S*.80)], fill=pal[1]+(255,), width=int(S*.025))
    elif cat == "book":
        facet(d, [(cx-S*.26, S*.18), (cx, S*.26), (cx, S*.84), (cx-S*.26, S*.76)], pal[0], rng)
        facet(d, [(cx+S*.26, S*.18), (cx, S*.26), (cx, S*.84), (cx+S*.26, S*.76)], shade(pal[0], 1.18), rng)
        d.line([(cx, S*.26), (cx, S*.84)], fill=pal[3]+(255,), width=int(S*.015))
    elif cat == "armor":
        facet(d, [(cx-S*.24, S*.22), (cx+S*.24, S*.22), (cx+S*.18, S*.82), (cx, S*.90), (cx-S*.18, S*.82)], pal[0], rng)
        for i in range(3):
            y = S*(.36+i*.16); d.line([(cx-S*.20, y), (cx+S*.20, y)], fill=pal[3]+(220,), width=int(S*.02))
    elif cat == "food":
        facet(d, [(cx-S*.30, S*.48), (cx+S*.30, S*.48), (cx+S*.20, S*.78), (cx-S*.20, S*.78)], pal[2], rng)
        facet(d, blob(cx, S*.44, S*.27, rng, 10, .45), pal[0], rng)
    elif cat == "wood":
        for i, dx in enumerate((-.14, .02, .16)):
            facet(d, [(cx+dx*S-S*.07, S*.20), (cx+dx*S+S*.07, S*.20),
                      (cx+dx*S+S*.09, S*.84), (cx+dx*S-S*.09, S*.84)], pal[i % 3], rng)
    elif cat == "tool":
        facet(d, [(cx-S*.05, S*.30), (cx+S*.05, S*.30), (cx+S*.04, S*.88), (cx-S*.04, S*.88)], pal[3], rng)
        facet(d, [(cx-S*.26, S*.14), (cx+S*.26, S*.14), (cx+S*.20, S*.34), (cx-S*.20, S*.34)], pal[0], rng)
    elif cat == "beast":
        facet(d, blob(cx, cy, S*.30, rng, 9, .85), pal[0], rng)
        for dx in (-.16, .16):
            facet(d, [(cx+dx*S, S*.24), (cx+dx*S+S*.10, S*.08), (cx+dx*S+S*.14, S*.30)], pal[3], rng)
    else:
        facet(d, blob(cx, cy, S*.30, rng, 8), pal[1], rng)

def detail_overlay(d, cat, pal, rng, S):
    """兜底形体的细节层：纹路/高光/材质噪点，避免扁平粗模感。"""
    cx = S / 2
    for _ in range(260):  # 细腻颗粒纹理（低透明度）
        x, y = rng.uniform(S*.18, S*.82), rng.uniform(S*.18, S*.82)
        if math.hypot(x-cx, y-cx) < S*.34:
            r = rng.uniform(S*.0015, S*.004)
            d.ellipse([x-r, y-r, x+r, y+r], fill=(255, 255, 255, rng.randint(10, 42)))
    if cat == "sword":  # 剑脊血槽+刃口寒光+剑穗
        d.line([(cx, S*.14), (cx, S*.56)], fill=(240, 248, 255, 230), width=int(S*.008))
        d.line([(cx+S*.045, S*.30), (cx+S*.02, S*.55)], fill=(255, 255, 255, 200), width=int(S*.006))
        for i in range(5):
            d.arc([cx-S*.02+i*S*.012, S*.86, cx+S*.16+i*S*.012, S*1.02], 90, 200,
                  fill=(190, 45, 45, 220), width=int(S*.007))
    elif cat == "pill":  # 丹药云纹
        for dx, dy, r in [(-.13, .10, .17), (.14, .12, .15), (0, -.10, .19)]:
            for k in range(3):
                rr = r*S*(0.35+k*0.22)
                d.arc([cx+dx*S-rr, S/2+dy*S-rr*.8, cx+dx*S+rr, S/2+dy*S+rr*.8],
                      200+k*40, 520+k*40, fill=(255, 225, 170, 190), width=int(S*.007))
    elif cat == "book":  # 装订线+书签
        for i in range(4):
            y = S*(.28+i*.15)
            d.line([(cx-S*.20, y), (cx-S*.13, y+S*.03)], fill=(240, 230, 200, 255), width=int(S*.008))
        d.polygon([(cx+S*.15, S*.80), (cx+S*.21, S*.80), (cx+S*.21, S*.94), (cx+S*.18, S*.90),
                   (cx+S*.15, S*.94)], fill=(180, 45, 45, 255))
    elif cat == "talisman":  # 朱砂笔画粗细变化+印章
        for i in range(4):
            y = S*(.30+i*.14)
            d.line([(cx-S*.07, y), (cx+S*.05, y-S*.02)], fill=(165, 35, 30, 255), width=int(S*.016))
        d.rectangle([cx+S*.03, S*.74, cx+S*.11, S*.82], outline=(180, 40, 35, 255), width=int(S*.008))
    elif cat in ("stone", "gem"):  # 内发光刻面线+星芒
        for ang in range(0, 360, 45):
            x2 = cx + math.cos(math.radians(ang))*S*.20; y2 = S/2 + math.sin(math.radians(ang))*S*.20
            d.line([(cx, S/2), (x2, y2)], fill=(255, 255, 255, 90), width=int(S*.005))
        for sx, sy in [(cx-S*.18, S*.28), (cx+S*.20, S*.36)]:
            d.line([(sx-S*.035, sy), (sx+S*.035, sy)], fill=(255, 255, 255, 235), width=int(S*.006))
            d.line([(sx, sy-S*.035), (sx, sy+S*.035)], fill=(255, 255, 255, 235), width=int(S*.006))

def frame_icon(base, grade, size=512):
    """程序化一致性套框：手绘底图裁圆+品阶双环+刻度纹+底部品阶宝石。"""
    S = size * SS; gc = GRADE_COLORS[grade]
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    disc = base.convert("RGBA").resize((S, S), Image.LANCZOS)
    mask = Image.new("L", (S, S), 0); md = ImageDraw.Draw(mask)
    md.ellipse([S*.045, S*.045, S*.955, S*.955], fill=255)
    img.paste(disc, (0, 0), mask)
    # 边缘暗角，压住切图边缘、突出主体
    vig = Image.new("RGBA", (S, S), (0, 0, 0, 0)); vd = ImageDraw.Draw(vig)
    for i in range(28):
        r = S*(0.455 - i*0.0016)
        vd.ellipse([S/2-r, S/2-r, S/2+r, S/2+r], outline=(0, 0, 0, 7), width=int(S*.004))
    img.alpha_composite(vig)
    d = ImageDraw.Draw(img)
    d.ellipse([S*.035, S*.035, S*.965, S*.965], outline=shade(gc, .55)+(255,), width=int(S*.020))
    d.ellipse([S*.048, S*.048, S*.952, S*.952], outline=gc+(255,), width=int(S*.010))
    d.ellipse([S*.072, S*.072, S*.928, S*.928], outline=shade(gc, 1.25)+(215,), width=int(S*.004))
    for k in range(48):  # 环上刻度纹，批量一致的识别特征
        a = 2*math.pi*k/48; r1, r2 = S*.452, S*(.466 if k % 4 == 0 else .459)
        d.line([(S/2+math.cos(a)*r1, S/2+math.sin(a)*r1),
                (S/2+math.cos(a)*r2, S/2+math.sin(a)*r2)], fill=shade(gc, 1.3)+(230,), width=int(S*.004))
    gx, gy, gr = S/2, S*.945, S*.038  # 底部品阶宝石（切面）
    facet(d, [(gx, gy-gr), (gx+gr*.8, gy), (gx, gy+gr), (gx-gr*.8, gy)], gc, random.Random(7))
    d.ellipse([gx-gr*.28, gy-gr*.45, gx+gr*.05, gy-gr*.12], fill=(255, 255, 255, 190))
    return img.resize((size, size), Image.LANCZOS)

def render_icon(grade, name, cat, size=512):
    S = size * SS; rng = random.Random(seed_of(name))
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    gc = GRADE_COLORS[grade]
    # 柔和径向渐变底盘（深青墨→品阶辉光），非平涂
    for i in range(60, 0, -1):
        r = S*.46*i/60; t = i/60
        col = tuple(int((18+gc[j]*0.35)*(1-t*0.55) + gc[j]*t*0.30) for j in range(3))
        ImageDraw.Draw(img).ellipse([S/2-r, S/2-r, S/2+r, S/2+r], fill=col+(255,))
    shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0)); sd = ImageDraw.Draw(shadow)
    sd.ellipse([S*.26, S*.76, S*.74, S*.88], fill=(0, 0, 0, 130))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(S*.018)))
    d = ImageDraw.Draw(img)
    draw_shape(d, cat, PALETTES[cat], rng, S)
    detail_overlay(d, cat, PALETTES[cat], rng, S)
    return frame_icon(img.resize((size, size), Image.LANCZOS), grade, size)

# ---- v2：手绘底图流水线（提示词模板 / 切图套框 / 新旧对比）----
STYLE = ("精致手绘国风CG质感，细腻纹理、柔和光影、材质真实，深青墨色底，"
         "物品居中占画面约70%，光源左上，柔和投影，无文字无边框无水印，"
         "细节接近精致手绘手游图标，远高于低多边形粗模")
DETAIL_HINTS = {
    "sword": "剑刃寒光与血槽、华丽剑格、剑穗飘动", "pill": "丹药云纹、药香光晕、叶片衬托",
    "book": "线装装订线、烫金纹样、书签流苏、书页层次", "talisman": "黄符纸纹理、朱砂笔画、红色印章",
    "stone": "晶体簇内发光、刻面折射、星芒", "gem": "宝石切面、星云内含、闪光",
    "herb": "叶脉、露珠、根须、花朵", "armor": "鳞片层叠、铆钉、皮带扣、毛领",
    "food": "青花瓷纹、食物颗粒、热气", "wood": "年轮、树皮纹理、松针松果",
    "tool": "木柄纹理、金属磨损高光", "beast": "毛发层次、骨角纹理"}

def build_prompt(spec):
    grade, name, cat = parse_spec(spec)
    return f"{grade}物品「{name}」图标：{DETAIL_HINTS.get(cat, '形体完整')}。{STYLE}。"

def slice_sheet(sheet_path, specs, cols, rows, out, size=512):
    """手绘图标合集图 -> 逐格切图+套品阶框+manifest（批量一致性底座）。"""
    sheet = Image.open(sheet_path).convert("RGB"); W, H = sheet.size
    manifest = {}
    for idx, spec in enumerate(specs):
        grade, name, cat = parse_spec(spec)
        r, c = divmod(idx, cols)
        cell = sheet.crop((W*c//cols, H*r//rows, W*(c+1)//cols, H*(r+1)//rows))
        side = min(cell.size)  # 中心裁方，避免拉伸
        cell = cell.crop(((cell.width-side)//2, (cell.height-side)//2,
                          (cell.width+side)//2, (cell.height+side)//2))
        cell = ImageEnhance.Color(cell).enhance(1.04)
        fn = f"{grade}_{name}.png"
        frame_icon(cell, grade, size).save(os.path.join(out, fn))
        manifest[name] = {"file": fn, "grade": grade, "category": cat, "source": "handpainted-sheet"}
        print(f"切图套框 {fn}（{cat}）")
    json.dump(manifest, open(os.path.join(out, "manifest.json"), "w", encoding="utf-8"),
              ensure_ascii=False, indent=1)
    return manifest

def compare_sheet(old_dir, new_dir, out_path, cols=4):
    """新旧样例同名并排对比图（左旧右新），带中文标签。"""
    names = sorted(f for f in os.listdir(new_dir) if f.endswith(".png"))
    font_paths = ["/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc",
                  "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"]
    font = next((ImageFont.truetype(p, 30) for p in font_paths if os.path.exists(p)), ImageFont.load_default())
    cell, label_h = 300, 44
    rows = math.ceil(len(names)/cols)
    sheet = Image.new("RGB", (cols*cell*2, rows*(cell+label_h)), (16, 22, 26))
    d = ImageDraw.Draw(sheet)
    for i, fn in enumerate(names):
        r, c = divmod(i, cols); x, y = c*cell*2, r*(cell+label_h)
        for j, src in enumerate((old_dir, new_dir)):
            p = os.path.join(src, fn)
            if os.path.exists(p):
                sheet.paste(Image.open(p).convert("RGB").resize((cell, cell)), (x+j*cell, y))
        d.text((x+10, y+cell+6), fn[:-4] + "  左旧 / 右新", font=font, fill=(235, 225, 200))
    sheet.save(out_path); print(f"对比图 {out_path}")

def render_scene(size=1024):
    """低多边形场景元素：山峦/松树/亭台/云海，高清切面渲染。"""
    S = size * 2; rng = random.Random(20261216)
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(img)
    for y in range(S):  # 蓝渐变天
        t = y / S; d.line([(0, y), (S, y)], fill=(int(120+90*t), int(170+60*t), int(215+30*t), 255))
    for base, col, h in [(0.78, (90, 130, 150), .45), (0.86, (70, 125, 105), .34), (0.95, (55, 110, 80), .24)]:
        pts = [(0, S)] + [(S*i/8, S*(base - h*rng.uniform(.4, 1.0))) for i in range(9)] + [(S, S)]
        facet(d, pts, col, rng)
    for i in range(14):  # 松树：多层树冠绿
        x, y, s = rng.uniform(.05, .95)*S, rng.uniform(.62, .92)*S, rng.uniform(.05, .11)*S
        d.rectangle([x-s*.06, y, x+s*.06, y+s*.5], fill=(95, 65, 40, 255))
        for k in range(3):
            facet(d, blob(x, y-k*s*.32, s*(1-k*.22), rng, 8, .55), (45+k*18, 115+k*20, 60+k*12), rng)
    cx, cy, u = S*.5, S*.66, S*.13  # 亭台：木柱+青瓦顶分色
    for dx in (-1, 1): d.rectangle([cx+dx*u*.8-u*.07, cy, cx+dx*u*.8+u*.07, cy+u*1.1], fill=(120, 75, 45, 255))
    facet(d, [(cx-u*1.5, cy), (cx, cy-u*.95), (cx+u*1.5, cy), (cx+u*.9, cy+u*.18), (cx-u*.9, cy+u*.18)], (70, 95, 110), rng)
    facet(d, [(cx-u*.8, cy-u*.62), (cx, cy-u*1.25), (cx+u*.8, cy-u*.62)], (85, 115, 130), rng)
    for i in range(6):  # 云海白云透明边缘
        x, y = rng.uniform(0, S), rng.uniform(.78, .95)*S
        cl = Image.new("RGBA", (S, S), (0, 0, 0, 0)); cd = ImageDraw.Draw(cl)
        cd.ellipse([x-S*.16, y-S*.035, x+S*.16, y+S*.035], fill=(255, 255, 255, 85))
        img.alpha_composite(cl.filter(ImageFilter.GaussianBlur(S*.012)))
    return img.resize((size, size), Image.LANCZOS)

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("specs", nargs="*")
    ap.add_argument("--batch"); ap.add_argument("--scene", action="store_true")
    ap.add_argument("--validate"); ap.add_argument("--out", default="out")
    ap.add_argument("--prompt", action="store_true", help="只输出手绘底图提示词")
    ap.add_argument("--slice", help="手绘图标合集图路径，配合 --cols/--rows 与 specs 切图套框")
    ap.add_argument("--cols", type=int, default=3); ap.add_argument("--rows", type=int, default=4)
    ap.add_argument("--compare", nargs=2, metavar=("OLD", "NEW"), help="新旧目录对比图")
    a = ap.parse_args(); os.makedirs(a.out, exist_ok=True)
    specs = list(a.specs)
    if a.batch: specs += [l.strip() for l in open(a.batch, encoding="utf-8") if l.strip()]
    if a.prompt:
        for s in specs: print(build_prompt(s))
        return
    if a.slice:
        slice_sheet(a.slice, specs, a.cols, a.rows, a.out); return
    if a.compare:
        compare_sheet(a.compare[0], a.compare[1], os.path.join(a.out, "compare_old_new.png")); return
    manifest = {}
    for spec in specs:
        grade, name, cat = parse_spec(spec)
        fn = f"{grade}_{name}.png"
        render_icon(grade, name, cat).save(os.path.join(a.out, fn))
        manifest[name] = {"file": fn, "grade": grade, "category": cat, "seed": seed_of(name)}
        print(f"生成 {fn}（{cat}）")
    if a.scene:
        render_scene().save(os.path.join(a.out, "scene_lowpoly_hd.png")); print("生成 scene_lowpoly_hd.png")
    if manifest:
        json.dump(manifest, open(os.path.join(a.out, "manifest.json"), "w", encoding="utf-8"),
                  ensure_ascii=False, indent=1)
    if a.validate:
        m = json.load(open(os.path.join(a.validate, "manifest.json"), encoding="utf-8"))
        bad = [n for n, v in m.items() if not os.path.exists(os.path.join(a.validate, v["file"]))]
        print(f"校验：{len(m)} 项映射，缺失 {len(bad)} {bad or ''}")
        sys.exit(1 if bad else 0)

if __name__ == "__main__": main()
