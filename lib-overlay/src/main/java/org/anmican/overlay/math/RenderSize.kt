/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Shared by the SDL buffer, resolution preview and GUI-scale presets. */
data class RenderSize(val width: Int, val height: Int) {
    companion object {
        private const val FILL_TIE_EPSILON = 1e-9

        fun scaled(viewWidth: Int, viewHeight: Int, renderScale: Float): RenderSize {
            require(viewWidth > 0 && viewHeight > 0 && renderScale.isFinite() && renderScale > 0f)
            if (renderScale == 1f) return RenderSize(viewWidth, viewHeight)
            val targetW = viewWidth * renderScale
            val targetH = viewHeight * renderScale
            val maxW = if (renderScale <= 1f) viewWidth else null
            val maxH = if (renderScale <= 1f) viewHeight else null
            val wCandidates = candidateDimensions(targetW, maxW)
            val hCandidates = candidateDimensions(targetH, maxH)

            var bestW = wCandidates.first()
            var bestH = hCandidates.first()
            var bestFill = -1.0
            var bestDistance = Double.MAX_VALUE

            for (w in wCandidates) {
                for (h in hCandidates) {
                    val s = minOf(viewWidth.toDouble() / w, viewHeight.toDouble() / h)
                    val fill = (w * s / viewWidth) * (h * s / viewHeight)
                    val distance = abs(w - targetW.toDouble()) + abs(h - targetH.toDouble())
                    if (fill > bestFill + FILL_TIE_EPSILON ||
                        (abs(fill - bestFill) <= FILL_TIE_EPSILON && distance < bestDistance)
                    ) {
                        bestFill = fill
                        bestDistance = distance
                        bestW = w
                        bestH = h
                    }
                }
            }

            return RenderSize(bestW, bestH)
        }

        private fun candidateDimensions(target: Float, maxDim: Int?): List<Int> {
            val upper = maxDim ?: Int.MAX_VALUE
            if (upper < 2) return listOf(1)
            if (target < 1.5f) {
                return listOf(target.roundToInt().coerceIn(1, upper))
            }
            val maxEven = if (maxDim != null) (maxDim / 2) * 2 else Int.MAX_VALUE
            val floorEven = ((floor(target).toInt() / 2) * 2).coerceIn(2, maxEven)
            val ceilEven = floorEven + 2
            return if (ceilEven <= maxEven) {
                listOf(floorEven, ceilEven)
            } else {
                listOf(floorEven)
            }
        }
    }
}
