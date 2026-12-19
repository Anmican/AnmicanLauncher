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
import android.view.View

/**
 * Independent, non-interactive virtual cursor layer clipped strictly to the game surface bounds.
 * Renders whichever absolute `(surfaceX, surfaceY)` coordinate is actually dispatched to the game.
 */
@SuppressLint("ViewConstructor")
class FloatingCursorView(context: Context) : View(context) {

    private val arrowSizePx = OverlayStyle.dp(context, 18f)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 3.2f)
        strokeJoin = Paint.Join.ROUND
        color = 0x55000000
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xF5FFFFFF.toInt()
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = OverlayStyle.dp(context, 1.4f)
        strokeJoin = Paint.Join.ROUND
        color = 0xD912151C.toInt()
    }
    private val cursorPath = Path()

    var isCursorVisible: Boolean = false
        private set

    private var hasPosition = false
    private var surfaceX = 0f
    private var surfaceY = 0f
    private var clipLeft = 0f
    private var clipTop = 0f
    private var clipRight = 0f
    private var clipBottom = 0f

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = false
    }

    fun setCursorVisible(visible: Boolean) {
        if (isCursorVisible == visible) return
        isCursorVisible = visible
        invalidate()
    }

    fun setSurfaceBounds(offsetX: Float, offsetY: Float = 0f, width: Float, height: Float) {
        val left = offsetX.coerceAtLeast(0f)
        val top = offsetY.coerceAtLeast(0f)
        val right = left + width.coerceAtLeast(0f)
        val bottom = top + height.coerceAtLeast(0f)
        if (clipLeft == left && clipTop == top && clipRight == right && clipBottom == bottom) return
        clipLeft = left
        clipTop = top
        clipRight = right
        clipBottom = bottom
        if (isCursorVisible) invalidate()
    }

    fun setCursorPosition(surfaceX: Float, surfaceY: Float) {
        if (!surfaceX.isFinite() || !surfaceY.isFinite()) return
        if (hasPosition && this.surfaceX == surfaceX && this.surfaceY == surfaceY) return
        hasPosition = true
        this.surfaceX = surfaceX
        this.surfaceY = surfaceY
        if (isCursorVisible) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isCursorVisible || !hasPosition || clipRight <= clipLeft || clipBottom <= clipTop) return

        val save = canvas.save()
        canvas.clipRect(clipLeft, clipTop, clipRight, clipBottom)

        val x = (clipLeft + surfaceX).coerceIn(clipLeft, clipRight)
        val y = (clipTop + surfaceY).coerceIn(clipTop, clipBottom)
        val s = arrowSizePx
        cursorPath.reset()
        cursorPath.moveTo(x, y)
        cursorPath.lineTo(x, y + s)
        cursorPath.lineTo(x + s * 0.27f, y + s * 0.74f)
        cursorPath.lineTo(x + s * 0.49f, y + s * 1.11f)
        cursorPath.lineTo(x + s * 0.65f, y + s * 1.02f)
        cursorPath.lineTo(x + s * 0.43f, y + s * 0.65f)
        cursorPath.lineTo(x + s * 0.78f, y + s * 0.61f)
        cursorPath.close()

        canvas.drawPath(cursorPath, shadowPaint)
        canvas.drawPath(cursorPath, strokePaint)
        canvas.drawPath(cursorPath, fillPaint)
        canvas.restoreToCount(save)
    }
}
