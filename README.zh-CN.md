# Anmican Launcher

[English](README.md) | 简体中文

在 Android-arm64 上用**原生 Vulkan** 跑 Minecraft Java 的启动器

> **NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**
>
> 非 Minecraft 官方产品。未经 Mojang 或 Microsoft 认可，与两者没有关联。

## 快速上手（玩家向）

[玩家上手指南](docs/player-guide.md) 介绍了首次启动、触摸手势、控制布局和常见问题排查。

1. **选包安装**：普通玩家直接下载 `Anmican.apk`（已内置 OpenJDK 25 与 LWJGL）；骁龙设备若系统驱动异常，换用 `Anmican-withTurnip.apk`。
2. **安装版本**：在「版本库」安装 **MC 26.3 Snapshot 4 及以上版本**（支持原版 / Fabric / NeoForge，国内可在「设置 → 启动器设置」切 BMCLAPI）。
3. **账号设置**：在「首页」添加离线或微软账号。
4. **安装原生库**：在「设置 → 游戏原生库」导入内置 LWJGL 包，点击「下载 JNA」安装，或导入兼容的 JNA ZIP。
5. **检测环境**：按首页主按钮提示，在「设置」中检测并选中可用的 **Java 运行时** 与 **Vulkan 驱动**，随后即可启动。

启动器默认跟随系统语言，支持简体中文和英文。Android 13 及以上可在「设置 → 启动器设置 → 启动器语言」单独切换。同一页的「游戏语言」用于设置 Minecraft 的语言。

首次创建配置时，系统语言为中文则默认游戏语言为 `zh_cn`，其他语言为 `en_us`。之后切换系统或启动器语言不会改写该设置，也不会覆盖已有的游戏选项。

## 支持范围

| 项         | 要求          | 为什么                                                                         |
| ---------- | ------------- | ------------------------------------------------------------------------------ |
| 游戏版本   | **≥ 26.3 Snapshot 4**    | 26.2 起 MC 才有 Vulkan 后端，26.3 Snapshot 4 抛弃 GLFW 转向使用对 Android 更友好的 SDL3。 |
| Java       | **25**        | 26.1 起官方要求 Java 25。                                                      |
| ABI        | **arm64-v8a** | 项目目前目标                                                                   |

- 启动器目前最低支持 Android 11
- 启动器暂不支持测试版
- Vulkan 兼容性取决于设备与驱动，可在启动器「设置 → Vulkan 驱动」中检测系统或自定义驱动

> 作者目前只测试过骁龙设备，尚未验证 Mali GPU 的兼容性。部分设备或许可使用 PanVK Kbase。如遇问题，欢迎提交 Issue。

## 安装包

默认安装包 `Anmican.apk` 内置 OpenJDK 25 和 LWJGL，JNA 可从 Maven Central 下载。
Turnip 默认单独分发。

| 分类         | 包含内容                    | 用途                                   |
|--------------|-----------------------------|----------------------------------------|
| Java 运行时  | OpenJDK 25（arm64）         | 运行 Minecraft Java                    |
| 游戏原生组件 | LWJGL、JNA、SDL3            | 提供图形、窗口、输入和音频等支持       |
| 候选图形驱动 | 驱动加载组件、可选的 Turnip | 为兼容设备提供系统驱动之外的选择       |

### 安装包命名方式

默认包叫做`Anmican.apk`，根据打包内容添加后缀，不内置 jre/natives 的会加上 `-noJRE/-noNatives`，
同理，打包 Turnip 的会加上`-withTurnip`。
具体请参考 [分发包内容](build-logic/README.md#分发包内容)

## 注意事项

默认游戏内容（包括存档、mods）保存在 `/sdcard/Android/data/org.anmican.launcher/files/versions/` 下，
卸载启动器或清除启动器数据时默认目录内的内容会被系统移除。
清除应用数据或卸载前，请将重要存档备份到应用目录之外。原先自定义目录中的文件会保留在原处，启动器不再扫描这些目录。详见[玩家上手指南](docs/player-guide.md#4-存档位置备份与日志排查)。

## 已知问题

> 已知问题并非待解决问题；如有需要，请提交 Issue。

- **游戏朗读功能（Narrator）不可用**: NarratorLinux 依赖的 Flite 尚未提供。
- **空白处双指同时按下可能打断长按挖掘**: 在游戏空白处单指长按挖掘时，若第二根手指同时落在空白处（`POINTER_DOWN`），会先释放已按下的鼠标键；需要边移动边挖掘时可使用摇杆或悬浮左键按钮。

## 开发与构建

从源码构建或打包请见[构建与分发指南](build-logic/README.md#构建与分发)。提交改动前请阅读[贡献指南](CONTRIBUTING.md#贡献指南)。各模块的实现入口见下表。

| 模块                                 | 职责                           |
| ------------------------------------ | ------------------------------ |
| [app](app/README.md)                 | 启动器界面、版本安装与游戏启动 |
| [lib-jre](lib-jre/README.md)         | Java 运行环境与 JVM 启动支持   |
| [lib-vulkan](lib-vulkan/README.md)   | Vulkan 驱动加载与兼容性检测    |

阅读代码可先从各模块 README 的「代码导航」进入。

[design/](design/) 用于记录设计决策。

### 模块如何协作

JRE 与 Vulkan 的安装目录、组件记录、选择、删除保护和使用锁由 app 统一管理。
lib-jre 负责 JRE 解包、目录校验和 JVM 入口；lib-vulkan 负责驱动校验、加载与检测。

导入时，app 创建临时目录，调用对应库处理和校验文件，再提交安装；失败时清理临时目录。
检测时，app 创建一次性的 `:probe` 进程调用库，接收结果后结束进程。
运行游戏时，app 在 `:game` 进程准备参数、窗口和驱动，再调用 lib-jre 启动 JVM；游戏结束后回收该进程。

组件管理细节见 [JRE 与 Vulkan 管理](app/README.md#jre-与-vulkan-管理)，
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
