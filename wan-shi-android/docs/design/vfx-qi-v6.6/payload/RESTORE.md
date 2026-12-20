# v6.6 源码分片还原说明

本目录为《万世》VFX 样张 v6.6 的全量工作源码（xz 压缩 + base64 切片）。`dist/qi-v4.html` 是 build 产物，不入仓。

## 一键还原

```bash
cd payload
bash restore.sh
```

`restore.sh` 会把分片拼接解码到 `restored/`，然后执行 `sha256sum -c SHA256SUMS`；3 项应为 `OK`。

## 分片说明

- `qi-v4.html.xz.b64.part01..10` → `restored/qi-v4.html`（159035 B）
- `vfx_pipeline.py.xz.b64.part01..02` → `restored/vfx_pipeline.py`（32462 B）
- `vfx_roots.json.xz.b64.part01` → `restored/vfx_roots.json`（6032 B）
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
| `qi-v4.html.xz.b64.part01` | 5801 | `50c4dd07ffb7119f7718c8cc2d90c46e9eecd541` |
| `qi-v4.html.xz.b64.part02` | 5801 | `6ef8b6b3c73aeea5431d42e8fd2aa92d8b61a0f2` |
| `qi-v4.html.xz.b64.part03` | 5801 | `98ca39f2cfbc54ec9f0501ebfb44ce6d5f3eec14` |
| `qi-v4.html.xz.b64.part04` | 5801 | `937bfb92f18d102909bc2eb3383ab6d91633c3fe` |
| `qi-v4.html.xz.b64.part05` | 5801 | `5d11825ab6fd9609f678e9f7fc91074a82c3ec7b` |
| `qi-v4.html.xz.b64.part06` | 5801 | `f652bf919faf6d962f9e3e5d038691ab6026c642` |
| `qi-v4.html.xz.b64.part07` | 5801 | `d7c3047430b61fc20a9798ac1b4903519b6c6747` |
| `qi-v4.html.xz.b64.part08` | 5801 | `29911c03a293e1ffa81689fb2ce54c4dd99a4f7e` |
| `qi-v4.html.xz.b64.part09` | 5801 | `9bdbb411f514fb3eb43d4ee8bde44e11f241c252` |
| `qi-v4.html.xz.b64.part10` | 4425 | `6184f64542cc558415566c9a4c7540ef87cc5e67` |
| `SHA256SUMS` | 267 | `51388841391565f2aa2d2b115b1d5545e9b89e48` |
| `restore.sh` | 669 | `a187f4eb5fd94a1ab40d5f5e1250f0e59ed40d04` |
| `vfx_pipeline.py.xz.b64.part01` | 5801 | `f12bbbad1caaabea7e7ef11fcbb0070da2a73196` |
| `vfx_pipeline.py.xz.b64.part02` | 3265 | `10745336280709704b14629ccd642e230cc60d3a` |
| `vfx_roots.json.xz.b64.part01` | 1777 | `c843fe5e6b18c9d587467cd922d5598a63373771` |

## 使用

还原后目录结构对应工作目录：

```
vfx-qi-v1/
├── preview/qi-v4.html      ← restored/qi-v4.html
├── tools/vfx_pipeline.py   ← restored/vfx_pipeline.py
├── config/vfx_roots.json   ← restored/vfx_roots.json
```

执行 `python3 tools/vfx_pipeline.py build` 生成 `dist/qi-v4.html`，再 `shot / hitseq / publish / report`。
