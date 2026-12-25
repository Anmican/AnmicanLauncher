/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.anmican.launcher.components.bundled.BundledManifest
import org.anmican.launcher.components.jre.JreStorage
import org.anmican.launcher.components.natives.NativeComponentManager
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.components.probe.ProbeCache
import org.anmican.launcher.download.AndroidDownloadNetworkMonitor
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.game.AndroidGameProcessProbe
import org.anmican.launcher.game.FileGameSessionOutcomeStore
import org.anmican.launcher.game.LauncherRunController
import org.anmican.launcher.game.effectiveRenderScale
import org.anmican.launcher.game.gameSessionOutcomeFile
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.version.InstanceManager
import org.anmican.launcher.version.VersionInstallService
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.version.metadata.VersionManifestStore

/** Process-local application dependencies; native probe/game processes have their own instance. */
class AnmicanApplication : Application() {
    val tasks = TaskRegistry()
    internal val manifestStore by lazy {
        VersionManifestStore(cacheDir.toPath()) { onUpdate ->
            DownloadEngine.shared.fetch(
                VersionManifest.URL,
                validate = { bytes ->
                    runCatching {
                        !VersionManifest.parse(bytes.decodeToString(throwOnInvalidSequence = true)).versions.isNullOrEmpty()
                    }.getOrDefault(false)
                },
                onUpdate = onUpdate,
            )
        }
    }
    internal val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val networkMonitor by lazy { AndroidDownloadNetworkMonitor(this) }
    internal val instanceManager by lazy {
        check(getProcessName() == applicationInfo.processName)
        InstanceManager(checkNotNull(getExternalFilesDir(null)).toPath())
    }
    internal val versionInstaller by lazy { VersionInstallService(this, tasks, instanceManager) }
    internal val bundledManifest by lazy { BundledManifest.load(assets) }
    internal val probeCache by lazy { ProbeCache(noBackupFilesDir.toPath().resolve("probe-cache.json")) }
    internal val jreStorage by lazy {
        JreStorage(
            userRoot = filesDir.toPath().resolve("components/jre"),
            bundledRoot = noBackupFilesDir.toPath().resolve("bundled/jre"),
        )
    }
    internal val nativeComponents by lazy {
        NativeComponentManager(
            storage = runtimeNativePackages(),
            cacheDir = cacheDir.toPath(),
            scope = backgroundScope,
            bundledRoot = noBackupFilesDir.toPath().resolve("bundled/natives"),
            bundledAssets = bundledManifest.natives,
            openBundledAsset = { assets.open(it) },
        )
    }
    internal val gameRun by lazy {
        LauncherRunController(
            AndroidGameProcessProbe(this),
            FileGameSessionOutcomeStore(gameSessionOutcomeFile(this)),
        )
    }
    override fun onCreate() {
        super.onCreate()
        resolveString = { id, args -> resources.getString(id, *args) }
        val processName = getProcessName()
        val launcherProcess = processName == applicationInfo.processName
        if (launcherProcess || processName == "${applicationInfo.processName}:game") {
            RuntimeGameSettings.initialize(this)
        }
        if (launcherProcess) {
            Settings.initialize(this)
            org.anmican.launcher.account.AccountManager.initialize(this)
            DownloadEngine.shared.configureNetworkMonitor(networkMonitor)
            versionInstaller
            backgroundScope.launch {
                val runtime = RuntimeGameSettings.data.first()
                if (!runtime.displaySettingsMigrated) {
                    val legacyGame = Settings.data.first().game
                    RuntimeGameSettings.updateData { current ->
                        if (current.displaySettingsMigrated) {
                            current
                        } else {
                            current.copy(
                                displaySettingsMigrated = true,
                                sidePaddingPx = legacyGame.sidePaddingPx,
                                renderScale = legacyGame.effectiveRenderScale,
                            )
                        }
                    }
                }
                manifestStore.loadCache()
                try {
                    manifestStore.refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("AnmicanLauncher", getString(R.string.cannot_refresh_version_manifest), error)
                }
            }
        }
    }
}

// Background operations that still publish plain strings use the process resources.
// Resolve on demand so changes to the app locale are reflected in subsequent events.
internal lateinit var resolveString: (Int, Array<out Any?>) -> String

internal fun appString(@StringRes id: Int, vararg args: Any?): String =
    resolveString(id, args)
