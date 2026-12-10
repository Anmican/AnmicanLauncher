# TODO

## JNA 原生库从 Maven Central 下载

目前构建从 `AndroidJna-dispatch` 获取 JNA ZIP，用户可在「设置 → 游戏原生库」导入。启动器已经按实例的 `net.java.dev.jna:jna` 依赖版本和组件清单的 `compatibleVersions` 选择库，并设置 `jna.boot.library.path`。当前内置 ZIP 使用官方 5.19.1 Android AAR 中的 ARM64 二进制，清单声明兼容 `5.17.0`、`5.19.1` 和 `5.19.1-mojang`。[构建配置](build-logic/src/main/kotlin/Natives.kt) · [原生库匹配](app/src/main/java/org/anmican/launcher/components/natives/RuntimeNativePackages.kt) · [JVM 参数](app/src/main/java/org/anmican/launcher/game/launch/JvmArguments.kt)

- [ ] 后续在「游戏原生库」提供 JNA 下载入口。按实例需要的 JNA 版本选取经过验证的上游 AAR，从 Maven Central 下载并校验摘要，提取 `jni/arm64-v8a/libjnidispatch.so`，复用现有 natives 安装、版本匹配和加载逻辑。以后新增 JNA 版本可直接走这个入口，省去发布 `AndroidJna-dispatch` ZIP 的步骤。[JNA 的 Android AAR 构建定义](https://github.com/java-native-access/jna/blob/5.19.1/build.xml#L3186-L3236)
- [ ] 为 `5.19.1-mojang` 这类游戏侧版本保留显式、已验证的上游版本映射。验证 Minecraft 26.3 和使用不同 JNA 版本的实例能加载对应原生库，并覆盖下载失败、缺少映射和已有兼容 ZIP 的情况。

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
- [ ] 盘点游戏运行期间启动器可以对同一实例进行的操作，包括修改设置、改名、删除和修复。当前启动器在打开游戏 Activity 前释放实例锁，游戏会话持有 JRE、Vulkan 和原生库的使用锁。评估由游戏会话在运行期间持有实例锁，以及哪些改动可保存并在下次启动生效。
