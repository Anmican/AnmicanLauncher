/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.content.Context
import org.anmican.vulkan.DriverBinary
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal class BundledVulkanDriver private constructor(private val apk: File) {
    val linkerPath: String get() = "${apk.absolutePath}!/$ENTRY"

    data class DriverInfo(val sha256: String, val sizeBytes: Long)

    fun inspect(): DriverInfo = ZipFile(apk).use { zip ->
        val driver = checkNotNull(zip.getEntry(ENTRY)) { "APK 中缺少随包 Vulkan 驱动" }
        val digest = zip.getInputStream(driver).use(DriverBinary::sha256)
        val sidecar =
            checkNotNull(zip.getEntry("$ENTRY.sha256")) { "APK 中缺少随包 Vulkan 驱动校验值" }
        val expected = zip.getInputStream(sidecar).bufferedReader().use { it.readText().trim() }
        check(digest == expected) { "随包 Vulkan 驱动与校验值不一致" }
        DriverInfo(digest, driver.size)
    }

    companion object {
        private const val ENTRY = "assets/libvulkan_freedreno.so"

        fun require(context: Context): BundledVulkanDriver =
            checkNotNull(find(context)) { "APK 中缺少随包 Vulkan 驱动" }

        fun find(context: Context): BundledVulkanDriver? {
            val info = context.applicationInfo
            val apks = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
            return find(apks.map(::File))
        }

        internal fun find(apks: List<File>): BundledVulkanDriver? {
            for (apk in apks) {
                ZipFile(apk).use { zip ->
                    val entry = zip.getEntry(ENTRY) ?: return@use
                    check(entry.method == ZipEntry.STORED) { "APK 中的随包 Vulkan 驱动必须未压缩" }
                    return BundledVulkanDriver(apk)
                }
            }
            return null
        }
    }
}
