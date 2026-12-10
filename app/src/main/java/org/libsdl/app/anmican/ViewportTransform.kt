/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.libsdl.app.anmican

import org.anmican.overlay.model.OverlayViewport
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Pure-Kotlin integer rectangle so unit tests run without Android framework stubs. */
data class IntRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/**
 * Single geometric source of truth between Android Window/Overlay coordinates,
 * SurfaceView coordinates, and the game render buffer dimensions.
 */
data class ViewportTransform(
    val viewWidth: Int,
    val viewHeight: Int,
    val renderWidth: Int = viewWidth,
    val renderHeight: Int = viewHeight,
    val surfaceOffsetX: Int = 0,
    val surfaceOffsetY: Int = 0,
) {
    init {
        require(viewWidth > 0 && viewHeight > 0 && renderWidth > 0 && renderHeight > 0)
    }

    val isIdentity: Boolean
        get() = viewWidth == renderWidth && viewHeight == renderHeight

    val displayScale: Float
        get() = minOf(
            viewWidth.toFloat() / renderWidth.toFloat(),
            viewHeight.toFloat() / renderHeight.toFloat(),
        )

    val displayWidth: Float
        get() = renderWidth * displayScale

    val displayHeight: Float
        get() = renderHeight * displayScale

    val displayOffsetX: Float
        get() = (viewWidth - displayWidth) / 2f

    val displayOffsetY: Float
        get() = (viewHeight - displayHeight) / 2f

    val displayLeftInWindow: Float
        get() = surfaceOffsetX + displayOffsetX

    val displayTopInWindow: Float
        get() = surfaceOffsetY + displayOffsetY

    fun viewToRenderX(x: Float): Float =
        if (isIdentity) {
            x.coerceIn(0f, renderWidth.toFloat())
        } else {
            ((x - displayOffsetX) / displayScale).coerceIn(0f, renderWidth.toFloat())
        }

    fun viewToRenderY(y: Float): Float =
        if (isIdentity) {
            y.coerceIn(0f, renderHeight.toFloat())
        } else {
            ((y - displayOffsetY) / displayScale).coerceIn(0f, renderHeight.toFloat())
        }

    fun renderToDisplayX(x: Float): Float =
        x.coerceIn(0f, renderWidth.toFloat()) * displayScale

    fun renderToDisplayY(y: Float): Float =
        y.coerceIn(0f, renderHeight.toFloat()) * displayScale

    fun renderToViewX(x: Float): Float =
        displayOffsetX + renderToDisplayX(x)

    fun renderToViewY(y: Float): Float =
        displayOffsetY + renderToDisplayY(y)

    fun displayToViewX(x: Float): Float =
        displayOffsetX + x.coerceIn(0f, displayWidth)

    fun displayToViewY(y: Float): Float =
        displayOffsetY + y.coerceIn(0f, displayHeight)

    fun displayRectInSurfaceInt(): IntRect {
        val left = displayOffsetX.roundToInt().coerceIn(0, viewWidth - 1)
        val top = displayOffsetY.roundToInt().coerceIn(0, viewHeight - 1)
        val right = (displayOffsetX + displayWidth).roundToInt().coerceIn(left + 1, viewWidth)
        val bottom = (displayOffsetY + displayHeight).roundToInt().coerceIn(top + 1, viewHeight)
        return IntRect(left, top, right, bottom)
    }

    fun withSurfaceOffset(offsetX: Int, offsetY: Int = 0): ViewportTransform =
        copy(surfaceOffsetX = offsetX, surfaceOffsetY = offsetY)

    fun toOverlayViewport(): OverlayViewport = OverlayViewport(
        surfaceLeft = surfaceOffsetX,
        surfaceTop = surfaceOffsetY,
        surfaceWidth = viewWidth,
        surfaceHeight = viewHeight,
        displayLeft = displayLeftInWindow,
        displayTop = displayTopInWindow,
        displayWidth = displayWidth,
        displayHeight = displayHeight,
        renderWidth = renderWidth,
        renderHeight = renderHeight,
        displayScale = displayScale,
    )

    companion object {
        private const val FILL_TIE_EPSILON = 1e-9

        fun scaled(
            viewWidth: Int,
            viewHeight: Int,
            renderScale: Float,
            surfaceOffsetX: Int = 0,
            surfaceOffsetY: Int = 0,
        ): ViewportTransform {
            require(viewWidth > 0 && viewHeight > 0 && renderScale.isFinite() && renderScale > 0f)
            if (renderScale == 1f) {
                return ViewportTransform(
                    viewWidth = viewWidth,
                    viewHeight = viewHeight,
                    renderWidth = viewWidth,
                    renderHeight = viewHeight,
                    surfaceOffsetX = surfaceOffsetX,
                    surfaceOffsetY = surfaceOffsetY,
                )
            }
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

            return ViewportTransform(
                viewWidth = viewWidth,
                viewHeight = viewHeight,
                renderWidth = bestW,
                renderHeight = bestH,
                surfaceOffsetX = surfaceOffsetX,
                surfaceOffsetY = surfaceOffsetY,
            )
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
