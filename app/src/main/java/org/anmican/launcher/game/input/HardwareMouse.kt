/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.input

/** Physical mouse events, shared by Android touch, generic and captured routes. */
internal class HardwareMouse(private val emit: (buttons: Int, action: Int, x: Float, y: Float, relative: Boolean) -> Unit) {
    private var buttons = 0
    private var relative = false
    private var x = 0f
    private var y = 0f

    fun update(state: Int, x: Float, y: Float, relative: Boolean, moving: Boolean) {
        // Position absolute clicks before dispatching their button transition.
        if (moving || (!relative && state != buttons)) emit(state, MOVE, x, y, relative)
        if (state != buttons) {
            val action = if (state and buttons.inv() != 0) DOWN else UP
            emit(state, action, if (relative) 0f else x, if (relative) 0f else y, relative)
        }
        buttons = state
        this.relative = relative
        this.x = x
        this.y = y
    }

    fun scroll(horizontal: Float, vertical: Float) = emit(0, SCROLL, horizontal, vertical, false)

    fun release() {
        if (buttons != 0) emit(0, UP, if (relative) 0f else x, if (relative) 0f else y, relative)
        buttons = 0
    }

    companion object {
        const val DOWN = 0
        const val UP = 1
        const val MOVE = 2
        const val SCROLL = 8
    }
}
