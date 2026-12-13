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
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.storage.ComponentDirectoryStorage
import org.anmican.vulkan.DriverBinary

/** Driver files and cross-process lifetime protection, independent of application settings. */
internal class VulkanDriverStorage(private val privateRoot: File) {
    data class Imported(val name: String, val sha256: String)

    private val driverId = Regex("[a-zA-Z0-9-]+")
    private val driverRoot = privateRoot.resolve("vulkan")

    fun file(id: String): File {
        if (!driverId.matches(id)) throw InvalidInput(R.string.invalid_driver_id)
        return driverRoot.resolve(id).resolve("driver.so")
    }

    fun discoverIds(): List<String> {
        val entries = try {
            Files.newDirectoryStream(driverRoot.toPath())
        } catch (_: NoSuchFileException) {
            return emptyList()
        }
        return entries.use { directories ->
            directories.filter { directory ->
                driverId.matches(directory.fileName.toString()) &&
                        attributes(directory)?.isDirectory == true &&
                        attributes(directory.resolve(".importing")) == null &&
                        attributes(directory.resolve("driver.so"))?.isRegularFile == true
            }.map { it.fileName.toString() }.sorted()
        }
    }

    private fun attributes(path: Path): BasicFileAttributes? = try {
        Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    } catch (_: NoSuchFileException) {
        null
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

    fun importStream(input: java.io.InputStream, id: String): String {
        var hash: String? = null
        directory(id).create {
            Files.newOutputStream(file(id).toPath(), CREATE_NEW, WRITE).use { output ->
                hash = try {
                    DriverBinary.validateAndCopy(input, output)
                } catch (error: DriverBinary.InvalidDriver) {
                    throw IllegalArgumentException(appString(error.reason), error)
                }
            }
        }
        return requireNotNull(hash)
    }

    private fun lockFile(id: String) = privateRoot.toPath().resolve("vulkan-locks").resolve(
        MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) })

    private fun directory(id: String) =
        ComponentDirectoryStorage(file(id).parentFile!!.toPath(), lockFile(id))

    fun acquireUse(id: String): AutoCloseable = ComponentDirectoryStorage(
        driverRoot.toPath(), lockFile(id)
    ).acquireUse()

    fun remove(id: String) = directory(id).remove()

}
