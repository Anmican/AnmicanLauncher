package org.anmican.launcher.game

import android.view.KeyEvent
import kotlinx.coroutines.runBlocking
import org.anmican.launcher.version.GameOptions
import org.anmican.overlay.input.MouseButton
import org.junit.Assert.assertEquals
import org.junit.Test

class SdlOverlayInputBridgeTest {
    @Test fun routesHotbarCustomBindingsMouseHoldsSendTextAndReleaseAll() = runBlocking {
        val keyEvents = mutableListOf<Pair<String, Int>>()
        val mouseEvents = mutableListOf<Pair<MouseButton, Boolean>>()
        val movedCursors = mutableListOf<Pair<Float, Float>>()
        val committedTexts = mutableListOf<String>()
        var textActive = false
        var inGameplay = true

        val customBindings = GameOptions.ActionKeyBindings(
            hotbarSlots = listOf("Z", "2", "3", "4", "5", "6", "7", "8", "MOUSE_X1"),
            swapOffhand = "MOUSE_RIGHT",
            drop = null,
            inventory = "TAB",
            chat = "T",
        )

        val bridge = SdlOverlayInputBridge(
            keyCoordinator = KeyInputCoordinator(
                onKeyDown = { keyEvents += "down" to it },
                onKeyUp = { keyEvents += "up" to it },
            ),
            mouseButtonHandler = { button, pressed -> mouseEvents += button to pressed },
            mouseCursorMover = { x, y -> movedCursors += x to y },
            textCommitter = { text -> committedTexts += text },
            isTextInputActive = { textActive },
            isInGameplay = { inGameplay },
            actionKeyBindingsProvider = { customBindings },
            coroutineScope = this,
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
        bridge.onMouseButtonChanged(MouseButton.LEFT, pressed = true, sourceId = "btn:a")
        bridge.onMouseButtonChanged(MouseButton.LEFT, pressed = true, sourceId = "btn:b")
        bridge.onKeyChanged("LSHIFT", pressed = true, sourceId = "btn:sneak")
        assertEquals(listOf(MouseButton.LEFT to true), mouseEvents)
        assertEquals(listOf("down" to KeyEvent.KEYCODE_SHIFT_LEFT), keyEvents)

        bridge.onMouseButtonChanged(MouseButton.LEFT, pressed = false, sourceId = "btn:a")
        assertEquals(listOf(MouseButton.LEFT to true), mouseEvents)

        // Direct send_text when text input already active
        textActive = true
        keyEvents.clear()
        bridge.onSendText("/time set day")
        assertEquals(listOf("/time set day"), committedTexts)
        assertEquals(
            listOf("down" to KeyEvent.KEYCODE_ENTER, "up" to KeyEvent.KEYCODE_ENTER),
            keyEvents,
        )

        keyEvents.clear()
        mouseEvents.clear()
        bridge.releaseAll()
        assertEquals(listOf("up" to KeyEvent.KEYCODE_SHIFT_LEFT), keyEvents)
        assertEquals(listOf(MouseButton.LEFT to false), mouseEvents)
    }
}
