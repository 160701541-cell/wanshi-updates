# 《万世》高清程序化美术流水线

用户要求：**高质量高清精致，非像素马赛克**。像素流水线只取「一句话批量生成」思路。

## 源流（旧仓库研读，2026-12-16）
- `160701541-cell/zhideng-assets`《执灯》：Godot 4.3 headless 程序化等距素材库，
  米制尺度 PPM=33、材质表、z-buffer、批量 manifest（126 建筑+48 树+16 道具、
  80 身份×14 动作）。**源码未入仓**（仅产物 PNG + data/*.json），故重写而非搬运。
- `160701541-cell/xinyanshuo`：低多边形+国漫色彩+真实光影；废止五色限制，
  丰富自然色（混草野花/多层树冠/青灰褐灰岩石/木墙瓦门窗分色/蓝渐变天/暖日光）；
  `building_factory`/`prop_factory` 程序化工厂（CAC-PROC-001）。

## 优化点
1. **高清**：4x 超采样抗锯齿，图标 512px / 场景 1024px，零马赛克。
2. **低多边形切面光影**：三角切面+方向光+高光，精致非扁平。
3. **一句话生成**：`python3 generate_hd.py "珍品 筑基丹"` 自动识别品阶/类别/配色。
4. **品阶配色**：凡/良/精/珍/极/绝/棱彩/太初八档边框辉光，对齐 `Grades.kt`。
5. **批量一致**：名称哈希种子同名同图；`manifest.json` 映射表。
6. **命名校验**：`--validate` 查缺图；类别关键词优先级（剑诀→书、符→符箓）防错配，
   针对此前「图标与名称对不上」问题。
7. **场景元素**：`--scene` 低多边形山峦/松树/亭台/云海高清渲染。

## 用法
```bash
python3 generate_hd.py "绝品 太初道剑" "凡品 白米" --out out/
python3 generate_hd.py --batch items.txt --out out/   # 一行一句话
python3 generate_hd.py --scene --out out/
python3 generate_hd.py --validate out/
```
依赖：Python 3 + Pillow。后续可扩展：逐物品专属形体、NPC 立绘切面风、
建筑工厂（民居/店铺/殿/塔等距高清版）、与热更新美术包对接。

## v2 精致度拔高（2026-12-16，用户：家声那都不叫精致）
标杆改为**高清国风CG / 精致手绘图标**。纯程序化形体达不到手绘纹理光影，
故分工：**手绘底图承担形体/纹理/光影，程序化只做批量一致性底座**
（提示词模板、合集切图、品阶套框、命名校验、manifest、新旧对比）。
纯程序化图标降为无底图时的兜底占位（已加渐变底盘/投影/纹路细节层）。

```bash
python3 generate_hd.py --prompt "珍品 筑基丹"          # 输出手绘底图提示词
python3 generate_hd.py --slice 合集图.webp --cols 3 --rows 4 --out icons/ \
  "凡品 松木" "珍品 筑基丹" ...                        # 切图+套品阶框
python3 generate_hd.py --compare 旧目录 新目录 --out .  # 左旧右新对比图
python3 generate_hd.py --validate icons/
```
套框规范：圆裁+边缘暗角、品阶双环+48刻度纹、底部品阶宝石，512px。
样例：`your_files/art_pipeline_samples_v2/`（12图标八品阶+庭院CG+新旧对比）。
