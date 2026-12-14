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
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt
import org.anmican.overlay.R
import org.anmican.overlay.model.ButtonShape
import org.anmican.overlay.model.ButtonStyle
import org.anmican.overlay.model.DefaultOverlayLayout
import org.anmican.overlay.model.NormalButtonData
import org.anmican.overlay.model.TextAlignment

/**
 * Native View + Canvas button rendering v12 [NormalButtonData] styles with optional vector icon
 * support (falling back to localized text when no icon is configured or resolved), plus a
 * built-in IME keyboard toggle factory.
 */
@SuppressLint("ViewConstructor")
class OverlayButtonView private constructor(
    context: Context,
    val buttonId: String,
    private val isToggleable: Boolean,
    private val isPenetrable: Boolean,
    private var styleConfig: ButtonStyle.StyleConfig,
    private var labelText: String,
    private val textAlignment: TextAlignment,
    private val textBold: Boolean,
    private val textItalic: Boolean,
    private val textUnderline: Boolean,
    iconDrawable: Drawable?,
    contentDesc: String,
) : View(context) {

    var onPressChanged: ((Boolean) -> Unit)? = null
    var onToggleChanged: ((Boolean) -> Unit)? = null
    var onButtonClick: (() -> Unit)? = null

    var isToggled: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var isAccentHighlighted: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val padPx = OverlayStyle.dp(context, 2f)
    private val accentRingPadPx = OverlayStyle.dp(context, 1f)
    private val icon: Drawable? = iconDrawable?.mutate()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val style = when {
            textBold && textItalic -> Typeface.BOLD_ITALIC
            textBold -> Typeface.BOLD
            textItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        typeface = Typeface.create(Typeface.DEFAULT, style)
        isUnderlineText = textUnderline
    }
    private val accentRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 2f)
        color = OverlayStyle.IME_ACCENT_RING_COLOR
    }

    private val shapePath = Path()
    private val ringPath = Path()
    private val shapeRect = RectF()
    private val ringRect = RectF()
    private val radii = FloatArray(8)

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var isPressedState = false

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        contentDescription = contentDesc
    }

    fun updateStyle(config: ButtonStyle.StyleConfig) {
        if (styleConfig != config) {
            styleConfig = config
            invalidate()
        }
    }

    fun measureWrapContent(minSizeDp: Float = 36f): Pair<Int, Int> {
        val fontSizePx = resolveFontSizePx(styleConfig.fontSize)
        textPaint.textSize = fontSizePx
        val padH = OverlayStyle.dp(context, 14f)
        val padV = OverlayStyle.dp(context, 10f)
        val contentW = if (icon != null) {
            OverlayStyle.dp(context, 22f)
        } else {
            textPaint.measureText(labelText.ifEmpty { " " })
        }
        val fm = textPaint.fontMetrics
        val contentH = if (icon != null) {
            OverlayStyle.dp(context, 22f)
        } else {
            fm.descent - fm.ascent
        }
        val minPx = OverlayStyle.dp(context, minSizeDp).roundToInt()
        val desiredW = maxOf(minPx, (contentW + padH * 2f + padPx * 2f).roundToInt())
        val desiredH = maxOf(minPx, (contentH + padV * 2f + padPx * 2f).roundToInt())
        return desiredW to desiredH
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val (wrapW, wrapH) = measureWrapContent()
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

        val highlighted = isPressedState || isToggled
        val masterAlpha = (if (highlighted) styleConfig.pressedAlpha else styleConfig.alpha).coerceIn(0f, 1f)
        val borderDp = if (highlighted) styleConfig.pressedBorderWidth.toFloat() else styleConfig.borderWidth.toFloat()
        val borderPx = if (borderDp > 0f) OverlayStyle.dp(context, borderDp * 0.75f).coerceAtLeast(1f) else 0f
        val halfBorder = borderPx / 2f

        shapeRect.set(
            padPx + halfBorder,
            padPx + halfBorder,
            (w - padPx - halfBorder).coerceAtLeast(padPx + halfBorder + 1f),
            (h - padPx - halfBorder).coerceAtLeast(padPx + halfBorder + 1f),
        )
        val maxRadius = minOf(shapeRect.width(), shapeRect.height()) / 2f
        val shape = if (highlighted) styleConfig.pressedBorderRadius else styleConfig.borderRadius
        fillRadii(shape, maxRadius)

        shapePath.reset()
        shapePath.addRoundRect(shapeRect, radii, Path.Direction.CW)

        if (isAccentHighlighted) {
            ringRect.set(
                padPx - accentRingPadPx,
                padPx - accentRingPadPx,
                w - padPx + accentRingPadPx,
                h - padPx + accentRingPadPx,
            )
            ringPath.reset()
            val ringMax = minOf(ringRect.width(), ringRect.height()) / 2f
            val ringRadii = FloatArray(8) { i -> (radii[i] + accentRingPadPx).coerceAtMost(ringMax) }
            ringPath.addRoundRect(ringRect, ringRadii, Path.Direction.CW)
            canvas.drawPath(ringPath, accentRingPaint)
        }

        val rawFill = when {
            isAccentHighlighted -> OverlayStyle.IME_ACCENT_FILL_COLOR
            highlighted -> styleConfig.pressedBackgroundColor
            else -> styleConfig.backgroundColor
        }
        fillPaint.color = scaleAlpha(rawFill, masterAlpha)
        canvas.drawPath(shapePath, fillPaint)

        if (borderPx > 0f || isAccentHighlighted) {
            val rawBorder = when {
                isAccentHighlighted -> OverlayStyle.IME_ACCENT_BORDER_COLOR
                highlighted -> styleConfig.pressedBorderColor
                else -> styleConfig.borderColor
            }
            borderPaint.strokeWidth = borderPx.coerceAtLeast(OverlayStyle.dp(context, 1.5f))
            borderPaint.color = scaleAlpha(rawBorder, masterAlpha)
            canvas.drawPath(shapePath, borderPaint)
        }

        val rawContent = when {
            isAccentHighlighted -> OverlayStyle.ICON_ACTIVE_COLOR
            highlighted -> styleConfig.pressedContentColor
            else -> styleConfig.contentColor
        }
        val tintedContent = scaleAlpha(rawContent, masterAlpha)

        if (icon != null) {
            val innerSize = minOf(shapeRect.width(), shapeRect.height())
            val iconSize = (innerSize * 0.54f).roundToInt().coerceAtLeast(1)
            val cx = shapeRect.centerX().roundToInt()
            val cy = shapeRect.centerY().roundToInt()
            val half = iconSize / 2
            icon.setTint(tintedContent)
            icon.setBounds(cx - half, cy - half, cx + half, cy + half)
            icon.draw(canvas)
        } else if (labelText.isNotEmpty()) {
            val fontSize = if (highlighted) styleConfig.pressedFontSize ?: styleConfig.fontSize else styleConfig.fontSize
            textPaint.textSize = resolveFontSizePx(fontSize)
            textPaint.color = tintedContent
            val innerPad = OverlayStyle.dp(context, 6f) + borderPx
            val textX = when (textAlignment) {
                TextAlignment.Left -> {
                    textPaint.textAlign = Paint.Align.LEFT
                    shapeRect.left + innerPad
                }
                TextAlignment.Center -> {
                    textPaint.textAlign = Paint.Align.CENTER
                    shapeRect.centerX()
                }
                TextAlignment.Right -> {
                    textPaint.textAlign = Paint.Align.RIGHT
                    shapeRect.right - innerPad
                }
            }
            val fm = textPaint.fontMetrics
            val baseline = shapeRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(labelText, textX, baseline, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || isPenetrable) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                setPressedVisual(true)
                if (!isToggleable) {
                    onPressChanged?.invoke(true)
                }
                return true
            }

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
                finishTouch(triggerAction = false)
                return true
            }
        }
        return false
    }

    private fun isInside(x: Float, y: Float): Boolean {
        val slop = OverlayStyle.dp(context, 8f)
        return x >= -slop && x <= width + slop && y >= -slop && y <= height + slop
    }

    private fun finishTouch(triggerAction: Boolean) {
        val wasPressed = isPressedState
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        setPressedVisual(false)

        if (!wasPressed) return
        if (isToggleable) {
            if (triggerAction) {
                isToggled = !isToggled
                onToggleChanged?.invoke(isToggled)
            }
        } else {
            onPressChanged?.invoke(false)
            if (triggerAction) {
                onButtonClick?.invoke()
            }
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
        val hadMomentaryPress = isPressedState && !isToggleable
        val hadToggle = isToggleable && isToggled
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
        if (isPressedState) {
            isPressedState = false
            invalidate()
        }
        if (hadToggle) {
            isToggled = false
            onToggleChanged?.invoke(false)
        }
        if (hadMomentaryPress) {
            onPressChanged?.invoke(false)
        }
    }

    private fun fillRadii(shape: ButtonShape, maxRadius: Float) {
        val tl = OverlayStyle.dp(context, shape.topStart.coerceAtLeast(0f)).coerceAtMost(maxRadius)
        val tr = OverlayStyle.dp(context, shape.topEnd.coerceAtLeast(0f)).coerceAtMost(maxRadius)
        val br = OverlayStyle.dp(context, shape.bottomEnd.coerceAtLeast(0f)).coerceAtMost(maxRadius)
        val bl = OverlayStyle.dp(context, shape.bottomStart.coerceAtLeast(0f)).coerceAtMost(maxRadius)
        radii[0] = tl
        radii[1] = tl
        radii[2] = tr
        radii[3] = tr
        radii[4] = br
        radii[5] = br
        radii[6] = bl
        radii[7] = bl
    }

    private fun resolveFontSizePx(fontSizeSp: Int?): Float {
        val sp = (fontSizeSp ?: 13).coerceIn(6, 30).toFloat()
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
    }

    private fun scaleAlpha(argb: Int, factor: Float): Int {
        val alpha = (Color.alpha(argb) * factor).roundToInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (alpha shl 24)
    }

    companion object {
        fun fromNormalButton(
            context: Context,
            data: NormalButtonData,
            styleConfig: ButtonStyle.StyleConfig,
            resolvedText: String,
            iconDrawable: Drawable?,
        ): OverlayButtonView = OverlayButtonView(
            context = context,
            buttonId = data.uuid,
            isToggleable = data.isToggleable,
            isPenetrable = data.isPenetrable,
            styleConfig = styleConfig,
            labelText = resolvedText,
            textAlignment = data.textAlignment,
            textBold = data.textBold,
            textItalic = data.textItalic,
            textUnderline = data.textUnderline,
            iconDrawable = iconDrawable,
            contentDesc = resolvedText.ifEmpty { data.icon ?: data.uuid },
        )

        fun createKeyboardToggle(
            context: Context,
            iconDrawable: Drawable?,
        ): OverlayButtonView {
            val corner = ButtonShape(
                topStart = OverlayStyle.SQUARE_CORNER_DP,
                topEnd = OverlayStyle.SQUARE_CORNER_DP,
                bottomEnd = OverlayStyle.SQUARE_CORNER_DP,
                bottomStart = OverlayStyle.SQUARE_CORNER_DP,
            )
            val style = DefaultOverlayLayout.FallbackButtonStyle.copy(
                borderRadius = corner,
                pressedBorderRadius = corner,
            )
            return OverlayButtonView(
                context = context,
                buttonId = "anmican-keyboard-toggle",
                isToggleable = false,
                isPenetrable = false,
                styleConfig = style,
                labelText = "IME",
                textAlignment = TextAlignment.Center,
                textBold = false,
                textItalic = false,
                textUnderline = false,
                iconDrawable = iconDrawable,
                contentDesc = context.getString(R.string.overlay_toggle_keyboard),
            )
        }
    }
}
