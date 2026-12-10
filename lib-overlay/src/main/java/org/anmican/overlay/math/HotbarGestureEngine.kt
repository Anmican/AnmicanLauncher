/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.math

import kotlin.math.hypot

sealed interface HotbarGestureEvent {
    data class SelectSlot(val slot: Int) : HotbarGestureEvent
    data object SwapOffhand : HotbarGestureEvent
    data object DropItem : HotbarGestureEvent
}

/**
 * Pure JVM gesture state machine for the hotbar:
 * - Immediate slot selection on touch-down
 * - Live slot switching while sliding horizontally across slots
 * - Double-tap on the same slot without dragging -> swap offhand
 * - Stationary long-press on a slot -> drop item (and suppress double-tap)
 */
class HotbarGestureEngine(
    val doubleTapWindowMs: Long = 300L,
    val longPressTimeoutMs: Long = 420L,
) {
    private var active = false
    private var downSlot = -1
    private var currentSlot = -1
    private var downX = 0f
    private var downY = 0f
    private var movedBeyondSlop = false
    private var slidAcrossSlots = false
    private var longPressFired = false

    private var lastTapSlot = -1
    private var lastTapTimeMs = Long.MIN_VALUE

    fun onDown(slotIndex: Int, x: Float, y: Float, nowMs: Long): List<HotbarGestureEvent> {
        active = true
        downSlot = slotIndex
        currentSlot = slotIndex
        downX = x
        downY = y
        movedBeyondSlop = false
        slidAcrossSlots = false
        longPressFired = false
        return listOf(HotbarGestureEvent.SelectSlot(slotIndex + 1))
    }

    fun onMove(
        slotIndexOrNull: Int?,
        x: Float,
        y: Float,
        moveSlopPx: Float,
    ): List<HotbarGestureEvent> {
        if (!active) return emptyList()
        if (!movedBeyondSlop && hypot(x - downX, y - downY) > moveSlopPx) {
            movedBeyondSlop = true
        }
        if (slotIndexOrNull != null && slotIndexOrNull != currentSlot) {
            currentSlot = slotIndexOrNull
            slidAcrossSlots = true
            movedBeyondSlop = true
            return listOf(HotbarGestureEvent.SelectSlot(slotIndexOrNull + 1))
        }
        return emptyList()
    }

    fun onLongPressTimeout(): List<HotbarGestureEvent> {
        if (!active || movedBeyondSlop || longPressFired) return emptyList()
        longPressFired = true
        lastTapSlot = -1
        lastTapTimeMs = Long.MIN_VALUE
        return listOf(HotbarGestureEvent.DropItem)
    }

    fun onUp(nowMs: Long): List<HotbarGestureEvent> {
        if (!active) return emptyList()
        val tapSlot = downSlot
        val eligibleTap = !longPressFired && !slidAcrossSlots && !movedBeyondSlop
        clearActive()

        if (!eligibleTap) {
            lastTapSlot = -1
            lastTapTimeMs = Long.MIN_VALUE
            return emptyList()
        }

        if (lastTapSlot == tapSlot && lastTapTimeMs != Long.MIN_VALUE && nowMs - lastTapTimeMs <= doubleTapWindowMs) {
            lastTapSlot = -1
            lastTapTimeMs = Long.MIN_VALUE
            return listOf(HotbarGestureEvent.SwapOffhand)
        }

        lastTapSlot = tapSlot
        lastTapTimeMs = nowMs
        return emptyList()
    }

    fun onCancel() {
        clearActive()
        lastTapSlot = -1
        lastTapTimeMs = Long.MIN_VALUE
    }

    fun reset() {
        onCancel()
    }

    private fun clearActive() {
        active = false
        downSlot = -1
        currentSlot = -1
        movedBeyondSlop = false
        slidAcrossSlots = false
        longPressFired = false
    }
}
