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
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt
import org.anmican.overlay.model.ResolvedAppearanceState
import org.anmican.overlay.model.ResolvedContent

/**
 * Non-interactive display widget for ACL 1.0 `text` widgets.
 * Always ignores touch events so pointers pass through directly to the underlying layers.
 */
@SuppressLint("ViewConstructor")
class OverlayTextView(
    context: Context,
    private val appearance: ResolvedAppearanceState,
    private val labelText: String,
) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val shapeRect = RectF()

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
    }

    private fun hasBoxDecoration(): Boolean =
        Color.alpha(appearance.backgroundColor) > 0 ||
            (appearance.borderWidthDp > 0f && Color.alpha(appearance.borderColor) > 0)

    fun measureWrapContent(): Pair<Int, Int> {
        val content = appearance.content as? ResolvedContent.Text
        if (content == null || labelText.isEmpty()) return 0 to 0
        textPaint.textSize = resolveFontSizePx(content.fontSizeSp)
        val lines = labelText.split('\n')
        val maxW = lines.maxOf { textPaint.measureText(it) }
        val fm = textPaint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val hasBox = hasBoxDecoration()
        val padH = if (hasBox) OverlayStyle.dp(context, 10f) else OverlayStyle.dp(context, 2f)
        val padV = if (hasBox) OverlayStyle.dp(context, 6f) else OverlayStyle.dp(context, 2f)
        val w = (maxW + padH * 2f).roundToInt().coerceAtLeast(1)
        val h = (lineH * lines.size + padV * 2f).roundToInt().coerceAtLeast(1)
        return w to h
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

        val borderPx = if (appearance.borderWidthDp > 0f) {
            OverlayStyle.dp(context, appearance.borderWidthDp).coerceAtLeast(1f)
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
        val cornerPx = OverlayStyle.dp(context, appearance.cornerRadiusDp.coerceAtLeast(0f)).coerceAtMost(maxRadius)

        if (Color.alpha(appearance.backgroundColor) > 0) {
            fillPaint.color = appearance.backgroundColor
            canvas.drawRoundRect(shapeRect, cornerPx, cornerPx, fillPaint)
        }

        if (borderPx > 0f && Color.alpha(appearance.borderColor) > 0) {
            borderPaint.strokeWidth = borderPx
            borderPaint.color = appearance.borderColor
            canvas.drawRoundRect(shapeRect, cornerPx, cornerPx, borderPaint)
        }

        val content = appearance.content as? ResolvedContent.Text ?: return
        if (labelText.isEmpty()) return

        textPaint.textSize = resolveFontSizePx(content.fontSizeSp)
        textPaint.color = content.textColor
        val lines = labelText.split('\n')
        val fm = textPaint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val totalH = lineH * lines.size
        val firstBaseline = shapeRect.centerY() - totalH / 2f - fm.ascent
        val cx = shapeRect.centerX()
        for (i in lines.indices) {
            canvas.drawText(lines[i], cx, firstBaseline + i * lineH, textPaint)
        }
    }

    private fun resolveFontSizePx(fontSizeSp: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            fontSizeSp.coerceIn(6f, 48f),
            context.resources.displayMetrics,
        )
}
