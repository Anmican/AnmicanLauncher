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
import kotlinx.coroutines.Dispatchers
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
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.account.AccountType
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.natives.NativePackagesMissing
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.game.GameActivity
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.game.launch.JvmArguments
import org.anmican.launcher.game.launch.LaunchComponents
import org.anmican.launcher.game.launch.OnlineGameSession
import org.anmican.launcher.settings.GameSettings
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.ui.settings.DriverRiskPrompt
import org.anmican.launcher.ui.versions.VersionFolderOpener
import org.anmican.launcher.ui.versions.VersionInstallRepository
import org.anmican.launcher.ui.versions.instanceNameMessageRes
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.version.GameDirectory
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.acquireInstanceLock
import org.anmican.launcher.version.files.ResourceVerificationException
import org.anmican.launcher.version.files.ResourceVerificationIssue
import org.anmican.launcher.version.files.VersionResources
import org.anmican.launcher.version.files.summaryTitle
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.VersionRuleContext

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(LauncherUiState())
    private val defaultGameSidePadding = CompletableDeferred<Int>()
    val state = mutableState.asStateFlow()
    internal val driverRisk = DriverRiskPrompt()
    internal val sharedComponentImport = SharedComponentImport(app, viewModelScope, driverRisk::approveImport)
    private val scanRequests = MutableStateFlow(0L)
    private val downloads = VersionInstallRepository.get(app)
    private val jres = JreComponentManager.get(app)
    private val vulkan = VulkanComponentManager.get(app)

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

    internal fun refreshJre() = jres.refresh()
    internal fun selectJre(id: String) = jres.select(id)
    internal fun renameJre(id: String, name: String) = jres.rename(id, name)
    internal fun removeJre(id: String) = jres.remove(id)
    internal fun testJre(id: String, selectAfter: Boolean) = jres.test(id, selectAfter)
    internal fun installBundledJre(name: String) = jres.installBundled(name)
    internal fun importJre(uri: android.net.Uri, name: String) = jres.importArchive(uri, name)

    internal fun refreshVulkan() = vulkan.refresh()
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
                val installed = withContext(Dispatchers.IO) {
                    if (directory.isNullOrBlank() || android.os.Environment.isExternalStorageManager())
                        GameDirectory.resolve(getApplication<Application>(), directory).manager()
                            .scan()
                    else InstanceDirectorySnapshot()
                }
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
                withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    acquireInstanceLock(app.noBackupFilesDir.toPath(), instance.id).use {
                        val manager = GameDirectory.resolve(
                            app, Settings.data.first().version.gameDirectory,
                        ).manager()
                        val directory = manager.instanceDir(instance.id).toAbsolutePath().normalize()
                        check(directory == instance.directory) { getApplication<Application>().getString(R.string.reopen_instance_management) }
                        InstanceSettings.get(directory).updateData {
                            it.copy(autoCheckVanillaUpdates = enabled)
                        }
                    }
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
                withContext(Dispatchers.IO) {
                    val locks = getApplication<Application>().noBackupFilesDir.toPath()
                    acquireInstanceLock(locks, old).use {
                        acquireInstanceLock(locks, name).use {
                            GameDirectory.resolve(
                                getApplication<Application>(),
                                Settings.data.first().version.gameDirectory
                            ).manager().rename(old, name)
                        }
                    }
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
                withContext(Dispatchers.IO) {
                    acquireInstanceLock(
                        getApplication<Application>().noBackupFilesDir.toPath(),
                        id
                    ).use {
                        GameDirectory.resolve(
                            getApplication<Application>(),
                            Settings.data.first().version.gameDirectory
                        ).manager().delete(id)
                    }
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
            !jres.state.value.idle || !vulkan.state.value.idle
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
                val app = getApplication<Application>()
                val settings = Settings.data.first()
                val jreId = checkNotNull(settings.jre.selectedId) { getApplication<Application>().getString(R.string.select_a_working_jre_first) }
                val account = checkNotNull(settings.account.selected) { getApplication<Application>().getString(R.string.select_a_valid_game_account_first) }
                withContext(Dispatchers.IO) {
                    val root = GameDirectory.resolve(app, settings.version.gameDirectory)
                    root.prepare()
                    acquireInstanceLock(app.noBackupFilesDir.toPath(), versionId).use { lease ->
                        val instance = root.manager().get(versionId)
                        val overrides = InstanceSettings.get(instance.directory).data.first().game
                        val customJvmArgs = JvmArguments.parseCustomArgs(overrides.customJvmArgs)
                        val gameSettings = GameSettings.resolve(overrides, settings.game)
                        val version = instance.requireVersion()
                        val natives = app.runtimeNativePackages().select(version)
                        val components = LaunchComponents.checkForLaunch(
                            app, settings, jreId,
                            version.javaVersion?.majorVersion ?: 25,
                            checkNotNull(MinecraftVersion.parse(version.minecraftVersion)) { getApplication<Application>().getString(R.string.unrecognized_version) }
                        ).copy(nativePackageIds = natives.ids)
                        mutableState.update { it.copy(launchProgress = R.string.verifying_game_files) }
                        val files = instance.files()
                        val issues = mutableListOf<ResourceVerificationIssue>()
                        try {
                            VersionResources.verify(files, VersionRuleContext.ANDROID_ARM64_GAME)
                        } catch (error: ResourceVerificationException) {
                            issues += error.issues
                        }
                        try {
                            instance.modLoader?.verifyFiles(files)
                        } catch (error: ResourceVerificationException) {
                            issues += error.issues
                        }
                        if (issues.isNotEmpty()) throw ResourceVerificationException(issues)
                        val onlineSession = if (account.type == AccountType.MICROSOFT) {
                            mutableState.update { it.copy(launchProgress = R.string.verifying_microsoft_session) }
                            AccountManager.refresh(account)
                        } else null
                        val request = GameRequest(
                            instanceId = versionId,
                            gameRoot = root.root.toString(),
                            gameSettings = gameSettings,
                            versionsRoot = root.versions.toString(),
                            components = components,
                            playerUuid = onlineSession?.account?.id ?: account.id,
                            playerName = onlineSession?.account?.name ?: account.name,
                            onlineSession = onlineSession?.let {
                                OnlineGameSession(
                                    it.accessToken,
                                    it.xuid
                                )
                            },
                            customJvmArgs = customJvmArgs,
                        )
                        withContext(Dispatchers.Main.immediate) {
                            mutableState.update { it.copy(launchProgress = R.string.opening_game) }
                            // use also closes the lease on failure or cancellation.
                            lease.close()
                            GameActivity.start(app, request)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: NativePackagesMissing) {
                mutableState.update { it.copy(launchError = LaunchError.NativePackages(error.requirements)) }
            } catch (error: ResourceVerificationException) {
                Log.e("AnmicanLauncher/Game", getApplication<Application>().getString(R.string.launch_preparation_failed), error)
                mutableState.update {
                    it.copy(
                        launchError = LaunchError.ResourceVerification(
                            instanceId = versionId,
                            summary = error.issues.summaryTitle(),
                            issues = error.issues,
                        ),
                    )
                }
            } catch (error: Exception) {
                Log.e("AnmicanLauncher/Game", getApplication<Application>().getString(R.string.launch_preparation_failed), error)
                val detail = error.message?.takeIf { it.isNotBlank() } ?: getApplication<Application>().getString(R.string.launch_retry)
                val summary = detail.lineSequence().first().trim().ifEmpty { getApplication<Application>().getString(R.string.launch_preparation_failed) }
                mutableState.update {
                    it.copy(launchError = LaunchError.General(summary = summary, detail = detail))
                }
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
