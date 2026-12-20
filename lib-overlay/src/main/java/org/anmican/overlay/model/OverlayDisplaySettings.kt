/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import org.anmican.overlay.math.HotbarGeometry
import org.anmican.overlay.math.RenderSize
import kotlin.math.roundToInt

/**
 * Runtime display settings exposed inside the game overlay:
 * - [sidePaddingPx]: `null` = automatic cutout/rounded-corner safe inset; `0..max` = fixed horizontal padding.
 * - [renderScale]: render resolution ratio (`0.5f..1.0f` with `0.05f` manual steps and fractional presets).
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

        fun formatScale(scale: Float): String {
            val hundredths = (scale * 10000).roundToInt()
            val fraction = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
            return if (fraction.isEmpty()) "${hundredths / 100}%" else "${hundredths / 100}.$fraction%"
        }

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
    val guiScale: Int = 0,
    val forceUnicodeFont: Boolean = false,
) {
    fun effectiveSidePaddingPx(setting: Int?): Int {
        if (multiWindowMode) return 0
        val raw = setting ?: autoSidePaddingPx
        return raw.coerceIn(0, maxSidePaddingPx.coerceAtLeast(0))
    }

    internal fun renderSize(settings: OverlayDisplaySettings): RenderSize? {
        val width = windowWidthPx - effectiveSidePaddingPx(settings.sidePaddingPx) * 2
        if (width <= 0 || windowHeightPx <= 0) return null
        return RenderSize.scaled(width, windowHeightPx, settings.renderScale)
    }

    internal fun recommendedScales(sidePaddingPx: Int?): List<Float> {
        val width = windowWidthPx - effectiveSidePaddingPx(sidePaddingPx) * 2
        if (width <= 0 || windowHeightPx <= 0) return listOf(1f)
        fun gui(size: RenderSize) = HotbarGeometry.calculateGuiScale(
            size.width, size.height, guiScale, forceUnicodeFont,
        )
        val base = gui(RenderSize(width, windowHeightPx))
        // Keep the same GUI pixels per screen pixel. Actual buffer rounding and
        // manual GUI limits can prevent a candidate from reaching its target.
        return (base downTo 1).asSequence()
            .map { it to it.toFloat() / base }
            .takeWhile { (_, scale) -> scale >= OverlayDisplaySettings.MIN_RENDER_SCALE }
            .filter { (target, scale) -> gui(RenderSize.scaled(width, windowHeightPx, scale)) == target }
            .map { it.second }
            .take(MAX_SCALE_PRESETS)
            .toList().asReversed()
    }

    internal companion object {
        const val MAX_SCALE_PRESETS = 4
    }
}
