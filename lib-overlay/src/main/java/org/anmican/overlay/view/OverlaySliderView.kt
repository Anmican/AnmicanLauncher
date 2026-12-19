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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Custom Canvas slider matching the frosted dark HUD aesthetic, avoiding Android's native SeekBar chrome.
 */
@SuppressLint("ViewConstructor")
internal class OverlaySliderView(
    context: Context,
) : View(context) {

    var maxSteps: Int = 10
        set(value) {
            val clamped = value.coerceAtLeast(1)
            if (field != clamped) {
                field = clamped
                progress = progress.coerceIn(0, clamped)
                invalidate()
            }
        }

    var progress: Int = 0
        set(value) {
            val clamped = value.coerceIn(0, maxSteps)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var onProgressChanged: ((step: Int, fromUser: Boolean) -> Unit)? = null
    var onCommit: ((step: Int) -> Unit)? = null

    private val trackHeightPx = OverlayStyle.dp(context, 4f)
    private val thumbRadiusPx = OverlayStyle.dp(context, 7.5f)
    private val haloRadiusPx = OverlayStyle.dp(context, 13f)
    private val tickRadiusPx = OverlayStyle.dp(context, 1.25f)
    private val horizontalPadPx = haloRadiusPx + OverlayStyle.dp(context, 2f)
    private val desiredHeightPx = OverlayStyle.dp(context, 40f).roundToInt()

    private val trackBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x26FFFFFF
    }
    private val trackActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF5A96FF.toInt()
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x45FFFFFF
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x3D5A96FF
    }
    private val thumbShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 1.5f)
        color = 0x40000000
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }

    private val trackRect = RectF()
    private val activeRect = RectF()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = false
    private var tapEligible = false
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var progressAtDown = 0

    init {
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.42f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(OverlayStyle.dp(context, 160f).roundToInt(), widthMeasureSpec),
            resolveSize(desiredHeightPx, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= horizontalPadPx * 2f || h <= 0f) return

        val left = horizontalPadPx
        val right = w - horizontalPadPx
        val cy = h / 2f
        val halfTrack = trackHeightPx / 2f
        val trackWidth = (right - left).coerceAtLeast(1f)
        val fraction = progress.toFloat() / maxSteps.toFloat()
        val thumbX = left + trackWidth * fraction

        trackRect.set(left, cy - halfTrack, right, cy + halfTrack)
        canvas.drawRoundRect(trackRect, halfTrack, halfTrack, trackBgPaint)

        if (thumbX > left) {
            activeRect.set(left, cy - halfTrack, thumbX, cy + halfTrack)
            canvas.drawRoundRect(activeRect, halfTrack, halfTrack, trackActivePaint)
        }

        if (maxSteps in 2..12) {
            for (i in 1 until maxSteps) {
                val tx = left + trackWidth * (i.toFloat() / maxSteps.toFloat())
                if (tx > thumbX + thumbRadiusPx * 0.6f) {
                    canvas.drawCircle(tx, cy, tickRadiusPx, tickPaint)
                }
            }
        }

        if (dragging) {
            canvas.drawCircle(thumbX, cy, haloRadiusPx, haloPaint)
        }
        canvas.drawCircle(thumbX, cy, thumbRadiusPx, thumbShadowPaint)
        canvas.drawCircle(thumbX, cy, thumbRadiusPx, thumbPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                progressAtDown = progress
                tapEligible = true
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                tapEligible = false
                return activePointerId != MotionEvent.INVALID_POINTER_ID
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                val x = event.getX(idx)
                if (!dragging && tapEligible) {
                    val dx = abs(x - downX)
                    val dy = abs(event.getY(idx) - downY)
                    if (dx > touchSlop && dx > dy) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        invalidate()
                    } else if (dy > touchSlop) {
                        tapEligible = false
                    }
                }
                if (dragging) updateFromX(x)
                return true
            }

            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.actionIndex
                if (event.getPointerId(idx) == activePointerId) {
                    val x = event.getX(idx)
                    val tap = tapEligible && abs(x - downX) <= touchSlop &&
                        abs(event.getY(idx) - downY) <= touchSlop
                    if (dragging || tap) {
                        updateFromX(x)
                        onCommit?.invoke(progress)
                    }
                    finishTouch()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                if (dragging && progress != progressAtDown) {
                    progress = progressAtDown
                    onProgressChanged?.invoke(progress, true)
                }
                finishTouch()
                return true
            }
        }
        return false
    }

    private fun updateFromX(x: Float) {
        val left = horizontalPadPx
        val right = (width.toFloat() - horizontalPadPx).coerceAtLeast(left + 1f)
        val fraction = ((x - left) / (right - left)).coerceIn(0f, 1f)
        val nextStep = (fraction * maxSteps).roundToInt().coerceIn(0, maxSteps)
        if (nextStep != progress) {
            progress = nextStep
            onProgressChanged?.invoke(nextStep, true)
        }
    }

    private fun finishTouch() {
        if (dragging) parent?.requestDisallowInterceptTouchEvent(false)
        dragging = false
        tapEligible = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        invalidate()
    }
}
