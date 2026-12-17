# :app

> 阅读本文档前请先阅读项目的 [README](../README.md)。本文聚焦 `:app` 的实现与代码入口。

## 代码导航

Kotlin 源码位于 `src/main/java/org/anmican/launcher/`，可按下面的入口追踪主要流程：

| 流程 | 入口 | 继续追踪 |
| --- | --- | --- |
| 页面切换与状态 | [MainActivity](src/main/java/org/anmican/launcher/ui/MainActivity.kt#L49) | [LauncherApp](src/main/java/org/anmican/launcher/ui/LauncherApp.kt#L43)、[LauncherViewModel](src/main/java/org/anmican/launcher/ui/LauncherViewModel.kt#L31) |
| 本地版本管理 | [VersionsPage](src/main/java/org/anmican/launcher/ui/versions/VersionsPage.kt#L57) | [实例扫描与完整性检查](src/main/java/org/anmican/launcher/version/VersionInstance.kt) |
| 安装与修复 | [VersionInstallRepository](src/main/java/org/anmican/launcher/install/VersionInstallRepository.kt#L91) | [VersionResources.prepare](src/main/java/org/anmican/launcher/version/VersionResources.kt) → [DownloadEngine](src/main/java/org/anmican/launcher/download/DownloadEngine.kt) → [FileTransfer](src/main/java/org/anmican/launcher/download/FileTransfer.kt) |
| 游戏启动 | [LauncherViewModel.launchGame](src/main/java/org/anmican/launcher/ui/LauncherViewModel.kt) | [GameLaunchPreparation](src/main/java/org/anmican/launcher/game/launch/GameLaunchPreparation.kt) → [GameActivity.start](src/main/java/org/anmican/launcher/game/GameActivity.kt) → [GameSession](src/main/java/org/anmican/launcher/game/GameSession.kt) |
| 路径与配置 | [GameDirectory](src/main/java/org/anmican/launcher/version/GameDirectory.kt) | [Settings](src/main/java/org/anmican/launcher/Settings.kt#L73) |
| 组件导入与检测 | [JreComponentManager](src/main/java/org/anmican/launcher/components/jre/JreComponentManager.kt) / [VulkanComponentManager](src/main/java/org/anmican/launcher/components/vulkan/VulkanComponentManager.kt) | [组件管理页](src/main/java/org/anmican/launcher/ui/settings/ComponentManagementLayout.kt)、[独立检测服务](src/main/java/org/anmican/launcher/components/common/probe/ComponentProbeService.kt) |

## 界面与任务状态

应用级 `AnmicanApplication` 持有统一 `TaskRegistry`，组件与下载业务通过 `TaskHandle` 上报进度和结果。任务面板只订阅统一快照，不依赖具体 Manager 或 Repository。每次操作拥有独立 ID；取消请求先显示“正在取消”，业务停止后报告最终结果。面板只确认已显示的完成任务，最多保留 100 条完成记录；运行中任务不会被历史清理移除。任务中心不持久化、不执行操作，也不接管业务互斥或恢复日志。

### 页面职责

沉浸式横屏侧栏提供启动、版本、日志、设置。
启动页展示当前账号、启动版本与 JRE，并提供启动按钮。通过「账号管理」可创建离线账号、在浏览器中登录 Microsoft 账号，以及选择或移除已添加的账号。版本页负责本地版本管理与单选启动版本，并提供「安装版本」入口。

Microsoft 登录使用授权码和 PKCE。Entra 应用注册的「身份验证」中须为发布版包名 `org.anmican.launcher` 与主线版包名 `org.anmican.launcher.dev` 分别添加 Android 平台回调，签名哈希分别取自对应构建的签名证书（`debug` 构建使用 `org.anmican.launcher.debug` 与 AGP 默认调试签名）。续期令牌由 Android Keystore 加密并保存在应用不参与备份的私有目录，启动游戏时仅传入当前的 Minecraft 会话。
安装版本子页面负责在线清单、下载源设置入口、待安装版本、名称和任务进度，保留独立 VersionInstallViewModel 与 VersionInstallUiState。
每个本地版本提供“管理”入口，管理页显示 Minecraft 版本和目录，可改名、修复并一键打开版本文件夹。
打开目录使用系统文件管理器支持的目录 document URI；没有支持的处理程序时显示错误与完整路径。
[VersionFolderOpener](src/main/java/org/anmican/launcher/ui/versions/VersionFolderOpener.kt) 负责打开实例目录。

### JRE 与 Vulkan 管理

两个管理页共用安装记录和状态规则。JRE 位于 `noBackupFilesDir/jre/<ID>/`，导入的 Vulkan 驱动位于 `noBackupFilesDir/vulkan/<ID>.so`。显示名称可修改，不改变路径或选择 ID。
系统 Vulkan 是不可删除的固定项目，随包 Turnip 存在时也显示为固定项目。导入 JRE 压缩包、单个 arm64 驱动 SO 或应用内置 JRE 后只完成基础校验，登记为“未检测”，不自动选择、不运行原生检测。

点击未通过有效检测的项目会弹出“需要检测”对话框；确认后执行对应检测，通过后完成该次选择。单独点击“检测”只更新结果。检测失败、缺失、已失效或检测中的项目不能用于新的游戏启动。失败的安装项保留以供重试或删除。

JRE 和 Vulkan 的注册信息、选择和成功检测结果写入 `noBackupFilesDir/components.json`。导入时登记组件，系统或应用更新使旧检测结果失效。
导入直接写入最终 ID 目录；写入前登记“导入中”，成功后更新记录。JRE 解包时的文件整理在该目录内部完成，不设单独的等待检测暂存区。启动恢复时清理未完成导入和删除，未完成检测标记失败。
JRE 和 Vulkan 均支持多项管理、改名、选择、删除、检测和查看报告；使用中的文件通过跨进程锁保护。

### 下载任务与名称校验

VersionInstallRepository 独立持有任务和协程；管理页通过模块命令提交修复，不互相引用 ViewModel。
版本清单首次进入安装子页面时获取；修复直接读取本地实例元数据，任务进度在对应子页面展示。
原版名称默认等于游戏版本号，Fabric 实例默认用「游戏版本-Fabric-加载器版本」。安装和改名表单通过实例规则检查名称格式，通过版本目录快照查询名称是否已占用。
缺少有效版本 JSON 的目录和同名文件也占用名称。创建或改名时由版本管理器再次检查磁盘。
切换菜单和重建 Activity 不取消下载任务；任务完成不会自动改变启动版本。
### 本地状态与启动资格

进入启动 / 版本页和返回前台时重新扫描游戏目录，不依赖在线清单。
启动器设置仅保存选中的本地实例 ID，版本列表从磁盘扫描。
扫描通过本地版本 JSON 判定安装状态，元数据有效且基于当前支持的 Minecraft 正式版的实例可选。
启动准备与安装、修复共用文件校验和补全流程，校验补全失败时不启动 JVM。
组件管理和默认游戏语言位于设置页。
系统栏默认隐藏，边缘滑动可临时显示；内容避让刘海和软键盘。

## 设置

### 游戏留白与校准

启动器在首次收到窗口安全区信息时，根据圆角和刘海计算系统建议值。游戏默认使用该值，
已保存的设置优先。游戏留白以每侧的像素数保存，`0 px` 表示全屏。
系统安全区读取见 [ScreenEdges](src/main/java/org/anmican/launcher/utils/ScreenEdges.kt)。

设置中的“游戏画面”可打开全屏校准页，按 1 px 微调。重置使用启动时的系统建议值，
返回会取消未保存的调整。滑块按 4:3 限制可调范围，预览保留窗口的完整高度。
校准逻辑见 [GamePaddingCalibration](src/main/java/org/anmican/launcher/ui/settings/GamePaddingCalibration.kt)。

启动游戏时传入每侧留白的像素数。游戏 Surface 与输入区域一起缩进，保持点击坐标一致。
布局入口见 [GameActivity](src/main/java/org/anmican/launcher/game/GameActivity.kt)。

### JVM 内存

初始堆 `-Xms` 沿用版本 JSON。以 26.3 为例，初始堆为 2 GiB，最大堆也至少需要 2 GiB。
自动模式启动时采样当前可用内存，
扣除 Android 低内存阈值后，按 PCL 普通版本的分段比例计算。
如果预算低于该版本所需的最小值，启动时会提示释放内存。
旧版默认的 512 / 2048 MiB 配置迁移为自动推荐，其余旧配置保留最大堆作为手动值。
手动模式只设置最大堆，默认 4096 MiB，最低滑块档位为 1024 MiB，每档 256 MiB。
手动上限按设备总内存减去 Android 低内存阈值后向下对齐。启动时直接使用所选最大堆，并校验其至少达到版本初始堆。

「JVM 参数管理」可以调整 GC 和 `AlwaysPreTouch`，两项默认跟随版本。
手动选择 G1GC 或 ZGC 时，启动器先移除已有的收集器和相关调优参数，再传入选定的收集器。
手动开启或关闭 `AlwaysPreTouch` 时，启动器用所选值覆盖版本及额外参数中的同名选项。

### 默认游戏选项

实现入口：[GameOptions.ensureDefaults](src/main/java/org/anmican/launcher/install/GameOptions.kt#L20)。

首次创建启动器配置时，系统语言为中文则将默认游戏语言设为 `zh_cn`，其他语言设为 `en_us`。之后切换启动器或系统语言不会改写该设置。准备实例资源时，按设置补齐缺失的语言和 `fullscreen:true`，保留玩家已有的选项。
缺失值的补齐、已有配置的保留与文件写入规则见上述函数注释。

## 游戏存储

### 存储职责

`version/GameDirectory` 仅负责共享游戏根目录、访问检查与目录准备；路径查询不创建目录。日志由安装和启动流程记录，授权页面跳转与打开文件夹由 `ui` 包负责。配置文件名、诊断记录版本、导入驱动目录与原生库布局由各自模块维护。应用初始化 `JreStorage` 的根目录，游戏启动时复用同一个 `JreImage` 配置链接器并启动 JVM。

### 授权与目录布局

共享目录访问使用 `MANAGE_EXTERNAL_STORAGE`，检查入口见
[GameDirectory.prepare](src/main/java/org/anmican/launcher/version/GameDirectory.kt)。
主页提示和设置页均提供“授予权限”入口，跳转系统的应用专属所有文件访问设置；
返回时重新检查授权。未授权时，安装 / 启动按钮引导授权，不访问共享游戏目录。
安装和游戏进程准备阶段还会重新检查权限与共享存储的可写状态。

[GameDirectory.resolve](src/main/java/org/anmican/launcher/version/GameDirectory.kt) 解析游戏根目录，启动请求将校验时使用的目录传给游戏进程。版本安装和启动模块负责解析根目录下的布局：

- `versions/<版本名称>/<版本名称>.json` 与同名 JAR 保存版本元数据和客户端。
- `versions/<版本名称>/` 同时作为该版本的游戏目录与 JVM 工作目录；存档、options.txt、
  mods、config、资源包等彼此隔离。默认语言在该目录中初始化。
- `libraries/`、`assets/` 在根目录共享，避免重复下载。

### 实例隔离与改名

版本名称与 Minecraft 版本号分别处理；同一游戏版本可以用不同名称安装为原版或 Fabric 实例。
JSON 的 `id` 是元数据配置标识，不用于定位实例；Fabric 合并后保留 profile 的 `id` 和 `inheritsFrom`。Minecraft 版本从 `inheritsFrom`（原版从 `id`）读取，客户端与配置按实例名称落盘。
[VersionManager](src/main/java/org/anmican/launcher/version/VersionManager.kt) 接收操作入口解析好的游戏根目录，对外按 `instanceId` 获取实例。实例持有固定目录与 `versionJson`；JSON 模型不接收实例 ID。`gameDirectory` 未配置时沿用 `Anmican/.minecraft`。
隔离沿用 PCL 的目录关系：`--gameDir` 与 JVM 工作目录均指向实例目录，
`--version` 使用实例名称，classpath 使用实例的同名 JAR，依赖库与资源使用共享根目录的绝对路径。
启动准备通过 [ResolvedGameVersion.forInstance](src/main/java/org/anmican/launcher/game/launch/ResolvedGameVersion.kt)
统一生成这些路径；无法切入实例工作目录时停止启动。
[改名操作](src/main/java/org/anmican/launcher/ui/LauncherViewModel.kt#L165) 同步移动版本目录与
同名 JSON / JAR / 未完成 JAR，并更新启动选择，保留存档与配置。
Fabric 随所选游戏版本查询官方 Meta。安装用原始 `JsonObject` 合并 profile 与原版 JSON：对象递归合并，所有数组按 Fabric 在前、原版在后直接拼接，其他值由 Fabric 覆盖；不去重，不移除 `inheritsFrom`，不添加版本标记。完整结果原子保存到实例的同名 JSON，不丢弃未建模字段。
库条目保留原有格式；读取时兼容 Mojang `downloads.artifact` 与 Fabric Maven 坐标/仓库地址。缺失的 SHA-1 在准备阶段获取并缓存为共享库旁的 `.jar.sha1`，后续可离线校验。是否为 Fabric 实例由 `mainClass` 判断；Loader 版本从依赖坐标读取。不读取或迁移旧 `.anmican-fabric` 文件。
Fabric Loader、ASM、Mixin 位于共享 `libraries/`；模组和 Fabric API 放在实例独立的 `mods/`。
JRE、驱动和启动器配置仍保存在内部存储。需落盘的 JNI 库位于应用缓存
`cacheDir/natives/java/`。
按当前重新安装流程，不提供旧内部游戏目录迁移。

### 配置持久化与驱动选择

`filesDir/settings.json` 保存账号、下载源、选中的本地实例和全局游戏设置。
只有当前环境下通过检测的 JRE 和已采集能力的 Vulkan 驱动可以选择，重测失败会阻止启动。
游戏进程使用启动请求指明的 JRE 和驱动。系统路径不加载 adrenotools，
仍通过游戏 Vulkan 入口保留横屏和后台渲染处理。启动器版本名或 Android 系统指纹变化后，组件需要重新检测。

## 安装与取消

### 元数据与文件计划

- [VersionManager](src/main/java/org/anmican/launcher/version/VersionManager.kt) 按实例 ID 定位目录，负责创建、扫描、改名、删除及新版本安装入口。
- [VersionInstance](src/main/java/org/anmican/launcher/version/VersionInstance.kt) 持有实例 ID、固定目录和版本 JSON，负责必要的元数据读取和保存，不组织下载任务。
- 安装和修复由 [VersionResources](src/main/java/org/anmican/launcher/version/files/VersionResources.kt) 准备资源。启动时由 [GameLaunchPreparation](src/main/java/org/anmican/launcher/game/launch/GameLaunchPreparation.kt) 合并原版和模组加载器的文件校验问题。
- 资源索引按版本 JSON 的 `assetIndex.sha1` 保存为 `assets/indexes/<sha1>.json`，启动时将同一个哈希传给 `--assetIndex`。
- [VersionJson](src/main/java/org/anmican/launcher/version/VersionJson.kt) 根据规则上下文解析参数，并按最后命中的规则把库放入通用组或 Linux 条件组。[VersionFileResolver](src/main/java/org/anmican/launcher/version/VersionFileResolver.kt) 处理 Linux 条件组中的 Android 原生组件替换，提供有序的 classpath 和资源文件清单。
- [VersionManifest](src/main/java/org/anmican/launcher/version/VersionManifest.kt) 获取、解析和查找版本清单，集中管理版本支持范围及原版元数据校验。

[ModLoader](src/main/java/org/anmican/launcher/version/ml/ModLoader.kt) 提供识别、版本列表及生成最终配置的接口。[Fabric](src/main/java/org/anmican/launcher/version/ml/Fabric.kt) 把 profile 合入原版 JSON。新安装先生成最终配置，通过 `VersionJson.validate()` 后原子保存，再调用 `VersionResources.prepare(instance)` 补全资源。版本列表根据本地 JSON 的解析和校验结果判定安装状态。

已有实例可以直接更新 Fabric。

```kotlin
val instance = VersionManager().get(instanceId)
Fabric.install(instance, loaderVersion)
```

相同 Loader 版本再次安装会校验补全。更换 Loader 版本时从原版元数据重新合并，生成有效的新配置后才替换原来的 JSON。最终 JSON 的 `inheritsFrom` 记录原版版本号。

所有网络下载通过 `DownloadEngine` 执行，版本模块只创建任务。版本清单及 Loader 列表存入程序 `cacheDir/version-metadata/`，已有缓存时直接读取，仅显式刷新或缓存不存在时下载。刷新任务不设置校验参数，因此每次下载并覆盖；设置校验参数的资源只有本地校验通过才复用。下载源映射位于 `download/DownloadSources.kt`；版本模块始终保留原始 URL，元数据缓存键也使用原始 URL。

### 下载、校验与取消

[DownloadEngine](src/main/java/org/anmican/launcher/download/DownloadEngine.kt) 接收一组文件并返回
[DownloadHandle](src/main/java/org/anmican/launcher/download/DownloadHandle.kt)。调用句柄的 `start()` 才开始执行。
`VerifyOnly` 只读本地文件，`VerifyAndDownload` 复用校验通过的文件，通过 OkHttp 补全其他项。
下载先写入同目录的 `.part`，校验通过后替换目标。带哈希的任务可以续传。
句柄支持暂停、继续和取消，并提供进度快照及逐项结果。测速只累计本次执行读取的网络流量。
版本安装器只安排资源批次，直接消费下载模块上报的进度和速度。下载器先校验任务中的全部文件，之后才按设置改写 URL 并下载缺失项；校验阶段统计实际哈希读取速度，下载阶段统计网络速度，阶段切换与暂停恢复时重置速度采样。

设置 → 下载源设置分别配置「游戏本体」「Fabric」，各有「使用默认」「使用 BMCLAPI」，两项默认均保留原始链接。版本下载页可直接进入此二级页面，返回时回到原页面。切换源不会自动刷新列表；下载器在每批需要下载的文件开始前读取设置。未知域名、未知 Mojang 路径及日志 XML 保留原始地址。

Fabric 镜像规则依据 [BMCLAPI 文档](https://bmclapidoc.bangbang93.com/)：Meta 映射到 `/fabric-meta`，Maven 映射到 `/maven`。同时参考 [PCL 的 Fabric 列表实现](https://github.com/Hex-Dragon/PCL2/blob/main/Plain%20Craft%20Launcher%202/Modules/Minecraft/ModDownload.vb)。

## 启动

### 参数与启动预检

规则按 [linux / arm64](src/main/java/org/anmican/launcher/version/VersionJson.kt) 匹配，桌面原生制品不下载。
[JvmArguments.forAndroid](src/main/java/org/anmican/launcher/game/launch/JvmArguments.kt) 显式关闭 NUMA，
避免官方 ZGC 默认参数触发受 seccomp 限制的 `get_mempolicy`。
classpath 分隔符固定为冒号，见 [LaunchPlan](src/main/java/org/anmican/launcher/game/launch/LaunchPlan.kt)。

[GameLauncher.prepare](src/main/java/org/anmican/launcher/game/GameLauncher.kt) 按实例 ID 加载元数据，校验补全游戏文件，
读取并检查所选 JRE，按版本 JSON 匹配已导入的 Android 原生库，再生成启动命令。
准备阶段通过 `LaunchPlanBuilder` 生成只含主类、参数、classpath 和目录的 `LaunchPlan`，执行阶段不再访问版本 JSON。界面不缓存预检结果，不提供跳过资源或缺库强制启动。

[GameArguments.withVulkan](src/main/java/org/anmican/launcher/game/launch/GameArguments.kt) 统一传入
26.3 客户端支持的官方 `--graphicsBackend vulkan` 参数，并替换版本或额外参数中的同名项。
该参数优先于 `options.txt` 的 `preferredGraphicsBackend`，无需改写玩家配置，也不受旧配置迁移影响。
不再先尝试桌面 OpenGL；原生 Vulkan 的设备与驱动要求保持不变。

### 命名空间与驱动绑定

游戏启动前创建独立的 `anmican-game` linker 命名空间，JRE 与 HotSpot 后续加载的 LWJGL
原生库在此空间运行。GameActivity 重写 `SDLActivity.loadLibraries()`，在父类原生版本
检查和 `SDL.setupJNI()` 之前将 SDL3 首次加载到 `anmican-game`，调用官方 `JNI_OnLoad`
向 ART 注册 Java glue 的 native 方法。SDL 不在 App 空间另载副本，也不从 App 空间共享。
启动器在准备阶段选择 JRE 和原生库、检查版本兼容性并生成 `GameRequest`。同一实例的启动准备、安装、更新和管理操作通过启动器内的任务状态避免冲突。游戏进程核对 JRE 和原生库，并持有组件文件使用锁至会话结束。
驱动绑定成功后，会话线程准备 SDL，再调用 lib-jre 启动 JVM。
`GameNativeRuntime.initializeForActivity` 创建游戏命名空间，链接系统库，
从 APK 载入 NDK 的 `libc++_shared.so`，再加载 `libanmican_game_hooks.so`。
hooks 使普通 `dlopen` 显式使用游戏空间，覆盖 LWJGL 从 JVM 生成代码发起的调用。
命名空间创建或 JNI 注册失败会停止启动。
SDL 的 Android JNI 初始化由 `SDLActivity.onCreate()` 触发，SDL 在 Activity、音频和手柄的 JNI 设置都完成后调用 `SDL_SetMainReady()`。
lib-jre 仅接收 JreImage 和 JvmLaunchRequest；库内部负责 JRE 路径解析、预加载与 JVM 入口。
JVM 准备失败以 JvmFailure 返回阶段、错误码和原因。检测/启动均只允许每进程一次，收尾与进程结束由 app 负责。

App 在启动前将选中驱动的已保存能力和实例的 Minecraft 基础版本交给 Vulkan 组件检查，缺少要求时会列出对应设备和能力。
检测来自本地 `:componentProbe` 服务，能力与驱动身份保存在同一条组件记录中。
打开游戏页前，启动器核对自定义驱动的 SHA-256，并传递驱动加载路径（系统驱动为 `null`）。游戏进程据此构造 `VulkanDriver`，按组件 ID 锁定已导入的驱动，通过 `VulkanRuntime.openDriver` 打开选定的 loader 并安装转发。

[JvmArguments](src/main/java/org/anmican/launcher/game/launch/JvmArguments.kt) 将 LWJGL 的 Vulkan 库名设置为
`libvulkan.so`。选择系统驱动时，SDL 和 LWJGL 通过 Android linker 取得平台 loader。
选择自定义驱动时，[game/library_hooks.cpp](src/main/cpp/hooks/library_hooks.cpp) 将游戏侧
`dlopen` 和 `android_dlopen_ext` 对该库的请求转到同一个入口，再把 Vulkan 调用交给
AdrenoTools 准备的 loader。转发入口保留到游戏进程退出。

### SDL 生命周期与窗口恢复

[GameActivity](src/main/java/org/anmican/launcher/game/GameActivity.kt#L22) 继承官方 SDLActivity，
在独立的 `:game` 进程通过 [GameSession](src/main/java/org/anmican/launcher/game/GameSession.kt) 持有整个会话的生命周期。
SDL 在 Surface 就绪且 Activity 恢复后启动 SDLThread；重写的 `main()` 调用 `session.startAndAwait()`，启动 `AnmicanGameSession` 线程并只在此等待它结束，因为 SDLMain 在 `main()` 返回时就会结束 Activity。
资源校验、组件锁和 JVM 都在这个独立线程上运行，SDLThread 不再承载 JVM 会话。
`onDestroy` 走 SDLActivity 的原生销毁流程；Minecraft 通过 LWJGL 的 SDL 绑定与 Java glue 共用同一个 SDL 实例，能读到 `SDL_QUIT` 并正常退出。清理后回收 `:game` 进程，不复用 HotSpot 和驱动 hook 状态。
`AnmicanSurface` 使用 `SurfaceView` + 独立 `SurfaceControl` 图层显示游戏，在 `surfaceDestroyed` 时仅解除图层挂载、保留同一渲染 `Surface` 到真正销毁时再释放，避免后台重建导致 Vulkan 报 SURFACE_LOST。使用自定义驱动时，转发入口等到 Activity 和纹理都恢复后才放行 Vulkan
acquire / present。暂停期间发生的 acquire TIMEOUT 在恢复后重试，正常前台错误仍原样返回。
退出时解除等待，让 SDL 完成清理。
SDL 的窗口尺寸通知、键鼠、手柄、触控笔、文本输入、音频和 HID 继续沿用官方 Java glue。
### 触摸输入

[AnmicanSurface.onTouch](src/main/java/org/libsdl/app/AnmicanSurface.kt#L53) 将手指事件交给
[TouchMouse](src/main/java/org/libsdl/app/anmican/TouchMouse.kt#L6) 识别，以 SDL 鼠标锁定状态区分操作：

| 手势 | 鼠标锁定（世界操作） | 鼠标释放（菜单、背包） |
| --- | --- | --- |
| 单指轻点 | 右键：使用、放置、交互 | 左键点击 |
| 单指滑动 | 转动视角 | 按住左键拖动 |
| 单指长按 | 按住左键，松手释放 | 按住右键，松手释放 |
| 双指横滑 | 右滑滚轮向下、左滑向上，切换快捷栏 | 不映射 |
| 双指纵滑 | 不映射 | 下滑滚轮向下、上滑向上 |

长按使用系统长按时间，通过定时器触发，无需手指移动；滚轮每移动 48 dp 触发一格。
轻点在松手时发送，菜单拖动超过系统触摸阈值后才按下左键，避免长按前误点。
双指按整体移动方向识别，无需严格排列。第二指加入会取消待触发的单指手势并释放按键；
双指手势结束后，剩余手指需全部抬起才开始新手势。三指及以上取消本次手势。
取消、失焦、暂停或鼠标锁定状态变化均会释放未完成的按键；不把触摸重复送入 SDL 的触摸转鼠标通道。

### 横屏、尺寸与退出

窗口设置见 [GameActivity](src/main/java/org/anmican/launcher/game/GameActivity.kt#L36) 与 [setContentView](src/main/java/org/anmican/launcher/game/GameActivity.kt#L48)。
GameActivity 使用 edge-to-edge，并通过留白视口容器将 SDL 视图约束在已校准的游戏区域内。
SDL 的桌面窗口样式请求不覆盖该布局。Activity 保持横屏（允许左右横屏），并在创建 SDL
窗口前设置 `SDL_ORIENTATIONS`，游戏请求不能切回竖屏。当前 Minecraft Vulkan 后端未预旋转
图像。使用自定义驱动时，游戏 Vulkan 入口在驱动支持 IDENTITY 时将 Surface capabilities 的 currentTransform
调整为 IDENTITY，让 Android 合成器处理屏幕旋转，避免横屏画面额外旋转 90°。
启动请求保存传给 Minecraft 的宽高。每次 Surface 尺寸回调都与启动请求比较，不一致时用 Toast 显示两组尺寸。
会话结束后 SDL 自动关闭 Activity；清理后回收 :game 进程，使再次启动使用新的 JVM 与驱动状态。
桌面入口若在现有任务上重复创建 MainActivity，只结束这个重复入口，让原来的 GameActivity
恢复；不清空任务栈。以上恢复针对游戏进程仍存活的情况，不包含进程被杀后的游戏会话重建。

### 日志

游戏日志由 Minecraft 自行管理，按需直接读取外部存储中的默认文件：

- Minecraft 日志：`Anmican/.minecraft/versions/<实例 ID>/logs/latest.log`。
- Minecraft 崩溃报告：`Anmican/.minecraft/versions/<实例 ID>/crash-reports/`。

启动器不收集或重定向游戏 stdout/stderr，不生成额外的游戏日志文件。
SDL、驱动等原生日志需要时直接查看游戏进程的 logcat；
系统生成的 tombstone 等日志需要查看未按 PID 过滤的 logcat。

### 游戏原生层

`src/main/cpp/` 由主程序独立构建，职责如下：

| 文件 | 职责 |
| --- | --- |
| [launcher/game_namespace_loader.cpp](src/main/cpp/launcher/open_library.cpp#L1) → `libanmican_game.so` | 配置游戏命名空间并加载游戏原生库 |
| [launcher/sdl_runtime.cpp](src/main/cpp/launcher/sdl_runtime.cpp) → `libanmican_game.so` | SDL 的 ART 注册和启动准备 |
| [launcher/vulkan_binding.cpp](src/main/cpp/launcher/vulkan_binding.cpp) → `libanmican_game.so` | 接入已通过探测的 Vulkan loader |
| [game/library_hooks.cpp](src/main/cpp/hooks/library_hooks.cpp) → `libanmican_game_hooks.so` | 处理游戏侧动态库打开与关闭 |
| [game/vulkan_dispatch.cpp](src/main/cpp/hooks/vulkan_dispatch.cpp) → `libanmican_game_hooks.so` | 转发 Vulkan 函数查询并修正 surface 旋转 |

Kotlin 入口为 [GameNativeRuntime](src/main/java/org/anmican/launcher/game/GameNativeRuntime.kt#L10)，
由 `GameSession` 和 `GameLauncher` 调用。
命名空间由 `:lib-linkernsbypass` 创建。[lib-vulkan](../lib-vulkan/README.md) 提供 loader 加载和能力检查。
App 的 [game/vulkan_dispatch.cpp](src/main/cpp/hooks/vulkan_dispatch.cpp) 负责游戏侧 Vulkan 转发和渲染适配。

## 游戏原生库

在「设置 → 游戏原生库」导入内置 LWJGL 包。默认 APK 不含 JNA，可点击「下载 JNA」从 Maven Central 安装，或导入兼容的 ARM64 ZIP。26.3 和 26.4 可共用一份 LWJGL ZIP 和一份 JNA ZIP。游戏 Java JAR 仍按版本 JSON 下载。

启动时根据原版版本 JSON 中的 LWJGL 原生依赖和 JNA 坐标匹配兼容库。ZIP 清单显式声明兼容版本，允许同一原生二进制服务多个 Java 发布版本。缺包时列出坐标并提供设置入口。游戏进程锁定并复核选中的包，按实体目录配置 LWJGL 和 JNA 的加载路径。

ZIP 格式见原生库构建仓库的文档。导入由 [RuntimeNativePackages](src/main/java/org/anmican/launcher/game/natives/RuntimeNativePackages.kt) 校验清单、ARM64 ELF 文件和 SHA-256，实体库保存在应用内部存储。应用只执行用户手动选择的组件，导入界面提示核对来源。

SDL3 的 Android glue 与 SO 由同一份上游 AAR 提供，APK 同时包含启动器的 SDL 输入桥、游戏 hook 和 NDK C++ 运行时。SDL 和 Vulkan 走现有 linker 命名空间，导入的 LWJGL/JNA 路径由启动计划填入。启用内置 Turnip 时，驱动仍可从 APK 的 assets 直接加载。

## 内置环境检测

[JreComponentManager](src/main/java/org/anmican/launcher/components/jre/JreComponentManager.kt) 和 [VulkanComponentManager](src/main/java/org/anmican/launcher/components/vulkan/VulkanComponentManager.kt) 各自管理目录、导入、检测和恢复。任务在应用级协程中运行，Activity 重建后可以继续执行。导入可独立运行，原生检测由共用 ProbeClient 串行调度。
[ComponentProbeClient](src/main/java/org/anmican/launcher/components/common/probe/ComponentProbeClient.kt) 每次绑定一个新的 `:componentProbe` 进程，由非导出的 [ComponentProbeService](src/main/java/org/anmican/launcher/components/common/probe/ComponentProbeService.kt) 测试明确指定的项目。
JRE 检测实际加载并创建 JVM、核对版本。Vulkan 检测采集系统或指定自定义驱动的能力。确认弹窗在实际运行外部代码前显示。
检测返回后结束测试进程；崩溃、连接失败和 90 秒超时均不能产生通过记录。下一次检测等待上一个进程退出，避免复用旧 JVM 或驱动状态。游戏仍在独立的 `:game` 进程运行。

环境指纹包含系统信息和应用版本名，组件摘要由组件记录保存。启动入口读取已选组件的检测记录，游戏进程核对实际使用的文件。
组件配置直接按当前数据模型读写，不提供旧版组件记录迁移。

## 验证

运行 `gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline`。
缓存不齐时需先联网准备依赖和制品。
测试覆盖规则、参数、文件选择、哈希、续传、取消与原生库 ZIP 导入及版本匹配。

主程序启用核心库脱糖，使用 `desugar_jdk_libs_nio:2.1.5` 提供包括 `Path.of()`、
`Stream.toList()` 在内的低版本 Android API 适配，minSdk 仍为 30。
此配置用于 Android 宿主代码，不改变内置 Java 25 游戏运行时；Android 11–13 仍需真机验证。

设备检测的实现见[内置环境检测](#内置环境检测)。

## 尚未完成

- 更多设备上的窗口恢复与实体输入设备验证。
- 更多设备上的外部存储授权与游戏目录读写验证。
- 应用进程死亡后的后台下载续跑；当前任务由进程内 VersionInstallRepository 持有，尚无前台服务或任务持久化。
