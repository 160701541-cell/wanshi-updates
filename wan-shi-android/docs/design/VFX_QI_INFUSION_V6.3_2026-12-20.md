# 《万世》修仙灵气特效 WebGL2 样张部署文档（v6.3，2026-12-20）

> 本文件是部署文档 v6.x 续篇；历史沿革见同目录 `VFX_QI_INFUSION_V6.2_2026-12-20.md`、`VFX_QI_INFUSION_V6.1_2026-12-20.md`、`VFX_QI_INFUSION_V5_2026-12-19.md` 与 `VFX_QI_INFUSION_V4_2026-12-18.md`（正文至 v6.2，v6.3 追加见本文件）。

## 线上入口

- 样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （app_id `app_17m7ed11fbx`）
- 当前 release：`7721311028017368294`（v6.3，status `finished`）；产物 `dist/qi-v4.html` 153048 B，sha256 `4db45713ba4a1f44093c1fde13dd747001a22eda467e59f3fcd96ec91c31ac14`。
- 模式入口：默认 = 引气入体（自动时间线最前 2.8s「起手→落座→入定」前奏；`?abs=1` 定帧不触发）；`?mode=aura` / 右上按钮 = 护体灵光；`?mode=hit` / 右上按钮 = 灵击命中；`?root=jin|mu|shui|huo|tu|lei|bing|feng`、`?tier=1..5`。

## 版本要点（v5.4 → v6.3）

| 版本 | 主题 |
|---|---|
| v5.4–5.6 | 变异三灵根 雷/冰/风 |
| v5.7 | 护体灵光 × 变异 |
| v5.8 | 护体灵光 × 五行 |
| v5.9 | 护体 × 外放 · 五行本命爆发 |
| v6.0 | 护体 × 外放 · 变异本命爆发 |
| v6.1 | 灵击命中 `?mode=hit`（蓄势→飞射→命中→余波） |
| v6.2 | 默认引气支线「起手落座」前奏（2.8s，气帘擦除式换姿、叠影修正） |
| v6.3 | 灵击命中「受击石碑崩裂碎石」物理破坏层：16 块崩裂碎石自受击点崩出→重力抛物线→落台静止残留余波帧，断口初带灵根炽光后冷却回冷石；新 tune `hitDebrisK`；`hitseq` 四联改五联（+`hit` 帧）；顺带修复贴地气环长期旋转成竖条的旧 bug（改 ±8° 缓慢摆动） |

## 本轮改动摘要（v6.3）

- 模板 `preview/qi-v4.html`：新 uniform `uHit3`（x=`age` 命中后秒数、y=`hitDebrisK`；FS 声明 / `Ubg` 列表 / JS `gl.uniform4f` 三处同步）；JS `hitAge=-1.0`，命中后 `hitAge=(pu-y0)*cyc`。FS_BG 在 `if(hitM>0.5)` 裂纹块之后新增 16 块碎石循环：位置 `IMP + vec2((h1-.5)*tSz.x*.46,(h2-.5)*tSz.y*.86-.01)`；速度 80% 向前右喷 `(0.20+0.44*h4,(h3-.5)*1.10+0.16)`、20% 背面溅向施法者；重力 `1.05+0.25*h6`，落地 `tf` 后静止；尺寸 `chH*(0.0105+0.0185*h4²)*(0.82+0.36*h5)*mix(1.0,1.8,mS3)`（手机 ×1.8）；旋转 `(h2-.5)*5+spin*ta`；五平面凸多边形 SDF（内负外正）；冷石 `mix(uTint,vec3(.31,.35,.43),.94)*(.07+.66*lit3*facet3)` + 分面 `facet3` + 视差明暗 `lit3=clamp(0.44+0.56*dot(fn3,(-0.55,0.84)))`；断口热光 `hot3=exp(-age3*4.2)`；`col=mix(col,rock3,bd3*vis3)`；可见窗 `vis3=smoothstep(0,0.035,age)*(1-smoothstep(3.06,3.42,age))*uHit3.y`。颜色初版偏粉白像水晶（实测像素 max 246,222,228），改 94% 冷灰蓝+压低高光+减 rim 后与碑基融合。
- 旧 bug 修复：贴地气环 `float ra = t * 0.10;` → `float ra = 0.14 * sin(t * 0.24);`（±8° 缓慢摆动）。原式在 t≈15s 后把扁椭圆转成竖条，命中竖屏 after（t=17.28）人物缩小时露出橙色尾巴（v6.2 基准图 `/tmp/bak_v62_shots/hit_huo_hit_mobile.png` 可见）；独立探针确认来源为 BG 地环而非丝带/光尘/虚斑。
- 配置 `config/vfx_roots.json`：tune 52→53（+`hitDebrisK: 1.0`）；8 roots / 5 tiers 未动。
- 流水线 `tools/vfx_pipeline.py`：`hitseq` 五联 `us=[fly_a-(fly_a-td)*.08, fly_a+hf*.55, y0+pd*.045, y0+pd*.22, 1-(1-y0)*.20]`、`labels=["charge","fly","impact","hit","after"]`（huo 实际 t=12.54/13.95/14.53/15.03/17.28）；修命中竖屏黑屏（`goto` 后 1400→2600ms、每帧 950/650→1100ms；`hitvideo` 1300→2200ms、45→55ms）；`hitseq` docstring 与 `report` 表头同步为「五联」。

## 源码与还原（全量入仓）

- v6.3 模板/配置/流水线/README：`wan-shi-android/docs/design/vfx-qi-v6.3/`
- 源码分片：`payload/qi-v4.html.xz.b64.part01..10`（5801×9 + 913 B）、`payload/vfx_pipeline.py.xz.b64.part01..02`（5801 + 3265 B）、`payload/vfx_roots.json.xz.b64.part01`（1761 B），附 `restore.sh`、`SHA256SUMS`、`RESTORE.md`（含各片 blob sha）。
- 还原：`cd wan-shi-android/docs/design/vfx-qi-v6.3/payload && bash restore.sh`；本地 `/tmp/v63_restore_test` 与从远端 raw 拉回 15 片到 `/tmp/v63_remote_test` 均实测 `restore.sh` 3 项 `OK`、`cmp` 逐字节一致。
- 哈希：模板 149939 B `d25b6730a6f7df75923a29707bc04ce25bd27f0bf185d080668f0cc5265dbec6`；配置 5994 B `1beac7c63c3f39a6d00b4e453ba0dc989837907f5dbaa7b7af7ab295a844b107`；流水线 32462 B `1add7dc31feb07e8e997e5f76b7410506235d0e6362d1661dbd061138829bc3b`；构建 153048 B `4db45713ba4a1f44093c1fde13dd747001a22eda467e59f3fcd96ec91c31ac14`。

## 本地流水线（复现）

```bash
cd /home/user/Doubao/chats/38461040340974082/vfx-qi-v1
python3 tools/vfx_pipeline.py build
python3 tools/vfx_pipeline.py hitseq --view both
python3 tools/vfx_pipeline.py hitvideo --roots huo,lei --frames 40
python3 tools/vfx_pipeline.py all --frames 14
```

- 调参只改 `config/vfx_roots.json` 或 `preview/qi-v4.html`，禁止手改 `dist/qi-v4.html`；`hitDebrisK: 0` 关闭碎石层、`1.0` 默认开启。
- 备份：`preview/.bak_v62.html`、`config/.bak_v62_roots.json`、`tools/.bak_v62_pipeline.py`、`/tmp/bak_v62_shots/`、`/tmp/v62_dist.html`。

## 验收与诚实口径

- 本轮已做：全量 `hitseq --view both` 八灵根双端 80 单帧 + 16 单根拼图 + 2 总表（桌面 1800×1800 / 手机 800×2768）真图复核；桌面总表、手机总表及火/木/雷/冰特写已看，手机端碎石可辨、无黑帧、无出屏；八灵根引气双端 16 图重拍并逐像素回归，除贴地气环带外 maxdiff=0；`hit_huo.mp4`、`hit_lei.mp4` 已重出（40 帧/5.0s）并抽帧确认闪爆→碎石喷出→落台；线上 curl 复核 `uHit3`×7、`hitDebrisK`×5、`受击崩裂碎石`×1、`float ra = 0.14 * sin(t * 0.24)`×1、旧串 `float ra = t * 0.10`×0。
- **未做 / 未落**：仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；碎石是屏幕空间 2D SDF 几何块 + 视差明暗，不是 3D 刚体/破碎网格；`hitvideo` 只重出火/雷两根，其余六根命中未出视频；雷/冰/风护体视频 `auravideo`、护体阶段四联 `auraseq`、移动端性能实测、事件驱动未做；引气/护体 `qi_*.mp4` 仍为 v6.0 版（`video()` 带 abs=1 不录前奏）；形态/爆发/石碑/裂纹/弹体/前奏多数常量仍内联模板（hit 既有 4 键 + introDur/introQi + 本轮 hitDebrisK 走 config）；v5.3–v6.3 均待用户验收。
- 待用户拍板：地环摆动修复使所有模式 t=2.6 定帧气环角度由约 15° 变约 4.7°（修旧 bug 的预期变化；若需旧帧逐像素不变可改为仅 hit 模式启用）；碎石密度/大小/冷石配色；`introDur=2.8s`、`introQi=0.14` 口味；四/五灵根灰浊程度与 `hazeK=0.0085`。
