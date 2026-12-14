/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.util.Log
import androidx.compose.runtime.collectAsState
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadHandle
import org.anmican.launcher.download.DownloadNetworkGuard
import org.anmican.launcher.download.DownloadState
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.tasks.TaskState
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
    private val tasks: TaskRegistry,
    private val mutableState: MutableStateFlow<VersionInstallUiState>,
) {
    private val meteredControllers = ConcurrentHashMap<TaskId, MeteredDownloadController>()

    private enum class MeteredPauseState { None, AwaitingDecision, WaitingForWifi }

    private inner class MeteredDownloadController(
        private val task: TaskHandle,
        private val details: InstallTaskLog,
        private val publishUi: Boolean,
    ) : DownloadNetworkGuard {
        @Volatile
        var allowMetered = false
            private set

        @Volatile
        var session: DownloadSession? = null

        @Volatile
        private var reopenedModalForMetered = false

        private val mutablePauseState = MutableStateFlow(MeteredPauseState.None)
        val pauseState = mutablePauseState.asStateFlow()

        override suspend fun shouldPauseOnMetered(): Boolean =
            !allowMetered && Settings.data.first().download.warnOnMeteredNetwork

        override fun onPausedForMetered(handle: DownloadHandle) {
            mutablePauseState.value = MeteredPauseState.AwaitingDecision
            details.append(appString(R.string.metered_download_paused_log))
            val prompt = appString(R.string.metered_download_awaiting_confirmation)
            if (task.pause(message = prompt, reopenModal = true)) {
                reopenedModalForMetered = true
            }
            updateUiPaused(paused = true, pauseMessage = prompt)
        }

        fun waitForWifi() {
            if (mutablePauseState.value != MeteredPauseState.AwaitingDecision) return
            mutablePauseState.value = MeteredPauseState.WaitingForWifi
            reopenedModalForMetered = false
            details.append(appString(R.string.waiting_for_wifi_log))
            val waiting = appString(R.string.waiting_for_wifi_auto_resume)
            task.pause(message = waiting, reopenModal = false)
            tasks.minimizeModal(task.id)
            updateUiPaused(paused = true, pauseMessage = waiting)
        }

        fun allowMeteredAndResume() {
            allowMetered = true
            if (mutablePauseState.value != MeteredPauseState.None) {
                mutablePauseState.value = MeteredPauseState.None
                val shouldMinimize = reopenedModalForMetered
                reopenedModalForMetered = false
                details.append(appString(R.string.metered_download_allowed_log))
                task.resume(appString(R.string.continuing_on_metered))
                if (shouldMinimize) tasks.minimizeModal(task.id)
                updateUiPaused(paused = false, pauseMessage = null)
                session?.resumeFromMeteredApproval()
            }
        }

        fun resumeBecauseWarningDisabled() {
            if (mutablePauseState.value == MeteredPauseState.None) return
            mutablePauseState.value = MeteredPauseState.None
            val shouldMinimize = reopenedModalForMetered
            reopenedModalForMetered = false
            details.append(appString(R.string.metered_warning_disabled_log))
            task.resume(appString(R.string.resuming_download))
            if (shouldMinimize) tasks.minimizeModal(task.id)
            updateUiPaused(paused = false, pauseMessage = null)
            session?.resumeFromMeteredApproval()
        }

        override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) {
            if (wasPausedForMetered || mutablePauseState.value != MeteredPauseState.None) {
                mutablePauseState.value = MeteredPauseState.None
                val shouldMinimize = reopenedModalForMetered
                reopenedModalForMetered = false
                details.append(appString(R.string.wifi_restored_resuming_log))
                task.resume(appString(R.string.wifi_restored_resuming))
                if (shouldMinimize) tasks.minimizeModal(task.id)
                updateUiPaused(paused = false, pauseMessage = null)
            } else if (allowMetered) {
                details.append(appString(R.string.wifi_connected_new_connections_log))
            }
        }

        private fun updateUiPaused(paused: Boolean, pauseMessage: String?) {
            if (!publishUi) return
            mutableState.update { current ->
                val installing = current.task as? VersionInstallTaskState.Installing ?: return@update current
                current.copy(
                    task = installing.copy(
                        pausedForMetered = paused,
                        pauseMessage = pauseMessage,
                    )
                )
            }
        }
    }

    fun observe(scope: CoroutineScope) {
        scope.launch {
            Settings.data.map { it.download.warnOnMeteredNetwork }
                .distinctUntilChanged()
                .collect { warn ->
                    if (!warn) {
                        meteredControllers.values.toList().forEach {
                            it.resumeBecauseWarningDisabled()
                        }
                    }
                }
        }
    }

    fun register(task: TaskHandle, details: InstallTaskLog, publishUi: Boolean) {
        meteredControllers[task.id] = MeteredDownloadController(task, details, publishUi)
    }

    fun remove(id: TaskId) {
        meteredControllers.remove(id)
    }

    internal fun canContinueOnMetered(id: TaskId): Boolean =
        meteredControllers[id]?.pauseState?.value != null &&
            meteredControllers[id]?.pauseState?.value != MeteredPauseState.None

    internal fun continueOnMetered(id: TaskId) {
        meteredControllers[id]?.allowMeteredAndResume()
    }

    @androidx.compose.runtime.Composable
    fun InstallOrMeteredDialog(
        task: org.anmican.launcher.tasks.TaskSnapshot,
        log: InstallTaskLog,
        onCancel: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        val controller = meteredControllers[task.id]
        val pauseState = controller?.pauseState?.collectAsState()?.value ?: MeteredPauseState.None
        if (pauseState == MeteredPauseState.AwaitingDecision && task.state is TaskState.Paused) {
            MeteredNetworkDownloadDialog(
                taskTitle = task.title,
                onWaitForWifi = { controller?.waitForWifi() },
                onContinueOnMetered = { controller?.allowMeteredAndResume() },
                onCancel = onCancel,
            )
        } else {
            InstallLogDialog(
                task = task,
                log = log,
                onCancel = onCancel,
                dismiss = onDismiss,
                pausedForMetered = task.state is TaskState.Paused && pauseState != MeteredPauseState.None,
                onContinueOnMetered = controller?.let { { it.allowMeteredAndResume() } },
            )
        }
    }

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
            check(expectedDirectory == null || directory == expectedDirectory) { app.getString(R.string.check_instance_folder) }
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
        val controller = checkNotNull(meteredControllers[task.id])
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
                val paused = progress.state == DownloadState.Paused ||
                    controller.pauseState.value != MeteredPauseState.None
                if (publishUi) {
                    mutableState.update { current ->
                        val prev = current.task as? VersionInstallTaskState.Installing
                        current.copy(
                            task = VersionInstallTaskState.Installing(
                                phase = phase,
                                progress = progress,
                                pausedForMetered = paused,
                                pauseMessage = if (paused) prev?.pauseMessage else null,
                            )
                        )
                    }
                }
                if (!paused) {
                    val status = VersionInstallTaskState.Installing(phase, progress)
                    task.update(status.detail, status.fraction)
                }
            },
            networkGuard = controller,
        )
        controller.session = operation
        cancellation.operation = operation
        val result = try {
            action(operation)
        } finally {
            controller.session = null
        }
        val message = when {
            result.cancelled -> app.getString(R.string.install_canceled)
            result.ok -> app.getString(R.string.operation_complete, details.instance, verb)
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
