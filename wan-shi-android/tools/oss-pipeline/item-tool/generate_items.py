#!/usr/bin/env python3
"""万世物品生产工具: 参数表驱动 + 种子批量生成 + 磨损度(wear 0..1)系统。
wear = clamp(0.42*min(age/30,1) + 0.34*use_freq + 0.24*(1-wealth) + seed_jitter)
用法:
  python3 generate_items.py --seed 7 --out ~/workspace/your_files/item-tool
  python3 generate_items.py --seed 7 --count 3 --age 18 --wealth 0.2 --out outdir
每件出近看样本图(标注尺寸/材质/用途/wear), 另出新旧对比图与磨损梯度图。
只本地生成, 不推送。"""
import argparse, hashlib, json, math, os, random
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
PARAMS = json.load(open(os.path.join(HERE, "item_params.json"), encoding="utf-8"))
MAT_NAME = {"bamboo":"竹材","cloth_garment":"衣料布","goods_mixed":"货品","wood_plank":"木板","wood_beam":"梁柱木",
 "paper_sign":"招牌纸","iron":"铁件","pottery":"陶器","lantern":"灯笼纸","water":"河水","stone_foundation":"条石",
 "brick_blue":"青砖","thatch":"茅草","plaster_white":"白灰泥","tile_roof":"青瓦","paper_window":"窗纸"}
SERIF="/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"
SANS="/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
def F(p,s): return ImageFont.truetype(p,s)

def clamp(v,a=0,b=1): return max(a,min(b,v))
def compute_wear(age_years, wealth, use_freq, seed, item_id):
    j = (int(hashlib.md5(f"{seed}:{item_id}".encode()).hexdigest()[:6],16)%1000)/1000*0.10-0.05
    return round(clamp(0.42*min(age_years/30,1)+0.34*use_freq+0.24*(1-wealth)+j),3)
def wear_band(w):
    return "新" if w<0.2 else "半旧" if w<0.45 else "旧" if w<0.7 else "破败"
def sh(c,f): return tuple(max(0,min(255,int(x*f))) for x in c[:3])+(255,)
def mix(a,b,t): return tuple(int(a[i]*(1-t)+b[i]*t) for i in range(3))+(255,)

WOOD=(146,102,62,255); WOOD_D=(105,70,40,255); WOOD_L=(184,140,92,255)
BAMBOO=(196,164,96,255); BAMBOO_D=(158,126,66,255)
IRON=(74,76,82,255); IRON_L=(128,132,140,255)
CERAMIC=(96,128,124,255); CERAMIC_L=(150,182,172,255)
PAPER=(240,228,198,255); RED=(172,44,36,255)

class Ctx:
    def __init__(self,rng,wear):
        self.img=Image.new("RGBA",(1000,1000),(0,0,0,0)); self.d=ImageDraw.Draw(self.img)
        self.rng=rng; self.wear=wear
    def poly(self,pts,fill,outline=None,w=2): self.d.polygon(pts,fill=fill); 
    def line(self,pts,fill,w=3): self.d.line(pts,fill=fill,width=w,joint="curve")
    def ell(self,box,fill,outline=None,w=2): self.d.ellipse(box,fill=fill,outline=outline,width=w)
    def rrect(self,box,r,fill,outline=None,w=2): self.d.rounded_rectangle(box,r,fill=fill,outline=outline,width=w)
    def rect(self,box,fill,outline=None,w=2): self.d.rectangle(box,fill=fill,outline=outline,width=w)
    def text(self,xy,s,font,fill=(40,30,20,255),anchor="mm"): self.d.text(xy,s,font=font,fill=fill,anchor=anchor)
    def grain(self,box,base,dark,n=26,horiz=True):
        x0,y0,x1,y1=box
        for i in range(n):
            t=self.rng.random()
            if horiz:
                y=y0+t*(y1-y0); pts=[(x0+ (x1-x0)*k/8, y+math.sin(k*1.7+t*9)*2.2) for k in range(9)]
            else:
                x=x0+t*(x1-x0); pts=[(x+math.sin(k*1.7+t*9)*2.2, y0+(y1-y0)*k/8) for k in range(9)]
            self.line(pts,sh(dark,self.rng.uniform(.8,1.15)),max(1,int(self.rng.uniform(1,2.6))))
    def speckle(self,box,n,cols,r=(1,3)):
        x0,y0,x1,y1=box
        for _ in range(n):
            x,y=self.rng.uniform(x0,x1),self.rng.uniform(y0,y1); rr=self.rng.uniform(*r)
            self.ell([x-rr,y-rr,x+rr,y+rr],self.rng.choice(cols))

def wood_box(c,box,base=WOOD,vertical=False):
    c.rrect(box,6,base,sh(base,.55),3); c.grain(box,base,sh(base,.62),30,horiz=not vertical)
    x0,y0,x1,y1=box; c.line([(x0+4,y0+5),(x1-4,y0+5)],sh(base,1.28),3)

def shadow(d,cx,cy,rx,ry=34):
    s=Image.new("RGBA",(1000,1000),(0,0,0,0)); sd=ImageDraw.Draw(s)
    sd.ellipse([cx-rx,cy-ry,cx+rx,cy+ry],fill=(60,45,30,110))
    return s.filter(ImageFilter.GaussianBlur(18))

# ---------- 各物品近看绘制(坐标系1000x1000, 地面y≈780) ----------
def draw_steamer(c):
    cx=470
    for i in range(3):
        yb=740-i*105; yt=yb-105
        c.ell([cx-240,yb-34,cx+240,yb+34],BAMBOO_D)                      # 底沿
        c.rect([cx-240,yt+40,cx+240,yb],BAMBOO)
        for k in range(9):  # 竹篾横编
            y=yt+48+k*11; c.line([(cx-238,y),(cx+238,y)],sh(BAMBOO,.72 if k%2 else 1.12),4)
        for k in range(17): # 竖篾
            x=cx-232+k*29; c.line([(x,yt+42),(x,yb-2)],sh(BAMBOO,.8),3)
        c.ell([cx-240,yt+6,cx+240,yt+74],sh(BAMBOO,1.14),BAMBOO_D,4)   # 上沿
        c.ell([cx-205,yt+16,cx+205,yt+64],(238,230,205,255))             # 笼屉布
    # 顶层炊饼(盖斜靠旁)
    for (x,y) in [(360,452),(455,438),(550,452),(405,478),(500,478),(455,466),(600,482)]:
        c.ell([x-52,y-30,x+52,y+34],(244,232,205,255),(205,180,140,255),3)
        c.ell([x-34,y-38,x+34,y+6],(252,244,222,255))
        for a in range(5):
            ang=a/5*6.28; c.line([(x,y-16),(x+math.cos(ang)*26,y-16+math.sin(ang)*12)],(214,190,150,255),3)
    # 蒸汽
    for i,x in enumerate([400,480,560]):
        pts=[(x+math.sin(k/3+i)*16,410-k*16) for k in range(9)]
        c.line(pts,(255,255,255,150),9)
    # 笼盖斜靠右侧
    c.ell([640,560,880,760],BAMBOO,BAMBOO_D,5)
    for r in range(20,120,22): c.ell([760-r,660-r*.82,760+r,660+r*.82],None,sh(BAMBOO,.7),4)
    c.ell([738,632,782,676],None,WOOD_D,7)

def draw_medicine(c):
    wood_box(c,[170,210,830,780],sh(WOOD,.92))
    c.rect([150,185,850,222],WOOD_D); c.grain([150,185,850,222],WOOD_D,sh(WOOD_D,.6),12)
    herbs=["当归","黄芪","甘草","白术","茯苓","川芎","熟地","党参","枸杞","菊花","陈皮","半夏","柴胡","白芍","丹参","麦冬","五味","山药","泽泻","牡丹","桃仁","红花","牛膝","杜仲","续断","骨碎","补骨","淫羊","巴戟","肉苁","锁阳","菟丝","沙苑","益智","远志"]
    idx=0
    for row in range(5):
        for col in range(7):
            x0=190+col*90; y0=240+row*104; open_=(row==1 and col==4)
            dy=26 if open_ else 0
            if open_: c.rect([x0,y0,x0+80,y0+92],(58,40,26,255))
            wood_box(c,[x0,y0+dy,x0+80,y0+92+dy],sh(WOOD,1.02))
            c.rrect([x0+15,y0+12+dy,x0+65,y0+62+dy],3,PAPER,(150,120,80,255),2)
            c.text((x0+40,y0+37+dy),herbs[idx],F(SERIF,20)); idx+=1
            c.ell([x0+30,y0+68+dy,x0+50,y0+86+dy],None,(120,90,40,255),4)  # 铜拉环
    # 拉开抽屉里的药材
    c.speckle([565,370,635,400],60,[(150,110,60,255),(110,80,40,255),(180,140,80,255)],(2,5))
    c.rect([180,780,240,815],WOOD_D); c.rect([760,780,820,815],WOOD_D)

def draw_anvil(c):
    # 木墩
    c.rect([250,560,500,790],WOOD_D); c.grain([250,560,500,790],WOOD_D,sh(WOOD_D,.6),34,horiz=False)
    c.ell([250,520,500,600],WOOD_L,WOOD_D,4)
    for r in range(18,120,20): c.ell([375-r,560-r*.32,375+r,560+r*.32],None,sh(WOOD,.72),3)
    # 铁砧: 砧面+砧角+腰+底座
    c.poly([(255,470),(560,470),(640,505),(560,530),(255,530)],IRON)          # 砧角向右
    c.rect([255,455,565,485],IRON_L); c.line([(260,462),(560,462)],(205,210,218,255),5)
    c.poly([(320,530),(500,530),(460,600),(360,600)],sh(IRON,.85))
    c.rect([300,595,520,630],IRON)
    c.rect([520,478,548,506],(30,30,34,255))                                   # 方孔
    c.speckle([260,460,630,625],90,[(160,90,45,255),(120,64,34,255)],(1,4))   # 锈点基底
    # 铁锤搭砧上
    c.line([(330,430),(500,380)],WOOD_L,16); c.rrect([485,345,575,395],8,IRON,sh(IRON,.5),3)
    c.line([(495,355),(565,355)],IRON_L,5)
    # 风箱
    wood_box(c,[620,470,905,780],sh(WOOD,.95))
    for k in range(5): c.line([(628,520+k*52),(897,520+k*52)],sh(WOOD,.6),4)
    c.ell([700,545,825,700],None,WOOD_D,8); c.ell([735,580,790,665],sh(WOOD,.7))
    c.line([(905,600),(965,600)],WOOD_D,14); c.ell([950,578,982,622],WOOD_L,WOOD_D,3)  # 拉杆把手
    c.poly([(620,600),(565,625),(620,650)],IRON)                               # 出风口
    c.speckle([640,490,890,770],50,[sh(WOOD,.7),sh(WOOD,1.15)],(1,3))

def draw_table(c):
    # 后椅
    wood_box(c,[620,300,800,560],sh(WOOD,.9)); wood_box(c,[600,540,820,585],WOOD)
    for x in (615,775): c.rect([x,585,x+26,790],WOOD_D)
    # 桌面透视
    c.poly([(170,470),(700,430),(790,540),(250,590)],WOOD_L)
    c.poly([(250,590),(790,540),(790,575),(250,625)],WOOD)
    c.poly([(170,470),(250,590),(250,625),(170,505)],sh(WOOD,.8))
    for i in range(6):
        t=i/5; c.line([(170+80*t,470+120*t),(700+90*t,430+110*t)],sh(WOOD,.66),3)
    c.grain([220,450,760,580],WOOD_L,sh(WOOD,.7),18)
    for (x,y) in [(270,625),(720,575),(200,505)]:
        c.rect([x,y,x+34,795],WOOD_D); c.grain([x,y,x+34,795],WOOD_D,sh(WOOD_D,.6),8,horiz=False)
    c.rect([270,720,754,748],sh(WOOD,.85))                                     # 横枨
    # 前椅
    wood_box(c,[330,600,520,660],WOOD)
    for x in (345,478): c.rect([x,660,x+24,800],WOOD_D)
    c.rect([345,740,502,762],sh(WOOD,.85))
    # 桌面碗筷酒壶
    c.ell([430,468,530,512],CERAMIC_L,CERAMIC,3); c.ell([445,472,515,500],(246,240,220,255))
    c.line([(520,470),(590,440)],WOOD_D,5); c.line([(528,482),(598,452)],WOOD_D,5)
    c.ell([600,440,665,510],CERAMIC,sh(CERAMIC,.6),3); c.rect([622,420,643,448],CERAMIC)

def draw_bowl(c):
    # 托盘
    c.ell([150,640,850,790],WOOD_D); c.ell([175,625,825,765],WOOD_L)
    c.grain([200,645,800,745],WOOD_L,sh(WOOD,.68),20)
    # 茶壶
    c.ell([330,360,640,660],CERAMIC,sh(CERAMIC,.55),4)
    c.ell([370,390,520,520],mix(CERAMIC,(255,255,255,255),.28))                # 高光
    c.poly([(620,470),(740,410),(745,445),(635,540)],CERAMIC)                  # 壶嘴
    c.ell([300,440,380,590],None,sh(CERAMIC,.6),16)                            # 把手
    c.ell([415,330,555,395],sh(CERAMIC,1.12),sh(CERAMIC,.55),3)                # 盖
    c.ell([468,300,502,340],sh(CERAMIC,.7))
    for i in range(7):                                                         # 青花纹
        x=380+i*36; c.ell([x,540,x+26,575],None,(52,84,120,255),4)
    c.line([(350,600),(620,600)],(52,84,120,255),5)
    # 碗
    for (cx,cy,s) in [(240,650,1.0),(760,665,.85)]:
        c.poly([(cx-95*s,cy),(cx+95*s,cy),(cx+55*s,cy+78*s),(cx-55*s,cy+78*s)],(242,238,226,255))
        c.ell([cx-95*s,cy-26*s,cx+95*s,cy+26*s],(250,247,238,255),(52,84,120,255),4)
        c.ell([cx-78*s,cy-18*s,cx+78*s,cy+18*s],(214,226,214,255))
        c.rect([cx-42*s,cy+78*s,cx+42*s,cy+94*s],(230,224,208,255),(150,140,120,255),2)
        for i in range(5):
            x=cx-70*s+i*34*s; c.ell([x,cy+34*s,x+20*s,cy+58*s],None,(52,84,120,255),3)
    # 茶盏+蒸汽
    c.ell([610,610,700,665],(242,238,226,255),(52,84,120,255),3)
    c.ell([622,612,688,640],(168,120,60,255))
    pts=[(655+math.sin(k/2.5)*12,600-k*15) for k in range(8)]; c.line(pts,(255,255,255,140),7)

def draw_lantern(c):
    cx=500
    c.line([(cx,90),(cx,205)],(90,60,40,255),6)
    c.rect([cx-70,200,cx+70,238],WOOD_D); c.rect([cx-70,640,cx+70,678],WOOD_D)
    # 灯体鼓形
    pts=[]
    for k in range(25):
        t=k/24; y=238+t*402; r=95+150*math.sin(math.pi*t)**0.8; pts.append((cx-r,y))
    pts2=[(2*cx-x,y) for x,y in reversed(pts)]
    c.poly(pts+pts2,mix(RED,(255,170,80,255),.18))
    for i in range(-7,8):  # 纵篾
        off=i/7; line=[]
        for k in range(25):
            t=k/24; y=238+t*402; r=(95+150*math.sin(math.pi*t)**0.8)*off
            line.append((cx+r,y))
        c.line(line,sh(RED,.62),3)
    for t in (0.18,0.38,0.5,0.62,0.82):
        y=238+t*402; r=95+150*math.sin(math.pi*t)**0.8
        c.line([(cx-r,y),(cx+r,y)],sh(RED,.78),2)
    c.ell([cx-120,330,cx+120,560],(255,190,90,90))                             # 内光
    c.text((cx,445),"福",F(SERIF,150),(255,220,130,255))
    c.line([(cx,678),(cx,725)],RED,6)
    for i in range(-6,7): c.line([(cx+i*4,725),(cx+i*9,815)],(200,60,45,255),4) # 流苏
    c.ell([cx-16,700,cx+16,732],(200,160,60,255))

def draw_cloth(c):
    cols=[(88,110,150,255),(150,60,54,255),(96,130,92,255),(196,164,92,255),(120,86,140,255),(210,200,180,255)]
    # 货架
    wood_box(c,[150,700,860,745],WOOD_D)
    for x in (175,800): c.rect([x,745,x+30,815],WOOD_D)
    # 布匹卷堆叠
    pos=[(300,640),(500,640),(700,640),(400,545),(600,545),(500,450)]
    for (x,y),col in zip(pos,cols):
        c.rrect([x-150,y-42,x+150,y+42],40,col,sh(col,.55),3)
        for k in range(6): c.line([(x-140,y-30+k*12),(x+140,y-30+k*12)],sh(col,.82 if k%2 else 1.14),3)
        c.ell([x+108,y-42,x+152,y+42],sh(col,1.18),sh(col,.55),3)              # 卷端
        for r in (8,15,22):
            c.ell([x+130-r,y-r*.9,x+130+r,y+r*.9],None,sh(col,.62),3)
        c.rrect([x-28,y-8,x+28,y+34],3,PAPER,(150,120,80,255),2)
        c.text((x,y+13),"每匹",F(SANS,19))
    # 垂落布幅
    c.poly([(180,300),(360,285),(375,640),(195,655)],cols[0])
    for i in range(7):
        x=200+i*24; pts=[(x+math.sin(k/4+i)*7,295+k*36) for k in range(11)]
        c.line(pts,sh(cols[0],.72 if i%2 else 1.18),5)
    for i in range(9): c.ell([215+(i%3)*48,350+(i//3)*95,245+(i%3)*48,380+(i//3)*95],None,(220,225,235,200),3)

def draw_farm(c):
    # 锄头斜靠
    c.line([(300,800),(560,210)],WOOD_L,20); c.line([(300,800),(560,210)],sh(WOOD,.7),5)
    c.poly([(520,180),(700,230),(660,320),(500,265)],IRON)
    c.line([(535,205),(675,248)],IRON_L,6); c.speckle([(520,190,690,310)][0],40,[(150,85,42,255)],(1,4))
    # 镰刀
    pts=[(720+math.cos(a)*150,430+math.sin(a)*150) for a in [x/20 for x in range(-8,22)]]
    c.line(pts,IRON_L,17); c.line(pts,sh(IRON,.6),4)
    for a in [x/20 for x in range(-6,20,2)]:                                   # 锯齿
        x,y=720+math.cos(a)*150,430+math.sin(a)*150
        c.line([(x,y),(x+math.cos(a)*16,y+math.sin(a)*16)],IRON,4)
    c.line([(720+math.cos(-.4)*150,430+math.sin(-.4)*150),(800,620)],WOOD_D,24)
    # 犁铧
    c.poly([(180,700),(430,640),(460,730),(230,790)],IRON)
    c.line([(200,705),(440,650)],IRON_L,7)
    c.line([(430,640),(620,760)],WOOD_D,18); c.line([(620,760),(700,700)],WOOD_D,14)
    # 箩筐
    c.poly([(600,640),(820,640),(780,800),(640,800)],BAMBOO)
    for k in range(7):
        y=655+k*21; c.line([(605+k*4,y),(815-k*4,y)],sh(BAMBOO,.7),4)
    for k in range(9):
        x=620+k*23; c.line([(x,642),(x-14,798)],sh(BAMBOO,.82),3)
    c.ell([600,615,820,665],sh(BAMBOO,1.1),BAMBOO_D,5)
    c.speckle([635,625,790,655],36,[(190,160,90,255),(150,120,60,255)],(3,7))  # 谷物

def draw_jar(c):
    cx=500
    pts=[]
    for k in range(31):
        t=k/30; y=300+t*480; r=62+150*math.sin(math.pi*min(1,t*1.12))**0.75*(1-.18*t)
        pts.append((cx-r,y))
    c.poly(pts+[(2*cx-x,y) for x,y in reversed(pts)],(122,84,58,255))
    c.ell([cx-150,360,cx-30,650],mix((122,84,58,255),(255,230,200,255),.22))
    for t in (0.22,0.38,0.55,0.72,0.86):
        y=300+t*480; r=62+150*math.sin(math.pi*min(1,t*1.12))**0.75*(1-.18*t)
        c.line([(cx-r+6,y),(cx+r-6,y)],(92,60,40,255),5)
    c.speckle([cx-190,330,cx+190,760],260,[(100,66,44,255),(146,104,72,255),(84,54,36,255)],(1,3))
    c.ell([cx-215,420,cx-150,505],None,(92,60,40,255),15)                      # 双耳
    c.ell([cx+150,420,cx+215,505],None,(92,60,40,255),15)
    c.ell([cx-78,262,cx+78,322],(150,110,76,255),(92,60,40,255),4)             # 封泥
    c.poly([(cx-95,300),(cx+95,300),(cx+70,365),(cx-70,365)],RED)              # 红布
    for i in range(6): c.line([(cx-80+i*32,305),(cx-62+i*28,360)],sh(RED,.65),4)
    c.rrect([cx-62,470,cx+62,640],4,(196,52,40,255),(140,34,26,255),3)         # 酒字贴
    c.text((cx,555),"酒",F(SERIF,105),(30,22,18,255))

def draw_vat(c):
    cx=480
    pts=[]
    for k in range(26):
        t=k/25; y=330+t*450; r=245-55*t+18*math.sin(t*3.1); pts.append((cx-r,y))
    c.poly(pts+[(2*cx-x,y) for x,y in reversed(pts)],(66,62,58,255))
    c.ell([cx-200,400,cx-60,700],mix((66,62,58,255),(255,255,255,255),.16))
    for t in (0.3,0.52,0.74):
        y=330+t*450; r=245-55*t; c.line([(cx-r+8,y),(cx+r-8,y)],(44,42,40,255),6)
    c.speckle([cx-220,360,cx+220,760],200,[(88,84,78,255),(48,46,44,255)],(1,3))
    c.ell([cx-250,272,cx+250,388],(88,84,78,255),(40,38,36,255),5)             # 口沿
    c.ell([cx-222,288,cx+222,372],(72,110,116,255))                            # 水面
    for r in (30,62,98,140): c.ell([cx-r,330-r*.22,cx+r,330+r*.22],None,(170,205,205,190),3)
    c.ell([cx-150,300,cx-40,330],(200,228,228,160))
    # 木盖半掩斜靠
    c.ell([640,520,900,790],WOOD,WOOD_D,5)
    for i in range(5): c.line([(665,565+i*48),(878,545+i*48)],sh(WOOD,.62),4)
    c.grain([660,540,885,770],WOOD,sh(WOOD,.66),22)
    c.ell([745,625,800,675],None,WOOD_D,8)
    # 水瓢挂沿
    c.ell([205,350,300,430],BAMBOO,BAMBOO_D,4); c.ell([218,360,287,408],(72,110,116,255))
    c.line([(292,365),(360,320)],BAMBOO_D,10)

def draw_mill(c):
    cx=500
    for x in (300,660): c.rect([x,600,x+42,800],WOOD_D)
    c.rect([285,585,715,628],WOOD); c.grain([285,585,715,628],WOOD,sh(WOOD,.62),12)
    c.ell([240,500,760,640],(140,138,132,255),(96,94,90,255),4)                # 下盘
    c.rect([240,565,760,640],(122,120,114,255))
    c.ell([255,380,745,525],(158,156,148,255),(100,98,94,255),4)               # 上盘
    c.rect([255,450,745,525],(140,138,130,255))
    c.ell([255,380,745,525],(166,164,155,255),(100,98,94,255),4)
    for i in range(28):                                                        # 齿槽放射纹
        a=i/28*6.283; c.line([(cx+math.cos(a)*55,452+math.sin(a)*17),
                               (cx+math.cos(a)*232,452+math.sin(a)*66)],(112,110,104,255),4)
    c.ell([cx-42,428,cx+42,478],(70,66,60,255))                                # 磨眼
    c.speckle([cx-38,432,cx+38,472],40,[(214,186,120,255)],(2,4))              # 麦粒
    c.speckle([270,395,730,515],220,[(132,130,124,255),(182,180,170,255)],(1,3))
    c.line([(700,430),(880,560)],WOOD_L,20); c.ell([862,540,902,585],WOOD_D)   # 推杆
    c.poly([(330,800),(470,800),(400,715)],(244,238,224,255))                  # 面粉堆
    c.speckle([345,740,455,795],50,[(255,252,244,255),(226,218,200,255)],(1,3))

def draw_counter(c):
    # 货架
    wood_box(c,[180,190,830,700],sh(WOOD,.88))
    goods_cols=[(150,60,54,255),(88,110,150,255),(196,164,92,255),(96,130,92,255),(210,200,180,255),(120,86,140,255)]
    for shelf in range(3):
        yb=350+shelf*165
        c.rect([195,yb,815,yb+18],WOOD_D)
        for i in range(6):
            x=240+i*98; col=goods_cols[(i+shelf)%6]
            if (i+shelf)%2:
                c.ell([x-30,yb-92,x+30,yb],col,sh(col,.55),3); c.rect([x-11,yb-112,x+11,yb-88],col)
                c.rrect([x-16,yb-58,x+16,yb-24],3,PAPER)
            else:
                c.rrect([x-34,yb-78,x+34,yb],8,col,sh(col,.55),3)
                c.line([(x-34,yb-40),(x+34,yb-40)],sh(col,.6),4)
                c.ell([x-10,yb-92,x+10,yb-72],sh(col,.7))
    # 柜台
    c.poly([(140,640),(700,610),(790,690),(220,725)],WOOD_L)
    c.poly([(220,725),(790,690),(790,815),(220,815)],WOOD)
    c.poly([(140,640),(220,725),(220,815),(140,730)],sh(WOOD,.78))
    c.grain([230,700,780,805],WOOD,sh(WOOD,.62),24)
    for i in range(4): c.rrect([260+i*130,735,370+i*130,800],4,None,sh(WOOD,.55),4)
    # 算盘+账本
    c.rrect([430,600,620,655],5,WOOD_D)
    for i in range(9):
        x=452+i*20; c.line([(x,606),(x,649)],(60,40,24,255),3)
        c.ell([x-8,612,x+8,628],(40,30,22,255)); c.ell([x-8,630,x+8,646],(40,30,22,255))
    c.poly([(250,625),(390,612),(400,652),(260,665)],PAPER)
    for i in range(4): c.line([(272,630+i*8),(382,619+i*8)],(90,80,70,255),2)

def draw_crate(c):
    c.poly([(220,380),(680,330),(800,440),(330,500)],WOOD_L)                   # 顶面
    c.poly([(330,500),(800,440),(800,780),(330,800)],WOOD)                     # 正面
    c.poly([(220,380),(330,500),(330,800),(220,700)],sh(WOOD,.78))             # 侧面
    for i in range(4):
        y=520+i*70; c.line([(332,y),(798,y-18)],sh(WOOD,.58),5)
        c.line([(222,430+i*68),(328,545+i*65)],sh(WOOD,.5),5)
    c.grain([340,500,790,790],WOOD,sh(WOOD,.64),30)
    for (x,y) in [(330,500),(800,440),(330,800),(800,780)]:                    # 铁角包边
        c.rrect([x-26,y-26,x+26,y+26],4,IRON,sh(IRON,.5),3)
        c.ell([x-5,y-5,x+5,y+5],IRON_L)
    c.line([(330,500),(800,440)],IRON,10); c.line([(330,800),(800,780)],IRON,10)
    c.rrect([520,520,585,760],4,(214,196,160,255),(160,130,90,255),3)          # 封条
    for i,ch in enumerate("封存勿动"): c.text((552,565+i*52),ch,F(SERIF,34),(150,40,30,255))
    c.ell([640,560,705,625],None,(120,90,40,255),8)                            # 铜扣环
    c.speckle([240,360,790,790],80,[sh(WOOD,.66),sh(WOOD,1.16)],(1,3))

def draw_stove(c):
    # 烟囱
    c.poly([(640,470),(800,470),(770,190),(670,190)],(96,98,104,255))
    for i in range(6):
        y=225+i*42; c.line([(668-i*2,y),(772+i*4,y)],(66,68,74,255),4)
    # 灶体青砖
    c.rrect([180,470,820,800],10,(104,106,112,255),(66,68,74,255),4)
    for row in range(7):
        y=500+row*44; c.line([(185,y),(815,y)],(70,72,78,255),4)
        for col in range(6):
            x=240+col*100+(50 if row%2 else 0); c.line([(x,y-42),(x,y)],(70,72,78,255),4)
    c.speckle([190,480,810,790],240,[(88,90,96,255),(124,126,132,255)],(1,3))
    c.poly([(160,470),(840,470),(800,515),(200,515)],(150,144,134,255))        # 灶面
    # 铁锅
    c.ell([300,360,700,520],IRON,sh(IRON,.45),5)
    c.ell([325,375,675,495],(52,54,60,255))
    c.ell([345,388,655,478],(196,140,80,255))                                  # 汤面
    c.speckle([370,400,630,465],70,[(120,160,90,255),(230,180,110,255),(180,90,60,255)],(3,8))
    c.ell([270,415,330,465],None,IRON,12); c.ell([670,415,730,465],None,IRON,12)
    for i,x in enumerate([420,500,580]):
        pts=[(x+math.sin(k/3+i)*14,355-k*15) for k in range(8)]; c.line(pts,(255,255,255,145),8)
    # 灶口火
    c.poly([(390,800),(390,650),(500,590),(610,650),(610,800)],(38,28,24,255))
    for (x,h,col) in [(450,120,(230,110,40,255)),(500,165,(245,160,50,255)),(550,115,(230,110,40,255))]:
        c.poly([(x-38,790),(x,790-h),(x+38,790)],col)
        c.poly([(x-18,790),(x,790-h*.55),(x+18,790)],(255,220,130,255))
    for i in range(4): c.line([(415+i*12,795),(545-i*8,748)],WOOD_D,13)        # 柴
    c.speckle([410,700,590,795],40,[(255,190,80,255)],(1,4))

def draw_building(c):
    w=c.wear; rng=c.rng
    # 墙体白灰泥
    c.rect([170,300,830,760],(232,224,204,255),(170,158,136,255),3)
    c.speckle([175,305,825,755],500,[(220,210,188,255),(242,236,220,255)],(1,3))
    # 风化剥落: 面积随wear^1.5, 露青砖/夯土
    n=int(w**1.5*26)
    for _ in range(n):
        r=rng.uniform(28,80)*(0.5+w); x,y=rng.uniform(195+r,805-r),rng.uniform(330+r*.7,740-r*.7)
        pts=[(x+math.cos(a)*r*rng.uniform(.55,1.15),y+math.sin(a)*r*.72*rng.uniform(.55,1.15))
              for a in [i/9*6.283 for i in range(9)]]
        c.poly(pts,(150,116,84,255) if rng.random()<.45 else (104,106,112,255))
        for yy in range(int(y-r*.6),int(y+r*.6),20):                           # 露砖砖缝
            c.line([(x-r*.8,yy),(x+r*.8,yy)],(70,66,62,160),3)
        c.line(pts+[pts[0]],(176,160,132,255),4)                               # 剥落翘边
    # 雨痕+裂缝
    for _ in range(int(w*14)):
        x=rng.uniform(200,800); c.line([(x,315),(x+rng.uniform(-8,8),315+rng.uniform(60,260)*w)],(150,140,118,130),5)
    for _ in range(int(w*7)):
        x,y=rng.uniform(220,780),rng.uniform(340,520); pts=[(x,y)]
        for k in range(6): x+=rng.uniform(-22,22); y+=rng.uniform(24,52); pts.append((x,y))
        c.line(pts,(96,86,70,255),3)
    # 木窗+窗纸
    wood_box(c,[390,400,640,680],WOOD_D)
    c.rect([412,422,618,658],PAPER)
    for i in range(4): c.line([(412+i*52,422),(412+i*52,658)],WOOD_D,7)
    for i in range(4): c.line([(412,422+i*59),(618,422+i*59)],WOOD_D,7)
    if w>0.45:  # 窗纸破洞
        for _ in range(int(w*5)):
            x,y=rng.uniform(430,600),rng.uniform(440,640)
            c.poly([(x,y),(x+26,y+8),(x+10,y+30)],(70,58,44,255))
    c.rect([375,680,655,705],WOOD_D)                                           # 窗台
    # 屋檐青瓦
    c.poly([(120,310),(880,310),(800,175),(200,175)],(86,92,100,255))
    for i in range(19):                                                        # 瓦垄
        x=150+i*38; c.line([(x,305),(x+38,182)],(58,64,72,255),9)
        c.line([(x+7,305),(x+45,182)],(122,130,140,255),4)
    for t in (0.35,0.65):
        y=310-t*132; c.line([(140+t*55,y),(860-t*55,y)],(62,68,76,200),4)
    missing=int(w*9)                                                           # 缺瓦露椽/泥背
    for _ in range(missing):
        x,y=rng.uniform(220,780),rng.uniform(200,295)
        c.poly([(x,y),(x+52,y-6),(x+58,y+30),(x+6,y+36)],(146,118,86,255))
        c.line([(x+8,y+4),(x+50,y+28)],WOOD_D,5)
    if w>0.3: c.speckle([150,190,850,305],int(w*160),[(92,122,72,255),(70,100,58,255)],(2,6))  # 苔
    c.rect([130,300,870,322],WOOD_D)                                           # 檐枋
    # 条石台基
    c.rect([155,760,845,825],(128,126,120,255),(88,86,82,255),3)
    for i in range(5): c.line([(290+i*135,762),(290+i*135,823)],(88,86,82,255),4)
    if w>0.25: c.speckle([160,785,840,822],int(w*220),[(84,116,66,255),(60,92,52,255)],(2,6))

DRAW={"steamer_buns":draw_steamer,"medicine_cabinet":draw_medicine,"anvil_bellows":draw_anvil,
 "table_chairs":draw_table,"bowl_teapot":draw_bowl,"lantern":draw_lantern,"cloth_bolts":draw_cloth,
 "farm_tools":draw_farm,"wine_jar":draw_jar,"water_vat":draw_vat,"millstone":draw_mill,
 "counter_shelf":draw_counter,"crate":draw_crate,"stove_pot":draw_stove,"building_wall":draw_building}

# ---------- 磨损叠加(按材质) ----------
def apply_wear(layer, item, wear, rng):
    if wear<=0.02: return layer
    mats={p["material"] for p in item["parts"]}
    alpha=layer.split()[3]
    # 褪色灰化
    grey=Image.new("RGBA",layer.size,(148,138,124,255))
    faded=Image.blend(layer.convert("RGB"),grey.convert("RGB"),wear*0.34).convert("RGBA")
    faded.putalpha(alpha); layer=faded
    ov=Image.new("RGBA",layer.size,(0,0,0,0)); d=ImageDraw.Draw(ov)
    pts=[(x,y) for y in range(120,860,6) for x in range(100,920,6) if alpha.getpixel((x,y))>40]
    if not pts: return layer
    def rp(): return rng.choice(pts)
    # 划痕(通用)
    for _ in range(int(wear*70)):
        x,y=rp(); a=rng.uniform(0,6.28); L=rng.uniform(14,90)*(.4+wear)
        col=(235,225,205,int(90+wear*110)) if rng.random()<.55 else (52,42,32,int(80+wear*110))
        d.line([(x,y),(x+math.cos(a)*L,y+math.sin(a)*L)],fill=col,width=rng.randint(1,3))
    # 裂纹
    for _ in range(int(wear*9)):
        x,y=rp(); line=[(x,y)]
        for k in range(5): x+=rng.uniform(-26,26); y+=rng.uniform(8,34); line.append((x,y))
        d.line(line,fill=(48,38,28,int(120+wear*120)),width=2)
    # 锈蚀(铁件)
    if "iron" in mats:
        for _ in range(int(wear*150)):
            x,y=rp(); r=rng.uniform(2,9)*(0.5+wear)
            d.ellipse([x-r,y-r*.7,x+r,y+r*.7],fill=rng.choice(
                [(166,92,44,int(120+wear*120)),(128,66,32,int(120+wear*120)),(196,120,58,int(100+wear*100))]))
    # 霉点/苔藓(竹/石/砖/灰泥)
    if mats & {"bamboo","stone_foundation","brick_blue","plaster_white","tile_roof"}:
        for _ in range(int(wear*110)):
            x,y=rp(); r=rng.uniform(2,7)
            d.ellipse([x-r,y-r,x+r,y+r],fill=rng.choice(
                [(86,116,66,int(70+wear*110)),(64,92,54,int(70+wear*110)),(104,96,70,int(60+wear*90))]))
    # 污渍水渍
    for _ in range(int(wear*36)):
        x,y=rp(); r=rng.uniform(10,46)*(.4+wear)
        d.ellipse([x-r,y-r*.6,x+r,y+r*.6],fill=(88,72,52,int(28+wear*70)))
    # 布补丁
    if mats & {"cloth_garment","cloth_awning"} and wear>0.35:
        for _ in range(int(wear*5)):
            x,y=rp(); w2,h2=rng.uniform(34,70),rng.uniform(28,54)
            d.rectangle([x,y,x+w2,y+h2],fill=rng.choice([(150,140,120,220),(120,110,96,220),(170,150,120,220)]),
                        outline=(70,58,44,255),width=2)
            for t in range(0,int(w2),9):
                d.line([(x+t,y),(x+t,y+7)],fill=(60,48,36,255),width=2)
                d.line([(x+t,y+h2-7),(x+t,y+h2)],fill=(60,48,36,255),width=2)
    # 纸黄变撕裂
    if mats & {"paper_sign","paper_window","lantern"}:
        for _ in range(int(wear*26)):
            x,y=rp(); r=rng.uniform(6,26)
            d.ellipse([x-r,y-r,x+r,y+r],fill=(196,164,96,int(40+wear*90)))
    ov.putalpha(Image.composite(ov.split()[3],Image.new("L",layer.size,0),alpha))
    layer=Image.alpha_composite(layer,ov)
    # 缺口磕碰: 沿轮廓边缘擦除小块
    if wear>0.18:
        er=ImageDraw.Draw(layer)
        edge=[(x,y) for (x,y) in pts if alpha.getpixel((min(999,x+14),y))<40 or alpha.getpixel((max(0,x-14),y))<40
              or alpha.getpixel((x,min(999,y+14)))<40]
        for _ in range(int(wear*26)):
            if not edge: break
            x,y=rng.choice(edge); r=rng.uniform(5,20)*(.4+wear)
            er.polygon([(x+r*math.cos(a),y+r*math.sin(a)) for a in [i/6*6.283 for i in range(6)]],
                       fill=(0,0,0,0))
    return layer

def background():
    img=Image.new("RGBA",(1000,1000),(243,236,220,255)); d=ImageDraw.Draw(img)
    for y in range(1000):
        t=y/1000; d.line([(0,y),(1000,y)],fill=mix((248,242,228,255),(226,212,186,255),t))
    d.rectangle([0,790,1000,1000],fill=(216,200,170,255))
    for i in range(9): d.line([(0,800+i*24),(1000,800+i*24)],fill=(198,180,148,255),width=2)
    return img

def render(item, seed=7, wear=0.15, annotate=True):
    rng=random.Random(f"{seed}:{item['id']}:{wear:.2f}")
    img=background(); d=ImageDraw.Draw(img)
    img.alpha_composite(shadow(d,500,800,330))
    c=Ctx(rng,wear); DRAW[item["id"]](c)
    layer=apply_wear(c.img,item,wear,rng)
    img.alpha_composite(layer)
    if annotate:
        d=ImageDraw.Draw(img)
        d.rounded_rectangle([36,30,964,128],14,fill=(52,40,28,235))
        d.text((64,79),item["name"],font=F(SERIF,46),fill=(250,242,224,255),anchor="lm")
        badge=f"wear {wear:.2f} · {wear_band(wear)}"
        d.rounded_rectangle([700,52,936,106],10,fill=(172,60,40,255) if wear>=.45 else (96,130,92,255))
        d.text((818,79),badge,font=F(SANS,27),fill=(255,255,255,255),anchor="mm")
        W,D,H=item["size_m"]; mats="、".join(dict.fromkeys(MAT_NAME.get(p["material"],p["material"]) for p in item["parts"]))
        d.rounded_rectangle([36,842,964,968],14,fill=(255,251,240,242),outline=(150,128,96,255),width=2)
        d.text((60,878),f"尺寸 {W:.2f}×{D:.2f}×{H:.2f} m(宽×深×高)   材质 {mats}",font=F(SANS,29),fill=(52,40,28,255),anchor="lm")
        d.text((60,922),f"用途[{item['use_class']}] {item['use']}",font=F(SANS,27),fill=(92,72,50,255),anchor="lm")
        # 尺寸标注线
        d.line([(250,828),(750,828)],fill=(120,84,50,255),width=3)
        for x in (250,750): d.line([(x,818),(x,838)],fill=(120,84,50,255),width=3)
        d.text((500,812),f"宽 {W:.2f}m",font=F(SANS,24),fill=(120,84,50,255),anchor="mm")
    return img.convert("RGB")

def comparison(items, seed, fname, title):
    """新(wear0.05) vs 旧(wear0.85) 对比, 每行一件"""
    rows=len(items); W,H=1560,170+rows*520
    img=Image.new("RGB",(W,H),(243,236,220)); d=ImageDraw.Draw(img)
    d.text((W//2,62),title,font=F(SERIF,52),fill=(52,40,28),anchor="mm")
    d.text((400,128),"新 · wear 0.05",font=F(SANS,34),fill=(96,130,92),anchor="mm")
    d.text((1160,128),"旧 · wear 0.85(划痕/锈蚀/缺口/剥落)",font=F(SANS,34),fill=(172,60,40),anchor="mm")
    for i,it in enumerate(items):
        y=170+i*520
        for j,w in enumerate([0.05,0.85]):
            pic=render(it,seed=seed,wear=w,annotate=False).resize((500,500))
            x=150+j*760; img.paste(pic,(x,y))
            d.rectangle([x,y,x+500,y+500],outline=(150,128,96),width=3)
        d.text((W//2,y+250),it["name"],font=F(SERIF,36),fill=(52,40,28),anchor="mm")
    img.save(fname); return fname

def gradient(item, seed, fname):
    wears=[0.0,0.25,0.5,0.75,1.0]; W,H=2600,760
    img=Image.new("RGB",(W,H),(243,236,220)); d=ImageDraw.Draw(img)
    d.text((W//2,58),f"{item['name']} 磨损梯度 wear 0 → 1",font=F(SERIF,50),fill=(52,40,28),anchor="mm")
    for i,w in enumerate(wears):
        pic=render(item,seed=seed,wear=w,annotate=False).resize((480,480))
        x=60+i*505; img.paste(pic,(x,130)); d.rectangle([x,130,x+480,610],outline=(150,128,96),width=3)
        d.text((x+240,665),f"wear {w:.2f} · {wear_band(w)}",font=F(SANS,36),fill=(52,40,28),anchor="mm")
    img.save(fname); return fname

def main():
    ap=argparse.ArgumentParser(); ap.add_argument("--seed",type=int,default=7)
    ap.add_argument("--count",type=int,default=1); ap.add_argument("--age",type=float,default=4)
    ap.add_argument("--wealth",type=float,default=0.45); ap.add_argument("--out",default="out")
    a=ap.parse_args(); os.makedirs(a.out,exist_ok=True)
    manifest={"seed":a.seed,"age_years":a.age,"wealth":a.wealth,"variants":[]}
    for v in range(a.count):
        seed=a.seed+v
        for it in PARAMS["items"]:
            wear=compute_wear(a.age,a.wealth,it["wear_profile"]["use_freq"],seed,it["id"])
            fn=os.path.join(a.out,f"{it['id']}_s{seed}_w{wear:.2f}.png")
            render(it,seed=seed,wear=wear).save(fn)
            manifest["variants"].append({"item":it["id"],"name":it["name"],"seed":seed,"wear":wear,
                "band":wear_band(wear),"size_m":it["size_m"],"file":os.path.basename(fn)})
            print(fn,"wear",wear)
    by={i["id"]:i for i in PARAMS["items"]}
    comparison([by[k] for k in ["anvil_bellows","medicine_cabinet","lantern","cloth_bolts"]],a.seed,
               os.path.join(a.out,"wear_compare_items.png"),"物品新旧对比(磨损系统)")
    comparison([by[k] for k in ["building_wall","stove_pot","crate","steamer_buns"]],a.seed,
               os.path.join(a.out,"wear_compare_building.png"),"建筑风化剥落 + 物品新旧对比")
    gradient(by["building_wall"],a.seed,os.path.join(a.out,"wear_gradient_building.png"))
    gradient(by["anvil_bellows"],a.seed,os.path.join(a.out,"wear_gradient_anvil.png"))
    json.dump(manifest,open(os.path.join(a.out,"manifest.json"),"w",encoding="utf-8"),ensure_ascii=False,indent=1)
    print("manifest variants",len(manifest["variants"]))

if __name__=="__main__": main()
