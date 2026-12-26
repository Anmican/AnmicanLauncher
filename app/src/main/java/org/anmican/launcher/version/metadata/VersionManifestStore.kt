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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val cache = cacheDir.resolve("version-metadata/version_manifest_v2.json")
    private val previousCache = cache.resolveSibling(Sha1.hex(VersionManifest.URL.encodeToByteArray()) + ".json")
    private val lock = Mutex()
    private val refreshLock = Mutex()
    private var cachedSha1: String? = null
    private var latestRequest = 0L
    private val mutableManifest = MutableStateFlow<VersionManifest?>(null)

    /** Null until the first valid cache or network result. A failed refresh preserves the last good list. */
    val manifest: StateFlow<VersionManifest?> = mutableManifest.asStateFlow()

    internal suspend fun resolveVersion(id: String): VersionManifest.VersionSummary {
        loadCache()
        manifest.value?.versions?.firstOrNull { it.id == id }?.let { return it }
        return refreshLock.withLock {
            // A startup refresh or another installer may have populated the cache while we waited.
            manifest.value?.versions?.firstOrNull { it.id == id } ?: fetchManifest().findVersion(id)
        }
    }

    internal suspend fun loadCache() = withContext(Dispatchers.IO) {
        lock.withLock { loadCacheLocked() }
    }

    suspend fun refresh(): VersionManifest = refreshLock.withLock {
        loadCache()
        fetchManifest()
    }

    private suspend fun fetchManifest(): VersionManifest = withContext(Dispatchers.IO) {
        val request = lock.withLock { ++latestRequest }
        var officialApplied = false
        val bytes = fetch { updated ->
            withContext(Dispatchers.IO) {
                lock.withLock {
                    // An official response may arrive after a newer refresh, or before its own mirror.
                    if (request == latestRequest) {
                        runCatching { applyBytesLocked(updated) }.onSuccess { officialApplied = true }
                    }
                }
            }
        }
        lock.withLock {
            if (officialApplied) checkNotNull(manifest.value) else applyBytesLocked(bytes)
        }
    }

    private fun applyBytesLocked(bytes: ByteArray): VersionManifest {
        val sha1 = Sha1.hex(bytes)
        if (sha1 == cachedSha1) return checkNotNull(manifest.value)
        val next = decode(bytes)
        cache.writeAtomically(bytes)
        cachedSha1 = sha1
        mutableManifest.value = next
        return next
    }

    private fun loadCacheLocked() {
        if (manifest.value != null) return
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
            cachedSha1 = Sha1.hex(bytes)
            mutableManifest.value = decoded
            return
        }
    }

    private fun decode(bytes: ByteArray): VersionManifest {
        val manifest = VersionManifest.parse(bytes.decodeToString(throwOnInvalidSequence = true))
        val versions = SupportedVersions.filter((manifest.versions ?: throw InvalidState(R.string.version_list_missing_from_manifest)))
        for (entry in versions) {
            if (entry.url.isNullOrBlank())
                throw InvalidState(R.string.metadata_url_missing_from_manifest)
            ExpectedHash.sha1((entry.sha1 ?: throw InvalidState(R.string.metadata_sha1_missing_from_manifest)))
        }
        if (versions.distinctBy { it.id }.size != versions.size)
            throw InvalidState(R.string.duplicate_version_in_manifest)
        return manifest.copy(versions = versions)
    }
}
