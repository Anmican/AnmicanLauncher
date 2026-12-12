/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.graphics.Color
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.components.layout.ControlLayoutStorage
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.utils.ScreenEdges
import org.anmican.launcher.version.GameOptions
import org.anmican.overlay.input.MouseButton
import org.anmican.overlay.math.HotbarGeometry
import org.anmican.overlay.model.DefaultOverlayLayout
import org.anmican.overlay.model.OverlayTouchSettings
import org.anmican.overlay.model.OverlayUiState
import org.anmican.overlay.view.AssetDirectoryIconProvider
import org.anmican.overlay.view.DirectoryIconProvider
import org.anmican.overlay.view.GameOverlayLayout
import org.anmican.overlay.view.OnboardingStage
import org.libsdl.app.AnmicanSurface
import org.libsdl.app.anmican.TouchMouseConfig

internal class GameOverlayBinding(
    private val activity: GameActivity,
    private val session: GameSession,
    private val gameSurface: AnmicanSurface,
    private val overlayScope: kotlinx.coroutines.CoroutineScope,
    private val onKeyDown: (Int) -> Unit,
    private val onKeyUp: (Int) -> Unit,
    private val showGameKeyboard: () -> Unit,
    private val applyBackPath: (ActiveBackPath) -> Unit,
    private val isTextInputActive: () -> Boolean,
) {
    private val textInputActive get() = isTextInputActive()
    private val window get() = activity.window
    private val resources get() = activity.resources
    private var statePollJob: Job? = null
    private var backTestShown = false
    private var menuOnboardingDone = false
    private var gameplayOnboardingDone = false
    private var backKeyMode = BackKeyMode.Auto
    private lateinit var overlayLayout: GameOverlayLayout
    private lateinit var overlayInputBridge: SdlOverlayInputBridge
    private var actionKeyBindings = GameOptions.ActionKeyBindings()
    private var overlayState = OverlayUiState()
    private var sidePaddingPx = 0
    private var latestInsets: WindowInsets? = null
    private var viewportView: FrameLayout? = null

    fun attach(view: View, runtimeSettings: RuntimeGameSettingsData): View {
        backKeyMode = runtimeSettings.backKeyMode
        applyBackPath(GameBackPolicy.resolvePath(Build.VERSION.SDK_INT, backKeyMode))
        menuOnboardingDone = runtimeSettings.menuOnboardingDone
        gameplayOnboardingDone = runtimeSettings.gameplayOnboardingDone
        val touchSettings = OverlayTouchSettings(
            holdTimeoutMs = runtimeSettings.effectiveTouchHoldMs,
            lookSensitivity = runtimeSettings.effectiveTouchLookSensitivity,
            menuScrollSpeed = runtimeSettings.effectiveTouchMenuScrollSpeed,
        )
        gameSurface.updateTouchConfig(touchSettings.toTouchMouseConfig())
        val initialInsets = window.decorView.rootWindowInsets
        latestInsets = initialInsets
        val (initialW, initialH) = currentWindowSize()
        sidePaddingPx = ScreenEdges.resolveGameSidePaddingPx(
            setting = session.gameSettings.sidePadding,
            insets = initialInsets,
            windowWidth = initialW,
            windowHeight = initialH,
            isInMultiWindowMode = activity.isInMultiWindowMode,
        )
        gameSurface.setSurfaceOffset(sidePaddingPx, 0)
        val viewport = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            setPadding(sidePaddingPx, 0, sidePaddingPx, 0)
            addView(view)
            setOnApplyWindowInsetsListener { _, insets ->
                latestInsets = insets
                val changed = reconcileSidePadding(insets)
                gameSurface.markInitialInsetsReady(paddingChanged = changed)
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
        overlayState = OverlayUiState(
            inGameplay = gameSurface.isInRelativeMouseMode,
            textInputActive = textInputActive,
            imeVisible = window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true,
            sidePaddingPx = sidePaddingPx,
            guiScale = initialHud.guiScale,
            forceUnicodeFont = initialHud.forceUnicodeFont,
        )
        overlayInputBridge = SdlOverlayInputBridge(
            keyCoordinator = KeyInputCoordinator(
                onKeyDown = { keyCode -> onKeyDown(keyCode) },
                onKeyUp = { keyCode -> onKeyUp(keyCode) },
            ),
            mouseButtonHandler = { button, pressed ->
                gameSurface.setOverlayMouseButton(button.toAndroidButtonMask(), pressed)
            },
            mouseCursorMover = { x, y -> gameSurface.moveOverlayCursor(x, y) },
            textCommitter = { text -> gameSurface.commitOverlayText(text) },
            isTextInputActive = { textInputActive },
            isInGameplay = { overlayState.inGameplay },
            actionKeyBindingsProvider = { actionKeyBindings },
            coroutineScope = overlayScope,
            onKeyboardToggle = { imeCurrentlyVisible ->
                if (imeCurrentlyVisible) {
                    window.insetsController?.hide(WindowInsets.Type.ime())
                } else {
                    showGameKeyboard()
                }
            },
        )
        val resolvedLayout = ControlLayoutStorage.forContext(activity)
            .loadResolved(runtimeSettings.selectedControlLayoutId)
        val buttonIconProvider = if (resolvedLayout.directory != null) {
            DirectoryIconProvider(resolvedLayout.directory)
        } else {
            AssetDirectoryIconProvider(DefaultOverlayLayout.DEFAULT_ASSET_DIR)
        }
        overlayLayout = GameOverlayLayout(
            context = activity,
            layout = resolvedLayout.layout,
            inputSink = overlayInputBridge,
            buttonIconProvider = buttonIconProvider,
            initialTouchSettings = touchSettings,
        ).apply {
            updateState(overlayState)
            onTouchSettingsPreview = { touch ->
                gameSurface.updateTouchConfig(touch.toTouchMouseConfig())
            }
            onTouchSettingsCommit = { touch ->
                val clamped = touch.clamped()
                gameSurface.updateTouchConfig(clamped.toTouchMouseConfig())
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
            onCursorVisibilityChanged = { visible ->
                if (visible) {
                    gameSurface.onAbsoluteCursorChanged = { surfaceX, surfaceY ->
                        updateCursorPosition(surfaceX, surfaceY)
                    }
                    gameSurface.lastAbsoluteCursor()?.let { (x, y) ->
                        updateCursorPosition(x, y)
                    }
                } else {
                    gameSurface.onAbsoluteCursorChanged = null
                }
            }
            onTouchInteraction = {
                updateOverlayState { it.copy(mouseConnected = false, gamepadConnected = false) }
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
        gameSurface.onViewportChanged = { vp ->
            updateOverlayState {
                it.copy(viewport = vp.toOverlayViewport())
            }
        }
        gameSurface.onHardwareMouseActivity = {
            updateOverlayState { it.copy(mouseConnected = true) }
        }
        gameSurface.onTouchActivity = {
            updateOverlayState { it.copy(mouseConnected = false, gamepadConnected = false) }
        }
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
        if (!menuOnboardingDone) {
            showOnboardingStage(OnboardingStage.MENU)
        }
        return root
    }

    fun pause() {
        statePollJob?.cancel()
        statePollJob = null
        releaseOverlayInputs()
    }

    fun releaseOverlayInputs() {
        if (::overlayLayout.isInitialized) overlayLayout.releaseAllActiveControls()
        if (::overlayInputBridge.isInitialized) overlayInputBridge.releaseAll()
    }

    fun startOverlayStatePolling() {
        statePollJob?.cancel()
        statePollJob = overlayScope.launch {
            while (isActive) {
                val inGameplay = gameSurface.isInRelativeMouseMode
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
                    if (inGameplay && !gameplayOnboardingDone) {
                        showOnboardingStage(OnboardingStage.GAMEPLAY)
                    } else if (inGameplay) {
                        maybeShowBackTest()
                    }
                }
                delay(80L)
            }
        }
    }

    fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        reconcileSidePadding(latestInsets ?: window.decorView.rootWindowInsets, isInMultiWindowMode)
        if (isInMultiWindowMode) {
            gameSurface.markInitialInsetsReady(paddingChanged = false)
        }
    }

    fun updateOverlayState(transform: (OverlayUiState) -> OverlayUiState) {
        val next = transform(overlayState)
        if (next != overlayState) {
            overlayState = next
            syncMenuScrollStep(next)
            if (::overlayLayout.isInitialized) {
                overlayLayout.updateState(next)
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
        val (windowW, windowH) = currentWindowSize()
        val padding = ScreenEdges.resolveGameSidePaddingPx(
            setting = session.gameSettings.sidePadding,
            insets = insets,
            windowWidth = windowW,
            windowHeight = windowH,
            isInMultiWindowMode = isInMultiWindowMode,
        )
        if (padding == sidePaddingPx) return false
        sidePaddingPx = padding
        viewportView?.setPadding(padding, 0, padding, 0)
        gameSurface.setSurfaceOffset(padding, 0)
        updateOverlayState { it.copy(sidePaddingPx = padding) }
        return true
    }

    private fun syncMenuScrollStep(state: OverlayUiState) {
        val vp = state.viewport
        if (!vp.isValid) return
        gameSurface.setMenuGuiScale(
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
