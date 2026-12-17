# 《万世》资产来源与许可证清单

> 配套 `docs/ART_BIBLE.md` §8 与 `docs/OPEN_SOURCE_STACK.md` 红线：只收 CC0/MIT/Apache-2.0/zlib；GPL/NC/SA 不进正式包；CC-BY 登记署名。
> 每件资产入库前必须完成美术圣经统一化（尺度/形制/色板/材质参数/面数/同场验收），未统一化不得进正式包。
> 二进制资产（GLB/纹理）GitHub 连接器传不了，统一化产物存本地资产库 `~/workspace/your_files/万世-资产库/`，进正式包走浏览器上传或热更新仓库；本清单随仓库走，登记其来源与统一化状态。

## 已入库（已统一化）

| 资产 | 来源 | 许可证 | 下载日期 | 统一化产物 | 统一化内容 | 验收 |
|---|---|---|---|---|---|---|
| 城门楼 gate-tower | 3DAssets.dev Imperial China Palace and Garden 套件（GLB 直链） | CC0 | 2026-12-17 | `万世-资产库/models/gate-tower-unified.glb`（333KB） | 米制核验 11.2×7.2×9.98m、原点地面中心；金色琉璃顶→黛瓦 `#4A5560`、亮红漆→朱漆 `#9E3B32`、深木→原木棕 `#8A6844`、灰泥→白灰泥 `#E8E0D0`、石基→台基石 `#9A968C`、纸窗→宣纸 `#F2EAD8`；roughness/metalness 按圣经 §3 重设（铜钟 metal 0.9/rough 0.42）；8600→7897 三角面（≤8000 预算） | 同场景同光照渲染 `qa/art-unify/`，待青鸾核验/用户判定 |
| 木板纹理 wood_planks | Poly Haven（API 清单 `polyhaven-wood.json`，1k Diffuse+Normal GL） | CC0 | 2026-12-17 | `万世-资产库/textures/wood-polyhaven/albedo.png`（1024²）+ `normal.jpg` | 饱和度×0.72、对比度×0.88 压照片感，均值校色至原木棕 `#8A6844`（实测均值 137.5/103.4/67.5）；法线强度 0.8、roughness 0.75、metalness 0 | 同上，木板平台+栅栏入镜对照 |
| 村民 villager | 自有程序化生成（`wanshi-tools/villager/make_villager.py`，原创） | 原创无授权风险 | 2026-12-17 | `万世-资产库/models/villager.glb` | 身高 1.72m；饱和靛蓝袍→布衣青 `#5A6E7E`、深袍→布衣青暗变体、裤→布衣褐 `#8C7460`、纯黑发→墨色 `#2E2A26`、布料 roughness 0.95（统一化在验收场景内完成，源 GLB 材质待回写） | 同上；村民本体 8404 面超 ≤6000 预算、源 GLB 含 stray Icosphere，减面清理后才可进正式包 |
| 民居 house | 自有程序化生成（`app/src/main/assets/models/house.glb`，原创） | 原创无授权风险 | — | 已在正式包 | 验收场景内按色板复核：瓦→黛瓦 rough 0.80、木→原木棕、朱漆、青砖 rough 0.85、叶绿/树干/草地对齐色板 | 同上对照基准 |

## 已调研未下载（来源登记，下载前复核许可证页）

| 来源 | 内容 | 许可证 | 备注 |
|---|---|---|---|
| ambientCG | PBR 纹理（如 Wood095，API 清单已存 `ambientcg-wood.json`） | CC0 | 尚未下载实体文件 |
| Quaternius | 低多边形模型/动画（UAL 动作包） | 多数 CC0，新包 QAL 需逐件查 | 动作须重定向统一骨架 |
| KayKit | Character Animations 133 动作 | CC0 | 同上 |
| Kenney | 模型/UI/音效/粒子 | CC0 | — |
| 3DAssets.dev | Imperial China 63 件古建套（城门楼为首件） | CC0 | 其余件逐件统一化后登记本表 |
| Khronos glTF Sample Assets | 示例模型 | 逐模型 CC0/CC-BY，含 CC-BY-NC 不可用件 | 逐件查，NC 不进包 |

## 红线

- GPL/NC/SA 资产不进正式包；CC-BY 必须在本表登记署名。
- 开源纹理禁止照片级原图直贴，必须按圣经 §4 校色与分辨率档位重采样。
- 本表新增行 = 资产已统一化 + 同场验收图已出；只下载未统一化的资产登记在调研区，不算入库。
