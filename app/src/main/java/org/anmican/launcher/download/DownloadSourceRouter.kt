/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import android.util.Log
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object DownloadLog {
    private const val TAG = "AnmicanDownload"

    fun d(message: String) {
        try {
            Log.d(TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun i(message: String) {
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
        }
    }

    fun w(message: String, error: Throwable? = null) {
        try {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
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
    private val nextBmclapiSlotMs = AtomicLong(0L)

    private fun stateFor(channel: MirrorChannel): ChannelState =
        states.getOrPut(channel) { ChannelState() }

    fun candidatesForFetch(url: String): Pair<SourceCandidate, SourceCandidate?> {
        val mirror = mirrorCandidate(url, allowUntrustedFileMirror = true)
        val official = SourceCandidate(normalizeOfficialUrl(url), SourceKind.OFFICIAL, mirror?.channel)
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
        if (skipMirror) return listOf(official)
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

    suspend fun awaitPacing(candidate: SourceCandidate) {
        if (candidate.kind != SourceKind.BMCLAPI || bmclapiPacingMs <= 0L) return
        val waitMs = reserveBmclapiSlot()
        if (waitMs > 0L) delay(waitMs)
    }

    private fun reserveBmclapiSlot(): Long {
        while (true) {
            val now = clockMs()
            val current = nextBmclapiSlotMs.get()
            val base = maxOf(now, current)
            val next = base + bmclapiPacingMs
            if (nextBmclapiSlotMs.compareAndSet(current, next)) {
                return (base - now).coerceAtLeast(0L)
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            states.clear()
            preferMojangOfficial = false
        }
        nextBmclapiSlotMs.set(0L)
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
