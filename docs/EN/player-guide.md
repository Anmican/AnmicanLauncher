# Player guide

[简体中文](../player-guide.md) | English

This guide walks you through installing the APK and playing Minecraft. To build the launcher from source or explore the code, see [Development and builds](../../README.md#development-and-builds).

## 1. Which APK should I download?

| APK | When to use it |
| --- | --- |
| `Anmican.apk` | **Start here.** It includes OpenJDK 25 and the LWJGL native libraries. |
| `Anmican-withTurnip.apk` | Try this on Snapdragon devices with Adreno graphics if the system Vulkan driver causes startup failures or rendering problems. |
| `-noJRE` or `-noNatives` | Choose these variants only if you plan to import your own Java 25 runtime or native library ZIP, respectively. |

## 2. Launch your first game

1. **Install Minecraft.** Open **Versions** on the left and select **Install** in the upper right. Choose **26.3 Snapshot 4 or later** with vanilla, Fabric or NeoForge.
   - If downloads are slow in China, go to **Settings → Launcher settings** and switch the Minecraft, Fabric or NeoForge download source to **BMCLAPI**.
2. **Add an account.** On **Home**, select the account card to add an offline account or sign in with Microsoft.
3. **Install native libraries.** Under **Settings → Native libraries**, import the bundled LWJGL package. Select **Download JNA** to install JNA from Maven Central. If you’re offline, import a compatible JNA ZIP instead.
4. **Check and select Java and Vulkan.** The main button on **Home** shows what’s missing. Tap it to open **Java runtime** or **Vulkan driver** in Settings.
   - The first time you use a runtime or driver, select **Check**. Once it passes, select it for use. If you installed the Turnip APK or imported a custom `.so` driver, you can select it here.
5. **Adjust the screen edges (optional).** If rounded corners or a camera cutout obscure the game, adjust the side padding in pixels under **Settings → Global game settings**.
6. **Launch the game.** Return to **Home**, confirm your version and account, then tap **Launch**.

## 3. Touch controls and gestures

The touch tutorial appears the first time you launch the game. To review gestures while playing, open the in-game touch settings. To replay the tutorial, go to **Settings → About → Reset touch tutorial**.

### Gesture reference

| Gesture | In game (mouse captured) | Menus and inventory (mouse released) |
| --- | --- | --- |
| Tap with one finger | Right-click to use, place or interact | Left-click |
| Drag with one finger | Look around | Drag with the left mouse button held down |
| Hold with one finger | Hold the left mouse button to mine until you lift your finger | Hold the right mouse button until you lift your finger |
| Swipe horizontally with two fingers | Change hotbar slots | — |
| Swipe vertically with two fingers | — | Scroll through lists |

**To move while mining**, use the joystick on the left or the left mouse button on the right. Touching an empty part of the screen with a second finger interrupts a long press on the game view.

### Sensitivity and control layouts

- **Adjust controls while playing.** Open the in-game touch settings to change look sensitivity, long press delay (default 300 ms) or menu scroll speed. Changes take effect immediately.
- **Change layouts.** Under **Settings → Control layouts**, import an ACL 1.0 control pack (JSON or ZIP) or export the built-in layout as a template. You can’t directly import Zalith Launcher 2 v12 packs. If a previously selected pack fails to load after an upgrade, the launcher keeps the pack and uses the built-in layout.

## 4. Worlds, backups and logs

The launcher scans only the `versions/` folder in its app-specific storage. The default path is `/sdcard/Android/data/org.anmican.launcher/files/versions/`. Files in previously configured custom folders stay where they are. The launcher doesn’t move them automatically.

**Back up important worlds and mods outside app storage before uninstalling the launcher or clearing its data.** Android deletes the contents of the default instance folder in both cases.

If the game crashes or reports an error, open the affected instance’s folder and look for these files.

- Game log — `logs/latest.log`
- Crash reports — `crash-reports/`

When reporting an issue, attach the log or crash report and include your device model, Android version and Vulkan driver (system or Turnip).
