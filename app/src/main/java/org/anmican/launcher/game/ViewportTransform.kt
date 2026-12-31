/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import org.anmican.overlay.math.RenderSize
import org.anmican.overlay.model.OverlayViewport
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
        fun scaled(
            viewWidth: Int,
            viewHeight: Int,
            renderScale: Float,
            surfaceOffsetX: Int = 0,
            surfaceOffsetY: Int = 0,
        ): ViewportTransform {
            val (renderWidth, renderHeight) = RenderSize.scaled(viewWidth, viewHeight, renderScale)
            return ViewportTransform(
                viewWidth = viewWidth,
                viewHeight = viewHeight,
                renderWidth = renderWidth,
                renderHeight = renderHeight,
                surfaceOffsetX = surfaceOffsetX,
                surfaceOffsetY = surfaceOffsetY,
            )
        }
    }
}
