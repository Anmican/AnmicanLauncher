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
| `VulkanProbe.inspect`                         | 通过真实 loader 创建临时实例并检查能力。至少一个物理设备满足基线时 `Caps.ok` 为真。报告展示第一个通过的设备，全部失败时展示首个设备的结果。             |

构建使用 [Anmican/libadrenotools](https://github.com/Anmican/libadrenotools) 的固定提交。显式选择驱动时，
`VulkanRuntime` 用 `adrenotools_open_libvulkan_no_fallback` 打开 loader。hook 按候选文件的绝对路径加载
HAL，加载失败时禁止回退到系统 HAL。探测通过该 loader 创建 Vulkan 实例并枚举物理设备，启动游戏前会检查探测结果。

自定义加载走 Android HAL 和 adrenotools 支持的命名空间。随包 Turnip 是面向兼容 Adreno 设备的候选。桌面
ICD、ZIP 驱动包和依赖额外私有库的驱动需要各自的集成。

启动器在 `:componentProbe` 检测，在 `:game` 重新打开 loader 并检查。独立 VulkanProbe 在新的 `:probe`
进程执行相同操作。游戏进程通过能力检查后，由 App 安装自定义驱动的游戏适配。临时实例在检查结束后销毁，loader
和 hook 在各自进程退出时回收。相关流程见 [启动器](../app/README.md#内置环境检测)
和 [VulkanProbe](../vulkanprobe/README.md#进程与报告)。

## Minecraft 26.3 检测基线

以项目实际支持的 26.3 客户端为参照，核对 `VulkanInstance`、`VulkanBackend`、`VulkanFeatureSets` 和
`VulkanPhysicalDevice`。未来版本的要求可能调整。

- loader 至少提供 Vulkan 1.1 实例级功能。探测按客户端的请求用 Vulkan 1.2 创建实例，物理设备须支持
  Vulkan 1.2
  或更高。实例和物理设备版本可独立，见 [Vulkan 规范](https://docs.vulkan.org/refpages/latest/refpages/source/VkApplicationInfo.html)。
- 实例须提供 `VK_KHR_surface` 和 `VK_KHR_android_surface`。设备须提供 `VK_KHR_swapchain`、
  `VK_KHR_dynamic_rendering`、`VK_KHR_synchronization2`、`VK_KHR_push_descriptor` 和
  `VK_EXT_vertex_attribute_divisor`。即使设备支持更高的核心版本，26.3 客户端仍按这些扩展名检查。
- 至少一个队列族同时支持图形和计算。实际呈现支持仍取决于 SDL 及对应 surface。
- 必需 feature 为 `multiDrawIndirect`、`drawIndirectFirstInstance`、`samplerAnisotropy`、
  `shaderDrawParameters`、`timelineSemaphore`、`hostQueryReset`、`synchronization2`、`dynamicRendering`
  和 `vertexAttributeInstanceRateDivisor`。
- `VK_EXT_multi_draw` 的 `multiDraw` 与线框渲染的 `fillModeNonSolid` 是可选项，缺失时仍可通过基线。

探测范围止于实例创建、物理设备枚举及能力查询。逻辑设备创建、Android
Surface、Swapchain、游戏绘制、性能及稳定性需要在游戏进程中验证。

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

| 职责                 | 实现                                                                                                                                                 |
|----------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|
| ELF 头和大小预检     | [DriverBinary.kt](src/main/java/org/anmican/vulkan/DriverBinary.kt)                                                                                  |
| 驱动来源和加载准备   | [KnownVulkanDrivers.kt](src/main/java/org/anmican/vulkan/KnownVulkanDrivers.kt)、[VulkanDriver.kt](src/main/java/org/anmican/vulkan/VulkanDriver.kt) |
| Vulkan loader 加载   | [VulkanRuntime.kt](src/main/java/org/anmican/vulkan/VulkanRuntime.kt)、[vulkan_loader.cpp](src/main/cpp/vulkan_loader.cpp)                           |
| 能力采集与报告       | [VulkanProbe.kt](src/main/java/org/anmican/vulkan/VulkanProbe.kt)、[vulkan_caps.cpp](src/main/cpp/vulkan_caps.cpp)                                   |
| Minecraft 能力检查项 | [vulkan_requirements.h](src/main/cpp/vulkan_requirements.h)                                                                                          |
