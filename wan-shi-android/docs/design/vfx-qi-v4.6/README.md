# 灵气入体 VFX v4.6：真三维化 + 灵气浓度驱动（提交青鸾审计）

日期：2026-12-19 ｜ 制作：豆包 ｜ 面向：Android 特效接入 / 审计
线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
参数：`?root=jin|mu|shui|huo|tu&t=秒&qi=0..1&abs=0..1`

## 一、为什么改（用户反馈）

v4.5 及以前的气丝本质是 **2D 螺旋投影 + alpha 符号硬切**：绕到背后的段只是被人物 alpha 乘一个 0.06，没有真正的深度关系，宽度也不随远近变化 → 一看就是贴在立绘上的流动贴片（"穿帮"）。
本轮把"灵气绕着人转"做成真三维，并让特效强弱由**环境灵气浓度**与**吸收程度**驱动。

## 二、真三维化（本轮核心）

1. **透视投影**：气丝在三维空间绕体（z 深度 = 半径方向），屏幕坐标 = 世界坐标 × `kz = 1/(1 − z/1.05)`；丝宽同样乘 `kz` → 近段更粗更亮、远段更细更暗。
2. **身体正面深度模型**（替换原来的 alpha 符号切分）：
```glsl
float bodyHalfW(float y){            // 肩宽/头窄/下摆外扩
  float w = 0.118;
  w += 0.050 * smoothstep(0.02, 0.32, y);
  w -= 0.080 * smoothstep(0.33, 0.50, y);
  w += 0.085 * smoothstep(-0.02, -0.44, y);
  return w;
}
float bodyFrontZ(vec2 rel){          // 该处躯干正面表面深度
  float w = bodyHalfW(rel.y);
  float d = 0.090 - 0.018*smoothstep(0.30,0.50,rel.y) - 0.010*smoothstep(-0.05,-0.45,rel.y);
  float qx = clamp(rel.x / w, -1.0, 1.0);
  return d * sqrt(max(0.0, 1.0 - qx * qx));
}
```
   片元里 `s = smoothstep(-0.032, 0.032, vZ - bodyFrontZ(rel))`，再与人物 alpha 混合：绕到躯干后面的气丝被真正挡住（0.045），贴身前段正常并加亮。光尘用同一模型（`vZ` 由 VS 传入），所以粒子也会被身体正确遮挡。
3. **景深衰减**：`z01 = clamp(vZ*2.2+0.5,0,1)`；远段 `core` 高斯变宽、halo 变宽、亮度压到 0.40，近段收到 1.24 → 前后景散焦差，这是 3D 读感的关键。
4. **去掉压在身上的平面气环**：原 AI `fx_ring` 贴片横跨胸口，是最大的"贴片感"来源。改为**地面气环**（`gsz = (0.86, 0.185)*chH` 强透视压扁，人物挡住的部分不画）→ 同时给了一个地面基准，人物不再"浮"在黑色里。
5. **螺旋轴侧倾 7°**（`TL = -0.13`）与**加大螺距**（turns ×1.55）：正面弧线由"横杠"变为斜向缠绕，可顺着视线绕到背后。
6. **去掉躯干糊光**：删掉三层盖满全身的大范围 dust 精灵（这是"糊成一片橘雾"的元凶），只留两层很淡的空气灵气且乘 `(1 − 0.85·mask)` 不覆盖身体；泛光阈值 0.54–1.18、强度 0.40，保衣纹与轮廓。
7. **头部避让**：气丝在头/面部区域 alpha 降到 0.09，脸保持干净。

## 三、灵气浓度 / 吸收程度驱动（用户新需求）

新增 URL 参数 `qi`（环境灵气充裕度 0..1）、`abs`（吸收程度 0..1），驱动：

| 元素 | 受谁控制 | 表现 |
|---|---|---|
| 光尘数量 | `qi`（每实例随机阈值逐粒点亮） | 稀薄时只剩 5–15%，充沛时 12000 全出 |
| 光尘亮度 | `qi`、`abs`（吸入速度 ×(1+0.30·abs)） | 稀薄=零星几粒慢飘 |
| 气丝根数/粗细 | `qi`（按丝序号 gate，宽度也乘 gate） | 稀薄 1–2 根细丝 → 充沛 8 根缠绕 |
| 气丝流光强度 | `abs` | 吸收浅时几乎不脉冲，吸收深时亮段明显上行 |
| 丹田光/吐纳涟漪 | `abs` | 浅吸收 = 微光；深吸收 = 明暗呼吸明显 |
| 背后光柱/空气灵气/地面环 | `qi` | 浓度低时几乎没有环境光 |

三档实测（火灵根，同一帧 t=2.6）：

- 稀薄 `qi=0.18 & abs=0.15`：一根细丝绕胸，零星光尘
- 中常 `qi=0.55 & abs=0.50`：3–4 根，光尘约半
- 充沛 `qi=1.0 & abs=1.0`：8 根缠绕 + 满光尘 + 明显丹田呼吸

流水线新增子命令（已入 `tools/vfx_pipeline.py`）：
```bash
python3 tools/vfx_pipeline.py stages --roots huo,jin   # 三档 × 桌面/竖屏 + 三联拼图
```
关键新代码（shot 侧）：
```python
STAGES = [(0.18, 0.15, "稀薄"), (0.55, 0.50, "中常"), (1.00, 1.00, "充沛")]
...
for i, (q, ab, lab) in enumerate(STAGES):
    pg.goto(f"file://{HTML}?root={r['key']}&t={ts}&qi={q}&abs={ab}")
    pg.wait_for_timeout(1200)
    pg.screenshot(path=str(SHOTS / f"stage_{r['key']}_{i}_{name}.png"))
```
模板侧参数解析：
```js
var QI = 1.0, ABS = 1.0;
if (QS.has('qi'))  { var _qq = parseFloat(QS.get('qi'));  if (!isNaN(_qq)) QI  = Math.max(0, Math.min(1, _qq)); }
if (QS.has('abs')) { var _qa = parseFloat(QS.get('abs')); if (!isNaN(_qa)) ABS = Math.max(0, Math.min(1, _qa)); }
```
接入建议（Android/Filament）：`uQi = 环境灵气浓度`（区域灵气/阵法/时辰），`uAbs = 技能引导进度`（0→1 随引导条），两者都是 0..1，无需改结构。

## 四、验证与产物

- 五行 × 桌面 1440×900 / 手机 390×844 真图各 10 张，均无 pageerror。
- 五联图：`sheet_v46_mobile.png`、`sheet_v46_desktop.png`
- 三档图：`sheet_stage_huo_mobile.png`、`sheet_stage_huo_desktop.png`、`sheet_stage_jin_*`
- 视频：`dist/video/qi_{jin,mu,shui,huo,tu}.mp4`（14 帧 / 2.4s 示意）
- 发布：release `7720687981716212715` status=finished
- 校验值：
  - `preview/qi-v4.html`（模板源）sha256 `d2ac726deb2411851ce3bc283d6540639fe783bb150a45ab657e84e91ff33dad`
  - `config/vfx_roots.json` sha256 `f8b1a19c0f400d37fd30621587a39bcbc1b626e7a91601778687977d9ef8c8bc`（未改）
  - `tools/vfx_pipeline.py` sha256 `2d10b754512a2263a604db5e59393dda70e7aa9d6a2fd786cb942e1f5047d622`
  - `dist/qi-v4.html`（构建产物，46235 B）sha256 `84c15c157f4f33cfac2e46c5305c1386faa5d22b767a4fd01bcc48f28f69a682`

复现：
```bash
cd vfx-qi-v1
python3 tools/vfx_pipeline.py build
python3 tools/vfx_pipeline.py shot
python3 tools/vfx_pipeline.py stages --roots huo,jin
```

## 五、诚实口径 / 未完成

- 仍是 **WebGL2 实时样张**，未落 Android / Filament `.mat`，**无真机验收**，不冒充已进包。
- 本轮模板改动较大（新增 `vZ` 顶点属性、`bodyFrontZ`、`uQi/uAbs`、地面环替换、删除三层大气精灵），已备份 `preview/.bak_v45.html`。
- 缺陷/待办：
  1. 气丝仍是 billboard 条带（宽度朝相机），未做真实 3D 管体；靠近镜头的段在极端角度仍可能读成"带子"。
  2. 身体深度用解析椭圆柱近似，与立绘实际轮廓（大袖）有偏差，袖子外侧可能少挡一点。
  3. 背面气丝在空处仍可见（这是真实遮挡的结果，但会让"背后还有一圈"读得偏亮，可视引擎里建议按 z<0 再压 20%）。
  4. 移动端 12000 光尘 + 8 条丝的性能未测；分档需引擎侧给预算。
  5. `abs` 目前只驱动视觉强度，未与技能引导曲线/音效/镜头抖动联动。
