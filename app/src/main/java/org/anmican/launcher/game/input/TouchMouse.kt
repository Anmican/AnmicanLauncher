/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.input

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Touch gesture state machine; coordinates/timing are supplied by the Android adapter.
 *
 * @param scrollStep finger travel (px) per wheel notch for the in-game hotbar swipe.
 * @param lookScale multiplier from finger pixels to relative mouse counts.
 * @param flingMinVelocity menu inertia starts above this release speed (px/ms).
 * @param flingMaxVelocity menu inertia speed cap (px/ms).
 */
internal class TouchMouse(
    private val slop: Float,
    holdTimeout: Long,
    private val scrollStep: Float,
    lookScale: Float = 1f,
    private val flingMinVelocity: Float = Float.POSITIVE_INFINITY,
    private val flingMaxVelocity: Float = Float.POSITIVE_INFINITY,
    private val emit: (buttons: Int, action: Int, x: Float, y: Float, relative: Boolean) -> Unit,
) {
    data class Finger(val id: Int, val x: Float, val y: Float)
    private enum class Gesture { IDLE, SINGLE, DOUBLE, SUPPRESSED }
    private class Sample(val time: Long, val position: Float)

    init {
        require(slop >= 0 && holdTimeout > 0 && scrollStep > 0 && lookScale.isFinite() && lookScale > 0f)
        require(flingMinVelocity > 0 && flingMaxVelocity >= flingMinVelocity)
    }

    var holdTimeout: Long = holdTimeout
        set(value) {
            require(value > 0)
            field = value
        }

    var lookScale: Float = lookScale
        set(value) {
            require(value.isFinite() && value > 0f)
            field = value
        }

    /** Finger travel (px) per wheel notch in menus; tracks the game's GUI scale. */
    var menuScrollStep: Float = scrollStep
        set(value) {
            require(value > 0)
            field = value
        }

    private var gesture = Gesture.IDLE
    private var relative = false
    private var first = -1
    private var second = -1
    private var startX = 0f
    private var startY = 0f
    private var x = 0f
    private var y = 0f
    private var startedAt = 0L
    private var dragging = false
    private var buttons = 0
    private var scrolling = false
    private var scrollRemainder = 0f
    private val scrollSamples = ArrayDeque<Sample>()
    private var flingVelocity = 0f
    private var flingTime = 0L
    private var flingRemainder = 0f

    val longPressDeadline: Long?
        get() = if (gesture == Gesture.SINGLE && !dragging && buttons == 0) startedAt + holdTimeout else null

    val hasActiveGesture: Boolean
        get() = gesture == Gesture.SINGLE || gesture == Gesture.DOUBLE

    /** Menu scroll inertia is running; the adapter should keep calling [fling]. */
    val isFlinging: Boolean
        get() = flingVelocity != 0f

    fun event(action: Int, changedId: Int, fingers: List<Finger>, time: Long, relative: Boolean) {
        if (action == CANCEL) {
            cancel(); return
        }
        if (action == DOWN) {
            cancel()
            if (fingers.size != 1) {
                gesture = Gesture.SUPPRESSED; return
            }
            val finger = fingers.single()
            gesture = Gesture.SINGLE
            this.relative = relative
            first = finger.id
            if (!relative) {
                startX = finger.x
                startY = finger.y
            }
            x = finger.x
            y = finger.y
            startedAt = time
            dragging = false
            if (!relative) emit(0, MOVE, finger.x, finger.y, false)
            return
        }
        if (!checkMode(relative) || gesture == Gesture.IDLE || gesture == Gesture.SUPPRESSED) {
            if (action == UP) reset()
            return
        }
        when (action) {
            POINTER_DOWN -> {
                releaseButton()
                if (gesture != Gesture.SINGLE || fingers.size != 2) {
                    gesture = Gesture.SUPPRESSED
                    return
                }
                second = fingers.firstOrNull { it.id != first }?.id ?: run { cancel(); return }
                gesture = Gesture.DOUBLE
                val center = center(fingers) ?: run { cancel(); return }
                startX = center.first
                startY = center.second
                x = startX
                y = startY
                scrolling = false
                scrollRemainder = 0f
                scrollSamples.clear()
                if (!relative) {
                    recordSample(time, startY)
                    emit(0, MOVE, startX, startY, false)
                }
            }

            MOVE -> when (gesture) {
                Gesture.SINGLE -> fingers.firstOrNull { it.id == first }?.let { move(it) }
                    ?: suppress()

                Gesture.DOUBLE -> moveDouble(fingers, time)
                else -> Unit
            }

            POINTER_UP, UP -> {
                if (gesture == Gesture.DOUBLE) {
                    moveDouble(fingers, time)
                    // Hotbar swipes stay discrete; only menu lists get inertia.
                    val velocity = if (scrolling && !relative) releaseVelocity(time) else 0f
                    val remainder = scrollRemainder
                    suppress()
                    startFling(velocity, remainder, time)
                } else if (gesture == Gesture.SINGLE && changedId == first) {
                    val finger = fingers.firstOrNull { it.id == first }
                    if (finger != null) {
                        move(finger)
                        longPress(time, relative)
                        if (buttons == 0 && !dragging) press(if (relative) RIGHT else LEFT)
                    }
                    releaseButton()
                    gesture = Gesture.SUPPRESSED
                }
                if (action == UP) reset()
            }
        }
    }

    /** Called by a real timer, so a stationary long press does not need MOVE events. */
    fun longPress(time: Long, relative: Boolean) {
        if (!checkMode(relative)) return
        val deadline = longPressDeadline ?: return
        if (time >= deadline) press(if (relative) LEFT else RIGHT)
    }

    /** Advances menu scroll inertia; called by the adapter's frame timer. */
    fun fling(time: Long, relative: Boolean) {
        if (!isFlinging) return
        // Closing the menu (mouse lock) must not leak wheel notches into the hotbar.
        if (relative) {
            stopFling(); return
        }
        val elapsed = time - flingTime
        if (elapsed <= 0) return
        flingTime = time
        // Exact integral of exponential decay over the frame, independent of frame rate.
        val decay = exp(-elapsed / FLING_DECAY_MS)
        flingRemainder += flingVelocity * FLING_DECAY_MS * (1 - decay)
        flingVelocity *= decay
        flingRemainder = emitScroll(flingRemainder, menuScrollStep, menu = true)
        if (abs(flingVelocity) < flingMinVelocity * FLING_STOP_FRACTION) stopFling()
    }

    private fun move(finger: Finger) {
        if (relative) {
            var dx = finger.x - x
            var dy = finger.y - y
            if (!dragging) {
                val distance = hypot(dx, dy)
                if (distance <= slop) return
                val fraction = (distance - slop) / distance
                dx *= fraction
                dy *= fraction
                dragging = true
            }
            if (dx != 0f || dy != 0f) emit(buttons, MOVE, dx * lookScale, dy * lookScale, true)
        } else {
            if (!dragging && hypot(finger.x - startX, finger.y - startY) > slop) {
                dragging = true
                if (buttons == 0) press(LEFT)
            }
            if (finger.x != x || finger.y != y) emit(buttons, MOVE, finger.x, finger.y, false)
        }
        x = finger.x
        y = finger.y
    }

    private fun center(fingers: List<Finger>): Pair<Float, Float>? {
        val a = fingers.firstOrNull { it.id == first } ?: return null
        val b = fingers.firstOrNull { it.id == second } ?: return null
        return (a.x + b.x) / 2 to (a.y + b.y) / 2
    }

    private fun moveDouble(fingers: List<Finger>, time: Long) {
        val (cx, cy) = center(fingers) ?: run { suppress(); return }
        if (!relative) recordSample(time, cy)
        val primary = if (relative) cx else cy
        val startPrimary = if (relative) startX else startY
        val lastPrimary = if (relative) x else y
        val crossDelta = if (relative) cy - startY else cx - startX
        val totalDelta = primary - startPrimary
        if (!scrolling && abs(totalDelta) > slop && abs(totalDelta) > abs(crossDelta) * 1.2f) {
            scrolling = true
            scrollRemainder = totalDelta
        } else if (scrolling) {
            scrollRemainder += primary - lastPrimary
        }
        if (scrolling) {
            scrollRemainder = emitScroll(
                scrollRemainder,
                if (relative) scrollStep else menuScrollStep,
                menu = !relative,
            )
        }
        x = cx
        y = cy
    }

    /** Emits whole wheel notches for [remainder] px of travel and returns the leftover. */
    private fun emitScroll(remainder: Float, step: Float, menu: Boolean): Float {
        val steps = (remainder / step).toInt()
        // Menu content follows the fingers. Swiping right in-game advances the hotbar.
        val wheelSteps = if (menu) steps else -steps
        repeat(abs(wheelSteps)) { emit(0, SCROLL, 0f, if (wheelSteps > 0) 1f else -1f, false) }
        return remainder - steps * step
    }

    private fun recordSample(time: Long, position: Float) {
        scrollSamples.addLast(Sample(time, position))
        while (scrollSamples.first().time < time - VELOCITY_WINDOW_MS) scrollSamples.removeFirst()
    }

    /** Average speed over the last window; a finger that paused before lifting yields 0. */
    private fun releaseVelocity(time: Long): Float {
        while (scrollSamples.isNotEmpty() && scrollSamples.first().time < time - VELOCITY_WINDOW_MS) {
            scrollSamples.removeFirst()
        }
        if (scrollSamples.size < 2) return 0f
        val oldest = scrollSamples.first()
        val newest = scrollSamples.last()
        val elapsed = newest.time - oldest.time
        return if (elapsed > 0) (newest.position - oldest.position) / elapsed else 0f
    }

    private fun startFling(velocity: Float, remainder: Float, time: Long) {
        if (abs(velocity) < flingMinVelocity) return
        flingVelocity = velocity.coerceIn(-flingMaxVelocity, flingMaxVelocity)
        flingRemainder = remainder
        flingTime = time
    }

    private fun stopFling() {
        flingVelocity = 0f
        flingRemainder = 0f
    }

    private fun press(button: Int) {
        buttons = button
        emit(buttons, DOWN, if (relative) 0f else x, if (relative) 0f else y, relative)
    }

    private fun releaseButton() {
        if (buttons != 0) emit(
            0,
            UP,
            if (relative) 0f else x,
            if (relative) 0f else y,
            relative
        )
        buttons = 0
    }

    private fun checkMode(relative: Boolean): Boolean {
        if (gesture != Gesture.IDLE && this.relative != relative) {
            suppress(); return false
        }
        return true
    }

    private fun suppress() {
        releaseButton()
        gesture = Gesture.SUPPRESSED
    }

    /** Ends the current gesture but lets a released menu fling keep coasting. */
    private fun reset() {
        releaseButton()
        gesture = Gesture.IDLE
        first = -1
        second = -1
        scrollRemainder = 0f
        scrollSamples.clear()
    }

    /** Ends everything, including inertia (new touch, pause, focus loss, hardware mouse). */
    fun cancel() {
        reset()
        stopFling()
    }

    companion object {
        // MotionEvent action values and Android button-state masks shared by both backends.
        const val DOWN = 0
        const val UP = 1
        const val MOVE = 2
        const val CANCEL = 3
        const val POINTER_DOWN = 5
        const val POINTER_UP = 6
        const val SCROLL = 8
        const val LEFT = 1
        const val RIGHT = 2

        private const val VELOCITY_WINDOW_MS = 100L
        private const val FLING_DECAY_MS = 325f
        private const val FLING_STOP_FRACTION = 0.25f
    }
}
