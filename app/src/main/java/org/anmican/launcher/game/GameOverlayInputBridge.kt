/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import org.anmican.launcher.version.GameOptions
import org.anmican.overlay.input.KeyNameResolver
import org.anmican.overlay.input.MouseButton
import org.anmican.overlay.input.OverlayInputKey
import org.anmican.overlay.input.OverlayInputSink

internal class GameOverlayInputBridge(
    private val keyCoordinator: KeyInputCoordinator,
    private val mouseButtonHandler: (MouseButton, Boolean) -> Unit,
    private val mouseCursorMover: (Float, Float) -> Unit = { _, _ -> },
    private val isInGameplay: () -> Boolean,
    private val actionKeyBindingsProvider: () -> GameOptions.ActionKeyBindings,
    private val onKeyboardToggle: (Boolean) -> Unit,
    private val onInventoryOpened: () -> Unit = {},
) : OverlayInputSink {

    private val activeMouseSources = HashMap<MouseButton, MutableSet<String>>()

    override fun onKeyChanged(scancode: String, pressed: Boolean, sourceId: String) {
        val keyCode = SdlScancodeAndroidMapper.toAndroidKeyCode(scancode) ?: return
        keyCoordinator.setKey(keyCode, pressed, sourceId)
    }

    override fun onMouseButtonChanged(button: MouseButton, pressed: Boolean, sourceId: String) {
        synchronized(activeMouseSources) {
            if (pressed) {
                val sources = activeMouseSources.getOrPut(button) { LinkedHashSet() }
                val wasEmpty = sources.isEmpty()
                sources.add(sourceId)
                if (wasEmpty) mouseButtonHandler(button, true)
            } else {
                val sources = activeMouseSources[button] ?: return
                if (!sources.remove(sourceId)) return
                if (sources.isEmpty()) {
                    activeMouseSources.remove(button)
                    mouseButtonHandler(button, false)
                }
            }
        }
    }

    override fun onMouseCursorMoved(x: Float, y: Float) {
        if (!isInGameplay()) mouseCursorMover(x, y)
    }

    override fun onHotbarSlotSelected(slot: Int) {
        if (slot !in 1..9) return
        tapBinding(actionKeyBindingsProvider().hotbarSlots.getOrNull(slot - 1))
    }

    override fun onHotbarOffhandRequested() {
        tapBinding(actionKeyBindingsProvider().swapOffhand)
    }

    override fun onHotbarDropRequested() {
        tapBinding(actionKeyBindingsProvider().drop)
    }

    override fun onInventoryRequested() {
        tapBinding(actionKeyBindingsProvider().inventory)
        onInventoryOpened()
    }

    private fun tapBinding(token: String?) {
        if (token.isNullOrBlank()) return
        when (val resolved = KeyNameResolver.resolve(token)) {
            is OverlayInputKey.Scancode -> {
                val keyCode = SdlScancodeAndroidMapper.toAndroidKeyCode(resolved.name) ?: return
                keyCoordinator.tapKey(keyCode)
            }
            is OverlayInputKey.Mouse -> {
                synchronized(activeMouseSources) {
                    if (activeMouseSources[resolved.button].isNullOrEmpty()) {
                        mouseButtonHandler(resolved.button, true)
                        mouseButtonHandler(resolved.button, false)
                    }
                }
            }
            null -> Unit
        }
    }

    override fun onKeyboardToggleRequested(imeCurrentlyVisible: Boolean) {
        onKeyboardToggle(imeCurrentlyVisible)
    }

    fun releaseAll() {
        keyCoordinator.releaseAll()
        val heldButtons: List<MouseButton>
        synchronized(activeMouseSources) {
            heldButtons = activeMouseSources.keys.toList()
            activeMouseSources.clear()
        }
        heldButtons.forEach { mouseButtonHandler(it, false) }
    }
}
