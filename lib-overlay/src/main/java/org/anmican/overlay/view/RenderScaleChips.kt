/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.view.View
import android.widget.TextView
import org.anmican.overlay.model.OverlayDisplayConstraints
import org.anmican.overlay.model.OverlayDisplaySettings
import kotlin.math.abs

internal class RenderScaleChips(
    makeChip: (() -> Unit) -> TextView,
    private val style: (TextView, Boolean) -> Unit,
    onSelect: (Float) -> Unit,
) {
    private var scales = emptyList<Float>()
    val views = List(OverlayDisplayConstraints.MAX_SCALE_PRESETS) { index ->
        makeChip { scales.getOrNull(index)?.let(onSelect) }
    }

    fun sync(constraints: OverlayDisplayConstraints, settings: OverlayDisplaySettings) {
        val next = constraints.recommendedScales(settings.sidePaddingPx)
        if (next != scales) {
            scales = next
            views.forEachIndexed { index, chip ->
                val scale = scales.getOrNull(index)
                chip.visibility = if (scale == null) View.GONE else View.VISIBLE
                if (scale != null) chip.text = OverlayDisplaySettings.formatScale(scale)
            }
        }
        scales.forEachIndexed { index, scale ->
            style(views[index], abs(settings.renderScale - scale) < 0.00001f)
        }
    }
}
