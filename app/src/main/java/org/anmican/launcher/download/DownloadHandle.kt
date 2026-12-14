/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import java.util.concurrent.CancellationException

class DownloadHandle internal constructor(
    internal val task: DownloadTask,
    private val scope: CoroutineScope,
    internal val log: (String) -> Unit,
    private val execute: suspend (DownloadHandle, TransferAttempt, DownloadMode) -> Unit,
) {
    internal val tracker = ProgressTracker(task)
    internal val checks = arrayOfNulls<DownloadItemResult>(task.items.size)
    internal val results = arrayOfNulls<DownloadItemResult>(task.items.size)

    private val snapshots = MutableStateFlow(DownloadProgress(total = task.items.size))
    val progress = snapshots.asStateFlow()
    private val result = CompletableDeferred<DownloadResult>()
    private var mode: DownloadMode? = null
    private var attempt: TransferAttempt? = null
    private var worker: Job? = null

    @Synchronized
    fun start(mode: DownloadMode = DownloadMode.VerifyAndDownload) {
        check(progress.value.state == DownloadState.Created) { "Download handle has already been started or cancelled" }
        this.mode = mode
        launchAttempt()
    }

    @Synchronized
    fun pause() {
        if (progress.value.state != DownloadState.Running) return
        val job = worker
        attempt?.stop()
        tracker.stopped()
        publish(DownloadState.Paused)
        job?.cancel()
    }

    @Synchronized
    fun resume() {
        if (progress.value.state != DownloadState.Paused) return
        if (worker == null) launchAttempt() else publish(DownloadState.Running)
    }

    @Synchronized
    fun cancel() {
        when (progress.value.state) {
            DownloadState.Completed, DownloadState.Cancelled, DownloadState.Cancelling -> return
            else -> {
                val job = worker
                attempt?.stop()
                tracker.stopped()
                publish(DownloadState.Cancelling)
                if (job == null) finish(cancelled = true) else job.cancel()
            }
        }
    }

    suspend fun awaitResult(): DownloadResult = result.await()

    internal fun invokeOnCompletion(handler: () -> Unit) {
        result.invokeOnCompletion { handler() }
    }

    @Synchronized
    internal fun downloading(current: TransferAttempt, indices: List<Int>) {
        current.checkActive()
        tracker.downloading(indices)
        publish(DownloadState.Running)
    }

    @Synchronized
    internal fun tick(current: TransferAttempt) {
        if (attempt === current && !current.stopped && progress.value.state == DownloadState.Running) {
            publish(DownloadState.Running)
        }
    }

    private fun launchAttempt() {
        val current = TransferAttempt()
        attempt = current
        tracker.running()
        var failure: Exception? = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                execute(this@DownloadHandle, current, checkNotNull(mode))
            } catch (error: Exception) {
                failure = error
            }
        }
        worker = job
        job.invokeOnCompletion { error -> attemptFinished(current, failure ?: error) }
        publish(DownloadState.Running)
        job.start()
    }

    @Synchronized
    private fun attemptFinished(current: TransferAttempt, error: Throwable?) {
        worker = null
        attempt = null
        when (progress.value.state) {
            DownloadState.Cancelling -> finish(cancelled = true)
            DownloadState.Paused -> publish(DownloadState.Paused)
            DownloadState.Running -> if (current.stopped) launchAttempt() else finish(
                cancelled = false,
                error
            )

            else -> Unit
        }
    }

    private fun finish(cancelled: Boolean, error: Throwable? = null) {
        tracker.stopped()
        val items = task.items.mapIndexed { index, item ->
            results[index] ?: DownloadItemResult(
                item,
                if (cancelled) DownloadItemStatus.Cancelled else DownloadItemStatus.Failed,
                error = if (cancelled) null else error?.message ?: "Download did not complete",
            )
        }
        publish(if (cancelled) DownloadState.Cancelled else DownloadState.Completed)
        result.complete(
            DownloadResult(
                items,
                cancelled,
                tracker.networkBytes.get(),
                tracker.transferElapsedMs,
                error?.message
            )
        )
    }

    private fun publish(state: DownloadState) {
        snapshots.value = tracker.snapshot(state)
    }
}

/** Calls belong to a single running attempt, so pausing one handle cannot cancel another. */
internal class TransferAttempt {
    private val calls = mutableSetOf<Call>()
    @Volatile
    var stopped = false
        private set

    fun checkActive() {
        if (stopped) throw CancellationException("Download interrupted")
    }

    @Synchronized
    fun register(call: Call) {
        checkActive()
        calls += call
    }

    @Synchronized
    fun unregister(call: Call) {
        calls -= call
    }

    @Synchronized
    fun stop() {
        stopped = true
        calls.forEach { it.cancel() }
    }
}
