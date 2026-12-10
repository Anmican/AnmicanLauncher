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
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Always-available, freely draggable circular gear button that opens the live overlay
 * touch-settings panel. Can be parked anywhere in the View (including side-padding margins).
 */
@SuppressLint("ViewConstructor")
internal class OverlaySettingsTriggerView(
    context: Context,
    private val onToggleClicked: () -> Unit,
) : View(context) {

    private val sizePx = OverlayStyle.dp(context, 38f)
    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val borderWidthPx = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)

    val triggerSizePx: Int
        get() = sizePx.roundToInt()

    var isPanelOpen: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
    }
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 1.8f)
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val toothRect = RectF()

    private var initialized = false
    private var containerW = 0
    private var containerH = 0
    private var left = 0f
    private var top = 0f

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var pressed = false

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        contentDescription = if (context.resources.configuration.locales[0].language == "zh") {
            "触控设置"
        } else {
            "Touch Settings"
        }
    }

    fun updateBounds(containerWidth: Int, containerHeight: Int, defaultTopPx: Float) {
        if (containerWidth <= 0 || containerHeight <= 0) return
        containerW = containerWidth
        containerH = containerHeight
        if (!initialized) {
            initialized = true
            left = OverlayStyle.dp(context, 10f)
            top = defaultTopPx
        }
        clampPosition()
        translationX = left
        translationY = top
    }

    fun reset() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        dragging = false
        if (pressed) {
            pressed = false
            invalidate()
        }
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width.toFloat(), height.toFloat())
        if (size <= 0f) return

        val half = size / 2f
        val radius = half - borderWidthPx / 2f
        val active = pressed || isPanelOpen
        fillPaint.color = if (active) OverlayStyle.ACTIVE_FILL_COLOR else OverlayStyle.HOTBAR_INV_FILL_COLOR
        borderPaint.color = if (active) OverlayStyle.ACTIVE_BORDER_COLOR else OverlayStyle.OUTER_BORDER_COLOR
        canvas.drawCircle(half, half, radius, fillPaint)
        canvas.drawCircle(half, half, radius, borderPaint)

        // Draw crisp 8-tooth gear icon centered inside the circle.
        val tint = if (active) OverlayStyle.ICON_ACTIVE_COLOR else OverlayStyle.ICON_COLOR
        iconStrokePaint.color = tint
        iconFillPaint.color = tint

        val ringRadius = size * 0.20f
        val toothW = OverlayStyle.dp(context, 2.4f)
        val toothH = OverlayStyle.dp(context, 2.6f)
        val toothOffset = ringRadius + OverlayStyle.dp(context, 0.8f)

        val save = canvas.save()
        canvas.translate(half, half)
        for (i in 0 until 8) {
            toothRect.set(-toothW / 2f, -toothOffset - toothH, toothW / 2f, -toothOffset + 0.5f)
            canvas.drawRoundRect(toothRect, 1f, 1f, iconFillPaint)
            canvas.rotate(45f)
        }
        canvas.restoreToCount(save)

        canvas.drawCircle(half, half, ringRadius, iconStrokePaint)
        canvas.drawCircle(half, half, size * 0.06f, iconFillPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = downRawX
                lastRawY = downRawY
                dragging = false
                pressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> return activePointerId != MotionEvent.INVALID_POINTER_ID

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                val rawX = event.getRawX(idx)
                val rawY = event.getRawY(idx)
                if (!dragging) {
                    if (hypot(rawX - downRawX, rawY - downRawY) <= touchSlopPx) return true
                    dragging = true
                }
                left += rawX - lastRawX
                top += rawY - lastRawY
                lastRawX = rawX
                lastRawY = rawY
                clampPosition()
                translationX = left
                translationY = top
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
        val wasDragging = dragging
        activePointerId = MotionEvent.INVALID_POINTER_ID
        dragging = false
        pressed = false
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
        if (!cancelled && !wasDragging) {
            onToggleClicked()
        }
    }

    private fun clampPosition() {
        val maxLeft = (containerW - sizePx).coerceAtLeast(0f)
        val maxTop = (containerH - sizePx).coerceAtLeast(0f)
        left = left.coerceIn(0f, maxLeft)
        top = top.coerceIn(0f, maxTop)
    }
}
