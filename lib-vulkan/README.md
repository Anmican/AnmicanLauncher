# lib-vulkan

提供 Android 10+、arm64-v8a 的 Vulkan 驱动文件预检、loader
加载和启动前能力检测。启动器管理驱动目录和选择，两款应用分别负责导入确认、检测进程及报告。

## 能力边界

| 接口                                          | 成功时确认的内容                                                                                                                                        |
|-----------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| `DriverBinary.validateAndCopy`                | 输入包含 ELF64 小端 AArch64 `ET_DYN` 头，最大 128 MiB。返回实际复制字节的 SHA-256。HAL 导出、依赖和设备兼容性由后续加载验证。                           |
| `VulkanDriver.System` / `VulkanDriver.Custom` | 表示系统驱动或指定的自定义驱动。自定义驱动接收 Android linker 可打开的绝对路径，也可从 `File` 构造。调用方负责驱动识别，库负责准备 hook 并打开 loader。 |
| `LinkerNamespace.create`                      | 由 `:lib-linkernsbypass` 创建进程内的命名空间，返回可交给原生层的句柄对象。                                                                             |
| `VulkanRuntime.openDriver`                    | 打开平台 loader 或由 AdrenoTools 配置的 loader，返回进程内有效的句柄。平台 loader 可以通过调用方提供的命名空间打开。                                    |
| `VulkanProbe.inspect`                         | 创建临时实例，返回 loader 版本、实例扩展与全部物理设备的能力。                                                                                          |

构建使用 [Anmican/libadrenotools](https://github.com/Anmican/libadrenotools) 的固定提交。显式选择驱动时，
`VulkanRuntime` 用 `adrenotools_open_libvulkan_no_fallback` 打开 loader。hook 按候选文件的绝对路径加载
HAL，加载失败时禁止回退到系统 HAL。探测通过该 loader 创建 Vulkan 实例并枚举物理设备，启动游戏前会检查探测结果。

自定义加载走 Android HAL 和 adrenotools 支持的命名空间。随包 Turnip 是面向兼容 Adreno 设备的候选。桌面
ICD、ZIP 驱动包和依赖额外私有库的驱动需要各自的集成。

启动器在 `:componentProbe` 采集能力，独立 VulkanProbe 在 `:probe` 使用同样的接口。
报告包含 loader 和物理设备的 API 版本、实例与设备扩展、驱动 ID、图形与计算队列、采集范围内支持的 feature 和查询错误。
查询结束时销毁临时实例，进程退出时回收 loader 和 hook。

`VulkanProbe.inspect(context, driver)` 返回结构化的 `Caps`。界面调用 `caps.report(context)` 获取完整报告，
或调用 `caps.summary(context)` 获取摘要。文案由库的 Android 字符串资源提供，按传入的 `Context` 选择简体中文、
繁体中文或默认英文。启动器在查看详情时生成报告。

App 在启动前根据实例的 Minecraft 基础版本检查已保存的能力。从 `26.4-snapshot-1` 起，客户端不再强制要求
`VK_KHR_dynamic_rendering`、`VK_KHR_push_descriptor` 两个扩展和 `dynamicRendering` 特性。游戏进程使用已选驱动安装转发。
逻辑设备创建、Android Surface、Swapchain 和游戏绘制由实际启动验证。
相关流程见[启动器](../app/README.md#内置环境检测)和 [VulkanProbe](../vulkanprobe/README.md#进程与报告)。

## 构建

[本模块脚本](build.gradle.kts)声明 Turnip 的发布标签和 adrenotools 的源码提交，以及各自的
SHA-256。linkernsbypass 的提交与校验值在[独立模块脚本](../lib-linkernsbypass/build.gradle.kts)里。
`stageTurnip` 提取导出 `HMI` 的 Android HAL，并通过 `turnipDriver` 提供给分发任务。VulkanProbe
始终内置此驱动，启动器使用 `-PbundleVulkan=true` 启用内置驱动。adrenotools 的驱动加载入口编入
`libanmican-vulkan.so`，AAR 另包含 `libmain_hook.so` 和 `libhook_impl.so`。驱动加载入口和 hook 实现通过
Prefab 动态链接 `:lib-linkernsbypass` 提供的 `liblinkernsbypass.so`。加载自定义驱动时，Android linker
从 base APK 或 ABI split 的 `!/lib/arm64-v8a` 搜索 hook 及其依赖。APK 保留这些库为未压缩条目，供
linker 直接加载。构建步骤见 [构建组件文档](../build-logic/README.md)。

## 代码导航

| 职责                | 实现                                                                                                                                                 |
|---------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|
| ELF 头和大小预检    | [DriverBinary.kt](src/main/java/org/anmican/vulkan/DriverBinary.kt)                                                                                  |
| 驱动来源和加载准备  | [KnownVulkanDrivers.kt](src/main/java/org/anmican/vulkan/KnownVulkanDrivers.kt)、[VulkanDriver.kt](src/main/java/org/anmican/vulkan/VulkanDriver.kt) |
| Vulkan loader 加载  | [VulkanRuntime.kt](src/main/java/org/anmican/vulkan/VulkanRuntime.kt)、[vulkan_loader.cpp](src/main/cpp/vulkan_loader.cpp)                           |
| 能力采集与报告      | [VulkanProbe.kt](src/main/java/org/anmican/vulkan/VulkanProbe.kt)、[vulkan_caps.cpp](src/main/cpp/vulkan_caps.cpp)                                   |
| 原生 feature 查询项 | [vulkan_capabilities.h](src/main/cpp/vulkan_capabilities.h)                                                                                          |
| Minecraft 版本要求  | [MinecraftVulkanRequirements.kt](../app/src/main/java/org/anmican/launcher/components/vulkan/MinecraftVulkanRequirements.kt)                               |
