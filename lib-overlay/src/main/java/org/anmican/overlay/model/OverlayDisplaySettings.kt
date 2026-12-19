/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import kotlin.math.roundToInt

/**
 * Runtime display settings exposed inside the game overlay:
 * - [sidePaddingPx]: `null` = automatic cutout/rounded-corner safe inset; `0..max` = fixed horizontal padding.
 * - [renderScale]: render resolution ratio (`0.5f..1.0f` in `0.05f` steps).
 */
data class OverlayDisplaySettings(
    val sidePaddingPx: Int? = null,
    val renderScale: Float = DEFAULT_RENDER_SCALE,
) {
    fun clamped(maxSidePaddingPx: Int = Int.MAX_VALUE): OverlayDisplaySettings {
        val safeMax = maxSidePaddingPx.coerceAtLeast(0)
        val clampedPadding = sidePaddingPx?.coerceIn(0, safeMax)
        val clampedScale = if (renderScale.isFinite()) {
            renderScale.coerceIn(MIN_RENDER_SCALE, MAX_RENDER_SCALE)
        } else {
            DEFAULT_RENDER_SCALE
        }
        return copy(sidePaddingPx = clampedPadding, renderScale = clampedScale)
    }

    fun renderScaleStepIndex(): Int =
        (((clamped().renderScale - MIN_RENDER_SCALE) / RENDER_SCALE_STEP).roundToInt())
            .coerceIn(0, RENDER_SCALE_STEPS)

    companion object {
        const val DEFAULT_RENDER_SCALE = 1.0f
        const val MIN_RENDER_SCALE = 0.5f
        const val MAX_RENDER_SCALE = 1.0f
        const val RENDER_SCALE_STEP = 0.05f
        const val RENDER_SCALE_STEPS = 10

        fun renderScaleFromStep(step: Int): Float =
            (MIN_RENDER_SCALE + step.coerceIn(0, RENDER_SCALE_STEPS) * RENDER_SCALE_STEP)
                .let { (it * 100f).roundToInt() / 100f }
                .coerceIn(MIN_RENDER_SCALE, MAX_RENDER_SCALE)
    }
}

/**
 * Current window constraints for clamping and previewing [OverlayDisplaySettings] inside the overlay.
 */
data class OverlayDisplayConstraints(
    val autoSidePaddingPx: Int = 0,
    val maxSidePaddingPx: Int = 0,
    val windowWidthPx: Int = 0,
    val windowHeightPx: Int = 0,
    val multiWindowMode: Boolean = false,
) {
    fun effectiveSidePaddingPx(setting: Int?): Int {
        if (multiWindowMode) return 0
        val raw = setting ?: autoSidePaddingPx
        return raw.coerceIn(0, maxSidePaddingPx.coerceAtLeast(0))
    }
}
