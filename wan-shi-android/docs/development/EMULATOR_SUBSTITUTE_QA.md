# 模拟器替代验收（交付门禁）

背景：云端 VM 无 KVM，Android Emulator 纯软件模拟不可行；用户手机无 WiFi，
不能无线调试真机。交付前验收改用 Robolectric 原生图形渲染：JVM 上真实
渲染 `MainActivity` 的 Compose 界面（与 APK 同一份代码、同一套存档编码），
语义树自动点按核心流程并截图六页。

## 运行

```bash
bash scripts/qa-emulator-substitute.sh
# 或手动：
gradle :app:testDebugUnitTest --tests "*EmulatorSubstituteQaTest*" \
  -Dwanshi.qa.out="$HOME/workspace/your_files/qa/emulator-substitute"
```

## 覆盖

- 六页截图：世界 / 地图 / 关系 / 行囊 / 纪事 / 设置（412×915dp，xhdpi）
- 对话防刷：首屏连点同一 NPC 6 次，断言出现赶人台词
- 晕倒：注入体力 0 存档进游戏，断言入口结算晕倒
- 地图旅行：地图页点目的地，断言到达反馈
- 开局：设置页「开启一段全新人生」打开身份池

## 局限（不能替代真机的部分）

真实 GPU 帧率/发热、触控手感、厂商 ROM 与系统字体差异、APK 安装流程、
后台时钟与通知。用户装机只做终验，界面形态与核心流程 bug 在此先清。

## 门禁规则

交付 APK 前本套件必须全绿，截图归档 `your_files/qa/emulator-substitute/`，
与 QA 报告一并交付；不绿不发包，不让用户当测试员。
