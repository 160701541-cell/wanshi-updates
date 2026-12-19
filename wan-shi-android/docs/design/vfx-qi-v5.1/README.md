# 灵气入体 VFX v5.1：中脉光柱「气贯百会」

日期：2026-12-19 ｜ 制作：豆包 ｜ 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720913218717223868`）

## 改动（本轮只动一个主题：丹田→百会的中脉光柱）
在 FS_BG 的丹田内光之后新增一层半透明光气柱：
1. **柱体**：从丹田竖直上行 `beamLen`（0.80 身高比，头顶以上还探出约 0.2 身高），下宽上窄收尖；中心亮芯 `exp(-bx²·3.4)` + 宽外晕 `exp(-bx²·0.70)×0.42`，避免读成等宽灯管。
2. **隔衣透光**：体内段按人物蒙版 × 衣纹亮度透出（`through = mix(0.66, 0.95+0.55·smoothstep(lum), mask)`），面部皮肤区（by 0.235–0.46）再压 58% 防把五官照白；越过头顶后按空气半透明光气渐淡（env 0.60）。
3. **上行气珠**：`(0.5+0.5·sin(by·36−t·4.4+bx·2.2))^6` 亮粒沿柱身上移；**体积光束细丝**：两根沿柱身上下轻摆的窄光丝（`uBeamFil`），让柱身有“缕”的走向而非一团雾。
4. **驱动量**：`bk = beamK·(0.06+1.04·uAbs)·(0.72+0.28·breath)·(0.24+0.80·uQi)·(1+0.75·pulseFlashK·pk)`——入定阶段（absMin≈0.06）几乎看不到光柱，吸收阶段才立起来，周天圆满脉冲时随闪光一起爆亮；五行/灵根色统一取 `mix(uTint,uHot,0.5)`。
5. 新 uniform `uBeam(vec4: K/W/Len/StrandK)` + `uBeamFil`；新 tune 键 5 个（共 35）：`beamK 1.0 / beamW 0.055 / beamLen 0.80 / beamStrandK 0.7 / beamFilK 0.55`。

## 迭代与验证
- 第一版 K=1.0/W=0.05/Len=0.58 几乎看不出 → 加长到 0.80 探出头顶、提高亮度、补面部遮光区 → 加细丝层；`sweep --knob tune.beamK --values 0.75,1.0,1.35` 对比后取 1.0。
- 把 abs 系数从 `0.28+0.84·abs` 改为 `0.06+1.04·abs`，入定帧不再提前亮柱，阶段逻辑清晰。
- 产物：五灵根手机五联 https://aka.doubaocdn.com/s/z6RGEDASiu ｜ 桌面五联 https://aka.doubaocdn.com/s/WIaeKJYFSc ｜ 火灵根阶段四联 https://aka.doubaocdn.com/s/swqCPCzvvE ｜ 脉冲四联 https://aka.doubaocdn.com/s/QGsNkLnw5D
- 全量重跑：shot 10 张、5 条 14 帧 mp4、stages(huo)/combos(huo)/seq(huo,jin)/pulse(huo) 全部重拍；无 pageerror、#err 为空。
- 校验：模板 `9bff3314…8f22`｜config `39bdf470…73bf`｜pipeline `565d83bb…285d`（未改）｜dist `02273e35…a24c`。
- 备份：`preview/.bak_v50.html`、`config/.bak_v50_roots.json`、`tools/.bak_v50_pipeline.py`。

## 诚实口径 / 待办
- 仍为 WebGL2 样张，未落 Android/Filament，无真机验收（昨日真机图里的实机特效是青鸾的 16 帧序列帧公告板，与本样张不是同一套）。
- 光柱目前是无实体几何的解析体积光（单 pass 内计算），转入 Filament 时建议做成朝向相机的半透明条带 mesh + 同公式，避免真实场景中穿过建筑穿帮。
- 未完成：变异灵根（雷/冰/风）、护体/外放/命中支线、移动端性能实测、引擎事件驱动脉冲。
