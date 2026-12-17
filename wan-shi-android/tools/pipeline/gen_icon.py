from PIL import Image, ImageDraw, ImageFont
import math, os
BASE=os.path.expanduser("~/workspace/canglan-world-work/wan-shi-android/app/src/main/res")
S=1024
FONT="/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"
# background: deep dai-teal radial-ish gradient + subtle mountains
def bg():
    im=Image.new("RGB",(S,S),(16,42,46)); d=ImageDraw.Draw(im,"RGBA")
    for y in range(S):
        t=y/S; c=(int(14+10*t),int(44+14*t),int(50+10*t)); d.line([(0,y),(S,y)],fill=c)
    # distant mountain silhouettes bottom
    for off,col in [(760,(22,66,66,160)),(840,(12,36,40,200))]:
        pts=[(0,S),(0,off+90),(180,off-40),(360,off+60),(540,off-70),(720,off+50),(900,off-30),(S,off+70),(S,S)]
        d.polygon(pts,fill=col)
    return im
def fg():
    im=Image.new("RGBA",(S,S),(0,0,0,0)); d=ImageDraw.Draw(im)
    cx=cy=S//2
    # gold double ring (safe zone ~ center 66%)
    d.ellipse([cx-300,cy-300,cx+300,cy+300],outline=(201,162,75,255),width=14)
    d.ellipse([cx-272,cy-272,cx+272,cy+272],outline=(201,162,75,140),width=4)
    # qingluan feather arcs top
    for i in range(5):
        a=math.radians(-115+i*14); r=238
        x1,y1=cx+math.cos(a)*r,cy+math.sin(a)*r
        x2,y2=cx+math.cos(a)*(r+46),cy+math.sin(a)*(r+46)
        d.line([(x1,y1),(x2,y2)],fill=(94,196,178,255),width=10)
    # 万世 vertical? horizontal two chars
    f=ImageFont.truetype(FONT,235)
    txt="万世"; box=d.textbbox((0,0),txt,font=f); w,h=box[2]-box[0],box[3]-box[1]
    d.text((cx-w/2-box[0],cy-h/2-box[1]-10),txt,font=f,fill=(232,205,140,255),stroke_width=3,stroke_fill=(90,64,20,255))
    # vermilion seal
    d.rounded_rectangle([cx+128,cy+132,cx+196,cy+200],radius=12,fill=(178,48,38,255))
    f2=ImageFont.truetype(FONT,48); d.text((cx+138,cy+140),"世",font=f2,fill=(245,235,214,255))
    return im
B,F=bg(),fg()
legacy=B.convert("RGBA"); legacy.alpha_composite(F)
# preview
os.makedirs(os.path.expanduser("~/workspace/your_files/qa"),exist_ok=True)
legacy.resize((512,512)).save(os.path.expanduser("~/workspace/your_files/qa/wanshi-icon-preview.png"))
dens={"mdpi":1,"hdpi":1.5,"xhdpi":2,"xxhdpi":3,"xxxhdpi":4}
for name,k in dens.items():
    d=os.path.join(BASE,f"mipmap-{name}"); os.makedirs(d,exist_ok=True)
    legacy.resize((int(48*k),int(48*k)),Image.LANCZOS).save(f"{d}/ic_launcher.png")
    # round: circular mask
    sz=int(48*k); r=legacy.resize((sz,sz),Image.LANCZOS); mask=Image.new("L",(sz,sz),0)
    ImageDraw.Draw(mask).ellipse([0,0,sz,sz],fill=255); r.putalpha(mask); r.save(f"{d}/ic_launcher_round.png")
    B.resize((int(108*k),int(108*k)),Image.LANCZOS).save(f"{d}/ic_launcher_background.png")
    F.resize((int(108*k),int(108*k)),Image.LANCZOS).save(f"{d}/ic_launcher_foreground.png")
ad=os.path.join(BASE,"mipmap-anydpi-v26"); os.makedirs(ad,exist_ok=True)
# 注意：adaptive 必须指向 res/drawable/*.xml 矢量版；PNG 二进制进不了连接器推送，
# 云端仓库无 PNG 时 @mipmap/ic_launcher_foreground 会让 AAPT 构建失败（2026-12-17 实锤）。
xml='''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
'''
open(f"{ad}/ic_launcher.xml","w").write(xml)
open(f"{ad}/ic_launcher_round.xml","w").write(xml)
print("done")
