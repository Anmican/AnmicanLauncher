/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.app.Application
import android.view.WindowInsets
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import org.anmican.launcher.R
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.tasks.TaskRegistry
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.home.homeEntries
import org.anmican.launcher.ui.settings.settingsEntries
import org.anmican.launcher.ui.tasks.TaskModalHost
import org.anmican.launcher.ui.tasks.TaskPanel
import org.anmican.launcher.ui.versions.VersionInstallViewModel
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.ui.versions.installLog
import org.anmican.launcher.ui.versions.versionEntries

@Composable
fun LauncherApp(
    taskRegistry: TaskRegistry,
    modifier: Modifier = Modifier,
    vm: LauncherViewModel = viewModel(),
    windowInsets: WindowInsets? = null,
    storageAccess: Boolean = false,
    onStoragePermission: () -> Unit = {},
    onCalibrateGamePadding: () -> Unit = {},
) {
    val app = LocalContext.current.applicationContext as Application
    val interactive = LocalSceneInteractive.current
    val jre = remember(app) { JreComponentManager.get(app) }.state.collectAsState()
    val vulkan = remember(app) { VulkanComponentManager.get(app) }.state.collectAsState()
    val launcherState = vm.state.collectAsState()
    val state by launcherState
    val settings =
        org.anmican.launcher.settings.Settings.data.collectAsStateWithLifecycle(initialValue = null)
    val storagePermission =
        rememberUpdatedState(storageAccess || settings.value?.version?.gameDirectory.isNullOrBlank())
    val catalog = AccountManager.catalog.collectAsStateWithLifecycle(initialValue = null)
    val taskState = taskRegistry.tasks.collectAsState()
    val tasks by taskState
    val launchGate = vm.launchGate.collectAsState()
    val installationVm: VersionInstallViewModel = viewModel()
    val installation by installationVm.state.collectAsState()
    if (interactive) TaskModalHost(tasks, taskRegistry)

    val backStack = rememberLauncherBackStack()
    var showTasks by rememberSaveable { mutableStateOf(false) }

    val backToPreviousPage: () -> Unit = { backStack.back() }
    val openTasks: () -> Unit = { showTasks = true }
    val handleBack: () -> Unit = {
        if (showTasks) {
            showTasks = false
        } else {
            backToPreviousPage()
        }
    }
    val destination = backStack.last()
    val interceptBack = showTasks
    BackHandler(enabled = interactive && interceptBack, onBack = handleBack)

    val focusManager = LocalFocusManager.current
    LaunchedEffect(destination, showTasks) { focusManager.clearFocus(force = true) }

    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LauncherScaffold(
            windowInsets = windowInsets,
            page = LauncherPages.forDestination(destination),
            tasks = tasks,
            title = if (destination == VersionRoute.Install) stringResource(R.string.install_version) else "",
            canGoBack = backStack.size > 1,
            showTasks = showTasks,
            onNavigate = backStack::selectPrimaryPage,
            onBack = handleBack,
            onTasks = openTasks,
            onCloseTasks = { showTasks = false },
            taskContent = {
                TaskPanel(
                    tasks,
                    taskRegistry::requestCancel,
                    taskRegistry::acknowledge,
                    taskRegistry::reopenModal,
                ) { task ->
                    if (task.state is TaskState.Paused && installationVm.canContinueOnMetered(task.id)) {
                        androidx.compose.material3.TextButton(
                            onClick = { installationVm.continueOnMetered(task.id) },
                        ) { Text(stringResource(R.string.continue_on_metered)) }
                    }
                    val log = task.installLog()
                    val directory = log?.directory
                    if (task.state is TaskState.Failed && directory != null &&
                        state.installedVersions.any { it.directory == directory && it.minecraftVersion != null }
                    ) {
                        androidx.compose.material3.TextButton(
                            enabled = !state.busy && !installation.versionBusy && !state.scanningInstalled,
                            onClick = { installationVm.repair(log.instance, directory) },
                        ) { Text(stringResource(R.string.repair_instance)) }
                    }
                }
            },
        ) {
            LauncherNavDisplay(
                backStack = backStack,
                pageBackEnabled = interactive && !interceptBack,
                onBack = handleBack,
                modifier = Modifier.fillMaxSize(),
                entryProvider = entryProvider {
                    homeEntries(
                        launcherState,
                        catalog,
                        vm,
                        storagePermission,
                        launchGate,
                        onStoragePermission,
                        backStack::openPage,
                        installationVm::prepareInstallForm,
                        openTasks,
                    )
                    versionEntries(
                        launcherState = launcherState,
                        vm = vm,
                        installationVm = installationVm,
                        storagePermission = storagePermission,
                        onStoragePermission = onStoragePermission,
                        onOpenPage = backStack::openPage,
                        onDeleted = { if (backStack.last() == it) backStack.back() },
                        onOpenTasks = openTasks,
                    )
                    settingsEntries(
                        vm = vm,
                        storagePermission = storagePermission,
                        onStoragePermission = onStoragePermission,
                        onCalibrateGamePadding = onCalibrateGamePadding,
                    )
                },
            )
        }
    }
    val snackbar = remember { SnackbarHostState() }
    var acknowledgedJre by rememberSaveable { mutableStateOf<String?>(null) }
    var acknowledgedDriver by rememberSaveable { mutableStateOf<String?>(null) }
    val launcherMessage = state.message
    val jreProblem = jre.value.initializationProblem?.takeUnless { it == acknowledgedJre }
    val driverProblem = vulkan.value.initializationProblem?.takeUnless { it == acknowledgedDriver }
    val message = launcherMessage ?: jreProblem ?: driverProblem
    LaunchedEffect(
        message,
        interactive,
        launcherMessage != null,
        launcherMessage == null && jreProblem != null
    ) {
        if (interactive && message != null) {
            snackbar.showSnackbar(message, withDismissAction = true)
            when {
                launcherMessage != null -> vm.dismissMessage(message)
                jreProblem != null -> acknowledgedJre = message
                else -> acknowledgedDriver = message
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        SnackbarHost(snackbar, Modifier.padding(horizontal = 80.dp, vertical = 12.dp))
    }
}

@Composable
private fun LauncherNavDisplay(
    backStack: List<Destination>,
    pageBackEnabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier,
    entryProvider: (Destination) -> NavEntry<Destination>,
) {
    // Menu selection removes other primary pages from the stack, so retain their saveable UI state separately.
    val primaryPageState = rememberSaveableStateHolder()
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
    ) { destination ->
        val entry = entryProvider(destination)
        val top = when (destination) {
            HomeRoute.Overview, HomeRoute.Accounts, VersionRoute.Overview,
            is org.anmican.launcher.ui.settings.SettingsRoute,
            is VersionRoute.Manage, is VersionRoute.LaunchSettings,
            is VersionRoute.Mods, is VersionRoute.ModDownloads, is VersionRoute.ModDetail -> 0.dp

            else -> 54.dp
        }
        if (destination.secondary) {
            NavEntry(destination, contentKey = entry.contentKey, metadata = entry.metadata) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(top = top)
                ) { entry.Content() }
            }
        } else {
            NavEntry(destination, contentKey = entry.contentKey, metadata = entry.metadata) {
                primaryPageState.SaveableStateProvider(LauncherPages.forDestination(destination).name) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(top = top)
                    ) { entry.Content() }
                }
            }
        }
    }
    val sceneState = rememberSceneState(entries, listOf(SinglePaneSceneStrategy()), onBack = onBack)
    val backEvent = rememberNavigationEventState(
        currentInfo = SceneInfo(sceneState.currentScene),
        backInfo = sceneState.previousScenes.map { SceneInfo(it) },
    )
    NavigationBackHandler(
        backEvent,
        isBackEnabled = pageBackEnabled && backStack.size > 1,
        onBackCompleted = onBack,
    )
    NavDisplay(
        sceneState = sceneState,
        navigationEventState = backEvent,
        modifier = modifier,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
        popTransitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
    )
}
