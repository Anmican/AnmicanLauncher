/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.anmican.launcher.download.DownloadEngine
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.SupportedVersions

internal data class ModTarget(val minecraft: String, val loader: String)

@Serializable
internal data class ModSearchPage(
    val hits: List<ModProject>,
    @SerialName("total_hits") val total: Int,
)

@Serializable
internal data class ModProject(
    @SerialName("project_id") val id: String,
    val title: String,
    val author: String,
    val description: String,
    @SerialName("icon_url") val iconUrl: String? = null,
)

@Serializable
internal data class ModrinthProject(
    val id: String,
    val slug: String,
    val title: String,
    val description: String = "",
    @SerialName("icon_url") val iconUrl: String? = null,
) {
    val url: String get() = "https://modrinth.com/mod/".toHttpUrl().newBuilder().addPathSegment(slug).build().toString()
}

@Serializable
internal data class ModrinthFileMatch(
    @SerialName("project_id") val projectId: String,
    val id: String,
    @SerialName("version_number") val number: String,
    val files: List<ModDownload> = emptyList(),
)

@Serializable
internal data class ModDependency(
    @SerialName("dependency_type") val type: String,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("file_name") val fileName: String? = null,
)

@Serializable
internal data class ModVersion(
    val id: String,
    @SerialName("project_id") val projectId: String,
    @SerialName("version_number") val number: String,
    @SerialName("version_type") val channel: String,
    @SerialName("date_published") val published: String,
    @SerialName("game_versions") val games: List<String>,
    val loaders: List<String>,
    val environment: String = "unknown",
    val files: List<ModDownload>,
    val dependencies: List<ModDependency> = emptyList(),
) {
    val jar: ModDownload?
        get() {
            val jars = files.filter {
                (it.fileType == null || it.fileType == "unknown") && it.filename.endsWith(".jar", true)
            }
            return jars.firstOrNull { it.primary } ?: jars.firstOrNull()
        }

    val mrpack: ModDownload?
        get() {
            val packs = files.filter { it.filename.endsWith(".mrpack", true) }
            return packs.firstOrNull { it.primary } ?: packs.firstOrNull()
        }

    fun supports(target: ModTarget) =
        target.minecraft in games && target.loader in loaders &&
            environment !in serverEnvironments && jar != null

    fun supportsPack(): Boolean =
        mrpack != null &&
            loaders.any { it in supportedPackLoaders } &&
            games.any { MinecraftVersion.parse(it)?.let(SupportedVersions::isSupported) == true }
}

private val serverEnvironments = setOf("server_only", "server_only_client_optional", "dedicated_server_only")
private val supportedPackLoaders = setOf("fabric", "neoforge", "minecraft")

@Serializable
internal data class ModDownload(
    val filename: String,
    val url: String,
    val size: Long,
    val primary: Boolean,
    val hashes: Map<String, String>,
    @SerialName("file_type") val fileType: String? = null,
)

internal data class ModQuery(val target: ModTarget, val text: String, val offset: Int)

internal data class PackQuery(val text: String, val offset: Int)

internal class SearchPageCache<K : Any>(private val fetch: suspend (K) -> ModSearchPage) {
    private val pages = ConcurrentHashMap<K, ModSearchPage>()
    private val lock = Mutex()

    operator fun get(key: K) = pages[key]

    suspend fun load(key: K, refresh: Boolean = false): ModSearchPage = lock.withLock {
        if (!refresh) pages[key]?.let { return it }
        fetch(key).also { pages[key] = it }
    }
}

internal typealias ModSearchCache = SearchPageCache<ModQuery>

internal fun containsCjk(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN || cp in 0x4E00..0x9FFF) {
            return true
        }
        i += Character.charCount(cp)
    }
    return false
}

internal object Modrinth {
    private val api = "https://api.modrinth.com/v2/".toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }
    const val pageSize = 20

    private val projectCacheTtlNs = TimeUnit.MINUTES.toNanos(10)
    private val versionCacheTtlNs = TimeUnit.MINUTES.toNanos(5)
    private val projectCache = ConcurrentHashMap<String, TimedValue<ModrinthProject>>()
    private val versionCache = ConcurrentHashMap<Pair<ModTarget, String>, TimedValue<List<ModVersion>>>()
    private val packVersionCache = ConcurrentHashMap<String, TimedValue<List<ModVersion>>>()

    private data class TimedValue<T>(val value: T, val expiresAt: Long)

    val searches = ModSearchCache { (target, query, offset) -> search(target, query, offset) }
    val packSearches = SearchPageCache<PackQuery> { (query, offset) -> searchPacks(query, offset) }

    private suspend fun search(target: ModTarget, query: String, offset: Int): ModSearchPage =
        searchWithBridge(query, offset) { text, pageOffset, limit ->
            rawSearch(target, text, pageOffset, limit)
        }

    private suspend fun searchPacks(query: String, offset: Int): ModSearchPage =
        searchWithBridge(query, offset) { text, pageOffset, limit ->
            rawPackSearch(text, pageOffset, limit)
        }

    private suspend fun searchWithBridge(
        query: String,
        offset: Int,
        fetchRaw: suspend (String, Int, Int) -> ModSearchPage,
    ): ModSearchPage {
        val trimmed = query.trim()
        if (offset != 0 || trimmed.isEmpty() || !containsCjk(trimmed)) {
            return fetchRaw(trimmed, offset, pageSize)
        }
        return coroutineScope {
            val directDeferred = async {
                try {
                    fetchRaw(trimmed, 0, pageSize)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ModSearchPage(emptyList(), 0)
                }
            }
            val mcmodDeferred = async { Mcmod.searchTerms(trimmed) }
            val mcmodHits = mcmodDeferred.await()
            val bridgeQueries = mcmodHits
                .mapNotNull { hit -> hit.englishName?.takeIf { it.isNotBlank() }?.let { hit to it } }
                .distinctBy { it.second.lowercase() }
                .take(4)

            val bridgedResults = bridgeQueries.map { (mcmodHit, englishName) ->
                async {
                    try {
                        mcmodHit to fetchRaw(englishName, 0, 5).hits
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mcmodHit to emptyList()
                    }
                }
            }.awaitAll()

            val exact = linkedMapOf<String, ModProject>()
            val others = linkedMapOf<String, ModProject>()
            for ((mcmodHit, hits) in bridgedResults) {
                val expectedKey = normalizeName(mcmodHit.englishName.orEmpty())
                for (hit in hits) {
                    val isExact = expectedKey.isNotEmpty() && normalizeName(hit.title) == expectedKey
                    if (isExact) {
                        Mcmod.rememberTitle(hit.id, mcmodHit.entry)
                        exact.putIfAbsent(hit.id, hit)
                    } else {
                        others.putIfAbsent(hit.id, hit)
                    }
                }
            }
            val direct = directDeferred.await()
            for (hit in direct.hits) {
                if (hit.id !in exact) others.putIfAbsent(hit.id, hit)
            }
            val merged = (exact.values + others.values).take(pageSize)
            ModSearchPage(merged, maxOf(direct.total, merged.size))
        }
    }

    private suspend fun rawSearch(
        target: ModTarget,
        query: String,
        offset: Int,
        limit: Int,
    ): ModSearchPage = get("search") {
        addQueryParameter("query", query)
        addQueryParameter("index", if (query.isBlank()) "downloads" else "relevance")
        addQueryParameter("offset", offset.toString())
        addQueryParameter("limit", limit.toString())
        val facets = listOf(
            listOf("project_type:mod"),
            listOf("categories:${target.loader}"),
            listOf("versions:${target.minecraft}"),
        )
        addQueryParameter("facets", json.encodeToString(facets))
    }

    private suspend fun rawPackSearch(
        query: String,
        offset: Int,
        limit: Int,
    ): ModSearchPage = get("search") {
        addQueryParameter("query", query)
        addQueryParameter("index", if (query.isBlank()) "downloads" else "relevance")
        addQueryParameter("offset", offset.toString())
        addQueryParameter("limit", limit.toString())
        val facets = listOf(
            listOf("project_type:modpack"),
            listOf("categories:fabric", "categories:neoforge"),
        )
        addQueryParameter("facets", json.encodeToString(facets))
    }

    suspend fun packVersions(
        project: String,
        refresh: Boolean = false,
    ): List<ModVersion> {
        if (!refresh) {
            cached(packVersionCache, project)?.let { return it }
        }
        val loaded = get<List<ModVersion>>("project", project, "version") {
            addQueryParameter("include_changelog", "false")
        }.filter { it.supportsPack() }.sortedByDescending { it.published }
        packVersionCache[project] = TimedValue(loaded, System.nanoTime() + versionCacheTtlNs)
        return loaded
    }

    suspend fun versions(
        target: ModTarget,
        project: String,
        refresh: Boolean = false,
    ): List<ModVersion> {
        val key = target to project
        if (!refresh) {
            cached(versionCache, key)?.let { return it }
        }
        val loaded = get<List<ModVersion>>("project", project, "version") {
            addQueryParameter("loaders", json.encodeToString(listOf(target.loader)))
            addQueryParameter("game_versions", json.encodeToString(listOf(target.minecraft)))
            addQueryParameter("include_changelog", "false")
        }.filter { it.supports(target) }.sortedByDescending { it.published }
        versionCache[key] = TimedValue(loaded, System.nanoTime() + versionCacheTtlNs)
        return loaded
    }

    suspend fun identify(hashes: Set<String>): Map<String, ModrinthFileMatch> =
        hashes.chunked(100).flatMap { batch ->
            val body = json.encodeToString(HashQuery(batch, "sha1"))
                .toRequestBody("application/json".toMediaType())
            val request = request("version_files").post(body).build()
            read<Map<String, ModrinthFileMatch>>(request).entries
        }.associate { it.key to it.value }

    suspend fun dependencyProjects(dependencies: List<ModDependency>): Map<String, ModrinthProject> {
        val ids = dependencies.mapNotNull { it.projectId }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val result = linkedMapOf<String, ModrinthProject>()
        val missing = mutableListOf<String>()
        for (id in ids) {
            val hit = cached(projectCache, id)
            if (hit != null) result[id] = hit else missing += id
        }
        if (missing.isNotEmpty()) {
            val fetched = missing.chunked(50).flatMap { chunk ->
                get<List<ModrinthProject>>("projects") {
                    addQueryParameter("ids", json.encodeToString(chunk))
                }
            }
            val expiresAt = System.nanoTime() + projectCacheTtlNs
            for (proj in fetched) {
                projectCache[proj.id] = TimedValue(proj, expiresAt)
                result[proj.id] = proj
            }
        }
        return result
    }

    suspend fun project(id: String): ModrinthProject {
        cached(projectCache, id)?.let { return it }
        val loaded = get<ModrinthProject>("project", id)
        projectCache[loaded.id] = TimedValue(loaded, System.nanoTime() + projectCacheTtlNs)
        return loaded
    }

    private fun <K, V> cached(map: ConcurrentHashMap<K, TimedValue<V>>, key: K): V? {
        val entry = map[key] ?: return null
        if (System.nanoTime() - entry.expiresAt < 0) return entry.value
        map.remove(key, entry)
        return null
    }

    private fun normalizeName(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "")

    @Serializable
    private data class HashQuery(val hashes: List<String>, val algorithm: String)

    private inline fun request(
        vararg path: String,
        query: okhttp3.HttpUrl.Builder.() -> Unit = {},
    ): Request.Builder {
        val url = api.newBuilder().apply {
            path.forEach { addPathSegment(it) }
            query()
        }.build()
        return Request.Builder().url(url)
            .header("User-Agent", "Anmican/AnmicanLauncher (https://github.com/Anmican/AnmicanLauncher)")
    }

    private suspend inline fun <reified T> get(
        vararg path: String,
        query: okhttp3.HttpUrl.Builder.() -> Unit = {},
    ): T = read(request(*path, query = query).build())

    private suspend inline fun <reified T> read(request: Request): T =
        json.decodeFromString(DownloadEngine.shared.fetch(request).decodeToString())
}
