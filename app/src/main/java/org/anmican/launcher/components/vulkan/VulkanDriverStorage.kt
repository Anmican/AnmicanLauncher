/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.storage.ComponentStorage
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.VulkanDriver

/** Driver files and cross-process lifetime protection, independent of application settings. */
internal class VulkanDriverStorage(privateRoot: File) {
    data class Imported(val name: String, val sha256: String)

    private val driverId = Regex("[a-zA-Z0-9-]+")
    private val driverRoot = privateRoot.resolve("vulkan")

    private fun storage(id: String): ComponentStorage {
        require(driverId.matches(id)) { appString(R.string.invalid_driver_id) }
        val legacy = driverRoot.resolve(id).toPath()
        val path = if (Files.isDirectory(legacy, NOFOLLOW_LINKS)) legacy
            else driverRoot.resolve("$id.so").toPath()
        return ComponentStorage(path)
    }

    fun file(id: String): File {
        val path = storage(id).path
        return if (Files.isDirectory(path, NOFOLLOW_LINKS)) path.resolve("driver.so").toFile()
            else path.toFile()
    }

    /** Verify that a custom driver matches the selected component's digest. */
    fun resolveDriver(
        source: VulkanSource,
        context: Context,
        componentId: String,
        approvedSha256: String?,
    ): VulkanDriver {
        if (source != VulkanSource.SYSTEM) {
            checkNotNull(approvedSha256) { appString(R.string.confirm_driver) }
        }
        return when (source) {
            VulkanSource.SYSTEM -> VulkanDriver.System
            VulkanSource.BUNDLED -> {
                val bundled = BundledVulkanDriver.require(context)
                checkApprovedDigest(bundled.inspect().sha256, approvedSha256)
                VulkanDriver.Custom(bundled.linkerPath)
            }

            VulkanSource.IMPORTED -> {
                val file = file(componentId).canonicalFile
                check(file.isFile) { appString(R.string.vulkan_driver_file_missing) }
                checkApprovedDigest(DriverBinary.sha256(file), approvedSha256)
                VulkanDriver.Custom(file)
            }
        }
    }

    private fun checkApprovedDigest(actual: String, approved: String?) {
        check(actual == approved) { appString(R.string.driver_changed) }
    }

    fun importDriver(context: Context, uri: Uri, id: String, fallbackName: String): Imported {
        require(uri.scheme == "content") { context.getString(R.string.choose_driver_file) }
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()?.take(160)?.ifBlank { null } ?: fallbackName
        val hash =
            resolver.openInputStream(uri)?.use { importStream(it, id) } ?: error(context.getString(R.string.cannot_read_driver))
        return Imported(name, hash)
    }

    fun importStream(input: InputStream, id: String): String =
        storage(id).createFile { output -> DriverBinary.validateAndCopy(input, output) }

    fun acquireUse(id: String): AutoCloseable? = when (id) {
        "vulkan:system", "vulkan:bundled" -> null
        else -> storage(id).acquireUse()
    }

    fun remove(id: String) = storage(id).remove()
}
