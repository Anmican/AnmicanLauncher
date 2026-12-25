/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.jre

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.components.IMPORTING_MARKER
import org.anmican.launcher.components.deleteTree
import org.anmican.launcher.utils.writeAtomically

/** Manages user-imported JREs stored under `filesDir/components/jre/`. */
internal class JreRepository(private val storage: JreStorage) {
    private val indexFile: Path = storage.userRoot.resolve("index.json")
    private val serializer = ListSerializer(ImportedJreRecord.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): List<ImportedJreRecord> {
        Files.createDirectories(storage.userRoot)
        val records = readIndex().toMutableList()
        val knownIds = records.mapTo(mutableSetOf()) { it.id }

        // Clean up any abandoned `.importing` directories or unindexed temp leftovers.
        Files.newDirectoryStream(storage.userRoot).use { entries ->
            for (child in entries) {
                val name = child.fileName.toString()
                if (name == "index.json") continue
                if (name.startsWith(".staging-") ||
                    Files.exists(child.resolve(IMPORTING_MARKER), NOFOLLOW_LINKS) ||
                    name !in knownIds
                ) {
                    deleteTree(child)
                }
            }
        }
        return records
    }

    fun importArchive(
        input: InputStream,
        name: String,
        progress: (String) -> Unit = {},
    ): ImportedJreRecord {
        val trimmed = name.trim()
        if (trimmed.isBlank() || trimmed.length > 160) {
            throw InvalidInput(R.string.invalid_component_name)
        }
        val id = UUID.randomUUID().toString()
        val image = storage.importUserArchive(input, id, progress)
        try {
            val report = image.requireValid()
            val home = image.home
            val size = directorySize(home)
            val digest = treeDigest(home)
            val record = ImportedJreRecord(
                id = id,
                name = trimmed,
                version = report.info?.javaVersion,
                majorVersion = report.info?.majorVersion,
                sha256 = digest,
                sizeBytes = size,
            )
            val next = readIndex() + record
            writeIndex(next)
            return record
        } catch (error: Throwable) {
            storage.removeUser(id)
            throw error
        }
    }

    fun rename(id: String, name: String): List<ImportedJreRecord> {
        val trimmed = name.trim()
        if (trimmed.isBlank() || trimmed.length > 160) {
            throw InvalidInput(R.string.invalid_component_name)
        }
        val next = readIndex().map { if (it.id == id) it.copy(name = trimmed) else it }
        writeIndex(next)
        return next
    }

    fun remove(id: String): List<ImportedJreRecord> {
        storage.removeUser(id)
        val next = readIndex().filterNot { it.id == id }
        writeIndex(next)
        return next
    }

    fun inspectHealth(record: ImportedJreRecord): String? = try {
        val image = storage.image(record.id)
        val home = image.home
        check(Files.isDirectory(home, NOFOLLOW_LINKS) && !Files.exists(home.resolve(IMPORTING_MARKER), NOFOLLOW_LINKS)) {
            appString(R.string.jre_files_missing_or_import_incomplete)
        }
        image.requireValid()
        null
    } catch (error: Exception) {
        error.message ?: appString(R.string.cannot_read_component)
    }

    private fun readIndex(): List<ImportedJreRecord> {
        if (!Files.isRegularFile(indexFile, NOFOLLOW_LINKS)) return emptyList()
        return runCatching {
            json.decodeFromString(serializer, Files.readAllBytes(indexFile).decodeToString())
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(records: List<ImportedJreRecord>) {
        Files.createDirectories(storage.userRoot)
        indexFile.writeAtomically(json.encodeToString(serializer, records).encodeToByteArray())
    }

    private fun directorySize(root: Path): Long = Files.walk(root).use { paths ->
        paths.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum()
    }

    private fun treeDigest(root: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.walk(root).use { stream ->
            stream.filter { Files.isRegularFile(it) }.sorted().forEach { file ->
                digest.update(root.relativize(file).toString().toByteArray())
                digest.update(0.toByte())
                Files.newInputStream(file).use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
