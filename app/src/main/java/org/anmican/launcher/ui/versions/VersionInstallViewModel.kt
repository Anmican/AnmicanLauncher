/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.version.VersionInstallTaskState
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.version.instanceNameMessageRes
import org.anmican.launcher.version.loader.LoaderBuild
import org.anmican.launcher.version.loader.ModLoaderProvider
import org.anmican.launcher.version.metadata.VersionManifest

/** Owns the version-installation form state and exposes combined install/lock state to the UI. */
class VersionInstallViewModel(app: Application) : AndroidViewModel(app) {
    private val anmican = app as AnmicanApplication
    private val installer = anmican.versionInstaller
    private val operations = anmican.instanceManager
    private val formState = MutableStateFlow(FormState())
    private var refreshJob: Job? = null
    private var loaderJob: Job? = null
    private var loaderDownloader: DownloadSession? = null

    val tasks = anmican.tasks.tasks

    val state: StateFlow<VersionInstallUiState> = combine(
        formState,
        installer.state,
        operations.locks,
    ) { form, op, locks ->
        val task = when {
            form.loadingVersions -> VersionInstallTaskState.LoadingVersions
            op.task !is VersionInstallTaskState.Idle -> op.task
            form.formError != null -> VersionInstallTaskState.Failed(form.formError)
            else -> VersionInstallTaskState.Idle
        }
        VersionInstallUiState(
            versions = form.versions,
            installTarget = form.installTarget,
            loader = form.loader,
            loaderCatalogue = form.loaderCatalogue,
            loaderBuild = form.loaderBuild,
            instanceName = form.instanceName,
            busyInstances = locks,
            lastOperationInstance = op.lastOperationInstance,
            settingsReady = form.settingsReady,
            task = task,
            downloadMessage = form.formMessage ?: op.message,
            log = form.log,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, VersionInstallUiState())

    init {
        viewModelScope.launch {
            Settings.data.first()
            formState.update { it.copy(settingsReady = true) }
        }
        viewModelScope.launch {
            anmican.manifestStore.manifest.collect(::applyManifest)
        }
    }

    override fun onCleared() {
        loaderDownloader?.cancel()
    }

    internal fun reopenModal(id: TaskId) = anmican.tasks.reopenModal(id)
    internal fun canContinueOnMetered(id: TaskId) = installer.canContinueOnMetered(id)
    internal fun continueOnMetered(id: TaskId) = installer.continueOnMetered(id)
    fun continueActiveOnMetered() = installer.continueActiveOnMetered()

    fun repair(name: String, directory: Path) = installer.repair(name, directory)

    fun clearLog() = formState.update { it.copy(log = emptyList()) }

    fun selectInstallTarget(version: VersionManifest.VersionSummary) {
        if (state.value.versionBusy) return
        if (formState.value.installTarget?.id == version.id) return
        installer.clearMessage()
        formState.update {
            it.copy(
                installTarget = version,
                loaderBuild = null,
                instanceName = version.id.orEmpty(),
                formMessage = null,
                formError = null,
            )
        }
        loadLoader(refresh = false)
    }

    fun selectLoader(loader: ModLoaderProvider?) {
        if (state.value.versionBusy || formState.value.loader == loader) return
        updateLoaderForm { it.copy(loader = loader, loaderBuild = null) }
        loadLoader(refresh = false)
    }

    fun selectLoaderBuild(build: LoaderBuild) {
        val snapshot = state.value
        val builds = (snapshot.loaderCatalogue as? LoaderCatalogue.Available)?.builds.orEmpty()
        if (snapshot.versionBusy || snapshot.loader == null || build !in builds) return
        installer.clearMessage()
        updateLoaderForm { it.copy(loaderBuild = build, formMessage = null, formError = null) }
    }

    fun refreshLoader() = loadLoader(refresh = true)

    fun prepareInstallForm() {
        if (state.value.versionBusy) return
        installer.clearMessage()
        formState.update {
            it.copy(
                instanceName = it.defaultInstanceName(),
                formMessage = null,
                formError = null,
            )
        }
    }

    fun setInstanceName(name: String) {
        if (state.value.versionBusy) return
        installer.clearMessage()
        formState.update { it.copy(instanceName = name, formMessage = null, formError = null) }
    }

    fun refreshVersions() {
        if (!formState.value.settingsReady || refreshJob?.isActive == true || installer.busy) return
        installer.clearMessage()
        formState.update { it.copy(loadingVersions = true, formMessage = null, formError = null) }
        refreshJob = viewModelScope.launch {
            try {
                anmican.manifestStore.refresh()
                installer.requestUpdateScan()
                formState.update { it.copy(loadingVersions = false) }
            } catch (cancelled: CancellationException) {
                formState.update { it.copy(loadingVersions = false) }
                throw cancelled
            } catch (error: Exception) {
                val message = error.instanceNameMessageRes()?.let { anmican.getString(it) }
                    ?: error.message
                    ?: error.toString()
                log(message)
                formState.update { it.copy(loadingVersions = false, formError = message) }
            }
        }
    }

    fun install() {
        val snapshot = state.value
        if (!snapshot.canInstall) return
        val target = snapshot.installTarget ?: return
        formState.update { it.copy(formMessage = null, formError = null) }
        installer.install(target, snapshot.instanceName, snapshot.loader, snapshot.loaderBuild?.version)
    }

    fun cancelInstall() = installer.cancelInstall()

    private fun log(message: String) {
        Log.i("AnmicanLauncher", message)
        formState.update { it.copy(log = (it.log + message).takeLast(400)) }
    }

    private fun updateLoaderForm(transform: (FormState) -> FormState) {
        formState.update { current ->
            val next = transform(current)
            if (current.instanceName == current.defaultInstanceName()) {
                next.copy(instanceName = next.defaultInstanceName())
            } else next
        }
    }

    private fun applyManifest(manifest: VersionManifest) {
        val versions = manifest.versions.orEmpty()
        val previousGame = formState.value.installTarget?.id
        formState.update { current ->
            val target = versions.firstOrNull { it.id == previousGame }
                ?: versions.firstOrNull { it.type == "release" }
                ?: versions.firstOrNull()
            current.copy(
                versions = versions,
                installTarget = target,
                loaderBuild = current.loaderBuild.takeIf { target?.id == previousGame },
                instanceName = if (target?.id == previousGame) current.instanceName else target?.id.orEmpty(),
            )
        }
        if (formState.value.installTarget?.id != previousGame) loadLoader(refresh = false)
    }

    private fun loadLoader(refresh: Boolean) {
        loaderJob?.cancel()
        loaderDownloader?.cancel()
        val game = formState.value.installTarget?.id
        val loader = formState.value.loader
        if (loader == null || game == null) {
            updateLoaderForm { it.copy(loaderCatalogue = null, loaderBuild = null) }
            return
        }
        val downloader = DownloadSession(cacheDir = anmican.cacheDir.toPath(), onLog = ::log)
        loaderDownloader = downloader
        updateLoaderForm { it.copy(loaderCatalogue = LoaderCatalogue.Loading, loaderBuild = null) }
        loaderJob = viewModelScope.launch {
            try {
                val builds = withContext(Dispatchers.IO) { loader.builds(game, downloader, refresh) }
                updateLoaderForm {
                    it.copy(
                        loaderCatalogue = LoaderCatalogue.Available(builds),
                        loaderBuild = builds.firstOrNull(LoaderBuild::stable) ?: builds.firstOrNull(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                updateLoaderForm { it.copy(loaderCatalogue = LoaderCatalogue.Failed(error.message.orEmpty())) }
            }
        }
    }

    private data class FormState(
        val versions: List<VersionManifest.VersionSummary> = emptyList(),
        val installTarget: VersionManifest.VersionSummary? = null,
        val loader: ModLoaderProvider? = null,
        val loaderCatalogue: LoaderCatalogue? = null,
        val loaderBuild: LoaderBuild? = null,
        val instanceName: String = "",
        val log: List<String> = emptyList(),
        val settingsReady: Boolean = false,
        val loadingVersions: Boolean = false,
        val formError: String? = null,
        val formMessage: String? = null,
    ) {
        fun defaultInstanceName(): String {
            val game = installTarget?.id.orEmpty()
            val mod = loader?.displayName ?: return game
            val build = loaderBuild?.version ?: return game
            return "$game $mod $build"
        }
    }
}
