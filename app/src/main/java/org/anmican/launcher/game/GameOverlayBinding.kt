/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.game.input.TouchMouseConfig
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.utils.ScreenEdges
import org.anmican.launcher.utils.SidePadding
import org.anmican.launcher.version.GameOptions
import org.anmican.overlay.input.MouseButton
import org.anmican.overlay.math.HotbarGeometry
import org.anmican.overlay.model.OverlayControlLayoutOption
import org.anmican.overlay.model.OverlayControlSettings
import org.anmican.overlay.model.OverlayDisplayConstraints
import org.anmican.overlay.model.OverlayDisplaySettings
import org.anmican.overlay.model.OverlayTouchSettings
import org.anmican.overlay.model.OverlayUiState
import org.anmican.overlay.view.ControlPackIconProvider
import org.anmican.overlay.view.GameOverlayLayout
import org.anmican.overlay.view.OnboardingStage

internal class GameOverlayBinding(
    private val activity: Activity,
    private val session: GameSession,
    private val gameSurface: GameSurface,
    private val overlayScope: kotlinx.coroutines.CoroutineScope,
    private val onKeyDown: (Int) -> Unit,
    private val onKeyUp: (Int) -> Unit,
    private val showGameKeyboard: () -> Unit,
    private val applyBackPath: (ActiveBackPath) -> Unit,
    private val isTextInputActive: () -> Boolean,
    private val onExitGame: () -> Unit = {},
) {
    private val textInputActive get() = isTextInputActive()
    private val window get() = activity.window
    private val resources get() = activity.resources
    private val hardwareInputMonitor = HardwareInputMonitor(activity) { hw ->
        updateOverlayState {
            it.copy(
                keyboardConnected = hw.keyboardConnected,
                mouseConnected = hw.mouseConnected,
                gamepadConnected = hw.gamepadConnected,
            )
        }
    }
    private var statePollJob: Job? = null
    private var layoutSwitchJob: Job? = null
    private lateinit var layoutStorage: ControlLayoutStorage
    private var backTestShown = false
    private var menuOnboardingDone = false
    private var gameplayOnboardingDone = false
    private var inventoryExitHintShown = false
    private var backKeyMode = BackKeyMode.Auto
    private var sidePaddingSetting: SidePadding = SidePadding.Auto
    private var currentRenderScale: Float = DisplayTuning.DEFAULT_RENDER_SCALE
    private lateinit var overlayLayout: GameOverlayLayout
    private lateinit var overlayInputBridge: GameOverlayInputBridge
    private var actionKeyBindings = GameOptions.ActionKeyBindings()
    private var overlayState = OverlayUiState()
    private var sidePaddingPx = 0
    private var latestInsets: WindowInsets? = null
    private var viewportView: FrameLayout? = null

    private val instanceSettings get() = session.instanceSettings
    private var touchPassthrough = false

    suspend fun attach(view: View, runtimeSettings: RuntimeGameSettingsData): View {
        touchPassthrough = gameSurface.touchPassthrough != null && try {
            withContext(Dispatchers.IO) { instanceSettings.data.first().touchPassthrough }
        } catch (error: IOException) {
            Log.e("GameOverlay", "[overlay] Could not read touch passthrough", error)
            false
        }
        gameSurface.touchPassthrough?.invoke(touchPassthrough)
        backKeyMode = runtimeSettings.backKeyMode
        applyBackPath(GameBackPolicy.resolvePath(Build.VERSION.SDK_INT, backKeyMode))
        menuOnboardingDone = runtimeSettings.menuOnboardingDone
        gameplayOnboardingDone = runtimeSettings.gameplayOnboardingDone
        inventoryExitHintShown = runtimeSettings.inventoryExitHintShown
        sidePaddingSetting = if (runtimeSettings.displaySettingsMigrated) {
            runtimeSettings.sidePadding
        } else {
            session.gameSettings.sidePadding
        }
        currentRenderScale = if (runtimeSettings.displaySettingsMigrated) {
            runtimeSettings.effectiveRenderScale
        } else {
            session.gameSettings.effectiveRenderScale
        }
        gameSurface.layer.setRenderScale(currentRenderScale)
        val touchSettings = OverlayTouchSettings(
            holdTimeoutMs = runtimeSettings.effectiveTouchHoldMs,
            lookSensitivity = runtimeSettings.effectiveTouchLookSensitivity,
            menuScrollSpeed = runtimeSettings.effectiveTouchMenuScrollSpeed,
        )
        gameSurface.pointer.updateTouchConfig(touchSettings.toTouchMouseConfig())
        val initialInsets = window.decorView.rootWindowInsets
        latestInsets = initialInsets
        val [initialW, initialH] = currentWindowSize()
        sidePaddingPx = ScreenEdges.resolveGameSidePaddingPx(
            setting = sidePaddingSetting,
            insets = initialInsets,
            windowWidth = initialW,
            windowHeight = initialH,
            isInMultiWindowMode = activity.isInMultiWindowMode,
        )
        gameSurface.layer.setSurfaceOffset(sidePaddingPx, 0)
        val viewport = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            setPadding(sidePaddingPx, 0, sidePaddingPx, 0)
            addView(view)
            setOnApplyWindowInsetsListener { _, insets ->
                latestInsets = insets
                val changed = reconcileSidePadding(insets)
                gameSurface.layer.markInitialInsetsReady(paddingChanged = changed)
                if (sidePaddingPx > 0) insets.inset(sidePaddingPx, 0, sidePaddingPx, 0) else insets
            }
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    reconcileSidePadding(latestInsets ?: window.decorView.rootWindowInsets)
                }
            }
        }
        viewportView = viewport
        val initialHud = session.readHudOptions()
        actionKeyBindings = session.readActionKeyBindings()
        val initialHardware = hardwareInputMonitor.currentState()
        overlayState = OverlayUiState(
            inGameplay = gameSurface.isInRelativeMouseMode,
            textInputActive = textInputActive,
            imeVisible = window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true,
            sidePaddingPx = sidePaddingPx,
            guiScale = initialHud.guiScale,
            forceUnicodeFont = initialHud.forceUnicodeFont,
            keyboardConnected = initialHardware.keyboardConnected,
            mouseConnected = initialHardware.mouseConnected,
            gamepadConnected = initialHardware.gamepadConnected,
        )
        overlayInputBridge = GameOverlayInputBridge(
            keyCoordinator = KeyInputCoordinator(
                onKeyDown = { keyCode -> onKeyDown(keyCode) },
                onKeyUp = { keyCode -> onKeyUp(keyCode) },
            ),
            mouseButtonHandler = { button, pressed ->
                gameSurface.pointer.setOverlayMouseButton(button.toAndroidButtonMask(), pressed)
            },
            mouseCursorMover = { x, y -> gameSurface.pointer.moveOverlayCursor(x, y) },
            isInGameplay = { overlayState.inGameplay },
            actionKeyBindingsProvider = { actionKeyBindings },
            onKeyboardToggle = { imeCurrentlyVisible ->
                if (imeCurrentlyVisible) {
                    window.insetsController?.hide(WindowInsets.Type.ime())
                } else {
                    showGameKeyboard()
                }
            },
            onInventoryOpened = {
                if (!inventoryExitHintShown) {
                    inventoryExitHintShown = true
                    overlayLayout.showInventoryExitHint()
                    overlayScope.launch {
                        RuntimeGameSettings.updateData { it.copy(inventoryExitHintShown = true) }
                    }
                }
            },
        )
        layoutStorage = ControlLayoutStorage.forContext(activity)
        val availableLayouts = layoutStorage.listAll()
            .filter { it.valid }
            .map {
                OverlayControlLayoutOption(
                    id = it.id,
                    displayName = it.displayName,
                    builtIn = it.builtIn,
                )
            }
        val resolvedLayout = layoutStorage.loadResolved(runtimeSettings.selectedControlLayoutId)
        val buttonIconProvider = ControlPackIconProvider(resolvedLayout.source)
        val initialControlSettings = OverlayControlSettings(opacity = runtimeSettings.effectiveControlOpacity)
        overlayLayout = GameOverlayLayout(
            context = activity,
            layout = resolvedLayout.layout,
            inputSink = overlayInputBridge,
            buttonIconProvider = buttonIconProvider,
            initialTouchSettings = touchSettings,
            initialControlSettings = initialControlSettings,
            availableControlLayouts = availableLayouts,
            initialControlLayoutId = resolvedLayout.id,
            initialDisplaySettings = currentDisplaySettings(),
            initialDisplayConstraints = buildDisplayConstraints(initialInsets),
            initialSettingsTriggerX = runtimeSettings.settingsTriggerX,
            initialSettingsTriggerY = runtimeSettings.settingsTriggerY,
            supportsTouchPassthrough = gameSurface.touchPassthrough != null,
            initialTouchPassthrough = touchPassthrough,
            onTouchPassthroughChanged = { enabled ->
                touchPassthrough = enabled
                gameSurface.touchPassthrough?.invoke(enabled)
                overlayScope.launch(Dispatchers.IO) {
                    try {
                        instanceSettings.updateData { it.copy(touchPassthrough = enabled) }
                    } catch (error: IOException) {
                        Log.e("GameOverlay", "[overlay] Could not save touch passthrough", error)
                    }
                }
            },
        ).apply {
            updateState(overlayState)
            onControlSettingsCommit = { control ->
                val clamped = control.clamped()
                overlayScope.launch {
                    RuntimeGameSettings.updateData { data ->
                        data.copy(controlOpacity = clamped.opacity)
                    }
                }
            }
            onControlLayoutSelected = { layoutId ->
                layoutSwitchJob?.cancel()
                layoutSwitchJob = overlayScope.launch {
                    val (nextResolved, nextOptions) = withContext(Dispatchers.IO) {
                        val resolved = layoutStorage.loadResolved(layoutId)
                        val options = layoutStorage.listAll()
                            .filter { it.valid }
                            .map {
                                OverlayControlLayoutOption(
                                    id = it.id,
                                    displayName = it.displayName,
                                    builtIn = it.builtIn,
                                )
                            }
                        resolved to options
                    }
                    overlayLayout.setControlLayout(
                        layout = nextResolved.layout,
                        iconProvider = ControlPackIconProvider(nextResolved.source),
                        layoutId = nextResolved.id,
                        availableLayouts = nextOptions,
                    )
                    RuntimeGameSettings.updateData { data ->
                        data.copy(selectedControlLayoutId = if (nextResolved.builtIn) null else nextResolved.id)
                    }
                }
            }
            onTouchSettingsPreview = { touch ->
                gameSurface.pointer.updateTouchConfig(touch.toTouchMouseConfig())
            }
            onTouchSettingsCommit = { touch ->
                val clamped = touch.clamped()
                gameSurface.pointer.updateTouchConfig(clamped.toTouchMouseConfig())
                overlayScope.launch {
                    RuntimeGameSettings.updateData { data ->
                        data.copy(
                            touchHoldMs = clamped.holdTimeoutMs,
                            touchLookSensitivity = clamped.lookSensitivity,
                            touchMenuScrollSpeed = clamped.menuScrollSpeed,
                        )
                    }
                }
            }
            onDisplaySettingsCommit = { nextDisplay ->
                val constraints = buildDisplayConstraints(latestInsets ?: window.decorView.rootWindowInsets)
                val clamped = nextDisplay.clamped(constraints.maxSidePaddingPx)
                sidePaddingSetting = clamped.sidePaddingPx?.let { SidePadding.Fixed(it) } ?: SidePadding.Auto
                currentRenderScale = clamped.renderScale
                reconcileSidePadding(latestInsets ?: window.decorView.rootWindowInsets)
                gameSurface.layer.setRenderScale(currentRenderScale)
                syncOverlayDisplayState()
                overlayScope.launch {
                    RuntimeGameSettings.updateData { data ->
                        data.copy(
                            displaySettingsMigrated = true,
                            sidePaddingPx = clamped.sidePaddingPx,
                            renderScale = currentRenderScale,
                        )
                    }
                }
            }
            onSettingsTriggerPositionCommit = { normX, normY ->
                overlayScope.launch {
                    RuntimeGameSettings.updateData { data ->
                        data.copy(settingsTriggerX = normX, settingsTriggerY = normY)
                    }
                }
            }
            onExitGameRequested = onExitGame
            onCursorVisibilityChanged = { visible ->
                if (visible) {
                    gameSurface.pointer.onAbsoluteCursorChanged = { surfaceX, surfaceY ->
                        updateCursorPosition(surfaceX, surfaceY)
                    }
                    gameSurface.pointer.lastAbsoluteCursor()?.let { (x, y) ->
                        updateCursorPosition(x, y)
                    }
                } else {
                    gameSurface.pointer.onAbsoluteCursorChanged = null
                }
            }
            setOnApplyWindowInsetsListener { _, insets ->
                applyWindowInsets(insets)
                val ime = insets.isVisible(WindowInsets.Type.ime())
                if (ime != overlayState.imeVisible) {
                    updateOverlayState { it.copy(imeVisible = ime) }
                }
                insets
            }
        }
        gameSurface.layer.onViewportChanged = { vp ->
            updateOverlayState {
                it.copy(viewport = vp.toOverlayViewport())
            }
        }
        hardwareInputMonitor.start()
        val root = object : FrameLayout(activity) {
            private var dismissingIme = false

            // SDLDummyEdit treats legacy Back as losing game text focus.
            // Keep that session active when Back only dismisses the IME.
            override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && textInputActive) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        dismissingIme = rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
                    }
                    if (dismissingIme) {
                        if (event.action == KeyEvent.ACTION_UP) {
                            dismissingIme = false
                            if (!event.isCanceled) window.insetsController?.hide(WindowInsets.Type.ime())
                        }
                        return true
                    }
                }
                return super.dispatchKeyEventPreIme(event)
            }
        }
        overlayLayout.attachGameContent(viewport)
        root.addView(overlayLayout)
        if (!overlayState.inGameplay && !menuOnboardingDone) {
            showOnboardingStage(OnboardingStage.MENU)
        }
        return root
    }

    fun pause() {
        hardwareInputMonitor.stop()
        statePollJob?.cancel()
        statePollJob = null
        releaseOverlayInputs()
    }

    fun releaseOverlayInputs() {
        if (::overlayLayout.isInitialized) overlayLayout.releaseAllActiveControls()
        if (::overlayInputBridge.isInitialized) overlayInputBridge.releaseAll()
    }

    fun startOverlayStatePolling() {
        hardwareInputMonitor.start()
        statePollJob?.cancel()
        statePollJob = overlayScope.launch {
            while (isActive) {
                session.screenProbe?.poll()
                val inGameplay = gameSurface.syncTouchMode()
                if (inGameplay != overlayState.inGameplay) {
                    val refreshed = if (inGameplay) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                session.readHudOptions() to session.readActionKeyBindings()
                            }.getOrNull()
                        }
                    } else {
                        null
                    }
                    if (refreshed != null) {
                        actionKeyBindings = refreshed.second
                    }
                    val hud = refreshed?.first
                    updateOverlayState { current ->
                        current.copy(
                            inGameplay = inGameplay,
                            guiScale = hud?.guiScale ?: current.guiScale,
                            forceUnicodeFont = hud?.forceUnicodeFont ?: current.forceUnicodeFont,
                        )
                    }
                    if (inGameplay && !touchPassthrough && !gameplayOnboardingDone) {
                        showOnboardingStage(OnboardingStage.GAMEPLAY)
                    } else if (inGameplay) {
                        maybeShowBackTest()
                    }
                }
                delay(80L.milliseconds)
            }
        }
    }

    fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        reconcileSidePadding(latestInsets ?: window.decorView.rootWindowInsets, isInMultiWindowMode)
        if (isInMultiWindowMode) {
            gameSurface.layer.markInitialInsetsReady(paddingChanged = false)
        }
    }

    fun updateOverlayState(transform: (OverlayUiState) -> OverlayUiState) {
        val next = transform(overlayState)
        if (next != overlayState) {
            val guiChanged = next.guiScale != overlayState.guiScale ||
                next.forceUnicodeFont != overlayState.forceUnicodeFont
            overlayState = next
            syncMenuScrollStep(next)
            if (::overlayLayout.isInitialized) {
                overlayLayout.updateState(next)
                if (guiChanged) syncOverlayDisplayState()
            }
        }
    }

    private fun currentWindowSize(): Pair<Int, Int> {
        val vp = viewportView
        if (vp != null && vp.width > 0 && vp.height > 0) {
            return vp.width to vp.height
        }
        val bounds = activity.windowManager.currentWindowMetrics.bounds
        return bounds.width() to bounds.height()
    }

    private fun reconcileSidePadding(
        insets: WindowInsets?,
        isInMultiWindowMode: Boolean = activity.isInMultiWindowMode,
    ): Boolean {
        val [windowW, windowH] = currentWindowSize()
        val padding = ScreenEdges.resolveGameSidePaddingPx(
            setting = sidePaddingSetting,
            insets = insets,
            windowWidth = windowW,
            windowHeight = windowH,
            isInMultiWindowMode = isInMultiWindowMode,
        )
        val changed = padding != sidePaddingPx
        if (changed) {
            sidePaddingPx = padding
            viewportView?.setPadding(padding, 0, padding, 0)
            gameSurface.layer.setSurfaceOffset(padding, 0)
            updateOverlayState { it.copy(sidePaddingPx = padding) }
        }
        syncOverlayDisplayState(insets, isInMultiWindowMode)
        return changed
    }

    private fun currentDisplaySettings(): OverlayDisplaySettings = OverlayDisplaySettings(
        sidePaddingPx = (sidePaddingSetting as? SidePadding.Fixed)?.px,
        renderScale = currentRenderScale,
    )

    private fun buildDisplayConstraints(
        insets: WindowInsets?,
        isInMultiWindowMode: Boolean = activity.isInMultiWindowMode,
    ): OverlayDisplayConstraints {
        val [windowW, windowH] = currentWindowSize()
        val maxPad = ScreenEdges.maxGameSidePaddingPx(windowW, windowH)
        val autoPad = ScreenEdges.recommendedHorizontalInsetPx(insets).coerceIn(0, maxPad)
        return OverlayDisplayConstraints(
            autoSidePaddingPx = autoPad,
            maxSidePaddingPx = maxPad,
            guiScale = overlayState.guiScale,
            forceUnicodeFont = overlayState.forceUnicodeFont,
            windowWidthPx = windowW,
            windowHeightPx = windowH,
            multiWindowMode = isInMultiWindowMode,
        )
    }

    private fun syncOverlayDisplayState(
        insets: WindowInsets? = latestInsets ?: window.decorView.rootWindowInsets,
        isInMultiWindowMode: Boolean = activity.isInMultiWindowMode,
    ) {
        if (::overlayLayout.isInitialized) {
            overlayLayout.updateDisplayState(
                settings = currentDisplaySettings(),
                constraints = buildDisplayConstraints(insets, isInMultiWindowMode),
            )
        }
    }

    private fun syncMenuScrollStep(state: OverlayUiState) {
        val vp = state.viewport
        if (!vp.isValid) return
        gameSurface.pointer.setMenuGuiScale(
            HotbarGeometry.calculateGuiScale(
                vp.renderWidth, vp.renderHeight, state.guiScale, state.forceUnicodeFont,
            )
        )
    }

    private fun showOnboardingStage(stage: OnboardingStage) {
        overlayLayout.showOnboarding(stage) { dismissedStage ->
            overlayScope.launch {
                when (dismissedStage) {
                    OnboardingStage.MENU -> {
                        menuOnboardingDone = true
                        RuntimeGameSettings.updateData { it.copy(menuOnboardingDone = true) }
                    }

                    OnboardingStage.GAMEPLAY -> {
                        gameplayOnboardingDone = true
                        RuntimeGameSettings.updateData { it.copy(gameplayOnboardingDone = true) }
                        maybeShowBackTest()
                    }
                }
            }
        }
    }

    fun onEscapeFromBack() {
        overlayLayout.onEscapeFromBack()
    }

    private fun maybeShowBackTest() {
        val sdkInt = Build.VERSION.SDK_INT
        if (backTestShown || !GameBackPolicy.needsGuidedTest(sdkInt, backKeyMode)) return

        backTestShown = true
        overlayLayout.showBackTestBanner(
            usesCallback = GameBackPolicy.resolvePath(sdkInt, backKeyMode) == ActiveBackPath.CALLBACK,
            onModeChanged = { usesCallback ->
                applyBackPath(if (usesCallback) ActiveBackPath.CALLBACK else ActiveBackPath.LEGACY)
            },
            onSave = { usesCallback ->
                val path = if (usesCallback) ActiveBackPath.CALLBACK else ActiveBackPath.LEGACY
                val chosen = GameBackPolicy.toSetting(path)
                overlayScope.launch {
                    RuntimeGameSettings.updateData { it.copy(backKeyMode = chosen) }
                }
            },
        )
    }

    private fun OverlayTouchSettings.toTouchMouseConfig(): TouchMouseConfig = TouchMouseConfig(
        holdTimeoutMs = holdTimeoutMs.toLong(),
        lookSensitivity = lookSensitivity,
        menuScrollSpeed = menuScrollSpeed,
    )

    private fun MouseButton.toAndroidButtonMask(): Int = when (this) {
        MouseButton.LEFT -> MotionEvent.BUTTON_PRIMARY
        MouseButton.RIGHT -> MotionEvent.BUTTON_SECONDARY
        MouseButton.MIDDLE -> MotionEvent.BUTTON_TERTIARY
        MouseButton.X1 -> MotionEvent.BUTTON_BACK
        MouseButton.X2 -> MotionEvent.BUTTON_FORWARD
    }
}
