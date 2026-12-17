# 音频系统一期说明

## 调度核心
- AudioDirector 管理音景切换、环境层、音乐层、分类混音、事件去重、暂停/恢复和释放。
- 所有平台后端调用通过串行 Executor，避免同步 GameEventBus listener 执行音频解码。
- 有界事件去重只对有明确 detail token 的事件启用，重复脚步等空 detail 事件不会被整日吞掉。
- AudioCueCatalog 统一登记 15 个 cue 和 4 种音景。

## Android 后端
- SoundPool：短音效与循环环境声，按 cue 限制最大并发。
- MediaPlayer：场景音乐。
- 资源缺失时安全返回 false，不崩溃。
- 场景切换停止旧环境声与音乐，恢复前台时重建当前场景。

## 当前资源状态
仓库目前没有对应的 `res/raw` 音频文件；因此后端与资源清单已经就绪，但**目前不会产生真实可听的游戏音频**。需要后续提供原创或授权的环境声、音效和音乐文件，再进行真机混音/焦点/生命周期验收。

## 尚未完成
- 无原始音频素材；无真实可听的最终交付。
- 已为 GameEventBus 增加可释放 Subscription 句柄；AudioDirector.attachToEvents() 可订阅，close() 自动解绑。
- 尚未完成 Android 编译、真机音频焦点、后台恢复和资源内存压力测试。
