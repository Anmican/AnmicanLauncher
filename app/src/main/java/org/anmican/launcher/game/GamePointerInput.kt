/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.view.InputDevice
import android.view.MotionEvent
import org.anmican.launcher.game.input.HardwareMouse
import org.anmican.launcher.game.input.MouseInputCoordinator
import org.anmican.launcher.game.input.TouchMouseConfig
import org.anmican.launcher.game.input.TouchMouseInput

internal class GamePointerInput(
    private val surface: GameSurface,
    private val emit: (Int, Int, Float, Float, Boolean) -> Unit,
    private val cancelNativeTouch: () -> Unit = {},
) {
    private val view get() = surface.view
    private val layer get() = surface.layer
    private val isInRelativeMouseMode get() = surface.isInRelativeMouseMode

    @Volatile
    private var lastAbsoluteCursorX: Float = Float.NaN

    @Volatile
    private var lastAbsoluteCursorY: Float = Float.NaN
    private val mouseCoordinator = MouseInputCoordinator { buttons, action, x, y, relative ->
        val viewport = layer.currentViewport
        val mappedX = if (!relative && action != HardwareMouse.SCROLL && viewport != null) {
            viewport.viewToRenderX(x)
        } else {
            x
        }
        val mappedY = if (!relative && action != HardwareMouse.SCROLL && viewport != null) {
            viewport.viewToRenderY(y)
        } else {
            y
        }
        emit(buttons, action, mappedX, mappedY, relative)
        if (!relative && action != HardwareMouse.SCROLL) {
            val displayX = viewport?.renderToDisplayX(mappedX) ?: mappedX
            val displayY = viewport?.renderToDisplayY(mappedY) ?: mappedY
            lastAbsoluteCursorX = displayX
            lastAbsoluteCursorY = displayY
            onAbsoluteCursorChanged?.invoke(displayX, displayY)
        }
    }
    private val hardwareMouse = HardwareMouse { buttons, action, x, y, relative ->
        mouseCoordinator.emitFromSource(
            MouseInputCoordinator.Source.HARDWARE,
            buttons,
            action,
            x,
            y,
            relative
        )
    }
    private val touchMouse =
        TouchMouseInput(view, { isInRelativeMouseMode }) { buttons, action, x, y, relative ->
            mouseCoordinator.emitFromSource(
                MouseInputCoordinator.Source.TOUCH,
                buttons,
                action,
                x,
                y,
                relative
            )
        }

    fun updateMenuScrollStep(scale: Float) = touchMouse.updateMenuScrollStep(scale)

    fun setMenuGuiScale(scale: Int) = touchMouse.setMenuGuiScale(scale)

    fun updateTouchConfig(config: TouchMouseConfig) = touchMouse.updateTouchConfig(config)

    fun touch(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseTouch()
            return true
        }
        if (event.pointerCount == 0) return false
        val index = event.actionIndex
        val tool = event.getToolType(index)
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) ||
            (tool != MotionEvent.TOOL_TYPE_FINGER && tool != MotionEvent.TOOL_TYPE_UNKNOWN)
        ) {
            return false
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            onTouchActivity?.invoke()
            hardwareMouse.release()
            view.parent?.requestDisallowInterceptTouchEvent(true)
        }
        touchMouse.handle(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) view.parent?.requestDisallowInterceptTouchEvent(
            false
        )
        return true
    }

    fun handleHardwareMouse(
        event: MotionEvent,
        captured: Boolean,
        relative: Boolean = captured,
        x: Float = if (event.pointerCount > 0) event.x else 0f,
        y: Float = if (event.pointerCount > 0) event.y else 0f,
    ): Boolean {
        if (!captured && !event.isFromSource(InputDevice.SOURCE_MOUSE) &&
            !event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE) &&
            (event.pointerCount == 0 || event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE)
        ) return false
        if (event.pointerCount == 0 && event.actionMasked != MotionEvent.ACTION_CANCEL) return false
        if (touchMouse.active) releaseTouch()
        when (event.actionMasked) {
            MotionEvent.ACTION_SCROLL -> hardwareMouse.scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            )

            MotionEvent.ACTION_CANCEL -> hardwareMouse.release()
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE,
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                hardwareMouse.update(
                    event.buttonState,
                    x, y, relative,
                    moving = event.actionMasked == MotionEvent.ACTION_MOVE ||
                            event.actionMasked == MotionEvent.ACTION_HOVER_MOVE
                )
            }

            else -> return false
        }
        if (event.actionMasked != MotionEvent.ACTION_CANCEL) {
            onHardwareMouseActivity?.invoke()
        }
        return true
    }

    fun moveOverlayCursor(x: Float, y: Float) {
        if (isInRelativeMouseMode) return
        if (touchMouse.active) releaseTouch()
        val vp = layer.currentViewport
        val surfaceX = vp?.displayToViewX(x) ?: x
        val surfaceY = vp?.displayToViewY(y) ?: y
        mouseCoordinator.moveOverlayCursor(surfaceX, surfaceY)
    }

    fun setOverlayMouseButton(buttonMask: Int, pressed: Boolean) {
        mouseCoordinator.setOverlayButton(buttonMask, pressed, isInRelativeMouseMode)
    }

    fun releaseOverlayMouse() {
        mouseCoordinator.releaseOverlay(isInRelativeMouseMode)
    }

    fun releaseTouch() {
        cancelNativeTouch()
        touchMouse.cancel()
        view.parent?.requestDisallowInterceptTouchEvent(false)
    }

    fun releaseHardware() = hardwareMouse.release()

    fun release() {
        hardwareMouse.release()
        releaseOverlayMouse()
        releaseTouch()
    }

    var onAbsoluteCursorChanged: ((surfaceX: Float, surfaceY: Float) -> Unit)? = null
    var onHardwareMouseActivity: (() -> Unit)? = null
    var onTouchActivity: (() -> Unit)? = null

    fun lastAbsoluteCursor(): Pair<Float, Float>? =
        if (lastAbsoluteCursorX.isFinite() && lastAbsoluteCursorY.isFinite()) {
            lastAbsoluteCursorX to lastAbsoluteCursorY
        } else {
            null
        }
}
