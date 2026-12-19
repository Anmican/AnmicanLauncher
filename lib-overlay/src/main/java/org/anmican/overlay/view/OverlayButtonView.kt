/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.model.ResolvedAclWidget
import org.anmican.overlay.model.ResolvedAppearanceState
import org.anmican.overlay.model.ResolvedContent

/**
 * Native View + Canvas button rendering ACL 1.0 `button` widgets with separate normal/pressed
 * appearance states (text, SVG icon with optional tint, or empty surface), plus a built-in IME
 * keyboard toggle factory.
 */
@SuppressLint("ViewConstructor")
class OverlayButtonView private constructor(
    context: Context,
    val buttonId: String,
    private val normalState: ResolvedAppearanceState,
    private val pressedState: ResolvedAppearanceState,
    private val normalText: String,
    private val pressedText: String,
    normalIconDrawable: Drawable?,
    pressedIconDrawable: Drawable?,
    contentDesc: String,
) : View(context) {

    var onPressChanged: ((Boolean) -> Unit)? = null
    var onButtonClick: (() -> Unit)? = null

    var isAccentHighlighted: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val accentRingPadPx = OverlayStyle.dp(context, 1.5f)
    private val normalIcon: Drawable? = normalIconDrawable?.mutate()
    private val pressedIcon: Drawable? = pressedIconDrawable?.mutate()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val accentRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 2f)
        color = OverlayStyle.IME_ACCENT_RING_COLOR
    }

    private val shapeRect = RectF()
    private val ringRect = RectF()

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var isPressedState = false

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        contentDescription = contentDesc
    }

    fun measureWrapContent(minSizeDp: Float = 0f): Pair<Int, Int> {
        val (normalW, normalH) = measureStateContent(normalState, normalText)
        val (pressedW, pressedH) = measureStateContent(pressedState, pressedText)
        val padH = OverlayStyle.dp(context, 14f)
        val padV = OverlayStyle.dp(context, 10f)
        val minPx = OverlayStyle.dp(context, minSizeDp).roundToInt()
        val desiredW = maxOf(minPx, (maxOf(normalW, pressedW) + padH * 2f).roundToInt())
        val desiredH = maxOf(minPx, (maxOf(normalH, pressedH) + padV * 2f).roundToInt())
        return desiredW.coerceAtLeast(1) to desiredH.coerceAtLeast(1)
    }

    private fun measureStateContent(state: ResolvedAppearanceState, label: String): Pair<Float, Float> =
        when (val content = state.content) {
            is ResolvedContent.Text -> {
                textPaint.textSize = resolveFontSizePx(content.fontSizeSp)
                val lines = label.ifEmpty { " " }.split('\n')
                val maxW = lines.maxOf { textPaint.measureText(it) }
                val fm = textPaint.fontMetrics
                val lineH = fm.descent - fm.ascent
                maxW to (lineH * lines.size)
            }
            is ResolvedContent.Icon -> {
                val iconPx = OverlayStyle.dp(context, 24f)
                iconPx to iconPx
            }
            ResolvedContent.None -> {
                val base = OverlayStyle.dp(context, 24f)
                base to base
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val [wrapW, wrapH] = measureWrapContent()
        setMeasuredDimension(
            resolveSize(wrapW, widthMeasureSpec),
            resolveSize(wrapH, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val state = if (isPressedState) pressedState else normalState
        val label = if (isPressedState) pressedText else normalText
        val icon = if (isPressedState) pressedIcon else normalIcon

        val borderPx = if (state.borderWidthDp > 0f) {
            OverlayStyle.dp(context, state.borderWidthDp).coerceAtLeast(1f)
        } else {
            0f
        }
        val halfBorder = borderPx / 2f
        shapeRect.set(
            halfBorder,
            halfBorder,
            (w - halfBorder).coerceAtLeast(halfBorder + 1f),
            (h - halfBorder).coerceAtLeast(halfBorder + 1f),
        )
        val maxRadius = minOf(shapeRect.width(), shapeRect.height()) / 2f
        val cornerPx = OverlayStyle.dp(context, state.cornerRadiusDp.coerceAtLeast(0f)).coerceAtMost(maxRadius)

        if (isAccentHighlighted) {
            ringRect.set(
                accentRingPadPx,
                accentRingPadPx,
                (w - accentRingPadPx).coerceAtLeast(accentRingPadPx + 1f),
                (h - accentRingPadPx).coerceAtLeast(accentRingPadPx + 1f),
            )
            val ringMax = minOf(ringRect.width(), ringRect.height()) / 2f
            canvas.drawRoundRect(
                ringRect,
                (cornerPx + accentRingPadPx).coerceAtMost(ringMax),
                (cornerPx + accentRingPadPx).coerceAtMost(ringMax),
                accentRingPaint,
            )
        }

        val fillColor = if (isAccentHighlighted) OverlayStyle.IME_ACCENT_FILL_COLOR else state.backgroundColor
        if (Color.alpha(fillColor) > 0) {
            fillPaint.color = fillColor
            canvas.drawRoundRect(shapeRect, cornerPx, cornerPx, fillPaint)
        }

        if (borderPx > 0f || isAccentHighlighted) {
            val strokeColor = if (isAccentHighlighted) OverlayStyle.IME_ACCENT_BORDER_COLOR else state.borderColor
            if (Color.alpha(strokeColor) > 0) {
                borderPaint.strokeWidth = if (borderPx > 0f) {
                    borderPx
                } else {
                    OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)
                }
                borderPaint.color = strokeColor
                canvas.drawRoundRect(shapeRect, cornerPx, cornerPx, borderPaint)
            }
        }

        when (val content = state.content) {
            is ResolvedContent.Text -> {
                if (label.isNotEmpty()) {
                    textPaint.textSize = resolveFontSizePx(content.fontSizeSp)
                    textPaint.color = if (isAccentHighlighted) OverlayStyle.ICON_ACTIVE_COLOR else content.textColor
                    val lines = label.split('\n')
                    val fm = textPaint.fontMetrics
                    val lineH = fm.descent - fm.ascent
                    val totalH = lineH * lines.size
                    val firstBaseline = shapeRect.centerY() - totalH / 2f - fm.ascent
                    val cx = shapeRect.centerX()
                    for (i in lines.indices) {
                        canvas.drawText(lines[i], cx, firstBaseline + i * lineH, textPaint)
                    }
                }
            }

            is ResolvedContent.Icon -> {
                if (icon != null) {
                    val sw = shapeRect.width()
                    val sh = shapeRect.height()
                    val ratioX = if (sw > sh * 1.15f) 0.62f else 0.50f
                    val ratioY = if (sh > sw * 1.15f) 0.62f else 0.50f
                    val iconW = (sw * ratioX).roundToInt().coerceAtLeast(1)
                    val iconH = (sh * ratioY).roundToInt().coerceAtLeast(1)
                    val cx = shapeRect.centerX().roundToInt()
                    val cy = shapeRect.centerY().roundToInt()
                    val halfW = iconW / 2
                    val halfH = iconH / 2
                    val tint = if (isAccentHighlighted) OverlayStyle.ICON_ACTIVE_COLOR else content.iconColor
                    if (icon is SvgIconDrawable) {
                        icon.setExplicitTint(tint)
                    } else if (tint != null) {
                        icon.setTint(tint)
                    }
                    icon.setBounds(cx - halfW, cy - halfH, cx + (iconW - halfW), cy + (iconH - halfH))
                    icon.draw(canvas)
                }
            }

            ResolvedContent.None -> Unit
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                setPressedVisual(true)
                onPressChanged?.invoke(true)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> return activePointerId != MotionEvent.INVALID_POINTER_ID

            MotionEvent.ACTION_MOVE -> return activePointerId != MotionEvent.INVALID_POINTER_ID

            MotionEvent.ACTION_POINTER_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    val idx = event.actionIndex
                    finishTouch(isInside(event.getX(idx), event.getY(idx)))
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                val inside = idx >= 0 && isInside(event.getX(idx), event.getY(idx))
                finishTouch(inside)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                finishTouch(triggerClick = false)
                return true
            }
        }
        return false
    }

    private fun isInside(x: Float, y: Float): Boolean {
        val slop = OverlayStyle.dp(context, 8f)
        return x >= -slop && x <= width + slop && y >= -slop && y <= height + slop
    }

    private fun finishTouch(triggerClick: Boolean) {
        val wasPressed = isPressedState
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        setPressedVisual(false)

        if (!wasPressed) return
        onPressChanged?.invoke(false)
        if (triggerClick) {
            onButtonClick?.invoke()
        }
    }

    private fun setPressedVisual(pressed: Boolean) {
        if (isPressedState == pressed) return
        isPressedState = pressed
        animate().cancel()
        val targetScale = if (pressed) OverlayStyle.PRESSED_SCALE else 1f
        animate().scaleX(targetScale).scaleY(targetScale).setDuration(75L).start()
        invalidate()
    }

    fun reset() {
        val hadPress = isPressedState
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
        if (isPressedState) {
            isPressedState = false
            invalidate()
        }
        if (hadPress) {
            onPressChanged?.invoke(false)
        }
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }

    private fun resolveFontSizePx(fontSizeSp: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            fontSizeSp.coerceIn(6f, 48f),
            context.resources.displayMetrics,
        )

    companion object {
        fun fromAclButton(
            context: Context,
            widget: ResolvedAclWidget.Button,
            normalText: String,
            pressedText: String,
            normalIcon: Drawable?,
            pressedIcon: Drawable?,
        ): OverlayButtonView = OverlayButtonView(
            context = context,
            buttonId = widget.sourceId,
            normalState = widget.normal,
            pressedState = widget.pressed,
            normalText = normalText,
            pressedText = pressedText,
            normalIconDrawable = normalIcon,
            pressedIconDrawable = pressedIcon,
            contentDesc = normalText.ifEmpty { widget.sourceId },
        )

        fun createKeyboardToggle(
            context: Context,
            iconDrawable: Drawable?,
        ): OverlayButtonView {
            val normal = ResolvedAppearanceState(
                backgroundColor = OverlayStyle.HOTBAR_INV_FILL_COLOR,
                cornerRadiusDp = OverlayStyle.RADIUS_CONTROL_DP,
                borderColor = OverlayStyle.OUTER_BORDER_COLOR,
                borderWidthDp = OverlayStyle.BORDER_WIDTH_DP,
                content = ResolvedContent.Icon(assetPath = "keyboard", iconColor = OverlayStyle.ICON_COLOR),
            )
            val pressed = normal.copy(
                backgroundColor = OverlayStyle.ACTIVE_FILL_COLOR,
                borderColor = OverlayStyle.ACTIVE_BORDER_COLOR,
                content = ResolvedContent.Icon(assetPath = "keyboard", iconColor = OverlayStyle.ICON_ACTIVE_COLOR),
            )
            return OverlayButtonView(
                context = context,
                buttonId = "builtin:keyboard-toggle",
                normalState = normal,
                pressedState = pressed,
                normalText = "",
                pressedText = "",
                normalIconDrawable = iconDrawable,
                pressedIconDrawable = iconDrawable,
                contentDesc = context.getString(R.string.overlay_toggle_keyboard),
            )
        }
    }
}
