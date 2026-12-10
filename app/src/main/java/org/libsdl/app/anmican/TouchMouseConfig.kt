/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app.anmican

/** Device-independent touch tuning; [org.libsdl.app.AnmicanSurface] converts it to pixels. */
data class TouchMouseConfig(
    /** Hold time for in-game mining (left) and menu right click. */
    val holdTimeoutMs: Long = 300L,
    /** Multiplier on in-game camera swipe sensitivity. */
    val lookSensitivity: Float = 1.0f,
    /** Multiplier on menu two-finger scroll speed. */
    val menuScrollSpeed: Float = 1.0f,
) {
    init {
        require(holdTimeoutMs > 0)
        require(lookSensitivity.isFinite() && lookSensitivity > 0f)
        require(menuScrollSpeed.isFinite() && menuScrollSpeed > 0f)
    }
}
