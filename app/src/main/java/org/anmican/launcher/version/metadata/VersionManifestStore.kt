/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.download.ExpectedHash
import org.anmican.launcher.download.Sha1
import org.anmican.launcher.utils.writeAtomically

class VersionManifestStore(
    cacheDir: Path,
    private val fetch: suspend (onUpdate: suspend (ByteArray) -> Unit) -> ByteArray,
) {
    private sealed interface ManifestSlot {
        data object Empty : ManifestSlot
        data class Ready(val sha1: String, val manifest: VersionManifest) : ManifestSlot
    }

    private val cache = cacheDir.resolve("version-metadata/version_manifest_v2.json")
    private val previousCache = cache.resolveSibling(Sha1.hex(VersionManifest.URL.encodeToByteArray()) + ".json")
    private val lock = Mutex()
    private val slot = MutableStateFlow<ManifestSlot>(ManifestSlot.Empty)
    val manifest: Flow<VersionManifest> = slot.filterIsInstance<ManifestSlot.Ready>().map { it.manifest }

    internal suspend fun loadCache() = withContext(Dispatchers.IO) {
        lock.withLock { loadCacheLocked() }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock { loadCacheLocked() }
        val bytes = fetch { updated ->
            withContext(Dispatchers.IO) {
                lock.withLock {
                    runCatching { applyBytesLocked(updated) }.onFailure {
                        // Ignore malformed background update; primary response still applies.
                    }
                }
            }
        }
        lock.withLock {
            loadCacheLocked()
            applyBytesLocked(bytes)
        }
    }

    private fun applyBytesLocked(bytes: ByteArray) {
        val sha1 = Sha1.hex(bytes)
        if (sha1 == (slot.value as? ManifestSlot.Ready)?.sha1) return
        val next = decode(bytes, sha1)
        cache.writeAtomically(bytes)
        slot.value = next
    }

    private fun loadCacheLocked() {
        if (slot.value != ManifestSlot.Empty) return
        for (path in listOf(cache, previousCache)) {
            if (!Files.isRegularFile(path)) continue
            val bytes = runCatching { Files.readAllBytes(path) }.getOrNull() ?: continue
            val decoded = runCatching { decode(bytes) }.getOrNull() ?: continue
            if (path == previousCache) {
                try {
                    cache.writeAtomically(bytes)
                } catch (_: IOException) {
                    // The existing cache is readable even if it cannot be copied.
                }
            }
            slot.value = decoded
            return
        }
    }

    private fun decode(bytes: ByteArray, sha1: String = Sha1.hex(bytes)): ManifestSlot.Ready {
        val manifest = VersionManifest.parse(bytes.decodeToString(throwOnInvalidSequence = true))
        val versions = SupportedVersions.filter((manifest.versions ?: throw InvalidState(R.string.version_list_missing_from_manifest)))
        for (entry in versions) {
            if (entry.url.isNullOrBlank())
                throw InvalidState(R.string.metadata_url_missing_from_manifest)
            ExpectedHash.sha1((entry.sha1 ?: throw InvalidState(R.string.metadata_sha1_missing_from_manifest)))
        }
        if (versions.distinctBy { it.id }.size != versions.size)
            throw InvalidState(R.string.duplicate_version_in_manifest)
        return ManifestSlot.Ready(sha1, manifest.copy(versions = versions))
    }
}
