package org.anmican.launcher.game.input

import org.junit.Assert.*
import org.junit.Test

class TouchMouseTest {
    private data class Event(val buttons: Int, val action: Int, val x: Float, val y: Float, val relative: Boolean)
    private val events = mutableListOf<Event>()
    private val mouse = TouchMouse(8f, 500, 40f) { buttons, action, x, y, relative ->
        events += Event(buttons, action, x, y, relative)
    }
    private fun finger(id: Int = 0, x: Float = 100f, y: Float = 100f) = TouchMouse.Finger(id, x, y)
    private fun send(action: Int, vararg fingers: TouchMouse.Finger, changed: Int = 0,
                     time: Long = 0, relative: Boolean = true) =
        mouse.event(action, changed, fingers.toList(), time, relative)
    private fun clicks(button: Int) = events.count { it.action == TouchMouse.DOWN && it.buttons == button }
    private fun scrolls() = events.filter { it.action == TouchMouse.SCROLL }

    @Test fun worldTapIsRightClickOnReleaseWithoutAbsoluteWarp() {
        send(TouchMouse.DOWN, finger())
        assertTrue(events.isEmpty())
        send(TouchMouse.UP, finger(x = 102f), time = 100)
        assertEquals(listOf(Event(2, 0, 0f, 0f, true), Event(0, 1, 0f, 0f, true)), events)
    }

    @Test fun stationaryWorldHoldPressesLeftWithoutAnyMoveAndReleasesOnLift() {
        send(TouchMouse.DOWN, finger())
        assertEquals(500L, mouse.longPressDeadline)
        mouse.longPress(499, true)
        assertTrue(events.isEmpty())
        mouse.longPress(500, true)
        mouse.longPress(600, true)
        assertEquals(1, clicks(TouchMouse.LEFT))
        assertNull(mouse.longPressDeadline)
        send(TouchMouse.UP, finger(), time = 800)
        assertEquals(Event(0, TouchMouse.UP, 0f, 0f, true), events.last())
        assertEquals(0, clicks(TouchMouse.RIGHT))
    }

    @Test fun delayedTimerDoesNotTurnLongHoldIntoRightClick() {
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.UP, finger(), time = 800)
        assertEquals(1, clicks(TouchMouse.LEFT))
        assertEquals(0, clicks(TouchMouse.RIGHT))
    }

    @Test fun worldSwipeLooksWithoutClickingAndCancelsLongPress() {
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.MOVE, finger(x = 108f), time = 50)
        assertTrue(events.isEmpty())
        send(TouchMouse.MOVE, finger(x = 112f, y = 116f), time = 100)
        mouse.longPress(700, true)
        send(TouchMouse.UP, finger(x = 117f, y = 112f), time = 800)
        assertEquals(2, events.size)
        assertEquals(Event(0, TouchMouse.MOVE, 12f * 0.6f, 16f * 0.6f, true), events.first())
        assertEquals(Event(0, TouchMouse.MOVE, 5f, -4f, true), events.last())
    }

    @Test fun worldCanLookAroundWhileHoldingLeft() {
        send(TouchMouse.DOWN, finger())
        mouse.longPress(500, true)
        send(TouchMouse.MOVE, finger(x = 120f), time = 600)
        assertEquals(Event(1, TouchMouse.MOVE, 12f, 0f, true), events.last())
        mouse.cancel()
        assertEquals(Event(0, TouchMouse.UP, 0f, 0f, true), events.last())
    }

    @Test fun menuTapPositionsThenLeftClicksOnRelease() {
        send(TouchMouse.DOWN, finger(x = 30f, y = 40f), relative = false)
        assertEquals(listOf(Event(0, 2, 30f, 40f, false)), events)
        send(TouchMouse.UP, finger(x = 30f, y = 40f), time = 100, relative = false)
        assertEquals(Event(1, 0, 30f, 40f, false), events[1])
        assertEquals(Event(0, 1, 30f, 40f, false), events.last())
    }

    @Test fun menuLongPressIsRightClickWithNoPriorLeftClick() {
        send(TouchMouse.DOWN, finger(), relative = false)
        mouse.longPress(500, false)
        send(TouchMouse.UP, finger(), time = 700, relative = false)
        assertEquals(0, clicks(TouchMouse.LEFT))
        assertEquals(1, clicks(TouchMouse.RIGHT))
        assertEquals(Event(0, 1, 100f, 100f, false), events.last())
    }

    @Test fun menuDragHoldsLeftAndReleasesAtFinalPosition() {
        send(TouchMouse.DOWN, finger(x = 30f, y = 40f), relative = false)
        send(TouchMouse.MOVE, finger(x = 130f, y = 80f), time = 100, relative = false)
        mouse.longPress(600, false)
        send(TouchMouse.UP, finger(x = 150f, y = 90f), time = 1000, relative = false)
        assertEquals(1, clicks(TouchMouse.LEFT))
        assertEquals(0, clicks(TouchMouse.RIGHT))
        assertTrue(events.contains(Event(1, 2, 130f, 80f, false)))
        assertEquals(Event(0, 1, 150f, 90f, false), events.last())
    }

    @Test fun secondFingerCancelsPendingTapAndHold() {
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, y = 180f), changed = 1, time = 100)
        assertNull(mouse.longPressDeadline)
        mouse.longPress(700, true)
        send(TouchMouse.POINTER_UP, finger(), finger(1, y = 180f), changed = 1, time = 800)
        send(TouchMouse.UP, finger(), time = 900)
        assertTrue(events.isEmpty())
    }

    @Test fun secondFingerReleasesActiveMiningPress() {
        send(TouchMouse.DOWN, finger())
        mouse.longPress(500, true)
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, y = 180f), changed = 1, time = 600)
        assertEquals(Event(0, 1, 0f, 0f, true), events.last())
    }

    @Test fun worldTwoFingerHorizontalSwipeScrollsInDiscreteStepsAndCanReverse() {
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, y = 180f), changed = 1)
        send(TouchMouse.MOVE, finger(x = 139f), finger(1, x = 139f, y = 180f))
        assertTrue(scrolls().isEmpty())
        send(TouchMouse.MOVE, finger(1, x = 185f, y = 180f), finger(x = 185f))
        assertEquals(listOf(-1f, -1f), scrolls().map { it.y })
        send(TouchMouse.MOVE, finger(x = 100f), finger(1, y = 180f))
        assertEquals(listOf(-1f, -1f, 1f, 1f), scrolls().map { it.y })
        assertTrue(events.all { it.action == TouchMouse.SCROLL })
    }

    @Test fun worldVerticalAndMenuHorizontalTwoFingerMotionDoNotScroll() {
        for (relative in listOf(true, false)) {
            mouse.cancel()
            send(TouchMouse.DOWN, finger(), relative = relative)
            send(TouchMouse.POINTER_DOWN, finger(), finger(1, y = 180f), changed = 1, relative = relative)
            send(TouchMouse.MOVE,
                finger(x = if (relative) 100f else 220f, y = if (relative) 220f else 100f),
                finger(1, x = if (relative) 100f else 220f, y = if (relative) 300f else 180f), relative = relative)
        }
        assertTrue(scrolls().isEmpty())
    }

    @Test fun menuTwoFingerVerticalSwipeScrollsWithoutClicking() {
        send(TouchMouse.DOWN, finger(), relative = false)
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, x = 160f), changed = 1, relative = false)
        send(TouchMouse.MOVE, finger(y = 20f), finger(1, x = 160f, y = 20f), relative = false)
        assertEquals(listOf(-1f, -1f), scrolls().map { it.y })
        send(TouchMouse.MOVE, finger(), finger(1, x = 160f), relative = false)
        assertEquals(listOf(-1f, -1f, 1f, 1f), scrolls().map { it.y })
        assertTrue(events.none { it.action == TouchMouse.DOWN })
    }

    @Test fun remainingFingerAfterScrollCannotTurnViewOrClick() {
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, y = 180f), changed = 1)
        send(TouchMouse.MOVE, finger(x = 140f), finger(1, x = 140f, y = 180f))
        send(TouchMouse.POINTER_UP, finger(x = 140f), finger(1, x = 140f, y = 180f), changed = 1)
        send(TouchMouse.MOVE, finger(x = 300f))
        send(TouchMouse.UP, finger(x = 300f), time = 800)
        assertEquals(1, events.size)
        assertEquals(TouchMouse.SCROLL, events.single().action)
    }

    @Test fun thirdFingerSuppressesGestureUntilAllFingersLift() {
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.POINTER_DOWN, finger(), finger(1), changed = 1)
        send(TouchMouse.POINTER_DOWN, finger(), finger(1), finger(2), changed = 2)
        send(TouchMouse.MOVE, finger(x = 300f), finger(1, x = 300f), finger(2, x = 300f))
        send(TouchMouse.UP, finger(), time = 800)
        assertTrue(events.isEmpty())
        send(TouchMouse.DOWN, finger(), time = 900)
        send(TouchMouse.UP, finger(), time = 1000)
        assertEquals(1, clicks(TouchMouse.RIGHT))
    }

    @Test fun cancellationReleasesButtonOnlyOnceAndCancelsTimer() {
        send(TouchMouse.DOWN, finger())
        mouse.longPress(500, true)
        mouse.cancel()
        mouse.cancel()
        mouse.longPress(900, true)
        send(TouchMouse.UP, finger(), time = 1000)
        assertEquals(1, events.count { it.action == TouchMouse.UP })
        assertFalse(mouse.hasActiveGesture)
        assertNull(mouse.longPressDeadline)
    }

    @Test fun mouseLockChangeReleasesHeldButtonAndSuppressesRemainder() {
        send(TouchMouse.DOWN, finger())
        mouse.longPress(500, true)
        mouse.longPress(550, false)
        assertEquals(Event(0, 1, 0f, 0f, true), events.last())
        send(TouchMouse.MOVE, finger(x = 130f), time = 600, relative = false)
        send(TouchMouse.UP, finger(x = 130f), time = 700, relative = false)
        assertEquals(2, events.size)
    }

    private fun tuned(lookScale: Float = 1f) =
        TouchMouse(8f, 500, 40f, lookScale, flingMinVelocity = 0.5f, flingMaxVelocity = 10f) {
            buttons, action, x, y, relative -> events += Event(buttons, action, x, y, relative)
        }

    /** Two-finger menu swipe upward at 4 px/ms, leaving one finger down. */
    private fun TouchMouse.fastMenuSwipeUp() {
        event(TouchMouse.DOWN, 0, listOf(finger(y = 300f)), 0, false)
        event(TouchMouse.POINTER_DOWN, 1, listOf(finger(y = 300f), finger(1, x = 160f, y = 300f)), 0, false)
        for (step in 1..3) {
            val y = 300f - step * 40f
            event(TouchMouse.MOVE, 0, listOf(finger(y = y), finger(1, x = 160f, y = y)), step * 10L, false)
        }
        event(TouchMouse.POINTER_UP, 1, listOf(finger(y = 140f), finger(1, x = 160f, y = 140f)), 40, false)
    }

    @Test fun lookDeltasAreScaledButSlopStaysInScreenPixels() {
        val mouse = tuned(lookScale = 0.5f)
        mouse.event(TouchMouse.DOWN, 0, listOf(finger()), 0, true)
        mouse.event(TouchMouse.MOVE, 0, listOf(finger(x = 108f)), 10, true)
        assertTrue(events.isEmpty())
        mouse.event(TouchMouse.MOVE, 0, listOf(finger(x = 116f)), 20, true)
        // 16 px travel minus 8 px slop = 8 px, scaled by 0.5.
        assertEquals(Event(0, TouchMouse.MOVE, 4f, 0f, true), events.single())
    }

    @Test fun menuScrollStepIsIndependentOfHotbarStep() {
        mouse.menuScrollStep = 20f
        send(TouchMouse.DOWN, finger(), relative = false)
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, x = 160f), changed = 1, relative = false)
        send(TouchMouse.MOVE, finger(y = 20f), finger(1, x = 160f, y = 20f), relative = false)
        assertEquals(List(4) { -1f }, scrolls().map { it.y })
        mouse.cancel()
        events.clear()
        send(TouchMouse.DOWN, finger())
        send(TouchMouse.POINTER_DOWN, finger(), finger(1, y = 180f), changed = 1)
        send(TouchMouse.MOVE, finger(x = 185f), finger(1, x = 185f, y = 180f))
        assertEquals(2, scrolls().size)
    }

    @Test fun fastMenuReleaseCoastsInTheSameDirectionAndStops() {
        val mouse = tuned()
        mouse.fastMenuSwipeUp()
        val dragged = scrolls().size
        assertEquals(4, dragged)
        mouse.event(TouchMouse.UP, 0, listOf(finger(y = 140f)), 50, false)
        assertTrue(mouse.isFlinging)
        mouse.fling(56, false)
        assertTrue(scrolls().size > dragged)
        mouse.fling(10_000, false)
        assertFalse(mouse.isFlinging)
        assertTrue(scrolls().all { it.y == -1f })
        assertTrue(events.none { it.action == TouchMouse.DOWN })
    }

    @Test fun newTouchOrMouseLockStopsFling() {
        val mouse = tuned()
        mouse.fastMenuSwipeUp()
        mouse.event(TouchMouse.UP, 0, listOf(finger(y = 140f)), 50, false)
        mouse.event(TouchMouse.DOWN, 0, listOf(finger()), 60, false)
        assertFalse(mouse.isFlinging)

        mouse.cancel()
        mouse.fastMenuSwipeUp()
        mouse.event(TouchMouse.UP, 0, listOf(finger(y = 140f)), 50, false)
        val before = scrolls().size
        mouse.fling(100, true)
        assertFalse(mouse.isFlinging)
        assertEquals(before, scrolls().size)
    }

    @Test fun pausingBeforeLiftOrHotbarSwipeDoesNotFling() {
        val mouse = tuned()
        mouse.event(TouchMouse.DOWN, 0, listOf(finger(y = 300f)), 0, false)
        mouse.event(TouchMouse.POINTER_DOWN, 1, listOf(finger(y = 300f), finger(1, x = 160f, y = 300f)), 0, false)
        mouse.event(TouchMouse.MOVE, 0, listOf(finger(y = 140f), finger(1, x = 160f, y = 140f)), 40, false)
        mouse.event(TouchMouse.POINTER_UP, 1, listOf(finger(y = 140f), finger(1, x = 160f, y = 140f)), 500, false)
        assertFalse(mouse.isFlinging)

        mouse.cancel()
        mouse.event(TouchMouse.DOWN, 0, listOf(finger()), 0, true)
        mouse.event(TouchMouse.POINTER_DOWN, 1, listOf(finger(), finger(1, y = 180f)), 0, true)
        mouse.event(TouchMouse.MOVE, 0, listOf(finger(x = 260f), finger(1, x = 260f, y = 180f)), 40, true)
        mouse.event(TouchMouse.POINTER_UP, 1, listOf(finger(x = 260f), finger(1, x = 260f, y = 180f)), 40, true)
        assertFalse(mouse.isFlinging)
    }

    @Test fun liveHoldTimeoutAndLookScaleUpdatesApplyImmediately() {
        val mouse = TouchMouse(slop = 10f, holdTimeout = 300L, scrollStep = 40f, lookScale = 1f) { b, a, x, y, r ->
            events += Event(b, a, x, y, r)
        }
        mouse.lookScale = 2.5f
        mouse.event(TouchMouse.DOWN, 0, listOf(finger()), 0, true)
        mouse.event(TouchMouse.MOVE, 0, listOf(finger(x = 130f)), 10, true)
        val lookMove = events.single { it.action == TouchMouse.MOVE }
        // dx = 30 - slop(10) = 20, scaled by updated lookScale 2.5 -> 50f
        assertEquals(50f, lookMove.x, 0.01f)
        mouse.event(TouchMouse.UP, 0, listOf(finger(x = 130f)), 20, true)
        events.clear()

        mouse.holdTimeout = 150L
        mouse.event(TouchMouse.DOWN, 0, listOf(finger()), 100, true)
        mouse.longPress(250, true)
        assertEquals(listOf(Event(TouchMouse.LEFT, TouchMouse.DOWN, 0f, 0f, true)), events)
    }
}
