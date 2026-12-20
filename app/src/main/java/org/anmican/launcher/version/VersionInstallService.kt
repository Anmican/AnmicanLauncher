/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import androidx.annotation.StringRes
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallSummary
import org.anmican.launcher.version.loader.ModLoaderProvider
import org.anmican.launcher.version.metadata.VersionManifest

/** Coordinates background instance install, repair, and vanilla manifest updates. */
internal class VersionInstallService(
    private val app: AnmicanApplication,
    private val tasks: TaskRegistry,
    val operations: InstanceManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(VersionInstallOperationState())
    val state = mutableState.asStateFlow()

    private var job: Job? = null
    private var activeTask: TaskHandle? = null
    private val runner = InstallTaskRunner(app, tasks, mutableState)
    private val updates = VanillaUpdateCoordinator(app, tasks, operations, scope, runner)

    val busy: Boolean
        get() = job?.isActive == true || state.value.task is VersionInstallTaskState.Installing

    init {
        runner.observe(scope)
        updates.observe()
    }

    fun requestUpdateScan() = updates.requestUpdateScan()

    fun canContinueOnMetered(id: TaskId): Boolean = runner.canContinueOnMetered(id)

    fun continueOnMetered(id: TaskId) = runner.continueOnMetered(id)

    fun continueActiveOnMetered() {
        activeTask?.id?.let(::continueOnMetered)
    }

    fun clearMessage() {
        mutableState.update { it.copy(message = null) }
    }

    fun install(
        target: VersionManifest.VersionSummary,
        instanceName: String,
        loader: ModLoaderProvider?,
        loaderVersion: String?,
    ): Boolean {
        if (busy || operations.isBusy(instanceName)) return false
        beginOperation(
            name = instanceName,
            verb = app.getString(R.string.install),
            lockLabelRes = R.string.instance_lock_installing,
            newInstall = true,
        ) { installer, operation ->
            installer.install(target, instanceName, loader, loaderVersion, operation)
        }
        return true
    }

    /** Repair uses the persisted instance metadata, just like pre-launch preparation. */
    fun repair(name: String, expectedDirectory: Path? = null): Boolean {
        if (busy || operations.isBusy(name)) return false
        beginOperation(
            name = name,
            verb = app.getString(R.string.repair),
            lockLabelRes = R.string.instance_lock_repairing,
            expectedDirectory = expectedDirectory,
        ) { installer, operation ->
            installer.repair(name, operation)
        }
        return true
    }

    fun cancelInstall() {
        activeTask?.let { tasks.requestCancel(it.id) }
    }

    private fun beginOperation(
        name: String,
        verb: String,
        @StringRes lockLabelRes: Int,
        expectedDirectory: Path? = null,
        newInstall: Boolean = false,
        action: suspend (InstanceInstaller, DownloadSession) -> InstallSummary,
    ) {
        if (!operations.tryAcquire(name, labelRes = lockLabelRes)) return
        try {
            mutableState.update {
                it.copy(
                    task = VersionInstallTaskState.Installing(),
                    lastOperationInstance = name,
                    message = null,
                )
            }
            val cancellation = InstallCancellation()
            val details = InstallTaskLog(name)
            val modal = InstallTaskModal(details, runner)
            val task = tasks.start("$verb · $name", details, cancellation::cancel, modal)
            operations.bindTask(name, task.id)
            runner.register(task, details, publishUi = true)
            activeTask = task
            task.update(stage = app.getString(R.string.preparing_task))
            val operationJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runner.performInstall(task, details, cancellation, verb) { operation ->
                        runner.withInstance(name, details, expectedDirectory, newInstall) { installer ->
                            action(installer, operation)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    mutableState.update {
                        it.copy(
                            task = VersionInstallTaskState.Idle,
                            message = app.getString(R.string.canceled),
                        )
                    }
                    details.append(app.getString(R.string.canceled))
                    task.cancelled()
                    throw cancelled
                } catch (error: Exception) {
                    val reason = details.failure(
                        error.instanceNameMessageRes()?.let { app.getString(it) }
                            ?: error.message
                            ?: app.getString(R.string.task_failed_with_name, verb)
                    )
                    mutableState.update { it.copy(task = VersionInstallTaskState.Failed(reason)) }
                    task.fail(reason)
                } finally {
                    cancellation.operation = null
                    cancellation.job = null
                    runner.remove(task.id)
                    activeTask = null
                    operations.release(name)
                    operations.notifyChanged()
                    requestUpdateScan()
                }
            }
            operationJob.invokeOnCompletion { operations.release(name) }
            cancellation.job = operationJob
            job = operationJob
            operationJob.start()
        } catch (error: Throwable) {
            operations.release(name)
            throw error
        }
    }
}
