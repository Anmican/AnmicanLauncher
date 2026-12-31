/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import org.anmican.launcher.settings.InstanceSettingsData
import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountCatalog
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.account.LauncherAccount
import org.anmican.launcher.components.ComponentReadiness
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.jre.launchReadiness
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.components.vulkan.launchReadiness
import org.anmican.launcher.game.GameActivity
import org.anmican.launcher.game.LauncherRunState
import org.anmican.launcher.game.launch.GameCurtainAppearance
import org.anmican.launcher.game.launch.GameLaunchPreparation
import org.anmican.launcher.game.launch.MobileGlues
import org.anmican.launcher.game.sidePadding
import org.anmican.launcher.settings.InstanceSettings
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.ui.landscape.LandscapeEditStatus
import org.anmican.launcher.ui.settings.DriverRiskPrompt
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.settings.LandscapeImages
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.WindowBackend

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val mutableState = MutableStateFlow(LauncherUiState())
    private val defaultGameSidePadding = MutableStateFlow(0)
    val state = mutableState.asStateFlow()
    private val anmican = app as AnmicanApplication
    private val gameRun = anmican.gameRun
    internal val driverRisk = DriverRiskPrompt()
    internal val sharedComponentImport = SharedComponentImport(
        app,
        viewModelScope,
        driverRisk::approveImport,
        isGameActive = { gameRun.syncWithGameProcess().isGameActive },
    )
    private val scanRequests = MutableStateFlow(0L)
    private val manager = anmican.instanceManager
    private val installer = anmican.versionInstaller
    private val jre = JreComponentManager.get(app)
    private val vulkan = VulkanComponentManager.get(app)
    private val mutableLandscapeEditStatus = MutableStateFlow(LandscapeEditStatus.Idle)
    internal val landscapeEditStatus = mutableLandscapeEditStatus.asStateFlow()
    private val launchPreparation = GameLaunchPreparation(anmican, jre, vulkan)
    private val tasks = anmican.tasks
    private var launchJob: Job? = null
    private var selectedAccount: LauncherAccount? = null
    private val mutableLaunchPresentation = MutableStateFlow<LaunchPresentation?>(null)
    internal val launchPresentation = mutableLaunchPresentation.asStateFlow()
    private data class CurtainReady(val sessionId: String, val owner: MainActivity, val appearance: GameCurtainAppearance)
    private val curtainReady = MutableStateFlow<CurtainReady?>(null)

    private val instanceRequirements = MutableStateFlow<InstanceRequirementsState>(InstanceRequirementsState.None)

    private val readinessInputs = combine(
        jre.state,
        vulkan.state,
        instanceRequirements,
    ) { jreState, vulkanState, requirements ->
        val req = (requirements as? InstanceRequirementsState.Ready)?.requirements
        val jrePinnedMissing = jreState.loaded &&
            req?.preferredJreId != null &&
            jreState.items.none { it.id == req.preferredJreId }
        val vulkanPinnedMissing = vulkanState.loaded &&
            req?.preferredVulkanId != null &&
            vulkanState.items.none { it.id == req.preferredVulkanId }
        ReadinessInputs(
            instanceId = req?.instanceId ?: (requirements as? InstanceRequirementsState.Failed)?.instanceId,
            java = jreState.launchReadiness(req?.minJavaMajor, req?.preferredJreId),
            vulkan = vulkanState.launchReadiness(req?.minecraftVersion, req?.preferredVulkanId),
            mobileGlues = req?.mobileGlues,
            requirementsError = (requirements as? InstanceRequirementsState.Failed)?.message,
            javaDestination = if (jrePinnedMissing) VersionRoute.LaunchSettings(req.instanceId) else SettingsRoute.Java,
            javaFixLabel = app.getString(
                if (jrePinnedMissing) R.string.change_instance_settings else R.string.set_up_java
            ),
            vulkanDestination = if (vulkanPinnedMissing) VersionRoute.LaunchSettings(req.instanceId) else SettingsRoute.Vulkan,
            vulkanFixLabel = app.getString(
                if (vulkanPinnedMissing) R.string.change_instance_settings else R.string.manage_drivers
            ),
        )
    }

    internal val launchGate: StateFlow<LaunchGateState> = combine(
        state,
        combine(manager.locks, tasks.tasks) { locks, taskList -> locks to taskList },
        combine(
            AccountManager.catalog.map<AccountCatalog, AccountCatalog?> { it }.onStart { emit(null) },
            AccountManager.operation,
        ) { catalog, op -> catalog to op },
        readinessInputs,
    ) { ui, (locks, taskList), (catalog, accountOp), readiness ->
        evaluateLaunchGate(
            ui = ui,
            instanceLocks = locks,
            tasks = taskList,
            hasAccountCatalog = catalog != null,
            accountName = catalog?.selected?.name,
            accountOperation = accountOp,
            java = readiness.java,
            vulkan = readiness.vulkan,
            mobileGlues = readiness.mobileGlues,
            requirementsError = readiness.requirementsError,
            javaDestination = readiness.javaDestination,
            vulkanDestination = readiness.vulkanDestination,
            javaFixLabel = readiness.javaFixLabel,
            vulkanFixLabel = readiness.vulkanFixLabel,
            requirementsMatchSelection = ui.launchVersionId == readiness.instanceId,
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
        viewModelScope.launch { observeInstanceRequirements() }
        viewModelScope.launch {
            val selected = state.map { ui ->
                ui.installedVersions.firstOrNull { it.id == ui.launchVersionId }
                    ?.takeIf { ui.instanceSelectionReady && !ui.scanningInstalled }
            }.distinctUntilChanged()
            combine(selected, manager.verificationRevision) { instance, _ ->
                instance
            }.collect { instance ->
                if (instance != null) prepareResources(instance)
            }
        }
        viewModelScope.launch {
            AccountManager.catalog.map { it.selected }.distinctUntilChanged().collect { account ->
                if (account != null) AccountManager.sessions.prepare(account)
            }
        }
        viewModelScope.launch {
            gameRun.state.collect { runState ->
                mutableState.update { it.copy(runState = runState) }
            }
        }
        viewModelScope.launch {
            combine(Settings.data, RuntimeGameSettings.data, defaultGameSidePadding) { settings, runtime, defaultPadding ->
                val padding = if (runtime.displaySettingsMigrated) runtime.sidePadding else settings.game.sidePadding
                Triple(settings, padding, defaultPadding)
            }.collect { (settings, padding, defaultPadding) ->
                selectedAccount = settings.account.selected
                mutableState.update {
                    it.copy(
                        settingsReady = true,
                        selectedInstanceId = settings.version.selectedInstanceId,
                        gameSidePaddingPx = (padding as? SidePadding.Fixed)?.px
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

    private fun checkMobileGlues(): LaunchCheckStatus = try {
        MobileGlues.resolve(anmican.packageManager)
        LaunchCheckStatus.Ready(anmican.getString(R.string.ready))
    } catch (error: InvalidState) {
        LaunchCheckStatus.Blocked(error.message)
    }

    private suspend fun observeInstanceRequirements() {
        val selected = state.map { ui -> ui.installedVersions.firstOrNull { it.id == ui.launchVersionId } }
            .distinctUntilChanged()
        // Returning from the plugin installer can change readiness without changing the instance.
        combine(selected, scanRequests) { instance, _ -> instance }.collectLatest { instance ->
            if (instance == null) {
                instanceRequirements.value = InstanceRequirementsState.None
                return@collectLatest
            }
            val instanceId = instance.id
            instanceRequirements.value = InstanceRequirementsState.Loading(instanceId)
            try {
                val (base, localSettings) = withContext(Dispatchers.IO) {
                    val version = instance.requireVersion()
                    version.checkNativeSupport()
                    InstanceLaunchRequirements(
                        instanceId = instanceId,
                        minJavaMajor = version.javaVersion?.majorVersion ?: 25,
                        minecraftVersion = MinecraftVersion.parse(version.minecraftVersion),
                        mobileGlues = if (version.windowBackend == WindowBackend.GLFW) checkMobileGlues() else null,
                    ) to instance.settings
                }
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
                    message = error.userMessage(R.string.blocker_instance_config_error),
                )
            }
        }
    }

    private suspend fun observeInstalledVersions() {
        kotlinx.coroutines.coroutineScope {
            launch {
                manager.instances.collect { list ->
                    if (list != null) mutableState.update {
                        it.copy(installedVersionsReady = true, versionDirectory = manager.snapshot(list))
                    }
                }
            }
            combine(manager.revision, scanRequests) { _, _ -> Unit }.collect {
                mutableState.update { it.copy(scanningInstalled = true) }
                try {
                    manager.refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    fail(error)
                } finally {
                    mutableState.update { it.copy(scanningInstalled = false, installedVersionsReady = true) }
                }
            }
        }
    }

    private val canMutateLauncher: Boolean
        get() = gameRun.state.value is LauncherRunState.Idle && state.value.settingsReady

    fun selectInstalled(id: String) {
        if (!canMutateLauncher || state.value.installedVersions.none { it.id == id && it.launchable }) return
        viewModelScope.launch {
            Settings.updateData { it.copy(version = it.version.copy(selectedInstanceId = id)) }
        }
    }

    fun setDefaultGameSidePadding(value: Int) {
        defaultGameSidePadding.value = value
    }

    fun repairVersion(id: String): Boolean {
        if (!canMutateLauncher) return false
        val accepted = installer.repair(id)
        if (!accepted) {
            mutableState.update {
                it.copy(message = getApplication<Application>().getString(R.string.installer_busy_try_again_later))
            }
        }
        return accepted
    }

    internal fun clearLandscapeEditError() {
        mutableLandscapeEditStatus.compareAndSet(LandscapeEditStatus.Failed, LandscapeEditStatus.Idle)
    }

    internal fun setLandscape(instance: GameInstance, uri: Uri?) {
        if (!canMutateLauncher || mutableLandscapeEditStatus.value == LandscapeEditStatus.Saving) return
        mutableLandscapeEditStatus.value = LandscapeEditStatus.Saving
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LandscapeImages.update(anmican, manager.requireCurrent(instance), uri)
                }
                mutableLandscapeEditStatus.value = LandscapeEditStatus.Idle
            } catch (cancelled: CancellationException) {
                mutableLandscapeEditStatus.value = LandscapeEditStatus.Idle
                throw cancelled
            } catch (error: Exception) {
                Log.w("LauncherViewModel", "[versions] Could not save the instance landscape", error)
                mutableLandscapeEditStatus.value = LandscapeEditStatus.Failed
            }
        }
    }

    fun renameVersion(instance: GameInstance, name: String, onRenamed: (String) -> Unit) {
        val old = instance.id
        if (!canMutateLauncher) return
        if (old == name) return onRenamed(name)
        if (manager.isBusy(old)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.rename_while_busy)) }
            return
        }
        viewModelScope.launch {
            var renamed = false
            try {
                manager.rename(instance, name)
                renamed = true
                replaceSelection(old, name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            } finally {
                if (renamed) {
                    onRenamed(name)
                }
            }
        }
    }

    fun deleteVersion(instance: GameInstance, onDeleted: () -> Unit) {
        val id = instance.id
        if (!canMutateLauncher || state.value.scanningInstalled) return
        if (manager.isBusy(id)) {
            mutableState.update { it.copy(message = getApplication<Application>().getString(R.string.delete_while_busy)) }
            return
        }
        viewModelScope.launch {
            try {
                manager.delete(instance) { image ->
                    LandscapeImages.removeForDeletedInstance(anmican, instance.directory, image)
                }
                replaceSelection(id, null)
                onDeleted()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(error)
            }
        }
    }

    fun launchGame() {
        if (gameRun.state.value !is LauncherRunState.Idle) return
        val gate = launchGate.value
        if (!gate.canLaunch) return
        val versionId = gate.targetInstanceId ?: return
        val current = state.value
        if (current.launchVersionId != versionId) return
        val requirements = instanceRequirements.value as? InstanceRequirementsState.Ready ?: return
        if (requirements.requirements.instanceId != versionId) return
        val instance = current.installedVersions.firstOrNull { it.id == versionId } ?: return
        val account = selectedAccount ?: return
        val sessionId = gameRun.beginLaunch(versionId, R.string.checking_environment) ?: return
        mutableLaunchPresentation.value = LaunchPresentation(
            sessionId, instance, current.installedVersions.filter { it.launchable },
        )
        mutableState.update { it.copy(runState = gameRun.state.value) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                manager.withLock(versionId, labelRes = R.string.instance_lock_preparing, forLaunch = true) {
                    val resources = checkNotNull(prepareResources(instance))
                    val session = AccountManager.sessions.prepare(account)
                    var online = coroutineScope {
                        val authenticating = session?.let { preparation ->
                            async { AccountManager.sessions.await(account, preparation) }
                        }
                        if (!resources.isCompleted) gameRun.updateProgress(R.string.verifying_game_files)
                        resources.await().getOrThrow()
                        if (authenticating != null && !authenticating.isCompleted) {
                            gameRun.updateProgress(R.string.verifying_microsoft_session)
                        }
                        authenticating?.await()
                    }
                    if (online?.refreshAfter?.hasPassedNow() == true) {
                        gameRun.updateProgress(R.string.verifying_microsoft_session)
                        online = AccountManager.sessions.await(account, checkNotNull(AccountManager.sessions.prepare(account)))
                    }
                    gameRun.updateProgress(R.string.checking_environment)
                    val request = launchPreparation.prepare(instance, account, online, sessionId)
                    gameRun.updateProgress(R.string.opening_game)
                    var ready: CurtainReady
                    do {
                        ready = checkNotNull(curtainReady.first { it?.sessionId == sessionId })
                        currentCoroutineContext().ensureActive()
                    } while (curtainReady.value !== ready)
                    val startedAt = System.currentTimeMillis()
                    GameActivity.start(ready.owner, request.copy(curtain = ready.appearance))
                    gameRun.markGameStarted(startedAt)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("AnmicanLauncher/Game", "[launch] Launch preparation failed", error)
                gameRun.finishLaunchFailed(LaunchError.from(versionId, error))
            }
        }
        launchJob = job
        job.invokeOnCompletion { failure ->
            curtainReady.update { it?.takeUnless { ready -> ready.sessionId == sessionId } }
            if (launchJob === job) launchJob = null
            if (failure is CancellationException && mutableLaunchPresentation.value?.sessionId == sessionId) {
                gameRun.finishLaunchCancelled()
            }
        }
        job.start()
    }

    private fun prepareResources(instance: GameInstance) =
        manager.verifyResources(instance, anmican.backgroundScope) { launchPreparation.verifyResources(instance) }

    internal fun reportCurtainReady(sessionId: String, owner: MainActivity, appearance: GameCurtainAppearance) {
        if (mutableLaunchPresentation.value?.sessionId == sessionId &&
            gameRun.state.value is LauncherRunState.Preparing
        ) curtainReady.value = CurtainReady(sessionId, owner, appearance)
    }

    internal fun clearCurtainReady(owner: Any) {
        curtainReady.update { it?.takeUnless { ready -> ready.owner === owner } }
    }

    internal fun releaseLaunchPresentation(sessionId: String) {
        if (gameRun.state.value is LauncherRunState.Idle) {
            mutableLaunchPresentation.update { it?.takeUnless { launch -> launch.sessionId == sessionId } }
        }
    }

    fun cancelLaunch() {
        launchJob?.cancel()
    }

    fun resumeRunningGame() {
        if (gameRun.syncWithGameProcess() is LauncherRunState.Running) {
            GameActivity.resumeRunning(getApplication())
        }
    }

    fun forceStopRunningGame() {
        gameRun.forceStopGame()
    }

    fun dismissRunResult() {
        gameRun.dismissResult()
        mutableState.update { it.copy(runState = gameRun.state.value) }
    }

    fun repairFromLaunchFailure(id: String) {
        dismissRunResult()
        repairVersion(id)
    }

    private fun fail(error: Exception) {
        val message = error.userMessage()
        mutableState.update { it.copy(message = message) }
    }
}

internal data class LaunchPresentation(
    val sessionId: String,
    val instance: GameInstance,
    val swipeVersions: List<GameInstance>,
)

private data class ReadinessInputs(
    val instanceId: String?,
    val java: ComponentReadiness,
    val vulkan: ComponentReadiness,
    val mobileGlues: LaunchCheckStatus?,
    val requirementsError: String?,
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
