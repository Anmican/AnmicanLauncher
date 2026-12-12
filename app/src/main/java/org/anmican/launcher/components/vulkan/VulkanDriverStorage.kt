/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.vulkan

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.anmican.launcher.components.common.storage.ComponentStorage
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.VulkanDriver
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Driver files and cross-process lifetime protection, independent of application settings. */
internal class VulkanDriverStorage(privateRoot: File) {
    data class Imported(val name: String, val sha256: String)

    private val driverId = Regex("[a-zA-Z0-9-]+")
    private val driverRoot = privateRoot.resolve("vulkan")

    private fun storage(id: String): ComponentStorage {
        require(driverId.matches(id)) { "驱动 ID 无效" }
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
            checkNotNull(approvedSha256) { "请先确认 Vulkan 驱动并重新检测" }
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
                check(file.isFile) { "Vulkan 驱动文件缺失" }
                checkApprovedDigest(DriverBinary.sha256(file), approvedSha256)
                VulkanDriver.Custom(file)
            }
        }
    }

    private fun checkApprovedDigest(actual: String, approved: String?) {
        check(actual == approved) { "Vulkan 驱动文件已变更，请重新确认后再检测" }
    }

    fun importDriver(context: Context, uri: Uri, id: String, fallbackName: String): Imported {
        require(uri.scheme == "content") { "请通过系统文件选择器选择驱动" }
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()?.take(160)?.ifBlank { null } ?: fallbackName
        val hash =
            resolver.openInputStream(uri)?.use { importStream(it, id) } ?: error("无法读取驱动")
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
