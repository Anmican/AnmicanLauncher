/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import org.anmican.launcher.R
import org.anmican.vulkan.VulkanDriver
import org.libsdl.app.SDLActivity
import org.libsdl.app.SDLSurface
import org.libsdl.app.SdlGameSurface

internal class SdlGameActivity : SDLActivity(), GameActivity {
    override val activity get() = this
    private val game = GameActivityDelegate(this)

    override fun onStart() {
        super.onStart()
        game.onStart()
    }

    override fun onResume() {
        super.onResume()
        game.onResume()
    }

    override fun onPause() {
        game.onPause()
        super.onPause()
    }

    override fun onStop() {
        game.onStop()
        super.onStop()
    }

    override fun onDestroy() = game.destroy { super.onDestroy() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        game.onWindowFocusChanged(hasFocus)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        game.onMultiWindowModeChanged(isInMultiWindowMode)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent) =
        game.curtainBlocksInput || super.dispatchGenericMotionEvent(event)

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (!game.handleBack()) super.onBackPressed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        game.begin(savedInstanceState)
        super.onCreate(savedInstanceState)
        game.created()
    }

    override fun setContentView(view: View) {
        if (game.aborted) return
        if (view === mLayout) game.attach(view) { super.setContentView(it) }
        else super.setContentView(view)
    }

    override fun dispatchKeyEvent(event: KeyEvent) = game.interceptKey(event) || super.dispatchKeyEvent(event)

    override fun sendKey(key: Int, down: Boolean) {
        if (down) onNativeKeyDown(key) else onNativeKeyUp(key)
    }

    override fun showKeyboard() {
        showTextInput(android.text.InputType.TYPE_CLASS_TEXT, 0, 0, 1, 1)
    }

    override fun onUnhandledMessage(command: Int, data: Any?): Boolean {
        if (command != TEXT_INPUT_CHANGED || game.aborted) return super.onUnhandledMessage(command, data)
        game.updateTextInput(data == 1)
        if (data != 1 && !game.session.gameSettings.autoShowKeyboard) sendCommand(COMMAND_TEXTEDIT_HIDE, null)
        return true
    }

    override fun loadLibraries() {
        if (game.aborted) return
        val request = game.request
        startupTrace(request.sessionId, "loadLibraries started")
        try {
            game.session.prepareLaunch(request) { it.initializeSdl(this) }
            nativeSetenv("SDL_ANDROID_BLOCK_ON_PAUSE", "1")
            nativeSetenv("SDL_ORIENTATIONS", "LandscapeLeft LandscapeRight")
            nativeSetenv("SDL_ENABLE_SCREEN_KEYBOARD", if (request.gameSettings.autoShowKeyboard) "1" else "0")
            nativeSetenv("SDL_TOUCH_MOUSE_EVENTS", "0")
            nativeSetenv("SDL_MOUSE_TOUCH_EVENTS", "0")
        } finally {
            startupTrace(request.sessionId, "loadLibraries finished")
        }
    }

    private lateinit var surface: SdlGameSurface

    override fun createSDLSurface(context: Context): SDLSurface =
        SdlGameSurface(context, game.awaitInitialInsets).also {
            surface = it
            game.bind(it)
        }

    override fun main() {
        intent.removeExtra(EXTRA_REQUEST)
        val request = game.request
        val driver = request.components.vulkanDriverPath?.let { VulkanDriver.Custom(it) } ?: VulkanDriver.System
        game.session.run(request, surface.layer.renderSize) { runtime, _ ->
            try {
                runtime.installVulkanDriver(this, driver)
            } catch (error: Exception) {
                val name = request.components.vulkanDriverPath ?: getString(R.string.system)
                throw IllegalStateException(getString(R.string.driver_binding_failed, name), error)
            }
        }
    }

    private companion object {
        const val TEXT_INPUT_CHANGED = 0xA101
    }
}
