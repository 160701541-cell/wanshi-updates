# v4.7 管线配置化 v2：调参全部进 config，模板不再写死数值

## 背景
用户质问「为啥一直是你调而不是管线流水线」。核查：本轮新增的品阶/浊度/吸收/热扰动旋钮被写死在模板 JS 里。已全部迁出。

## 结构（config/vfx_roots.json）
- `roots`：五行参数（未变）
- `tiers`：5 个品阶 `{n, short, label, sub, w[], purity, absK, turb}`（天/真/伪灵根）
- `tune`：15 个旋钮 —— `gateP/gateQ`（纯度→丝数）、`waneK`（品阶→丝宽）、`turbAmp`（浊度→乱抖）、`pullK`（吸收→收束）、`absFloor/absSpan`（吸收系数→有效吸收）、`rayTurb`、`satP/satQ`、`hazeA/B/C/D/hazeK`（热扰动）

## 管线
- `build`：把 roots / tiers / tune 全部注入 `dist/qi-v4.html`（模板只保留 `@inject:tiers` / `@inject:tune` 占位行，缺失会直接报错）
- 新子命令 `sweep`：`python3 tools/vfx_pipeline.py sweep --knob tune.satP --values 0.6,0.76,0.95 --roots huo --tier 5 --view mobile` → 改 config 路径 → build → 截图 → 拼图 → 自动恢复 config 并重建；knob 支持任意路径 `tune.*` / `tiers.4.absK` / `roots.3.spK`
- 回归验证：迁移后单灵根 huo 桌面截图与迁移前逐像素对比 maxdiff=0；sweep 前后 config 与 dist sha256 一致。

## 校验值（迁移后）
- 模板 `preview/qi-v4.html` `8daa1174…c3f7`
- 流水线 `tools/vfx_pipeline.py` `9dfebecf…70a6`
- 配置 `config/vfx_roots.json` `6231b438…cc4`
- 产物 `dist/qi-v4.html` `5e9fa81a…42b4`

调参固定流程：`sweep` 扫值看图 → 把选中的值写回 `config/vfx_roots.json` → `build && shot` 复核 → `video/publish/report`。
