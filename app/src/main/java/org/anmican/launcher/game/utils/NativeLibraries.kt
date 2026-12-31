/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.utils

import android.content.Context
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R

internal object NativeLibraries {
    private val bootstrapLibraries = setOf(
        "libglfw.so", "libSDL3.so",
        "libanmican_sdl.so", "libanmican_game_hooks.so", "libc++_shared.so",
    )

    fun bridgeBytes(context: Context): ByteArray {
        val entryName = "lib/arm64-v8a/libanmican_bridge.so"
        for (apk in apkPaths(context)) {
            ZipFile(apk).use { zip ->
                val entry = zip.getEntry(entryName) ?: return@use
                return zip.getInputStream(entry).use { it.readBytes() }
            }
        }
        throw InvalidState(R.string.apk_missing, entryName)
    }

    private fun apkPaths(context: Context) =
        listOf(context.applicationInfo.sourceDir) + context.applicationInfo.splitSourceDirs.orEmpty()

    /** The actual owning APK may be an ABI split. These are linker paths. */
    fun directPath(context: Context, name: String): String = directPath(apkPaths(context), name)

    fun directPath(apks: List<String>, name: String): String {
        if (name !in bootstrapLibraries)
            throw InvalidInput(R.string.cannot_load_library_directly_from_apk, name)
        val entryName = "lib/arm64-v8a/$name"
        for (apk in apks) {
            ZipFile(apk).use { zip ->
                val entry = zip.getEntry(entryName) ?: return@use
                if (entry.method != ZipEntry.STORED)
                    throw InvalidState(R.string.must_be_uncompressed, entryName)
                return "$apk!/$entryName"
            }
        }
        throw InvalidState(R.string.apk_missing, entryName)
    }
}
