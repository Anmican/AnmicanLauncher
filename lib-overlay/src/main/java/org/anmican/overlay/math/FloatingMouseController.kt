/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

import org.anmican.overlay.input.MouseButton
import kotlin.math.hypot

data class FloatingMouseMetrics(
    val collapsedSizePx: Float,
    val expandedWidthPx: Float,
    val expandedHeightPx: Float,
    val buttonRowHeightPx: Float,
    val collapseWidthPx: Float,
    val collapseHeightPx: Float,
    val cursorAnchorOffsetPx: Float,
    val touchSlopPx: Float,
) {
    init {
        require(collapsedSizePx > 0f && expandedWidthPx > 0f && expandedHeightPx > 0f)
        require(buttonRowHeightPx > 0f && buttonRowHeightPx <= expandedHeightPx)
        require(collapseWidthPx > 0f && collapseHeightPx > 0f)
        require(cursorAnchorOffsetPx >= 0f && touchSlopPx >= 0f)
    }
}

sealed interface FloatingMouseEvent {
    data class MoveCursor(val surfaceX: Float, val surfaceY: Float) : FloatingMouseEvent
    data class ButtonChanged(val button: MouseButton, val pressed: Boolean) : FloatingMouseEvent
}

/**
 * Pure state machine for the menu floating virtual mouse:
 * - Collapsed draggable circle parks anywhere in the View.
 * - Expanded mini mouse body moves within the full View while controlling an independent
 *   top-left pointer confined strictly to the game surface; when the body reaches the right
 *   or bottom View edge, further dragging keeps moving the pointer across the surface.
 */
class FloatingMouseController(
    val metrics: FloatingMouseMetrics,
    private val snapToEdge: Boolean = false,
) {
    private enum class HitTarget {
        NONE,
        COLLAPSED,
        LEFT_BUTTON,
        RIGHT_BUTTON,
        HANDLE,
        COLLAPSE,
    }

    var expanded: Boolean = false
        private set
    var left: Float = 0f
        private set
    var top: Float = 0f
        private set
    var cursorOverlayX: Float = 0f
        private set
    var cursorOverlayY: Float = 0f
        private set
    var surfaceLeft: Float = 0f
        private set
    var surfaceTop: Float = 0f
        private set
    var surfaceRight: Float = 0f
        private set
    var surfaceBottom: Float = 0f
        private set

    var pressedButton: MouseButton? = null
        private set
    var collapseHighlighted: Boolean = false
        private set
    var handleDragging: Boolean = false
        private set

    val currentWidthPx: Float
        get() = if (expanded) metrics.expandedWidthPx else metrics.collapsedSizePx

    val currentHeightPx: Float
        get() = if (expanded) metrics.expandedHeightPx else metrics.collapsedSizePx

    private var initialized = false
    private var containerW = 0
    private var containerH = 0
    private var safeLeftPx = 0f
    private var safeRightPx = 0f

    private var activeTarget = HitTarget.NONE
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    fun updateBounds(
        containerWidth: Int,
        containerHeight: Int,
        viewportOffsetX: Int = 0,
        viewportWidth: Int = 0,
        viewportHeight: Int = 0,
        defaultRightMarginPx: Float = 0f,
        defaultTopFraction: Float = 0.36f,
    ) {
        updateBounds(
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            viewportOffsetX = viewportOffsetX.toFloat(),
            viewportOffsetY = 0f,
            viewportWidth = viewportWidth.toFloat(),
            viewportHeight = viewportHeight.toFloat(),
            defaultRightMarginPx = defaultRightMarginPx,
            defaultTopFraction = defaultTopFraction,
        )
    }

    fun updateBounds(
        containerWidth: Int,
        containerHeight: Int,
        viewportOffsetX: Float = 0f,
        viewportOffsetY: Float = 0f,
        viewportWidth: Float = 0f,
        viewportHeight: Float = 0f,
        defaultRightMarginPx: Float = 0f,
        defaultTopFraction: Float = 0.36f,
        safeLeftMarginPx: Float = 0f,
        safeRightMarginPx: Float = defaultRightMarginPx,
    ) {
        if (containerWidth <= 0 || containerHeight <= 0) return
        containerW = containerWidth
        containerH = containerHeight
        safeLeftPx = safeLeftMarginPx.coerceAtLeast(0f)
        safeRightPx = safeRightMarginPx.coerceAtLeast(0f)

        val offsetX = viewportOffsetX.coerceIn(0f, containerWidth.toFloat())
        val offsetY = viewportOffsetY.coerceIn(0f, containerHeight.toFloat())
        val effectiveW = if (viewportWidth > 0f) viewportWidth else (containerWidth - offsetX * 2f).coerceAtLeast(1f)
        val effectiveH = if (viewportHeight > 0f) viewportHeight else (containerHeight - offsetY * 2f).coerceAtLeast(1f)
        surfaceLeft = offsetX
        surfaceTop = offsetY
        surfaceRight = (offsetX + effectiveW).coerceIn(surfaceLeft, containerWidth.toFloat())
        surfaceBottom = (offsetY + effectiveH).coerceIn(surfaceTop, containerHeight.toFloat())

        if (!initialized) {
            initialized = true
            left = containerWidth - defaultRightMarginPx - currentWidthPx
            top = (containerHeight - currentHeightPx) * defaultTopFraction
            cursorOverlayX = (surfaceLeft + surfaceRight) / 2f
            cursorOverlayY = (surfaceTop + surfaceBottom) / 2f
        }
        clampBody()
        if (!expanded && snapToEdge && activeTarget == HitTarget.NONE) {
            snapCollapsedToNearestEdge()
        }
        clampCursor()
    }

    fun currentSurfaceCursor(): Pair<Float, Float> {
        val surfaceW = (surfaceRight - surfaceLeft).coerceAtLeast(0f)
        val surfaceH = (surfaceBottom - surfaceTop).coerceAtLeast(0f)
        val sx = (cursorOverlayX - surfaceLeft).coerceIn(0f, surfaceW)
        val sy = (cursorOverlayY - surfaceTop).coerceIn(0f, surfaceH)
        return sx to sy
    }

    fun onDown(localX: Float, localY: Float, rawX: Float, rawY: Float): Pair<Boolean, List<FloatingMouseEvent>> {
        if (!expanded) {
            if (localX < 0f || localX > metrics.collapsedSizePx ||
                localY < 0f || localY > metrics.collapsedSizePx
            ) {
                return false to emptyList()
            }
            activeTarget = HitTarget.COLLAPSED
            downRawX = rawX
            downRawY = rawY
            lastRawX = rawX
            lastRawY = rawY
            dragging = false
            return true to emptyList()
        }

        if (localX < 0f || localX > metrics.expandedWidthPx ||
            localY < 0f || localY > metrics.expandedHeightPx
        ) {
            return false to emptyList()
        }

        downRawX = rawX
        downRawY = rawY
        lastRawX = rawX
        lastRawY = rawY
        dragging = false

        if (localY < metrics.buttonRowHeightPx) {
            val button = if (localX < metrics.expandedWidthPx / 2f) MouseButton.LEFT else MouseButton.RIGHT
            activeTarget = if (button == MouseButton.LEFT) HitTarget.LEFT_BUTTON else HitTarget.RIGHT_BUTTON
            pressedButton = button
            val [cx, cy] = currentSurfaceCursor()
            return true to listOf(
                FloatingMouseEvent.MoveCursor(cx, cy),
                FloatingMouseEvent.ButtonChanged(button, pressed = true),
            )
        }

        val collapseLeft = (metrics.expandedWidthPx - metrics.collapseWidthPx) / 2f
        val collapseRight = collapseLeft + metrics.collapseWidthPx
        val collapseTop = metrics.expandedHeightPx - metrics.collapseHeightPx
        if (localX in collapseLeft..collapseRight && localY in collapseTop..metrics.expandedHeightPx) {
            activeTarget = HitTarget.COLLAPSE
            collapseHighlighted = true
        } else {
            activeTarget = HitTarget.HANDLE
            handleDragging = true
        }
        return true to emptyList()
    }

    fun onMove(rawX: Float, rawY: Float): List<FloatingMouseEvent> {
        if (activeTarget == HitTarget.NONE) return emptyList()
        if (!dragging) {
            if (hypot(rawX - downRawX, rawY - downRawY) <= metrics.touchSlopPx) return emptyList()
            dragging = true
            if (activeTarget == HitTarget.COLLAPSE) {
                collapseHighlighted = false
                handleDragging = true
            }
        }

        val stepDx = rawX - lastRawX
        val stepDy = rawY - lastRawY
        lastRawX = rawX
        lastRawY = rawY

        if (!expanded) {
            left += stepDx
            top += stepDy
            clampBody()
            return emptyList()
        }

        cursorOverlayX += stepDx
        cursorOverlayY += stepDy
        clampCursor()

        left = cursorOverlayX + metrics.cursorAnchorOffsetPx
        top = cursorOverlayY + metrics.cursorAnchorOffsetPx
        clampBody()

        val (cx, cy) = currentSurfaceCursor()
        return listOf(FloatingMouseEvent.MoveCursor(cx, cy))
    }

    fun onUp(cancelled: Boolean): List<FloatingMouseEvent> {
        if (activeTarget == HitTarget.NONE) return emptyList()
        val target = activeTarget
        val wasDragging = dragging
        val held = pressedButton

        activeTarget = HitTarget.NONE
        dragging = false
        pressedButton = null
        collapseHighlighted = false
        handleDragging = false

        val events = mutableListOf<FloatingMouseEvent>()
        if (held != null) {
            events += FloatingMouseEvent.ButtonChanged(held, pressed = false)
        }
        if (!cancelled && wasDragging && !expanded && snapToEdge) {
            snapCollapsedToNearestEdge()
        } else if (!cancelled && !wasDragging) {
            when (target) {
                HitTarget.COLLAPSED -> {
                    val centerX = left + metrics.collapsedSizePx / 2f
                    val centerY = top + metrics.collapsedSizePx / 2f
                    expanded = true
                    left = centerX - metrics.expandedWidthPx / 2f
                    top = centerY - metrics.expandedHeightPx / 2f
                    clampBody()
                    cursorOverlayX = left - metrics.cursorAnchorOffsetPx
                    cursorOverlayY = top - metrics.cursorAnchorOffsetPx
                    clampCursor()
                    val [cx, cy] = currentSurfaceCursor()
                    events += FloatingMouseEvent.MoveCursor(cx, cy)
                }
                HitTarget.COLLAPSE -> {
                    val centerX = left + metrics.expandedWidthPx / 2f
                    val centerY = top + metrics.expandedHeightPx / 2f
                    expanded = false
                    left = centerX - metrics.collapsedSizePx / 2f
                    top = centerY - metrics.collapsedSizePx / 2f
                    clampBody()
                    if (snapToEdge) snapCollapsedToNearestEdge()
                }
                else -> Unit
            }
        }
        return events
    }

    private fun snapCollapsedToNearestEdge() {
        if (containerW <= 0) return
        val maxLeft = (containerW - metrics.collapsedSizePx).coerceAtLeast(0f)
        val leftSnap = safeLeftPx.coerceIn(0f, maxLeft)
        val rightSnap = (containerW - safeRightPx - metrics.collapsedSizePx).coerceIn(0f, maxLeft)
        val center = left + metrics.collapsedSizePx / 2f
        left = if (center <= containerW / 2f) leftSnap else rightSnap
        clampBody()
    }

    fun reset(): List<FloatingMouseEvent> = onUp(cancelled = true)

    /** Syncs the cursor coordinate to an externally dispatched game cursor without moving the mouse body. */
    fun syncExternalCursor(surfaceX: Float, surfaceY: Float) {
        if (!initialized || activeTarget != HitTarget.NONE) return
        if (!surfaceX.isFinite() || !surfaceY.isFinite()) return
        cursorOverlayX = surfaceLeft + surfaceX
        cursorOverlayY = surfaceTop + surfaceY
        clampCursor()
    }

    private fun clampBody() {
        val maxLeft = (containerW - currentWidthPx).coerceAtLeast(0f)
        val maxTop = (containerH - currentHeightPx).coerceAtLeast(0f)
        left = left.coerceIn(0f, maxLeft)
        top = top.coerceIn(0f, maxTop)
    }

    private fun clampCursor() {
        cursorOverlayX = cursorOverlayX.coerceIn(surfaceLeft, surfaceRight)
        cursorOverlayY = cursorOverlayY.coerceIn(surfaceTop, surfaceBottom)
    }
}
