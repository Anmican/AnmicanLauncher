# VulkanProbe

正式安装 AnmicanLauncher 前独立安装的 Android arm64 Vulkan 环境检测工具。

## 代码导航

| 流程                         | 入口                                                                                                                              |
|------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| 操作界面、文件选择与报告恢复 | [MainActivity](src/main/java/org/anmican/launcher/vulkanprobe/MainActivity.kt#L13)                                                |
| 独立进程中的检测与退出       | [ProbeActivity](src/main/java/org/anmican/launcher/vulkanprobe/ProbeActivity.kt#L11)、[进程声明](src/main/AndroidManifest.xml#L1) |
| 外部驱动导入与校验           | [ProbeDriverImport.copy](src/main/java/org/anmican/launcher/vulkanprobe/ProbeDriverImport.kt)                                     |
| 报告结构与原子持久化         | [Reports](src/main/java/org/anmican/launcher/vulkanprobe/Reports.kt#L8)                                                           |
| 共享加载器与能力判定         | [lib-vulkan](../lib-vulkan/README.md#代码导航)                                                                                    |

## 使用

```powershell
.\gradlew.bat :vulkanprobe:assembleDebug --offline
# 连接设备后直接安装
.\gradlew.bat :vulkanprobe:installDebug --offline
```

缓存不齐时先联网准备依赖。APK 位于 `build/outputs/apk/debug/`。

1. 先点击“检测系统驱动”，查看设备原装驱动报告的 Vulkan 能力。
2. 选择随包内置的 Turnip 进行检测，也可以通过系统文件选择器选择其他 arm64 驱动 `.so`
   。未知驱动在导入和加载前分别需要确认。
3. 查看系统与候选驱动各自的报告，使用“复制检测报告”留存或反馈。

随包 Turnip 是可测试的候选，不是通用驱动。外部驱动通过库现有的 adrenotools 加载路径测试，
不会因为设备型号猜测兼容性，也不会因一个候选失败而宣告整台设备不支持 Vulkan。
目前导入支持单个 arm64 驱动 SO；格式、大小限制与 SHA-256 记录规则见
[ProbeDriverImport.copy](src/main/java/org/anmican/launcher/vulkanprobe/ProbeDriverImport.kt) 的注释。
需要额外私有依赖、特殊命名空间或不同厂商加载机制的驱动仍需单独适配。

## 进程与报告

主界面不加载 Vulkan。每次检测在全新的 `:probe` 进程中运行，结束后返回主界面并回收进程，
避免先检测宿主后测试自定义驱动时受到之前 loader、实例或 hook 状态影响。
返回键可以中止检测。正常报告分别保存系统、随包、外部驱动的最近一次结果。
原生崩溃或进程终止会标记为中断，不能当作缺少 Vulkan 能力；详细崩溃原因请查看 logcat / tombstone。

报告包含设备系统信息、检测时间、驱动来源/哈希（自定义驱动）、loader 和物理设备的 Vulkan API 版本、
设备名、驱动 ID、扩展、已采集的 feature 和原生错误。未知异常保留堆栈。数据保存在自身内部目录，不随备份迁移。
启动器按游戏版本判断兼容性，窗口呈现和绘制需要实际启动验证。

Probe 与主程序可独立安装、独立卸载；不会自动安装主程序，也不会跨应用写入驱动或替主程序选择驱动。
主程序自行检测并保存驱动选择，见[内置环境检测](../app/README.md#内置环境检测)。

## 验证

```powershell
.\gradlew.bat :vulkanprobe:testDebugUnitTest --offline
```

导入校验见 [DriverImportTest](src/test/java/org/anmican/launcher/vulkanprobe/DriverImportTest.kt#L1)。
驱动加载、原生崩溃后的报告恢复和进程回收需要设备验证。
