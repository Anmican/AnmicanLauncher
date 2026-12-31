/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.util.Locale
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R

/** Append missing options during installation or repair. Empty values belong to the user. */
object GameOptions {
    data class HudOptions(
        val guiScale: Int = 0,
        val forceUnicodeFont: Boolean = false,
    )

    data class ActionKeyBindings(
        val hotbarSlots: List<String?> = List(9) { (it + 1).toString() },
        val swapOffhand: String? = "F",
        val drop: String? = "Q",
        val inventory: String? = "E",
        val chat: String? = "T",
    )

    fun readHudOptions(gameDir: Path): HudOptions {
        val options = gameDir.resolve("options.txt")
        if (Files.notExists(options)) return HudOptions()
        var guiScale = 0
        var forceUnicodeFont = false
        val content = String(Files.readAllBytes(options), Charsets.UTF_8)
        content.removePrefix("\uFEFF").lineSequence().forEach { line ->
            when {
                line.startsWith("guiScale:") -> {
                    guiScale = line.substringAfter(':').trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                }

                line.startsWith("forceUnicodeFont:") -> {
                    forceUnicodeFont =
                        line.substringAfter(':').trim().equals("true", ignoreCase = true)
                }
            }
        }
        return HudOptions(guiScale = guiScale, forceUnicodeFont = forceUnicodeFont)
    }

    fun readActionKeyBindings(gameDir: Path): ActionKeyBindings {
        val options = gameDir.resolve("options.txt")
        if (Files.notExists(options)) return ActionKeyBindings()
        val slots = MutableList<String?>(9) { (it + 1).toString() }
        var swapOffhand: String? = "F"
        var drop: String? = "Q"
        var inventory: String? = "E"
        var chat: String? = "T"

        val content = String(Files.readAllBytes(options), Charsets.UTF_8)
        content.removePrefix("\uFEFF").lineSequence().forEach { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) return@forEach
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            when {
                key.startsWith("key_key.hotbar.") -> {
                    val slotIdx = key.removePrefix("key_key.hotbar.").toIntOrNull()?.minus(1)
                    if (slotIdx != null && slotIdx in 0..8) {
                        slots[slotIdx] = resolveMinecraftKeyValue(value, slots[slotIdx])
                    }
                }

                key == "key_key.swapOffhand" -> swapOffhand =
                    resolveMinecraftKeyValue(value, swapOffhand)

                key == "key_key.drop" -> drop = resolveMinecraftKeyValue(value, drop)
                key == "key_key.inventory" -> inventory = resolveMinecraftKeyValue(value, inventory)
                key == "key_key.chat" -> chat = resolveMinecraftKeyValue(value, chat)
            }
        }
        return ActionKeyBindings(
            hotbarSlots = slots.toList(),
            swapOffhand = swapOffhand,
            drop = drop,
            inventory = inventory,
            chat = chat,
        )
    }

    private fun resolveMinecraftKeyValue(raw: String, fallback: String?): String? {
        val normalized = raw.trim().lowercase(Locale.ROOT)
        if (normalized == "key.keyboard.unknown") return null
        return parseMinecraftKeyToken(normalized) ?: fallback
    }

    internal fun parseMinecraftKeyToken(raw: String): String? {
        val normalized = raw.trim().lowercase(Locale.ROOT)
        return when {
            normalized.startsWith("key.keyboard.") -> {
                val suffix = normalized.removePrefix("key.keyboard.")
                when {
                    suffix.length == 1 && suffix[0] in 'a'..'z' -> suffix.uppercase(Locale.ROOT)
                    suffix.length == 1 && suffix[0] in '0'..'9' -> suffix
                    suffix.startsWith("f") && suffix.drop(1)
                        .toIntOrNull() in 1..24 -> suffix.uppercase(Locale.ROOT)

                    suffix.startsWith("keypad.") -> {
                        val kp = suffix.removePrefix("keypad.")
                        if (kp.length == 1 && kp[0] in '0'..'9') "KP_$kp" else minecraftKeyAliases["keypad.$kp"]
                    }

                    else -> minecraftKeyAliases[suffix]
                }
            }

            normalized.startsWith("key.mouse.") -> {
                val suffix = normalized.removePrefix("key.mouse.")
                when (suffix) {
                    "left", "0" -> "MOUSE_LEFT"
                    "right", "1" -> "MOUSE_RIGHT"
                    "middle", "2" -> "MOUSE_MIDDLE"
                    "4" -> "MOUSE_X1"
                    "5" -> "MOUSE_X2"
                    else -> null
                }
            }

            else -> null
        }
    }

    private val minecraftKeyAliases: Map<String, String> = mapOf(
        "space" to "SPACE",
        "escape" to "ESCAPE",
        "tab" to "TAB",
        "enter" to "RETURN",
        "backspace" to "BACKSPACE",
        "insert" to "INSERT",
        "delete" to "DELETE",
        "right" to "RIGHT",
        "left" to "LEFT",
        "down" to "DOWN",
        "up" to "UP",
        "page.up" to "PAGEUP",
        "page.down" to "PAGEDOWN",
        "home" to "HOME",
        "end" to "END",
        "caps.lock" to "CAPSLOCK",
        "scroll.lock" to "SCROLLLOCK",
        "num.lock" to "NUMLOCKCLEAR",
        "print.screen" to "PRINTSCREEN",
        "pause" to "PAUSE",
        "apostrophe" to "APOSTROPHE",
        "comma" to "COMMA",
        "minus" to "MINUS",
        "period" to "PERIOD",
        "slash" to "SLASH",
        "semicolon" to "SEMICOLON",
        "equal" to "EQUALS",
        "left.bracket" to "LEFTBRACKET",
        "backslash" to "BACKSLASH",
        "right.bracket" to "RIGHTBRACKET",
        "grave.accent" to "GRAVE",
        "left.shift" to "LSHIFT",
        "right.shift" to "RSHIFT",
        "left.control" to "LCTRL",
        "right.control" to "RCTRL",
        "left.alt" to "LALT",
        "right.alt" to "RALT",
        "left.win" to "LGUI",
        "left.super" to "LGUI",
        "right.win" to "RGUI",
        "right.super" to "RGUI",
        "menu" to "APPLICATION",
        "keypad.decimal" to "KP_PERIOD",
        "keypad.divide" to "KP_DIVIDE",
        "keypad.multiply" to "KP_MULTIPLY",
        "keypad.subtract" to "KP_MINUS",
        "keypad.add" to "KP_PLUS",
        "keypad.enter" to "KP_ENTER",
        "keypad.equal" to "KP_EQUALS",
    )

    fun language(value: String): String =
        value.trim().lowercase(Locale.ROOT).also {
            if (!it.matches(Regex("[a-z0-9_]*"))) throw InvalidInput(R.string.invalid_game_language)
        }

    fun ensureDefaults(
        gameDir: Path,
        defaultLanguage: String,
        autoFillFullscreen: Boolean = true,
        useOpenGl: Boolean = false,
    ): Boolean {
        if (defaultLanguage.isBlank() && !autoFillFullscreen && !useOpenGl) return false
        val options = gameDir.resolve("options.txt")
        val content = if (Files.notExists(options)) "" else String(
            Files.readAllBytes(options),
            Charsets.UTF_8
        )
        val lines = content.removePrefix("\uFEFF").lineSequence()
        val missing = buildList {
            if (defaultLanguage.isNotBlank() && lines.none { it.startsWith("lang:") }) {
                add("lang:" + language(defaultLanguage))
            }
            if (autoFillFullscreen && lines.none { it.startsWith("fullscreen:") }) {
                add("fullscreen:true")
            }
            if (useOpenGl && lines.none { it.startsWith("mipmapLevels:") }) {
                add("mipmapLevels:0")
            }
        }
        if (missing.isEmpty()) return false
        val newline = Regex("\r\n|\n|\r").find(content)?.value ?: "\n"
        val separator = if (content.isEmpty() || content.last() in "\r\n") "" else newline
        val suffix = missing.joinToString(newline, prefix = separator, postfix = newline)
        Files.write(options, suffix.toByteArray(Charsets.UTF_8), CREATE, APPEND)
        return true
    }
}
