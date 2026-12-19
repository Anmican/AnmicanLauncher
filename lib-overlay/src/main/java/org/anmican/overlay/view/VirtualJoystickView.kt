/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.math.JoystickDirection
import org.anmican.overlay.math.JoystickMath

/**
 * Bedrock-inspired virtual joystick for built-in launcher movement:
 * - Understated constant visual weight (no jarring whole-stick opacity flash on touch)
 * - 8-sector direction + configurable dead zone
 * - Only pulling straight forward past the outer ring reveals & triggers sprint/lock
 */
@SuppressLint("ViewConstructor")
class VirtualJoystickView(
    context: Context,
    diameterPx: Int,
    private val deadZoneRatio: Float = 0.22f,
    private val lockThreshold: Float = 0.28f,
    private val canLock: Boolean = true,
    iconProvider: OverlayIconProvider = BuiltInIconProvider,
    private val onStateChanged: (direction: JoystickDirection, locked: Boolean, analogX: Float, analogY: Float) -> Unit,
) : View(context) {

    private val thumbSizeRatio = 0.40f
    private var baseDiameterPx = diameterPx.coerceAtLeast(OverlayStyle.dp(context, 48f).roundToInt()).toFloat()
    private var baseRadiusPx = baseDiameterPx / 2f
    private var thumbRadiusPx = baseRadiusPx * thumbSizeRatio
    private var travelRadiusPx = (baseRadiusPx - thumbRadiusPx).coerceAtLeast(1f)
    private var deadZoneRadiusPx = baseRadiusPx * deadZoneRatio.coerceIn(0f, 0.9f)

    private val sprintHeadroomPx = OverlayStyle.dp(context, 48f)
    private val sidePaddingPx = OverlayStyle.dp(context, 8f)
    private val bottomPaddingPx = OverlayStyle.dp(context, 4f)
    private val hitSlopPx = OverlayStyle.dp(context, 10f)
    private val sprintBadgeRadiusPx = OverlayStyle.dp(context, 16f)

    private var sprintBadgeCenterOffsetPx = baseRadiusPx + OverlayStyle.dp(context, 24f)
    private var sprintRevealRadiusPx = baseRadiusPx + OverlayStyle.dp(context, 2f)
    private var sprintEngageRadiusPx = computeSprintEngageRadius(baseRadiusPx)
    private var sprintSnapOffsetYPx = travelRadiusPx + OverlayStyle.dp(context, 14f)

    private val sprintIcon: Drawable? = iconProvider.resolve(context, "sprint")?.mutate()

    private val baseFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val innerHairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = OverlayStyle.INNER_HAIRLINE_COLOR
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 1.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = OverlayStyle.CARDINAL_TICK_COLOR
    }
    private val thumbFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x268AB8FF
    }
    private val thumbBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val sprintFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sprintBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tickPath = Path()
    private val shapeRect = RectF()

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var thumbX = 0f
    private var thumbY = 0f
    private var sprintZoneVisible = false
    private var sprintLocked = false
    private var currentDirection = JoystickDirection.NONE

    private var lastSentDirection = JoystickDirection.NONE
    private var lastSentLocked = false
    private var lastSentX = 0f
    private var lastSentY = 0f
    private var returnAnimator: ValueAnimator? = null

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        contentDescription = context.getString(R.string.overlay_movement_joystick)
    }

    fun setDiameterPx(nextDiameterPx: Int) {
        val clamped = nextDiameterPx.coerceAtLeast(OverlayStyle.dp(context, 48f).roundToInt()).toFloat()
        if (clamped == baseDiameterPx) return
        baseDiameterPx = clamped
        recomputeGeometry()
        requestLayout()
        invalidate()
    }

    fun measureTotalSizePx(): Pair<Int, Int> {
        val desiredW = (baseDiameterPx + sidePaddingPx * 2f).roundToInt()
        val desiredH = (baseDiameterPx + sprintHeadroomPx + bottomPaddingPx).roundToInt()
        return desiredW to desiredH
    }

    private fun recomputeGeometry() {
        baseRadiusPx = baseDiameterPx / 2f
        thumbRadiusPx = (baseRadiusPx * thumbSizeRatio).coerceAtLeast(1f)
        travelRadiusPx = (baseRadiusPx - thumbRadiusPx).coerceAtLeast(1f)
        deadZoneRadiusPx = baseRadiusPx * deadZoneRatio.coerceIn(0f, 0.9f)
        sprintBadgeCenterOffsetPx = baseRadiusPx + OverlayStyle.dp(context, 24f)
        sprintRevealRadiusPx = baseRadiusPx + OverlayStyle.dp(context, 2f)
        sprintEngageRadiusPx = computeSprintEngageRadius(baseRadiusPx)
        sprintSnapOffsetYPx = travelRadiusPx + OverlayStyle.dp(context, 14f)
    }

    private fun computeSprintEngageRadius(radius: Float): Float {
        val thresholdPx = maxOf(OverlayStyle.dp(context, 8f), radius * lockThreshold.coerceIn(0f, 1f))
        return radius + thresholdPx
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val [desiredW, desiredH] = measureTotalSizePx()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec),
        )
    }

    private fun baseCenterX(): Float = width / 2f
    private fun baseCenterY(): Float = height - bottomPaddingPx - baseRadiusPx

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = baseCenterX()
        val cy = baseCenterY()
        val borderWidthPx = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)
        val baseCornerPx = baseDiameterPx * 0.5f

        baseFillPaint.color = OverlayStyle.JOYSTICK_FILL_COLOR
        shapeRect.set(
            cx - baseRadiusPx + borderWidthPx / 2f,
            cy - baseRadiusPx + borderWidthPx / 2f,
            cx + baseRadiusPx - borderWidthPx / 2f,
            cy + baseRadiusPx - borderWidthPx / 2f,
        )
        canvas.drawRoundRect(shapeRect, baseCornerPx, baseCornerPx, baseFillPaint)

        outerBorderPaint.strokeWidth = borderWidthPx
        outerBorderPaint.color = 0x2BFFFFFF
        canvas.drawRoundRect(shapeRect, baseCornerPx, baseCornerPx, outerBorderPaint)
        shapeRect.inset(borderWidthPx / 2f + 1f, borderWidthPx / 2f + 1f)
        canvas.drawRoundRect(shapeRect, (baseCornerPx - 1f).coerceAtLeast(0f), (baseCornerPx - 1f).coerceAtLeast(0f), innerHairlinePaint)

        drawCardinalChevrons(canvas, cx, cy)

        if (sprintZoneVisible) {
            val scy = cy - sprintBadgeCenterOffsetPx
            val badgeBorder = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)
            sprintFillPaint.color = if (sprintLocked) OverlayStyle.ACTIVE_FILL_COLOR else OverlayStyle.JOYSTICK_FILL_COLOR
            sprintBorderPaint.strokeWidth = badgeBorder
            sprintBorderPaint.color = if (sprintLocked) OverlayStyle.TEXT_PRIMARY_COLOR else 0x2BFFFFFF
            canvas.drawCircle(cx, scy, sprintBadgeRadiusPx - badgeBorder / 2f, sprintFillPaint)
            canvas.drawCircle(cx, scy, sprintBadgeRadiusPx - badgeBorder / 2f, sprintBorderPaint)
            sprintIcon?.let { icon ->
                val iconHalf = (sprintBadgeRadiusPx * 0.56f).roundToInt()
                icon.setTint(OverlayStyle.TEXT_PRIMARY_COLOR)
                icon.setBounds(
                    cx.roundToInt() - iconHalf,
                    scy.roundToInt() - iconHalf,
                    cx.roundToInt() + iconHalf,
                    scy.roundToInt() + iconHalf,
                )
                icon.draw(canvas)
            }
        }

        val tx = cx + thumbX
        val ty = cy + thumbY
        if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
            val haloExpand = OverlayStyle.dp(context, 4f)
            canvas.drawCircle(tx, ty, thumbRadiusPx + haloExpand, thumbHaloPaint)
        }
        val thumbCorner = thumbRadiusPx
        val thumbColor = when {
            sprintLocked -> 0x998AB8FF.toInt()
            sprintZoneVisible -> 0x80FFFFFF.toInt()
            else -> OverlayStyle.JOYSTICK_THUMB_FILL_COLOR
        }
        thumbFillPaint.color = thumbColor
        shapeRect.set(
            tx - thumbRadiusPx + borderWidthPx / 2f,
            ty - thumbRadiusPx + borderWidthPx / 2f,
            tx + thumbRadiusPx - borderWidthPx / 2f,
            ty + thumbRadiusPx - borderWidthPx / 2f,
        )
        canvas.drawRoundRect(shapeRect, thumbCorner, thumbCorner, thumbFillPaint)
        thumbBorderPaint.strokeWidth = borderWidthPx
        thumbBorderPaint.color = if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
            OverlayStyle.ACTIVE_BORDER_COLOR
        } else {
            OverlayStyle.JOYSTICK_THUMB_BORDER_COLOR
        }
        canvas.drawRoundRect(shapeRect, thumbCorner, thumbCorner, thumbBorderPaint)
    }

    private fun drawCardinalChevrons(canvas: Canvas, cx: Float, cy: Float) {
        val margin = OverlayStyle.dp(context, 9f)
        val arm = OverlayStyle.dp(context, 4f)
        val depth = OverlayStyle.dp(context, 3.2f)
        val r = (baseRadiusPx - margin).coerceAtLeast(depth + 2f)

        val northActive = currentDirection == JoystickDirection.NORTH ||
            currentDirection == JoystickDirection.NORTH_EAST ||
            currentDirection == JoystickDirection.NORTH_WEST
        val southActive = currentDirection == JoystickDirection.SOUTH ||
            currentDirection == JoystickDirection.SOUTH_EAST ||
            currentDirection == JoystickDirection.SOUTH_WEST
        val westActive = currentDirection == JoystickDirection.WEST ||
            currentDirection == JoystickDirection.NORTH_WEST ||
            currentDirection == JoystickDirection.SOUTH_WEST
        val eastActive = currentDirection == JoystickDirection.EAST ||
            currentDirection == JoystickDirection.NORTH_EAST ||
            currentDirection == JoystickDirection.SOUTH_EAST

        fun drawChevron(active: Boolean, build: (Path) -> Unit) {
            tickPath.reset()
            build(tickPath)
            tickPaint.color = if (active) OverlayStyle.ACTIVE_BORDER_COLOR else OverlayStyle.CARDINAL_TICK_COLOR
            canvas.drawPath(tickPath, tickPaint)
        }

        drawChevron(northActive) { p ->
            p.moveTo(cx - arm, cy - r + depth)
            p.lineTo(cx, cy - r)
            p.lineTo(cx + arm, cy - r + depth)
        }
        drawChevron(southActive) { p ->
            p.moveTo(cx - arm, cy + r - depth)
            p.lineTo(cx, cy + r)
            p.lineTo(cx + arm, cy + r - depth)
        }
        drawChevron(westActive) { p ->
            p.moveTo(cx - r + depth, cy - arm)
            p.lineTo(cx - r, cy)
            p.lineTo(cx - r + depth, cy + arm)
        }
        drawChevron(eastActive) { p ->
            p.moveTo(cx + r - depth, cy - arm)
            p.lineTo(cx + r, cy)
            p.lineTo(cx + r - depth, cy + arm)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = event.x - baseCenterX()
                val dy = event.y - baseCenterY()
                if (hypot(dx, dy) > baseRadiusPx + hitSlopPx) {
                    return false
                }
                returnAnimator?.cancel()
                activePointerId = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                if (hypot(dx, dy) >= deadZoneRadiusPx) {
                    updateFromTouch(dx, dy)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                updateFromTouch(event.getX(idx) - baseCenterX(), event.getY(idx) - baseCenterY())
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) == activePointerId) {
                    releaseStick(animate = true)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                releaseStick(animate = true)
                return true
            }
        }
        return false
    }

    private fun updateFromTouch(dx: Float, dy: Float) {
        val sample = JoystickMath.evaluate(
            dx = dx,
            dy = dy,
            travelRadius = travelRadiusPx,
            sprintRevealRadius = sprintRevealRadiusPx,
            sprintEngageRadius = sprintEngageRadiusPx,
            sprintSnapOffsetY = sprintSnapOffsetYPx,
            sprintEnabled = canLock,
            deadZoneRadius = deadZoneRadiusPx,
        )
        thumbX = sample.thumbX
        thumbY = sample.thumbY
        sprintZoneVisible = sample.sprintZoneVisible
        sprintLocked = sample.sprinting
        currentDirection = sample.direction
        emitStateIfChanged(sample.direction, sample.sprinting, sample.normalizedX, sample.normalizedY)
        invalidate()
    }

    private fun releaseStick(animate: Boolean) {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        sprintZoneVisible = false
        sprintLocked = false
        currentDirection = JoystickDirection.NONE
        emitStateIfChanged(JoystickDirection.NONE, false, 0f, 0f)

        returnAnimator?.cancel()
        if (!animate || (thumbX == 0f && thumbY == 0f)) {
            thumbX = 0f
            thumbY = 0f
            invalidate()
            return
        }
        val startX = thumbX
        val startY = thumbY
        returnAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 140L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val fraction = anim.animatedValue as Float
                thumbX = startX * fraction
                thumbY = startY * fraction
                invalidate()
            }
            start()
        }
    }

    private fun emitStateIfChanged(
        direction: JoystickDirection,
        locked: Boolean,
        x: Float,
        y: Float,
    ) {
        if (direction != lastSentDirection || locked != lastSentLocked || x != lastSentX || y != lastSentY) {
            lastSentDirection = direction
            lastSentLocked = locked
            lastSentX = x
            lastSentY = y
            onStateChanged(direction, locked, x, y)
        }
    }

    fun reset() {
        if (activePointerId != MotionEvent.INVALID_POINTER_ID ||
            thumbX != 0f ||
            thumbY != 0f ||
            sprintZoneVisible ||
            currentDirection != JoystickDirection.NONE
        ) {
            releaseStick(animate = false)
        }
    }

    override fun onDetachedFromWindow() {
        returnAnimator?.cancel()
        returnAnimator = null
        reset()
        super.onDetachedFromWindow()
    }
}
