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

internal object DownloadLog {
    private const val TAG = "AnmicanDownload"

    fun d(message: String) {
        runCatching { Log.d(TAG, message) }
    }

    fun i(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    fun w(message: String, error: Throwable? = null) {
        runCatching {
            if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
        }
    }
}

internal enum class SourceFailureKind { HARD, RATE_LIMITED, SLOW }

/**
 * In-memory adaptive source router shared by all downloads in a [DownloadEngine].
 *
 * Tracks per-channel latency, throughput EWMA, consecutive failures, and cooldowns.
 * Automatically resets when the underlying network changes.
 */
internal class DownloadSourceRouter(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val cooldownMs: Long = 60_000L,
    private val bmclapiPacingMs: Long = 40L,
    private val officialFastLatencyMs: Long = 3_500L,
) {
    private class ChannelState {
        var officialEwmaBps: Double = 0.0
        var mirrorEwmaBps: Double = 0.0
        var officialLatencyMs: Double = 0.0
        var mirrorLatencyMs: Double = 0.0
        var officialFailures: Int = 0
        var mirrorFailures: Int = 0
        var officialCooldownUntilMs: Long = 0L
        var mirrorCooldownUntilMs: Long = 0L
        var preferMirrorHint: Boolean? = null
    }

    private val lock = Any()
    private val states = EnumMap<MirrorChannel, ChannelState>(MirrorChannel::class.java)
    private val nextBmclapiSlotMs = AtomicLong(0L)

    private fun stateFor(channel: MirrorChannel): ChannelState =
        states.getOrPut(channel) { ChannelState() }

    fun candidatesForFetch(url: String): Pair<SourceCandidate, SourceCandidate?> {
        val mirror = mirrorCandidate(url, allowUntrustedFileMirror = true)
        val official = SourceCandidate(normalizeOfficialUrl(url), SourceKind.OFFICIAL, mirror?.channel)
        return official to mirror
    }

    fun candidatesForFile(
        url: String,
        allowUntrustedFileMirror: Boolean,
    ): List<SourceCandidate> {
        val mirror = mirrorCandidate(url, allowUntrustedFileMirror)
            ?: return listOf(SourceCandidate(normalizeOfficialUrl(url), SourceKind.OFFICIAL, null))
        val channel = checkNotNull(mirror.channel)
        val preferMirror = synchronized(lock) {
            val state = stateFor(channel)
            val now = clockMs()
            val mirrorCooling = now < state.mirrorCooldownUntilMs
            val officialCooling = now < state.officialCooldownUntilMs
            when {
                mirrorCooling && !officialCooling -> false
                officialCooling && !mirrorCooling -> true
                state.officialEwmaBps > 0.0 && state.mirrorEwmaBps > 0.0 ->
                    state.mirrorEwmaBps >= state.officialEwmaBps * 0.9
                state.preferMirrorHint != null -> checkNotNull(state.preferMirrorHint)
                else -> true
            }
        }
        return candidateUrls(url, preferMirror, allowUntrustedFileMirror)
    }

    fun recordMetadataSuccess(candidate: SourceCandidate, elapsedMs: Long) {
        val channel = candidate.channel ?: return
        val sample = elapsedMs.coerceAtLeast(1L).toDouble()
        synchronized(lock) {
            val state = stateFor(channel)
            if (candidate.kind == SourceKind.OFFICIAL) {
                state.officialFailures = 0
                state.officialCooldownUntilMs = 0L
                state.officialLatencyMs = ewma(state.officialLatencyMs, sample)
                if (sample < officialFastLatencyMs) {
                    if (state.officialEwmaBps == 0.0 || state.mirrorEwmaBps == 0.0) {
                        state.preferMirrorHint = false
                    }
                } else {
                    state.preferMirrorHint = true
                }
            } else {
                state.mirrorFailures = 0
                state.mirrorCooldownUntilMs = 0L
                state.mirrorLatencyMs = ewma(state.mirrorLatencyMs, sample)
                if (state.officialLatencyMs == 0.0 || state.officialLatencyMs >= officialFastLatencyMs) {
                    state.preferMirrorHint = true
                }
            }
        }
    }

    fun recordFileSuccess(candidate: SourceCandidate, bytes: Long, elapsedMs: Long) {
        val channel = candidate.channel ?: return
        synchronized(lock) {
            val state = stateFor(channel)
            val isOfficial = candidate.kind == SourceKind.OFFICIAL
            if (isOfficial) {
                state.officialFailures = 0
                state.officialCooldownUntilMs = 0L
            } else {
                state.mirrorFailures = 0
                state.mirrorCooldownUntilMs = 0L
            }
            if (bytes >= 16_384L && elapsedMs >= 100L) {
                val bps = bytes * 1000.0 / elapsedMs
                if (isOfficial) {
                    state.officialEwmaBps = ewma(state.officialEwmaBps, bps)
                } else {
                    state.mirrorEwmaBps = ewma(state.mirrorEwmaBps, bps)
                }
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
                    state.preferMirrorHint = true
                } else {
                    state.mirrorCooldownUntilMs = now + cooldownMs
                    state.mirrorFailures = 0
                    state.preferMirrorHint = false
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
        synchronized(lock) { states.clear() }
        nextBmclapiSlotMs.set(0L)
        DownloadLog.d("Download source router state reset")
    }

    private fun ewma(previous: Double, sample: Double): Double =
        if (previous == 0.0) sample else previous * 0.7 + sample * 0.3
}
