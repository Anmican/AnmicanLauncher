/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlin.math.roundToInt

/**
 * Selectable control pack entry displayed inside the in-game quick settings sidebar.
 */
data class OverlayControlLayoutOption(
    val id: String,
    val displayName: String,
    val builtIn: Boolean = false,
)

/**
 * Live control presentation settings owned by the overlay settings panel and persisted by the host.
 */
data class OverlayControlSettings(
    val opacity: Float = DEFAULT_OPACITY,
) {
    fun clamped(): OverlayControlSettings = OverlayControlSettings(
        opacity = clampOpacity(opacity),
    )

    fun opacityStepIndex(): Int {
        val clamped = clampOpacity(opacity)
        return ((clamped - MIN_OPACITY) / OPACITY_STEP).roundToInt().coerceIn(0, OPACITY_STEPS)
    }

    companion object {
        const val DEFAULT_OPACITY = 1.0f
        const val MIN_OPACITY = 0.0f
        const val MAX_OPACITY = 1.0f
        const val OPACITY_STEP = 0.05f
        const val OPACITY_STEPS = 20

        fun clampOpacity(value: Float): Float =
            if (value.isFinite()) value.coerceIn(MIN_OPACITY, MAX_OPACITY) else DEFAULT_OPACITY

        fun opacityFromStep(step: Int): Float =
            (step.coerceIn(0, OPACITY_STEPS) * 5) / 100f

        fun combineOpacity(baseOpacity: Float, widgetOpacity: Float): Float =
            (clampOpacity(baseOpacity) * clampOpacity(widgetOpacity)).coerceIn(0f, 1f)
    }
}
