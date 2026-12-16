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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.components.common.operation.ComponentReadiness
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.jre.launchReadiness
import org.anmican.launcher.components.natives.RuntimeNativeLibraries
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.components.vulkan.launchReadiness
import org.anmican.launcher.game.GameActivity
import org.anmican.launcher.game.launch.GameLaunchPreparation
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.ui.settings.DriverRiskPrompt
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.versions.VersionFolderOpener
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.instanceNameMessageRes
import org.anmican.launcher.version.metadata.MinecraftVersion

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(LauncherUiState())
    private val defaultGameSidePadding = MutableStateFlow(0)
    private val storageAccessState = MutableStateFlow(false)
    val state = mutableState.asStateFlow()
    internal val driverRisk = DriverRiskPrompt()
    internal val sharedComponentImport = SharedComponentImport(app, viewModelScope, driverRisk::approveImport)
    private val anmican = app as AnmicanApplication
    private val scanRequests = MutableStateFlow(0L)
    private val operations = anmican.instanceOperations
    private val installer = anmican.versionInstaller
    private val jre = JreComponentManager.get(app)
    private val vulkan = VulkanComponentManager.get(app)
    private val instances = LauncherInstances(app)
    private val launchPreparation = GameLaunchPreparation(anmican, jre, vulkan)
    private val tasks = anmican.tasks

    private val installedNatives = MutableStateFlow<List<RuntimeNativePackages.InstalledLibrary>?>(null)
    private val instanceRequirements = MutableStateFlow<InstanceRequirementsState>(InstanceRequirementsState.None)

    private val effectiveStorageAccess = combine(
        storageAccessState,
        Settings.data.map { it.version.gameDirectory.isNullOrBlank() }.distinctUntilChanged(),
    ) { granted, useInternal -> granted || useInternal }
        .onStart { emit(storageAccessState.value) }
        .distinctUntilChanged()

    private val readinessInputs = combine(
        jre.state,
        vulkan.state,
        RuntimeNativePackages.busy,
        installedNatives,
        instanceRequirements,
    ) { jreState, vulkanState, nativesBusy, natives, requirements ->
        val req = (requirements as? InstanceRequirementsState.Ready)?.requirements
        val jrePinnedMissing = jreState.loaded &&
            req?.preferredJreId != null &&
            jreState.records.none { it.id == req.preferredJreId }
        val vulkanPinnedMissing = vulkanState.loaded &&
            req?.preferredVulkanId != null &&
            vulkanState.records.none { it.id == req.preferredVulkanId }
        ReadinessInputs(
            java = jreState.launchReadiness(req?.minJavaMajor, req?.preferredJreId),
            vulkan = vulkanState.launchReadiness(req?.minecraftVersion, req?.preferredVulkanId),
            natives = RuntimeNativePackages.launchReadiness(
                busy = nativesBusy,
                installed = natives,
                requirements = req?.nativeRequirements,
                loadingRequirements = requirements is InstanceRequirementsState.Loading,
                requirementsError = (requirements as? InstanceRequirementsState.Failed)?.message,
            ),
            javaDestination = if (jrePinnedMissing) VersionRoute.LaunchSettings(req.instanceId) else SettingsRoute.Java,
            javaFixLabel = app.getString(
                if (jrePinnedMissing) R.string.change_instance_settings else R.string.set_up_java
            ),
            vulkanDestination = if (vulkanPinnedMissing) VersionRoute.LaunchSettings(req.instanceId) else SettingsRoute.Vulkan,
            vulkanFixLabel = app.getString(
                if (vulkanPinnedMissing) R.string.change_instance_settings else R.string.check_driver
            ),
        )
    }

    internal val launchGate: StateFlow<LaunchGateState> = combine(
        state,
        effectiveStorageAccess,
        combine(operations.locks, tasks.tasks) { locks, taskList -> locks to taskList },
        combine(
            AccountManager.catalog.map<AccountCatalog, AccountCatalog?> { it }.onStart { emit(null) },
            AccountManager.operation,
        ) { catalog, op -> catalog to op },
        readinessInputs,
    ) { ui, storage, (locks, taskList), (catalog, accountOp), readiness ->
        evaluateLaunchGate(
            ui = ui,
            storageAccess = storage,
            instanceLocks = locks,
            tasks = taskList,
            hasAccountCatalog = catalog != null,
            accountName = catalog?.selected?.name,
            accountOperation = accountOp,
            java = readiness.java,
            vulkan = readiness.vulkan,
            natives = readiness.natives,
            javaDestination = readiness.javaDestination,
            vulkanDestination = readiness.vulkanDestination,
            javaFixLabel = readiness.javaFixLabel,
            vulkanFixLabel = readiness.vulkanFixLabel,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        LaunchGateState(
            items = listOf(
                LaunchCheckItem(
                    title = app.getString(R.string.launch_check_launcher),
                    status = LaunchCheckStatus.Busy(app.getString(R.string.blocker_settings_loading)),
                )
            )
        ),
    )

    init {
        viewModelScope.launch { observeInstalledVersions() }
        viewModelScope.launch { observeInstalledNatives() }
        viewModelScope.launch { observeInstanceRequirements() }
        viewModelScope.launch {
            combine(Settings.data, defaultGameSidePadding) { settings, defaultPadding ->
                settings to defaultPadding
            }.collect { (settings, defaultPadding) ->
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

    internal fun renameJre(id: String, name: String) = jre.rename(id, name)
    internal fun removeJre(id: String) = jre.remove(id)
    internal fun testJre(id: String) = jre.test(id)
    internal fun installBundledJre(name: String) = jre.installBundled(name)
    internal fun importJre(uri: android.net.Uri, name: String) = jre.importArchive(uri, name)

    internal fun renameVulkan(id: String, name: String) = vulkan.rename(id, name)
    internal fun removeVulkan(id: String) = vulkan.remove(id)
    internal fun testVulkan(id: String) = vulkan.testDriver(id)
    internal fun importVulkan(uri: android.net.Uri) =
        vulkan.importDriver(uri, driverRisk::approveImport)

    fun refreshInstalledVersions() {
        scanRequests.update { it + 1 }
        installer.requestUpdateScan()
    }

    private suspend fun observeInstalledNatives() {
        RuntimeNativePackages.changes.collectLatest {
            installedNatives.value = withContext(Dispatchers.IO) {
                getApplication<Application>().runtimeNativePackages().installed()
            }
        }
    }

    private suspend fun observeInstanceRequirements() {
        val directories = Settings.data.map { it.version.gameDirectory }.distinctUntilChanged()
        val selectedIds = state.map { it.launchVersionId }.distinctUntilChanged()
        combine(selectedIds, effectiveStorageAccess, directories, operations.revision) { instanceId, storage, directory, _ ->
            Triple(instanceId, storage, directory)
        }.distinctUntilChanged().collectLatest { (instanceId, storage, directory) ->
            if (instanceId == null || !storage) {
                instanceRequirements.value = InstanceRequirementsState.None
                return@collectLatest
            }
            instanceRequirements.value = InstanceRequirementsState.Loading(instanceId)
            try {
                val (instance, version, localSettings) = withContext(Dispatchers.IO) {
                    val instance = GameDirectory.resolve(getApplication(), directory).manager().get(instanceId)
                    Triple(instance, instance.requireVersion(), InstanceSettings.get(instance.directory))
                }
                val base = InstanceLaunchRequirements(
                    instanceId = instanceId,
                    minJavaMajor = version.javaVersion?.majorVersion ?: 25,
                    minecraftVersion = MinecraftVersion.parse(version.minecraftVersion),
                    nativeRequirements = RuntimeNativeLibraries.requirements(version),
                )
                localSettings.data.map { it.jreId to it.vulkanId }.distinctUntilChanged().collect { (jreId, vulkanId) ->
                    instanceRequirements.value = InstanceRequirementsState.Ready(
                        base.copy(preferredJreId = jreId, preferredVulkanId = vulkanId)
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                instanceRequirements.value = InstanceRequirementsState.Failed(
                    instanceId = instanceId,
                    message = error.message ?: getApplication<Application>().getString(R.string.blocker_instance_config_error),
                )
            }
        }
    }

    private suspend fun observeInstalledVersions() {
        val directories = Settings.data
            .map { it.version.gameDirectory }.distinctUntilChanged()
        combine(directories, operations.revision, scanRequests) { directory, _, _ ->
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
        defaultGameSidePadding.value = value
    }

    fun setStorageAccess(granted: Boolean) {
        storageAccessState.value = granted
    }

    fun repairVersion(id: String) {
        if (state.value.busy) return
        val accepted = installer.repair(id)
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
        viewModelScope.launch {
            try {
                operations.withLock(instance.id, labelRes = R.string.instance_lock_settings) {
                    instances.setAutoCheck(instance, enabled)
                }
                installer.requestUpdateScan()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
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
        if (operations.isBusy(old)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.rename_while_busy)) }
            return
        }
        viewModelScope.launch {
            var renamed = false
            try {
                operations.withLock(old, name, labelRes = R.string.instance_lock_renaming) {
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
                if (renamed) {
                    mutableState.update {
                        if ((it.launchError as? LaunchError.ResourceVerification)?.instanceId == old) {
                            it.copy(launchError = null)
                        } else it
                    }
                }
            }
        }
    }

    fun deleteVersion(id: String, onDeleted: () -> Unit) {
        if (state.value.busy || state.value.scanningInstalled) return
        if (operations.isBusy(id)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.delete_while_busy)) }
            return
        }
        viewModelScope.launch {
            try {
                operations.withLock(id, labelRes = R.string.instance_lock_deleting) {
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
            }
        }
    }

    fun launchGame() {
        val gate = launchGate.value
        if (!gate.canLaunch) return
        val versionId = gate.targetInstanceId ?: return
        mutableState.update {
            it.copy(
                launchProgress = R.string.checking_environment,
                launchError = null,
            )
        }
        viewModelScope.launch {
            try {
                val request = operations.withLock(versionId, labelRes = R.string.instance_lock_preparing) {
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

private data class ReadinessInputs(
    val java: ComponentReadiness,
    val vulkan: ComponentReadiness,
    val natives: ComponentReadiness,
    val javaDestination: Destination,
    val javaFixLabel: String,
    val vulkanDestination: Destination,
    val vulkanFixLabel: String,
)

private suspend fun replaceSelection(old: String, new: String?) {
    Settings.updateData {
        if (it.version.selectedInstanceId == old) it.copy(
            version = it.version.copy(
                selectedInstanceId = new
            )
        ) else it
    }
}
