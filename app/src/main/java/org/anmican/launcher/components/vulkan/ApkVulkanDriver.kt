/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.content.Context
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R

/**
 * Resolves uncompressed Vulkan HAL drivers directly inside the signed APK(s) for zero-copy loading.
 * Because APK contents are protected by package signing, no runtime SHA-256 sidecar verification is needed.
 */
internal object ApkVulkanDriver {
    fun findLinkerPath(context: Context, assetPath: String): String? {
        val info = context.applicationInfo
        val apks = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
        return findLinkerPath(apks.map(::File), assetPath)
    }

    internal fun findLinkerPath(apks: List<File>, assetPath: String): String? {
        val entryName = "assets/$assetPath"
        for (apk in apks) {
            ZipFile(apk).use { zip ->
                val entry = zip.getEntry(entryName) ?: return@use
                if (entry.method != ZipEntry.STORED) {
                    throw InvalidState(R.string.bundled_vulkan_driver_must_be_uncompressed)
                }
                return "${apk.absolutePath}!/$entryName"
            }
        }
        return null
    }
}
