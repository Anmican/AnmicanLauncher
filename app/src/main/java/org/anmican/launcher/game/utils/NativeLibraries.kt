/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.utils

import android.content.Context
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.anmican.launcher.Messages

internal object NativeLibraries {
    private val bootstrapLibraries =
        setOf("libSDL3.so", "libanmican_sdl_input.so", "libanmican_game_hooks.so", "libc++_shared.so")

    /** The actual owning APK may be an ABI split. These are linker paths. */
    fun directPath(context: Context, name: String): String = directPath(
        listOf(context.applicationInfo.sourceDir) + context.applicationInfo.splitSourceDirs.orEmpty(),
        name,
    )

    fun directPath(apks: List<String>, name: String): String {
        require(name in bootstrapLibraries) { Messages.cannotLoadLibraryDirectlyFromApk(name) }
        val entryName = "lib/arm64-v8a/$name"
        for (apk in apks) {
            ZipFile(apk).use { zip ->
                val entry = zip.getEntry(entryName) ?: return@use
                check(entry.method == ZipEntry.STORED) { Messages.mustBeUncompressed(entryName) }
                return "$apk!/$entryName"
            }
        }
        error(Messages.apkMissing(entryName))
    }
}
