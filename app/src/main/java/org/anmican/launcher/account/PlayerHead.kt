/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

private val textureUrl = Regex("https?://textures[.]minecraft[.]net/texture/([0-9a-f]{1,64})")

internal fun textureHash(url: String): String? = textureUrl.matchEntire(url)?.groupValues?.get(1)

// Java skins use the same head UVs in both the modern and legacy layout.
internal fun playerHead(legacy: Boolean, pixel: (Int, Int) -> Int): IntArray {
    // Old skins sometimes filled the unused transparent region with opaque paint.
    val ignoreHat = legacy && (0 until 32).all { y ->
        (32 until 64).all { x -> pixel(x, y) ushr 24 >= 128 }
    }
    return IntArray(64) { i ->
        val x = i % 8
        val y = 8 + i / 8
        val face = pixel(8 + x, y)
        val hat = if (ignoreHat) 0 else pixel(40 + x, y)
        val alpha = hat ushr 24
        fun channel(shift: Int): Int {
            val base = (face ushr shift) and 255
            val overlay = (hat ushr shift) and 255
            return ((base * (255 - alpha) + overlay * alpha + 127) / 255) shl shift
        }
        (255 shl 24) or channel(16) or channel(8) or channel(0)
    }
}
