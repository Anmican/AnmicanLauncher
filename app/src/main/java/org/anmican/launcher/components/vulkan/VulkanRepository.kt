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
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.createFileAtomically
import org.anmican.launcher.components.deleteTree
import org.anmican.launcher.utils.writeAtomically
import org.anmican.vulkan.DriverBinary
import org.anmican.vulkan.KnownVulkanDrivers
import org.anmican.vulkan.VulkanDriver

/** Manages user-imported Vulkan drivers stored under `filesDir/components/vulkan/`. */
internal class VulkanRepository(private val root: Path) {
    private val driverId = Regex("[a-zA-Z0-9-]+")
    private val indexFile: Path = root.resolve("index.json")
    private val serializer = ListSerializer(ImportedVulkanRecord.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    fun file(id: String): File {
        require(driverId.matches(id)) { appString(R.string.invalid_driver_id) }
        return root.resolve("$id.so").toFile()
    }

    fun load(): List<ImportedVulkanRecord> {
        Files.createDirectories(root)
        val records = readIndex()
        val knownFiles = records.mapTo(mutableSetOf()) { "${it.id}.so" }
        Files.newDirectoryStream(root).use { entries ->
            for (child in entries) {
                val name = child.fileName.toString()
                if (name == "index.json") continue
                if (name.startsWith(".staging-") || name !in knownFiles) {
                    deleteTree(child)
                }
            }
        }
        return records
    }

    suspend fun importDriver(
        context: Context,
        uri: Uri,
        approve: suspend (KnownVulkanDrivers.Identity) -> Boolean,
        progress: (String) -> Unit = {},
    ): ImportedVulkanRecord {
        require(uri.scheme == "content") { context.getString(R.string.choose_driver_file) }
        val resolver = context.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()?.take(160)?.ifBlank { null } ?: context.getString(R.string.vulkan_drivers)

        val id = UUID.randomUUID().toString()
        val target = file(id).toPath()
        try {
            val hash = resolver.openInputStream(uri)?.use { input ->
                importStream(input, id)
            } ?: error(context.getString(R.string.cannot_read_driver))

            val identity = KnownVulkanDrivers.identify(context, displayName, hash)
            if (!identity.known) {
                progress(context.getString(R.string.pending_driver_confirmation))
                if (!approve(identity)) {
                    throw CancellationException(context.getString(R.string.import_canceled))
                }
            }

            val size = Files.size(target)
            val record = ImportedVulkanRecord(id = id, name = displayName, sha256 = hash, sizeBytes = size)
            writeIndex(readIndex() + record)
            return record
        } catch (error: Throwable) {
            deleteTree(target)
            throw error
        }
    }

    fun importStream(input: InputStream, id: String): String {
        val target = file(id).toPath()
        return createFileAtomically(target) { output ->
            DriverBinary.validateAndCopy(input, output)
        }
    }

    fun rename(id: String, name: String): List<ImportedVulkanRecord> {
        val trimmed = name.trim()
        if (trimmed.isBlank() || trimmed.length > 160) {
            throw InvalidInput(R.string.invalid_component_name)
        }
        val next = readIndex().map { if (it.id == id) it.copy(name = trimmed) else it }
        writeIndex(next)
        return next
    }

    fun remove(id: String): List<ImportedVulkanRecord> {
        deleteTree(file(id).toPath())
        val next = readIndex().filterNot { it.id == id }
        writeIndex(next)
        return next
    }

    fun verify(record: ImportedVulkanRecord): String? = try {
        val file = file(record.id)
        check(file.isFile) { appString(R.string.imported_driver_file_missing) }
        check(DriverBinary.sha256(file) == record.sha256) { appString(R.string.driver_reimport) }
        null
    } catch (error: Exception) {
        error.message ?: appString(R.string.cannot_read_component)
    }

    fun resolveDriver(
        context: Context,
        source: VulkanSource,
        id: String,
        assetPath: String?,
        approvedSha256: String?,
    ): VulkanDriver = when (source) {
        VulkanSource.SYSTEM -> VulkanDriver.System
        VulkanSource.BUNDLED -> {
            val path = requireNotNull(assetPath) { appString(R.string.bundled_vulkan_driver_missing_from_apk) }
            val linkerPath = ApkVulkanDriver.findLinkerPath(context, path)
                ?: error(appString(R.string.bundled_vulkan_driver_missing_from_apk))
            VulkanDriver.Custom(linkerPath)
        }
        VulkanSource.IMPORTED -> {
            val expected = checkNotNull(approvedSha256) { appString(R.string.confirm_driver) }
            val driverFile = file(id).canonicalFile
            check(driverFile.isFile) { appString(R.string.vulkan_driver_file_missing) }
            check(DriverBinary.sha256(driverFile) == expected) { appString(R.string.driver_changed) }
            VulkanDriver.Custom(driverFile)
        }
    }

    private fun readIndex(): List<ImportedVulkanRecord> {
        if (!Files.isRegularFile(indexFile, NOFOLLOW_LINKS)) return emptyList()
        return runCatching {
            json.decodeFromString(serializer, Files.readAllBytes(indexFile).decodeToString())
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(records: List<ImportedVulkanRecord>) {
        Files.createDirectories(root)
        indexFile.writeAtomically(json.encodeToString(serializer, records).encodeToByteArray())
    }

    companion object {
        fun forContext(context: Context): VulkanRepository =
            VulkanRepository(context.filesDir.toPath().resolve("components/vulkan"))
    }
}
