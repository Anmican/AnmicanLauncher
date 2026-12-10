/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.loader

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.anmican.launcher.version.metadata.MavenLibrary

/** Top-level libraries use Maven identity. Other arrays keep overlay entries first. */
object VersionJsonMerge {
    fun merge(base: JsonObject, overlay: JsonObject): JsonObject {
        val merged = combine(base, overlay) as JsonObject
        val inherited = base["libraries"] as? JsonArray ?: return merged
        val overrides = overlay["libraries"] as? JsonArray ?: return merged
        val seen = mutableSetOf<MavenLibrary>()
        val libraries = (overrides + inherited).filter { entry ->
            coordinate(entry)?.let(seen::add) ?: true
        }
        return JsonObject(merged + ("libraries" to JsonArray(libraries)))
    }

    private fun coordinate(entry: JsonElement): MavenLibrary? {
        val name = ((entry as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: return null
        return runCatching { MavenLibrary.parse(name).copy(version = "") }.getOrNull()
    }

    private fun combine(base: JsonElement?, overlay: JsonElement): JsonElement = when {
        base is JsonObject && overlay is JsonObject -> JsonObject(base.toMutableMap().apply {
            overlay.forEach { (key, value) -> put(key, combine(base[key], value)) }
        })
        base is JsonArray && overlay is JsonArray -> JsonArray(overlay + base)
        else -> overlay
    }
}
