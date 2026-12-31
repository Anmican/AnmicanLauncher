/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.anmican.launcher.game.launch.GameRequest
import org.anmican.launcher.version.metadata.WindowBackend

internal const val EXTRA_REQUEST = "org.anmican.launcher.GAME_REQUEST"

internal interface GameActivity {
    val activity: Activity
    fun sendKey(key: Int, down: Boolean)
    fun showKeyboard()

    companion object {
        private fun target(backend: WindowBackend) = when (backend) {
            WindowBackend.SDL -> SdlGameActivity::class.java
            WindowBackend.GLFW -> GlfwGameActivity::class.java
        }

        // Only the launcher process reads and writes this. Keep the route across launcher recreation.
        private fun route(context: Context) = context.getSharedPreferences("game_route", Context.MODE_PRIVATE)

        fun start(activity: Activity, request: GameRequest) {
            val intent = Intent(activity, target(request.backend))
                .putExtra(EXTRA_REQUEST, request)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startupTrace(request.sessionId, "launcher startActivity")
            activity.startActivity(intent)
            route(activity).edit().putString("backend", request.backend.name).apply()
        }

        fun resumeRunning(context: Context) {
            val name = route(context).getString("backend", null)
            val backend = WindowBackend.entries.firstOrNull { it.name == name } ?: WindowBackend.SDL
            context.startActivity(Intent(context, target(backend))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
}

internal fun Activity.applyImmersiveWindow() {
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
