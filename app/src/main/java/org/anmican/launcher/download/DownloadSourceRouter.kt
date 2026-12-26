/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import android.util.Log
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.EnumMap
import okhttp3.Response
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object DownloadLog {
    private const val TAG = "AnmicanDownload"

    fun d(message: String) {
        try {
            Log.d(TAG, "[download] $message")
        } catch (_: Throwable) {
        }
    }

    fun i(message: String) {
        try {
            Log.i(TAG, "[download] $message")
        } catch (_: Throwable) {
        }
    }

    fun w(message: String, error: Throwable? = null) {
        try {
            if (error != null) Log.w(TAG, "[download] $message", error) else Log.w(TAG, "[download] $message")
        } catch (_: Throwable) {
        }
    }
}

internal enum class SourceFailureKind { HARD, RATE_LIMITED, SLOW }

internal fun SourceCandidate.allowsDynamicSplit(): Boolean {
    if (kind == SourceKind.BMCLAPI) return false
    val host = url.toHttpUrlOrNull()?.host ?: return false
    return host !in NO_SPLIT_HOSTS
}

private val NO_SPLIT_HOSTS = setOf("github.com", "raw.githubusercontent.com")

/**
 * In-memory download source router modeled after PCL2 (`ModDownload.vb` + `ModNet.vb`).
 *
 * - Defaults to Mirror first (`BMCLAPI` for Mojang/Fabric/NeoForge, `MCIM` for Modrinth/CurseForge).
 * - Only the official Mojang version manifest latency (`< 4s`) flips the `BMCLAPI` file channel
 *   to Official-first; `api.modrinth.com` and metadata errors never affect `MCIM` file downloads.
 * - Tracks per-channel failures with cooldowns so unhealthy sources automatically fail over.
 */
internal class DownloadSourceRouter(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val cooldownMs: Long = 60_000L,
    private val redirectSkipTtlMs: Long = 10L * 60_000L,
    private val bmclapiPacingMs: Long = 100L,
    private val mojangFastLatencyMs: Long = 4_000L,
) {
    private class ChannelState {
        var officialFailures: Int = 0
        var mirrorFailures: Int = 0
        var officialCooldownUntilMs: Long = 0L
        var mirrorCooldownUntilMs: Long = 0L
        var mirrorRedirectToOfficialUntilMs: Long = 0L
    }

    private val lock = Any()
    private val states = EnumMap<MirrorChannel, ChannelState>(MirrorChannel::class.java)
    private var preferMojangOfficial: Boolean = false
    // Quotas belong to a particular download URL, independent of channel health.
    private val limitedUntil = LinkedHashMap<String, Long>()
    private var nextBmclapiSlotMs = 0L

    private fun stateFor(channel: MirrorChannel): ChannelState =
        states.getOrPut(channel) { ChannelState() }

    fun candidatesForFetch(url: String): Pair<SourceCandidate, SourceCandidate?> {
        val mirror = mirrorCandidate(url, allowUntrustedFileMirror = true)
        val official = SourceCandidate(normalizeOfficialUrl(url), SourceKind.OFFICIAL, mirror?.channel)
        if (mirror != null && isLimited(mirror)) return official to null
        if (mirror != null && isFileCdnUrl(url)) {
            val channel = checkNotNull(mirror.channel)
            val skipMirror = synchronized(lock) {
                clockMs() < stateFor(channel).mirrorRedirectToOfficialUntilMs
            }
            if (skipMirror) return official to null
        }
        return official to mirror
    }

    fun candidatesForFile(
        url: String,
        allowUntrustedFileMirror: Boolean,
    ): List<SourceCandidate> {
        val mirror = mirrorCandidate(url, allowUntrustedFileMirror)
            ?: return listOf(SourceCandidate(normalizeOfficialUrl(url), SourceKind.OFFICIAL, null))
        val channel = checkNotNull(mirror.channel)
        val official = SourceCandidate(normalizeOfficialUrl(url), SourceKind.OFFICIAL, channel)
        val skipMirror = synchronized(lock) {
            clockMs() < stateFor(channel).mirrorRedirectToOfficialUntilMs
        }
        if (skipMirror || isLimited(mirror)) return listOf(official)
        val preferMirror = synchronized(lock) {
            val state = stateFor(channel)
            val now = clockMs()
            val mirrorCooling = now < state.mirrorCooldownUntilMs
            val officialCooling = now < state.officialCooldownUntilMs
            when {
                mirrorCooling && !officialCooling -> false
                officialCooling && !mirrorCooling -> true
                channel == MirrorChannel.BMCLAPI -> !preferMojangOfficial
                else -> true
            }
        }
        return candidateUrls(url, preferMirror, allowUntrustedFileMirror)
    }

    fun recordMirrorRedirectToOfficial(candidate: SourceCandidate) {
        if (candidate.kind == SourceKind.OFFICIAL) return
        val channel = candidate.channel ?: return
        val shouldLog = synchronized(lock) {
            val state = stateFor(channel)
            val now = clockMs()
            val alreadySkipping = now < state.mirrorRedirectToOfficialUntilMs
            state.mirrorRedirectToOfficialUntilMs = now + redirectSkipTtlMs
            !alreadySkipping
        }
        if (shouldLog) {
            DownloadLog.i("Mirror ${candidate.kind} ($channel) redirects back to official; using direct URL for ${redirectSkipTtlMs}ms")
        }
    }

    fun recordMetadataSuccess(candidate: SourceCandidate, url: String, elapsedMs: Long) {
        if (candidate.kind != SourceKind.OFFICIAL || !isMojangManifestUrl(url)) return
        val isFast = elapsedMs < mojangFastLatencyMs
        val changed = synchronized(lock) {
            val prev = preferMojangOfficial
            preferMojangOfficial = isFast
            prev != isFast
        }
        if (changed) {
            DownloadLog.i("Mojang manifest took ${elapsedMs}ms; preferMojangOfficial=$isFast")
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun recordMetadataFailure(candidate: SourceCandidate, kind: SourceFailureKind) {
        // Metadata errors must never degrade or cool down file-transfer channels.
    }

    fun recordFileSuccess(candidate: SourceCandidate) {
        val channel = candidate.channel ?: return
        synchronized(lock) {
            val state = stateFor(channel)
            if (candidate.kind == SourceKind.OFFICIAL) {
                state.officialFailures = 0
                state.officialCooldownUntilMs = 0L
            } else {
                state.mirrorFailures = 0
                state.mirrorCooldownUntilMs = 0L
            }
        }
    }

    fun recordFailure(candidate: SourceCandidate, kind: SourceFailureKind) {
        val channel = candidate.channel ?: return
        val threshold = when (kind) {
            SourceFailureKind.SLOW -> 2
            SourceFailureKind.RATE_LIMITED -> 6
            SourceFailureKind.HARD -> 3
        }
        val cooledDown = synchronized(lock) {
            val state = stateFor(channel)
            val now = clockMs()
            val isOfficial = candidate.kind == SourceKind.OFFICIAL
            val count = if (isOfficial) {
                ++state.officialFailures
            } else {
                ++state.mirrorFailures
            }
            if (count >= threshold) {
                if (isOfficial) {
                    state.officialCooldownUntilMs = now + cooldownMs
                    state.officialFailures = 0
                } else {
                    state.mirrorCooldownUntilMs = now + cooldownMs
                    state.mirrorFailures = 0
                }
                true
            } else {
                false
            }
        }
        if (cooledDown) {
            DownloadLog.i("Source ${candidate.kind} ($channel) entered cooldown for ${cooldownMs}ms after $kind failures")
        }
    }

    fun isLimited(candidate: SourceCandidate): Boolean {
        if (candidate.kind != SourceKind.BMCLAPI) return false
        return synchronized(lock) { isLimitedLocked(candidate.url, clockMs()) }
    }

    private fun isLimitedLocked(url: String, now: Long): Boolean {
        val until = limitedUntil[url] ?: return false
        if (now < until) return true
        limitedUntil.remove(url)
        return false
    }

    fun observeQuota(candidate: SourceCandidate, response: Response) {
        if (candidate.kind != SourceKind.BMCLAPI) return
        // BMCLAPI normally sends its quota headers on the 302, before the CDN response.
        val source = generateSequence(response) { it.priorResponse }
            .firstOrNull { it.request.url.toString() == candidate.url } ?: return
        var waitMs = 0L
        for (window in listOf("short", "long")) {
            if (source.header("X-RateLimit-Remaining-$window")?.toLongOrNull() != 0L) continue
            val seconds = source.header("X-RateLimit-Reset-$window")?.toLongOrNull() ?: continue
            waitMs = maxOf(waitMs, seconds.coerceIn(0L, 86_400L) * 1000L)
        }
        if (source.code == 429 || source.code == 503) {
            val retry = source.header("Retry-After")?.trim()
            val retryMs = retry?.toLongOrNull()?.coerceIn(0L, 86_400L)?.times(1000L)
                ?: retry?.let {
                    try {
                        val instant = ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
                        (instant.toEpochMilli() - System.currentTimeMillis()).coerceIn(0L, 86_400_000L)
                    } catch (_: DateTimeParseException) {
                        null
                    }
                }
            waitMs = maxOf(waitMs, retryMs ?: if (source.code == 429 && waitMs == 0L) cooldownMs else 0L)
        }
        if (waitMs <= 0L) return
        synchronized(lock) {
            val until = clockMs() + waitMs
            limitedUntil[candidate.url] = maxOf(until, limitedUntil[candidate.url] ?: until)
            if (limitedUntil.size > 1024) limitedUntil.remove(limitedUntil.keys.first())
        }
    }

    suspend fun awaitRequestSlot(candidate: SourceCandidate): Boolean {
        if (candidate.kind != SourceKind.BMCLAPI) return true
        val waitMs = synchronized(lock) {
            val now = clockMs()
            if (isLimitedLocked(candidate.url, now)) return false
            if (bmclapiPacingMs <= 0L) return true
            val slot = maxOf(now, nextBmclapiSlotMs)
            nextBmclapiSlotMs = slot + bmclapiPacingMs
            slot - now
        }
        if (waitMs == 0L) return true
        delay(waitMs)
        // Another transfer may have exhausted this URL's quota while we waited.
        return !isLimited(candidate)
    }

    fun reset() {
        synchronized(lock) {
            states.clear()
            limitedUntil.clear()
            nextBmclapiSlotMs = 0L
            preferMojangOfficial = false
        }
        DownloadLog.d("Download source router state reset")
    }

    private fun isMojangManifestUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.encodedPath.endsWith("/mc/game/version_manifest_v2.json") ||
            parsed.encodedPath.endsWith("/mc/game/version_manifest.json")
    }

    private fun isFileCdnUrl(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host ?: return false
        return host in FILE_CDN_HOSTS
    }

    private companion object {
        val FILE_CDN_HOSTS = setOf(
            "cdn.modrinth.com",
            "edge.forgecdn.net",
            "mediafilez.forgecdn.net",
            "media.forgecdn.net",
        )
    }
}
