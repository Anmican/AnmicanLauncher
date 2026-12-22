# TODO

## Android JVM 堆大小

- [ ] 研究更适合 Android 设备的堆大小计算方式。Minecraft 26.4 将默认堆参数从 `-Xms` 和 `-Xmx` 改为 `-XX:ErgoHeapSizeLimit=4G` 和 `-XX:MaxRAMPercentage=25`。目前启动器将两种格式统一为自己计算的 `-Xms` 和 `-Xmx`。后续在小内存设备上实测 JVM 识别的 RAM 基数，再比较固定堆上限和比例策略。[26.4 版本元数据](https://piston-meta.mojang.com/v1/packages/f28593f100192e4ff35c66734d29aad86fc7afd8/26.4.json)

## Game Bridge

- [ ] 可选通过 Java Agent 注入游戏内安全区边距（适配 F3 与原生界面），供原版或好友联机等无反作弊限制场景配合 0 px 全屏留白使用，保留外部 `sidePadding` 作为兼容兜底。

## 跨实例共享原版客户端

- [ ] 考虑将同版本的原版 `client.jar` 放到公共目录供多个实例共享，以节省存储空间。

## 游戏 Activity 独立任务

- [ ] 研究 `MainActivity` 的 `singleTop`、`GameActivity` 的 `singleTask` 和 `FLAG_ACTIVITY_NEW_TASK` 如何与 `taskAffinity` 一起影响任务归属。评估让游戏拥有独立任务，并验证近期任务、返回键、重复启动游戏和游戏运行时接收分享的行为。[Android 任务与返回栈](https://developer.android.com/guide/components/activities/tasks-and-back-stack)
