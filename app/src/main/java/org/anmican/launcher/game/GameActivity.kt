/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.sidePadding
import org.anmican.launcher.utils.SidePadding
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.Gravity
import android.view.MotionEvent
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.IntentCompat
import org.anmican.overlay.view.GameOverlayLayout
import kotlin.math.abs
import org.libsdl.app.AnmicanSurface
import org.libsdl.app.SDLActivity
import org.libsdl.app.SDLSurface
import org.libsdl.app.anmican.TouchMouseConfig
import java.io.IOException

/** SDL invokes main() on its game thread after the Surface is ready. */
class GameActivity : SDLActivity() {
    private val overlayScope = MainScope()
    private lateinit var session: GameSession
    private var overlay: GameOverlayBinding? = null
    private var textInputActive = false
    private lateinit var gameSurface: AnmicanSurface
    private var gameBackCallback: OnBackInvokedCallback? = null
    private var activeBackPath: ActiveBackPath = ActiveBackPath.CALLBACK
    private var backTestBanner: GameOverlayLayout.BackTestBannerHandle? = null
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        session = GameSession(this, launchRequest().gameSettings)
        super.onCreate(savedInstanceState)

        // 配置窗口
        applyImmersiveWindow()
    }

    override fun setContentView(view: View) {
        if (view !== mLayout) {
            super.setContentView(view)
            return
        }

        val host = FrameLayout(this)
        super.setContentView(host)
        overlayScope.launch {
            val runtimeSettings = try {
                RuntimeGameSettings.data.first()
            } catch (error: IOException) {
                Log.e("AnmicanLauncher/Game", "无法读取游戏内设置", error)
                RuntimeGameSettingsData()
            }
            applyBackPath(GameBackPolicy.resolvePath(Build.VERSION.SDK_INT, runtimeSettings.backKeyMode))
            val binding = GameOverlayBinding(
                this@GameActivity, session, gameSurface, overlayScope,
                onKeyDown = { onNativeKeyDown(it) },
                onKeyUp = { onNativeKeyUp(it) },
                showGameKeyboard = ::showGameKeyboard,
                showBackTestBanner = ::showBackTestBanner,
                isTextInputActive = { textInputActive },
            )
            overlay = binding
            host.addView(binding.attach(view, runtimeSettings))
            if (resumed) binding.startOverlayStatePolling()
        }
    }

    override fun onPause() {
        resumed = false
        overlay?.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        applyImmersiveWindow()
        overlay?.startOverlayStatePolling()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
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
        if (textInputActive) showTextInput(android.text.InputType.TYPE_CLASS_TEXT, 0, 0, 1, 1)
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
        ) { "缺少游戏启动请求" }

    override fun loadLibraries() {
        session.prepareLaunch(launchRequest())
        nativeSetenv("SDL_ORIENTATIONS", "LandscapeLeft LandscapeRight")
        nativeSetenv("SDL_ENABLE_SCREEN_KEYBOARD", if (session.gameSettings.autoShowKeyboard) "1" else "0")
    }

    override fun createSDLSurface(context: Context): SDLSurface =
        AnmicanSurface(
            context,
            TouchMouseConfig(),
            renderScale = session.gameSettings.effectiveRenderScale,
            awaitInitialInsets = session.gameSettings.sidePadding is SidePadding.Auto && !isInMultiWindowMode,
        ).also { gameSurface = it }

    override fun main() = session.run {
        val request = launchRequest()
        intent.removeExtra(EXTRA_REQUEST)
        session.buildLaunchPlan(request, gameSurface.renderSize)
    }

    override fun onDestroy() {
        overlay?.pause()
        overlayScope.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gameBackCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            gameBackCallback = null
        }
        try {
            super.onDestroy()
        } finally {
            session.close()
            if (::gameSurface.isInitialized) gameSurface.releaseGameLayer()
            // HotSpot and the driver hook cannot be restarted reliably in the same process.
            Process.killProcess(Process.myPid())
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

    private fun showBackTestBanner() {
        if (backTestBanner != null) return
        val overlayLayout = overlay?.overlayLayout ?: return
        val handle = overlayLayout.createBackTestBanner(
            onSwitchMode = {
                val next = if (activeBackPath == ActiveBackPath.CALLBACK) ActiveBackPath.LEGACY else ActiveBackPath.CALLBACK
                applyBackPath(next)
                updateBackTestBanner(triggered = false)
            },
            onSave = {
                val chosen = GameBackPolicy.toSetting(activeBackPath)
                overlayScope.launch {
                    RuntimeGameSettings.updateData { it.copy(backKeyMode = chosen) }
                }
                dismissBackTestBanner()
            },
            onDismiss = { dismissBackTestBanner() },
        )
        backTestBanner = handle
        updateBackTestBanner(triggered = false)
        val gap = (12 * resources.displayMetrics.density).toInt()
        val safeTop = overlayLayout.rootWindowInsets?.getInsetsIgnoringVisibility(
            WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars()
        )?.top ?: 0
        overlayLayout.addView(
            handle.root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                topMargin = gap + safeTop
            },
        )
    }

    private fun updateBackTestBanner(triggered: Boolean) {
        val handle = backTestBanner ?: return
        val modeName = if (activeBackPath == ActiveBackPath.CALLBACK) "新版回调" else "传统返回键"
        val switchLabel = if (activeBackPath == ActiveBackPath.CALLBACK) "改用传统返回键" else "改用新版回调"
        val title = if (triggered) "已收到返回触发（$modeName）" else "返回键映射测试（$modeName）"
        val message = if (triggered) {
            "如果游戏已弹出暂停菜单，说明当前模式可用，点保存即可。"
        } else {
            "请按系统返回键或手势：能打开暂停菜单就点保存；无反应则切换模式再试。"
        }
        handle.update(
            title = title,
            message = message,
            switchLabel = switchLabel,
            highlightSave = triggered,
        )
    }

    private fun dismissBackTestBanner() {
        val handle = backTestBanner ?: return
        backTestBanner = null
        handle.root.animate().alpha(0f).setDuration(160L).withEndAction {
            overlay?.overlayLayout?.removeView(handle.root)
        }.start()
    }

    private fun sendBackAsEscape() {
        if (isFinishing || isDestroyed) return
        val ime = WindowInsets.Type.ime()
        if (window.decorView.rootWindowInsets?.isVisible(ime) == true) {
            window.insetsController?.hide(ime)
            return
        }
        onNativeKeyDown(KeyEvent.KEYCODE_ESCAPE)
        onNativeKeyUp(KeyEvent.KEYCODE_ESCAPE)
        if (backTestBanner != null) {
            updateBackTestBanner(triggered = true)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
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
        if (mLayout == null) super.onBackPressed() else sendBackAsEscape()
    }

    companion object {
        private const val TEXT_INPUT_CHANGED = 0xA101
        private const val EXTRA_REQUEST = "org.anmican.launcher.GAME_REQUEST"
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

        internal fun start(context: Context, request: GameRequest) {
            val intent = Intent(context, GameActivity::class.java)
                .putExtra(EXTRA_REQUEST, request)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
