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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskIcon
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
    private val mutableBusy = MutableStateFlow(false)
    val busyState: StateFlow<Boolean> = mutableBusy.asStateFlow()

    private var job: Job? = null
    private val runner = InstallTaskRunner(app, tasks)
    private val updates = VanillaUpdateCoordinator(app, tasks, operations, scope, runner)

    val busy: Boolean
        get() = job?.isActive == true || mutableBusy.value

    init {
        runner.observe(scope)
        updates.observe()
    }

    val meteredPrompt: StateFlow<MeteredDownloadPrompt?> = runner.meteredPrompt
    val pendingVanillaUpdates: StateFlow<List<VanillaUpdate>> = updates.pendingQueue

    fun requestUpdateScan() = updates.requestUpdateScan()

    fun canContinueOnMetered(id: TaskId): Boolean = runner.canContinueOnMetered(id)

    fun continueOnMetered(id: TaskId) = runner.continueOnMetered(id)

    fun waitForWifi(id: TaskId) = runner.waitForWifi(id)

    fun confirmVanillaUpdate(update: VanillaUpdate) = updates.confirmUpdate(update)

    fun skipVanillaUpdate(update: VanillaUpdate) = updates.skipUpdate(update)

    fun install(
        target: VersionManifest.VersionSummary,
        instanceName: String,
        loader: ModLoaderProvider?,
        loaderVersion: String?,
    ): Boolean {
        if (busy || operations.isBusy(instanceName)) return false
        return beginOperation(
            name = instanceName,
            verb = app.getString(R.string.install),
            lockLabelRes = R.string.instance_lock_installing,
            icon = TaskIcon.Version(loader?.displayName),
            newInstall = true,
        ) { installer, operation ->
            installer.install(target, instanceName, loader, loaderVersion, operation)
        }
    }

    /** Repair uses the persisted instance metadata, just like pre-launch preparation. */
    fun repair(name: String, expectedDirectory: Path? = null): Boolean {
        if (busy || operations.isBusy(name)) return false
        val loaderName = operations.instances.value?.firstOrNull { it.id == name }?.loaderName
        return beginOperation(
            name = name,
            verb = app.getString(R.string.repair),
            lockLabelRes = R.string.instance_lock_repairing,
            icon = TaskIcon.Version(loaderName),
            expectedDirectory = expectedDirectory,
        ) { installer, operation ->
            installer.repair(name, operation)
        }
    }

    fun installPack(
        name: String,
        source: PackSource,
        includeOptional: Boolean = true,
        icon: TaskIcon = TaskIcon.Drawable(R.drawable.ic_layers),
    ): Boolean {
        if (busy || operations.isBusy(name)) return false
        return beginOperation(
            name = name,
            verb = app.getString(R.string.pack_title),
            lockLabelRes = R.string.instance_lock_installing,
            icon = icon,
            newInstall = true,
        ) { installer, operation ->
            installMrpack(app, installer, name, source, includeOptional, operation)
        }
    }

    private fun beginOperation(
        name: String,
        verb: String,
        @StringRes lockLabelRes: Int,
        icon: TaskIcon,
        expectedDirectory: Path? = null,
        newInstall: Boolean = false,
        action: suspend (InstanceInstaller, DownloadSession) -> InstallSummary,
    ): Boolean {
        if (!operations.tryAcquire(name, labelRes = lockLabelRes)) return false
        try {
            mutableBusy.value = true
            val cancellation = InstallCancellation()
            val details = InstallTaskLog(name)
            val title = "$verb · $name"
            val task = tasks.start(title, details, cancellation::cancel, icon = icon)
            operations.bindTask(name, task.id)
            runner.register(task, title, details)
            task.update(stage = app.getString(R.string.preparing_task))
            val operationJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runner.performInstall(task, details, cancellation, verb) { operation ->
                        runner.withInstance(name, details, expectedDirectory, newInstall) { installer ->
                            action(installer, operation)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    details.append(app.getString(R.string.canceled))
                    task.cancelled()
                    throw cancelled
                } catch (error: Exception) {
                    val reason = details.failure(
                        error.instanceNameMessageRes()?.let { app.getString(it) }
                            ?: error.message
                            ?: app.getString(R.string.task_failed_with_name, verb)
                    )
                    task.fail(reason)
                } finally {
                    cancellation.operation = null
                    cancellation.job = null
                    runner.remove(task.id)
                    mutableBusy.value = false
                    operations.release(name)
                    operations.notifyChanged()
                    requestUpdateScan()
                }
            }
            operationJob.invokeOnCompletion { operations.release(name) }
            cancellation.job = operationJob
            job = operationJob
            operationJob.start()
            return true
        } catch (error: Throwable) {
            mutableBusy.value = false
            operations.release(name)
            throw error
        }
    }
}
