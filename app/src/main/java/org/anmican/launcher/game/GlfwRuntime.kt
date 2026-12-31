/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.view.Surface
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.anmican.launcher.game.launch.JvmArguments

/** One runtime per game process. UI callbacks may arrive before the game thread loads GLFW. */
internal class GlfwRuntime {
    private val lock = ReentrantLock()
    private var visible = false
    private var attached = false
    private var closed = false
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var hz = 0
    @Volatile private var ready = false

    fun initialize(namespace: Long, args: List<String>) {
        fun library(module: String) = JvmArguments.property(args, "org.lwjgl.$module.libname")?.takeIf { it.isNotBlank() }
        nativeLoad(namespace, requireNotNull(library("glfw")), library("egl"), library("opengl"))
        lock.withLock {
            check(!closed)
            nativePaused(!visible || !attached)
            nativeSurface(checkNotNull(surface), width, height, hz)
            ready = true
        }
    }

    fun setVisible(value: Boolean) = lock.withLock {
        visible = value
        if (ready) nativePaused(!visible || !attached)
    }

    fun hideSurface() = lock.withLock {
        // Only the parent disappeared. The child layer still owns the game window.
        attached = false
        if (ready) nativePaused(true)
    }

    fun close() = lock.withLock {
        closed = true
        if (ready) {
            post(CLOSE)
            nativeSurface(null, 0, 0, 0)
            ready = false
        }
        surface = null
    }

    fun attach(next: Surface, w: Int, h: Int, refresh: Int) = lock.withLock {
        if (closed) return@withLock
        attached = true
        surface = next
        width = w
        height = h
        hz = refresh
        if (ready) {
            nativeSurface(next, w, h, refresh)
            nativePaused(!visible)
        }
    }

    fun state() = if (ready) nativeState() else 0
    fun post(type: Int, a: Int = 0, b: Int = 0, c: Int = 0, mods: Int = 0, x: Double = 0.0, y: Double = 0.0) =
        ready && nativeEvent(type, a, b, c, mods, x, y)

    fun compose(text: CharSequence, caret: Int) {
        if (ready) nativePreedit(text.codePoints().toArray(), caret)
    }

    private external fun nativeLoad(namespace: Long, path: String, egl: String?, gl: String?)
    private external fun nativePaused(paused: Boolean)
    private external fun nativeSurface(surface: Surface?, width: Int, height: Int, hz: Int)
    private external fun nativeState(): Int
    private external fun nativeEvent(type: Int, a: Int, b: Int, c: Int, mods: Int, x: Double, y: Double): Boolean
    private external fun nativePreedit(text: IntArray, caret: Int)

    companion object {
        const val KEY = 1
        const val CHAR = 2
        const val BUTTON = 3
        const val CURSOR = 4
        const val SCROLL = 5
        const val FOCUS = 6
        private const val CLOSE = 7
    }
}
