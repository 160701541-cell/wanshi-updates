# CC0 贴图来源清单（2026-12-18 查证）

## 许可证
- ambientCG：CC0 1.0 Universal，资产与预览图均可复制/修改/商用/再分发，无需署名。
  许可证页：https://docs.ambientcg.com/license/ ；API 文档：https://docs.ambientcg.com/api/v3/
- Poly Haven：资产 CC0（可商用、可再分发、无需署名）；仅 logo/站点文本/示例渲染不在 CC0 内。
  许可证页：https://polyhaven.com/license ；API：https://api.polyhaven.com（须带自报家门 User-Agent；用 live API 展示内容须署名 Poly Haven，文件本身不需要）
- CC0 1.0 法律文本：https://creativecommons.org/publicdomain/zero/1.0/

## 候选材质（API 实查，2026-12-18）
| 材料格 | Poly Haven（slug） | ambientCG（id） | 备注 |
|---|---|---|---|
| 木 WOOD | `wood_planks`、`oak_wood_planks`、`dark_wooden_planks` | `Planks037A`、`WoodFloor064` | 木板纹；梁柱可用 planks 明度肌理 |
| 砖 BRICK | `dark_brick_wall`、`brick_wall_02` | `Bricks097`、`Bricks060` | 多为红砖色，青砖须走去色路线+顶点色 |
| 瓦 ROOF_TILE | `grey_roof_tiles_02`、`roof_tiles`、`clay_roof_tiles_03` | `RoofingTiles013A`、`RoofingTiles014A` | Poly Haven 灰瓦是石板片形制，非中式筒瓦，慎用真色 |
| 石 STONE_SLAB | `cobblestone_floor_03`、`cobblestone_02` | `PavingStones151`、`PavingStones128` | 石板/鹅卵石路面 |
| 草 GRASS | `grass_ground`、`leafy_grass`、`grass_path_3` | `Grass004`、`Grass001` | 草地是两家弱项，数量少 |

查询方式（免 key）：
- Poly Haven：`GET https://api.polyhaven.com/search?t=textures&q=<词>`；文件：`GET https://api.polyhaven.com/files/<slug>`（Diffuse/nor_gl/Rough/AO × 1k/2k/4k × jpg/png/exr，含 size 与直链）
- ambientCG：`GET https://ambientcg.com/api/v3/assets?type=material&q=<词>&limit=4&include=title,downloads`；下载 `https://ambientcg.com/get?file=<Id>_1K-JPG.zip`（302 到存储直链，勿存跳转链）

## 已下载小样（验证可达，存 cc0-sample/）
| 文件 | 来源 URL | 字节 | sha256 |
|---|---|---|---|
| grey_roof_tiles_02_diff_1k.jpg | https://dl.polyhaven.org/file/ph-assets/Textures/jpg/1k/grey_roof_tiles_02/grey_roof_tiles_02_diff_1k.jpg | 402212（与 API 一致） | 3f001b2f07b5b1f4f8475187ed8fde2699319b15dfcf72ea4741570679560fe7 |
| wood_planks_diff_1k.jpg | https://dl.polyhaven.org/file/ph-assets/Textures/jpg/1k/wood_planks/wood_planks_diff_1k.jpg | 609525（与 API 一致） | 3b0669f683e4bf10f5a55a381cfa9669a7b8dfd921901829daa3b35acc2bbdec |

两图均 1024×1024。实测均值：灰瓦 RGB(0.47,0.48,0.47) 饱和 0.05（近灰，去色/真色都行）；
木板 RGB(0.47,0.35,0.22) 饱和 0.53（自带强色，必须去色或顶点色改近白）。
ambientCG `Planks037A_1K-JPG.zip`：HEAD 200，Content-Length 5823702，未整包下载。
Poly Haven 1K JPG 参考体积：diffuse 0.4~0.9MB、nor_gl 0.53~1.33MB（上表 5 材质实查）。

## 按格替换方案（管线化）
1. 参数表每格加 `cc0: {source, id, maps:[diffuse,nor_gl,rough,ao], sha256}`，生成器按 URL 拉取并校验哈希（锁版本，防上游换图）。
2. 处理：diffuse 去色→明度，套该格 contrast/gamma/ao/wear 管线并归一化到 `targetMean`；nor_gl 直入法线格；Rough→MR 的 G、AO→MR 的 R。磨损档位在处理后图上继续批量生成。
3. 产物仍是 512 图集三图（约 0.6MB），原始 CC0 大图不入仓：入仓只放参数+脚本（CI 拉取），或产物 PNG 走热更新资产。PNG 原图单张 5MB+、2K JPG 一套约 8~12MB，均不适合直接进 git。
4. 形制先行：瓦/砖的砌法形制与中式建筑不符时只取肌理（去色路线），不取形制。
