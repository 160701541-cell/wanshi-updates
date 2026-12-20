# vfx-qi-v6.1 payload 还原说明

## 一键还原

```bash
cd wan-shi-android/docs/design/vfx-qi-v6.1/payload
bash restore.sh
# 输出 restored/{qi-v4.html,vfx_pipeline.py,vfx_roots.json} 并自动执行 sha256sum -c SHA256SUMS
```

实测（从远端 `main` 强制拉取后执行）：3 项全部 `OK`。

## 目标文件 SHA-256

| 文件 | 字节 | SHA-256 |
|---|---:|---|
| restored/qi-v4.html | 138974 | bc66da29373272a733600cc544dea0866ea9425f85b7fbe4740c5eaeae061b30 |
| restored/vfx_pipeline.py | 27484 | 4ce8828fc68a4f59b73defba7260627c892a1f8982074bdd32ddceb6a03a1c3b |
| restored/vfx_roots.json | 7363 | 67972e8500736200f6882f8fd39e8d94b9c77fb0df3fc376c82845f2395fb078 |

## 分片清单（git blob sha / 字节）

| 文件 | 字节 | blob sha |
|---|---:|---|
| qi-v4.html.xz.b64.part01 | 5801 | 2afb93e23a4fbe4a1b357080a8fdc497fe7f9beb |
| qi-v4.html.xz.b64.part02 | 5801 | aa499121f2dc9cd5985234ee8736959c7dc0957b |
| qi-v4.html.xz.b64.part03 | 5801 | b152471292e100683e2bd93cf9f2d2f7ff4ed5ec |
| qi-v4.html.xz.b64.part04 | 5801 | cc002a5f92e0742bdc85d9a569566b483a582efe |
| qi-v4.html.xz.b64.part05 | 5801 | f66ce127921ee8ba819554bc3f11c78843b50786 |
| qi-v4.html.xz.b64.part06 | 5801 | c6ea8b5014254cccb7f002e2f3821551a885c904 |
| qi-v4.html.xz.b64.part07 | 5801 | 17f225322ee30cdbc4eff3e6a62a0ccbf2795c6b |
| qi-v4.html.xz.b64.part08 | 5801 | 0428abfefb2f19889f26d384044fb31ca299e298 |
| qi-v4.html.xz.b64.part09 | 2761 | 78213b80b5cff3fad5a772f3e0ae571b83549e15 |
| vfx_pipeline.py.xz.b64.part01 | 5801 | 4275c55cc2f74cdc6aff294a04cb56d77458b289 |
| vfx_pipeline.py.xz.b64.part02 | 2713 | f105516a9c119572282e9c99211bb66b50849cd1 |
| vfx_roots.json.xz.b64.part01 | 1777 | 5418c3a5614c7c01bef1f4307a57bfa575dd71dd |
| restore.sh | 643 | 421ad2e04b5e52c7792b085ccc6b5728c78ee1e3 |
| SHA256SUMS | 267 | e66007f4459290c9667e6c8398c6ce101eecdda1 |

## 对应版本

- 线上样张：https://4kgh9amup98qg.doubao.link/app/app_17m7ed11fbx ，release `7721269881111858123`（v6.1，灵击命中支线）。
- 仍为 WebGL2 单文件样张，未落 Android / Filament、无真机验收。
