# Anmican Launcher

在 Android-arm64 上用**原生 Vulkan** 跑 Minecraft Java 的启动器

> **NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**
>
> 非 Minecraft 官方产品。未经 Mojang 或 Microsoft 认可，与两者没有关联。

支持游戏版本安装与修复、环境检测和游戏日志查看，可通过官方源或 BMCLAPI 下载游戏资源。

## 支持范围

| 项         | 要求          | 为什么                                                                         |
| ---------- | ------------- | ------------------------------------------------------------------------------ |
| 游戏版本   | **≥ 26.3**    | 26.2 起才有官方 Vulkan 后端，26.3 抛弃 GLFW 转向使用对 Android 更友好的 SDL3。 |
| Java       | **25**        | 26.1 起官方要求 Java 25。                                                      |
| ABI        | **arm64-v8a** | 项目目前目标                                                                   |

- 启动器最低支持 Android 11。
- 启动器暂不支持测试版；版本筛选统一由 [SupportedVersions](app/src/main/java/org/anmican/launcher/version/SupportedVersions.kt#L4) 执行。
- Vulkan 兼容性取决于设备与驱动，可先使用独立的 [VulkanProbe](vulkanprobe/README.md) 检测系统驱动。


## 安装包内容

默认分发包 `Anmican.apk` 内置 OpenJDK 25、LWJGL 和 JNA 压缩包，以及 SDL Android glue 和 Vulkan 驱动加载组件。Turnip 默认单独分发。
启动时通过 Minecraft 官方 `--graphicsBackend vulkan` 参数选择原生 Vulkan，不改写实例的图形偏好设置。

| 分类         | 包含内容                    | 用途                                   |
|--------------|-----------------------------|----------------------------------------|
| Java 运行时  | OpenJDK 25（arm64）         | 运行 Minecraft Java                    |
| 游戏原生组件 | LWJGL、JNA、SDL3            | 提供图形、窗口、输入和音频等支持       |
| 候选图形驱动 | 驱动加载组件、可选的 Turnip | 为兼容设备提供系统驱动之外的选择       |

Minecraft 客户端、游戏依赖与资源由启动器在安装所选版本时下载。

## 使用前准备

安装后在设置 → JRE 管理中导入内置运行时，或导入独立的 Android arm64 OpenJDK 25 包，检测通过后选择使用。
在设置 → 游戏原生库中导入内置或适配的 LWJGL 和 JNA ZIP。
在 Vulkan 驱动管理中检测并选择系统驱动或导入的 arm64 `.so`，驱动必须检测通过才能选择。
游戏数据保存在共享存储的 `Anmican/.minecraft/`，安装或启动前需授予所有文件访问权限（仅用于访问该目录）。
卸载启动器会保留该目录中的存档、配置和资源包。

## 已知问题

> 已知问题并非待解决问题；如有需要，请提交 Issue。

- **游戏朗读功能（Narrator）不可用**: NarratorLinux 依赖的 Flite 尚未提供。
- **空白处双指同时按下可能打断长按挖掘**: 在游戏空白处单指长按挖掘时，若第二根手指同时落在空白处（`POINTER_DOWN`），会先释放已按下的鼠标键；需要边移动边挖掘时可使用摇杆或悬浮左键按钮。

## 开发与构建

从源码构建或打包请见[构建与分发指南](build-logic/README.md#构建与分发)。各模块的实现入口见下表。

| 模块                                 | 职责                           |
| ------------------------------------ | ------------------------------ |
| [app](app/README.md)                 | 启动器界面、版本安装与游戏启动 |
| [lib-jre](lib-jre/README.md)         | Java 运行环境与 JVM 启动支持   |
| [lib-vulkan](lib-vulkan/README.md)   | Vulkan 驱动加载与兼容性检测    |
| [vulkanprobe](vulkanprobe/README.md) | 独立的设备与驱动检测工具       |

阅读代码可先从各模块 README 的“代码导航”进入。`design/` 用于记录~~无厘头的~~设计决策。

### 模块如何协作

JRE 与 Vulkan 的安装目录、组件记录、选择、删除保护和使用锁由 app 统一管理。
lib-jre 负责 JRE 解包、目录校验和 JVM 入口；lib-vulkan 负责驱动校验、加载与检测。

导入时，app 创建临时目录，调用对应库处理和校验文件，再提交安装；失败时清理临时目录。
检测时，app 创建一次性的 `:probe` 进程调用库，接收结果后结束进程。
运行游戏时，app 在 `:game` 进程准备参数、窗口和驱动，再调用 lib-jre 启动 JVM；游戏结束后回收该进程。

组件管理细节见 [app 组件目录](app/src/main/java/org/anmican/launcher/components/README.md)，
游戏启动实现见 [app README](app/README.md#启动)。各目录的 README 说明本目录的功能与接口，跨模块关系在此概述。

## 许可证

项目采用MPL-2.0开源协议。
内置及随包分发的第三方组件各自适用其原有许可证，对应声明随 APK 保留在 `assets/native-licenses/`、`assets/licenses/` 与运行时 `legal/` 目录中。

## 致谢

感谢以下开源项目与组件为本项目提供的设计参考或底层支持：

- [PCL](https://github.com/Meloong-Git/PCL)：参考了 BMCLAPI 镜像规则及部分下载与启动流程设计。
- [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android)：参考了应用进程内启动 JVM 的思路。
- [ZalithLauncher2](https://github.com/ZalithLauncher/ZalithLauncher2)：控制层兼容其 v12 布局格式，并参考了快捷栏手势交互设计。
- [libadrenotools](https://github.com/Anmican/libadrenotools) 与 [liblinkernsbypass](https://github.com/bylaws/liblinkernsbypass)（BSD-2-Clause）：无 root 加载自定义 Vulkan 驱动。
- [Mesa Turnip](https://github.com/The412Banner/Banners-Turnip/releases/tag/v26.3.0-20261015-r7)：为兼容的 Adreno 设备提供候选开源 Vulkan 驱动。
- [AndroidLWJGL](https://github.com/yuyi2439/AndroidLWJGL)、[SDL3](https://github.com/libsdl-org/SDL/releases/tag/release-3.4.22)（zlib）与 [Material Symbols](https://github.com/google/material-design-icons)（Apache-2.0）：提供游戏运行所需的原生图形、窗口输入、音频、JNI 桥接及界面图标。

Gradle 依赖与具体版本配置见 [版本目录](gradle/libs.versions.toml) 及各模块的 `build.gradle.kts`。
