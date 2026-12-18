/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.ui.theme.DarkColorScheme
import org.anmican.launcher.ui.theme.LightColorScheme
import org.anmican.launcher.utils.SidePadding
import org.libsdl.app.AnmicanSurface
import org.libsdl.app.SDLActivity
import org.libsdl.app.SDLSurface
import org.libsdl.app.anmican.TouchMouseConfig

/** SDL invokes main() on its game thread after the Surface is ready. */
class GameActivity : SDLActivity() {
    private val overlayScope = MainScope()
    private lateinit var session: GameSession
    private var overlay: GameOverlayBinding? = null
    private var textInputActive = false
    private lateinit var gameSurface: AnmicanSurface
    private var gameBackCallback: OnBackInvokedCallback? = null
    private var activeBackPath: ActiveBackPath = ActiveBackPath.CALLBACK
    private var resumed = false
    private var aborted = false
    private var launchCurtain: GameCurtainHost? = null
    private var curtainBackCallback: OnBackInvokedCallback? = null
    private var gameContent: FrameLayout? = null
    private var launchSessionId = ""
    private val curtainBlocksInput get() = launchCurtain?.blocksInput == true

    override fun onCreate(savedInstanceState: Bundle?) {
        val request = IntentCompat.getParcelableExtra(intent, EXTRA_REQUEST, GameRequest::class.java)
        if (intent.action == ACTION_RESUME || savedInstanceState != null || request == null) {
            aborted = true
            super.onCreate(savedInstanceState)
            finish()
            return
        }
        launchSessionId = request.sessionId
        startupTrace(launchSessionId, "GameActivity.onCreate")
        session = GameSession(this, request.gameSettings, launchSessionId)
        session.installCrashHandler(request.onlineSession?.accessToken)
        request.curtain?.let { appearance ->
            val colors = if (appearance.darkTheme) DarkColorScheme else LightColorScheme
            window.setBackgroundDrawable(ColorDrawable(colors.background.toArgb()))
            launchCurtain = GameCurtainHost(
                context = this,
                sessionId = launchSessionId,
                instanceId = request.instanceId,
                appearance = appearance,
                renderSurface = { if (::gameSurface.isInitialized) gameSurface else null },
                onExit = ::cancelCurtainedLaunch,
                onHidden = { releaseCurtain(restoreInput = true) },
            )
        }
        super.onCreate(savedInstanceState)
        startupTrace(launchSessionId, "GameActivity.onCreate SDL complete")

        // 配置窗口
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        }
        applyImmersiveWindow()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_RESUME && !aborted) {
            applyImmersiveWindow()
        }
    }

    override fun setContentView(view: View) {
        if (aborted) return
        if (view !== mLayout) {
            super.setContentView(view)
            return
        }

        val host = FrameLayout(this)
        val content = object : FrameLayout(this) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                curtainBlocksInput || super.dispatchTouchEvent(event)

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
                curtainBlocksInput || super.dispatchGenericMotionEvent(event)
        }
        gameContent = content
        if (curtainBlocksInput) content.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        host.addView(content, FrameLayout.LayoutParams(-1, -1))
        launchCurtain?.attach(host)
        super.setContentView(host)
        startupTrace(launchSessionId, "GameActivity content attached")
        if (curtainBlocksInput && Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback { cancelCurtainedLaunch() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            curtainBackCallback = callback
        }
        overlayScope.launch {
            val runtimeSettings = try {
                RuntimeGameSettings.data.first()
            } catch (error: IOException) {
                Log.e("AnmicanLauncher/Game", getString(R.string.cannot_read_game_settings), error)
                RuntimeGameSettingsData()
            }
            val binding = GameOverlayBinding(
                this@GameActivity, session, gameSurface, overlayScope,
                onKeyDown = { onNativeKeyDown(it) },
                onKeyUp = { onNativeKeyUp(it) },
                showGameKeyboard = ::showGameKeyboard,
                applyBackPath = ::applyBackPath,
                isTextInputActive = { textInputActive },
            )
            val overlayView = binding.attach(view, runtimeSettings)
            overlay = binding
            content.addView(overlayView, FrameLayout.LayoutParams(-1, -1))
            if (resumed) binding.startOverlayStatePolling()
        }
    }

    override fun onStart() {
        super.onStart()
        launchCurtain?.onStart()
    }

    override fun onPause() {
        if (aborted) {
            super.onPause()
            return
        }
        resumed = false
        launchCurtain?.onPause()
        overlay?.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (aborted) return
        resumed = true
        if (curtainBlocksInput) startupTrace(launchSessionId, "GameActivity.onResume")
        applyImmersiveWindow()
        if (curtainBlocksInput && ::gameSurface.isInitialized) gameSurface.setStartupInputBlocked(true)
        launchCurtain?.onResume()
        overlay?.startOverlayStatePolling()
    }

    override fun onStop() {
        launchCurtain?.onStop()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (curtainBlocksInput) startupTrace(launchSessionId, "GameActivity window focus=$hasFocus")
        if (hasFocus) {
            applyImmersiveWindow()
        } else {
            overlay?.releaseOverlayInputs()
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (!isInMultiWindowMode) {
            applyImmersiveWindow()
        }
        overlay?.onMultiWindowModeChanged(isInMultiWindowMode)
        window.decorView.requestApplyInsets()
    }

    private fun applyImmersiveWindow() {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        WindowCompat.enableEdgeToEdge(window)
        if (!isInMultiWindowMode) {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    private fun showGameKeyboard() {
        if (!curtainBlocksInput && textInputActive) showTextInput(android.text.InputType.TYPE_CLASS_TEXT, 0, 0, 1, 1)
    }

    override fun onUnhandledMessage(command: Int, data: Any?): Boolean {
        if (command != TEXT_INPUT_CHANGED) return super.onUnhandledMessage(command, data)
        textInputActive = data == 1
        val imeVisible = window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        overlay?.updateOverlayState { it.copy(textInputActive = textInputActive, imeVisible = imeVisible) }
        if (!textInputActive && !session.gameSettings.autoShowKeyboard) sendCommand(COMMAND_TEXTEDIT_HIDE, null)
        return true
    }

    private fun launchRequest() = requireNotNull(
            IntentCompat.getParcelableExtra(intent, EXTRA_REQUEST, GameRequest::class.java)
        ) { getString(R.string.missing_game_launch_request) }

    override fun loadLibraries() {
        if (aborted) return
        startupTrace(launchSessionId, "loadLibraries started")
        try {
            session.prepareLaunch(launchRequest())
            nativeSetenv("SDL_ORIENTATIONS", "LandscapeLeft LandscapeRight")
            nativeSetenv("SDL_ENABLE_SCREEN_KEYBOARD", if (session.gameSettings.autoShowKeyboard) "1" else "0")
        } finally {
            startupTrace(launchSessionId, "loadLibraries finished")
        }
    }

    override fun createSDLSurface(context: Context): SDLSurface =
        AnmicanSurface(
            context,
            TouchMouseConfig(),
            renderScale = session.gameSettings.effectiveRenderScale,
            awaitInitialInsets = session.gameSettings.sidePadding is SidePadding.Auto && !isInMultiWindowMode,
        ).also { surface ->
            gameSurface = surface
            if (curtainBlocksInput) {
                surface.setStartupInputBlocked(true)
                surface.onFirstRenderSurfaceRequest = { launchCurtain?.onRenderSurfaceRequested(it) }
            }
        }

    override fun main() = session.run {
        val request = launchRequest()
        intent.removeExtra(EXTRA_REQUEST)
        session.buildLaunchPlan(request, gameSurface.renderSize)
    }

    override fun onDestroy() {
        if (aborted) {
            try {
                super.onDestroy()
            } finally {
                Process.killProcess(Process.myPid())
            }
            return
        }
        overlay?.pause()
        overlayScope.cancel()
        releaseCurtain(restoreInput = false)
        gameContent = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gameBackCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            gameBackCallback = null
        }
        try {
            super.onDestroy()
        } finally {
            if (::gameSurface.isInitialized) gameSurface.releaseGameLayer()
            // HotSpot and the driver hook cannot be restarted reliably in the same process.
            Process.killProcess(Process.myPid())
        }
    }

    private fun cancelCurtainedLaunch() {
        if (!curtainBlocksInput || isFinishing || isDestroyed) return
        session.cancelStartup()
        launchCurtain?.onPause()
        startupTrace(launchSessionId, "startup cancelled by user")
        finish()
        if (Build.VERSION.SDK_INT < 34) {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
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
            gameSurface.onFirstRenderSurfaceRequest = null
            if (restoreInput && !isFinishing && !isDestroyed && resumed) {
                gameSurface.setStartupInputBlocked(false)
                gameSurface.requestFocus()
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
        onNativeKeyDown(KeyEvent.KEYCODE_ESCAPE)
        onNativeKeyUp(KeyEvent.KEYCODE_ESCAPE)
        overlay?.onEscapeFromBack()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (curtainBlocksInput) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                cancelCurtainedLaunch()
            }
            return true
        }
        if ((event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)) &&
            event.keyCode != KeyEvent.KEYCODE_BACK
        ) {
            overlay?.updateOverlayState { it.copy(gamepadConnected = true) }
        }
        // Only intercept KEYCODE_BACK when the active policy selects the Legacy path.
        if (GameBackPolicy.shouldInterceptBackKey(
                activePath = activeBackPath,
                hasLayout = mLayout != null,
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
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (curtainBlocksInput) return true
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.isFromSource(InputDevice.SOURCE_GAMEPAD)) {
            val activeAxis = GAMEPAD_DETECTION_AXES.any { axis ->
                abs(event.getAxisValue(axis)) > 0.25f
            }
            if (activeAxis) {
                overlay?.updateOverlayState { it.copy(gamepadConnected = true) }
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (curtainBlocksInput) {
            cancelCurtainedLaunch()
            return
        }
        if (mLayout == null) super.onBackPressed() else sendBackAsEscape()
    }

    companion object {
        private const val TEXT_INPUT_CHANGED = 0xA101
        private const val EXTRA_REQUEST = "org.anmican.launcher.GAME_REQUEST"
        private const val ACTION_RESUME = "org.anmican.launcher.action.RESUME_GAME"
        private val GAMEPAD_DETECTION_AXES = intArrayOf(
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_HAT_X,
            MotionEvent.AXIS_HAT_Y,
            MotionEvent.AXIS_LTRIGGER,
            MotionEvent.AXIS_RTRIGGER,
        )

        internal fun start(activity: Activity, request: GameRequest) {
            val intent = Intent(activity, GameActivity::class.java)
                .putExtra(EXTRA_REQUEST, request)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startupTrace(request.sessionId, "launcher startActivity")
            activity.startActivity(intent)
        }

        internal fun resumeRunning(context: Context) {
            val intent = Intent(context, GameActivity::class.java)
                .setAction(ACTION_RESUME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            context.startActivity(intent)
        }
    }
}
