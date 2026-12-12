/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import org.anmican.launcher.components.ComponentSettings

import android.app.Application
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.components.jre.JreStorage
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.ui.versions.VersionInstallRepository
import org.anmican.launcher.version.metadata.VersionManifest
import org.anmican.launcher.version.metadata.VersionManifestStore

/** Process-local application dependencies; native probe/game processes have their own instance. */
class AnmicanApplication : Application() {
    val tasks = TaskRegistry()
    internal val manifestStore by lazy {
        VersionManifestStore(cacheDir.toPath()) {
            DownloadEngine.shared.fetchBytes(VersionManifest.URL)
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val jreStorage by lazy { JreStorage(noBackupFilesDir.toPath().resolve("jre")) }
    internal val componentSettings by lazy { ComponentSettings(noBackupFilesDir) }
    override fun onCreate() {
        super.onCreate()
        val processName = getProcessName()
        val launcherProcess = processName == applicationInfo.processName
        if (launcherProcess || processName == "${applicationInfo.processName}:game") {
            RuntimeGameSettings.initialize(this)
        }
        if (launcherProcess) {
            Settings.initialize(this)
            org.anmican.launcher.account.AccountManager.initialize(this)
            DownloadEngine.shared.configureSources {
                Settings.data.first().download
            }
            VersionInstallRepository.get(this)
            scope.launch {
                manifestStore.loadCache()
                try {
                    manifestStore.refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("AnmicanLauncher", "无法刷新版本清单", error)
                }
            }
        }
    }
}
