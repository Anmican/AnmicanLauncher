/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

data class RectFData(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x < right && y >= top && y < bottom
}

data class HotbarLayout(
    val guiScaleFactor: Int,
    val barRect: RectFData,
    val slotRects: List<RectFData>,
    val inventoryButtonRect: RectFData,
)

object HotbarGeometry {
    private const val MIN_GUI_WIDTH = 320
    private const val MIN_GUI_HEIGHT = 240
    private const val SLOT_GUI_SIZE = 20
    private const val BAR_GUI_BORDER = 2
    private const val BAR_GUI_HEIGHT = 22

    /** Matches Minecraft Java Window.calculateScale(guiScale, forceUnicode). */
    fun calculateGuiScale(
        width: Int,
        height: Int,
        guiScaleOption: Int,
        forceUnicodeFont: Boolean = false,
    ): Int {
        if (width <= 0 || height <= 0) return 1
        var scale = 1
        while (
            scale != guiScaleOption &&
            scale < width &&
            scale < height &&
            width / (scale + 1) >= MIN_GUI_WIDTH &&
            height / (scale + 1) >= MIN_GUI_HEIGHT
        ) {
            scale++
        }
        if (forceUnicodeFont && scale % 2 != 0) {
            scale++
        }
        return scale
    }

    fun compute(
        viewportWidth: Int,
        viewportHeight: Int,
        viewportOffsetX: Int = 0,
        guiScaleOption: Int = 0,
        forceUnicodeFont: Boolean = false,
        slotCount: Int = 9,
        inventoryGapPx: Float = 0f,
        minInventoryButtonPx: Float = 0f,
        renderWidth: Int = viewportWidth,
        renderHeight: Int = viewportHeight,
    ): HotbarLayout? = compute(
        viewportWidth = viewportWidth.toFloat(),
        viewportHeight = viewportHeight.toFloat(),
        viewportOffsetX = viewportOffsetX.toFloat(),
        viewportOffsetY = 0f,
        guiScaleOption = guiScaleOption,
        forceUnicodeFont = forceUnicodeFont,
        slotCount = slotCount,
        inventoryGapPx = inventoryGapPx,
        minInventoryButtonPx = minInventoryButtonPx,
        renderWidth = renderWidth,
        renderHeight = renderHeight,
    )

    fun compute(
        viewportWidth: Float,
        viewportHeight: Float,
        viewportOffsetX: Float = 0f,
        viewportOffsetY: Float = 0f,
        guiScaleOption: Int = 0,
        forceUnicodeFont: Boolean = false,
        slotCount: Int = 9,
        inventoryGapPx: Float = 0f,
        minInventoryButtonPx: Float = 0f,
        renderWidth: Int = viewportWidth.toInt(),
        renderHeight: Int = viewportHeight.toInt(),
        displayScale: Float = 0f,
    ): HotbarLayout? {
        if (viewportWidth <= 0f || viewportHeight <= 0f || slotCount <= 0) return null
        val fallbackW = viewportWidth.toInt().coerceAtLeast(1)
        val fallbackH = viewportHeight.toInt().coerceAtLeast(1)
        val effectiveRenderW = if (renderWidth > 0) renderWidth else fallbackW
        val effectiveRenderH = if (renderHeight > 0) renderHeight else fallbackH
        val scale = calculateGuiScale(effectiveRenderW, effectiveRenderH, guiScaleOption, forceUnicodeFont)
        val effectiveScale = if (displayScale > 0f && displayScale.isFinite()) {
            displayScale
        } else {
            minOf(viewportWidth / effectiveRenderW.toFloat(), viewportHeight / effectiveRenderH.toFloat())
        }
        val barWidth = (slotCount * SLOT_GUI_SIZE + BAR_GUI_BORDER) * scale * effectiveScale
        val barHeight = BAR_GUI_HEIGHT * scale * effectiveScale
        val barLeft = viewportOffsetX + (viewportWidth - barWidth) / 2f
        val barBottom = viewportOffsetY + viewportHeight
        val barTop = (barBottom - barHeight).coerceAtLeast(viewportOffsetY)
        val barRect = RectFData(barLeft, barTop, barLeft + barWidth, barBottom)

        val slotSize = SLOT_GUI_SIZE * scale * effectiveScale
        val slotsStart = barLeft + scale * effectiveScale
        val slotRects = List(slotCount) { index ->
            val left = slotsStart + index * slotSize
            RectFData(left, barTop, left + slotSize, barBottom)
        }

        val invSize = maxOf(barHeight, minInventoryButtonPx)
        val viewportRight = viewportOffsetX + viewportWidth
        val invRight = (barRect.right + inventoryGapPx + invSize).coerceAtMost(viewportRight)
        val invLeft = (invRight - invSize).coerceAtLeast(barRect.right)
        val invTop = (barBottom - invSize).coerceAtLeast(viewportOffsetY)
        val inventoryButtonRect = RectFData(invLeft, invTop, invRight, barBottom)

        return HotbarLayout(
            guiScaleFactor = scale,
            barRect = barRect,
            slotRects = slotRects,
            inventoryButtonRect = inventoryButtonRect,
        )
    }

    fun computeCustom(
        viewportWidth: Int,
        viewportHeight: Int,
        viewportOffsetX: Int = 0,
        widthPermille: Int,
        heightPermille: Int,
        slotCount: Int = 9,
        inventoryGapPx: Float = 0f,
        minInventoryButtonPx: Float = 0f,
    ): HotbarLayout? = computeCustom(
        viewportWidth = viewportWidth.toFloat(),
        viewportHeight = viewportHeight.toFloat(),
        viewportOffsetX = viewportOffsetX.toFloat(),
        viewportOffsetY = 0f,
        widthPermille = widthPermille,
        heightPermille = heightPermille,
        slotCount = slotCount,
        inventoryGapPx = inventoryGapPx,
        minInventoryButtonPx = minInventoryButtonPx,
    )

    fun computeCustom(
        viewportWidth: Float,
        viewportHeight: Float,
        viewportOffsetX: Float = 0f,
        viewportOffsetY: Float = 0f,
        widthPermille: Int,
        heightPermille: Int,
        slotCount: Int = 9,
        inventoryGapPx: Float = 0f,
        minInventoryButtonPx: Float = 0f,
    ): HotbarLayout? {
        if (viewportWidth <= 0f || viewportHeight <= 0f || slotCount <= 0) return null
        val barWidth = (viewportWidth * (widthPermille.coerceIn(100, 1000) / 1000f)).coerceAtLeast(slotCount.toFloat())
        val barHeight = (viewportHeight * (heightPermille.coerceIn(40, 500) / 1000f)).coerceAtLeast(16f)
        val barLeft = viewportOffsetX + (viewportWidth - barWidth) / 2f
        val barBottom = viewportOffsetY + viewportHeight
        val barTop = (barBottom - barHeight).coerceAtLeast(viewportOffsetY)
        val barRect = RectFData(barLeft, barTop, barLeft + barWidth, barBottom)

        val slotSize = barWidth / slotCount.toFloat()
        val slotRects = List(slotCount) { index ->
            val left = barLeft + index * slotSize
            RectFData(left, barTop, left + slotSize, barBottom)
        }

        val invSize = maxOf(barHeight, minInventoryButtonPx)
        val viewportRight = viewportOffsetX + viewportWidth
        val invRight = (barRect.right + inventoryGapPx + invSize).coerceAtMost(viewportRight)
        val invLeft = (invRight - invSize).coerceAtLeast(barRect.right)
        val invTop = (barBottom - invSize).coerceAtLeast(viewportOffsetY)
        val inventoryButtonRect = RectFData(invLeft, invTop, invRight, barBottom)

        return HotbarLayout(
            guiScaleFactor = 1,
            barRect = barRect,
            slotRects = slotRects,
            inventoryButtonRect = inventoryButtonRect,
        )
    }

    fun tightBounds(
        layout: HotbarLayout,
        includeInventoryButton: Boolean,
        slopPx: Float,
        maxWidth: Float,
        maxHeight: Float,
    ): RectFData {
        val rawLeft = if (includeInventoryButton) {
            minOf(layout.barRect.left, layout.inventoryButtonRect.left)
        } else {
            layout.barRect.left
        }
        val rawTop = if (includeInventoryButton) {
            minOf(layout.barRect.top, layout.inventoryButtonRect.top)
        } else {
            layout.barRect.top
        }
        val rawRight = if (includeInventoryButton) {
            maxOf(layout.barRect.right, layout.inventoryButtonRect.right)
        } else {
            layout.barRect.right
        }
        val rawBottom = if (includeInventoryButton) {
            maxOf(layout.barRect.bottom, layout.inventoryButtonRect.bottom)
        } else {
            layout.barRect.bottom
        }
        return RectFData(
            left = (rawLeft - slopPx).coerceIn(0f, maxWidth),
            top = (rawTop - slopPx).coerceIn(0f, maxHeight),
            right = (rawRight + slopPx).coerceIn(0f, maxWidth),
            bottom = rawBottom.coerceIn(0f, maxHeight),
        )
    }
}
