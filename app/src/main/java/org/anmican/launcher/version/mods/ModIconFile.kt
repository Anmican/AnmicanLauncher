/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.io.File
import java.util.zip.ZipFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

internal fun readModIcon(file: File): ByteArray? = ZipFile(file).use { jar ->
    fun bytes(name: String, limit: Int): ByteArray? {
        val entry = jar.getEntry(name) ?: return null
        if (entry.size !in 1L..limit.toLong()) return null
        return jar.getInputStream(entry).use { stream ->
            ByteArray(entry.size.toInt()).also { java.io.DataInputStream(stream).readFully(it) }
        }
    }

    val fabric = bytes("fabric.mod.json", 128 * 1024)?.let {
        Json.parseToJsonElement(it.decodeToString()).jsonObject["icon"]
    }
    val path = when (fabric) {
        is JsonPrimitive -> fabric.content
        is JsonObject -> fabric.entries.minByOrNull {
            kotlin.math.abs((it.key.toIntOrNull() ?: 4096) - 128)
        }?.value?.let { (it as? JsonPrimitive)?.content }
        else -> bytes("META-INF/neoforge.mods.toml", 128 * 1024)?.let {
            Regex("""(?m)^\s*logoFile\s*=\s*["']([^"']+)["']""").find(it.decodeToString())?.groupValues?.get(1)
        }
    }
    bytes(path ?: "icon.png", 1024 * 1024)
}
