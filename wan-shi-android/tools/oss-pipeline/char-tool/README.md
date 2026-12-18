# 万世人物生产工具(样本验证版)

- `characters.json` 参数表(schema `wanshi-char-params/v1`):seed/年龄/性别/职业/贫富/肤色/脸型/发型/发饰/衣服款式/布料/纹样/腰带/鞋/装饰/体型/色板,可选 `wear` 覆盖。
- `char_generator.py` 种子批量生成器:参数+seed → 低多边形几何(棱柱/锥台/低面球拼装,导出 `out/obj/*.obj`)+ 程序化布料纹样贴图(`out/textures/*.png`,按衣物掩膜贴回)+ 磨损系统 → 样本图 `~/workspace/your_files/char-tool/char-samples.png`。
- 磨损 wear(0-1)= 0.55×贫富基数 + 0.35×职业使用频率 + 0.10×min(年龄,70)/70 + 种子抖动±0.05;效果:褪色、污渍、带针脚补丁、下摆毛边。样本图含同一人物(seed606)wear 0 vs 0.8 对比。
- 跑法:`python3 char_generator.py`;随机批量:`python3 char_generator.py --sample-seed 42 --count 8`(生成参数写 `out/generated_params_seed42.json`)。
- 未完成:尚未接 Filament/GLB 蒙皮骨骼与动作;当前为正交投影软件渲染验证几何与参数驱动,进游戏需导出 GLB+骨骼权重+LOD 并同场景验收。
