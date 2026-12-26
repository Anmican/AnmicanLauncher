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

1. **Install a game.** On Home, tap **Install game** and choose Minecraft 26.3 Snapshot 4 or later (vanilla, Fabric or NeoForge). Open **Modpacks** to search Modrinth or tap **Import file** for a local `.mrpack`.
   - The launcher automatically selects official sources or mirrors such as [BMCLAPI](https://bmclapidoc.bangbang93.com/). Tap the task button at the top right to view progress.
2. **Add an account.** Tap the account card on Home to add an offline account or sign in with Microsoft.
3. **Check readiness.** The launcher syncs bundled components and checks Java and Vulkan in the background. If Home reports that JNA is missing, download or import a compatible JNA ZIP under **Settings → Native libraries**.
4. **Choose the active version.** Swipe the cover on Home to switch games. You can also tap the cover to open **Versions**. Tap a card to view details, then tap it again to switch. A checkmark marks the version that will launch.
   - Hold the cover on Home to open launch settings. To share a modpack, select a version in **Versions** and tap **Export modpack** to save a `.mrpack` file.
5. **Adjust the display (optional).** Tap the floating button in game and open **Display** to adjust resolution and side padding immediately. Before launch, use **Settings → Global launch settings → Display and input**.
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
