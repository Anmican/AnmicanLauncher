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
import org.anmican.vulkan.DriverBinary

internal class BundledVulkanDriver private constructor(private val apk: File) {
    val linkerPath: String get() = "${apk.absolutePath}!/$ENTRY"

    data class DriverInfo(val sha256: String, val sizeBytes: Long)

    fun inspect(): DriverInfo = ZipFile(apk).use { zip ->
        val driver = zip.getEntry(ENTRY) ?: throw InvalidState(R.string.bundled_vulkan_driver_missing_from_apk)
        val digest = zip.getInputStream(driver).use(DriverBinary::sha256)
        val sidecar =
            zip.getEntry("$ENTRY.sha256") ?: throw InvalidState(R.string.bundled_driver_checksum_missing)
        val expected = zip.getInputStream(sidecar).bufferedReader().use { it.readText().trim() }
        if (digest != expected) throw InvalidState(R.string.bundled_vulkan_driver_checksum_mismatch)
        DriverInfo(digest, driver.size)
    }

    companion object {
        private const val ENTRY = "assets/libvulkan_freedreno.so"

        fun require(context: Context): BundledVulkanDriver =
            find(context) ?: throw InvalidState(R.string.bundled_vulkan_driver_missing_from_apk)

        fun find(context: Context): BundledVulkanDriver? {
            val info = context.applicationInfo
            val apks = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
            return find(apks.map(::File))
        }

        internal fun find(apks: List<File>): BundledVulkanDriver? {
            for (apk in apks) {
                ZipFile(apk).use { zip ->
                    val entry = zip.getEntry(ENTRY) ?: return@use
                    if (entry.method != ZipEntry.STORED)
                        throw InvalidState(R.string.bundled_vulkan_driver_must_be_uncompressed)
                    return BundledVulkanDriver(apk)
                }
            }
            return null
        }
    }
}
