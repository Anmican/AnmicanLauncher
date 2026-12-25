/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.probe

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.anmican.launcher.utils.writeAtomically

@Serializable
internal data class ProbeEntry(
    val fingerprint: String,
    val payload: JsonObject? = null,
    val error: String? = null,
) {
    val passed: Boolean get() = error == null && payload != null
}

internal sealed interface ProbeState {
    data object Pending : ProbeState
    data class Ready(val payload: JsonObject) : ProbeState
    data class Failed(val reason: String) : ProbeState
    data class Missing(val reason: String) : ProbeState
}

internal fun ProbeEntry?.toProbeState(
    expectedFingerprint: String,
    fileProblem: String? = null,
): ProbeState = when {
    fileProblem != null -> ProbeState.Missing(fileProblem)
    this == null || fingerprint != expectedFingerprint -> ProbeState.Pending
    error != null -> ProbeState.Failed(error)
    payload != null -> ProbeState.Ready(payload)
    else -> ProbeState.Pending
}

internal class ProbeCache(private val file: Path) {
    private val mutex = Mutex()
    private val serializer = MapSerializer(String.serializer(), ProbeEntry.serializer())
    private val json = Json { ignoreUnknownKeys = true }
    private val mutable = MutableStateFlow(readFromDisk())
    val entries: StateFlow<Map<String, ProbeEntry>> = mutable.asStateFlow()

    fun get(key: String): ProbeEntry? = mutable.value[key]

    suspend fun putPassed(key: String, fingerprint: String, payload: JsonObject) = update { map ->
        map[key] = ProbeEntry(fingerprint = fingerprint, payload = payload, error = null)
    }

    suspend fun putFailed(key: String, fingerprint: String, error: String) = update { map ->
        map[key] = ProbeEntry(fingerprint = fingerprint, payload = null, error = error)
    }

    suspend fun remove(key: String) = update { map ->
        map.remove(key)
    }

    suspend fun retainKeysWithPrefix(prefix: String, validKeys: Set<String>) = update { map ->
        val keysToRemove = map.keys.filter { it.startsWith(prefix) && it !in validKeys }
        if (keysToRemove.isNotEmpty()) {
            keysToRemove.forEach { map.remove(it) }
        }
    }

    private suspend fun update(transform: (MutableMap<String, ProbeEntry>) -> Unit) {
        mutex.withLock {
            val next = mutable.value.toMutableMap()
            transform(next)
            if (next != mutable.value) {
                file.parent?.let { Files.createDirectories(it) }
                file.writeAtomically(json.encodeToString(serializer, next).encodeToByteArray())
                mutable.value = next
            }
        }
    }

    private fun readFromDisk(): Map<String, ProbeEntry> {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return emptyMap()
        return runCatching {
            json.decodeFromString(serializer, Files.readAllBytes(file).decodeToString())
        }.getOrDefault(emptyMap())
    }
}
