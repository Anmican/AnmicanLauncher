# lib-jre

在 Android arm64 上解包和运行 OpenJDK。

| 入口                                                                          | 用途                                                                |
|-------------------------------------------------------------------------------|---------------------------------------------------------------------|
| [JreArchive.unpackInto](src/main/java/org/anmican/launcher/jre/JreArchive.kt) | 解包 tar.xz 或 tar.zst，并校验 JRE 目录。调用方负责清理失败的导入。 |
| [JreImage.inspect](src/main/java/org/anmican/launcher/jre/JreImage.kt)        | 读取 `release`，检查架构、模块、必要文件和原生库的 ELF 头。         |
| [JvmProbe.check](src/main/java/org/anmican/launcher/jre/JvmProbe.kt)          | 运行 `java -version`，将实际主版本与 `release` 核对。               |
| [JvmLauncher.launch](src/main/java/org/anmican/launcher/jre/JvmLauncher.kt)   | 在指定工作目录运行 Java 命令行，返回退出码。                        |

## 目录检查

```kotlin
val image = JreImage(jreDirectory)
val report = image.inspect(minimumJavaVersion = 25)
```

`inspect()` 返回检查报告，`requireValid()` 在相同检查失败时抛出异常。传入 `minimumJavaVersion` 可额外检查最低主版本。已检测的 JRE 启动前使用 `requireLaunchable()` 核对版本及两个入口库 `lib/libjli.so`、`lib/server/libjvm.so`，省去全目录扫描。

## 检测与启动

调用方在独立进程的后台线程执行检测或启动。两者共用一次执行机会，重试时需要新进程。调用方负责处理超时、崩溃和进程退出。

`JvmLauncher` 通过 `System.loadLibrary("anmican_jre")` 加载 JNI 库。原生代码在传入的 linker 命名空间中打开 `libjli.so`，处理信号后调用 `JLI_Launch`。原生加载失败时，`JvmFailure` 包含失败阶段、错误码和原因。实现见 [jre.cpp](src/main/cpp/jre.cpp)。

## 测试

```powershell
.\gradlew.bat :lib-jre:testDebugUnitTest
```

单元测试覆盖目录检查与进程占用。归档解包测试见 `:app` 模块，JNI 加载、信号处理和 JVM 启动需要在 Android 设备上验证。
