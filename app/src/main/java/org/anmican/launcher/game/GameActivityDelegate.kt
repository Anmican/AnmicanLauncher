/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toDrawable
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.ui.theme.DarkColorScheme
import org.anmican.launcher.ui.theme.LightColorScheme
import org.anmican.launcher.utils.SidePadding

internal class GameActivityDelegate(private val backend: GameActivity) {
    private val activity get() = backend.activity
    private val window get() = activity.window
    private val isFinishing get() = activity.isFinishing
    private val isDestroyed get() = activity.isDestroyed
    private val onBackInvokedDispatcher get() = activity.onBackInvokedDispatcher
    private val launchSessionId get() = request.sessionId
    lateinit var request: GameRequest
        private set
    lateinit var session: GameSession
        private set
    val awaitInitialInsets get() = session.gameSettings.sidePadding is SidePadding.Auto && !activity.isInMultiWindowMode
    private val activityScope = MainScope()
    private val audioDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var pauseAudio: Job? = null
    private var overlay: GameOverlayBinding? = null
    private var textInputActive = false
    private lateinit var gameSurface: GameSurface
    private var gameBackCallback: OnBackInvokedCallback? = null
    private var activeBackPath: ActiveBackPath = ActiveBackPath.CALLBACK
    private var resumed = false
    val aborted get() = !::session.isInitialized
    private var launchCurtain: GameCurtainHost? = null
    private var curtainBackCallback: OnBackInvokedCallback? = null
    private var gameContent: FrameLayout? = null
    val curtainBlocksInput get() = launchCurtain?.blocksInput == true

    // SDL may load libraries and attach content during super.onCreate.
    fun begin(savedInstanceState: Bundle?) {
        val intent = activity.intent
        if (savedInstanceState != null) return
        request = IntentCompat.getParcelableExtra(intent, EXTRA_REQUEST, GameRequest::class.java) ?: return
        startupTrace(launchSessionId, "GameActivity.onCreate")
        session = GameSession(activity, request)
        session.installCrashHandler(request.onlineSession?.accessToken)
        request.curtain?.let { appearance ->
            val colors = if (appearance.darkTheme) DarkColorScheme else LightColorScheme
            window.setBackgroundDrawable(colors.background.toArgb().toDrawable())
            launchCurtain = GameCurtainHost(
                context = activity,
                sessionId = launchSessionId,
                instanceId = request.instanceId,
                appearance = appearance,
                renderSurface = { if (::gameSurface.isInitialized) gameSurface.layer else null },
                onExit = ::cancelCurtainedLaunch,
                onHidden = { releaseCurtain(restoreInput = true) },
            )
        }
    }

    fun created() {
        if (aborted) return activity.finish()
        if (Build.VERSION.SDK_INT >= 34) activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
        activity.applyImmersiveWindow()
    }

    fun bind(surface: GameSurface) {
        gameSurface = surface
        if (curtainBlocksInput) {
            surface.setStartupInputBlocked(true)
            surface.layer.onFirstRenderSurfaceRequest = { launchCurtain?.onRenderSurfaceRequested(it) }
        }
    }

    fun attach(view: View, setContent: (View) -> Unit) {
        val host = FrameLayout(activity)
        val content = object : FrameLayout(activity) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                curtainBlocksInput || super.dispatchTouchEvent(event)

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
                curtainBlocksInput || super.dispatchGenericMotionEvent(event)
        }
        gameContent = content
        if (curtainBlocksInput) content.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        host.addView(content, FrameLayout.LayoutParams(-1, -1))
        launchCurtain?.attach(host)
        setContent(host)
        startupTrace(launchSessionId, "GameActivity content attached")
        if (curtainBlocksInput && Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback { cancelCurtainedLaunch() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            curtainBackCallback = callback
        }
        activityScope.launch {
            val runtimeSettings = try {
                RuntimeGameSettings.data.first()
            } catch (error: IOException) {
                Log.e("AnmicanLauncher/Game", "[game] Could not read game settings", error)
                RuntimeGameSettingsData()
            }
            val binding = GameOverlayBinding(
                activity, session, gameSurface, activityScope,
                onKeyDown = { backend.sendKey(it, true) },
                onKeyUp = { backend.sendKey(it, false) },
                showGameKeyboard = { if (textInputActive && !curtainBlocksInput) backend.showKeyboard() },
                applyBackPath = ::applyBackPath,
                isTextInputActive = { textInputActive },
                onExitGame = ::exitGameFromOverlay,
            )
            val overlayView = binding.attach(view, runtimeSettings)
            overlay = binding
            content.addView(overlayView, FrameLayout.LayoutParams(-1, -1))
            if (resumed) binding.startOverlayStatePolling()
        }
    }

    fun onStart() {
        if (pauseAudio != null) {
            pauseAudio?.cancel()
            pauseAudio = null
            activityScope.launch(audioDispatcher) { session.setAudioPaused(false) }
        }
        launchCurtain?.onStart()
    }

    fun onPause() {
        resumed = false
        launchCurtain?.onPause()
        overlay?.pause()
    }

    fun onResume() {
        if (aborted) return
        resumed = true
        if (curtainBlocksInput) startupTrace(launchSessionId, "GameActivity.onResume")
        activity.applyImmersiveWindow()
        if (curtainBlocksInput && ::gameSurface.isInitialized) gameSurface.setStartupInputBlocked(true)
        launchCurtain?.onResume()
        overlay?.startOverlayStatePolling()
    }

    fun onStop() {
        launchCurtain?.onStop()
        if (aborted || isFinishing || pauseAudio != null) return
        pauseAudio = activityScope.launch(audioDispatcher) {
            // OpenAL may still be starting when the user leaves during launch.
            repeat(10) {
                if (session.setAudioPaused(true)) return@launch
                delay(500)
            }
        }
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        if (curtainBlocksInput) startupTrace(launchSessionId, "GameActivity window focus=$hasFocus")
        if (hasFocus) {
            activity.applyImmersiveWindow()
        } else {
            overlay?.releaseOverlayInputs()
        }
    }

    fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        if (!isInMultiWindowMode) {
            activity.applyImmersiveWindow()
        }
        overlay?.onMultiWindowModeChanged(isInMultiWindowMode)
        window.decorView.requestApplyInsets()
    }

    fun updateTextInput(active: Boolean) {
        textInputActive = active
        val imeVisible = window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        overlay?.updateOverlayState { it.copy(textInputActive = textInputActive, imeVisible = imeVisible) }
    }

    fun destroy(onDestroy: () -> Unit) {
        overlay?.pause()
        activityScope.cancel()
        releaseCurtain(restoreInput = false)
        gameContent = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gameBackCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            gameBackCallback = null
        }
        try {
            onDestroy()
        } finally {
            if (::gameSurface.isInitialized) gameSurface.layer.releaseGameLayer()
            // HotSpot and the driver hook cannot be restarted reliably in the same process.
            Process.killProcess(Process.myPid())
        }
    }

    private fun cancelCurtainedLaunch() {
        if (!curtainBlocksInput || isFinishing || isDestroyed) return
        session.cancelStartup()
        launchCurtain?.onPause()
        startupTrace(launchSessionId, "startup cancelled by user")
        activity.finish()
        if (Build.VERSION.SDK_INT < 34) {
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(0, 0)
        }
    }

    private fun releaseCurtain(restoreInput: Boolean) {
        val curtain = launchCurtain ?: return
        launchCurtain = null
        curtain.dispose()
        if (Build.VERSION.SDK_INT >= 33) {
            curtainBackCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        curtainBackCallback = null
        gameContent?.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        if (::gameSurface.isInitialized) {
            gameSurface.layer.onFirstRenderSurfaceRequest = null
            if (restoreInput && !isFinishing && !isDestroyed) {
                gameSurface.setStartupInputBlocked(false)
                if (resumed) gameSurface.view.requestFocus()
            }
        }
    }

    private fun applyBackPath(path: ActiveBackPath) {
        activeBackPath = path
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (path == ActiveBackPath.CALLBACK) {
                if (gameBackCallback == null) {
                    val callback = OnBackInvokedCallback { sendBackAsEscape() }
                    onBackInvokedDispatcher.registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback,
                    )
                    gameBackCallback = callback
                }
            } else {
                gameBackCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
                gameBackCallback = null
            }
        }
    }

    private fun sendBackAsEscape() {
        if (isFinishing || isDestroyed) return
        if (curtainBlocksInput) {
            cancelCurtainedLaunch()
            return
        }
        val ime = WindowInsets.Type.ime()
        if (window.decorView.rootWindowInsets?.isVisible(ime) == true) {
            window.insetsController?.hide(ime)
            return
        }
        backend.sendKey(KeyEvent.KEYCODE_ESCAPE, true)
        backend.sendKey(KeyEvent.KEYCODE_ESCAPE, false)
        overlay?.onEscapeFromBack()
    }

    private fun exitGameFromOverlay() {
        if (isFinishing || isDestroyed) return
        overlay?.releaseOverlayInputs()
        session.cancelStartup()
        activity.finish()
    }

    fun interceptKey(event: KeyEvent): Boolean {
        if (curtainBlocksInput) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                cancelCurtainedLaunch()
            }
            return true
        }
        // Only intercept KEYCODE_BACK when the active policy selects the Legacy path.
        if (GameBackPolicy.shouldInterceptBackKey(
                activePath = activeBackPath,
                hasLayout = gameContent != null,
                keyCode = event.keyCode,
                backKeyCode = KeyEvent.KEYCODE_BACK,
                isMouseSource = event.isFromSource(InputDevice.SOURCE_MOUSE),
                isFallback = (event.flags and KeyEvent.FLAG_FALLBACK) != 0,
            )
        ) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> return true
                KeyEvent.ACTION_UP -> {
                    if (!event.isCanceled) sendBackAsEscape()
                    return true
                }
            }
        }
        return false
    }

    fun handleBack(): Boolean {
        if (gameContent == null && !curtainBlocksInput) return false
        sendBackAsEscape()
        return true
    }
}
