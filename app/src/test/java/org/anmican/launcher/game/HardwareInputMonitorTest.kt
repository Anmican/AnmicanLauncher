package org.anmican.launcher.game

import android.view.InputDevice
import org.junit.Assert.assertEquals
import org.junit.Test

class HardwareInputMonitorTest {
    @Test fun phoneBaselineDevicesReportNothingConnected() {
        val devices = listOf(
            // Touchscreen
            InputDeviceDescriptor(
                sources = InputDevice.SOURCE_TOUCHSCREEN,
                keyboardType = InputDevice.KEYBOARD_TYPE_NONE,
                isVirtual = false,
                isEnabled = true,
                hasJoystickXAxis = false,
            ),
            // Non-alphabetic volume/power keys (gpio-keys)
            InputDeviceDescriptor(
                sources = InputDevice.SOURCE_KEYBOARD,
                keyboardType = InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC,
                isVirtual = false,
                isEnabled = true,
                hasJoystickXAxis = false,
            ),
            // Virtual keyboard
            InputDeviceDescriptor(
                sources = InputDevice.SOURCE_KEYBOARD,
                keyboardType = InputDevice.KEYBOARD_TYPE_ALPHABETIC,
                isVirtual = true,
                isEnabled = true,
                hasJoystickXAxis = false,
            ),
        )
        assertEquals(HardwareInputState(), classifyInputDevices(devices))
    }

    @Test fun detectsPhysicalKeyboardMouseAndGamepadIndependently() {
        val keyboard = InputDeviceDescriptor(
            sources = InputDevice.SOURCE_KEYBOARD,
            keyboardType = InputDevice.KEYBOARD_TYPE_ALPHABETIC,
            isVirtual = false,
            isEnabled = true,
            hasJoystickXAxis = false,
        )
        val mouse = InputDeviceDescriptor(
            sources = InputDevice.SOURCE_MOUSE,
            keyboardType = InputDevice.KEYBOARD_TYPE_NONE,
            isVirtual = false,
            isEnabled = true,
            hasJoystickXAxis = false,
        )
        val gamepad = InputDeviceDescriptor(
            sources = InputDevice.SOURCE_GAMEPAD,
            keyboardType = InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC,
            isVirtual = false,
            isEnabled = true,
            hasJoystickXAxis = false,
        )
        val joystickWithAxis = InputDeviceDescriptor(
            sources = InputDevice.SOURCE_JOYSTICK,
            keyboardType = InputDevice.KEYBOARD_TYPE_NONE,
            isVirtual = false,
            isEnabled = true,
            hasJoystickXAxis = true,
        )
        val joystickWithoutAxis = InputDeviceDescriptor(
            sources = InputDevice.SOURCE_JOYSTICK,
            keyboardType = InputDevice.KEYBOARD_TYPE_NONE,
            isVirtual = false,
            isEnabled = true,
            hasJoystickXAxis = false,
        )
        val disabledMouse = mouse.copy(isEnabled = false)

        assertEquals(HardwareInputState(keyboardConnected = true), classifyInputDevices(listOf(keyboard)))
        assertEquals(HardwareInputState(mouseConnected = true), classifyInputDevices(listOf(mouse)))
        assertEquals(HardwareInputState(gamepadConnected = true), classifyInputDevices(listOf(gamepad)))
        assertEquals(HardwareInputState(gamepadConnected = true), classifyInputDevices(listOf(joystickWithAxis)))
        assertEquals(HardwareInputState(), classifyInputDevices(listOf(joystickWithoutAxis, disabledMouse)))

        // Combo keyboard + mouse device
        val combo = InputDeviceDescriptor(
            sources = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_MOUSE,
            keyboardType = InputDevice.KEYBOARD_TYPE_ALPHABETIC,
            isVirtual = false,
            isEnabled = true,
            hasJoystickXAxis = false,
        )
        assertEquals(
            HardwareInputState(keyboardConnected = true, mouseConnected = true),
            classifyInputDevices(listOf(combo)),
        )
    }
}
