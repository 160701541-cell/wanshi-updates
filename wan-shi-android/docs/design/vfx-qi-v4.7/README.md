# 灵气入体 VFX v4.7：真三维管体 + 灵根品阶逻辑（提交青鸾审计）

日期：2026-12-19 ｜ 制作：豆包 ｜ 线上：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx （release `7720695778805091293`）
参数：`?root=jin|mu|shui|huo|tu&tier=1..5&t=秒&qi=0..1&abs=0..1`

## 一、灵根品阶（修仙通行设定：天灵根 / 真灵根 / 伪灵根）

依据《凡人修仙传》等主流修仙设定：

| 品阶 | 设定称谓 | 属性数 | 权重（主→副） | 纯度 | 吸收系数 | 浊度 |
|---|---|---|---|---|---|---|
| 单灵根 | **天灵根** | 1 | 1.0 | 1.00 | 1.00 | 0.00 |
| 双灵根 | **真灵根** | 2 | .62/.38 | 0.86 | 0.86 | 0.12 |
| 三灵根 | **真灵根** | 3 | .48/.30/.22 | 0.72 | 0.72 | 0.28 |
| 四灵根 | **伪灵根** | 4 | .34/.27/.21/.18 | 0.52 | 0.52 | 0.55 |
| 五灵根 | **伪灵根**（五行杂灵根） | 5 | .24/.21/.19/.18/.18 | 0.40 | 0.40 | 0.80 |

副灵根按**五行相生序**（金→水→木→火→土→金）从主灵根后顺次补齐。例如主「火」：
双＝火土、三＝火土金、四＝火土金水、五＝火土金水木。

### 视觉逻辑（不是换色，是每条规则对应一个可读的视觉量）

- **色**：8 根气丝按权重分配所属灵根着色（主灵根占多数且占最显眼的 i=0,1）；12000 光尘与 130 光斑走 16 槽调色板逐粒取色 → 多灵根＝多色光丝织绕 + 多色光尘。
- **纯度**：`gate × (0.68+0.32·purity)`、丝宽 `×(1−0.075·(n−1))`、杂度 `turb` 让气丝行进噪声 ×(1+1.8·turb) → 伪灵根丝更细、更少、杂乱抖动。
- **吸收**：`ABS_E = ABS × (0.55+0.45·absK)` 统一驱动流光 surge、丹田 pulse、吐纳涟漪、热扰动、气丝收束 `radPull=(1−0.14·ABS_E)`、光尘吸入速度；伪灵根同样的打坐时间吸收程度打折（四≈0.78×、五≈0.73×）。
- **浊气逸散**：`turb>0` 时叠加一层灰暗向外扩散的浊环（FB_BG），伪灵根专有；背景放射灵光 `rayK×(1−0.38·turb)`、画面饱和 `sat×(0.76+0.24·purity)` → 越杂越浑。
- 单灵根（天灵根）与 v4.6 完全一致（turb=0、absK=1、purity=1）。

## 二、真三维管体（v4.6 基础上的本轮改动）

1. **圆柱截面轮廓 + 高光带**：`FS_RIB` 改为 `body=sqrt(1−vSide²)` 圆柱截面，`core*=0.72+0.28·body`；新增顶点属性 `aSpec`（location=5，stride 9→10 floats）：按三维切线 T、光源 L=(−0.45,0.55,0.70)、视线 V 算镜面高光在管壁上的位置 `s* = (H·N1)/sqrt((H·N1)²+(H·N2)²)`，片元 `hl=exp(−((vSide−vSpec)/σ)²)·body` → 丝绕到侧面/背面时亮带沿管壁滑动，读成有体积的管而不是纸带。
2. **身体轮廓按立绘实测重拟合**：对 char_rgba.png 逐行测 alpha 包围盒（冠 0.03 / 头 0.065 / 肩 0.13–0.17 / 大袖 0.22–0.33 / 膝 0.33 / 下摆 0.17，单位=身高），据此重写 `bodyHalfW(y)`（10 段 smoothstep 累加）与 `bodyFrontZ`（袖/膝/手结印处正面深度 `+0.024`），大袖外侧不再漏挡；`FS_RIB` 与 `FS_SPR` 同步。
3. **背面空气段压暗**：`vZ<0` 且不在人物上时 `×0.60`→1.0 过渡，避免“背后还有一圈”比身前还亮。
4. **热扰动折射（FS_COMP）**：可平铺流动噪声 `tex.flowR`（REPEAT，512²）+ bloom 能量加权，`duv=(f1+0.55f2)·0.0085·uHaze·(0.22+en)`，`uHaze=(0.32+0.68·ABS_E)·(0.35+0.65·QI)` → 灵气强处空气微微抖动。

## 三、流水线（配置驱动，无手改 dist）

新增子命令：
```bash
python3 tools/vfx_pipeline.py combos --roots huo   # 单/双/三/四伪/五伪 × 桌面/竖屏 + 五联拼图
```
`shot`/`stages`/`combos` 每次截图后读 `#err` 文本，着色器编译失败会直接列进 PAGE ERRORS 并退出（本轮靠它及时揪出一次 `vTint` 重复声明）。

## 四、验证与产物

- `dist/shots/{jin,mu,shui,huo,tu}_{desktop,mobile}.png`（天灵根，10 张，无 error）
- `dist/shots/sheet_v47_{mobile,desktop}.png` 五灵根五联
- `dist/shots/combo_huo_{1_tian,2_shuang,3_san,4_wei,5_wei}_{desktop,mobile}.png` + `sheet_combo_huo_{mobile,desktop}.png`
- `dist/shots/sheet_stage_{huo,jin}_{mobile,desktop}.png`（稀薄/中常/充沛，重拍）
- `dist/video/qi_{jin,mu,shui,huo,tu}.mp4`（14 帧）
- 校验值：模板 `preview/qi-v4.html` sha256 `90b467e6de0b7769bea9a34a02e7f9837cba076c13f5adf3e62b4177ef2b92be`；`tools/vfx_pipeline.py` `10b9eadedf0f11ca5b708589d17514787c46995ea1b4fc55d6300c6943b4b59b`；`config/vfx_roots.json` 未改 `f8b1a19c…c8bc`；`dist/qi-v4.html` `c8e00e3b7f3502c44b01d8efa48d1fe241e9bf89af37d2d030ab0000d28025d9`。

## 五、诚实口径 / 未完成

- 仍是 **WebGL2 实时样张**，未落 Android/Filament `.mat`，无真机验收。
- 本文件已在 GitHub；完整模板（55 KB）在开发机 `vfx-qi-v1/preview/qi-v4.html`，需要推 xz+b64 原文件请回。
- 缺陷/待办：① 变异灵根（雷/冰/风）未做；② 四灵根只做了 4 属性，未区分「真灵根中主副次序”；③ 气丝仍是 billboard 条带（已做管体着色，但非真 3D 网格）；④ 伪灵根的浊环是背景层近似，不是独立粒子流；⑤ 移动端性能未测。
