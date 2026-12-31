# Anmican Launcher

[English](README.md) | 简体中文

在 Android-arm64 上用**原生 Vulkan** 跑 Minecraft Java 的启动器

> **NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**
>
> 非 Minecraft 官方产品。未经 Mojang 或 Microsoft 认可，与两者没有关联。

## 快速上手（玩家向）

[玩家上手指南](docs/player-guide.md) 介绍了首次启动、触摸手势、控制布局和常见问题排查。

1. **选包安装**：普通玩家直接下载 `Anmican.apk`（已内置 OpenJDK 25 与 LWJGL）；骁龙设备若系统驱动异常，换用 `Anmican-withTurnip.apk`。
2. 在首页点「安装游戏」，选择 **Minecraft 1.20 及以上版本**（原版、Fabric 或 NeoForge）或 Modrinth 整合包。已有 `.mrpack` 文件可点「从文件导入」。
3. 点击首页账号卡片添加离线账号或登录 Microsoft 账号。
4. 启动器自动选择下载源，在后台同步内置组件并检测 Java 和 Vulkan。
5. 在首页点击「启动游戏」。有多个版本时，可左右滑动封面切换，或点击封面进入版本库，点一次卡片查看详情，再点一次切换。

启动器默认跟随系统语言，支持简体中文和英文。Android 13 及以上可在「设置 → 启动器设置 → 启动器语言」单独切换。同一页的「游戏语言」用于设置 Minecraft 的语言。

首次创建配置时，系统语言为中文则默认游戏语言为 `zh_cn`，其他语言为 `en_us`。之后切换系统或启动器语言不会改写该设置，也不会覆盖已有的游戏选项。

## 支持范围

| 项         | 要求          | 为什么                                                                         |
| ---------- | ------------- | ------------------------------------------------------------------------------ |
| 游戏版本   | 1.20 及以上版本 | 从 26.3 Snapshot 4 起使用 SDL3 与 Vulkan，此前的版本使用 GLFW 与 MobileGlues。 |
| Java       | **25**        | 26.1 起官方要求 Java 25。                                                      |
| ABI        | **arm64-v8a** | 项目目前目标                                                                   |

- 启动器目前最低支持 Android 11
- 使用 GLFW 的版本需要单独安装官方 [MobileGlues 插件 APK](https://github.com/MobileGL-Dev/MobileGlues-release/releases)，安装后返回启动器即可。Vulkan 版本无需安装此插件。
- 启动器暂不支持测试版
- Vulkan 兼容性取决于设备与驱动，可在启动器「设置 → Vulkan 驱动」中检测系统或自定义驱动

> 作者目前只测试过骁龙设备，尚未验证 Mali GPU 的兼容性。部分设备或许可使用 PanVK Kbase。如遇问题，欢迎提交 Issue。

## 安装包

默认安装包 `Anmican.apk` 内置 OpenJDK 25 和 LWJGL。所有安装包均内置 JNA Dispatch。
Turnip 默认单独分发。

| 分类         | 包含内容                    | 用途                                   |
|--------------|-----------------------------|----------------------------------------|
| Java 运行时  | OpenJDK 25（arm64）         | 运行 Minecraft Java                    |
| 游戏原生组件 | LWJGL、JNA、SDL3、GLFW            | 提供图形、窗口、输入和音频等支持       |
| 候选图形驱动 | 驱动加载组件、可选的 Turnip | 为兼容设备提供系统驱动之外的选择       |

### 安装包命名方式

默认包叫做`Anmican.apk`，根据打包内容添加后缀，不内置 JRE 的会加上 `-noJRE`，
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

## 许可证

项目采用MPL-2.0开源协议。
内置及随包分发的第三方组件各自适用其原有许可证，对应声明随 APK 保留在 `assets/licenses/` 与运行时 `legal/` 目录中。

## 使用的项目

### Anmican 项目

- [AndroidJre-build](https://github.com/Anmican/AndroidJre-build) 提供 Android 版 Java 运行时。
- [AndroidLWJGL-build](https://github.com/Anmican/AndroidLWJGL-build) 提供 LWJGL 所需的原生库。
- [AndroidGLFW-build](https://github.com/Anmican/AndroidGLFW-build) 为使用 GLFW 的游戏版本提供 Android 窗口与输入支持。
- [libadrenotools](https://github.com/Anmican/libadrenotools) 用于在无需 root 的情况下加载自定义 Vulkan 驱动。

### 第三方组件

- [SDL3](https://github.com/libsdl-org/SDL) 提供窗口、输入和音频支持。
- [Mesa Turnip](https://github.com/The412Banner/Banners-Turnip/releases/tag/v26.3.0-20261015-r7)：为兼容的 Adreno 设备提供候选开源 Vulkan 驱动。
- [MobileGlues](https://github.com/MobileGL-Dev/MobileGlues-release) 是单独安装的 OpenGL 兼容插件。
- [Material Symbols](https://github.com/google/material-design-icons) 提供启动器界面图标。

Gradle 依赖与具体版本配置见 [版本目录](gradle/libs.versions.toml) 及各模块的 `build.gradle.kts`。

## 致谢

感谢以下项目为启动器提供设计参考。

- [PCL](https://github.com/Meloong-Git/PCL)：参考了 BMCLAPI 镜像规则及部分下载与启动流程设计。
- [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android)：参考了应用进程内启动 JVM 的思路。
