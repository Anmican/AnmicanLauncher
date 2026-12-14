/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.game.GameActivity
import org.anmican.launcher.game.launch.GameLaunchPreparation
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.ui.settings.DriverRiskPrompt
import org.anmican.launcher.ui.versions.VersionFolderOpener
import org.anmican.launcher.ui.versions.VersionInstallRepository
import org.anmican.launcher.ui.versions.instanceNameMessageRes
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(LauncherUiState())
    private val defaultGameSidePadding = CompletableDeferred<Int>()
    val state = mutableState.asStateFlow()
    internal val driverRisk = DriverRiskPrompt()
    internal val sharedComponentImport = SharedComponentImport(app, viewModelScope, driverRisk::approveImport)
    private val scanRequests = MutableStateFlow(0L)
    private val downloads = VersionInstallRepository.get(app)
    private val jre = JreComponentManager.get(app)
    private val vulkan = VulkanComponentManager.get(app)
    private val instances = LauncherInstances(app)
    private val launchPreparation = GameLaunchPreparation(app as AnmicanApplication, jre, vulkan)

    init {
        viewModelScope.launch { observeInstalledVersions() }
        viewModelScope.launch {
            val defaultPadding = defaultGameSidePadding.await()
            Settings.data.collect { settings ->
                mutableState.update {
                    it.copy(
                        settingsReady = true,
                        selectedInstanceId = settings.version.selectedInstanceId,
                        gameSidePaddingPx = (settings.game.sidePadding as? SidePadding.Fixed)?.px
                            ?: defaultPadding,
                        defaultGameSidePaddingPx = defaultPadding,
                    )
                }
            }
        }
    }

    fun dismissMessage(message: String) = mutableState.update {
        if (it.message == message) it.copy(message = null) else it
    }

    internal fun selectJre(id: String) = jre.select(id)
    internal fun renameJre(id: String, name: String) = jre.rename(id, name)
    internal fun removeJre(id: String) = jre.remove(id)
    internal fun testJre(id: String, selectAfter: Boolean) = jre.test(id, selectAfter)
    internal fun installBundledJre(name: String) = jre.installBundled(name)
    internal fun importJre(uri: android.net.Uri, name: String) = jre.importArchive(uri, name)

    internal fun selectVulkan(id: String) = vulkan.select(id)
    internal fun renameVulkan(id: String, name: String) = vulkan.rename(id, name)
    internal fun removeVulkan(id: String) = vulkan.remove(id)
    internal fun testVulkan(id: String, selectAfter: Boolean) = vulkan.testDriver(id, selectAfter)
    internal fun importVulkan(uri: android.net.Uri) =
        vulkan.importDriver(uri, driverRisk::approveImport)

    fun refreshInstalledVersions() {
        scanRequests.update { it + 1 }
        downloads.requestUpdateScan()
    }

    private suspend fun observeInstalledVersions() {
        val directories = Settings.data
            .map { it.version.gameDirectory }.distinctUntilChanged()
        val revisions = downloads.state.map { it.operationRevision }.distinctUntilChanged()
        combine(directories, revisions, scanRequests) { directory, _, _ ->
            directory
        }.collectLatest { directory ->
            mutableState.update { it.copy(scanningInstalled = true) }
            try {
                val installed = instances.scan(directory)
                mutableState.update {
                    it.copy(
                        scanningInstalled = false,
                        versionDirectory = installed
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        versionDirectory = InstanceDirectorySnapshot(),
                        scanningInstalled = false
                    )
                }
                fail(error)
            }
        }
    }

    fun selectInstalled(id: String) {
        if (state.value.busy || state.value.installedVersions.none { it.id == id && it.launchable }) return
        mutableState.update { it.copy(launchError = null) }
        viewModelScope.launch {
            Settings.updateData { it.copy(version = it.version.copy(selectedInstanceId = id)) }
        }
    }

    fun setDefaultGameSidePadding(value: Int) {
        defaultGameSidePadding.complete(value)
    }

    fun repairVersion(id: String) {
        if (state.value.busy) return
        val accepted = downloads.repair(id)
        mutableState.update {
            val updated =
                if (accepted && (it.launchError as? LaunchError.ResourceVerification)?.instanceId == id) {
                    it.copy(launchError = null)
                } else it
            updated.copy(message = if (accepted) getApplication<Application>().getString(R.string.repair_queued) else getApplication<Application>().getString(R.string.installer_busy_try_again_later))
        }
    }

    internal fun setAutoCheckVanillaUpdates(instance: InstalledInstance, enabled: Boolean) {
        if (state.value.busy || state.value.scanningInstalled) return
        mutableState.update { it.copy(managingVersion = true) }
        viewModelScope.launch {
            try {
                downloads.withInstanceOperation(instance.id) {
                    instances.setAutoCheck(instance, enabled)
                }
                downloads.requestUpdateScan()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            } finally {
                mutableState.update { it.copy(managingVersion = false) }
            }
        }
    }

    fun openVersionFolder(folder: java.nio.file.Path) {
        try {
            VersionFolderOpener.open(getApplication(), folder)
        } catch (error: Exception) {
            fail(error)
        }
    }

    fun renameVersion(old: String, name: String, onRenamed: (String) -> Unit) {
        if (state.value.busy) return
        if (old == name) return onRenamed(name)
        if (downloads.isOperatingOn(old)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.rename_while_busy)) }
            return
        }
        mutableState.update { it.copy(managingVersion = true) }
        viewModelScope.launch {
            var renamed = false
            try {
                downloads.withInstanceOperation(old, name) {
                    instances.rename(old, name)
                }
                renamed = true
                replaceSelection(old, name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            } finally {
                if (renamed) {
                    onRenamed(name)
                    refreshInstalledVersions()
                }
                mutableState.update {
                    val cleared =
                        if (renamed && (it.launchError as? LaunchError.ResourceVerification)?.instanceId == old) {
                            it.copy(launchError = null)
                        } else it
                    cleared.copy(managingVersion = false)
                }
            }
        }
    }

    fun deleteVersion(id: String, onDeleted: () -> Unit) {
        if (state.value.busy || state.value.scanningInstalled) return
        if (downloads.isOperatingOn(id)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.delete_while_busy)) }
            return
        }
        mutableState.update { it.copy(managingVersion = true) }
        viewModelScope.launch {
            try {
                downloads.withInstanceOperation(id) {
                    instances.delete(id)
                }
                replaceSelection(id, null)
                mutableState.update {
                    if ((it.launchError as? LaunchError.ResourceVerification)?.instanceId == id) {
                        it.copy(launchError = null)
                    } else it
                }
                onDeleted()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            } finally {
                refreshInstalledVersions()
                mutableState.update { it.copy(managingVersion = false) }
            }
        }
    }

    fun launchGame() {
        if (state.value.busy || AccountManager.operation.value != AccountManager.Operation.Idle || state.value.scanningInstalled ||
            !jre.state.value.idle || !vulkan.state.value.idle
        ) return
        val versionId = state.value.launchVersionId ?: return
        if (downloads.isOperatingOn(versionId)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.launch_while_busy)) }
            return
        }
        mutableState.update {
            it.copy(
                launchProgress = R.string.checking_environment,
                launchError = null,
            )
        }
        viewModelScope.launch {
            try {
                val request = downloads.withInstanceOperation(versionId) {
                    launchPreparation.prepare(versionId) { progress ->
                        mutableState.update { it.copy(launchProgress = progress) }
                    }
                }
                mutableState.update { it.copy(launchProgress = R.string.opening_game) }
                GameActivity.start(getApplication<Application>(), request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("AnmicanLauncher/Game", getApplication<Application>().getString(R.string.launch_preparation_failed), error)
                val failure = LaunchError.from(versionId, error)
                mutableState.update { it.copy(launchError = failure) }
            } finally {
                mutableState.update { it.copy(launchProgress = null) }
            }
        }
    }

    private fun fail(error: Exception) {
        val message = error.instanceNameMessageRes()?.let { getApplication<Application>().getString(it) } ?: error.message ?: error.toString()
        Log.i("AnmicanLauncher", message)
        mutableState.update { it.copy(message = message) }
    }
}

private suspend fun replaceSelection(old: String, new: String?) {
    Settings.updateData {
        if (it.version.selectedInstanceId == old) it.copy(
            version = it.version.copy(
                selectedInstanceId = new
            )
        ) else it
    }
}
