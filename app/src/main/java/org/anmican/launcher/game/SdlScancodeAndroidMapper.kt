/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.view.KeyEvent
import java.util.Locale

internal object SdlScancodeAndroidMapper {
    private val map: Map<String, Int> = buildMap {
        for (i in 0..25) {
            val ch = ('A' + i).toString()
            put(ch, KeyEvent.KEYCODE_A + i)
        }
        for (d in 0..9) {
            put(d.toString(), KeyEvent.KEYCODE_0 + d)
        }
        for (f in 1..12) {
            put("F$f", KeyEvent.KEYCODE_F1 + (f - 1))
        }
        for (kp in 0..9) {
            put("KP_$kp", KeyEvent.KEYCODE_NUMPAD_0 + kp)
        }

        put("KP_PERIOD", KeyEvent.KEYCODE_NUMPAD_DOT)
        put("KP_DIVIDE", KeyEvent.KEYCODE_NUMPAD_DIVIDE)
        put("KP_MULTIPLY", KeyEvent.KEYCODE_NUMPAD_MULTIPLY)
        put("KP_MINUS", KeyEvent.KEYCODE_NUMPAD_SUBTRACT)
        put("KP_PLUS", KeyEvent.KEYCODE_NUMPAD_ADD)
        put("KP_ENTER", KeyEvent.KEYCODE_NUMPAD_ENTER)
        put("KP_EQUALS", KeyEvent.KEYCODE_NUMPAD_EQUALS)

        put("SPACE", KeyEvent.KEYCODE_SPACE)
        put("ESCAPE", KeyEvent.KEYCODE_ESCAPE)
        put("TAB", KeyEvent.KEYCODE_TAB)
        put("RETURN", KeyEvent.KEYCODE_ENTER)
        put("BACKSPACE", KeyEvent.KEYCODE_DEL)
        put("INSERT", KeyEvent.KEYCODE_INSERT)
        put("DELETE", KeyEvent.KEYCODE_FORWARD_DEL)
        put("RIGHT", KeyEvent.KEYCODE_DPAD_RIGHT)
        put("LEFT", KeyEvent.KEYCODE_DPAD_LEFT)
        put("DOWN", KeyEvent.KEYCODE_DPAD_DOWN)
        put("UP", KeyEvent.KEYCODE_DPAD_UP)
        put("PAGEUP", KeyEvent.KEYCODE_PAGE_UP)
        put("PAGEDOWN", KeyEvent.KEYCODE_PAGE_DOWN)
        put("HOME", KeyEvent.KEYCODE_MOVE_HOME)
        put("END", KeyEvent.KEYCODE_MOVE_END)
        put("CAPSLOCK", KeyEvent.KEYCODE_CAPS_LOCK)
        put("SCROLLLOCK", KeyEvent.KEYCODE_SCROLL_LOCK)
        put("NUMLOCKCLEAR", KeyEvent.KEYCODE_NUM_LOCK)
        put("PRINTSCREEN", KeyEvent.KEYCODE_SYSRQ)
        put("PAUSE", KeyEvent.KEYCODE_BREAK)

        put("APOSTROPHE", KeyEvent.KEYCODE_APOSTROPHE)
        put("COMMA", KeyEvent.KEYCODE_COMMA)
        put("MINUS", KeyEvent.KEYCODE_MINUS)
        put("PERIOD", KeyEvent.KEYCODE_PERIOD)
        put("SLASH", KeyEvent.KEYCODE_SLASH)
        put("SEMICOLON", KeyEvent.KEYCODE_SEMICOLON)
        put("EQUALS", KeyEvent.KEYCODE_EQUALS)
        put("LEFTBRACKET", KeyEvent.KEYCODE_LEFT_BRACKET)
        put("BACKSLASH", KeyEvent.KEYCODE_BACKSLASH)
        put("RIGHTBRACKET", KeyEvent.KEYCODE_RIGHT_BRACKET)
        put("GRAVE", KeyEvent.KEYCODE_GRAVE)

        put("LSHIFT", KeyEvent.KEYCODE_SHIFT_LEFT)
        put("RSHIFT", KeyEvent.KEYCODE_SHIFT_RIGHT)
        put("LCTRL", KeyEvent.KEYCODE_CTRL_LEFT)
        put("RCTRL", KeyEvent.KEYCODE_CTRL_RIGHT)
        put("LALT", KeyEvent.KEYCODE_ALT_LEFT)
        put("RALT", KeyEvent.KEYCODE_ALT_RIGHT)
        put("LGUI", KeyEvent.KEYCODE_META_LEFT)
        put("RGUI", KeyEvent.KEYCODE_META_RIGHT)
        put("APPLICATION", KeyEvent.KEYCODE_MENU)
    }

    fun toAndroidKeyCode(scancodeName: String): Int? =
        map[scancodeName.trim().uppercase(Locale.ROOT).removePrefix("SDL_SCANCODE_")]
}
