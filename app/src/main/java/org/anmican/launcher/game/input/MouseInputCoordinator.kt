/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.input

/**
 * Coordinates mouse state across three independent sources (hardware mouse, touch gestures,
 * and overlay virtual buttons) by merging per-source button bitmasks rather than mutating a single
 * shared mask or refcount.
 */
internal class MouseInputCoordinator(
    private val emit: (buttons: Int, action: Int, x: Float, y: Float, relative: Boolean) -> Unit,
) {
    enum class Source {
        HARDWARE,
        TOUCH,
        OVERLAY,
    }

    private var hardwareMask = 0
    private var touchMask = 0
    private var overlayMask = 0
    private var lastSentMask = 0
    private var lastX = 0f
    private var lastY = 0f
    private var lastRelative = false

    @Synchronized
    fun emitFromSource(
        source: Source,
        buttons: Int,
        action: Int,
        x: Float,
        y: Float,
        relative: Boolean,
    ) {
        if (action == HardwareMouse.SCROLL) {
            emit(0, HardwareMouse.SCROLL, x, y, false)
            return
        }
        if (action == HardwareMouse.MOVE) {
            lastX = x
            lastY = y
            lastRelative = relative
            emit(effectiveMask(), HardwareMouse.MOVE, x, y, relative)
            return
        }
        if (action == HardwareMouse.DOWN || action == HardwareMouse.UP) {
            when (source) {
                Source.HARDWARE -> hardwareMask = buttons
                Source.TOUCH -> touchMask = buttons
                Source.OVERLAY -> overlayMask = buttons
            }
            if (!relative) {
                lastX = x
                lastY = y
            }
            lastRelative = relative
            syncButtons(x, y, relative)
        }
    }

    @Synchronized
    fun moveOverlayCursor(x: Float, y: Float) {
        lastX = x
        lastY = y
        lastRelative = false
        emit(effectiveMask(), HardwareMouse.MOVE, x, y, false)
    }

    @Synchronized
    fun setOverlayButton(buttonMask: Int, pressed: Boolean, relative: Boolean) {
        val nextOverlay = if (pressed) overlayMask or buttonMask else overlayMask and buttonMask.inv()
        if (nextOverlay == overlayMask) return
        overlayMask = nextOverlay
        lastRelative = relative
        val x = if (relative) 0f else lastX
        val y = if (relative) 0f else lastY
        syncButtons(x, y, relative)
    }

    @Synchronized
    fun releaseOverlay(relative: Boolean) {
        if (overlayMask == 0) return
        overlayMask = 0
        lastRelative = relative
        val x = if (relative) 0f else lastX
        val y = if (relative) 0f else lastY
        syncButtons(x, y, relative)
    }

    @Synchronized
    fun releaseAll(relative: Boolean) {
        hardwareMask = 0
        touchMask = 0
        overlayMask = 0
        val x = if (relative) 0f else lastX
        val y = if (relative) 0f else lastY
        if (lastSentMask != 0) {
            emit(0, HardwareMouse.UP, x, y, relative)
            lastSentMask = 0
        }
    }

    private fun effectiveMask(): Int = hardwareMask or touchMask or overlayMask

    private fun syncButtons(x: Float, y: Float, relative: Boolean) {
        val next = effectiveMask()
        if (next == lastSentMask) return
        val removed = lastSentMask and next.inv()
        val added = next and lastSentMask.inv()
        if (removed != 0 && added != 0) {
            emit(lastSentMask and removed.inv(), HardwareMouse.UP, x, y, relative)
            emit(next, HardwareMouse.DOWN, x, y, relative)
        } else if (added != 0) {
            emit(next, HardwareMouse.DOWN, x, y, relative)
        } else {
            emit(next, HardwareMouse.UP, x, y, relative)
        }
        lastSentMask = next
    }
}
