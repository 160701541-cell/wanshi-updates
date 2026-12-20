# v6.5 源码分片还原说明

本目录为《万世》VFX 样张 v6.5 的全量工作源码（xz 压缩 + base64 切片）。`dist/qi-v4.html` 是 build 产物，不入仓。

## 一键还原

```bash
cd payload
bash restore.sh
```

`restore.sh` 会把分片拼接解码到 `restored/`，然后执行 `sha256sum -c SHA256SUMS`；3 项应为 `OK`。

## 分片说明

- `qi-v4.html.xz.b64.part01..10` → `restored/qi-v4.html`（154661 B）
- `vfx_pipeline.py.xz.b64.part01..02` → `restored/vfx_pipeline.py`（32462 B）
- `vfx_roots.json.xz.b64.part01` → `restored/vfx_roots.json`（6014 B）
- `SHA256SUMS`：对应上述 3 个文件的 SHA-256
- `restore.sh`：拼接 + 解码 + 校验脚本

## 手动还原（若不用脚本）

```bash
cat qi-v4.html.xz.b64.part01 qi-v4.html.xz.b64.part02 qi-v4.html.xz.b64.part03 \
    qi-v4.html.xz.b64.part04 qi-v4.html.xz.b64.part05 qi-v4.html.xz.b64.part06 \
    qi-v4.html.xz.b64.part07 qi-v4.html.xz.b64.part08 qi-v4.html.xz.b64.part09 \
    qi-v4.html.xz.b64.part10 | base64 -d | xz -d > qi-v4.html
cat vfx_pipeline.py.xz.b64.part01 vfx_pipeline.py.xz.b64.part02 | base64 -d | xz -d > vfx_pipeline.py
cat vfx_roots.json.xz.b64.part01 | base64 -d | xz -d > vfx_roots.json
```

## 分片清单（git blob SHA）

| 文件 | 字节 | blob SHA |
|---|---|---|
| `qi-v4.html.xz.b64.part01` | 5801 | `18a17d2e95ca222de2ad55e4d9b7afb10974948c` |
| `qi-v4.html.xz.b64.part02` | 5801 | `6122b3e8f2b7fdd0056e1ef33158987187e5e9f0` |
| `qi-v4.html.xz.b64.part03` | 5801 | `150a9ccc4167d71576a20ca8a651584d4834f50d` |
| `qi-v4.html.xz.b64.part04` | 5801 | `98a159710cd100fa5c6a41ce2af7562e163f431c` |
| `qi-v4.html.xz.b64.part05` | 5801 | `a9995038ea8d88bf5d8c3a70ec756d14cfdc17cd` |
| `qi-v4.html.xz.b64.part06` | 5801 | `152650738d6c30447c6d38981949b18ad771aa42` |
| `qi-v4.html.xz.b64.part07` | 5801 | `b58e261f6edd3e76bea0ea7f044b88584c7579c4` |
| `qi-v4.html.xz.b64.part08` | 5801 | `7c4d8cd7a7cf1fe9d5d2b2ea34da12648af6a7db` |
| `qi-v4.html.xz.b64.part09` | 5801 | `7849c170905dc3419e981969a90ad046a88d2dc0` |
| `qi-v4.html.xz.b64.part10` | 2789 | `0ac981e742b0d3ed6655976d4993a401abd80cae` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `SHA256SUMS` | 267 | `070dcb6561bb714c131c094e08cf4c8cc355eb6e` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1773 | `6f6ff991b846a13b784767f3d72c876348f33259` |

## 使用

还原后目录结构对应工作目录：

```
vfx-qi-v1/
├── preview/qi-v4.html      ← restored/qi-v4.html
├── tools/vfx_pipeline.py   ← restored/vfx_pipeline.py
├── config/vfx_roots.json   ← restored/vfx_roots.json
```

执行 `python3 tools/vfx_pipeline.py build` 生成 `dist/qi-v4.html`，再 `shot / hitseq / publish / report`。
