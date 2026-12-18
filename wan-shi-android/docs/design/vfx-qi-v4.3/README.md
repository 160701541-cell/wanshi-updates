# 灵气入体 VFX · v4.3 源码包（待青鸾审计）

日期：2026-12-18 ｜ 制作：小豆 ｜ 状态：**用户已看真图并回复“这个还行” → 上传仓库走青鸾审计**

线上实时样张（可交互，底部五灵根切换，`?root=jin|mu|shui|huo|tu`，`?t=秒` 冻结时间）：
https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx
（最近发布 release `7720652823709879260`，finished）

---

## 1. 这个目录里有什么

| 文件 | 说明 | 大小 | SHA-256（仓库内字节） |
|---|---|---|---|
| `qi-v4.html.xz.b64` | **模板源码** qi-v4.html（单文件 WebGL2）的 xz+base64 包 | 14455 | `1e635f768e62297d95b66109b091b2f122416ac1cfba5aaa797369fd663200c9` |
| `vfx_pipeline.py` | 配置驱动自动流水线（build/shot/video/publish/report/all） | 6855 | `33354e6d506daf64dc9fa2e9a97dee8c9d187dfa1afcf8d93a120f34f47a801c` |
| `vfx_roots.json` | 五行参数配置（唯一数据源，build 时注入模板 ROOTS） | 1968 | `6b45501b1fb19cedc0f2f549430a9dae5b88c386f57cdeb42a8d91d95469196d` |
| `README.md` | 本文件 | — | — |

**为什么 html 是 xz+base64**：连接器只推 UTF-8 文本，直传 36KB 源码容易在转义上出错；包成 base64 可回读校验。解码后 `qi-v4.html` 原始大小 36168 字节，SHA-256：
`eafa3d59fadb6f2bce0a03a55163774747263d0456b0ef9e525f5bd6333a76aa`（回读校验一致）。

还原命令：

```bash
tr -d '\n' < qi-v4.html.xz.b64 | base64 -d | xz -d > qi-v4.html
sha256sum qi-v4.html   # 应为 eafa3d59…76aa
```

不想解码也可直接下来看：模板原文件 https://aka.doubaocdn.com/s/iyw3GuiDuU （同一字节）；脚本 https://aka.doubaocdn.com/s/QCnCV7CBV1 ；配置 https://aka.doubaocdn.com/s/hQPxTLxESZ 。

设计说明（v4.3，含渲染结构/五行参数表/踩坑）：`../VFX_QI_INFUSION_V4_2026-12-18.md`

---

## 2. 审计要点（请重点看这几条是否成立）

1. **不是程序化噪声气雾**：光气贴图全部是 AI 生成的光效素材（外链 media.doubao.com），实时层只做摆放/流动/遮挡/发光/调色。
2. **灵气不是实体粒子**：光尘是半透明光点（fx_dot 高斯柔点，边缘 alpha 归零），只有光感不画固体。
3. **丹田隔衣透光**：FS_BG 里丹田处椭圆高斯乘衣纹亮度，光从体内透出衣服，不是贴在衣服外的光球。
4. **立体感三来源**：气丝顶点 alpha 带符号做前后遮挡（背面被人物 alpha 挡住、正面贴衣加亮）；AI 立体气环按 `rr.y` 分近/远半圈（近侧压身前并提亮、远侧乘 `1-mask*0.92` 被身体挡住）；光尘分远针尖/近虚斑两档 + 躯体内光尘乘 `(1−0.72·mask)` 防糊脸。
5. **五行不只是换色**：每灵根独立 `tint/hot/core/gradeLo/gradeHi/mistW/sat` + 形态参数 `szK/brK/wK/spK/rise/mist/spat`（木飘慢缠、水雾重丝宽流缓、火上升丝瞬、土沉大粒）。
6. **上万粒子**：12000 个 GPU 无状态光尘（每实例 8 float 静态 VBO，VS 按 uTime 复算位置/尺寸/亮度），一次 instanced draw call，CPU 每帧 0 次逐粒计算。
7. **配置驱动流水线**：改参数只改 `vfx_roots.json` 或模板 → `python3 tools/vfx_pipeline.py all --frames 14` → build/shot/video/publish/report 全链自动，不手改产物。

验证方式（诚实口径）：chromium headless + swiftshader 软件渲染实跑，桌面 1440×900 与手机 390×844 双端截图、五行各 14 帧→mp4 均已出；**不是 Android/Filament 真机验收**。

---

## 3. 实拍证据（本轮流水线产物）

- 手机竖屏五联图（用户看到并认可的那张）：https://aka.doubaocdn.com/s/PwYXE6UQYp
- 桌面五联图：https://aka.doubaocdn.com/s/5biaxzc1H8
- 演示视频：金 https://aka.doubaocdn.com/s/PvQjL9oHp1 ｜ 木 https://aka.doubaocdn.com/s/dpZQbaRn7W ｜ 水 https://aka.doubaocdn.com/s/zZAjRVmVBq ｜ 火 https://aka.doubaocdn.com/s/761sVjphXP ｜ 土 https://aka.doubaocdn.com/s/QEVhXee1EK

---

## 4. 复现流程

目录结构（本地 `vfx-qi-v1/`）：`preview/qi-v4.html`（=本目录解码后的模板）、`config/vfx_roots.json`、`tools/vfx_pipeline.py`。

```bash
python3 tools/vfx_pipeline.py build                 # 配置注入模板 → dist/qi-v4.html
python3 tools/vfx_pipeline.py shot                  # 五行×双端 10 张图
python3 tools/vfx_pipeline.py video --frames 14     # 五行各一条 mp4
python3 tools/vfx_pipeline.py all --frames 14       # 全流程 build→shot→video→publish→report
```

依赖：python3 + playwright + `/usr/local/bin/chromium`（`--no-sandbox --disable-gpu --enable-unsafe-swiftshader`）+ ffmpeg + lark-cli（发布）。

---

## 5. 未完成 / 请青鸾定的事

- **未落到 Android / Filament**：当前是 WebGL2 实时样张，着色器可平移为 GLSL → Filament `.mat`；是否由青鸾接进 `render3d/` 请定。
- Effekseer `.efkefc` 无头导不出（Linux 无 Save 对话框），已弃。
- 只做了「打坐引气入体」；护体随行 / 灵气外放 / 命中破坏三支未做。
- 木灵根丹田芯略偏亮薄荷白、火灵根 sat 1.5 贴线（余量 0.03–0.05），可选 `glowK` 收一档，未改。
- 视频帧数 14 帧/2.4s（软件渲染下逐帧慢），只作动态示意，未做 60fps 录屏。
