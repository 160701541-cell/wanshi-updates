# 《万世》修仙 VFX v5.4 —— 变异灵根 · 雷

- 主题（单变量）：新增修仙通行的「变异灵根」体系首位成员——**雷灵根**（`?root=lei`，或底部第六个按钮「雷灵根」）
- 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ，release `7720960523433315271` finished
- 默认五行（金木水火土）与护体支线渲染不变：huo 与 v5.3 逐像素回比只差底部按钮行 bbox（desktop (430,779)-(1010,817)，mobile (24,742)-(366,776)，6 键排布微调），着色器输出一致。

## 设定口径
- 变异灵根（异灵根）：独立于五行之外、天生单一属性 → 「雷灵根 · 变异天灵根」，不参与双/三/四/五灵根组合；选中雷灵根时品阶行置灰禁用（config `variant: true` 强制 n=1, purity/absK=1, turb=0）。
- 色相：紫电（tint [0.58,0.40,1.0]，hot [0.86,0.80,1.0]），暗部偏蓝紫。

## 雷灵根专属形态（不是换色）
1. 光尘（form=5，VS_SPR/FS_SPR）：斜向拉丝 + 分帧瞬移跳动（floor(t*9+seed) 哈希换位）+ 高频爆闪；片元沿长度做值噪声锯齿折线断口。
2. 紫电雷弧（FS_BG，新 uniform `uVar`：0=无 1=雷；config root 字段 `varId:1`）：5 道自丹田迸出的锯齿电弧，一维值噪声（随机顶点线性连接）做折线中线 + 高频第二层分叉毛刺；每道弧按 `floor(t*5+k*1.37)` 分帧换方向/长度（扇面 -14°..195°，不朝正下方乱劈），亮帧全开、灭帧留余辉；贴身段隔衣透出 ×0.45，体外全亮。驱动 `(0.30+0.80*uAbs)*smoothstep(0.06,0.42,uAbs)*(0.35+0.75*uQi)*(0.80+0.20*breath)*(1+0.9*uPulseK.x*pk)` → 入定无弧、吸收越满电弧越旺、周天圆满随脉冲爆闪。
3. 既有气丝/光柱/内丹/呼吸脉冲自动取紫电调色板。

## UI
- 根栏新增第六键「雷灵根」（`.root.var` 紫边）；手机 `@media` 收紧（gap 4px / padding 6px）6 键一行放下；副标题「打坐引气 · 雷灵根 · 变异天灵根」；`?root=lei` 直达。

## 流水线
- vfx_pipeline.py 未改（sha 仍 `47baef34…`）；build 自动注入 6 roots / 5 tiers / 44 tune；`all --frames 14` 产出 `{jin,mu,shui,huo,tu,lei}_{desktop,mobile}.png` + 6 条 mp4 + report；追加 `seq_lei_*`/`sheet_seq_lei_*`、`pulse_lei_*`/`sheet_pulse_lei_*`、`stage_lei_*`/`sheet_stage_lei_*`；手工拼 `sheet_v54_{mobile,desktop}.png` 六灵根对照。
- 故障记录：`all` 内 publish 首次调 lark-cli 报 code 99991661（瞬态），约 1 分钟后手动 `lark-cli apps +deploy` 成功 → release `7720959133693414375` finished；加 abs 闸后再发一次 → `7720960523433315271` finished（最终在线版，已 curl 校验线上含 `smoothstep(0.06, 0.42, uAbs)` 与 `"key": "lei"`）。

## 哈希
- 模板 preview/qi-v4.html 77877 B `621d8cd514875640df56d5eb2fb94b1aa315d33062cd3299f2f192b08f5a1aba`
- config/vfx_roots.json 5908 B `f313e7d14ad5267cfb68a6f1a43933d5a552a58f8c8d064f95aa360ed2e2f86b`（6 roots / 5 tiers / 44 tune）
- tools/vfx_pipeline.py 22277 B `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`（未改）
- dist/qi-v4.html 79873 B `239b5313950d7965620d2a6619f32f1c93ef6ec9a186ade1ebbb548ad7856685`

## 诚实口径 / 未完成
- 仍是 WebGL2 样张，未落 Android/Filament、无真机验收；uVar 弧线为屏幕空间解析折线，接 Filament 建议改 3D 折线条带/mesh 以支持相机旋转。
- 变异灵根只做了雷；冰（晶粒/霜雾）、风（风刃/旋流）未做；雷灵根护体支线未单独拍阶段四联；命中破坏支线、移动端性能实测、事件驱动脉冲仍未做。
