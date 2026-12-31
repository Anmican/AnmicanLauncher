# 构建组件

本文介绍[构建与分发](#构建与分发)，以及第三方组件如何进入构建并由各模块使用。

`build-logic` 是 Gradle included build，通过根
[settings.gradle.kts](../settings.gradle.kts#L1) 的 `pluginManagement` 引入。
它使用根版本目录统一依赖；Android 模块声明制品版本、文件名与 SHA-256，插件管理来源和处理规则。

## 构建与分发

在项目根目录运行 Gradle Wrapper。Gradle daemon 使用 JDK 25，Android 构建需要 SDK Platform 37、NDK 与
CMake。SDK 路径可通过 `local.properties` 的 `sdk.dir` 或 `ANDROID_HOME` 指定，由 AGP 查找。各模块不设置
`ndkVersion`，使用当前 AGP 的默认 NDK，由 AGP 管理其查找和安装。

```powershell
.\gradlew.bat :distDebug
.\gradlew.bat :distDev
.\gradlew.bat :distRelease
```

Release 与 Dev 需要先配置对应签名，Debug 默认使用 AGP 调试签名。Gradle 依赖和第三方组件缓存齐备后，可以在命令末尾加 `--offline`。

### 分发包内容

dist 系列任务将构建结果收集到`dist`。以下参数适用于三种构建类型（`:distDebug`、`:distDev`、`:distRelease`）。

| 参数                                      | 启动器 APK                    | 此次分发写入 `dist/common/` 的组件 |
|-------------------------------------------|-------------------------------|------------------------------------|
| 默认                                      | `Anmican.apk`                 | Turnip                             |
| `-PbundleJre=false`                       | `Anmican-noJRE.apk`           | 独立 JRE、Turnip                   |
| `-PbundleVulkan=true`                     | `Anmican-withTurnip.apk`      | 无                                 |

默认 APK 内置 JRE。所有 APK 都内置 LWJGL 原生库和 JNA Dispatch。后缀按 `noJRE`、`withTurnip` 的顺序组合。

`bundleVulkan` 控制启动器是否内置
Turnip，默认关闭。重复构建同一类型时会覆盖同名文件，其他已有产物会保留。独立驱动文件名为
`libvulkan_freedreno.so`。独立 JRE 直接分发上游 `Anmican/AndroidJre-build` 发布的 `tar.zst` 包，不再经由构建阶段重打包。
根构建脚本启用[分发插件](src/main/kotlin/Distribution.kt)，由插件收集模块产物。

### Release 与 Dev 签名

启动器（`:app`）的 Release 与 Dev 构建使用项目根目录下的 `keystore.properties` 或对应环境变量（`keystore.properties` 由 Git 忽略）。[签名插件](src/main/kotlin/Signing.kt)在 Release 与 Dev APK 打包前分别强制校验对应签名配置存在且有效；`debug` 构建直接使用 AGP 默认调试签名，不依赖 `keystore.properties`。

```properties
storeFile=C:/path/to/your-release.p12
storeType=PKCS12
keyAlias=your-release-key
storePassword=你的密钥库密码
debugStoreFile=C:/path/to/anmican-debug.keystore
```

按密钥库实际格式设置 `storeType`。密钥密码和密钥库密码不同时，另填 `keyPassword`。

Dev 构建（用于主线调试分发）可通过环境变量 `DEBUG_KEYSTORE_BASE64` / `DEBUG_KEYSTORE_FILE`，或在同一个 `keystore.properties` 中配置 `debugStoreFile`（可选配 `debugStorePassword`、`debugKeyAlias`、`debugKeyPassword`、`debugStoreType`，未指定密码和别名时默认沿用标准的 `android` / `androiddebugkey`）。所有启动器 APK 均使用 APK Signature Scheme v3 签名。

### 单独构建

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :lib-jre:downloadJre
```

APK 位于对应模块的 `build/outputs/apk/debug/`，同一构建类型的不同打包组合共用输出路径。下载校验后的 JRE 归档缓存在根 `.cache/jre/`。

## 代码导航

源码位于 `src/main/kotlin/`，包名为 `org.anmican.launcher.build`。

模块脚本显式导入 `org.anmican.launcher.build.jre`、`sdl`、`turnip`、
`adrenotools`、`linkernsbypass` 中所需的 DSL 函数。
这些入口定义在对应组件的 Kotlin 源码中，AS 跳转定义时可以直接进入实现文件。
不要移除这些导入并依赖 Gradle 自动生成的同名访问器，否则跳转会进入缓存中的生成文件。
入口仍配置插件注册的命名扩展；多个组件共用 `GitHubArtifact` 类型，按名称配置以免串用。

| 职责                         | 入口                                                                                                                    |
|------------------------------|-------------------------------------------------------------------------------------------------------------------------|
| 组件声明与下载任务           | [githubComponent / DownloadGitHubTask](src/main/kotlin/Download.kt#L36)                                                 |
| SHA-256 缓存策略             | [VerifiedDownload](src/main/kotlin/Download.kt#L117)                                                                    |
| HTTPS 下载与 GitHub API 回退 | [downloadHttps](src/main/kotlin/Download.kt#L163)、[findGitHubReleaseAssetUrl](src/main/kotlin/Download.kt#L190)        |
| 输出替换与 TAR 解包          | [DirectoryOutput](src/main/kotlin/Archives.kt#L33)、[TarArchives](src/main/kotlin/Archives.kt#L59)                      |
| JRE 下载与内置打包         | [LibJrePlugin / StageBundledJreTask](src/main/kotlin/Jre.kt)                                                              |
| SDL 提取与校验       | [Sdl3Archive](src/main/Sdl3.kt#L41)                  |
| Game Bridge 的 JVM JAR 打包 | [GameBridge.kt](src/main/kotlin/GameBridge.kt) |
| 应用打包与测试配置         | [AppPlugin](src/main/kotlin/App.kt)                                                        |
| Turnip HAL 检查与驱动提取    | [LibVulkanPlugin](src/main/kotlin/Vulkan.kt#L36)、[TurnipElf](src/main/kotlin/Vulkan.kt#L151)                        |
| hook 源码准备与原生编译      | [StageAdrenotoolsTask](src/main/kotlin/Vulkan.kt)、[lib-vulkan CMake](../lib-vulkan/src/main/cpp/CMakeLists.txt)        |
| linkernsbypass 下载与构建    | [LibLinkernsbypassPlugin](src/main/kotlin/Linkernsbypass.kt)、[lib-linkernsbypass](../lib-linkernsbypass/build.gradle.kts) |

## 组件流水线

```text
模块声明 release / filename / sha256
  → 下载或复用已校验缓存（根 .cache/<组件>/）
  → 解包、校验、筛选（模块 build/）
  → Android assets / jniLibs 或可消费配置
```

| 组件           | 任务链                                                                            | 消费方                                                                                               |
|----------------|-----------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------|
| JRE            | `downloadJre`                                                                     | `:lib-jre` 提供 `jreArchive`，默认由 `AppPlugin` 打入 `assets/jre/`，关闭内置时分发到 `dist/common/` |
| LWJGL | `downloadLwjglNatives` → `stageLwjglNatives` | 游戏原生库打入 `assets/natives/` |
| JNA Dispatch | `stageJnaDispatch` | Gradle 从 Maven Central 解析 JNA 5.13.0 和 5.19.1 的 AAR，校验 SHA-256 后提取 arm64 库。首次解析后可离线构建。 |
| SDL            | `downloadSdlNatives` → `stageSdlNatives`                                          | `:app` 的 SDL AAR、jniLibs 与许可 assets                                                             |
| GLFW | `downloadGlfwNatives` → `stageGlfwNatives` | `:app` 的 libglfw.so 与许可 assets |
| Turnip         | `downloadTurnip` → `stageTurnip`                                                  | `:lib-vulkan` 提供独立 `.so`，启动器按 `bundleVulkan` 内置或分发到 `dist/common/`                     |
| adrenotools    | `downloadAdrenotoolsArchive` → `stageAdrenotools` → AGP externalNativeBuild       | `:lib-vulkan` 打包 hook SO                                                                           |
| linkernsbypass | `downloadLinkernsbypassArchive` → `stageLinkernsbypass` → AGP externalNativeBuild | `:lib-linkernsbypass` 通过 Prefab 向 `:lib-vulkan` 提供共享库和头文件                                |

构建下载的组件在各自的处理任务中提取包内许可证。APK 使用
`assets/licenses/<组件>/`，JRE 的许可文件随运行时留在 `legal/`。
`stageAdrenotoolsLicenses` 和 `stageLinkernsbypassLicense` 分别从各自的源码归档读取许可文件，
随启动器打包。升级组件时，如果包内路径有变化，在相应组件的处理逻辑中更新提取路径。

Android Studio 的 Android 视图中，可以从 Gradle Scripts 打开各模块的构建脚本查看下载配置。
[:app](../app/build.gradle.kts) 声明 SDL、GLFW 和 LWJGL，[:lib-jre](../lib-jre/build.gradle.kts)
声明运行时，
[:lib-vulkan](../lib-vulkan/build.gradle.kts) 声明 Turnip 和 adrenotools，
[:lib-linkernsbypass](../lib-linkernsbypass/build.gradle.kts) 声明 linkernsbypass。
GitHub 发布包使用 `tag` 和 `assetName`，源码归档使用 `commit`。
每个组件声明对应制品的 `sha256`。Gradle 解析的 Maven
依赖和插件版本见 [版本目录](../gradle/libs.versions.toml)。

缓存位于根 `.cache/`，在 `clean` 后保留；处理产物位于各模块 `build/`。
离线构建要求缓存和 Gradle 依赖已经准备好，缓存缺失或哈希不符会直接失败。
下载任务使用 Gradle 的 `UP-TO-DATE` 检查：输入和输出未变化时跳过，实际执行时校验 SHA-256。
任务输出 Build Cache 保持关闭，压缩包由根 `.cache/` 持久保存。
哈希校验、下载失败保留原因和临时文件提交规则记录在
[VerifiedDownload.obtain](src/main/kotlin/Download.kt#L118)。

### 输出与任务依赖

处理任务继承 `PrepareDirectoryTask`，各自声明输入和处理规则，共用暂存与替换机制。
输出边界、失败恢复和归档路径校验见 [Archives.kt](src/main/kotlin/Archives.kt#L33)。
文件处理函数独立于 Gradle，便于用小型归档验证。

`:lib-vulkan` 用 [AdrenoTools.cmake](../lib-vulkan/src/main/cpp/cmake/AdrenoTools.cmake) 把驱动加载入口编进
`libanmican-vulkan.so`，并单独构建 `libmain_hook.so` 和 `libhook_impl.so`。`:lib-vulkan` 通过
`find_package(lib-linkernsbypass REQUIRED CONFIG)` 消费 AGP 按构建变体提供的共享库和头文件。
`downloadAdrenotoolsArchive`
下载 [Anmican/libadrenotools](https://github.com/Anmican/libadrenotools) 的固定提交并校验 SHA-256。
`stageAdrenotools` 解包源码，供原生编译及许可证打包使用。
CMake 版本统一配置在 `gradle/libs.versions.toml`，安装与调用交给 AGP。

## 运行时分发

[AppPlugin](src/main/kotlin/App.kt) 默认注册 `stage<Variant>BundledJre` 任务消费 `:lib-jre` 的 `jreArchive` 配置，将 `Anmican/AndroidJre-build` 发布的 `.tar.zst` 压缩包打入 `:app` APK 的 `assets/jre/<assetName>`（并通过 `androidResources.noCompress` 避免二次压缩），不影响 `:lib-jre` AAR。
同时为每个变体注册 `stage<Variant>BundledManifest` 任务生成 `assets/bundled-manifest.json`，记录当前随包打入的 JRE 与 Turnip 元数据；运行时由 `BundledSync` 按条目的 `id` 与 `sha256` 增量同步 JRE到 `noBackupFilesDir/bundled/`（未变化且健康的条目直接跳过）。随包 Turnip（`assets/libvulkan_freedreno.so`）直接零拷贝从已签名 APK 加载。
设置 `-PbundleJre=false` 后，`:distDebug` / `:distDev` / `:distRelease` 会直接把同一份 `.tar.zst` 分发到 `dist/common/`。
设备可在设置中的 JRE 管理直接导入 `.tar.zst` 或 `.tar.xz` 包。

内嵌开关实现见 [Jre.kt](src/main/kotlin/Jre.kt) 与 [App.kt](src/main/kotlin/App.kt)，版本声明见 [lib-jre 构建配置](../lib-jre/build.gradle.kts)。
无内嵌 JRE 时 APK 使用完整打包，避免切换构建模式后，增量 ZIP 仍占用已删除资源的空间。`:app` 不生成或复制独立 JRE
包。
设备侧安装与锁机制见 [lib-jre](../lib-jre/README.md)。

## 验证

```powershell
.\gradlew.bat :build-logic:test :app:assembleDebug --offline
```

缓存不齐时先联网准备依赖。测试入口位于 [src/test/kotlin/](src/test/kotlin/)，
覆盖缓存校验、输出恢复、归档筛选与组件打包；APK 的原生运行行为仍需设备验证。


## APK 目录结构

| 位置 | 来源和用途 |
|---|---|
| `lib/arm64-v8a/` | 启动器 JNI 库、链接器转接库、SDL3 和 GLFW |
| `assets/bridge/game-bridge.jar` | 游戏 JVM 使用的 Game Bridge |
| `assets/default_control_layout/` | 默认触控布局与图标 |
| `assets/jre/` | 默认内置 JRE 25 归档，可关闭 |
| `assets/natives/jna/{6,7}/` | 由 JNA AAR 提取的 Dispatch |
| `assets/natives/lwjgl/{3.3,3.4}/` | 按 Java 绑定系列选择的 JNI 库 |
| `assets/natives/*.so` | 各系列共用的第三方原生库 |
| `assets/licenses/` | 随包组件许可与归属信息 |
| `assets/bundled-manifest.json` | JRE 与可选 Turnip 的组件清单 |
| `assets/libvulkan_freedreno.so` | 启用内置 Turnip 时提供 |
| `assets/PublicSuffixDatabase.list` | OkHttp Android 依赖提供的公共后缀表 |

游戏原生库以未压缩、16 KiB 对齐的方式存储。JNA 和 LWJGL JNI 库在
`code_cache/native-bridge/` 中按相对路径创建空文件，供 Java 检查和查找。
游戏进程的加载钩子将该目录映射至 APK 内的 `assets/natives/`。
通过 LWJGL 直接打开的第三方库使用 APK 路径，无需占位文件。
