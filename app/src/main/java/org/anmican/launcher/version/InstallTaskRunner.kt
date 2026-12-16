/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import android.util.Log
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
    private val operationState: MutableStateFlow<VersionInstallOperationState>,
) {
    private val meteredControllers = ConcurrentHashMap<TaskId, MeteredDownloadController>()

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

        private val mutablePauseStatus = MutableStateFlow(MeteredPauseStatus())
        val pauseStatus = mutablePauseStatus.asStateFlow()

        override suspend fun shouldPauseOnMetered(): Boolean =
            !allowMetered && Settings.data.first().download.warnOnMeteredNetwork

        override fun onPausedForMetered(handle: DownloadHandle) {
            mutablePauseStatus.value = MeteredPauseStatus(awaitingDecision = true, pausedForMetered = true)
            details.append(appString(R.string.metered_download_paused_log))
            val prompt = appString(R.string.metered_download_awaiting_confirmation)
            if (task.pause(message = prompt, reopenModal = true)) {
                reopenedModalForMetered = true
            }
            updateUiPaused(paused = true, pauseMessage = prompt)
        }

        fun waitForWifi() {
            if (!mutablePauseStatus.value.awaitingDecision) return
            mutablePauseStatus.value = MeteredPauseStatus(awaitingDecision = false, pausedForMetered = true)
            reopenedModalForMetered = false
            details.append(appString(R.string.waiting_for_wifi_log))
            val waiting = appString(R.string.waiting_for_wifi_auto_resume)
            task.pause(message = waiting, reopenModal = false)
            tasks.minimizeModal(task.id)
            updateUiPaused(paused = true, pauseMessage = waiting)
        }

        fun allowMeteredAndResume() {
            allowMetered = true
            if (mutablePauseStatus.value.pausedForMetered) {
                mutablePauseStatus.value = MeteredPauseStatus()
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
            if (!mutablePauseStatus.value.pausedForMetered) return
            mutablePauseStatus.value = MeteredPauseStatus()
            val shouldMinimize = reopenedModalForMetered
            reopenedModalForMetered = false
            details.append(appString(R.string.metered_warning_disabled_log))
            task.resume(appString(R.string.resuming_download))
            if (shouldMinimize) tasks.minimizeModal(task.id)
            updateUiPaused(paused = false, pauseMessage = null)
            session?.resumeFromMeteredApproval()
        }

        override fun onUnmeteredAvailable(handle: DownloadHandle, wasPausedForMetered: Boolean) {
            if (wasPausedForMetered || mutablePauseStatus.value.pausedForMetered) {
                mutablePauseStatus.value = MeteredPauseStatus()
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
            operationState.update { current ->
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

    fun meteredPauseStatus(id: TaskId): StateFlow<MeteredPauseStatus>? =
        meteredControllers[id]?.pauseStatus

    fun waitForWifi(id: TaskId) {
        meteredControllers[id]?.waitForWifi()
    }

    fun canContinueOnMetered(id: TaskId): Boolean =
        meteredControllers[id]?.pauseStatus?.value?.pausedForMetered == true

    fun continueOnMetered(id: TaskId) {
        meteredControllers[id]?.allowMeteredAndResume()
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
        val manager = root.manager()
        val directory = manager.instanceDir(name).toAbsolutePath().normalize()
        check(expectedDirectory == null || directory == expectedDirectory) { app.getString(R.string.check_instance_folder) }
        if (!newInstall || Files.notExists(directory)) details.directory = directory
        action(InstanceInstaller(manager, preferences))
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
                    if (publishUi) operationState.update { it.copy(task = status) }
                    details.append(stage.label)
                    task.update(stage = status.stage)
                }
            },
            onDownloadProgress = { progress ->
                val paused = progress.state == DownloadState.Paused ||
                    controller.pauseStatus.value.pausedForMetered
                if (publishUi) {
                    operationState.update { current ->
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
        if (publishUi) {
            operationState.update { it.copy(task = VersionInstallTaskState.Idle, message = message) }
        }
        details.append(message)
        when {
            result.cancelled -> task.cancelled(message)
            result.ok -> task.succeed(message)
            else -> task.fail(message)
        }
    }
}
