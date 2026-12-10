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
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import org.anmican.overlay.model.ButtonShape
import org.anmican.overlay.model.ButtonStyle
import org.anmican.overlay.model.TextAlignment
import org.anmican.overlay.model.TextBoxData
import kotlin.math.roundToInt

/**
 * Non-interactive display widget for v12 `textBoxes`. Always ignores touch events so
 * pointers pass through directly to the underlying game surface.
 */
@SuppressLint("ViewConstructor")
class OverlayTextBoxView(
    context: Context,
    val boxId: String,
    private var styleConfig: ButtonStyle.StyleConfig,
    private val labelText: String,
    private val textAlignment: TextAlignment,
    textBold: Boolean,
    textItalic: Boolean,
    textUnderline: Boolean,
) : View(context) {

    private val padPx = OverlayStyle.dp(context, 2f)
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

    private val shapePath = Path()
    private val shapeRect = RectF()
    private val radii = FloatArray(8)

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
    }

    fun updateStyle(config: ButtonStyle.StyleConfig) {
        if (styleConfig != config) {
            styleConfig = config
            invalidate()
        }
    }

    fun measureWrapContent(): Pair<Int, Int> {
        textPaint.textSize = resolveFontSizePx(styleConfig.fontSize)
        val padH = OverlayStyle.dp(context, 10f)
        val padV = OverlayStyle.dp(context, 6f)
        val fm = textPaint.fontMetrics
        val w = (textPaint.measureText(labelText.ifEmpty { " " }) + padH * 2f + padPx * 2f).roundToInt()
        val h = ((fm.descent - fm.ascent) + padV * 2f + padPx * 2f).roundToInt()
        return w.coerceAtLeast(1) to h.coerceAtLeast(1)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val (wrapW, wrapH) = measureWrapContent()
        setMeasuredDimension(
            resolveSize(wrapW, widthMeasureSpec),
            resolveSize(wrapH, heightMeasureSpec),
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val masterAlpha = styleConfig.alpha.coerceIn(0f, 1f)
        val borderDp = styleConfig.borderWidth.toFloat()
        val borderPx = if (borderDp > 0f) OverlayStyle.dp(context, borderDp * 0.75f).coerceAtLeast(1f) else 0f
        val halfBorder = borderPx / 2f

        shapeRect.set(
            padPx + halfBorder,
            padPx + halfBorder,
            (w - padPx - halfBorder).coerceAtLeast(padPx + halfBorder + 1f),
            (h - padPx - halfBorder).coerceAtLeast(padPx + halfBorder + 1f),
        )
        val maxRadius = minOf(shapeRect.width(), shapeRect.height()) / 2f
        fillRadii(styleConfig.borderRadius, maxRadius)

        shapePath.reset()
        shapePath.addRoundRect(shapeRect, radii, Path.Direction.CW)

        fillPaint.color = scaleAlpha(styleConfig.backgroundColor, masterAlpha)
        canvas.drawPath(shapePath, fillPaint)

        if (borderPx > 0f) {
            borderPaint.strokeWidth = borderPx
            borderPaint.color = scaleAlpha(styleConfig.borderColor, masterAlpha)
            canvas.drawPath(shapePath, borderPaint)
        }

        if (labelText.isNotEmpty()) {
            textPaint.textSize = resolveFontSizePx(styleConfig.fontSize)
            textPaint.color = scaleAlpha(styleConfig.contentColor, masterAlpha)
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
        fun fromTextBoxData(
            context: Context,
            data: TextBoxData,
            styleConfig: ButtonStyle.StyleConfig,
            resolvedText: String,
        ): OverlayTextBoxView = OverlayTextBoxView(
            context = context,
            boxId = data.uuid,
            styleConfig = styleConfig,
            labelText = resolvedText,
            textAlignment = data.textAlignment,
            textBold = data.textBold,
            textItalic = data.textItalic,
            textUnderline = data.textUnderline,
        )
    }
}
