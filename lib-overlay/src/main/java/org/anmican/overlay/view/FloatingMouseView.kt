/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.anmican.overlay.input.MouseButton
import org.anmican.overlay.math.FloatingMouseController
import org.anmican.overlay.math.FloatingMouseEvent
import org.anmican.overlay.math.FloatingMouseMetrics
import kotlin.math.roundToInt

/**
 * Menu-only floating virtual mouse body: collapsed draggable ball
 * expands into a compact mouse with left/right buttons (tap or hold-drag), hover handle,
 * and bottom collapse target; the pointer tip itself is rendered on [FloatingCursorView].
 */
@SuppressLint("ViewConstructor")
class FloatingMouseView(
    context: Context,
    private val onMoveCursor: (Float, Float) -> Unit,
    private val onButtonChanged: (MouseButton, Boolean) -> Unit,
    private val onLayoutSizeChanged: (widthPx: Int, heightPx: Int) -> Unit,
    private val onExpandedChanged: (Boolean) -> Unit,
) : View(context) {

    private val metrics = FloatingMouseMetrics(
        collapsedSizePx = OverlayStyle.dp(context, 42f),
        expandedWidthPx = OverlayStyle.dp(context, 78f),
        expandedHeightPx = OverlayStyle.dp(context, 96f),
        buttonRowHeightPx = OverlayStyle.dp(context, 48f),
        collapseWidthPx = OverlayStyle.dp(context, 36f),
        collapseHeightPx = OverlayStyle.dp(context, 22f),
        cursorAnchorOffsetPx = OverlayStyle.dp(context, 4f),
        touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat(),
    )
    private val controller = FloatingMouseController(metrics)

    val collapsedSizePx: Int
        get() = metrics.collapsedSizePx.roundToInt()

    val isExpanded: Boolean
        get() = controller.expanded

    private val borderWidthPx = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)
    private val dividerWidthPx = OverlayStyle.dp(context, 1f).coerceAtLeast(1f)
    private val topCornerPx = OverlayStyle.dp(context, 22f)
    private val bottomCornerPx = OverlayStyle.dp(context, 30f)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dividerWidthPx
        color = 0x3DFFFFFF
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = OverlayStyle.ACTIVE_FILL_COLOR
    }
    private val pointerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xF5FFFFFF.toInt()
    }
    private val pointerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 1.5f)
        strokeJoin = Paint.Join.ROUND
        color = 0xCC121214.toInt()
    }
    private val gripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            12f,
            context.resources.displayMetrics,
        )
    }

    private val bodyRect = RectF()
    private val tempRect = RectF()
    private val bodyPath = Path()
    private val pointerPath = Path()
    private val bodyRadii = floatArrayOf(
        topCornerPx, topCornerPx,
        topCornerPx, topCornerPx,
        bottomCornerPx, bottomCornerPx,
        bottomCornerPx, bottomCornerPx,
    )

    private val isChinese = context.resources.configuration.locales[0].language == "zh"
    private val leftLabel = if (isChinese) "左" else "L"
    private val rightLabel = if (isChinese) "右" else "R"

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastReportedExpanded = false

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        contentDescription = if (isChinese) "悬浮鼠标" else "Floating Mouse"
    }

    fun updateBounds(
        containerWidth: Int,
        containerHeight: Int,
        viewportOffsetX: Float,
        viewportOffsetY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        defaultRightMarginPx: Float,
    ) {
        controller.updateBounds(
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            viewportOffsetX = viewportOffsetX,
            viewportOffsetY = viewportOffsetY,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            defaultRightMarginPx = defaultRightMarginPx,
        )
        syncPositionAndSize()
    }

    fun syncExternalCursor(surfaceX: Float, surfaceY: Float) {
        controller.syncExternalCursor(surfaceX, surfaceY)
    }

    fun reset() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        dispatchEvents(controller.reset())
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (controller.expanded) {
            drawExpanded(canvas)
        } else {
            drawCollapsed(canvas)
        }
    }

    private fun drawCollapsed(canvas: Canvas) {
        val size = minOf(width.toFloat(), height.toFloat())
        if (size <= 0f) return
        val half = size / 2f
        val radius = half - borderWidthPx / 2f
        fillPaint.color = OverlayStyle.HOTBAR_INV_FILL_COLOR
        borderPaint.color = OverlayStyle.OUTER_BORDER_COLOR
        canvas.drawCircle(half, half, radius, fillPaint)
        canvas.drawCircle(half, half, radius, borderPaint)

        // Small cursor arrow inside the collapsed ball.
        val s = size * 0.44f
        val ox = half - s * 0.28f
        val oy = half - s * 0.42f
        pointerPath.reset()
        pointerPath.moveTo(ox, oy)
        pointerPath.lineTo(ox, oy + s * 0.92f)
        pointerPath.lineTo(ox + s * 0.25f, oy + s * 0.68f)
        pointerPath.lineTo(ox + s * 0.46f, oy + s * 1.02f)
        pointerPath.lineTo(ox + s * 0.61f, oy + s * 0.94f)
        pointerPath.lineTo(ox + s * 0.40f, oy + s * 0.60f)
        pointerPath.lineTo(ox + s * 0.72f, oy + s * 0.56f)
        pointerPath.close()
        canvas.drawPath(pointerPath, pointerStrokePaint)
        pointerFillPaint.color = OverlayStyle.ICON_COLOR
        canvas.drawPath(pointerPath, pointerFillPaint)
        pointerFillPaint.color = 0xF5FFFFFF.toInt()
    }

    private fun drawExpanded(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val halfBorder = borderWidthPx / 2f
        bodyRect.set(halfBorder, halfBorder, w - halfBorder, h - halfBorder)
        bodyPath.reset()
        bodyPath.addRoundRect(bodyRect, bodyRadii, Path.Direction.CW)

        fillPaint.color = 0xB818181A.toInt()
        canvas.drawPath(bodyPath, fillPaint)

        val btnBottom = metrics.buttonRowHeightPx
        val midX = w / 2f

        val clipSave = canvas.save()
        canvas.clipPath(bodyPath)
        when (controller.pressedButton) {
            MouseButton.LEFT -> canvas.drawRect(bodyRect.left, bodyRect.top, midX, btnBottom, highlightPaint)
            MouseButton.RIGHT -> canvas.drawRect(midX, bodyRect.top, bodyRect.right, btnBottom, highlightPaint)
            else -> Unit
        }
        canvas.drawLine(midX, bodyRect.top, midX, btnBottom, dividerPaint)
        canvas.drawLine(bodyRect.left, btnBottom, bodyRect.right, btnBottom, dividerPaint)
        canvas.restoreToCount(clipSave)

        borderPaint.color = OverlayStyle.OUTER_BORDER_COLOR
        canvas.drawPath(bodyPath, borderPaint)

        // Left / right button labels.
        val fm = labelPaint.fontMetrics
        val labelY = (bodyRect.top + btnBottom) / 2f - (fm.ascent + fm.descent) / 2f
        labelPaint.color = if (controller.pressedButton == MouseButton.LEFT) {
            OverlayStyle.ICON_ACTIVE_COLOR
        } else {
            OverlayStyle.ICON_COLOR
        }
        canvas.drawText(leftLabel, (bodyRect.left + midX) / 2f, labelY, labelPaint)
        labelPaint.color = if (controller.pressedButton == MouseButton.RIGHT) {
            OverlayStyle.ICON_ACTIVE_COLOR
        } else {
            OverlayStyle.ICON_COLOR
        }
        canvas.drawText(rightLabel, (midX + bodyRect.right) / 2f, labelY, labelPaint)

        // Handle drag grip indicator.
        val collapseTop = h - metrics.collapseHeightPx
        val gripW = OverlayStyle.dp(context, 22f)
        val gripH = OverlayStyle.dp(context, 3f)
        val gripY = (btnBottom + collapseTop) / 2f
        tempRect.set(midX - gripW / 2f, gripY - gripH / 2f, midX + gripW / 2f, gripY + gripH / 2f)
        gripPaint.color = if (controller.handleDragging) OverlayStyle.ICON_ACTIVE_COLOR else 0x66FFFFFF
        canvas.drawRoundRect(tempRect, gripH / 2f, gripH / 2f, gripPaint)

        // Bottom collapse capsule + close glyph.
        val collapseInset = OverlayStyle.dp(context, 3f)
        val cLeft = (w - metrics.collapseWidthPx) / 2f + collapseInset
        val cRight = (w + metrics.collapseWidthPx) / 2f - collapseInset
        val cTop = collapseTop + collapseInset * 0.5f
        val cBottom = h - collapseInset * 1.4f
        tempRect.set(cLeft, cTop, cRight, cBottom)
        fillPaint.color = if (controller.collapseHighlighted) {
            OverlayStyle.ACTIVE_FILL_COLOR
        } else {
            0x26FFFFFF
        }
        canvas.drawRoundRect(tempRect, tempRect.height() / 2f, tempRect.height() / 2f, fillPaint)

        val crossHalf = OverlayStyle.dp(context, 3.6f)
        val cx = tempRect.centerX()
        val cy = tempRect.centerY()
        dividerPaint.color = if (controller.collapseHighlighted) {
            OverlayStyle.ICON_ACTIVE_COLOR
        } else {
            OverlayStyle.ICON_COLOR
        }
        val oldStroke = dividerPaint.strokeWidth
        dividerPaint.strokeWidth = OverlayStyle.dp(context, 1.5f)
        canvas.drawLine(cx - crossHalf, cy - crossHalf, cx + crossHalf, cy + crossHalf, dividerPaint)
        canvas.drawLine(cx - crossHalf, cy + crossHalf, cx + crossHalf, cy - crossHalf, dividerPaint)
        dividerPaint.strokeWidth = oldStroke
        dividerPaint.color = 0x3DFFFFFF
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val (handled, events) = controller.onDown(event.x, event.y, event.rawX, event.rawY)
                if (!handled) return false
                activePointerId = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                dispatchEvents(events)
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> return activePointerId != MotionEvent.INVALID_POINTER_ID

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                val prevLeft = controller.left
                val prevTop = controller.top
                val prevCursorX = controller.cursorOverlayX
                val prevCursorY = controller.cursorOverlayY
                val prevDragging = controller.handleDragging
                val prevCollapseHighlighted = controller.collapseHighlighted
                val events = controller.onMove(event.getRawX(idx), event.getRawY(idx))
                if (events.isNotEmpty() ||
                    controller.left != prevLeft ||
                    controller.top != prevTop ||
                    controller.cursorOverlayX != prevCursorX ||
                    controller.cursorOverlayY != prevCursorY ||
                    controller.handleDragging != prevDragging ||
                    controller.collapseHighlighted != prevCollapseHighlighted
                ) {
                    syncPositionAndSize()
                    dispatchEvents(events)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    finishTouch(cancelled = false)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                finishTouch(cancelled = false)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                finishTouch(cancelled = true)
                return true
            }
        }
        return false
    }

    private fun finishTouch(cancelled: Boolean) {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        val events = controller.onUp(cancelled)
        syncPositionAndSize()
        dispatchEvents(events)
        invalidate()
    }

    private fun syncPositionAndSize() {
        translationX = controller.left
        translationY = controller.top
        onLayoutSizeChanged(
            controller.currentWidthPx.roundToInt(),
            controller.currentHeightPx.roundToInt(),
        )
        if (controller.expanded != lastReportedExpanded) {
            lastReportedExpanded = controller.expanded
            onExpandedChanged(controller.expanded)
        }
    }

    private fun dispatchEvents(events: List<FloatingMouseEvent>) {
        events.forEach { ev ->
            when (ev) {
                is FloatingMouseEvent.MoveCursor -> onMoveCursor(ev.surfaceX, ev.surfaceY)
                is FloatingMouseEvent.ButtonChanged -> onButtonChanged(ev.button, ev.pressed)
            }
        }
    }
}
