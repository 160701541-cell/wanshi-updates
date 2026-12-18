# UI/闪退线定位与施工（2026-12-18 20:47 青鸾）

基线：远端 main `3bb7c38`，热更新 manifest v0.4.30/code52（本批不升版、不改 manifest，待整批出包）。
证据来源：真机九图证据包（v0.4.28/code50，一加 Ace 5 Pro，19时白地面批0/50、19时全黑、21时紫地面批0/50）+ 远端源码审计。无新真机截图，不宣称修好。

## 场景消失白/紫/黑定位（F7）

批数 0/50 的口径：`RenderDrawStats.fresh()` 过期（>2 秒未发布）后 HUD 回退 Canvas 批数 0 与写死预算 50。满配档预算应为 160，显 50 本身证明 Filament 统计已断流。FPS `--` 为 1 秒窗口样本 <2。两者同现 = 控制器未发布或村落未加载，不是单纯光照问题。地面纯色 = 只剩 Skybox/天空穹顶，颜色随时辰变：19 时暖白、21 时紫蓝、深夜黑。

审计确认的代码级根因候选（均已施工，未真机复现验证）：

1. **teardown 不完整**：`VillageFilamentController.stop()` 只销毁村落/建筑/演员，植被/天空/降水/雾资产、太阳/月亮/环境/灯笼实体、Skybox 全漏，且先销毁 materialProvider 再销毁 assetLoader。切全屏页/旋转每次 stop 都带残留资源 `engine.destroy()`，native 闪退与场景消失同源候选。已改完整顺序销毁并置空全部句柄。
2. **Skybox 泄漏**：`updateSun()` 每换时辰/天气新建 Skybox 从不销毁旧的。已持有句柄并 `destroySkybox` 旧的。
3. **村落/外观竞态丢弃**：后台生成完成时若控制器未创建或刚重建，`controller[0]?.pendingVillage` 直接丢弃，空场景永不恢复。已改状态持有 + 控制器创建时补喂。
4. **基础层加载失败静默**：`loadAsset` 返回 null 时旧版照常置 villageKey 继续，只剩纯色天空。已明确 `failed` 走 Canvas 回退并落诊断。
5. **统计断流无诊断**：swapChain 为 null 时旧版静默 return。已如实发布 0+本档预算，渲染心跳（backend/villageLoaded/buildings/actors/skyKey/hour/weather/batches/budget/swapChain/surface/failed）节流 5 秒落盘，闪退弹窗与一键反馈带出。

未排除：Vulkan 驱动挂死（beginFrame/native 阻塞主线程）——本批靠心跳诊断区分：下次复现复制 WS-RENDER/WS-CRASH 码，含 backend 与最后心跳状态即可判定。未拿到新码前不称根因已定。

## 闪退日志 bug 码（F6）

已在 v0.4.30 进包：ApplicationExitInfo（native/ANR/OOM/资源超限）+ Java 堆栈落盘 + 重进弹窗一键复制。本批补：

- 指纹归一化：pss/rss/status/线程名/行号不进哈希，同根因同码（旧版同一闪退每次换码）。
- trace 有界读 3000 字符（旧版 `readText()` 全量进内存，ANR trace 可达 MB 级有 OOM 风险）；弹窗改 IO 线程异步加载，不堵首帧。
- 异常后已正常退出过不再弹旧闪退；已看过的旧崩溃不再冒充本次反馈分类。
- 新增 `WS-RENDER-*` 类别：场景消失形态诊断自动分类，报告含渲染诊断行。
- 崩溃 handler 安装幂等，Activity 重建不叠链。

## 全屏 UI/HUD/UX

F1–F5 已在 v0.4.29/v0.4.30 进包（调试双框 154/176、菜单/控制面板限高可滚、浮签 56% 居中、任务条 360dp、底栏热区 ≥48dp，源码复核存在）。本批补：任务条热区 ≥44dp、新人生弹窗正文限高 320dp 防横屏溢出、闪退弹窗正文限高 300dp 可滚可选中复制、复制/关闭按钮 ≥56/48dp。

## 未完成

- 本批未升版未热更新，manifest 仍 v0.4.30/code52；待 CI 单测日志 + 模拟器截图 + 整批出包（APK 先传读回、manifest 最后）+ 用户真机判定。
- F6 根因未定：等真机复现复制 bug 码按堆栈/诊断定位。
- F7 未销项：等新包真机 19/21 时复测 + 模拟器截图对照。
- QA 80/90、全局 17% 未变。
