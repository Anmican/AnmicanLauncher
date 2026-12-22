# Anmican Game Bridge

这是启动器在游戏 JVM 中的扩展模块。当前提供可选的界面探针，仅读取当前界面和实际 GUI 缩放倍率，不改写游戏类，不控制 HUD、按键或触摸。默认按实例关闭，开启后目前仅输出诊断日志，游戏内暂无可见效果。

## 使用

1. 在「版本管理」中选择实例，在实例设置中打开「启用 Game Bridge」。
2. 重新启动该实例。用 `adb logcat -s AnmicanScreen:I` 查看状态，依次进入主菜单、世界、背包、箱子和暂停菜单。若修改 GUI 缩放，观察 `guiScale` 是否变化。
3. 关闭该开关并重新启动即可关闭。

仅建议在允许使用 Java Agent 的本地测试环境启用。部分服务器或反作弊工具可能限制 Java Agent。若游戏启动失败，先关闭该开关。报告问题前请检查日志中的模组类名和其他诊断信息。

启动器检查所选 JRE 的 `java.instrument` 模块和 `lib/libinstrument.so`，缺失时记录警告并跳过。桥接模块的 JAR 作为 APK 资源随应用构建，启用时才写入应用私有代码缓存并加入 `-javaagent` 参数。无需复制文件到实例目录。

## APK 打包

`app` 应用 [Game Bridge 插件](../build-logic/src/main/kotlin/GameBridge.kt)，在 [app/build.gradle.kts](../app/build.gradle.kts) 中用 `gameBridge.assetDirectory` 指定相对于 APK 的 `assets/` 的目录。当前 JAR 位于 `assets/bridge/game-bridge.jar`。插件负责构建和复制 JAR，并用 `BuildConfig.GAME_BRIDGE_ASSET` 将路径传给启动器。修改目录后无需修改读取代码。

## 代码导航

[GameBridge](src/main/java/org/anmican/bridge/GameBridge.java) 是 JVM 入口。[screen 子包](src/main/java/org/anmican/bridge/screen/) 负责在游戏线程采样、读取界面与菜单类型，并将最新快照写入共享内存。

## 数据和边界

初版针对 Minecraft 26.3 的公开类名和方法。桥接模块在客户端类加载后获取实例，通过客户端的 Executor 调用 `gui.screen()`、`gui.overlay()` 和 `getWindow().getGuiScale()`，同时判断是否存在世界。每次读取结束后等待 100 ms，最多有一个读取任务在途。短暂界面可能不会出现在日志中。

启用后，启动器从 APK（包括 ABI 分包）将 `libanmican_bridge.so` 和桥接 JAR 提取到应用私有的 `codeCacheDir`，并在启动 JVM 前将库加载到游戏的 linker namespace。启动器通过该库的句柄绑定读取函数，持有库引用直到游戏进程退出。

游戏 JVM 的 `premain` 用相同的绝对路径调用 `System.load`。只有读到启动器设置的绑定标记才启动采样。若加载失败或得到独立副本，桥接模块记录原因并停止，游戏继续启动。

[原生库](../app/src/main/cpp/bridge/bridge.cpp) 用互斥锁保护最新一份待取的 UTF-16 快照。游戏 JVM 仅在状态变化时发布，Android 端取走后清空待取值，保留已解析的状态。两端各自创建 Java 对象，不跨虚拟机传递 JNI 引用。

消息格式为 `inWorld|guiScale|screen|overlay`，例如 `true|4||` 表示世界已加载，当前没有界面或覆盖层。

- `screen` 和 `overlay` 分别记录运行时完整类名和父类链，按从子类到父类的顺序用逗号分隔，省略 `java.lang.Object`。两者可以同时存在。
- 每次切换界面对象时尝试读取容器的菜单注册 ID。若可用，追加到 `screen` 末尾，例如 `;minecraft:generic_9x3`。未注册或读取失败时省略，接收端的 `screen.menuType` 为空。

不采集聊天内容、菜单文字、物品或世界名称。不同版本或模组加载器可能更改类名、访问权限或注册表接口。探针停止时最后一次记录不代表实时状态。该初版不向启动器主进程传递数据。
