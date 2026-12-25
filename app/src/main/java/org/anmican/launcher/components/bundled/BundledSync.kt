/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.bundled

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.anmican.launcher.components.deleteTree
import org.anmican.launcher.utils.writeAtomically

/**
 * Incrementally synchronizes bundled asset archives into a staging root directory.
 * Entries whose id and sha256 match `synced.json` and pass [isHealthy] are skipped with zero unpacking I/O.
 */
internal object BundledSync {
    const val SYNCED_FILE = "synced.json"
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    fun syncEntries(
        stagingRoot: Path,
        expected: Map<String, String>,
        isHealthy: (String) -> Boolean,
        unpack: (String, Path) -> Unit,
    ): Set<String> {
        Files.createDirectories(stagingRoot)
        val syncedFile = stagingRoot.resolve(SYNCED_FILE)
        val synced = readSynced(syncedFile).toMutableMap()

        // Remove stale entries and leftover temp directories.
        Files.newDirectoryStream(stagingRoot).use { entries ->
            for (child in entries) {
                val name = child.fileName.toString()
                if (name == SYNCED_FILE) continue
                if (name.startsWith(".staging-") || name !in expected) {
                    deleteTree(child)
                    synced.remove(name)
                }
            }
        }
        synced.keys.retainAll(expected.keys)

        val updated = linkedSetOf<String>()
        var dirty = false
        for ((id, sha256) in expected) {
            val target = stagingRoot.resolve(id)
            if (synced[id] == sha256 && isHealthy(id)) {
                continue
            }
            deleteTree(target)
            synced.remove(id)
            try {
                unpack(id, target)
                synced[id] = sha256
                updated += id
                dirty = true
            } catch (error: Throwable) {
                deleteTree(target)
                writeSynced(syncedFile, synced)
                throw error
            }
        }

        if (dirty || !Files.exists(syncedFile, NOFOLLOW_LINKS) || synced != readSynced(syncedFile)) {
            writeSynced(syncedFile, synced)
        }
        return updated
    }

    private fun readSynced(file: Path): Map<String, String> {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return emptyMap()
        return runCatching {
            json.decodeFromString(mapSerializer, Files.readAllBytes(file).decodeToString())
        }.getOrDefault(emptyMap())
    }

    private fun writeSynced(file: Path, data: Map<String, String>) {
        file.writeAtomically(json.encodeToString(mapSerializer, data).encodeToByteArray())
    }
}
