/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * AnmicanLauncher :app
 */

package org.anmican.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColor
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import org.anmican.launcher.ui.SceneAlertDialog as AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.nio.file.Path
import kotlin.coroutines.resume
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.game.LauncherRunState
import org.anmican.launcher.game.launch.GameCurtainAppearance
import org.anmican.launcher.game.startupTrace
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.settings.LandscapeImage
import org.anmican.launcher.ui.landscape.LandscapeEditor
import org.anmican.launcher.ui.landscape.LocalOpenLandscapeEditor
import org.anmican.launcher.ui.landscape.LocalSelectedLandscape
import org.anmican.launcher.ui.landscape.SelectedLandscape
import org.anmican.launcher.ui.landscape.rememberLandscapeImage
import org.anmican.launcher.ui.settings.GamePaddingCalibration
import org.anmican.launcher.ui.theme.AnmicanLauncherTheme
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.utils.pixelsFor
import kotlin.time.Duration.Companion.milliseconds

private sealed interface LauncherScene {
    data object Launcher : LauncherScene
    data class EditingLandscape(val directory: Path) : LauncherScene
    data object LaunchCurtain : LauncherScene
}

class MainActivity : ComponentActivity() {
    private val launcherVm: LauncherViewModel by viewModels()
    private val gameRun get() = (application as AnmicanApplication).gameRun
    private var storageAccess by mutableStateOf(false)
    private var launcherInsets by mutableStateOf<android.view.WindowInsets?>(null)
    private var curtainActionBounds: Rect? = null

    override fun onResume() {
        super.onResume()
        applyImmersiveWindow()
        storageAccess = android.os.Environment.isExternalStorageManager()
        launcherVm.setStorageAccess(storageAccess)
        if (gameRun.syncWithGameProcess() is LauncherRunState.Idle) {
            launcherVm.refreshInstalledVersions()
        }
    }

    override fun onPause() {
        super.onPause()
        launcherVm.clearCurtainReady(this)
    }

    override fun onStop() {
        super.onStop()
        gameRun.onLauncherBackgrounded()
        if (!isChangingConfigurations && gameRun.state.value is LauncherRunState.Preparing) {
            launcherVm.cancelLaunch()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Some launchers create a new launcher entry above the running game
        // (also possible when the task was originally opened via an explicit
        // intent). Drop only that duplicate; keep the current task's top screen.
        if (!isTaskRoot && intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        ) {
            finish()
            return
        }
        gameRun.syncWithGameProcess()
        storageAccess = android.os.Environment.isExternalStorageManager()
        launcherVm.setStorageAccess(storageAccess)
        enableEdgeToEdge()
        applyImmersiveWindow()
        if (savedInstanceState == null) receiveSharedImport(intent)
        setContent {
            @OptIn(ExperimentalSharedTransitionApi::class)
            AnmicanLauncherTheme {
                val launcherState by launcherVm.state.collectAsState()
                val launchPresentation by launcherVm.launchPresentation.collectAsState()
                val curtainVisible = when (launcherState.runState) {
                    LauncherRunState.Idle -> false
                    is LauncherRunState.Preparing, is LauncherRunState.Running,
                    is LauncherRunState.LaunchFailed, is LauncherRunState.ExitedAbnormally -> true
                }
                val focusManager = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                var calibratingPadding by rememberSaveable { mutableStateOf(false) }
                var editingDirectory by rememberSaveable { mutableStateOf<String?>(null) }
                val scene = when {
                    curtainVisible -> LauncherScene.LaunchCurtain
                    editingDirectory != null -> LauncherScene.EditingLandscape(Path.of(checkNotNull(editingDirectory)))
                    else -> LauncherScene.Launcher
                }
                val sceneTransition = updateTransition(scene, label = "launcher-scene")
                val launchTransition = (sceneTransition.currentState != sceneTransition.targetState ||
                    sceneTransition.isRunning) &&
                    (sceneTransition.currentState == LauncherScene.LaunchCurtain ||
                        sceneTransition.targetState == LauncherScene.LaunchCurtain || launchPresentation != null)
                val colors = MaterialTheme.colorScheme
                val buttonColor = sceneTransition.animateColor(
                    transitionSpec = { tween(LAUNCH_TRANSITION_MS, easing = LaunchEasing) },
                    label = "launch-button-surface",
                ) { if (it == LauncherScene.LaunchCurtain) colors.error else colors.primary }
                val buttonContentColor = sceneTransition.animateColor(
                    transitionSpec = { tween(LAUNCH_TRANSITION_MS, easing = LaunchEasing) },
                    label = "launch-button-content",
                ) { if (it == LauncherScene.LaunchCurtain) colors.onError else colors.onPrimary }
                val buttonRadius = sceneTransition.animateDp(
                    transitionSpec = { tween(LAUNCH_TRANSITION_MS, easing = LaunchEasing) },
                    label = "launch-button-radius",
                ) { if (it == LauncherScene.LaunchCurtain) CurtainLaunchButtonRadius else HomeLaunchButtonRadius }
                val homeScrimAlpha = sceneTransition.animateFloat(
                    transitionSpec = {
                        tween(LAUNCH_TRANSITION_MS / 2, if (targetState == LauncherScene.LaunchCurtain) 0 else LAUNCH_TRANSITION_MS / 2)
                    },
                    label = "home-cover-scrim",
                ) { if (it == LauncherScene.LaunchCurtain) 0f else 1f }
                val curtainScrimAlpha = sceneTransition.animateFloat(
                    transitionSpec = {
                        tween(LAUNCH_TRANSITION_MS / 2, if (targetState == LauncherScene.LaunchCurtain) LAUNCH_TRANSITION_MS / 2 else 0)
                    },
                    label = "curtain-scrim",
                ) { if (it == LauncherScene.LaunchCurtain) 1f else 0f }
                val landscapeRadius = sceneTransition.animateDp(
                    transitionSpec = {
                        val launching = initialState == LauncherScene.LaunchCurtain || targetState == LauncherScene.LaunchCurtain
                        tween(if (launching) LAUNCH_TRANSITION_MS else LANDSCAPE_TRANSITION_MS, easing = LaunchEasing)
                    },
                    label = "landscape-corners",
                ) {
                    when (it) {
                        LauncherScene.Launcher -> HomeLandscapeRadius
                        is LauncherScene.EditingLandscape -> EditorLandscapeRadius
                        LauncherScene.LaunchCurtain -> 0.dp
                    }
                }
                val captionAlpha = sceneTransition.animateFloat(
                    transitionSpec = {
                        if (targetState is LauncherScene.EditingLandscape) {
                            tween(100)
                        } else {
                            tween(110, delayMillis = LANDSCAPE_TRANSITION_MS - 110)
                        }
                    },
                    label = "landscape-caption",
                ) { if (it is LauncherScene.EditingLandscape) 0f else 1f }
                val editingTransition = sceneTransition.currentState is LauncherScene.EditingLandscape ||
                    sceneTransition.targetState is LauncherScene.EditingLandscape
                val presentedLaunch = launchPresentation
                val selectedInstance = presentedLaunch?.instance ?: launcherState.installedVersions.firstOrNull {
                    it.id == launcherState.launchVersionId
                }
                val selectedLandscape = SelectedLandscape(
                    selectedInstance?.directory,
                    rememberLandscapeImage(selectedInstance?.directory),
                )
                val curtainImage by rememberUpdatedState(selectedLandscape.image)
                val curtainDarkTheme by rememberUpdatedState(isSystemInDarkTheme())
                val editStatus by launcherVm.landscapeEditStatus.collectAsState()
                val skeletonPulse = rememberSkeletonPulse()
                var lastCurtainRunState by remember { mutableStateOf<LauncherRunState?>(null) }
                if (curtainVisible) {
                    lastCurtainRunState = launcherState.runState
                }
                LaunchedEffect(scene) {
                    focusManager.clearFocus(force = true)
                    keyboard?.hide()
                }
                val isGameRunning = launcherState.runState is LauncherRunState.Running
                val launcherStateHolder = rememberSaveableStateHolder()
                LaunchedEffect(isGameRunning) {
                    if (!isGameRunning) return@LaunchedEffect
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        while (true) {
                            val updated = gameRun.syncWithGameProcess()
                            if (updated !is LauncherRunState.Running) {
                                launcherVm.refreshInstalledVersions()
                                break
                            }
                            delay(500.milliseconds)
                        }
                    }
                }
                Surface(Modifier.fillMaxSize()) {
                    SharedTransitionLayout(Modifier.fillMaxSize()) {
                        val sharedScope = this
                        val opening = (launcherState.runState as? LauncherRunState.Preparing)
                            ?.progressRes == R.string.opening_game
                        LaunchedEffect(scene, opening, presentedLaunch?.sessionId) {
                            val launch = presentedLaunch ?: return@LaunchedEffect
                            if (scene != LauncherScene.LaunchCurtain || !opening) return@LaunchedEffect
                            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                                try {
                                    snapshotFlow {
                                        sceneTransition.currentState == LauncherScene.LaunchCurtain &&
                                            !sceneTransition.isRunning && !sharedScope.isTransitionActive &&
                                            !curtainImage.loading
                                    }.first { it }
                                    awaitCurtainFrame()
                                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                        val decor = window.decorView
                                        startupTrace(launch.sessionId, "launcher curtain ready size=${decor.width}x${decor.height} " +
                                            "cutout=${launcherInsets?.displayCutout?.boundingRects} " +
                                            "actionBoundsPx=$curtainActionBounds")
                                        launcherVm.reportCurtainReady(
                                            launch.sessionId, this@MainActivity,
                                            GameCurtainAppearance(
                                                launch.instance.minecraftVersion,
                                                launch.instance.loaderName,
                                                launch.instance.loaderVersion,
                                                (curtainImage as? LandscapeImage.Custom)?.id,
                                                curtainDarkTheme,
                                            ),
                                        )
                                    }
                                    awaitCancellation()
                                } finally {
                                    launcherVm.clearCurtainReady(this@MainActivity)
                                }
                            }
                        }
                        LaunchedEffect(scene, launchPresentation?.sessionId) {
                            val launch = launchPresentation ?: return@LaunchedEffect
                            if (scene != LauncherScene.LaunchCurtain) {
                                snapshotFlow { !sceneTransition.isRunning && !sharedScope.isTransitionActive }.first { it }
                                launcherVm.releaseLaunchPresentation(launch.sessionId)
                            }
                        }
                        sceneTransition.AnimatedContent(
                            transitionSpec = {
                                if (initialState == LauncherScene.LaunchCurtain ||
                                    targetState == LauncherScene.LaunchCurtain
                                ) {
                                    fadeIn(tween(LAUNCH_TRANSITION_MS, easing = LaunchEasing)) togetherWith
                                        fadeOut(tween(LAUNCH_TRANSITION_MS, easing = LaunchEasing))
                                } else {
                                    fadeIn(tween(160, delayMillis = 80)) togetherWith fadeOut(tween(140))
                                }
                            },
                        ) { displayedScene ->
                            val interactive = displayedScene == scene &&
                                (scene != LauncherScene.Launcher ||
                                    sceneTransition.currentState == LauncherScene.Launcher &&
                                    !sceneTransition.isRunning && !sharedScope.isTransitionActive)
                            val transition = LaunchCurtainTransition(
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this@AnimatedContent,
                                landscapeRadius = landscapeRadius,
                                editingTransition = editingTransition,
                                captionAlpha = captionAlpha,
                                launchTransition = launchTransition,
                                buttonColor = buttonColor,
                                buttonContentColor = buttonContentColor,
                                buttonRadius = buttonRadius,
                                homeScrimAlpha = homeScrimAlpha,
                                curtainScrimAlpha = curtainScrimAlpha,
                            )
                            CompositionLocalProvider(
                                LocalLaunchCurtainTransition provides transition,
                                LocalSelectedLandscape provides selectedLandscape,
                                LocalSkeletonPulse provides skeletonPulse,
                                LocalSceneInteractive provides interactive,
                                LocalLaunchPresentation provides presentedLaunch,
                                LocalOpenLandscapeEditor provides { instance ->
                                    val open = scene == LauncherScene.Launcher &&
                                        !calibratingPadding && instance.directory == selectedInstance?.directory
                                    if (open) {
                                        launcherVm.clearLandscapeEditError()
                                        editingDirectory = instance.directory.toString()
                                    }
                                    open
                                },
                            ) {
                                when (displayedScene) {
                                    LauncherScene.LaunchCurtain -> {
                                        val displayState = launcherState.runState.takeUnless { it is LauncherRunState.Idle }
                                            ?: lastCurtainRunState
                                        Box(Modifier.fillMaxSize().sceneInteraction(interactive)) {
                                            if (displayState != null) {
                                                val activeInstanceId = when (displayState) {
                                                    is LauncherRunState.Preparing -> displayState.instanceId
                                                    is LauncherRunState.Running -> displayState.instanceId
                                                        ?: launcherState.launchVersionId
                                                    is LauncherRunState.LaunchFailed -> displayState.instanceId
                                                    is LauncherRunState.ExitedAbnormally -> displayState.instanceId
                                                    LauncherRunState.Idle -> null
                                                }
                                                val activeInstance = presentedLaunch?.instance
                                                    ?: launcherState.installedVersions.firstOrNull { it.id == activeInstanceId }
                                                GameRunningScreen(
                                                    state = displayState,
                                                    instance = activeInstance,
                                                    fallbackInstanceId = activeInstanceId,
                                                    instanceDataReady = launcherState.instanceSelectionReady,
                                                    windowInsets = launcherInsets,
                                                    onCancelLaunch = launcherVm::cancelLaunch,
                                                    onResumeGame = launcherVm::resumeRunningGame,
                                                    onForceStopGame = launcherVm::forceStopRunningGame,
                                                    onActionBounds = { curtainActionBounds = it },
                                                )
                                            }
                                            GameRunResultDialog(
                                                state = launcherState.runState,
                                                onDismiss = launcherVm::dismissRunResult,
                                                onRepairInstance = launcherVm::repairFromLaunchFailure,
                                            )
                                        }
                                    }
                                    is LauncherScene.EditingLandscape -> Box(
                                        Modifier.fillMaxSize().sceneInteraction(interactive)
                                    ) {
                                        val instance = launcherState.installedVersions.firstOrNull {
                                            it.directory == displayedScene.directory
                                        }
                                        LandscapeEditor(
                                            directory = displayedScene.directory,
                                            windowInsets = launcherInsets,
                                            status = editStatus,
                                            active = scene == displayedScene,
                                            canEdit = instance != null && !sceneTransition.isRunning,
                                            onSetImage = { uri -> instance?.let { launcherVm.setLandscape(it, uri) } },
                                            onClose = { editingDirectory = null },
                                        )
                                    }
                                    LauncherScene.Launcher -> {
                                        launcherStateHolder.SaveableStateProvider("launcher") {
                                            Box(Modifier.fillMaxSize().sceneInteraction(interactive)) {
                                                LauncherApp(
                                                    taskRegistry = (application as AnmicanApplication).tasks,
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .imePadding(),
                                                    windowInsets = launcherInsets,
                                                    vm = launcherVm,
                                                    storageAccess = storageAccess,
                                                    onStoragePermission = ::requestStorageAccess,
                                                    onCalibrateGamePadding = {
                                                        focusManager.clearFocus(force = true)
                                                        keyboard?.hide()
                                                        applyImmersiveWindow()
                                                        calibratingPadding = true
                                                    })
                                                if (LocalSceneInteractive.current) LauncherImportDialogs(launcherVm)
                                                // Calibration fills the original window, outside the launcher's safe-area padding.
                                                if (calibratingPadding && launcherState.settingsReady) {
                                                    GamePaddingCalibration(
                                                        value = launcherState.gameSidePaddingPx,
                                                        defaultPadding = launcherState.defaultGameSidePaddingPx,
                                                        onSave = {
                                                            val padding = it
                                                            lifecycleScope.launch {
                                                                Settings.updateData {
                                                                    it.copy(
                                                                        game = it.game.copy(
                                                                            sidePaddingPx = padding
                                                                        )
                                                                    )
                                                                }
                                                            }
                                                            calibratingPadding = false
                                                        },
                                                        onClose = { calibratingPadding = false })
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val content = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            val windowInsets = insets.toWindowInsets()
            if (launcherInsets == null) {
                launcherVm.setDefaultGameSidePadding(
                    SidePadding.Auto.pixelsFor(
                        windowInsets
                    )
                )
            }
            launcherInsets = windowInsets
            insets
        }
        ViewCompat.requestApplyInsets(content)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveSharedImport(intent)
    }

    private suspend fun awaitCurtainFrame() {
        val decor = window.decorView
        if (!decor.isHardwareAccelerated) {
            withFrameNanos { }
            return
        }
        suspendCancellableCoroutine { continuation ->
            val observer = decor.viewTreeObserver
            val committed = Runnable { continuation.resume(Unit) }
            observer.registerFrameCommitCallback(committed)
            continuation.invokeOnCancellation {
                decor.post { if (observer.isAlive) observer.unregisterFrameCommitCallback(committed) }
            }
            decor.invalidate()
        }
    }

    private fun receiveSharedImport(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        gameRun.syncWithGameProcess()
        launcherVm.sharedComponentImport.receive(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveWindow()
    }

    private fun applyImmersiveWindow() {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun requestStorageAccess() {
        try {
            GameAccessSettings.open(this)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                getString(R.string.grant_launcher_file_access),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

@Composable
private fun LauncherImportDialogs(launcherVm: LauncherViewModel) {
    val launcherRisk by launcherVm.driverRisk.request.collectAsState()
    val risk = launcherRisk
    if (risk == null) {
        SharedComponentImportDialog(launcherVm.sharedComponentImport)
    } else {
        val prompt = launcherVm.driverRisk
        AlertDialog(
            onDismissRequest = { prompt.respond(risk, false) },
            title = { Text(stringResource(R.string.unknown_vulkan_driver)) },
            text = {
                Text(
                    "${risk.identity.name}\nSHA-256: ${risk.identity.sha256}\n\n" +
                            stringResource(R.string.unknown_driver_warning),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    prompt.respond(
                        risk,
                        true
                    )
                }) { Text(stringResource(R.string.accept_risk_and_import)) }
            },
            dismissButton = {
                TextButton(onClick = { prompt.respond(risk, false) }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
