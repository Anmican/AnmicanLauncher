package org.anmican.launcher.game.input

import org.junit.Assert.assertEquals
import org.junit.Test

class MouseInputCoordinatorTest {
    private data class Event(
        val buttons: Int,
        val action: Int,
        val x: Float,
        val y: Float,
        val relative: Boolean,
    )

    @Test fun mergesIndependentSourceBitmasksAndPreservesOverlayDuringTouchMove() {
        val events = mutableListOf<Event>()
        val coordinator = MouseInputCoordinator { buttons, action, x, y, relative ->
            events += Event(buttons, action, x, y, relative)
        }

        coordinator.setOverlayButton(buttonMask = 1, pressed = true, relative = true)
        assertEquals(listOf(Event(1, HardwareMouse.DOWN, 0f, 0f, true)), events)
        events.clear()

        // Touch look MOVE arrives with buttons=0; coordinator must emit effective mask 1
        coordinator.emitFromSource(MouseInputCoordinator.Source.TOUCH, 0, HardwareMouse.MOVE, 12f, -4f, true)
        assertEquals(listOf(Event(1, HardwareMouse.MOVE, 12f, -4f, true)), events)
        events.clear()

        // Touch tap also presses right button (2): effective becomes 1 | 2 = 3
        coordinator.emitFromSource(MouseInputCoordinator.Source.TOUCH, 2, HardwareMouse.DOWN, 0f, 0f, true)
        assertEquals(listOf(Event(3, HardwareMouse.DOWN, 0f, 0f, true)), events)
        events.clear()

        // Touch tap releases (0): overlay left button (1) stays held
        coordinator.emitFromSource(MouseInputCoordinator.Source.TOUCH, 0, HardwareMouse.UP, 0f, 0f, true)
        assertEquals(listOf(Event(1, HardwareMouse.UP, 0f, 0f, true)), events)
        events.clear()

        coordinator.releaseOverlay(relative = true)
        assertEquals(listOf(Event(0, HardwareMouse.UP, 0f, 0f, true)), events)
    }

    @Test fun passesScrollThroughAndHandlesSimultaneousAddAndRemove() {
        val events = mutableListOf<Event>()
        val coordinator = MouseInputCoordinator { buttons, action, x, y, relative ->
            events += Event(buttons, action, x, y, relative)
        }

        coordinator.emitFromSource(MouseInputCoordinator.Source.HARDWARE, 1, HardwareMouse.DOWN, 10f, 20f, false)
        events.clear()

        // Hardware transitions directly from mask 1 to mask 2 (button 1 released, button 2 pressed)
        coordinator.emitFromSource(MouseInputCoordinator.Source.HARDWARE, 2, HardwareMouse.DOWN, 10f, 20f, false)
        assertEquals(
            listOf(
                Event(0, HardwareMouse.UP, 10f, 20f, false),
                Event(2, HardwareMouse.DOWN, 10f, 20f, false),
            ),
            events,
        )
        events.clear()

        coordinator.emitFromSource(MouseInputCoordinator.Source.TOUCH, 0, HardwareMouse.SCROLL, 0f, 1f, false)
        assertEquals(listOf(Event(0, HardwareMouse.SCROLL, 0f, 1f, false)), events)
        events.clear()

        coordinator.releaseAll(relative = false)
        assertEquals(listOf(Event(0, HardwareMouse.UP, 10f, 20f, false)), events)
    }

    @Test fun overlayCursorMoveUpdatesPositionForSubsequentOverlayButtons() {
        val events = mutableListOf<Event>()
        val coordinator = MouseInputCoordinator { buttons, action, x, y, relative ->
            events += Event(buttons, action, x, y, relative)
        }

        coordinator.moveOverlayCursor(120f, 240f)
        assertEquals(listOf(Event(0, HardwareMouse.MOVE, 120f, 240f, false)), events)
        events.clear()

        coordinator.setOverlayButton(buttonMask = 1, pressed = true, relative = false)
        assertEquals(listOf(Event(1, HardwareMouse.DOWN, 120f, 240f, false)), events)
        events.clear()

        coordinator.moveOverlayCursor(180f, 260f)
        assertEquals(listOf(Event(1, HardwareMouse.MOVE, 180f, 260f, false)), events)
        events.clear()

        coordinator.setOverlayButton(buttonMask = 1, pressed = false, relative = false)
        assertEquals(listOf(Event(0, HardwareMouse.UP, 180f, 260f, false)), events)
    }
}
