/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.vulkan

import android.content.Context
import org.json.JSONArray
import java.io.File

object KnownVulkanDrivers {
    data class Identity(val name: String, val sha256: String, val source: String?) {
        val known: Boolean get() = source != null
    }

    fun identify(context: Context, file: File, name: String = file.name): Identity =
        identify(context, name, DriverBinary.sha256(file))

    fun identify(context: Context, name: String, sha256: String): Identity {
        val catalog = context.resources.openRawResource(R.raw.known_vulkan_drivers)
            .bufferedReader().use { JSONArray(it.readText()) }
        for (index in 0 until catalog.length()) {
            val entry = catalog.getJSONObject(index)
            val files = entry.getJSONArray("files")
            for (fileIndex in 0 until files.length()) {
                if (files.getJSONObject(fileIndex).getString("sha256")
                        .equals(sha256, ignoreCase = true)
                ) {
                    return Identity(name, sha256, entry.getString("source"))
                }
            }
        }
        return Identity(name, sha256, null)
    }
}
