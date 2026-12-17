# Anmican Launcher

English | [简体中文](README.zh-CN.md)

Run Minecraft Java Edition on ARM64 Android devices with **native Vulkan**.

> **NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

## Quick start

1. Install `Anmican.apk`. It includes OpenJDK 25 and LWJGL. On a compatible Snapdragon device, try `Anmican-withTurnip.apk` if the system driver fails.
2. Open **Versions** and install a stable **Minecraft 26.3 or later** release. Choose vanilla, Fabric or NeoForge. In China, you can switch to BMCLAPI under **Settings → Launcher settings**.
3. Add an offline or Microsoft account on **Home**.
4. Under **Settings → Native libraries**, import the bundled LWJGL package and select **Download JNA**. You can also import a compatible JNA ZIP.
5. Follow the prompts on Home. Under **Settings**, check and select a **Java runtime** and a **Vulkan driver**, then launch the game.

The launcher follows the device language and supports English and Simplified Chinese. On Android 13 and later, choose **Settings → Launcher settings → Launcher language** to override the system default. Minecraft has a separate **Game language** setting on the same page.

On first setup, the launcher sets the default game language to `zh_cn` for Chinese system locales and `en_us` for all others. Changing the system or launcher language later leaves this setting and existing game options intact.

See the [player guide](docs/player-guide.md) for more help. The detailed guides and module documentation are in Chinese.

## Requirements

| Component | Requirement | Notes |
| --- | --- | --- |
| Android | 11 or later | ARM64 (`arm64-v8a`) |
| Minecraft Java Edition | Stable releases from 26.3 | Minecraft introduced Vulkan in 26.2 and switched from GLFW to SDL3 in 26.3, making Android integration easier. |
| Java | 25 | Required since Minecraft 26.1. |
| Vulkan | Compatible GPU and driver | Check the system driver or a custom driver under **Settings → Vulkan drivers**. |

The maintainer has only tested Snapdragon devices. Mali GPUs are untested. PanVK Kbase may be an option on some devices. Please open an issue if you encounter problems.

## APK variants

The default `Anmican.apk` includes the Java runtime and native libraries. Turnip is distributed separately or in the `-withTurnip` variant.

| Component | Contents | Purpose |
| --- | --- | --- |
| Java runtime | OpenJDK 25 for ARM64 | Runs Minecraft Java Edition |
| Native libraries | LWJGL, JNA and SDL3 | Graphics, windows, input and audio |
| Graphics driver support | Driver loader and optional Turnip | Alternative to the system driver on compatible hardware |

The `-noJRE` and `-noNatives` suffixes indicate that the runtime or native libraries are omitted, respectively. See [package contents](build-logic/README.md#分发包内容).

## Back up your worlds

**Uninstalling the launcher or clearing its data deletes the default instance folder**, including worlds and mods.

The default path is `/sdcard/Android/data/org.anmican.launcher/files/versions/`. To keep worlds outside app storage, grant all files access and set a custom folder under **Settings → About → Instance folder**. Changing folders does not move existing files. See [storage, backups and logs](docs/player-guide.md#4-存档位置备份与日志排查).

## Known issues

Open an issue if you need help with either of these limitations.

- **Narrator is unavailable.** The Flite dependency for NarratorLinux is missing.
- **A second touch can interrupt mining.** Touching empty space with a second finger releases the mouse button held by the first finger. Use the joystick and the floating LMB button to mine while moving.

## Development and builds

See the [build and distribution guide](build-logic/README.md#构建与分发) and [contributing guidelines](CONTRIBUTING.md). Start with the code navigation section in each module README. The [design directory](design/) records design decisions.

| Module | Responsibilities |
| --- | --- |
| [app](app/README.md) | Launcher UI, version installation and game startup |
| [lib-jre](lib-jre/README.md) | Runtime extraction, validation and JVM startup |
| [lib-vulkan](lib-vulkan/README.md) | Vulkan driver loading and compatibility checks |

### How the modules work together

The app manages JRE and Vulkan installation directories, component records, selection, deletion safeguards and locks for components in use.

- **Import** — The app creates a temporary directory and asks the relevant library to process and validate the files. It commits the installation on success and cleans up temporary files on failure.
- **Check** — The app runs the library in a temporary `:probe` process and ends the process after receiving the result.
- **Launch** — In the `:game` process, the app prepares arguments, the window and the driver, then starts the JVM through lib-jre. The process ends when the game exits.

See [component management](app/README.md#jre-与-vulkan-管理) and [game startup](app/README.md#启动) for implementation details.

## License

Anmican Launcher is licensed under MPL-2.0. Bundled third-party components retain their respective licenses. The APK includes notices in `assets/native-licenses/`, `assets/licenses/` and the runtime’s `legal/` directory.

## Acknowledgments

- [PCL](https://github.com/Meloong-Git/PCL) informed BMCLAPI mirror rules and parts of the download and launch workflows.
- [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android) demonstrated how to start a JVM inside an Android app process.
- [ZalithLauncher2](https://github.com/ZalithLauncher/ZalithLauncher2) inspired hotbar gestures. The overlay supports its v12 layout format.
- [libadrenotools](https://github.com/Anmican/libadrenotools) and [liblinkernsbypass](https://github.com/bylaws/liblinkernsbypass) (BSD-2-Clause) enable custom Vulkan drivers without root.
- [Mesa Turnip](https://github.com/The412Banner/Banners-Turnip/releases/tag/v26.3.0-20261015-r7) provides an open-source Vulkan driver for compatible Adreno devices.
- [AndroidLWJGL](https://github.com/yuyi2439/AndroidLWJGL) and [SDL3](https://github.com/libsdl-org/SDL/releases/tag/release-3.4.22) (zlib) provide native graphics, windowing, input, audio and JNI support. [Material Symbols](https://github.com/google/material-design-icons) (Apache-2.0) supplies the icons.

For Gradle dependencies and versions, see the [version catalog](gradle/libs.versions.toml) and each module’s `build.gradle.kts`.
