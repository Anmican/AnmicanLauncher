/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import android.os.Build
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import kotlin.math.roundToInt
import org.anmican.launcher.game.input.HardwareMouse

internal class GlfwGameSurface(
    context: Context,
    awaitInitialInsets: Boolean,
    private val startGame: () -> Unit,
    private val textInput: (Boolean) -> Unit,
) : SurfaceView(context), GameSurface, SurfaceHolder.Callback {
    override val view get() = this
    val runtime = GlfwRuntime()
    override val layer = GameRenderLayer(this, awaitInitialInsets, {}, ::bufferChanged)
    override val pointer = GamePointerInput(this, ::mouse)
    override var isInRelativeMouseMode = false
        private set
    private var blocked = false
    private var textActive = false
    private var cursorX = 0.0
    private var cursorY = 0.0
    private var buttons = 0
    private var mods = 0

    init {
        if (Build.VERSION.SDK_INT >= 34) setSurfaceLifecycle(SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        isFocusableInTouchMode = true
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = layer.surfaceCreated(holder)
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        layer.surfaceChanged(holder, format, width, height)

    private fun bufferChanged(holder: SurfaceHolder, format: Int, viewport: ViewportTransform) {
        pointer.updateMenuScrollStep(viewport.displayScale)
        runtime.attach(layer.requireSurface(), viewport.renderWidth, viewport.renderHeight,
            display?.refreshRate?.roundToInt() ?: 60)
        startGame()
        if (hasWindowFocus()) focus(true)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        focus(false)
        runtime.hideSurface()
        layer.surfaceDestroyed(holder)
    }

    fun focus(focused: Boolean) {
        if (!focused) {
            pointer.release()
            mods = 0
            if (hasPointerCapture()) releasePointerCapture()
        }
        runtime.post(GlfwRuntime.FOCUS, if (focused) 1 else 0)
    }

    override fun setStartupInputBlocked(blocked: Boolean) {
        this.blocked = blocked
        if (blocked) pointer.release()
    }

    override fun syncTouchMode(): Boolean {
        val state = runtime.state()
        isInRelativeMouseMode = state and 1 != 0
        val active = state and 2 != 0
        if (active != textActive) {
            textActive = active
            textInput(active)
        }
        if (hasPointerCapture() && !isInRelativeMouseMode) releasePointerCapture()
        return isInRelativeMouseMode
    }

    override fun onTouchEvent(event: MotionEvent) =
        blocked || pointer.handleHardwareMouse(event, false) || pointer.touch(event)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (blocked) return true
        if (isInRelativeMouseMode && hasWindowFocus() && event.isFromSource(InputDevice.SOURCE_MOUSE) &&
            !hasPointerCapture()) requestPointerCapture()
        return pointer.handleHardwareMouse(event, false) || super.onGenericMotionEvent(event)
    }

    override fun onCapturedPointerEvent(event: MotionEvent) = blocked || pointer.handleHardwareMouse(event, true)

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        if (!hasCapture) pointer.releaseHardware()
    }

    private fun mouse(mask: Int, action: Int, x: Float, y: Float, relative: Boolean) {
        when (action) {
            HardwareMouse.SCROLL -> runtime.post(GlfwRuntime.SCROLL, x = x.toDouble(), y = y.toDouble())
            HardwareMouse.MOVE -> {
                cursorX = if (relative) cursorX + x else x.toDouble()
                cursorY = if (relative) cursorY + y else y.toDouble()
                runtime.post(GlfwRuntime.CURSOR, x = cursorX, y = cursorY)
            }
            else -> {
                for (index in 0..4) {
                    val bit = 1 shl index
                    if ((mask xor buttons) and bit == 0) continue
                    val down = mask and bit != 0
                    if (runtime.post(GlfwRuntime.BUTTON, index, if (down) 1 else 0, mods = mods))
                        buttons = buttons xor bit
                }
            }
        }
    }

    fun key(code: Int, down: Boolean, scan: Int = 0): Boolean {
        val key = glfwKey(code) ?: return false
        val modifier = when (key) {
            340, 344 -> 1
            341, 345 -> 2
            342, 346 -> 4
            343, 347 -> 8
            else -> 0
        }
        mods = if (down) mods or modifier else mods and modifier.inv()
        return runtime.post(GlfwRuntime.KEY, key, scan, if (down) 1 else 0, mods)
    }

    fun dispatchGameKey(event: KeyEvent): Boolean {
        if (blocked) return true
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        val handled = key(event.keyCode, down, event.scanCode)
        val codepoint = event.unicodeChar
        if (down && codepoint in 32..0x10ffff && !event.isCtrlPressed && !event.isAltPressed) {
            return runtime.post(GlfwRuntime.CHAR, codepoint, mods = mods) || handled
        }
        return handled
    }

    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
                if (blocked) return false
                finishComposingText()
                text.codePoints().forEach { runtime.post(GlfwRuntime.CHAR, it) }
                return true
            }

            override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
                if (blocked) return false
                runtime.compose(text, Character.codePointCount(text, 0, text.length))
                return true
            }

            override fun finishComposingText(): Boolean {
                runtime.compose("", 0)
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (blocked) return false
                repeat(beforeLength.coerceIn(0, 256)) {
                    key(KeyEvent.KEYCODE_DEL, true)
                    key(KeyEvent.KEYCODE_DEL, false)
                }
                return beforeLength > 0
            }
        }
    }
}
