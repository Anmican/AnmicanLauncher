/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlin.math.roundToInt

/**
 * Live touch tuning values owned by the overlay settings panel and persisted by the host.
 */
data class OverlayTouchSettings(
    val holdTimeoutMs: Int = DEFAULT_HOLD_MS,
    val lookSensitivity: Float = DEFAULT_LOOK_SENSITIVITY,
    val menuScrollSpeed: Float = DEFAULT_MENU_SCROLL_SPEED,
) {
    fun clamped(): OverlayTouchSettings = OverlayTouchSettings(
        holdTimeoutMs = holdTimeoutMs.coerceIn(MIN_HOLD_MS, MAX_HOLD_MS),
        lookSensitivity = if (lookSensitivity.isFinite()) {
            lookSensitivity.coerceIn(MIN_LOOK_SENSITIVITY, MAX_LOOK_SENSITIVITY)
        } else {
            DEFAULT_LOOK_SENSITIVITY
        },
        menuScrollSpeed = if (menuScrollSpeed.isFinite()) {
            menuScrollSpeed.coerceIn(MIN_MENU_SCROLL_SPEED, MAX_MENU_SCROLL_SPEED)
        } else {
            DEFAULT_MENU_SCROLL_SPEED
        },
    )

    fun holdStepIndex(): Int {
        val clamped = holdTimeoutMs.coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)
        return ((clamped - MIN_HOLD_MS) / HOLD_STEP_MS.toFloat()).roundToInt().coerceIn(0, HOLD_STEPS)
    }

    fun lookStepIndex(): Int {
        val clamped = clamped().lookSensitivity
        return ((clamped - MIN_LOOK_SENSITIVITY) / LOOK_SENSITIVITY_STEP).roundToInt().coerceIn(0, LOOK_STEPS)
    }

    fun scrollStepIndex(): Int {
        val clamped = clamped().menuScrollSpeed
        return ((clamped - MIN_MENU_SCROLL_SPEED) / MENU_SCROLL_SPEED_STEP).roundToInt().coerceIn(0, SCROLL_STEPS)
    }

    companion object {
        const val DEFAULT_HOLD_MS = 300
        const val MIN_HOLD_MS = 150
        const val MAX_HOLD_MS = 800
        const val HOLD_STEP_MS = 50
        const val HOLD_STEPS = (MAX_HOLD_MS - MIN_HOLD_MS) / HOLD_STEP_MS

        const val DEFAULT_LOOK_SENSITIVITY = 1.0f
        const val MIN_LOOK_SENSITIVITY = 0.2f
        const val MAX_LOOK_SENSITIVITY = 3.0f
        const val LOOK_SENSITIVITY_STEP = 0.1f
        const val LOOK_STEPS = 28

        const val DEFAULT_MENU_SCROLL_SPEED = 1.0f
        const val MIN_MENU_SCROLL_SPEED = 0.2f
        const val MAX_MENU_SCROLL_SPEED = 3.0f
        const val MENU_SCROLL_SPEED_STEP = 0.1f
        const val SCROLL_STEPS = 28

        fun holdMsFromStep(step: Int): Int =
            (MIN_HOLD_MS + step.coerceIn(0, HOLD_STEPS) * HOLD_STEP_MS).coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)

        fun lookSensitivityFromStep(step: Int): Float =
            (2 + step.coerceIn(0, LOOK_STEPS)) / 10f

        fun menuScrollSpeedFromStep(step: Int): Float =
            (2 + step.coerceIn(0, SCROLL_STEPS)) / 10f
    }
}
