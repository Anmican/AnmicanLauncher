/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.app.Application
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
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.version.MeteredDownloadPrompt
import org.anmican.launcher.version.VanillaUpdate
import org.anmican.launcher.version.files.DownloadSession
import org.anmican.launcher.ui.userMessage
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

    val state: StateFlow<VersionInstallUiState> = combine(
        formState,
        installer.busyState,
        operations.locks,
    ) { form, installerBusy, locks ->
        VersionInstallUiState(
            versions = form.versions,
            installTarget = form.installTarget,
            loader = form.loader,
            loaderCatalogue = form.loaderCatalogue,
            loaderBuild = form.loaderBuild,
            instanceName = form.instanceName,
            busyInstances = locks,
            settingsReady = form.settingsReady,
            installerBusy = installerBusy,
            loadingVersions = form.loadingVersions,
            formError = form.formError,
            log = form.log,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, VersionInstallUiState())

    init {
        viewModelScope.launch {
            combine(
                anmican.manifestStore.manifest,
                Settings.data.map { it.version }.distinctUntilChangedBy { it.enableSnapshots },
            ) { manifest, settings ->
                manifest?.versions.orEmpty().filter { settings.allowsVersionType(it.type) }
            }.collect(::applyVersions)
        }
    }

    override fun onCleared() {
        loaderDownloader?.cancel()
    }

    internal val meteredPrompt: StateFlow<MeteredDownloadPrompt?> = installer.meteredPrompt
    internal val pendingVanillaUpdates: StateFlow<List<VanillaUpdate>> = installer.pendingVanillaUpdates

    internal fun canContinueOnMetered(id: TaskId) = installer.canContinueOnMetered(id)
    internal fun continueOnMetered(id: TaskId) = installer.continueOnMetered(id)
    internal fun waitForWifi(id: TaskId) = installer.waitForWifi(id)
    internal fun confirmVanillaUpdate(update: VanillaUpdate) = installer.confirmVanillaUpdate(update)
    internal fun skipVanillaUpdate(update: VanillaUpdate) = installer.skipVanillaUpdate(update)

    fun repair(name: String, directory: Path) = installer.repair(name, directory)

    fun selectInstallTarget(version: VersionManifest.VersionSummary) {
        if (state.value.versionBusy) return
        if (version !in formState.value.versions || formState.value.installTarget?.id == version.id) return
        updateLoaderForm {
            it.copy(
                installTarget = version,
                loaderBuild = null,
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
        updateLoaderForm { it.copy(loaderBuild = build, formError = null) }
    }

    fun refreshLoader() = loadLoader(refresh = true)

    fun prepareInstallForm() {
        if (state.value.versionBusy) return
        formState.update {
            it.copy(
                instanceName = it.defaultInstanceName(),
                formError = null,
            )
        }
    }

    fun setInstanceName(name: String) {
        if (state.value.versionBusy) return
        formState.update { it.copy(instanceName = name, formError = null) }
    }

    fun refreshVersions() {
        if (!formState.value.settingsReady || refreshJob?.isActive == true || installer.busy) return
        formState.update { it.copy(loadingVersions = true, formError = null) }
        refreshJob = viewModelScope.launch {
            try {
                anmican.manifestStore.refresh()
                installer.requestUpdateScan()
                formState.update { it.copy(loadingVersions = false) }
            } catch (cancelled: CancellationException) {
                formState.update { it.copy(loadingVersions = false) }
                throw cancelled
            } catch (error: Exception) {
                val message = error.userMessage()
                log(message)
                formState.update { it.copy(loadingVersions = false, formError = message) }
            }
        }
    }

    fun install(): Boolean {
        val snapshot = state.value
        if (!snapshot.canInstall) return false
        val target = snapshot.installTarget ?: return false
        if (target != formState.value.installTarget) return false
        formState.update { it.copy(formError = null) }
        return installer.install(target, snapshot.instanceName, snapshot.loader, snapshot.loaderBuild?.version)
    }

    private fun log(message: String) {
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

    private fun applyVersions(versions: List<VersionManifest.VersionSummary>) {
        val previousGame = formState.value.installTarget?.id
        formState.update { current ->
            val target = VersionChannel.preferred(versions, previousGame)
            current.copy(
                settingsReady = true,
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
                val builds = withContext(Dispatchers.IO) {
                    loader.builds(
                        gameVersion = game,
                        operation = downloader,
                        refresh = refresh,
                        onUpdate = { updatedBuilds ->
                            viewModelScope.launch {
                                if (loaderDownloader !== downloader || downloader.cancelled) return@launch
                                updateLoaderForm { current ->
                                    if (current.installTarget?.id != game || current.loader != loader) {
                                        current
                                    } else {
                                        val kept = current.loaderBuild?.takeIf { it in updatedBuilds }
                                        current.copy(
                                            loaderCatalogue = LoaderCatalogue.Available(updatedBuilds),
                                            loaderBuild = kept
                                                ?: updatedBuilds.firstOrNull(LoaderBuild::stable)
                                                ?: updatedBuilds.firstOrNull(),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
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
    ) {
        fun defaultInstanceName(): String {
            val game = installTarget?.id.orEmpty()
            val mod = loader?.displayName ?: return game
            val build = loaderBuild?.version ?: return game
            return "$game $mod $build"
        }
    }
}
