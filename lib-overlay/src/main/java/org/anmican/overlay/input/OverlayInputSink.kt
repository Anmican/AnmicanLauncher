/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.input

/**
 * Overlay input backend abstraction.
 * Game input routing (SDL keyboard/mouse fallback or TouchController bridges) implements this sink.
 */
interface OverlayInputSink {
    fun onKeyChanged(scancode: String, pressed: Boolean, sourceId: String = "overlay") {}

    fun onMouseButtonChanged(button: MouseButton, pressed: Boolean, sourceId: String = "overlay") {}

    fun onMouseCursorMoved(x: Float, y: Float) {}

    fun onJoystickAnalog(x: Float, y: Float, locked: Boolean) {}

    fun onLauncherEvent(eventKey: String, pressed: Boolean) {}

    fun onSendText(text: String) {}

    fun onHotbarSlotSelected(slot: Int) {}

    fun onHotbarOffhandRequested() {}

    fun onHotbarDropRequested() {}

    fun onInventoryRequested() {}

    fun onKeyboardToggleRequested(imeCurrentlyVisible: Boolean) {}
}
