/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile

internal fun readModIcon(file: File): ByteArray? = runCatching {
    val iconPath = readLocalModMetadata(file).iconPath ?: "icon.png"
    ZipFile(file).use { jar ->
        val entry = jar.getEntry(iconPath) ?: return@use null
        if (entry.size !in 1L..(1024L * 1024L)) return@use null
        jar.getInputStream(entry).use { stream ->
            ByteArray(entry.size.toInt()).also { DataInputStream(stream).readFully(it) }
        }
    }
}.getOrNull()
