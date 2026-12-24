/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.anmican.launcher.download.DownloadEngine

internal object McimTranslate {
    private const val ENDPOINT = "https://mod.mcimirror.top/translate/modrinth"
    private const val USER_AGENT = "Anmican/AnmicanLauncher (https://github.com/Anmican/AnmicanLauncher)"
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, String>()
    private val attempted = ConcurrentHashMap.newKeySet<String>()

    fun isChineseLocale(): Boolean = Locale.getDefault().language.equals("zh", ignoreCase = true)

    fun cached(projectId: String): String? = cache[projectId]

    suspend fun translateBatch(projectIds: Collection<String>): Map<String, String> {
        if (!isChineseLocale()) return emptyMap()
        val unique = projectIds.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return emptyMap()
        val missing = unique.filter { !cache.containsKey(it) && it !in attempted }
        if (missing.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(5_000) {
                    try {
                        val body = encodeBatchRequest(missing)
                            .toRequestBody("application/json".toMediaType())
                        val request = Request.Builder()
                            .url(ENDPOINT)
                            .header("User-Agent", USER_AGENT)
                            .post(body)
                            .build()
                        val raw = DownloadEngine.shared.fetch(request).decodeToString()
                        val items = json.decodeFromString<List<McimTranslation>>(raw)
                        for (item in items) {
                            val text = item.translated?.trim()
                            if (!text.isNullOrEmpty()) {
                                cache[item.projectId] = text
                            }
                        }
                        attempted.addAll(missing)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Fail silently; callers fall back to English descriptions.
                    }
                }
            }
        }
        return unique.mapNotNull { id -> cache[id]?.let { id to it } }.toMap()
    }

    suspend fun translate(projectId: String): String? {
        if (!isChineseLocale() || projectId.isBlank()) return null
        cache[projectId]?.let { return it }
        translateBatch(listOf(projectId))[projectId]?.let { return it }
        if (projectId in attempted) return null
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(5_000) {
                try {
                    val request = Request.Builder()
                        .url("$ENDPOINT?project_id=$projectId")
                        .header("User-Agent", USER_AGENT)
                        .build()
                    val raw = DownloadEngine.shared.fetch(request).decodeToString()
                    val item = json.decodeFromString<McimTranslation>(raw)
                    attempted.add(projectId)
                    item.translated?.trim()?.takeIf { it.isNotEmpty() }?.also {
                        cache[projectId] = it
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    internal fun encodeBatchRequest(projectIds: List<String>): String =
        json.encodeToString(BatchRequest(projectIds))

    @Serializable
    private data class BatchRequest(
        @SerialName("project_ids") val projectIds: List<String>,
    )

    @Serializable
    private data class McimTranslation(
        @SerialName("project_id") val projectId: String,
        val translated: String? = null,
    )
}
