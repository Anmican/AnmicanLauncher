/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent

internal data class HardwareInputState(
    val keyboardConnected: Boolean = false,
    val mouseConnected: Boolean = false,
    val gamepadConnected: Boolean = false,
)

internal data class InputDeviceDescriptor(
    val sources: Int,
    val keyboardType: Int,
    val isVirtual: Boolean,
    val isEnabled: Boolean,
    val hasJoystickXAxis: Boolean,
)

internal fun classifyInputDevices(devices: Iterable<InputDeviceDescriptor>): HardwareInputState {
    var keyboard = false
    var mouse = false
    var gamepad = false
    for (device in devices) {
        if (device.isVirtual || !device.isEnabled) continue
        val src = device.sources
        if ((src and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
            device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        ) {
            keyboard = true
        }
        if ((src and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
            (src and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
        ) {
            mouse = true
        }
        if ((src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            ((src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && device.hasJoystickXAxis)
        ) {
            gamepad = true
        }
        if (keyboard && mouse && gamepad) break
    }
    return HardwareInputState(
        keyboardConnected = keyboard,
        mouseConnected = mouse,
        gamepadConnected = gamepad,
    )
}

/**
 * Monitors physical keyboard, mouse, and gamepad connection states via Android's [InputManager],
 * strictly reflecting device attachment rather than recent touch/activity (ACL 1.0 Section 9.1).
 */
internal class HardwareInputMonitor(
    context: Context,
    private val onStateChanged: (HardwareInputState) -> Unit,
) {
    private val inputManager = context.getSystemService(InputManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var registered = false
    private var lastState: HardwareInputState? = null

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = emitIfChanged()
        override fun onInputDeviceRemoved(deviceId: Int) = emitIfChanged()
        override fun onInputDeviceChanged(deviceId: Int) = emitIfChanged()
    }

    fun currentState(): HardwareInputState {
        val manager = inputManager ?: return HardwareInputState()
        val descriptors = buildList {
            for (id in manager.inputDeviceIds) {
                val device = manager.getInputDevice(id) ?: continue
                add(
                    InputDeviceDescriptor(
                        sources = device.sources,
                        keyboardType = device.keyboardType,
                        isVirtual = device.isVirtual,
                        isEnabled = device.isEnabled,
                        hasJoystickXAxis = device.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null,
                    ),
                )
            }
        }
        return classifyInputDevices(descriptors)
    }

    fun start() {
        val manager = inputManager ?: return
        if (!registered) {
            manager.registerInputDeviceListener(listener, handler)
            registered = true
        }
        emitIfChanged()
    }

    fun stop() {
        if (!registered) return
        registered = false
        inputManager?.unregisterInputDeviceListener(listener)
    }

    private fun emitIfChanged() {
        val next = currentState()
        if (next != lastState) {
            lastState = next
            onStateChanged(next)
        }
    }
}
