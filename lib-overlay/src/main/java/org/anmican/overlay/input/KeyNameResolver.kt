/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.input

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
 * Resolves ACL 1.0 Section 8.1 input identifiers (case-sensitive):
 * - Keyboard: SDL3 `SDL_Scancode` valid keyboard constant names without the `SDL_SCANCODE_` prefix.
 * - Mouse: `MOUSE_LEFT`, `MOUSE_RIGHT`, `MOUSE_MIDDLE`, `MOUSE_X1`, `MOUSE_X2`.
 */
object KeyNameResolver {
    private val mouseButtons: Map<String, MouseButton> = mapOf(
        "MOUSE_LEFT" to MouseButton.LEFT,
        "MOUSE_RIGHT" to MouseButton.RIGHT,
        "MOUSE_MIDDLE" to MouseButton.MIDDLE,
        "MOUSE_X1" to MouseButton.X1,
        "MOUSE_X2" to MouseButton.X2,
    )

    private val sdlScancodes: Set<String> = buildSet {
        for (ch in 'A'..'Z') add(ch.toString())
        for (d in '0'..'9') add(d.toString())
        for (f in 1..24) add("F$f")
        for (i in 1..9) {
            add("INTERNATIONAL$i")
            add("LANG$i")
        }
        for (kp in 0..9) add("KP_$kp")
        for (ch in 'A'..'F') add("KP_$ch")

        addAll(
            listOf(
                "RETURN",
                "ESCAPE",
                "BACKSPACE",
                "TAB",
                "SPACE",
                "MINUS",
                "EQUALS",
                "LEFTBRACKET",
                "RIGHTBRACKET",
                "BACKSLASH",
                "NONUSHASH",
                "SEMICOLON",
                "APOSTROPHE",
                "GRAVE",
                "COMMA",
                "PERIOD",
                "SLASH",
                "CAPSLOCK",
                "PRINTSCREEN",
                "SCROLLLOCK",
                "PAUSE",
                "INSERT",
                "HOME",
                "PAGEUP",
                "DELETE",
                "END",
                "PAGEDOWN",
                "RIGHT",
                "LEFT",
                "DOWN",
                "UP",
                "NUMLOCKCLEAR",
                "KP_DIVIDE",
                "KP_MULTIPLY",
                "KP_MINUS",
                "KP_PLUS",
                "KP_ENTER",
                "KP_PERIOD",
                "NONUSBACKSLASH",
                "APPLICATION",
                "POWER",
                "KP_EQUALS",
                "EXECUTE",
                "HELP",
                "MENU",
                "SELECT",
                "STOP",
                "AGAIN",
                "UNDO",
                "CUT",
                "COPY",
                "PASTE",
                "FIND",
                "MUTE",
                "VOLUMEUP",
                "VOLUMEDOWN",
                "KP_COMMA",
                "KP_EQUALSAS400",
                "ALTERASE",
                "SYSREQ",
                "CANCEL",
                "CLEAR",
                "PRIOR",
                "RETURN2",
                "SEPARATOR",
                "OUT",
                "OPER",
                "CLEARAGAIN",
                "CRSEL",
                "EXSEL",
                "KP_00",
                "KP_000",
                "THOUSANDSSEPARATOR",
                "DECIMALSEPARATOR",
                "CURRENCYUNIT",
                "CURRENCYSUBUNIT",
                "KP_LEFTPAREN",
                "KP_RIGHTPAREN",
                "KP_LEFTBRACE",
                "KP_RIGHTBRACE",
                "KP_TAB",
                "KP_BACKSPACE",
                "KP_XOR",
                "KP_POWER",
                "KP_PERCENT",
                "KP_LESS",
                "KP_GREATER",
                "KP_AMPERSAND",
                "KP_DBLAMPERSAND",
                "KP_VERTICALBAR",
                "KP_DBLVERTICALBAR",
                "KP_COLON",
                "KP_HASH",
                "KP_SPACE",
                "KP_AT",
                "KP_EXCLAM",
                "KP_MEMSTORE",
                "KP_MEMRECALL",
                "KP_MEMCLEAR",
                "KP_MEMADD",
                "KP_MEMSUBTRACT",
                "KP_MEMMULTIPLY",
                "KP_MEMDIVIDE",
                "KP_PLUSMINUS",
                "KP_CLEAR",
                "KP_CLEARENTRY",
                "KP_BINARY",
                "KP_OCTAL",
                "KP_DECIMAL",
                "KP_HEXADECIMAL",
                "LCTRL",
                "LSHIFT",
                "LALT",
                "LGUI",
                "RCTRL",
                "RSHIFT",
                "RALT",
                "RGUI",
                "MODE",
                "SLEEP",
                "WAKE",
                "CHANNEL_INCREMENT",
                "CHANNEL_DECREMENT",
                "MEDIA_PLAY",
                "MEDIA_PAUSE",
                "MEDIA_RECORD",
                "MEDIA_FAST_FORWARD",
                "MEDIA_REWIND",
                "MEDIA_NEXT_TRACK",
                "MEDIA_PREVIOUS_TRACK",
                "MEDIA_STOP",
                "MEDIA_EJECT",
                "MEDIA_PLAY_PAUSE",
                "MEDIA_SELECT",
                "AC_NEW",
                "AC_OPEN",
                "AC_CLOSE",
                "AC_EXIT",
                "AC_SAVE",
                "AC_PRINT",
                "AC_PROPERTIES",
                "AC_SEARCH",
                "AC_HOME",
                "AC_BACK",
                "AC_FORWARD",
                "AC_STOP",
                "AC_REFRESH",
                "AC_BOOKMARKS",
                "SOFTLEFT",
                "SOFTRIGHT",
                "CALL",
                "ENDCALL",
            ),
        )
    }

    fun resolve(raw: String): OverlayInputKey? {
        if (raw.isEmpty()) return null
        mouseButtons[raw]?.let { return OverlayInputKey.Mouse(it) }
        if (raw in sdlScancodes) return OverlayInputKey.Scancode(raw)
        return null
    }
}
