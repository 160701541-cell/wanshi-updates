# v6.0 源码入仓清单与还原说明（payload/）

本目录是 v6.0 **真正可还原的源码全量**：模板、流水线脚本、配置以 `xz -9e | base64` 分片入仓（大文件规避单次写入截断），另附 `restore.sh` 一键还原并校验。

## 一键还原（已在本地实测通过）

```bash
cd wan-shi-android/docs/design/vfx-qi-v6.0/payload
bash restore.sh                 # 还原到 ./restored/ 并自动 sha256sum -c
echo $?                        # 0 = 三个文件 hash 全匹配
```

也可手动还原：

```bash
cat qi-v4.html.xz.b64.part*   | base64 -d | xz -d > qi-v4.html
cat vfx_pipeline.py.xz.b64.part* | base64 -d | xz -d > vfx_pipeline.py
cat vfx_roots.json.xz.b64     | base64 -d | xz -d > vfx_roots.json
sha256sum qi-v4.html vfx_pipeline.py vfx_roots.json
```

## 文件与 SHA-256

### 1) 模板 `preview/qi-v4.html`（v6.0 源）
- 原文件：128032 B，sha256 `4ed36fa843a5351041c24e3c146ee7d0dccec79584bcebfeab65ec974cf2e3f2`
- xz 后 33968 B → base64 45292 B，拆 8 片（每片 ≤5800 B），`cat` 按文件名排序拼接即完整 base64

| 分片 | 字节 | git blob sha |
|---|---|---|
| qi-v4.html.xz.b64.part01 | 5800 | ade53533808ad15abb0b18feb386339d8078fbfd |
| qi-v4.html.xz.b64.part02 | 5800 | 264c3c5b5efdd4a52b03101f60ee1de529218d7d |
| qi-v4.html.xz.b64.part03 | 5800 | 01c48f9f4ef0bfa0f3850ad574b3aa841a88d080 |
| qi-v4.html.xz.b64.part04 | 5800 | 5566e2cf3798f1b56bbcb8a0074fee2762913bc3 |
| qi-v4.html.xz.b64.part05 | 5800 | a31a7df2ddff4c8484626a51dfc338672218a946 |
| qi-v4.html.xz.b64.part06 | 5800 | ad1be1f94b24db632b26eb5fe6a2041949f5ac64 |
| qi-v4.html.xz.b64.part07 | 5800 | d4a8840facc7bb96e4b2c9813c62054ca0044ed6 |
| qi-v4.html.xz.b64.part08 | 4692 | b521e556b40c737d002ab38c3da859b2b3d66b0d |

### 2) 流水线 `tools/vfx_pipeline.py`
- 原文件：22277 B，sha256 `47baef3450a7220a89354048dec08ee97c2ab97de2a28575550cc825775966e4`
- xz 后 5732 B → base64 7644 B，拆 2 片

| 分片 | 字节 | git blob sha |
|---|---|---|
| vfx_pipeline.py.xz.b64.part01 | 4000 | 0c0ae730fd1358d250ca73e9c92b089cf1fe3a39 |
| vfx_pipeline.py.xz.b64.part02 | 3644 | c874514b21d2f995df8c83546e10f1e8dbd526aa |

### 3) 配置 `config/vfx_roots.json`（v5.8 起未改，8 roots / 5 tiers / 46 tune）
- 原文件：7272 B，sha256 `bb8bf6d40f367b06c7253acee3b40a2c23d2e47f84f317ac17de0f990898d8a5`
- xz 后 1308 B → base64 1744 B，单文件 `vfx_roots.json.xz.b64`（git blob `4697a28d05793625527eb55827492ccde6abcb99`，b64 sha256 `d290018baf8784f3719310a2fde7d4ab48c71dda79a6fede5a6e05632547c23c`）

### 4) 未入仓的构建产物
- `dist/qi-v4.html`（131013 B，sha256 `930807bc7ced6b9268ffb03de7e8e53ff0b25249d6ced60a2847587d10a81e90`）不入仓：由模板 + 配置经 `python3 tools/vfx_pipeline.py build` 生成，避免两处真相。如需线上完全同体积产物，直接取 https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx 。

## 入仓提交（main）
1–8) `qi-v4.html.xz.b64.part01..08`：`db569224` / `2664fd82` / `815be0b0` / `505d11ee` / `3a2695e7` / `c0b87e77` / `7b8781e7` / `95d33617`
9–10) `vfx_pipeline.py.xz.b64.part01..02`：`126a22a2` / `703bdad9`
11) `vfx_roots.json.xz.b64`：`516bc463`
12) `restore.sh`：`436ee652`
每片写入后均回读 git blob sha 与本地 `git hash-object` 比对一致；本地把 11 片拼接还原后三个文件 sha256 全部匹配原始工作文件。

## 口径
- 仍是 WebGL2 单文件样张，**未落 Android / Filament、无真机验收**；v5.3–v6.0 均待用户验收。
- 模板依赖外部光效贴图（media.doubao.com 外链，见模板内 URL）；离线环境需自行替换贴图地址。
