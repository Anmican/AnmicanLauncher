/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app.anmican

/** Each gesture belongs to one input path, even across inventory and HUD transitions. */
internal class TouchRouter(private val release: () -> Unit) {
    enum class Route { MOUSE, SDL, IGNORE }

    private var enabled = false
    private var direct = false
    private var waitingForDown = true

    fun setEnabled(enabled: Boolean, relative: Boolean) {
        this.enabled = enabled
        sync(relative)
    }

    fun sync(relative: Boolean) {
        val next = enabled && relative
        if (direct == next) return
        direct = next
        waitingForDown = true
        release()
    }

    fun route(relative: Boolean, down: Boolean): Route {
        sync(relative)
        if (down) waitingForDown = false
        return when {
            waitingForDown -> Route.IGNORE
            direct -> Route.SDL
            else -> Route.MOUSE
        }
    }
}
