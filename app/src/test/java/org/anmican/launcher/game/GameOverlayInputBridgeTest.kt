package org.anmican.launcher.game

import android.view.KeyEvent
import org.anmican.launcher.version.GameOptions
import org.anmican.overlay.input.MouseButton
import org.junit.Assert.assertEquals
import org.junit.Test

class GameOverlayInputBridgeTest {
    @Test fun routesHotbarCustomBindingsMouseHoldsAndReleaseAll() {
        val keyEvents = mutableListOf<Pair<String, Int>>()
        val mouseEvents = mutableListOf<Pair<MouseButton, Boolean>>()
        val movedCursors = mutableListOf<Pair<Float, Float>>()
        var inGameplay = true

        val customBindings = GameOptions.ActionKeyBindings(
            hotbarSlots = listOf("Z", "2", "3", "4", "5", "6", "7", "8", "MOUSE_X1"),
            swapOffhand = "MOUSE_RIGHT",
            drop = null,
            inventory = "TAB",
            chat = "T",
        )

        val bridge = GameOverlayInputBridge(
            keyCoordinator = KeyInputCoordinator(
                onKeyDown = { keyEvents += "down" to it },
                onKeyUp = { keyEvents += "up" to it },
            ),
            mouseButtonHandler = { button, pressed -> mouseEvents += button to pressed },
            mouseCursorMover = { x, y -> movedCursors += x to y },
            isInGameplay = { inGameplay },
            actionKeyBindingsProvider = { customBindings },
            onKeyboardToggle = {},
        )

        // Cursor movement from floating mouse only forwards while in menus.
        bridge.onMouseCursorMoved(10f, 20f)
        assertEquals(emptyList<Pair<Float, Float>>(), movedCursors)
        inGameplay = false
        bridge.onMouseCursorMoved(150f, 250f)
        assertEquals(listOf(150f to 250f), movedCursors)
        inGameplay = true

        bridge.onHotbarSlotSelected(1)
        bridge.onHotbarSlotSelected(9)
        bridge.onHotbarOffhandRequested()
        bridge.onHotbarDropRequested() // unbound -> no-op
        bridge.onInventoryRequested()

        assertEquals(
            listOf(
                "down" to KeyEvent.KEYCODE_Z,
                "up" to KeyEvent.KEYCODE_Z,
                "down" to KeyEvent.KEYCODE_TAB,
                "up" to KeyEvent.KEYCODE_TAB,
            ),
            keyEvents,
        )
        assertEquals(
            listOf(
                MouseButton.X1 to true,
                MouseButton.X1 to false,
                MouseButton.RIGHT to true,
                MouseButton.RIGHT to false,
            ),
            mouseEvents,
        )

        keyEvents.clear()
        mouseEvents.clear()

        // Multi-source mouse button hold + releaseAll cleanup
        bridge.onMouseButtonChanged(MouseButton.LEFT, pressed = true, sourceId = "acl:btn:0")
        bridge.onMouseButtonChanged(MouseButton.LEFT, pressed = true, sourceId = "acl:btn:1")
        bridge.onKeyChanged("LSHIFT", pressed = true, sourceId = "acl:btn:2")
        assertEquals(listOf(MouseButton.LEFT to true), mouseEvents)
        assertEquals(listOf("down" to KeyEvent.KEYCODE_SHIFT_LEFT), keyEvents)

        bridge.onMouseButtonChanged(MouseButton.LEFT, pressed = false, sourceId = "acl:btn:0")
        assertEquals(listOf(MouseButton.LEFT to true), mouseEvents)

        keyEvents.clear()
        mouseEvents.clear()
        bridge.releaseAll()
        assertEquals(listOf("up" to KeyEvent.KEYCODE_SHIFT_LEFT), keyEvents)
        assertEquals(listOf(MouseButton.LEFT to false), mouseEvents)
    }
}
