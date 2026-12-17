# TODO

## Android JVM 堆大小

- [ ] 研究更适合 Android 设备的堆大小计算方式。Minecraft 26.4 将默认堆参数从 `-Xms` 和 `-Xmx` 改为 `-XX:ErgoHeapSizeLimit=4G` 和 `-XX:MaxRAMPercentage=25`。目前启动器将两种格式统一为自己计算的 `-Xms` 和 `-Xmx`。后续在小内存设备上实测 JVM 识别的 RAM 基数，再比较固定堆上限和比例策略。[26.4 版本元数据](https://piston-meta.mojang.com/v1/packages/f28593f100192e4ff35c66734d29aad86fc7afd8/26.4.json)

## Overlay 内置控件交由控件包管理

- [ ] 将快捷栏、软键盘按钮、菜单悬浮鼠标、Overlay 设置按钮等内置控件交由控件包统一声明位置、样式与显示时机，启动器不再硬编码管理它们的可见性。
- [ ] 明确第三方 Zalith v12 布局包未声明扩展内置控件时的兼容与兜底策略。

## 客户端状态桥接（Unix Domain Socket）

- [ ] 在启动器侧实现基于应用私有目录 Unix Domain Socket（NDJSON）的客户端状态接收端，接入 `OverlayUiState` 以精细识别主界面、ESC 暂停、容器等界面状态与真实 GUI Scale。
- [ ] 提供默认关闭、带反作弊与崩溃日志风险提示的可选 Java Agent 开关（启动前检查 JRE 是否包含 `java.instrument` / `libinstrument.so`）。
- [ ] 对接独立开源的只读状态桥接 Mod（Fabric / NeoForge 26.3+，可发布至 Modrinth），与 Java Agent 复用同一套 Unix Domain Socket 协议。

## 适配 TouchController

- [ ] 适配 TouchController 模组作为带模组加载器场景下的可选触控与 Overlay 方案，并在合适位置向有需要的玩家提供引导。

## 跨实例共享原版客户端

- [ ] 考虑将同版本的原版 `client.jar` 放到公共目录供多个实例共享，以节省存储空间。

## 游戏 Activity 独立任务

- [ ] 研究 `MainActivity` 的 `singleTop`、`GameActivity` 的 `singleTask` 和 `FLAG_ACTIVITY_NEW_TASK` 如何与 `taskAffinity` 一起影响任务归属。评估让游戏拥有独立任务，并验证近期任务、返回键、重复启动游戏和游戏运行时接收分享的行为。[Android 任务与返回栈](https://developer.android.com/guide/components/activities/tasks-and-back-stack)
