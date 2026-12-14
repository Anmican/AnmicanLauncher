/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.app.Application
import android.util.Log
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.ui.tasks.ComposeTaskModal
import org.anmican.launcher.version.InstanceInstaller
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallSummary
import org.anmican.launcher.version.loader.LoaderBuild
import org.anmican.launcher.version.loader.ModLoader
import org.anmican.launcher.version.metadata.VersionManifest

/** Independent task owner; no launcher or version-selection ViewModel dependency. */
class VersionInstallRepository private constructor(
    private val app: AnmicanApplication,
    private val tasks: TaskRegistry
) {
    private val scope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        @Volatile
        private var instance: VersionInstallRepository? = null
        fun get(app: Application): VersionInstallRepository = instance ?: synchronized(this) {
            instance ?: VersionInstallRepository(
                app as AnmicanApplication,
                app.tasks
            ).also { instance = it }
        }
    }

    private val mutableState = MutableStateFlow(VersionInstallUiState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    private var activeTask: TaskHandle? = null

    private var loaderJob: Job? = null
    private var loaderDownloader: DownloadSession? = null
    private val runner = InstallTaskRunner(app, tasks, mutableState)
    private val updates = VanillaUpdateCoordinator(app, tasks, scope, mutableState, runner)

    init {
        scope.launch {
            Settings.data.first()
            mutableState.update { it.copy(settingsReady = true) }
        }
        runner.observe(scope)
        updates.observe(::applyManifest)
    }

    val taskHistory get() = tasks.tasks
    internal fun reopenModal(id: TaskId) = tasks.reopenModal(id)

    internal fun canContinueOnMetered(id: TaskId) = runner.canContinueOnMetered(id)
    internal fun continueOnMetered(id: TaskId) = runner.continueOnMetered(id)
    fun continueActiveOnMetered() {
        activeTask?.id?.let(::continueOnMetered)
    }

    private fun log(message: String) {
        Log.i("AnmicanLauncher", message)
        mutableState.update { it.copy(log = (it.log + message).takeLast(400)) }
    }

    fun clearLog() = mutableState.update { it.copy(log = emptyList()) }

    fun selectInstallTarget(version: VersionManifest.VersionSummary) {
        if (state.value.versionBusy) return
        if (state.value.installTarget?.id == version.id) return
        mutableState.update {
            it.copy(
                installTarget = version, loaderBuild = null,
                instanceName = version.id.orEmpty(), downloadMessage = null
            )
        }
        loadLoader(refresh = false)
    }

    fun selectLoader(loader: ModLoader?) {
        if (state.value.versionBusy || state.value.loader == loader) return
        updateLoaderForm { it.copy(loader = loader, loaderBuild = null) }
        loadLoader(refresh = false)
    }

    fun selectLoaderBuild(build: LoaderBuild) {
        val snapshot = state.value
        val builds = (snapshot.loaderCatalogue as? LoaderCatalogue.Available)?.builds.orEmpty()
        if (snapshot.versionBusy || snapshot.loader == null || build !in builds) return
        updateLoaderForm { it.copy(loaderBuild = build, downloadMessage = null) }
    }

    private fun updateLoaderForm(transform: (VersionInstallUiState) -> VersionInstallUiState) {
        mutableState.update { current ->
            val next = transform(current)
            if (current.instanceName == current.defaultInstanceName()) {
                next.copy(instanceName = next.defaultInstanceName())
            } else next
        }
    }

    fun refreshLoader() = loadLoader(refresh = true)

    private fun loadLoader(refresh: Boolean) {
        loaderJob?.cancel()
        loaderDownloader?.cancel()
        val game = state.value.installTarget?.id
        val loader = state.value.loader
        if (loader == null || game == null) {
            updateLoaderForm { it.copy(loaderCatalogue = null, loaderBuild = null) }
            return
        }
        val downloader = DownloadSession(cacheDir = app.cacheDir.toPath(), onLog = ::log)
        loaderDownloader = downloader
        updateLoaderForm { it.copy(loaderCatalogue = LoaderCatalogue.Loading, loaderBuild = null) }
        loaderJob = scope.launch {
            try {
                val builds =
                    withContext(Dispatchers.IO) { loader.builds(game, downloader, refresh) }
                updateLoaderForm {
                    it.copy(
                        loaderCatalogue = LoaderCatalogue.Available(builds),
                        loaderBuild = builds.firstOrNull(LoaderBuild::stable)
                            ?: builds.firstOrNull()
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                updateLoaderForm { it.copy(loaderCatalogue = LoaderCatalogue.Failed(error.message.orEmpty())) }
            }
        }
    }

    fun refreshVersions() {
        if (!state.value.settingsReady || job?.isActive == true) return
        mutableState.update { it.copy(task = VersionInstallTaskState.LoadingVersions, downloadMessage = null) }
        job = scope.launch {
            try {
                app.manifestStore.refresh()
                requestUpdateScan()
                mutableState.update { it.copy(task = VersionInstallTaskState.Idle) }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(task = VersionInstallTaskState.Idle) }
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            }
        }
    }

    private fun applyManifest(manifest: VersionManifest) {
        val versions = manifest.versions.orEmpty()
        val previousGame = state.value.installTarget?.id
        mutableState.update { current ->
            val target = versions.firstOrNull { it.id == previousGame } ?: versions.firstOrNull()
            current.copy(
                versions = versions,
                installTarget = target,
                loaderBuild = current.loaderBuild.takeIf { target?.id == previousGame },
                instanceName = if (target?.id == previousGame) current.instanceName else target?.id.orEmpty(),
            )
        }
        if (state.value.installTarget?.id != previousGame) loadLoader(refresh = false)
    }

    internal fun requestUpdateScan() = updates.requestUpdateScan()

    fun prepareInstallForm() {
        if (state.value.versionBusy) return
        mutableState.update {
            it.copy(
                instanceName = it.defaultInstanceName(),
                downloadMessage = null
            )
        }
    }

    fun setInstanceName(name: String) {
        if (state.value.versionBusy) return
        mutableState.update { it.copy(instanceName = name, downloadMessage = null) }
    }

    fun isOperatingOn(name: String): Boolean = updates.isOperatingOn(name)

    /** Register before suspending, just like install and update tasks on the main thread. */
    @androidx.annotation.MainThread
    internal suspend fun <T> withInstanceOperation(vararg names: String, action: suspend () -> T): T {
        check(names.none(::isOperatingOn)) { app.getString(R.string.instance_busy_try_again_later) }
        mutableState.update { it.copy(managingInstances = it.managingInstances + names) }
        try {
            return action()
        } finally {
            mutableState.update { it.copy(managingInstances = it.managingInstances - names.toSet()) }
        }
    }

    fun install() {
        val snapshot = state.value
        if (!snapshot.canInstall || job?.isActive == true || isOperatingOn(snapshot.instanceName)) return
        val target = snapshot.installTarget ?: return
        beginOperation(snapshot.instanceName, app.getString(R.string.install), newInstall = true) { installer, operation ->
            installer.install(target, snapshot.instanceName, snapshot.loader, snapshot.loaderBuild?.version, operation)
        }
    }

    /** Repair uses the persisted instance metadata, just like pre-launch preparation. */
    fun repair(name: String, expectedDirectory: Path? = null): Boolean {
        if (state.value.versionBusy || job?.isActive == true || isOperatingOn(name)) return false
        beginOperation(name, app.getString(R.string.repair), expectedDirectory) { installer, operation ->
            installer.repair(name, operation)
        }
        return true
    }

    private fun beginOperation(
        name: String,
        verb: String,
        expectedDirectory: Path? = null,
        newInstall: Boolean = false,
        action: suspend (InstanceInstaller, DownloadSession) -> InstallSummary,
    ) {
        mutableState.update {
            it.copy(
                task = VersionInstallTaskState.Installing(), activeInstance = name,
                lastOperationInstance = name, downloadMessage = null
            )
        }
        val cancellation = InstallCancellation()
        val details = InstallTaskLog(name)
        val modal = ComposeTaskModal { task, cancel, dismiss ->
            runner.InstallOrMeteredDialog(task, details, cancel, dismiss)
        }
        val task = tasks.start("$verb · $name", details, cancellation::cancel, modal)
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
                        downloadMessage = app.getString(R.string.canceled)
                    )
                }
                details.append(app.getString(R.string.canceled))
                task.cancelled()
                throw cancelled
            } catch (error: Exception) {
                val reason =
                    details.failure(error.instanceNameMessageRes()?.let { app.getString(it) } ?: error.message ?: app.getString(R.string.task_failed_with_name, verb))
                mutableState.update { it.copy(task = VersionInstallTaskState.Failed(reason)) }
                task.fail(reason)
            } finally {
                cancellation.operation = null
                cancellation.job = null
                runner.remove(task.id)
                activeTask = null
                mutableState.update {
                    it.copy(
                        activeInstance = null,
                        operationRevision = it.operationRevision + 1
                    )
                }
                requestUpdateScan()
            }
        }
        cancellation.job = operationJob
        job = operationJob
        operationJob.start()
    }

    fun cancelInstall() {
        activeTask?.let { tasks.requestCancel(it.id) }
    }

    private fun fail(error: Exception) {
        val message = error.instanceNameMessageRes()?.let { app.getString(it) } ?: error.message ?: error.toString()
        log(message)
        mutableState.update { it.copy(task = VersionInstallTaskState.Failed(message)) }
    }

}
