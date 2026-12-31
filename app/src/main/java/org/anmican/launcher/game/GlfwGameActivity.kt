/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import kotlin.concurrent.thread

internal class GlfwGameActivity : Activity(), GameActivity {
    private lateinit var surface: GlfwGameSurface
    private var started = false

    override val activity get() = this
    private val game = GameActivityDelegate(this)

    override fun onStart() {
        super.onStart()
        game.onStart()
        if (::surface.isInitialized) surface.runtime.setVisible(true)
    }

    override fun onResume() {
        super.onResume()
        game.onResume()
        if (::surface.isInitialized) surface.focus(hasWindowFocus())
    }

    override fun onPause() {
        if (::surface.isInitialized) surface.focus(false)
        game.onPause()
        super.onPause()
    }

    override fun onStop() {
        if (::surface.isInitialized) surface.runtime.setVisible(false)
        game.onStop()
        super.onStop()
    }

    override fun onDestroy() = game.destroy {
        if (::surface.isInitialized) surface.runtime.close()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        game.onWindowFocusChanged(hasFocus)
        if (::surface.isInitialized) surface.focus(hasFocus)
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
        super.onCreate(savedInstanceState)
        game.begin(savedInstanceState)
        game.created()
        if (game.aborted) return
        try {
            game.session.prepareLaunch(game.request)
        } catch (_: Exception) {
            // GameSession has recorded the launch failure.
            finish()
            return
        }
        surface = GlfwGameSurface(this, game.awaitInitialInsets, ::startGame) { active ->
            game.updateTextInput(active)
            if (active && game.session.gameSettings.autoShowKeyboard && !game.curtainBlocksInput) showKeyboard()
            if (!active) window.insetsController?.hide(WindowInsets.Type.ime())
        }
        game.bind(surface)
        game.attach(surface) { setContentView(it) }
    }

    private fun startGame() {
        if (started || isFinishing || isDestroyed) return
        started = true
        intent.removeExtra(EXTRA_REQUEST)
        val size = surface.layer.renderSize
        thread(name = "GLFW main") {
            try {
                game.session.run(game.request, size) { runtime, plan ->
                    surface.runtime.initialize(runtime.linkerNamespace.handle, plan.jvmArgs)
                }
            } finally {
                runOnUiThread { if (!isDestroyed && !isFinishing) finish() }
            }
        }
    }

    override fun sendKey(key: Int, down: Boolean) {
        surface.key(key, down)
    }

    override fun showKeyboard() {
        surface.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(surface, 0)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (game.interceptKey(event)) return true
        if (::surface.isInitialized && surface.dispatchGameKey(event)) return true
        return super.dispatchKeyEvent(event)
    }
}
