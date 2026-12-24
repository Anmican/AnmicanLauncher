/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.mods

import android.text.Html
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.anmican.launcher.download.DownloadEngine

internal data class McmodEntry(val id: Long, val title: String) {
    val url: String get() = "https://www.mcmod.cn/class/$id.html"
}

internal data class McmodSearchHit(
    val entry: McmodEntry,
    val englishName: String?,
)

internal object Mcmod {
    private val searchRoot = "https://www.mcmod.cn/modlist.html".toHttpUrl()
    private val requests = Mutex()
    private var lastSearchAt: Long? = null
    private val results = ConcurrentHashMap<String, CachedEntry>()
    private val searchCache = ConcurrentHashMap<String, CachedSearch>()

    private data class CachedEntry(val entry: McmodEntry?, val expiresAt: Long)
    private data class CachedSearch(val hits: List<McmodSearchHit>, val expiresAt: Long)

    fun searchUrl(title: String): String =
        searchRoot.newBuilder().addQueryParameter("key", title).build().toString()

    fun cached(projectId: String): McmodEntry? = cachedResult(projectId)?.entry

    fun rememberTitle(projectId: String, entry: McmodEntry) {
        if (cachedResult(projectId)?.entry != null) return
        results[projectId] = CachedEntry(entry, System.nanoTime() + TimeUnit.HOURS.toNanos(6))
    }

    suspend fun searchTerms(query: String): List<McmodSearchHit> = withContext(Dispatchers.IO) {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return@withContext emptyList()
        searchCache[key]?.let { cached ->
            if (System.nanoTime() - cached.expiresAt < 0) return@withContext cached.hits
            searchCache.remove(key, cached)
        }
        withTimeoutOrNull(6_000) {
            try {
                val html = fetch(searchUrl(query))
                val hits = mcmodSearchHits(html)
                if (hits.isNotEmpty()) {
                    searchCache[key] = CachedSearch(hits, System.nanoTime() + TimeUnit.MINUTES.toNanos(10))
                }
                hits
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        } ?: emptyList()
    }

    suspend fun find(project: ModrinthProject): McmodEntry? = withContext(Dispatchers.IO) {
        requests.withLock {
            cachedResult(project.id)?.let { return@withLock it.entry }
            val now = System.nanoTime()
            val last = lastSearchAt
            if (last != null && now - last < TimeUnit.SECONDS.toNanos(3)) return@withLock null
            lastSearchAt = now

            withTimeoutOrNull(8_000) {
                try {
                    val html = fetch(searchUrl(project.title))
                    val candidates = mcmodCandidates(html, project)
                    val entry = candidates.firstOrNull { matchesMcmodPage(fetch(it.url), project) }
                        ?.let { it.copy(title = decodeHtml(it.title)) }
                    val lifetime = if (entry == null) TimeUnit.MINUTES.toNanos(5) else TimeUnit.HOURS.toNanos(6)
                    results[project.id] = CachedEntry(entry, System.nanoTime() + lifetime)
                    entry
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private fun cachedResult(id: String): CachedEntry? {
        val cached = results[id] ?: return null
        if (System.nanoTime() - cached.expiresAt < 0) return cached
        results.remove(id, cached)
        return null
    }

    private suspend fun fetch(url: String): String {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Anmican/AnmicanLauncher (https://github.com/Anmican/AnmicanLauncher)")
            .build()
        return DownloadEngine.shared.fetch(request).decodeToString()
    }
}

private val titleRow = Regex(
    """<p\s+class=["']name["']>\s*<a\b[^>]*\bhref=["']/class/([1-9]\d*)\.html["'][^>]*>([^<]+)</a>\s*</p>\s*<p\s+class=["']ename["']>\s*<a\b[^>]*>([^<]*)</a>""",
    RegexOption.IGNORE_CASE,
)

private fun decodeHtml(text: String): String =
    runCatching { Html.fromHtml(text, Html.FROM_HTML_MODE_COMPACT).toString().trim() }
        .getOrElse {
            text.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .trim()
        }

internal fun mcmodSearchHits(html: String): List<McmodSearchHit> =
    titleRow.findAll(html).mapNotNull { match ->
        val id = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val title = decodeHtml(match.groupValues[2]).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val english = decodeHtml(match.groupValues[3]).takeIf { it.isNotEmpty() }
        McmodSearchHit(McmodEntry(id, title), english)
    }.distinctBy { it.entry.id }.take(8).toList()

internal fun mcmodCandidates(html: String, project: ModrinthProject): List<McmodEntry> {
    val names = setOf(lookupKey(project.title), lookupKey(project.slug))
    return titleRow.findAll(html).mapNotNull { match ->
        val id = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val title = match.groupValues[2].trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val original = match.groupValues[3]
        val exact = lookupKey(title) in names || lookupKey(original) in names
        McmodEntry(id, title) to exact
    }.distinctBy { it.first.id }.sortedByDescending { it.second }.take(3).map { it.first }.toList()
}

private val wordSeparator = Regex("[^\\p{L}\\p{N}]+")
private fun lookupKey(name: String): String = name.lowercase().replace(wordSeparator, "")

private val modrinthAnchor = Regex("""<a\b(?=[^>]*\bdata-original-title\s*=\s*["']Modrinth["'])[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)

internal fun matchesMcmodPage(html: String, project: ModrinthProject): Boolean =
    modrinthAnchor.findAll(html).any { match ->
        val href = match.groupValues[1]
        val link = (if (href.startsWith("//")) "https:$href" else href).toHttpUrlOrNull()
            ?: return@any false
        val destination = if (link.host == "link.mcmod.cn" && link.pathSegments.size == 2 &&
            link.pathSegments.first() == "target"
        ) {
            val decoded = try {
                Base64.getDecoder().decode(link.pathSegments.last()).decodeToString()
            } catch (_: IllegalArgumentException) {
                return@any false
            }
            decoded.toHttpUrlOrNull() ?: return@any false
        } else link
        if (!destination.isHttps || destination.host !in setOf("modrinth.com", "www.modrinth.com")) return@any false
        val segments = destination.pathSegments
        val identifier = segments.getOrNull(1)
        segments.firstOrNull() in setOf("mod", "project") &&
            (identifier == project.id || identifier.equals(project.slug, ignoreCase = true))
    }
