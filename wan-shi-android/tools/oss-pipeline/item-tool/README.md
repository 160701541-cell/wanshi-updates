# 万世物品生产工具(本地,不推送)
- item_params.json: 15件参数表(真实尺寸m/结构部件/材质引用materials.json 23种/用途真有用·半有用/LOD三档面数与距离/wear_profile)
- generate_items.py: 种子批量生成器。`python3 generate_items.py --seed 7 --count 3 --age 18 --wealth 0.2 --out <dir>`
  同种子同图同磨损;每批出manifest.json(每件seed/wear/尺寸/文件名)。
## 磨损度系统 wear 0..1
wear=clamp(0.42*min(age_years/30,1)+0.34*use_freq+0.24*(1-wealth)+seed_jitter±0.05)
- 分档: <0.2新 / <0.45半旧 / <0.7旧 / ≥0.7破败
- 按材质: 铁锈蚀坑+刃口缺口;木划痕灰化顺纹裂;竹黄变霉点断篾;陶釉开片口沿磕缺;布褪色补丁起毛;纸黄变撕裂;白灰泥剥落露青砖/夯土(面积∝wear^1.5);青瓦开裂缺失露椽+苔藓;条石苔藓崩缺;茅草腐烂塌陷
- 建筑: 同公式,贫户茅草屋增速x1.6,富户青砖瓦房x0.7(勤修缮),瓦缺失≈wear*8片/间
- 样本: wear_compare_items.png / wear_compare_building.png(新0.05 vs 旧0.85), wear_gradient_*.png(0/.25/.5/.75/1)
## 未完成
- 本工具出2D参数预览样本图,未接Filament真3D建模/GLB导出,未进APK;LOD面数为预算值未实测。
- 磨损为贴图/几何缺口的参数规则,进游戏需映射为材质贴图混合+缺口网格,尚未施工。
