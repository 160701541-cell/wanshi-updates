#!/usr/bin/env python3
"""程序化生成中国传统民居 GLB（策划真实比例）。
面宽9.6m 进深5.2m 檐高3.01m 脊高4.89m 门0.99x1.92m 窗0.78x0.97m
台基0.45m 出檐0.75m 屋顶坡度~30deg 举折凹曲 四角起翘。
输出 glTF 2.0 binary, PBR baseColor 材质, 无贴图依赖。"""
import json, struct, math, os, sys

MATS = {
 "plaster": ([0.93,0.90,0.84,1],0.0,0.9),   # 粉墙
 "tile":    ([0.36,0.39,0.42,1],0.0,0.85),  # 黛瓦
 "wood":    ([0.23,0.15,0.10,1],0.0,0.8),   # 木构
 "woodred": ([0.45,0.18,0.12,1],0.0,0.7),
 "stone":   ([0.55,0.56,0.55,1],0.0,0.95),  # 青石台基
 "brick":   ([0.42,0.44,0.46,1],0.0,0.95),  # 青砖墙脚
 "paper":   ([0.96,0.92,0.80,1],0.0,0.9),   # 槅扇纸面
 "ground":  ([0.62,0.60,0.52,1],0.0,1.0),
 "grass":   ([0.35,0.48,0.28,1],0.0,1.0),
 "trunk":   ([0.30,0.22,0.16,1],0.0,0.95),
 "leaf":    ([0.22,0.42,0.24,1],0.0,0.9),
}
meshes = {k: {"pos":[], "nor":[], "idx":[]} for k in MATS}

def quad(mat, a,b,c,d):
    m=meshes[mat]; base=len(m["pos"])//3
    # normal
    ux,uy,uz=b[0]-a[0],b[1]-a[1],b[2]-a[2]
    vx,vy,vz=d[0]-a[0],d[1]-a[1],d[2]-a[2]
    nx,ny,nz=uy*vz-uz*vy, uz*vx-ux*vz, ux*vy-uy*vx
    l=math.sqrt(nx*nx+ny*ny+nz*nz) or 1
    for p in (a,b,c,d):
        m["pos"]+=list(p); m["nor"]+=[nx/l,ny/l,nz/l]
    m["idx"]+=[base,base+1,base+2, base,base+2,base+3]

def box(mat,cx,cy,cz,sx,sy,sz):
    x0,x1=cx-sx/2,cx+sx/2; y0,y1=cy-sy/2,cy+sy/2; z0,z1=cz-sz/2,cz+sz/2
    quad(mat,(x0,y1,z1),(x1,y1,z1),(x1,y1,z0),(x0,y1,z0)) # top
    quad(mat,(x0,y0,z0),(x1,y0,z0),(x1,y0,z1),(x0,y0,z1)) # bottom
    quad(mat,(x0,y0,z1),(x1,y0,z1),(x1,y1,z1),(x0,y1,z1)) # front +z
    quad(mat,(x1,y0,z0),(x0,y0,z0),(x0,y1,z0),(x1,y1,z0)) # back
    quad(mat,(x1,y0,z1),(x1,y0,z0),(x1,y1,z0),(x1,y1,z1)) # right
    quad(mat,(x0,y0,z0),(x0,y0,z1),(x0,y1,z1),(x0,y1,z0)) # left

W,D=9.6,5.2; EAVE=3.01; RIDGE=4.89; BASE=0.45; OVER=0.75
# 地面院落
box("grass",0,-0.06,0,26,0.12,20)
box("ground",0,0.01,4.6,12,0.06,5.4)          # 院坝石板
box("ground",0,0.01,9.5,2.2,0.06,5.0)          # 门前路
# 台基+台阶
box("stone",0,BASE/2,0,W+0.8,BASE,D+1.6)
for i in range(3):
    box("stone",0,0.07+i*0.13,D/2+0.95-i*0.28,2.4,0.14,0.34)
# 墙体: 后墙/山墙/前墙(留门窗洞以分段拼)
wall_y=BASE+(EAVE-BASE)/2; wall_h=EAVE-BASE
box("brick",0,BASE+0.3,-D/2+0.12,W,0.6,0.24)
box("plaster",0,wall_y+0.3,-D/2+0.12,W,wall_h-0.6,0.24)      # 后墙
for sx in (-1,1):
    box("brick",sx*(W/2-0.12),BASE+0.3,0,0.24,0.6,D)
    box("plaster",sx*(W/2-0.12),wall_y+0.3,0,0.24,wall_h-0.6,D)  # 山墙
    # 山墙上部三角(歇山收分近似:阶梯)
    for i in range(4):
        zz=D/2-0.65-i*0.65
        box("plaster",sx*(W/2-0.12),EAVE+0.22+i*0.42,0,0.24,0.45,zz*2)
# 前墙分段: 门洞0.99宽居中, 窗洞0.78x0.97 x=+-2.9
fz=D/2-0.12
segs=[(-W/2,-3.29),(-2.51,-0.5),(0.5,2.51),(3.29,W/2)]
for a,b in segs:
    box("brick",(a+b)/2,BASE+0.3,fz,b-a,0.6,0.24)
    box("plaster",(a+b)/2,wall_y+0.3,fz,b-a,wall_h-0.6,0.24)
for wx in (-2.9,2.9):  # 窗上下墙
    box("brick",wx,BASE+0.3,fz,0.78,0.6,0.24)
    box("plaster",wx,BASE+0.75,fz,0.78,0.3,0.24)
    box("plaster",wx,2.62,fz,0.78,0.78,0.24)
box("plaster",0,BASE+1.92+ (EAVE-BASE-1.92)/2,fz,1.0,EAVE-BASE-1.92,0.24)  # 门楣上墙
# 柱廊: 前檐6柱+额枋
for i in range(6):
    x=-W/2+0.4+i*(W-0.8)/5
    box("wood",x,BASE+(EAVE-BASE)/2,D/2+0.55,0.22,EAVE-BASE,0.22)
    box("stone",x,BASE+0.09,D/2+0.55,0.4,0.18,0.4)
box("wood",0,EAVE-0.14,D/2+0.55,W+0.2,0.28,0.2)   # 额枋
box("wood",0,EAVE-0.14,-D/2-0.1,W+0.2,0.28,0.2)
# 门: 双扇槅扇门(上棂格下裙板)
for sx in (-1,1):
    cx=sx*0.25
    box("woodred",cx,BASE+0.48,fz,0.48,0.96,0.06)          # 裙板
    box("paper",cx,BASE+1.44,fz,0.48,0.96,0.04)            # 纸面
    for j in range(4):
        box("wood",cx-0.18+j*0.12,BASE+1.44,fz+0.03,0.03,0.96,0.03)
    for j in range(5):
        box("wood",cx,BASE+1.02+j*0.21,fz+0.03,0.48,0.03,0.03)
box("wood",0,BASE+1.95,fz+0.02,1.2,0.12,0.1)              # 门楣
# 窗: 支摘窗棂格
for wx in (-2.9,2.9):
    box("paper",wx,1.72,fz,0.78,0.97,0.04)
    for j in range(5):
        box("wood",wx-0.32+j*0.16,1.72,fz+0.03,0.03,0.97,0.03)
    for j in range(5):
        box("wood",wx,1.32+j*0.2,fz+0.03,0.78,0.03,0.03)
    box("wood",wx,2.24,fz+0.02,0.9,0.08,0.08)
    box("wood",wx,1.2,fz+0.02,0.9,0.08,0.08)
# 屋顶: 举折凹曲四段 + 四角起翘 + 瓦垄
def roof_slope(sign):
    # sign=+1 前坡(z+), -1 后坡; 举折: 近脊陡近檐缓
    pts=[(0.0,RIDGE),(0.85,RIDGE-0.62),(1.7,RIDGE-1.08),(2.55,RIDGE-1.42),(D/2+OVER,EAVE)]
    NX=14
    for i in range(len(pts)-1):
        z0,y0=pts[i]; z1,y1=pts[i+1]
        for j in range(NX):
            xa=-W/2-OVER + (W+2*OVER)*j/NX
            xb=-W/2-OVER + (W+2*OVER)*(j+1)/NX
            def lift(x,z):
                edge=max(0.0,(abs(x)-(W/2-0.6))/ (OVER+0.6))
                return 0.34*edge*edge*(z/(D/2+OVER))
            a=(xa,y0+lift(xa,z0),sign*z0); b=(xb,y0+lift(xb,z0),sign*z0)
            c=(xb,y1+lift(xb,z1),sign*z1); d=(xa,y1+lift(xa,z1),sign*z1)
            if sign>0: quad("tile",a,b,c,d)
            else: quad("tile",b,a,d,c)
            # 檐下阴影板(椽子层)
            if i==len(pts)-2:
                a2=(xa,y0+lift(xa,z0)-0.09,sign*z0); b2=(xb,y0+lift(xb,z0)-0.09,sign*z0)
                c2=(xb,y1+lift(xb,z1)-0.09,sign*z1); d2=(xa,y1+lift(xa,z1)-0.09,sign*z1)
                if sign>0: quad("wood",d2,c2,b2,a2)
                else: quad("wood",c2,d2,a2,b2)
roof_slope(1); roof_slope(-1)
# 瓦垄竖线(近似凸垄)
for i in range(25):
    x=-W/2-OVER+0.2+i*(W+2*OVER-0.4)/24
    box("tile",x,(RIDGE+EAVE)/2+0.03,0,0.07,0.07,D+2*OVER-0.5)
# 正脊+垂脊+吻兽
box("tile",0,RIDGE+0.14,0,W+0.5,0.28,0.42)
for sx in (-1,1):
    box("tile",sx*(W/2+0.28),RIDGE+0.34,0,0.34,0.68,0.5)   # 吻兽
    for sz in (-1,1):  # 垂脊
        box("tile",sx*(W/2+0.35),(RIDGE+EAVE)/2+0.25,sz*(D/4+0.3),0.24,0.24,D/2+0.6)
# 烟囱/院墙/影壁/树
box("brick",3.4,RIDGE-0.4,-1.2,0.5,1.3,0.5)
for sx in (-1,1):
    box("plaster",sx*6.2,0.85,4.6,0.24,1.7,7.0)
    box("tile",sx*6.2,1.78,4.6,0.44,0.16,7.2)
box("plaster",0,1.05,7.6,3.2,2.1,0.28)   # 影壁
box("tile",0,2.2,7.6,3.6,0.2,0.6)
def tree(x,z,s=1.0):
    box("trunk",x,0.9*s,z,0.28*s,1.8*s,0.28*s)
    box("trunk",x+0.4*s,1.9*s,z,0.16*s,1.0*s,0.16*s)
    box("trunk",x-0.4*s,2.0*s,z+0.2*s,0.16*s,1.1*s,0.16*s)
    for dx,dy,dz,r in [(0,3.0,0,1.5),(0.9,2.5,0.3,1.0),(-0.9,2.6,-0.2,1.05),(0.2,3.7,-0.3,1.0)]:
        box("leaf",x+dx*s,dy*s,z+dz*s,r*1.5*s,r*1.1*s,r*1.5*s)
tree(-7.6,2.5,1.15); tree(7.8,-1.5,0.95); tree(-8.4,-3.5,0.8)
# 人物比例参照(1.7m村民简模, 站院坝)
box("woodred",2.2,0.95,5.6,0.42,1.1,0.26)
box("paper",2.2,1.62,5.6,0.26,0.3,0.26)
box("wood",2.2,1.82,5.6,0.34,0.12,0.34)

# ---- 写 GLB ----
out=sys.argv[1] if len(sys.argv)>1 else "house.glb"
bin_data=bytearray(); views=[]; accessors=[]; gltf_meshes=[]; materials=[]
for name,(col,metal,rough) in MATS.items():
    materials.append({"name":name,"pbrMetallicRoughness":{"baseColorFactor":col,"metallicFactor":metal,"roughnessFactor":rough},"doubleSided":True})
for mi,(name,m) in enumerate(meshes.items()):
    if not m["idx"]: continue
    prim={}
    for key,typ,comp in [("pos","VEC3",5126),("nor","VEC3",5126),("idx","SCALAR",5125)]:
        data=m[key]
        fmt="<"+("f"*len(data) if comp==5126 else "I"*len(data))
        raw=struct.pack(fmt,*data)
        while len(bin_data)%4: bin_data+=b"\x00"
        views.append({"buffer":0,"byteOffset":len(bin_data),"byteLength":len(raw)})
        bin_data+=raw
        acc={"bufferView":len(views)-1,"componentType":comp,"count":len(data)//(3 if typ=="VEC3" else 1),"type":typ}
        if key=="pos":
            xs=data[0::3];ys=data[1::3];zs=data[2::3]
            acc["min"]=[min(xs),min(ys),min(zs)];acc["max"]=[max(xs),max(ys),max(zs)]
        accessors.append(acc)
        prim[key]=len(accessors)-1
    gltf_meshes.append({"name":name,"primitives":[{"attributes":{"POSITION":prim["pos"],"NORMAL":prim["nor"]},"indices":prim["idx"],"material":mi}]})
gltf={"asset":{"version":"2.0","generator":"wanshi-procedural-house"},
 "scene":0,"scenes":[{"nodes":list(range(len(gltf_meshes)))}],
 "nodes":[{"mesh":i,"name":gltf_meshes[i]["name"]} for i in range(len(gltf_meshes))],
 "meshes":gltf_meshes,"materials":materials,"accessors":accessors,"bufferViews":views,
 "buffers":[{"byteLength":len(bin_data)}]}
js=json.dumps(gltf).encode()
while len(js)%4: js+=b" "
while len(bin_data)%4: bin_data+=b"\x00"
glb=b"glTF"+struct.pack("<II",2,12+8+len(js)+8+len(bin_data))
glb+=struct.pack("<I",len(js))+b"JSON"+js
glb+=struct.pack("<I",len(bin_data))+b"BIN\x00"+bytes(bin_data)
os.makedirs(os.path.dirname(os.path.abspath(out)),exist_ok=True)
open(out,"wb").write(glb)
tris=sum(len(m["idx"])//3 for m in meshes.values())
print(f"GLB {out} {len(glb)} bytes tris={tris} meshes={len(gltf_meshes)}")
