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
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.anmican.overlay.R

/**
 * Always-available, freely draggable circular button displaying the Anmican Summit mark.
 * Drag position is normalized against the full screen coordinate space (`0..1`) and persisted
 * via [onPositionCommitted].
 */
@SuppressLint("ViewConstructor")
internal class OverlaySettingsTriggerView(
    context: Context,
    sizeDp: Float = 38f,
    initialNormX: Float? = null,
    initialNormY: Float? = null,
    iconProvider: OverlayIconProvider = BuiltInIconProvider,
    private val onPositionCommitted: (normX: Float, normY: Float) -> Unit = { _, _ -> },
    private val onToggleClicked: () -> Unit,
) : View(context) {

    private val sizePx = OverlayStyle.dp(context, sizeDp.coerceIn(28f, 64f))
    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val borderWidthPx = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)
    private val launcherIcon = iconProvider.resolve(context, "launcher")?.mutate()

    val triggerSizePx: Int
        get() = sizePx.roundToInt()

    val isOnRightHalf: Boolean
        get() = containerW > 0 && (left + sizePx / 2f) >= containerW / 2f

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

    private var currentNormX: Float? = initialNormX?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
    private var currentNormY: Float? = initialNormY?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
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
        contentDescription = context.getString(R.string.overlay_settings_title)
    }

    fun updateBounds(
        containerWidth: Int,
        containerHeight: Int,
        safeLeft: Int,
        safeTop: Int,
        safeRight: Int,
        safeBottom: Int,
    ) {
        if (containerWidth <= 0 || containerHeight <= 0) return
        containerW = containerWidth
        containerH = containerHeight
        val maxLeft = (containerWidth - sizePx).coerceAtLeast(0f)
        val maxTop = (containerHeight - sizePx).coerceAtLeast(0f)

        val nx = currentNormX
        val ny = currentNormY
        if (nx != null && ny != null) {
            initialized = true
            left = maxLeft * nx
            top = maxTop * ny
        } else if (!initialized) {
            initialized = true
            val margin = OverlayStyle.dp(context, 10f)
            val initLeft = (safeLeft + margin).coerceIn(0f, maxLeft)
            val initTop = (safeTop + margin).coerceIn(0f, maxTop)
            val initBottom = (safeBottom - margin).coerceIn(initTop + sizePx, containerHeight.toFloat())
            val availH = (initBottom - initTop - sizePx).coerceAtLeast(0f)
            left = initLeft
            top = initTop + availH * DEFAULT_TOP_RATIO
        }
        clampPosition()
        translationX = left
        translationY = top
    }

    fun reset() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        dragging = false
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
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
        fillPaint.color = when {
            isPanelOpen -> OverlayStyle.ACCENT_SOFT_FILL_COLOR
            pressed -> OverlayStyle.ACTIVE_FILL_COLOR
            else -> OverlayStyle.HOTBAR_INV_FILL_COLOR
        }
        borderPaint.color = when {
            isPanelOpen -> OverlayStyle.ACCENT_BORDER_COLOR
            pressed -> OverlayStyle.ACTIVE_BORDER_COLOR
            else -> OverlayStyle.OUTER_BORDER_COLOR
        }
        canvas.drawCircle(half, half, radius, fillPaint)
        canvas.drawCircle(half, half, radius, borderPaint)

        launcherIcon?.let { icon ->
            val iconHalf = (size * 0.28f).roundToInt().coerceAtLeast(1)
            val cx = half.roundToInt()
            val cy = half.roundToInt()
            icon.setBounds(cx - iconHalf, cy - iconHalf, cx + iconHalf, cy + iconHalf)
            icon.draw(canvas)
        }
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
                setPressedVisual(true)
                parent?.requestDisallowInterceptTouchEvent(true)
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

    private fun setPressedVisual(value: Boolean) {
        if (pressed == value) return
        pressed = value
        animate().cancel()
        val target = if (value) OverlayStyle.PRESSED_SCALE else 1f
        animate().scaleX(target).scaleY(target).setDuration(75L).start()
        invalidate()
    }

    private fun finishTouch(cancelled: Boolean) {
        val wasDragging = dragging
        activePointerId = MotionEvent.INVALID_POINTER_ID
        dragging = false
        setPressedVisual(false)
        parent?.requestDisallowInterceptTouchEvent(false)
        if (cancelled) return
        if (wasDragging) {
            val maxLeft = (containerW - sizePx).coerceAtLeast(0f)
            val maxTop = (containerH - sizePx).coerceAtLeast(0f)
            val nx = if (maxLeft > 0f) (left / maxLeft).coerceIn(0f, 1f) else 0f
            val ny = if (maxTop > 0f) (top / maxTop).coerceIn(0f, 1f) else 0f
            currentNormX = nx
            currentNormY = ny
            onPositionCommitted(nx, ny)
        } else {
            onToggleClicked()
        }
    }

    private fun clampPosition() {
        val maxLeft = (containerW - sizePx).coerceAtLeast(0f)
        val maxTop = (containerH - sizePx).coerceAtLeast(0f)
        left = left.coerceIn(0f, maxLeft)
        top = top.coerceIn(0f, maxTop)
    }

    private companion object {
        const val DEFAULT_TOP_RATIO = 0.035f
    }
}
