/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.view.KeyEvent

/**
 * Case-sensitive mapper from ACL 1.0 / SDL3 scancode names to Android [KeyEvent] keycodes.
 *
 * Why Android [KeyEvent] keycodes are retained as the bridge into `libSDL3.so`:
 * - `SDL_SendKeyboardKey` is an internal symbol not exported by upstream `libSDL3.so`.
 * - `SDL_PushEvent` bypasses SDL's internal `SDL_GetKeyboardState` / `SDL_GetModState` updates.
 * - `SDL_GetKeyboardFocus` / `SDL_GetKeyFromScancode` are not thread-safe when called from the Android UI thread.
 * - `SDLActivity.onNativeKeyDown` / `onNativeKeyUp` is the thread-safe, officially supported entry point
 *   that updates SDL keyboard state, modifier flags, and the event queue in lockstep with physical keyboards.
 */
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
        put("KP_COMMA", KeyEvent.KEYCODE_NUMPAD_COMMA)
        put("KP_LEFTPAREN", KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN)
        put("KP_RIGHTPAREN", KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN)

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
        put("MENU", KeyEvent.KEYCODE_MENU)
        put("POWER", KeyEvent.KEYCODE_POWER)
        put("SYSREQ", KeyEvent.KEYCODE_SYSRQ)
        put("SELECT", KeyEvent.KEYCODE_DPAD_CENTER)
        put("NONUSBACKSLASH", KeyEvent.KEYCODE_BACKSLASH)

        put("MUTE", KeyEvent.KEYCODE_VOLUME_MUTE)
        put("VOLUMEUP", KeyEvent.KEYCODE_VOLUME_UP)
        put("VOLUMEDOWN", KeyEvent.KEYCODE_VOLUME_DOWN)
        put("MEDIA_PLAY", KeyEvent.KEYCODE_MEDIA_PLAY)
        put("MEDIA_PAUSE", KeyEvent.KEYCODE_MEDIA_PAUSE)
        put("MEDIA_PLAY_PAUSE", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        put("MEDIA_STOP", KeyEvent.KEYCODE_MEDIA_STOP)
        put("MEDIA_NEXT_TRACK", KeyEvent.KEYCODE_MEDIA_NEXT)
        put("MEDIA_PREVIOUS_TRACK", KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        put("MEDIA_FAST_FORWARD", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        put("MEDIA_REWIND", KeyEvent.KEYCODE_MEDIA_REWIND)
        put("MEDIA_RECORD", KeyEvent.KEYCODE_MEDIA_RECORD)
        put("MEDIA_EJECT", KeyEvent.KEYCODE_MEDIA_EJECT)
        put("CHANNEL_INCREMENT", KeyEvent.KEYCODE_CHANNEL_UP)
        put("CHANNEL_DECREMENT", KeyEvent.KEYCODE_CHANNEL_DOWN)
        put("AC_HOME", KeyEvent.KEYCODE_HOME)
        put("AC_BACK", KeyEvent.KEYCODE_BACK)
        put("AC_SEARCH", KeyEvent.KEYCODE_SEARCH)
        put("AC_BOOKMARKS", KeyEvent.KEYCODE_BOOKMARK)
        put("SOFTLEFT", KeyEvent.KEYCODE_SOFT_LEFT)
        put("SOFTRIGHT", KeyEvent.KEYCODE_SOFT_RIGHT)
        put("CALL", KeyEvent.KEYCODE_CALL)
        put("ENDCALL", KeyEvent.KEYCODE_ENDCALL)
        put("CLEAR", KeyEvent.KEYCODE_CLEAR)
        put("HELP", KeyEvent.KEYCODE_HELP)
        put("CUT", KeyEvent.KEYCODE_CUT)
        put("COPY", KeyEvent.KEYCODE_COPY)
        put("PASTE", KeyEvent.KEYCODE_PASTE)
        put("SLEEP", KeyEvent.KEYCODE_SLEEP)
        put("WAKE", KeyEvent.KEYCODE_WAKEUP)
    }

    fun toAndroidKeyCode(scancodeName: String): Int? = map[scancodeName]
}
