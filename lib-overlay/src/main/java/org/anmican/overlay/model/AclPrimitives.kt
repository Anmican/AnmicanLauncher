/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay.model

import java.util.Locale

class AclParseException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * ACL 1.0 Section 4.1 localizable text value: either a plain string or a non-empty map
 * from BCP 47 language tags to strings with case-insensitive fallback resolution.
 */
sealed interface AclText {
    fun resolve(locale: Locale = Locale.getDefault()): String = resolve(locale.toLanguageTag())

    fun resolve(languageTag: String): String

    data class Plain(val value: String) : AclText {
        override fun resolve(languageTag: String): String = value
    }

    data class Localized(val translations: Map<String, String>) : AclText {
        init {
            if (translations.isEmpty()) {
                throw AclParseException("Localized Text object must not be empty")
            }
            val seen = HashSet<String>(translations.size)
            for (tag in translations.keys) {
                if (tag.isBlank() || tag.any { it.isWhitespace() }) {
                    throw AclParseException("Localized Text language tag must not be blank or contain whitespace: '$tag'")
                }
                val normalized = tag.lowercase(Locale.ROOT)
                if (!seen.add(normalized)) {
                    throw AclParseException("Duplicate language tag differing only in case: $tag")
                }
            }
        }

        override fun resolve(languageTag: String): String {
            val entries = translations.entries
                .map { (tag, value) -> tag.lowercase(Locale.ROOT) to value }
                .sortedBy { it.first }

            val targetTag = normalizeIncomingTag(languageTag)
            if (targetTag.isNotEmpty() && targetTag != "und") {
                entries.firstOrNull { it.first == targetTag }?.let { return it.second }
                val primary = targetTag.substringBefore('-')
                if (primary.isNotEmpty()) {
                    matchLanguageGroup(entries, primary)?.let { return it }
                }
            }

            matchLanguageGroup(entries, "en")?.let { return it }
            matchLanguageGroup(entries, "zh")?.let { return it }
            return entries.first().second
        }

        private fun matchLanguageGroup(
            sortedEntries: List<Pair<String, String>>,
            primary: String,
        ): String? {
            sortedEntries.firstOrNull { it.first == primary }?.let { return it.second }
            val prefix = "$primary-"
            return sortedEntries.firstOrNull { it.first.startsWith(prefix) }?.second
        }
    }

    companion object {
        internal fun normalizeIncomingTag(raw: String): String =
            raw.trim().replace('_', '-').lowercase(Locale.ROOT)
    }
}

/**
 * ACL 1.0 Section 4.2 hexadecimal color parser/formatter (`#RRGGBB` or `#RRGGBBAA`).
 * Never delegates to Android `Color.parseColor`, which uses `#AARRGGBB`.
 */
object AclColor {
    fun parse(raw: String): Int {
        if (raw.isEmpty() || raw[0] != '#' || (raw.length != 7 && raw.length != 9)) {
            throw AclParseException("Invalid ACL color '$raw' (expected #RRGGBB or #RRGGBBAA)")
        }
        val r = parseHexByte(raw, 1)
        val g = parseHexByte(raw, 3)
        val b = parseHexByte(raw, 5)
        val a = if (raw.length == 9) parseHexByte(raw, 7) else 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun format(argb: Int): String {
        val a = (argb ushr 24) and 0xFF
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return if (a == 0xFF) {
            String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b)
        } else {
            String.format(Locale.ROOT, "#%02X%02X%02X%02X", r, g, b, a)
        }
    }

    private fun parseHexByte(raw: String, offset: Int): Int {
        val hi = hexDigit(raw[offset], raw)
        val lo = hexDigit(raw[offset + 1], raw)
        return (hi shl 4) or lo
    }

    private fun hexDigit(ch: Char, raw: String): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> throw AclParseException("Invalid hex character '$ch' in ACL color '$raw'")
    }
}

enum class AclRelativeAxis {
    WIDTH,
    HEIGHT,
}

sealed interface AclSize {
    data class Dp(val value: Float) : AclSize {
        init {
            if (!value.isFinite() || value < 0f) {
                throw AclParseException("DP size must be a finite non-negative number: $value")
            }
        }
    }

    data object Wrap : AclSize

    data class Relative(
        val value: Float,
        val relativeTo: AclRelativeAxis,
    ) : AclSize {
        init {
            if (!value.isFinite() || value < 0f || value > 1f) {
                throw AclParseException("Relative size value must be finite and in 0..1: $value")
            }
        }
    }
}

enum class AclCoordinateSpace {
    SCREEN,
    GAME,
}

data class AclWidgetLayout(
    val space: AclCoordinateSpace = AclCoordinateSpace.SCREEN,
    val x: Float,
    val y: Float,
    val width: AclSize,
    val height: AclSize,
) {
    init {
        if (!x.isFinite() || x < 0f || x > 1f) {
            throw AclParseException("Layout x must be finite and in 0..1: $x")
        }
        if (!y.isFinite() || y < 0f || y > 1f) {
            throw AclParseException("Layout y must be finite and in 0..1: $y")
        }
    }
}
