/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import android.app.Application
import android.view.WindowInsets
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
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
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.home.homeEntries
import org.anmican.launcher.ui.settings.settingsEntries
import org.anmican.launcher.ui.tasks.LocalTaskFlight
import org.anmican.launcher.ui.tasks.TaskFlightController
import org.anmican.launcher.ui.tasks.TaskPanel
import org.anmican.launcher.ui.versions.MeteredNetworkDownloadDialog
import org.anmican.launcher.ui.versions.VanillaUpdateConfirmation
import org.anmican.launcher.ui.versions.VersionInstallViewModel
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.ui.versions.installTaskActions
import org.anmican.launcher.ui.versions.versionEntries

@Composable
fun LauncherApp(
    taskRegistry: TaskRegistry,
    modifier: Modifier = Modifier,
    vm: LauncherViewModel = viewModel(),
    windowInsets: WindowInsets? = null,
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
    val catalog = AccountManager.catalog.collectAsStateWithLifecycle(initialValue = null)
    val taskState = taskRegistry.tasks.collectAsState()
    val tasks by taskState
    val launchGate = vm.launchGate.collectAsState()
    val installationVm: VersionInstallViewModel = viewModel()
    val installation by installationVm.state.collectAsState()
    val meteredPrompt by installationVm.meteredPrompt.collectAsState()
    val pendingVanillaUpdates by installationVm.pendingVanillaUpdates.collectAsState()
    val taskFlight = remember { TaskFlightController() }
    LaunchedEffect(taskRegistry) {
        taskRegistry.launched.collect { event -> taskFlight.launch(event.icon) }
    }

    if (interactive) {
        val activeMetered = meteredPrompt
        val activeUpdate = pendingVanillaUpdates.firstOrNull()
        when {
            activeMetered != null -> MeteredNetworkDownloadDialog(
                taskTitle = activeMetered.taskTitle,
                onWaitForWifi = { installationVm.waitForWifi(activeMetered.taskId) },
                onContinueOnMetered = { installationVm.continueOnMetered(activeMetered.taskId) },
                onCancel = { taskRegistry.requestCancel(activeMetered.taskId) },
            )
            activeUpdate != null -> VanillaUpdateConfirmation(
                update = activeUpdate,
                canConfirm = !installation.isBusy(activeUpdate.instanceId),
                onConfirm = { installationVm.confirmVanillaUpdate(activeUpdate) },
                onSkip = { installationVm.skipVanillaUpdate(activeUpdate) },
            )
        }
    }

    val backStack = rememberLauncherBackStack()
    val tasksVisible = rememberSaveable { mutableStateOf(false) }
    val focusedTaskId = rememberSaveable { mutableStateOf<Long?>(null) }
    val taskDismissPop = remember { mutableStateOf(false) }
    val navigator = remember(backStack, tasksVisible, focusedTaskId, taskDismissPop, installationVm) {
        LauncherNavigator(backStack, tasksVisible, focusedTaskId, taskDismissPop, installationVm::prepareInstallForm)
    }
    val destination = backStack.last()
    val showTasks = navigator.showTasks
    BackHandler(enabled = interactive && showTasks, onBack = navigator::back)

    val focusManager = LocalFocusManager.current
    LaunchedEffect(destination, showTasks) { focusManager.clearFocus(force = true) }

    CompositionLocalProvider(
        LocalNavigator provides navigator,
        LocalTaskFlight provides taskFlight,
    ) {
        Box(
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            LauncherScaffold(
                windowInsets = windowInsets,
                page = LauncherPages.forDestination(destination),
                tasks = tasks,
                title = "",
                taskFlight = taskFlight,
                taskContent = { maxContentWidth ->
                    TaskPanel(
                        maxContentWidth = maxContentWidth,
                        tasks = tasks,
                        selectedId = navigator.selectedTaskId,
                        onSelect = navigator::selectTask,
                        onCancel = taskRegistry::requestCancel,
                        onClearFinished = taskRegistry::acknowledge,
                        actionsFor = { task ->
                            installTaskActions(task, state, installation, installationVm)
                        },
                    )
                },
            ) {
                LauncherNavDisplay(
                    backStack = backStack,
                    pageBackEnabled = interactive && !showTasks,
                    onBack = navigator::back,
                    taskDismissPop = navigator.isTaskDismissPop,
                    onClearTaskDismissPop = navigator::clearTaskDismissPop,
                    modifier = Modifier.fillMaxSize(),
                    entryProvider = entryProvider {
                        homeEntries(
                            launcherState,
                            catalog,
                            vm,
                            launchGate,
                        )
                        versionEntries(
                            launcherState = launcherState,
                            vm = vm,
                            installationVm = installationVm,
                        )
                        settingsEntries(
                            vm = vm,
                            onCalibrateGamePadding = onCalibrateGamePadding,
                        )
                    },
                )
            }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    var acknowledgedJre by rememberSaveable { mutableStateOf<String?>(null) }
    var acknowledgedDriver by rememberSaveable { mutableStateOf<String?>(null) }
    val launcherMessage = state.message
    val jreProblem = jre.value.error?.takeUnless { it == acknowledgedJre }
    val driverProblem = vulkan.value.error?.takeUnless { it == acknowledgedDriver }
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

private const val SETTINGS_SCENE_META = "isSettings"

private fun isSettingsScene(scene: androidx.navigation3.scene.Scene<Destination>): Boolean =
    scene.entries.lastOrNull()?.metadata?.get(SETTINGS_SCENE_META) == true

@Composable
private fun LauncherNavDisplay(
    backStack: List<Destination>,
    pageBackEnabled: Boolean,
    onBack: () -> Unit,
    taskDismissPop: Boolean,
    onClearTaskDismissPop: () -> Unit,
    modifier: Modifier,
    entryProvider: (Destination) -> NavEntry<Destination>,
) {
    val currentTaskDismissPop by rememberUpdatedState(taskDismissPop)
    LaunchedEffect(taskDismissPop) {
        if (taskDismissPop) {
            delay(250)
            onClearTaskDismissPop()
        }
    }
    // Keep each primary page’s UI state when navigating back to an earlier section.
    val primaryPageState = rememberSaveableStateHolder()
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
    ) { destination ->
        val entry = entryProvider(destination)
        val top = when (destination) {
            HomeRoute.Overview, HomeRoute.Accounts, VersionRoute.Overview, VersionRoute.Install,
            is org.anmican.launcher.ui.settings.SettingsRoute,
            is VersionRoute.Manage, is VersionRoute.LaunchSettings,
            is VersionRoute.Mods, is VersionRoute.ModDownloads, is VersionRoute.ModDetail -> 0.dp

            else -> 54.dp
        }
        val entryMetadata = if (destination is org.anmican.launcher.ui.settings.SettingsRoute) {
            entry.metadata + (SETTINGS_SCENE_META to true)
        } else {
            entry.metadata
        }
        if (destination.secondary) {
            NavEntry(destination, contentKey = entry.contentKey, metadata = entryMetadata) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(top = top)
                ) { entry.Content() }
            }
        } else {
            NavEntry(destination, contentKey = entry.contentKey, metadata = entryMetadata) {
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
    val gearOrigin = TransformOrigin(0.95f, 0.08f)
    NavDisplay(
        sceneState = sceneState,
        navigationEventState = backEvent,
        modifier = modifier,
        transitionSpec = {
            if (isSettingsScene(targetState) && !isSettingsScene(initialState)) {
                (scaleIn(
                    initialScale = 0.08f,
                    transformOrigin = gearOrigin,
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                ) + fadeIn(tween(180))) togetherWith fadeOut(tween(120))
            } else {
                fadeIn(tween(160)) togetherWith fadeOut(tween(100))
            }
        },
        popTransitionSpec = {
            if (currentTaskDismissPop) {
                fadeIn(tween(200)) togetherWith (
                    scaleOut(targetScale = 0.94f, animationSpec = tween(200)) + fadeOut(tween(180))
                )
            } else if (isSettingsScene(initialState) && !isSettingsScene(targetState)) {
                (fadeIn(tween(180)) togetherWith (
                    scaleOut(
                        targetScale = 0.08f,
                        transformOrigin = gearOrigin,
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                    ) + fadeOut(tween(160))
                )).apply { targetContentZIndex = -1f }
            } else {
                fadeIn(tween(160)) togetherWith fadeOut(tween(100))
            }
        },
    )
}
