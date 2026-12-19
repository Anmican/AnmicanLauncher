/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

import kotlin.math.roundToInt
import org.anmican.overlay.model.AclRelativeAxis
import org.anmican.overlay.model.AclSize
import org.anmican.overlay.model.AclWidgetLayout

data class ReferenceRectF(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

data class WidgetBoundsPx(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

/**
 * ACL 1.0 Section 4.3 & Section 6.2 size and position math.
 */
object LayoutPlacementMath {
    fun resolveDimensionPx(
        size: AclSize,
        refWidth: Float,
        refHeight: Float,
        maxAvailable: Float,
        density: Float,
        wrapPx: Int,
    ): Int {
        val raw = when (size) {
            is AclSize.Dp -> size.value * density
            AclSize.Wrap -> wrapPx.toFloat()
            is AclSize.Relative -> {
                val base = if (size.relativeTo == AclRelativeAxis.WIDTH) refWidth else refHeight
                base * size.value
            }
        }
        val clamped = raw.coerceIn(0f, maxAvailable.coerceAtLeast(0f))
        return clamped.roundToInt()
    }

    fun resolveBounds(
        layout: AclWidgetLayout,
        reference: ReferenceRectF,
        density: Float,
        wrapW: Int,
        wrapH: Int,
    ): WidgetBoundsPx {
        val refW = reference.width.coerceAtLeast(0f)
        val refH = reference.height.coerceAtLeast(0f)
        val w = resolveDimensionPx(layout.width, refW, refH, refW, density, wrapW)
        val h = resolveDimensionPx(layout.height, refW, refH, refH, density, wrapH)
        val x = layout.x.coerceIn(0f, 1f)
        val y = layout.y.coerceIn(0f, 1f)
        val left = (reference.left + (refW - w) * x).roundToInt()
        val top = (reference.top + (refH - h) * y).roundToInt()
        return WidgetBoundsPx(left = left, top = top, width = w, height = h)
    }
}
