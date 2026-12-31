package org.anmican.launcher.game.input

import org.junit.Assert.*
import org.junit.Test

class HardwareMouseTest {
    private data class Event(val buttons: Int, val action: Int, val x: Float, val y: Float, val relative: Boolean)
    private val events = mutableListOf<Event>()
    private val mouse = HardwareMouse { buttons, action, x, y, relative ->
        events += Event(buttons, action, x, y, relative)
    }

    @Test fun capturedMotionKeepsSignedDeltas() {
        mouse.update(0, -12f, 8f, relative = true, moving = true)
        assertEquals(listOf(Event(0, HardwareMouse.MOVE, -12f, 8f, true)), events)
    }

    @Test fun capturedLeftAndRightButtonsDoNotBecomeMotionOrDuplicatePresses() {
        mouse.update(1, 5f, 6f, relative = true, moving = false)
        mouse.update(1, 5f, 6f, relative = true, moving = false)
        mouse.update(3, 0f, 0f, relative = true, moving = false)
        mouse.update(2, 0f, 0f, relative = true, moving = false)
        mouse.update(0, 0f, 0f, relative = true, moving = false)
        assertEquals(listOf(
            Event(1, HardwareMouse.DOWN, 0f, 0f, true),
            Event(3, HardwareMouse.DOWN, 0f, 0f, true),
            Event(2, HardwareMouse.UP, 0f, 0f, true),
            Event(0, HardwareMouse.UP, 0f, 0f, true),
        ), events)
    }

    @Test fun menuClickPositionsPointerAndDragRetainsButtonState() {
        mouse.update(1, 200f, 300f, relative = false, moving = false)
        mouse.update(1, 240f, 310f, relative = false, moving = true)
        mouse.update(0, 240f, 310f, relative = false, moving = false)
        assertEquals(Event(1, HardwareMouse.MOVE, 200f, 300f, false), events.first())
        assertTrue(events.contains(Event(1, HardwareMouse.DOWN, 200f, 300f, false)))
        assertTrue(events.contains(Event(1, HardwareMouse.MOVE, 240f, 310f, false)))
        assertEquals(Event(0, HardwareMouse.UP, 240f, 310f, false), events.last())
    }

    @Test fun captureLossReleasesAllButtonsOnlyOnce() {
        mouse.update(3, 1f, 2f, relative = true, moving = false)
        mouse.release()
        mouse.release()
        assertEquals(1, events.count { it.action == HardwareMouse.UP })
        assertEquals(Event(0, HardwareMouse.UP, 0f, 0f, true), events.last())
    }

    @Test fun wheelUsesScrollAxesAndKeepsHeldButtons() {
        mouse.update(1, 0f, 0f, relative = true, moving = false)
        mouse.scroll(0f, -1f)
        assertEquals(Event(0, HardwareMouse.SCROLL, 0f, -1f, false), events.last())
        mouse.release()
        assertEquals(Event(0, HardwareMouse.UP, 0f, 0f, true), events.last())
    }
}
