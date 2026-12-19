/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlin.math.abs

data class OverlayViewport(
    val surfaceLeft: Int = 0,
    val surfaceTop: Int = 0,
    val surfaceWidth: Int = 0,
    val surfaceHeight: Int = 0,
    val displayLeft: Float = 0f,
    val displayTop: Float = 0f,
    val displayWidth: Float = 0f,
    val displayHeight: Float = 0f,
    val renderWidth: Int = 0,
    val renderHeight: Int = 0,
    val displayScale: Float = 1f,
) {
    val isValid: Boolean
        get() = displayWidth > 0f && displayHeight > 0f && renderWidth > 0 && renderHeight > 0 && displayScale > 0f

    fun hasSameDisplayRect(other: OverlayViewport): Boolean {
        if (isValid != other.isValid) return false
        if (!isValid) return true
        return abs(displayLeft - other.displayLeft) < 0.01f &&
            abs(displayTop - other.displayTop) < 0.01f &&
            abs(displayWidth - other.displayWidth) < 0.01f &&
            abs(displayHeight - other.displayHeight) < 0.01f
    }
}

data class OverlayUiState(
    val inGameplay: Boolean = false,
    val textInputActive: Boolean = false,
    val imeVisible: Boolean = false,
    val viewport: OverlayViewport = OverlayViewport(),
    val sidePaddingPx: Int = 0,
    val guiScale: Int = 0,
    val forceUnicodeFont: Boolean = false,
    val keyboardConnected: Boolean = false,
    val mouseConnected: Boolean = false,
    val gamepadConnected: Boolean = false,
)
