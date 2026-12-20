# v6.7 源码分片还原说明

本目录为《万世》VFX 样张 v6.7 的全量工作源码（xz 压缩 + base64 切片）。`dist/qi-v4.html` 是 build 产物，不入仓。

## 一键还原

```bash
cd payload
bash restore.sh
```

`restore.sh` 会把分片拼接解码到 `restored/`，然后执行 `sha256sum -c SHA256SUMS`；3 项应为 `OK`。

## 分片说明

- `qi-v4.html.xz.b64.part01..10` → `restored/qi-v4.html`（161893 B）
- `vfx_pipeline.py.xz.b64.part01..02` → `restored/vfx_pipeline.py`（32462 B）
- `vfx_roots.json.xz.b64.part01` → `restored/vfx_roots.json`（6052 B）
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
| `qi-v4.html.xz.b64.part01` | 5801 | `66f2051e1266b93dd5bb4586e90d40eb5ca086d8` |
| `qi-v4.html.xz.b64.part02` | 5801 | `e1308db432fb092338a2f4b8d627d6ec8228296e` |
| `qi-v4.html.xz.b64.part03` | 5801 | `640a38ae40dfe93213d86fd3ddbe5ef503163dcc` |
| `qi-v4.html.xz.b64.part04` | 5801 | `e42129b0bc16b567f863d38c67a30837cb53572c` |
| `qi-v4.html.xz.b64.part05` | 5801 | `ffe7a4ae6e4c89b9e5efd38c3c6ca9ee468617dd` |
| `qi-v4.html.xz.b64.part06` | 5801 | `26017134c3ca627dd3f268c1d7904a592df4e0ec` |
| `qi-v4.html.xz.b64.part07` | 5801 | `35caf7e742fdd358a6e7436253f1db08b686799f` |
| `qi-v4.html.xz.b64.part08` | 5801 | `c3612f7e3797f05228bf7b2970de867c48c55374` |
| `qi-v4.html.xz.b64.part09` | 5801 | `28b5c9ee63fab8d4df568fa83bdb7cb26045b909` |
| `qi-v4.html.xz.b64.part10` | 5449 | `c9c2e891d0a77254896bab9afa27d9af5685e082` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1785 | `335e09a9862e027bc86ebffbd6ca68513aa80960` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `SHA256SUMS` | 267 | `bbf4df00cd9d5ddb8d1784ba5233d7ebf6cf1726` |

## 使用

还原后目录结构对应工作目录：

```
vfx-qi-v1/
├── preview/qi-v4.html      ← restored/qi-v4.html
├── tools/vfx_pipeline.py   ← restored/vfx_pipeline.py
├── config/vfx_roots.json   ← restored/vfx_roots.json
```

执行 `python3 tools/vfx_pipeline.py build` 生成 `dist/qi-v4.html`，再 `shot / hitseq / publish / report`。
