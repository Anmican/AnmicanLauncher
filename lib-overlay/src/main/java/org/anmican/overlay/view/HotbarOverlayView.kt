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
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.anmican.overlay.math.HotbarGestureEngine
import org.anmican.overlay.math.HotbarGestureEvent
import org.anmican.overlay.math.HotbarLayout
import org.anmican.overlay.math.RectFData
import org.anmican.overlay.model.HotbarConfig
import kotlin.math.roundToInt

/**
 * Transparent hotbar gesture overlay + adjacent Bedrock "..." inventory button.
 * Supports immediate tap-to-select, live horizontal slide across slots 1..9, double-tap same slot
 * to swap offhand, and stationary long-press to drop the held item.
 */
@SuppressLint("ViewConstructor")
class HotbarOverlayView(
    context: Context,
    private val config: HotbarConfig,
    iconProvider: OverlayIconProvider = BuiltInIconProvider,
    private val onSlotSelected: (Int) -> Unit,
    private val onOffhandRequested: () -> Unit,
    private val onDropRequested: () -> Unit,
    private val onInventoryClicked: () -> Unit,
) : View(context) {

    private val borderWidthPx = OverlayStyle.dp(context, OverlayStyle.BORDER_WIDTH_DP)
    private val invCornerRadiusPx = OverlayStyle.dp(context, OverlayStyle.INVENTORY_CORNER_DP)
    internal val touchSlopPx: Float = OverlayStyle.dp(context, 4f)
    private val moveSlopPx: Float = ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(touchSlopPx)
    private val inventoryIcon: Drawable? = iconProvider.resolve(context, "inventory")?.mutate()
    private val gestureEngine = HotbarGestureEngine()

    private val invFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val invBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
    }
    private val hairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = OverlayStyle.INNER_HAIRLINE_COLOR
    }
    private val flashFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = OverlayStyle.HOTBAR_FLASH_FILL_COLOR
    }
    private val flashBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx
        color = OverlayStyle.HOTBAR_FLASH_BORDER_COLOR
    }
    private val drawRect = RectF()
    private val innerRect = RectF()

    private var layout: HotbarLayout? = null
    private var originX = 0f
    private var originY = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var trackingInventory = false
    private var inventoryPressed = false
    private var flashingSlotIndex = -1

    private val clearFlashRunnable = Runnable {
        flashingSlotIndex = -1
        invalidate()
    }
    private val longPressRunnable = Runnable {
        dispatchGestureEvents(gestureEngine.onLongPressTimeout())
    }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun applyLayout(next: HotbarLayout?, originX: Float, originY: Float) {
        if (next != layout || this.originX != originX || this.originY != originY) {
            layout = next
            this.originX = originX
            this.originY = originY
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = layout ?: return

        val save = canvas.save()
        canvas.translate(-originX, -originY)

        val slot = current.slotRects.getOrNull(flashingSlotIndex)
        if (slot != null) {
            drawRect.set(slot.left, slot.top, slot.right, slot.bottom)
            canvas.drawRect(drawRect, flashFillPaint)
            canvas.drawRect(drawRect, flashBorderPaint)
        }

        if (config.showInventoryButton) {
            val inv = current.inventoryButtonRect
            val halfBorder = borderWidthPx / 2f
            drawRect.set(
                inv.left + halfBorder,
                inv.top + halfBorder,
                inv.right - halfBorder,
                inv.bottom - halfBorder,
            )
            innerRect.set(
                drawRect.left + halfBorder + 0.5f,
                drawRect.top + halfBorder + 0.5f,
                drawRect.right - halfBorder - 0.5f,
                drawRect.bottom - halfBorder - 0.5f,
            )
            invFillPaint.color = if (inventoryPressed) OverlayStyle.ACTIVE_FILL_COLOR else OverlayStyle.HOTBAR_INV_FILL_COLOR
            invBorderPaint.color = if (inventoryPressed) OverlayStyle.ACTIVE_BORDER_COLOR else OverlayStyle.OUTER_BORDER_COLOR
            canvas.drawRoundRect(drawRect, invCornerRadiusPx, invCornerRadiusPx, invFillPaint)
            canvas.drawRoundRect(drawRect, invCornerRadiusPx, invCornerRadiusPx, invBorderPaint)
            canvas.drawRoundRect(innerRect, 1f, 1f, hairlinePaint)

            inventoryIcon?.let { drawable ->
                val iconSize = (inv.width * 0.56f).roundToInt()
                val cx = ((inv.left + inv.right) / 2f).roundToInt()
                val cy = ((inv.top + inv.bottom) / 2f).roundToInt()
                val half = iconSize / 2
                drawable.setTint(if (inventoryPressed) OverlayStyle.ICON_ACTIVE_COLOR else OverlayStyle.ICON_COLOR)
                drawable.setBounds(cx - half, cy - half, cx + half, cy + half)
                drawable.draw(canvas)
            }
        }

        canvas.restoreToCount(save)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val current = layout ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x + originX
                val y = event.y + originY
                if (config.showInventoryButton && current.inventoryButtonRect.containsWithSlop(x, y)) {
                    activePointerId = event.getPointerId(0)
                    trackingInventory = true
                    inventoryPressed = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
                val hitSlot = current.slotRects.indexOfFirst { it.contains(x, y) }
                if (hitSlot >= 0) {
                    activePointerId = event.getPointerId(0)
                    trackingInventory = false
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val events = gestureEngine.onDown(hitSlot, x, y, SystemClock.uptimeMillis())
                    dispatchGestureEvents(events)
                    removeCallbacks(longPressRunnable)
                    postDelayed(longPressRunnable, gestureEngine.longPressTimeoutMs)
                    return true
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID || trackingInventory) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return false
                val x = event.getX(idx) + originX
                val y = event.getY(idx) + originY
                val hitSlot = findSlideSlot(current, x, y)
                val events = gestureEngine.onMove(hitSlot, x, y, moveSlopPx)
                if (events.isNotEmpty()) {
                    removeCallbacks(longPressRunnable)
                    dispatchGestureEvents(events)
                } else if (hitSlot == null) {
                    removeCallbacks(longPressRunnable)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                if (event.getPointerId(event.actionIndex) == activePointerId) {
                    val idx = event.actionIndex
                    finishTouch(
                        current,
                        event.getX(idx) + originX,
                        event.getY(idx) + originY,
                        cancelled = false,
                    )
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                val x = if (idx >= 0) event.getX(idx) + originX else -1f
                val y = if (idx >= 0) event.getY(idx) + originY else -1f
                finishTouch(current, x, y, cancelled = false)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                finishTouch(current, -1f, -1f, cancelled = true)
                return true
            }
        }
        return false
    }

    private fun findSlideSlot(current: HotbarLayout, x: Float, y: Float): Int? {
        if (y < current.barRect.top - touchSlopPx * 2f || y > current.barRect.bottom + touchSlopPx) {
            return null
        }
        val idx = current.slotRects.indexOfFirst { x >= it.left && x < it.right }
        return idx.takeIf { it >= 0 }
    }

    private fun dispatchGestureEvents(events: List<HotbarGestureEvent>) {
        events.forEach { gesture ->
            when (gesture) {
                is HotbarGestureEvent.SelectSlot -> {
                    triggerSlotFlash(gesture.slot - 1)
                    onSlotSelected(gesture.slot)
                }
                HotbarGestureEvent.SwapOffhand -> {
                    onOffhandRequested()
                }
                HotbarGestureEvent.DropItem -> {
                    onDropRequested()
                }
            }
        }
    }

    private fun finishTouch(current: HotbarLayout, x: Float, y: Float, cancelled: Boolean) {
        removeCallbacks(longPressRunnable)
        val wasInventory = trackingInventory
        val shouldInvokeInventory = !cancelled && wasInventory && inventoryPressed &&
            current.inventoryButtonRect.containsWithSlop(x, y)

        activePointerId = MotionEvent.INVALID_POINTER_ID
        trackingInventory = false
        if (inventoryPressed) {
            inventoryPressed = false
            invalidate()
        }
        parent?.requestDisallowInterceptTouchEvent(false)

        if (wasInventory) {
            if (shouldInvokeInventory) {
                onInventoryClicked()
            }
            return
        }

        if (cancelled) {
            gestureEngine.onCancel()
        } else {
            dispatchGestureEvents(gestureEngine.onUp(SystemClock.uptimeMillis()))
        }
    }

    private fun triggerSlotFlash(index: Int) {
        removeCallbacks(clearFlashRunnable)
        flashingSlotIndex = index
        invalidate()
        postDelayed(clearFlashRunnable, 120L)
    }

    private fun RectFData.containsWithSlop(x: Float, y: Float): Boolean =
        x >= left - touchSlopPx && x < right + touchSlopPx && y >= top - touchSlopPx && y < bottom + touchSlopPx

    fun reset() {
        removeCallbacks(clearFlashRunnable)
        removeCallbacks(longPressRunnable)
        gestureEngine.reset()
        activePointerId = MotionEvent.INVALID_POINTER_ID
        trackingInventory = false
        inventoryPressed = false
        flashingSlotIndex = -1
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }
}
