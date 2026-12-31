# Anmican Launcher

English | [简体中文](README.zh-CN.md)

Run Minecraft Java Edition on ARM64 Android devices with **native Vulkan**.

> **NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

## Quick start

1. Install `Anmican.apk`. It includes OpenJDK 25 and LWJGL. On a compatible Snapdragon device, try `Anmican-withTurnip.apk` if the system driver fails.
2. On Home, tap **Install game** to install **Minecraft 1.20 or later** (vanilla, Fabric or NeoForge) or a Modrinth modpack. Tap **Import file** to open a local `.mrpack`.
3. Tap the account card to add an offline account or sign in with Microsoft.
4. The launcher chooses download sources automatically, syncs bundled components and checks Java and Vulkan in the background.
5. Tap **Launch** on Home. To switch versions, swipe the cover or tap it to open **Versions**, tap a card to view details, then tap it again to switch.

The launcher follows the device language and supports English and Simplified Chinese. On Android 13 and later, choose **Settings → Launcher settings → Launcher language** to override the system default. Minecraft has a separate **Game language** setting on the same page.

On first setup, the launcher sets the default game language to `zh_cn` for Chinese system locales and `en_us` for all others. Changing the system or launcher language later leaves this setting and existing game options intact.

The [player guide](docs/EN/player-guide.md) covers setup, touch gestures, control layouts and troubleshooting.

## Requirements

| Component | Requirement | Notes |
| --- | --- | --- |
| Android | 11 or later | ARM64 (`arm64-v8a`) |
| Minecraft Java Edition | 1.20 or later | Versions before 26.3 Snapshot 4 use GLFW and MobileGlues. From 26.3 Snapshot 4 onward, the launcher uses SDL3 and Vulkan. |
| Java | 25 | Required since Minecraft 26.1. |
| OpenGL | Install the official [MobileGlues APK](https://github.com/MobileGL-Dev/MobileGlues-release/releases) separately | Required only for GLFW versions. Return to the launcher after installation. |
| Vulkan | Compatible GPU and driver | Check the system driver or a custom driver under **Settings → Vulkan drivers**. |

The maintainer has only tested Snapdragon devices. Mali GPUs are untested. PanVK Kbase may be an option on some devices. Please open an issue if you encounter problems.

## APK variants

The default `Anmican.apk` includes the Java runtime and native libraries. Turnip is distributed separately or in the `-withTurnip` variant.

| Component | Contents | Purpose |
| --- | --- | --- |
| Java runtime | OpenJDK 25 for ARM64 | Runs Minecraft Java Edition |
| Native libraries | LWJGL, JNA, SDL3 and GLFW | Graphics, windows, input and audio |
| Graphics driver support | Driver loader and optional Turnip | Alternative to the system driver on compatible hardware |

The `-noJRE` suffix indicates that the Java runtime is omitted. All APKs include LWJGL natives and JNA Dispatch. See [package contents](build-logic/README.md#分发包内容).

## Back up your worlds

**Uninstalling the launcher or clearing its data deletes the default instance folder**, including worlds and mods.

Instances live in `/sdcard/Android/data/org.anmican.launcher/files/versions/`. Back up worlds outside app storage before clearing data or uninstalling. Previously configured external folders stay on disk and are no longer scanned. See [storage, backups and logs](docs/EN/player-guide.md#4-worlds-backups-and-logs).

## Known issues

Open an issue if you need help with either of these limitations.

- **Narrator is unavailable.** The Flite dependency for NarratorLinux is missing.
- **A second touch can interrupt mining.** Touching empty space with a second finger releases the mouse button held by the first finger. Use the joystick and the floating LMB button to mine while moving.

## License

Anmican Launcher is licensed under MPL-2.0. Bundled third-party components retain their respective licenses. The APK includes notices in `assets/licenses/` and the runtime’s `legal/` directory.

## Projects used

### Anmican projects

- [AndroidJre-build](https://github.com/Anmican/AndroidJre-build) provides the Java runtime for Android.
- [AndroidLWJGL-build](https://github.com/Anmican/AndroidLWJGL-build) provides the native libraries used by LWJGL.
- [AndroidGLFW-build](https://github.com/Anmican/AndroidGLFW-build) provides Android window and input support for games that use GLFW.
- [libadrenotools](https://github.com/Anmican/libadrenotools) loads custom Vulkan drivers without root access.

### Third-party components

- [SDL3](https://github.com/libsdl-org/SDL) provides windowing, input and audio.
- [Mesa Turnip](https://github.com/The412Banner/Banners-Turnip/releases/tag/v26.3.0-20261015-r7) provides an open-source Vulkan driver for compatible Adreno devices.
- [MobileGlues](https://github.com/MobileGL-Dev/MobileGlues-release) is a separately installed OpenGL compatibility plugin.
- [Material Symbols](https://github.com/google/material-design-icons) supplies the launcher icons.

For Gradle dependencies and versions, see the [version catalog](gradle/libs.versions.toml) and each module’s `build.gradle.kts`.

## Acknowledgments

We thank the following projects for inspiring the launcher’s design.

- [PCL](https://github.com/Meloong-Git/PCL) informed BMCLAPI mirror rules and parts of the download and launch workflows.
- [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android) demonstrated how to start a JVM inside an Android app process.
