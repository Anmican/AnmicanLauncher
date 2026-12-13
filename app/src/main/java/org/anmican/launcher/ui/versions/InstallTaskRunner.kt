/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.util.Log
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.InstanceInstaller
import org.anmican.launcher.version.acquireInstanceLock
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.files.InstallSummary

internal class InstallCancellation {
    var job: Job? = null
    var operation: DownloadSession? = null
    fun cancel() {
        operation?.cancel() ?: job?.cancel()
    }
}

internal class InstallTaskRunner(
    private val app: AnmicanApplication,
    private val mutableState: MutableStateFlow<VersionInstallUiState>,
) {
    suspend fun withInstance(
        name: String,
        details: InstallTaskLog,
        expectedDirectory: Path? = null,
        newInstall: Boolean = false,
        action: suspend (InstanceInstaller) -> InstallSummary,
    ): InstallSummary = withContext(Dispatchers.IO) {
        val preferences = Settings.data.first().version
        val root = GameDirectory.resolve(app, preferences.gameDirectory)
        root.prepare()
        acquireInstanceLock(app.noBackupFilesDir.toPath(), name).use {
            val manager = root.manager()
            val directory = manager.instanceDir(name).toAbsolutePath().normalize()
            check(expectedDirectory == null || directory == expectedDirectory) { "实例目录已切换，请在版本库确认后重试" }
            if (!newInstall || java.nio.file.Files.notExists(directory)) details.directory = directory
            action(InstanceInstaller(manager, preferences))
        }
    }

    suspend fun performInstall(
        task: TaskHandle,
        details: InstallTaskLog,
        cancellation: InstallCancellation,
        verb: String,
        publishUi: Boolean = true,
        action: suspend (DownloadSession) -> InstallSummary,
    ) {
        var phase: InstallPhase? = null
        val operation = DownloadSession(
            cacheDir = app.cacheDir.toPath(),
            onLog = { Log.i("AnmicanLauncher", it); details.append(it) },
            onPhase = { stage ->
                if (stage != InstallPhase.DONE) {
                    phase = stage
                    val status = VersionInstallTaskState.Installing(stage)
                    if (publishUi) mutableState.update { it.copy(task = status) }
                    details.append(stage.label)
                    task.update(stage = status.stage)
                }
            },
            onDownloadProgress = { progress ->
                val status = VersionInstallTaskState.Installing(phase, progress)
                if (publishUi) mutableState.update { it.copy(task = status) }
                task.update(status.detail, status.fraction)
            },
        )
        cancellation.operation = operation
        val result = action(operation)
        val message = when {
            result.cancelled -> "操作已取消，已下载文件会保留，可从版本管理中修复"
            result.ok -> "${details.instance} ${verb}完成"
            else -> details.failure(result.assets ?: result.clientAndLibs)
        }
        if (publishUi) mutableState.update { it.copy(task = VersionInstallTaskState.Idle, downloadMessage = message) }
        details.append(message)
        when {
            result.cancelled -> task.cancelled(message)
            result.ok -> task.succeed(message)
            else -> task.fail(message)
        }
    }
}
