# 《万世》开源 3D 物品资产调研（只调研，不建模）

调研日期：2026-12-18。核实方式：browser.search / browser.open 打开各站官方许可证页（见每节证据链接），资产名/格式/面数来自官方分类页与可查的第三方实测记录，凡未实测的一律标注「未实测，下载后核」，不凭记忆编面数体积。

目标 15 件：①蒸笼炊饼 ②药柜 ③铁砧风箱 ④桌椅 ⑤碗壶 ⑥灯笼 ⑦布匹 ⑧农具 ⑨酒坛 ⑩水缸 ⑪石磨 ⑫柜台货架 ⑬货箱 ⑭灶台 ⑮建筑墙面。生产方式：批量 GLB 打进 APK 分发。

## 结论先行（诚实版）

- **没有一个来源有现成的古代中国村落物品。** 蒸笼、药柜（百子柜）、风箱、石磨、灶台、中式灯笼、水缸、酒坛这 8 件在五源里**无直接对应资产**，必须靠参数化自建；开源资产只能给材质贴图、比例参考和少数通用件（桌椅、碗、货箱、木桶、铁砧、货架、墙面材质）。
- 真正能「直接用/改用」的：货箱⑬、桌椅④（西式，需换材质弱化）、碗壶⑤（部分）、铁砧（③的一半）、柜台货架⑫（西式书架/柜台改）、建筑墙面⑮（材质）。
- 许可证最干净：Poly Haven、ambientCG、Kenney 全站 CC0；Quaternius 多数包 CC0、新包 QAL（可商用打进 APK，但**禁止把资产本身再分发**——注意万世仓库若公开放 GLB 源文件，QAL 包就违规，只用 CC0 包）；OpenGameArt 逐件不同，只挑 CC0，CC-BY 需署名且有 DRM 限制，CC-BY-SA/GPL 排除。

---

## 1. Poly Haven（模型 + 材质）

**许可证结论：全站 CC0，可商用、可再分发、无需署名。** 官方页原文：「Our assets are all licensed as CC0」「You can use our assets for any purpose, including commercial work」「You can redistribute them... even in a product you sell」。注意：CC0 只覆盖资产本身，网站 logo/示例渲染图/文案不在内；网站 ToS 禁止未授权抓取，批量获取应走官方 API（api.polyhaven.com，API 另有条款、需在界面署名 Poly Haven——资产本身不需署名）。
证据：https://polyhaven.com/license

**格式**：模型提供 glTF（.gltf+.bin+贴图，需转 GLB）、FBX、USD、.blend，贴图 1K–8K 可选。写实扫描风，面数普遍偏高（千级到万级），移动端需减面 + 贴图压到 1K/512。

| 资产 | 对应件 | 格式 | 面数/体积 | 接入方式 | 风格匹配 |
|---|---|---|---|---|---|
| Wooden Lantern 01（木灯笼） | ⑥灯笼 | glTF/FBX | 约 3,822 tris（第三方实测），高约 0.5m | 缩放换材质：换纸面发光材质可作中式灯笼骨架参考 | 中：木框灯笼形制接近，但非中式圆灯笼/宫灯 |
| Lantern 01 / Brass Diya Lantern / Vintage Oil Lamp | ⑥ | glTF/FBX | 未实测 | 仅参考参数（油灯比例） | 低：西式/印度油灯，不硬凑 |
| Wine Barrel 01 / Wooden Barrels 01 | ⑨酒坛（替身） | glTF/FBX | Wine Barrel 01 约 4,809 tris，高约 0.9m | 缩放换材质：只能作酒窖木桶，**不能冒充陶酒坛** | 低-中：木桶≠陶坛，酒肆堆木桶可接受、坛子还得自建 |
| Wooden Crate 01 / Wooden Crate 02 | ⑬货箱 | glTF/FBX | 未实测（1K glTF 有公开导入记录） | 直接用（减面+压贴图） | 高：木货箱通用 |
| Ceramic Vase 01–04、Antique Ceramic Vase 01、Brass Vase 01/03 | ⑨⑩（形制参考） | glTF/FBX | Ceramic Vase 01 约 10,296 tris，高约 0.4m（偏高，需减面） | 仅参考参数：陶器轮廓/釉色参考，酒坛水缸按中式大肚小口自建 | 中：陶瓶有东方感但不是坛/缸 |
| Wooden Bowl 01、Tea Set 01 | ⑤碗壶 | glTF/FBX | 未实测 | 缩放换材质：木碗可直接用；茶具西式，壶形参考 | 中 |
| Wooden Table 01、Wooden Stool 01、Dining Chair 02 | ④桌椅 | glTF/FBX | 未实测 | 缩放换材质：木桌木凳可用，椅子西式靠背需改/弃 | 中：桌凳通用，椅子不中式 |
| Wooden Display Shelves 01 | ⑫柜台货架 | glTF/FBX | 未实测 | 缩放换材质：陈列架改货架 | 中 |
| Wooden Bucket 01 | ⑩水缸（替身）/⑧ | glTF/FBX | 未实测 | 直接用（木桶提水场景） | 中：木桶≠水缸 |
| 材质：Wood Planks / Old Planks 02 / Raw Plank Wall / Dark Wooden Planks 等木纹，及砖、灰泥、布料类无缝 PBR | ⑮墙面、④⑫⑬⑦表面 | JPG/PNG 贴图集（diffuse/normal/roughness/displacement/AO），1K–8K | 1K 集通常数 MB 级，未逐个实测 | 仅材质贴图：墙面/木器/布匹表面 | 高（材质无国别）：选旧木、灰泥、粗布，避开现代混凝土/瓷砖 |

分类页（官方）：https://polyhaven.com/models/food-kitchen/tableware 、https://polyhaven.com/models/furniture/tables 、https://polyhaven.com/models/lighting/portable?s=wood 、https://polyhaven.com/models/decor-art/vases-vessels

**不适合/排除**：现代家具电器（沙发、台灯、电扇等）、金属油桶（Metal Drums）、手电筒类——时代错误，直接排除。写实高面模型不减面直打 APK 会爆体积/帧率，只作源资产。

## 2. ambientCG（材质为主）

**许可证结论：全站 CC0 1.0，可商用、可改、可再分发、无需署名**，且明确「You can include the raw files in your project, for example a video game」；连预览渲染图也是 CC0。
证据：https://docs.ambientcg.com/license/

**定位**：2000+ PBR 材质（另有 HDRI、少量模型），不是物品模型库。对万世的价值 = ⑮墙面 + 全部木器/陶器/布匹/铁器的表面材质。格式：ZIP 内 Color/NormalGL/NormalDX/Roughness/Displacement/AO 等贴图，1K–8K JPG/PNG；**只下 1K JPG**（例：Planks 025A 1K-JPG 约 7MB、2K 约 25MB、8K 约 436MB——8K 绝不进 APK，1K 还要再压/抽通道）。

| 资产（示例 ID，下载前在站内再确认外观） | 对应件 | 格式/体积 | 接入方式 | 风格匹配 |
|---|---|---|---|---|
| Planks 025A / 034B / 035B（无螺丝款优先，034B/035B 标注 without screws） | ④⑫⑬木面、⑮木墙 | 1K-JPG 约 6–7MB/套 | 仅材质贴图 | 高：旧木板；带螺丝款（036A with screws）排除，古代无螺丝 |
| Wood 095 / Wood 096（原木/木板面） | ④②⑫柜体木面 | 1K–8K，未实测体积 | 仅材质贴图 | 高 |
| Bricks 104 / Bricks 113A（砖墙） | ⑮建筑墙面、⑭灶台砖面 | 1K–8K，未实测 | 仅材质贴图：选青灰色调、避开红砖现代感，必要时调色 | 中：西式砖缝偏规整，调色+灰泥混搭可过 |
| Plaster 001（灰泥） | ⑮白墙/土墙 | 未实测 | 仅材质贴图 | 高：古代村落白墙土墙主力 |
| Fabric 081C / Fabric 086（织物） | ⑦布匹、⑥灯笼纸面替身 | 未实测 | 仅材质贴图：粗布纹理贴到自建布匹卷/灯笼面，染色靠材质色 | 高（粗麻布感） |
| Paving Stones 151 等石面 | ⑪石磨表面、⑮石基 | 未实测 | 仅材质贴图 | 中 |

资产页示例：https://ambientcg.com/view?id=Planks025A 、https://ambientcg.com/view?id=Planks034B 、短链形式 https://ambientcg.com/a/PavingStones036（官方文档给出的短链格式）

**不适合/排除**：Substance .sbsar/.sbs（需 Substance 工具链，APK 管线用不上）、现代瓷砖/混凝土/沥青/金属板类材质、8K/16K 包。模型类数量极少（数十个），不指望它补物品。

## 3. Kenney（家具/食物等低模包）

**许可证结论：资产页上全部 CC0，可商用、无需署名**（官方 support 页原文：「all game assets on the asset pages are public domain licensed (CC0). You're free to use them, even in commercial projects」「Attribution is not required」；logo 不可用）。下载包内含 license 文件，入库时保留。
证据：https://kenney.nl/support

**格式**：GLB（Models/GLB format/）、FBX、OBJ——**五源里对批量 GLB 管线最友好**。低模纯色风（每包一张共享色板贴图），面数低（未逐个实测，量级为百级 tris），体积小。代价：卡通纯色与万世写实/半写实目标冲突，**只能作占位/比例参考，或整体换 PBR 材质后用**，不能原样进正式画面（会一眼出戏）。

| 包 | 规模 | 对应件与具体模型 | 接入方式 | 风格匹配 |
|---|---|---|---|---|
| Furniture Kit https://kenney.nl/assets/furniture-kit | 140 件 | ④桌椅（tableRound、desk、椅凳类）、⑫货架（bookcaseOpen/bookcaseClosed 改药柜/货架骨架）、箱子（cardboardBoxClosed 形制参考） | 仅参考参数/换材质：书架格子结构可参考②药柜百子柜的格口比例，但药柜必须自建 | 低-中：现代西式家具（沙发/浴室/厨房电器全排除），只剩桌凳架的骨架价值 |
| Food Kit https://kenney.nl/assets/food-kit | 200 件 | ⑤碗壶（bowl-soup、plate-dinner、cup、pot-stew、mortar-pestle 药臼！）、①炊饼参考（bread、loaf 面包形制）、木桶（barrel） | 缩放换材质：碗盘杯可换陶材质；mortar-pestle 可作药铺研钵；bread 只能参考炊饼体积，形状是西式面包 | 中：碗盘通用，食物西式（汉堡披萨寿司全排除） |
| Fantasy Town Kit https://kenney.nl/assets/fantasy-town-kit | 167 件 | ⑫市集摊位（market stall）、⑥灯笼（lantern）、招牌、水井、建筑墙体件 | 仅参考参数：摊位/灯笼比例参考，中式摊位自建 | 中：欧式中世纪小镇，屋顶墙体不是中式 |
| Pirate Kit / Survival Kit / Retro Fantasy Kit | 72 / 80 / 105 件 | ⑬货箱（crate）、⑨木桶（barrel）、宝箱（chest） | 缩放换材质 | 中：货箱木桶通用 |
| Nature Kit | — | ⑧农具周边（原木、栅栏、石头） | 仅参考 | 中 |

**不适合/排除**：现代件（冰箱、洗衣机、沙发、马桶、电脑桌）、西式食物、卡通纯色原样入正式包。Kenney 的真正价值是**快速占位验证玩法**和格口/比例参数，不是最终美术。

## 4. Quaternius（低模包）

**许可证结论：分包两种——多数包 CC0；新包为 QAL（Quaternius Asset License v1.0，2026-08-28 更新）。** QAL 允许个人/教育/商业项目使用、无需署名、可把成品游戏发布销售；但**禁止把资产本身（原样或改过）作为独立资产/资产包再分发**。对万世的含义：打进 APK 卖/发 = 允许；**把 GLB 源文件放进公开仓库 wanshi-updates = QAL 包违规**。所以只推荐其 CC0 包，并逐包核对详情页许可证行 + 包内 License.txt。FAQ 确认「each kit uses either CC0 or the QAL License」。
证据：https://quaternius.com/license.html 、https://quaternius.com/faq.html?utm_source=creativedevjobs.com&utm_medium=referral&utm_campaign=3d-models-for-threejs

**格式**：FBX/OBJ/.blend 为主，部分包带 glTF（需转 GLB）；图集贴图（atlas）省 draw call。面数：Fantasy Props MegaKit 免费版实测 94 件、中位约 763 tris、最大约 5,738 tris——移动端友好。

| 包 | 对应件与具体模型 | 格式 | 接入方式 | 风格匹配 |
|---|---|---|---|---|
| Fantasy Props MegaKit（CC0，200+ 件）https://quaternius.itch.io/fantasy-props-megakit | ③铁砧（Anvil）、⑬货箱（Crate）、⑨木桶（Barrel）、④桌椅（Table/Chair/Bench）、⑥灯笼（Lantern）、⑫柜架（cabinet 类）、水井（Well）、宝箱（Chest） | FBX/OBJ/glTF | 缩放换材质：铁砧是五源里最接近③的现成件（风箱仍须自建）；桌椅货箱换木纹 PBR 后可用 | 中：欧式中世纪奇幻风，形制通用件可过，中式特征件没有 |
| Medieval Village MegaKit（CC0，300+ 模块件）https://quaternius.com/packs/medievalvillagemegakit.html | ⑮墙面/屋顶/地板模块、⑫摊位周边、货箱栅栏 | FBX/OBJ/glTF | 仅参考参数：模块化拼墙思路可借鉴，墙面形制欧式（石墙木筋墙），中式墙自建+ambientCG 材质 | 低-中：木筋墙（half-timbered）一眼欧洲，不硬凑 |
| Medieval Village Pack（CC0）https://quaternius.com/packs/medievalvillage.html | 铁匠铺/客栈/市场整栋、推车 | FBX/OBJ 等 | 仅参考参数：村落布局/建筑体量参考 | 低：整栋欧式 |
| Sushi Restaurant Kit / Ultimate Food Pack（CC0，下载前复核） | ⑤碗壶、①食物参考 | FBX/OBJ 等 | 缩放换材质：日式碗盘比西式接近中式餐具，可挑碗碟 | 中：日式≠中式，但碗形接近 |
| Farm Buildings Pack / Ultimate RPG Pack（CC0，下载前复核） | ⑧农具周边（谷仓、栅栏、干草）、工具类 | FBX/OBJ 等 | 仅参考/换材质 | 中 |

**不适合/排除**：QAL 包（除非只进 APK 不进公开仓，且要单独台账管理——不推荐，管理成本高）、科幻/现代城市/枪械包、角色包（与 15 件无关）。欧式建筑整栋排除。

## 5. OpenGameArt（社区库，逐件许可证）

**许可证结论：没有全站统一许可证，逐件标注。** 官方 FAQ：可用於商业项目，但须遵守每件的许可证。允许的许可证包括 CC0、CC-BY 3.0/4.0、CC-BY-SA 3.0/4.0、OGA-BY 3.0/4.0、GPL 2.0/3.0（站方不接受 NC/ND 类）。对万世的筛选规则：
- **CC0：推荐**，无署名义务。
- **CC-BY：可用但需署名**（标题+作者+许可证+链接+注明改动），且 FAQ 指出 CC-BY 含「不得施加额外限制」，在带 DRM 的分发渠道有冲突风险（Google Android 视打包方式而定）——能避则避，用了必须进 credits 台账。
- **OGA-BY：需署名**，但去掉了 DRM 限制，比 CC-BY 适合上架分发。
- **CC-BY-SA：排除**（衍生须同许可证，与闭源 APK 冲突管理成本高）。
- **GPL：排除**（为代码设计，美术套用争议大）。
- **NC/ND：站方本就不收**，但站外链接/镜像可能混入，见到即排除（NC 禁商用、ND 禁改作——换材质缩放都算改作）。
证据：https://opengameart.org/content/faq

**质量与格式**：社区上传，年代跨度大，格式杂（.blend/.dae/.obj/.zip 内含不明），无 GLB 保证，UV/比例/原点需逐个验。只适合补漏，不适合做批量管线主源。

| 资产 | 许可证 | 对应件 | 格式/体积 | 接入方式 | 风格匹配 |
|---|---|---|---|---|---|
| Crate & Barrel bundle（mastahcez）https://opengameart.org/content/crate-barrel-bundle?destination=node%2F44077 | CC0 | ⑬货箱、⑨木桶 | zip 约 4.5MB，内含格式未实测 | 缩放换材质（手绘风贴图需换） | 中 |
| 3TD Industrial Pack（Ron Kapaun）https://OpenGameArt.org/content/3td-industrial-pack | CC0 | ⑬货箱、木桶 | DAE 格式，需转换 | 仅参考/转换后用；含现代件（路障/油桶）排除 | 低-中 |
| 3D Furniture and other interior/Exterior Decorables under CC0（合集）https://opengameart.org/node/85929 | 合集内逐件 CC0（仍须逐件复核） | ④桌椅、⑫货架、Medieval Smith Pack（③铁匠件线索）、Covered well、Wood Barrels Pack | 逐件不同 | 补漏候选池，逐件验格式与许可证 | 中：有中世纪件，但质量参差 |
| CC0 Furniture（合集）https://opengameart.org/node/87438 | 逐件 CC0 | ④桌椅、书架 | 逐件不同 | 同上 | 低-中：现代家具多 |
| Barrels（sandsound）https://opengameart.org/content/barrels-0 | **CC-BY-SA 3.0** | — | — | **排除**：SA 义务 | —（示例：同名资产许可证完全不同，必须逐件看） |

**不适合/排除**：一切 CC-BY-SA/GPL 件；格式为 .blend 老版本/DAE 且无贴图的件（转换成本高于自建）；等距 2D 图包（isometric medieval props 是 2D 精灵图，不是 3D 模型，勿误用）。

---

## 15 件逐件落点总表

| # | 物品 | 开源落点 | 结论 |
|---|---|---|---|
| ① | 蒸笼炊饼 | Kenney Food Kit bread/loaf 仅体积参考 | **自建**（竹蒸笼无现成件），竹纹材质可从 ambientCG/Poly Haven 木竹类挑 |
| ② | 药柜 | Kenney bookcaseOpen 格口比例参考；Food Kit mortar-pestle 作研钵 | **自建**百子柜，木材质用 ambientCG Wood/Planks |
| ③ | 铁砧风箱 | Quaternius Fantasy Props Anvil（CC0） | 铁砧**改用**、风箱**自建** |
| ④ | 桌椅 | Poly Haven Wooden Table 01/Stool；Quaternius Table/Chair/Bench；Kenney 占位 | **改用**（换旧木 PBR），中式椅自建或改靠背 |
| ⑤ | 碗壶 | Poly Haven Wooden Bowl 01/Tea Set；Kenney bowl-soup/plate/cup；Quaternius Sushi 碗碟 | **改用**碗盘，壶自建（中式酒壶/茶壶形制无现成） |
| ⑥ | 灯笼 | Poly Haven Wooden Lantern 01（约 3,822 tris）；Quaternius/Kenney Lantern | **改用骨架+换纸面**，圆灯笼/宫灯自建 |
| ⑦ | 布匹 | ambientCG Fabric 081C/086 材质 | **自建**布卷几何 + 材质贴图染色 |
| ⑧ | 农具 | 五源无成套中式农具（锄镰犁耙缺） | **自建**，木柄铁头材质用 ambientCG |
| ⑨ | 酒坛 | Poly Haven Wine Barrel/Wooden Barrels（木桶替身）、Ceramic Vase 形制参考 | 陶坛**自建**，木桶可改用堆酒窖 |
| ⑩ | 水缸 | Poly Haven Wooden Bucket（木桶替身） | 水缸**自建**（大肚陶缸），木桶改用 |
| ⑪ | 石磨 | 无 | **自建**，石面材质 ambientCG Paving Stones 类 |
| ⑫ | 柜台货架 | Poly Haven Wooden Display Shelves 01；Quaternius cabinet；Kenney Fantasy Town market stall 参考 | **改用**货架，柜台/摊位按中式自建或大改 |
| ⑬ | 货箱 | Poly Haven Wooden Crate 01/02；Quaternius Crate；Kenney Pirate crate；OGA Crate & Barrel（CC0） | **直接用/改用**，五源都有，选一源统一风格 |
| ⑭ | 灶台 | 无（Kenney 厨房灶是现代燃气灶，排除） | **自建**土灶，砖/灰泥材质 ambientCG |
| ⑮ | 建筑墙面 | ambientCG Plaster 001/Bricks/Planks；Poly Haven 木板/灰泥 PBR | **材质直接用**，墙体几何自建；Quaternius 欧式墙模块仅参考拼法 |

## 接入管线建议（给批量 GLB 工具）

1. **主源分工**：材质 = ambientCG + Poly Haven（全 CC0，1K JPG，抽 Color/Normal/Roughness 三通道压进 GLB）；通用件模型 = Quaternius CC0 包 + Poly Haven 单件（减面到单件 ≤3k tris、贴图 ≤512–1K）；占位验证 = Kenney GLB；OGA 只补漏且只收 CC0。
2. **许可证台账**：每件入库记录来源 URL、许可证、下载日期、包内 license 文件副本。Quaternius 逐包确认 CC0（QAL 包不进公开仓库）；OGA 的 CC-BY/OGA-BY 若用，进游戏 credits 并注明改动。
3. **风格统一**：低模纯色（Kenney/Quaternius）与写实扫描（Poly Haven）不可原样混搭——统一走「几何 + ambientCG/Poly Haven PBR 材质 + 统一色调」重刷，截图同光照验收。
4. **中式特征件靠参数化自建**：①②③风箱⑦⑧⑨陶坛⑩⑪⑭ 及中式椅/灯笼/柜台——开源只供材质与比例参考，这与「系统管线参数建模」的既定路线一致，不硬凑西式家具。

## 未核实项（下载时必核）

- 除文中标注实测者外，各模型面数/体积未逐个下载核实；Poly Haven 模型多为千–万级 tris，须减面后实测。
- Quaternius Sushi Restaurant Kit、Ultimate Food Pack、Farm Buildings Pack 的逐包许可证（CC0/QAL）未打开详情页确认，下载前复核。
- ambientCG 具体材质 ID 的外观（砖色/布纹粗细）未逐个看预览图，选型时在站内确认并避开现代元素（螺丝、瓷砖釉面等）。
- OGA 合集内每件的实际许可证与文件格式须逐件打开确认，合集标题写 CC0 不等于免检。
