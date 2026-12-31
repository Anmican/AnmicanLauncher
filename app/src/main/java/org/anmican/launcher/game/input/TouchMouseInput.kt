/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.input

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** Adapts Android gesture timing and display units to the mouse gesture recognizer. */
internal class TouchMouseInput(
    private val view: View,
    private val relativeMode: () -> Boolean,
    emit: (Int, Int, Float, Float, Boolean) -> Unit,
) {
    private var touchConfig = TouchMouseConfig()
    val active: Boolean get() = touchMouse.hasActiveGesture || touchMouse.isFlinging

    private val density = view.resources.displayMetrics.density
    private val touchMouse = ViewConfiguration.get(view.context).let { config ->
        TouchMouse(
            slop = config.scaledTouchSlop.toFloat(),
            holdTimeout = touchConfig.holdTimeoutMs,
            scrollStep = HOTBAR_SCROLL_DP * density,
            // Normalize by density so the same physical swipe turns the same angle on any screen.
            lookScale = LOOK_COUNTS_PER_DP * touchConfig.lookSensitivity / density,
            flingMinVelocity = FLING_MIN_DP_PER_MS * density,
            flingMaxVelocity = maxOf(
                config.scaledMaximumFlingVelocity / 1000f,
                FLING_MIN_DP_PER_MS * density,
            ),
            emit = emit,
        )
    }
    private var menuGuiScale = 1
    private var displayScale = 1f

    init {
        updateMenuScrollStep()
    }
    private val touchTick = Runnable {
        val now = SystemClock.uptimeMillis()
        val relative = relativeMode()
        touchMouse.longPress(now, relative)
        touchMouse.fling(now, relative)
        scheduleTouchTick()
    }

    private fun scheduleTouchTick() {
        view.removeCallbacks(touchTick)
        val delay = when {
            touchMouse.isFlinging -> FRAME_MS
            // Also watch mouse-lock changes while a finger is held still.
            touchMouse.hasActiveGesture ->
                touchMouse.longPressDeadline?.let { it - SystemClock.uptimeMillis() } ?: 50L
            else -> return
        }
        view.postDelayed(touchTick, delay.coerceIn(1L, 50L))
    }

    fun updateMenuScrollStep(scale: Float = displayScale) {
        displayScale = scale
        touchMouse.menuScrollStep = (MENU_SCROLL_GUI_PX / touchConfig.menuScrollSpeed) * menuGuiScale * scale
    }

    /** Matches menu wheel notches to Minecraft list scrolling at the effective GUI scale. */
    fun setMenuGuiScale(scale: Int) {
        menuGuiScale = scale.coerceAtLeast(1)
        updateMenuScrollStep()
    }

    fun updateTouchConfig(config: TouchMouseConfig) {
        touchConfig = config
        touchMouse.holdTimeout = config.holdTimeoutMs
        touchMouse.lookScale = LOOK_COUNTS_PER_DP * config.lookSensitivity / density
        updateMenuScrollStep()
    }

    fun handle(event: MotionEvent) {
        val index = event.actionIndex
        val relative = relativeMode()
        touchMouse.event(
            event.actionMasked, event.getPointerId(index),
            (0 until event.pointerCount).map {
                TouchMouse.Finger(
                    event.getPointerId(it),
                    event.getX(it),
                    event.getY(it)
                )
            },
            event.eventTime, relative
        )
        scheduleTouchTick()
    }

    fun cancel() {
        view.removeCallbacks(touchTick)
        touchMouse.cancel()
    }

    private companion object {
        /** Relative mouse counts per dp at sensitivity 1.0 (scaled up for responsive mobile turning). */
        const val LOOK_COUNTS_PER_DP = 4.5f
        const val HOTBAR_SCROLL_DP = 48f
        /** Minecraft lists scroll itemHeight / 2 per notch; 16 GUI px sits between 25 and 36 px rows. */
        const val MENU_SCROLL_GUI_PX = 16f
        const val FLING_MIN_DP_PER_MS = 0.3f
        const val FRAME_MS = 16L
    }
}
