/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray

internal class ProgressTracker(
    private val task: DownloadTask,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private val checked = AtomicInteger()
    private val finished = AtomicInteger()
    private val reused = AtomicInteger()
    private val fileBytes = AtomicLongArray(task.items.size)
    private val readyBytes = AtomicLong()
    val networkBytes = AtomicLong()
    val verificationBytes = AtomicLong()

    private val speed = SpeedMeter()
    private var phase = DownloadPhase.Verifying
    private var total = task.items.size
    private var totalBytes: Long? = null
    private var transferStartedAt: Long? = null
    var transferElapsedMs = 0L
        private set

    fun checked(reuse: Boolean) {
        if (reuse) reused.incrementAndGet()
        checked.incrementAndGet()
    }

    fun finished(reuse: Boolean) {
        if (reuse) reused.incrementAndGet()
        finished.incrementAndGet()
    }

    fun fileProgress(index: Int, bytes: Long) {
        readyBytes.addAndGet(bytes - fileBytes.getAndSet(index, bytes))
    }

    // Stage, timing and snapshot methods are called under the handle's lock.
    fun downloading(indices: List<Int>) {
        if (phase == DownloadPhase.Downloading) return
        phase = DownloadPhase.Downloading
        total = indices.size
        totalBytes = if (indices.all { task.items[it].expectedSize != null }) {
            indices.sumOf { task.items[it].expectedSize ?: 0 }
        } else null
        running()
    }

    fun running() {
        val now = nowMs()
        if (phase == DownloadPhase.Downloading) transferStartedAt = now
        speed.reset()
        speed.sample(
            if (phase == DownloadPhase.Downloading) networkBytes.get() else verificationBytes.get(),
            now
        )
    }

    fun stopped() {
        transferStartedAt?.let { transferElapsedMs += nowMs() - it }
        transferStartedAt = null
        speed.reset()
    }

    fun snapshot(state: DownloadState): DownloadProgress {
        val downloading = phase == DownloadPhase.Downloading
        val network = networkBytes.get()
        val sampleSpeed = state == DownloadState.Running
        if (sampleSpeed) speed.sample(
            if (downloading) network else verificationBytes.get(),
            nowMs()
        )
        val bytes = if (downloading) readyBytes.get().coerceAtLeast(0) else verificationBytes.get()
        return DownloadProgress(
            state = state,
            phase = phase,
            done = if (downloading) finished.get() else checked.get(),
            total = total,
            reused = reused.get(),
            bytesDone = totalBytes?.let { bytes.coerceAtMost(it) } ?: bytes,
            bytesTotal = totalBytes,
            networkBytes = network,
            bytesPerSecond = if (sampleSpeed) speed.bytesPerSecond else 0,
        )
    }

}
