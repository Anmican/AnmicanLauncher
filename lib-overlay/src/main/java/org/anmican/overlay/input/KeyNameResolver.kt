/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.input

import java.util.Locale

enum class MouseButton {
    LEFT,
    RIGHT,
    MIDDLE,
    X1,
    X2,
}

sealed interface OverlayInputKey {
    data class Scancode(val name: String) : OverlayInputKey
    data class Mouse(val button: MouseButton) : OverlayInputKey
}

/**
 * Resolves v12 `"key"` strings into internal SDL3 Scancode names or mouse buttons.
 * Accepts both native SDL3 Scancode names (`"W"`, `"LSHIFT"`, `"SDL_SCANCODE_SPACE"`)
 * and legacy GLFW identifiers (`"GLFW_KEY_W"`, `"GLFW_MOUSE_BUTTON_LEFT"`, etc.).
 */
object KeyNameResolver {
    private val mouseAliases: Map<String, MouseButton> = mapOf(
        "GLFW_MOUSE_BUTTON_LEFT" to MouseButton.LEFT,
        "GLFW_MOUSE_BUTTON_1" to MouseButton.LEFT,
        "MOUSE_LEFT" to MouseButton.LEFT,
        "MOUSE_1" to MouseButton.LEFT,
        "GLFW_MOUSE_BUTTON_RIGHT" to MouseButton.RIGHT,
        "GLFW_MOUSE_BUTTON_2" to MouseButton.RIGHT,
        "MOUSE_RIGHT" to MouseButton.RIGHT,
        "MOUSE_2" to MouseButton.RIGHT,
        "GLFW_MOUSE_BUTTON_MIDDLE" to MouseButton.MIDDLE,
        "GLFW_MOUSE_BUTTON_3" to MouseButton.MIDDLE,
        "MOUSE_MIDDLE" to MouseButton.MIDDLE,
        "MOUSE_3" to MouseButton.MIDDLE,
        "GLFW_MOUSE_BUTTON_4" to MouseButton.X1,
        "MOUSE_X1" to MouseButton.X1,
        "MOUSE_4" to MouseButton.X1,
        "GLFW_MOUSE_BUTTON_5" to MouseButton.X2,
        "MOUSE_X2" to MouseButton.X2,
        "MOUSE_5" to MouseButton.X2,
    )

    private val glfwToSdlScancode: Map<String, String> = buildMap {
        for (ch in 'A'..'Z') put("GLFW_KEY_$ch", ch.toString())
        for (d in '0'..'9') put("GLFW_KEY_$d", d.toString())
        for (f in 1..24) put("GLFW_KEY_F$f", "F$f")
        for (kp in 0..9) put("GLFW_KEY_KP_$kp", "KP_$kp")

        put("GLFW_KEY_SPACE", "SPACE")
        put("GLFW_KEY_ESCAPE", "ESCAPE")
        put("GLFW_KEY_TAB", "TAB")
        put("GLFW_KEY_ENTER", "RETURN")
        put("GLFW_KEY_BACKSPACE", "BACKSPACE")
        put("GLFW_KEY_INSERT", "INSERT")
        put("GLFW_KEY_DELETE", "DELETE")
        put("GLFW_KEY_RIGHT", "RIGHT")
        put("GLFW_KEY_LEFT", "LEFT")
        put("GLFW_KEY_DOWN", "DOWN")
        put("GLFW_KEY_UP", "UP")
        put("GLFW_KEY_PAGE_UP", "PAGEUP")
        put("GLFW_KEY_PAGE_DOWN", "PAGEDOWN")
        put("GLFW_KEY_HOME", "HOME")
        put("GLFW_KEY_END", "END")
        put("GLFW_KEY_CAPS_LOCK", "CAPSLOCK")
        put("GLFW_KEY_SCROLL_LOCK", "SCROLLLOCK")
        put("GLFW_KEY_NUM_LOCK", "NUMLOCKCLEAR")
        put("GLFW_KEY_PRINT_SCREEN", "PRINTSCREEN")
        put("GLFW_KEY_PAUSE", "PAUSE")

        put("GLFW_KEY_APOSTROPHE", "APOSTROPHE")
        put("GLFW_KEY_COMMA", "COMMA")
        put("GLFW_KEY_MINUS", "MINUS")
        put("GLFW_KEY_PERIOD", "PERIOD")
        put("GLFW_KEY_SLASH", "SLASH")
        put("GLFW_KEY_SEMICOLON", "SEMICOLON")
        put("GLFW_KEY_EQUAL", "EQUALS")
        put("GLFW_KEY_LEFT_BRACKET", "LEFTBRACKET")
        put("GLFW_KEY_BACKSLASH", "BACKSLASH")
        put("GLFW_KEY_RIGHT_BRACKET", "RIGHTBRACKET")
        put("GLFW_KEY_GRAVE_ACCENT", "GRAVE")

        put("GLFW_KEY_LEFT_SHIFT", "LSHIFT")
        put("GLFW_KEY_RIGHT_SHIFT", "RSHIFT")
        put("GLFW_KEY_LEFT_CONTROL", "LCTRL")
        put("GLFW_KEY_RIGHT_CONTROL", "RCTRL")
        put("GLFW_KEY_LEFT_ALT", "LALT")
        put("GLFW_KEY_RIGHT_ALT", "RALT")
        put("GLFW_KEY_LEFT_SUPER", "LGUI")
        put("GLFW_KEY_RIGHT_SUPER", "RGUI")
        put("GLFW_KEY_MENU", "APPLICATION")

        put("GLFW_KEY_KP_DECIMAL", "KP_PERIOD")
        put("GLFW_KEY_KP_DIVIDE", "KP_DIVIDE")
        put("GLFW_KEY_KP_MULTIPLY", "KP_MULTIPLY")
        put("GLFW_KEY_KP_SUBTRACT", "KP_MINUS")
        put("GLFW_KEY_KP_ADD", "KP_PLUS")
        put("GLFW_KEY_KP_ENTER", "KP_ENTER")
        put("GLFW_KEY_KP_EQUAL", "KP_EQUALS")
    }

    private val knownSdlScancodes: Set<String> = buildSet {
        addAll(glfwToSdlScancode.values)
        add("RETURN")
        add("EQUALS")
        add("NONUSHASH")
        add("NONUSBACKSLASH")
        add("SYSREQ")
        add("MUTE")
        add("VOLUMEUP")
        add("VOLUMEDOWN")
    }

    private val sdlNameRegex = Regex("^[A-Z0-9_]+$")

    fun resolve(raw: String): OverlayInputKey? {
        val normalized = raw.trim().uppercase(Locale.ROOT)
        if (normalized.isEmpty() || normalized == "GLFW_KEY_UNKNOWN") return null

        mouseAliases[normalized]?.let { return OverlayInputKey.Mouse(it) }

        if (normalized.startsWith("GLFW_")) {
            return glfwToSdlScancode[normalized]?.let { OverlayInputKey.Scancode(it) }
        }

        val hasSdlPrefix = normalized.startsWith("SDL_SCANCODE_")
        val candidate = if (hasSdlPrefix) normalized.removePrefix("SDL_SCANCODE_") else normalized
        if (candidate.isEmpty()) return null

        if (candidate in knownSdlScancodes) {
            return OverlayInputKey.Scancode(candidate)
        }
        if (hasSdlPrefix && sdlNameRegex.matches(candidate)) {
            return OverlayInputKey.Scancode(candidate)
        }
        return null
    }
}
