/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.app.Application
import android.util.Log
import androidx.compose.runtime.collectAsState
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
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
import org.anmican.launcher.download.DownloadPhase
import org.anmican.launcher.download.DownloadProgress
import org.anmican.launcher.download.DownloadState
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.download.formatTransferRate
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskHandle
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.tasks.ComposeTaskModal
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.InstanceInstaller
import org.anmican.launcher.version.VanillaUpdate
import org.anmican.launcher.version.acquireInstanceLock
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.files.InstallSummary
import org.anmican.launcher.version.loader.LoaderBuild
import org.anmican.launcher.version.loader.ModLoader
import org.anmican.launcher.version.metadata.VersionManifest

sealed interface VersionInstallTaskState {
    data object Idle : VersionInstallTaskState
    data object LoadingVersions : VersionInstallTaskState
    data class Installing(
        val phase: InstallPhase? = null,
        val progress: DownloadProgress? = null,
        val pausedForMetered: Boolean = false,
        val pauseMessage: String? = null,
    ) :
        VersionInstallTaskState {
        val fraction: Float?
            get() = progress?.let {
                if (it.phase == DownloadPhase.Verifying) {
                    if (it.total > 0) it.done.toFloat() / it.total else null
                } else {
                    val total = it.bytesTotal
                    if (total != null && total > 0) it.bytesDone.toFloat() / total
                    else if (it.total > 0) it.done.toFloat() / it.total else null
                }
            }?.coerceIn(0f, 1f)

        val stage: String get() = phase?.label ?: appString(R.string.preparing_task)

        val detail: String?
            get() {
                val value = progress ?: return null
                if (value.phase == DownloadPhase.Verifying) {
                    return appString(R.string.verifying_files, value.done, value.total)
                }
                val bytes = value.bytesTotal?.let {
                    "${formatByteCount(value.bytesDone)} / ${
                        formatByteCount(it)
                    }"
                }
                    ?: formatByteCount(value.bytesDone)
                val speed =
                    if (value.bytesPerSecond > 0) " · ${formatTransferRate(value.bytesPerSecond)}" else ""
                return appString(R.string.downloading_files, value.done, value.total, bytes, speed)
            }

        val description: String
            get() = if (pausedForMetered) {
                pauseMessage ?: appString(R.string.waiting_for_wifi_auto_resume)
            } else {
                detail?.let { "$stage · $it" } ?: stage
            }
    }

    data class Failed(val message: String) : VersionInstallTaskState
}

sealed interface LoaderCatalogue {
    data object Loading : LoaderCatalogue
    data class Available(val builds: List<LoaderBuild>) : LoaderCatalogue
    data class Failed(val message: String) : LoaderCatalogue
}

data class VersionInstallUiState(
    val versions: List<VersionManifest.VersionSummary> = emptyList(),
    val installTarget: VersionManifest.VersionSummary? = null,
    val loader: ModLoader? = null,
    val loaderCatalogue: LoaderCatalogue? = null,
    val loaderBuild: LoaderBuild? = null,
    val instanceName: String = "",
    val activeInstance: String? = null,
    val lastOperationInstance: String? = null,
    val operationRevision: Long = 0,
    val settingsReady: Boolean = false,
    val task: VersionInstallTaskState = VersionInstallTaskState.Idle,
    val downloadMessage: String? = null,
    val log: List<String> = emptyList(),
) {
    val busy: Boolean get() = !settingsReady || task is VersionInstallTaskState.Installing
    val versionBusy: Boolean get() = busy || task is VersionInstallTaskState.LoadingVersions
    val canInstall: Boolean get() = !versionBusy && installTarget != null && (loader == null || loaderBuild != null)
    internal fun defaultInstanceName(): String {
        val game = installTarget?.id.orEmpty()
        return if (loader != null) loaderBuild?.let { "$game-${loader.displayName}-${it.version}" }
            ?: game else game
    }
}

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

    private class InstallCancellation {
        var job: Job? = null
        var operation: DownloadSession? = null
        fun cancel() {
            operation?.cancel() ?: job?.cancel()
        }
    }

    private var loaderJob: Job? = null
    private var loaderDownloader: DownloadSession? = null
    private val pendingUpdates = mutableMapOf<Path, Pair<TaskHandle, VanillaUpdateTaskDetails>>()
    private val runningUpdates = mutableSetOf<Path>()
    private val ignoredUpdates = mutableSetOf<Pair<String, String?>>()
    private val updateScanRequests = MutableStateFlow(0L)
    private var latestManifest: VersionManifest? = null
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

    init {
        scope.launch {
            Settings.data.first()
            mutableState.update { it.copy(settingsReady = true) }
        }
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
        scope.launch {
            val directories = Settings.data.map { it.version.gameDirectory }.distinctUntilChanged()
            combine(app.manifestStore.manifest, directories, updateScanRequests) { manifest, directory, _ ->
                manifest to directory
            }.collectLatest { (manifest, directory) ->
                if (latestManifest != manifest) {
                    latestManifest = manifest
                    applyManifest(manifest)
                }
                val previousOffers = pendingUpdates.keys.toSet()
                val (updates, existingOffers) = withContext(Dispatchers.IO) {
                    try {
                        val gameDirectory = GameDirectory.resolve(app, directory)
                        val versions = gameDirectory.versions.toAbsolutePath().normalize()
                        val existing = previousOffers.filterTo(mutableSetOf()) {
                            it.parent == versions && Files.isDirectory(it)
                        }
                        gameDirectory.manager().findVanillaUpdates(manifest) to existing
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        Log.w("AnmicanLauncher", app.getString(R.string.cannot_check_for_vanilla_updates), error)
                        emptyList<VanillaUpdate>() to emptySet<Path>()
                    }
                }
                offerUpdates(manifest, updates, existingOffers)
            }
        }
    }

    val taskHistory get() = tasks.tasks
    internal fun reopenModal(id: TaskId) = tasks.reopenModal(id)
    internal fun canContinueOnMetered(id: TaskId): Boolean =
        meteredControllers[id]?.pauseState?.value != null &&
            meteredControllers[id]?.pauseState?.value != MeteredPauseState.None

    internal fun continueOnMetered(id: TaskId) {
        meteredControllers[id]?.allowMeteredAndResume()
    }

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

    internal fun requestUpdateScan() = updateScanRequests.update { it + 1 }

    private fun offerUpdates(
        manifest: VersionManifest,
        updates: List<VanillaUpdate>,
        existingOffers: Set<Path>,
    ) {
        val byDirectory = updates.associateBy { it.directory }
        val releases = manifest.versions.orEmpty().associateBy { it.id }
        for ((directory, pending) in pendingUpdates.toMap()) {
            val proposed = pending.second.update
            val candidate = byDirectory[directory]
            if (directory !in existingOffers || releases[proposed.summary.id] != proposed.summary ||
                (candidate != null && candidate != proposed)
            ) {
                pendingUpdates.remove(directory)
                pending.first.cancelled(app.getString(R.string.instance_or_version_manifest_changed))
            }
        }
        for (update in updates) {
            if (update.directory in pendingUpdates || update.directory in runningUpdates ||
                update.ignoreKey() in ignoredUpdates
            ) continue
            val details = VanillaUpdateTaskDetails(update)
            val modal = ComposeTaskModal { task, cancel, dismiss ->
                if (task.state is TaskState.PendingConfirmation) {
                    val activeInstance = state.collectAsState().value.activeInstance
                    VanillaUpdateConfirmation(
                        update,
                        canConfirm = !update.instanceId.equals(activeInstance, ignoreCase = true),
                        onConfirm = { confirmVanillaUpdate(task.id, details) },
                        onSkip = { dismissVanillaUpdate(task.id, details) },
                        onMinimize = dismiss,
                    )
                } else {
                    InstallOrMeteredDialog(task, details.log, cancel, dismiss)
                }
            }
            val task = tasks.requestConfirmation(
                app.getString(R.string.update_instance_configuration, update.instanceId), details, modal, app.getString(R.string.upstream_vanilla_configuration_updated)
            )
            pendingUpdates[update.directory] = task to details
        }
    }

    private fun VanillaUpdate.ignoreKey() = instanceId to summary.sha1?.lowercase()

    private fun dismissVanillaUpdate(id: TaskId, details: VanillaUpdateTaskDetails) {
        val update = details.update
        val pending = pendingUpdates[update.directory] ?: return
        if (pending.first.id != id) return
        pendingUpdates.remove(update.directory)
        ignoredUpdates += update.ignoreKey()
        pending.first.cancelled(app.getString(R.string.skip_for_this_session))
    }

    private fun confirmVanillaUpdate(id: TaskId, details: VanillaUpdateTaskDetails) {
        val update = details.update
        val pending = pendingUpdates[update.directory] ?: return
        if (pending.first.id != id || isOperatingOn(update.instanceId)) return
        val current = latestManifest?.versions?.firstOrNull { it.id == update.summary.id }
        if (current != update.summary) {
            pendingUpdates.remove(update.directory)
            pending.first.cancelled(app.getString(R.string.version_manifest_changed))
            requestUpdateScan()
            return
        }
        val cancellation = InstallCancellation()
        val task = pending.first
        val controller = MeteredDownloadController(task, details.log, publishUi = false)
        meteredControllers[task.id] = controller
        if (!task.beginRunning(cancellation::cancel)) {
            meteredControllers.remove(task.id)
            return
        }
        pendingUpdates.remove(update.directory)
        runningUpdates.add(update.directory)
        task.update(stage = app.getString(R.string.preparing_task))
        val updateJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                performInstall(task, details.log, cancellation, app.getString(R.string.update_and_repair), publishUi = false, controller = controller) { operation ->
                    withInstance(update.instanceId, details.log, update.directory) { installer ->
                        installer.updateVanillaAndRepair(update, operation)
                    }
                }
            } catch (cancelled: CancellationException) {
                details.log.append(app.getString(R.string.canceled))
                task.cancelled()
                throw cancelled
            } catch (error: Exception) {
                task.fail(details.log.failure(error.message ?: app.getString(R.string.update_failed)))
            } finally {
                meteredControllers.remove(task.id)
                cancellation.operation = null
                cancellation.job = null
                runningUpdates.remove(update.directory)
                mutableState.update { it.copy(operationRevision = it.operationRevision + 1) }
                if (latestManifest?.versions?.firstOrNull { it.id == update.summary.id }?.sha1 != update.summary.sha1) {
                    requestUpdateScan()
                }
            }
        }
        cancellation.job = updateJob
        updateJob.start()
    }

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

    fun isOperatingOn(name: String): Boolean =
        state.value.activeInstance?.equals(name, ignoreCase = true) == true ||
            runningUpdates.any { it.fileName.toString().equals(name, ignoreCase = true) }

    fun install() {
        val snapshot = state.value
        if (!snapshot.canInstall || job?.isActive == true || isOperatingOn(snapshot.instanceName)) return
        val target = snapshot.installTarget ?: return
        beginOperation(snapshot.instanceName, app.getString(R.string.install)) { task, details, cancellation, controller ->
            performInstall(task, details, cancellation, app.getString(R.string.install), controller = controller) { operation ->
                withInstance(snapshot.instanceName, details, newInstall = true) { installer ->
                    installer.install(target, snapshot.instanceName, snapshot.loader, snapshot.loaderBuild?.version, operation)
                }
            }
        }
    }

    /** Repair uses the persisted instance metadata, just like pre-launch preparation. */
    fun repair(name: String, expectedDirectory: Path? = null): Boolean {
        if (state.value.versionBusy || job?.isActive == true || isOperatingOn(name)) return false
        beginOperation(name, app.getString(R.string.repair)) { task, details, cancellation, controller ->
            performInstall(task, details, cancellation, app.getString(R.string.repair), controller = controller) { operation ->
                withInstance(name, details, expectedDirectory) { installer ->
                    installer.repair(name, operation)
                }
            }
        }
        return true
    }

    private fun beginOperation(
        name: String,
        verb: String,
        action: suspend (TaskHandle, InstallTaskLog, InstallCancellation, MeteredDownloadController) -> Unit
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
            InstallOrMeteredDialog(task, details, cancel, dismiss)
        }
        val task = tasks.start("$verb · $name", details, cancellation::cancel, modal)
        val controller = MeteredDownloadController(task, details, publishUi = true)
        meteredControllers[task.id] = controller
        activeTask = task
        task.update(stage = app.getString(R.string.preparing_task))
        val operationJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                action(task, details, cancellation, controller)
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
                meteredControllers.remove(task.id)
                cancellation.operation = null
                cancellation.job = null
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

    @androidx.compose.runtime.Composable
    private fun InstallOrMeteredDialog(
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

    private suspend fun withInstance(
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

    private suspend fun performInstall(
        task: TaskHandle,
        details: InstallTaskLog,
        cancellation: InstallCancellation,
        verb: String,
        publishUi: Boolean = true,
        controller: MeteredDownloadController,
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

    fun cancelInstall() {
        activeTask?.let { tasks.requestCancel(it.id) }
    }

    private fun fail(error: Exception) {
        val message = error.instanceNameMessageRes()?.let { app.getString(it) } ?: error.message ?: error.toString()
        log(message)
        mutableState.update { it.copy(task = VersionInstallTaskState.Failed(message)) }
    }

}
