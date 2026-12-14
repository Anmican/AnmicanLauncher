/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class DownloadEngine(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
    private val parallelism: Int = 32,
    attempts: Int = 3,
    @Volatile private var sourceSettings: suspend () -> DownloadSources? = { null },
    networkMonitor: DownloadNetworkMonitor? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(parallelism)
    private val networkGeneration = AtomicLong(0L)
    private val transfer = FileTransfer(
        client = client,
        attempts = attempts,
        networkGeneration = networkGeneration::get,
        onStaleTransferComplete = { client.connectionPool.evictAll() },
    )
    private val networkLock = Any()
    private var monitor: DownloadNetworkMonitor? = null
    private var networkObserverJob: Job? = null
    private val guardedHandles = ConcurrentHashMap<DownloadHandle, GuardedHandle>()

    // Fixed stripes keep the lock table bounded even for very large asset indexes.
    private val pathLocks = Array(256) { Mutex() }

    init {
        networkMonitor?.let(::configureNetworkMonitor)
    }

    fun configureSources(provider: suspend () -> DownloadSources) {
        sourceSettings = provider
    }

    fun configureNetworkMonitor(monitor: DownloadNetworkMonitor) {
        synchronized(networkLock) {
            networkObserverJob?.cancel()
            this.monitor = monitor
            var lastType = monitor.current()
            networkObserverJob = scope.launch {
                monitor.state.collect { next ->
                    if (next == lastType) return@collect
                    lastType = next
                    networkGeneration.incrementAndGet()
                    when (next) {
                        DownloadNetworkType.Unmetered -> {
                            client.connectionPool.evictAll()
                            guardedHandles.values.forEach { it.onUnmeteredAvailable() }
                        }

                        DownloadNetworkType.Metered -> {
                            guardedHandles.values.forEach { it.onMeteredDetected() }
                        }

                        DownloadNetworkType.Offline -> Unit
                    }
                }
            }
        }
    }

    internal suspend fun fetchBytes(url: String): ByteArray {
        val resolved = sourceSettings()?.resolve(url) ?: url
        return fetchBytes(Request.Builder().url(resolved).build())
    }

    internal suspend fun fetchBytes(request: Request): ByteArray {
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            check(it.isSuccessful) { "HTTP ${it.code}：${request.url}" }
                            checkNotNull(it.body).bytes()
                        }
                    })
                }
            })
        }
    }

    fun submit(
        task: DownloadTask,
        log: (String) -> Unit = {},
        networkGuard: DownloadNetworkGuard? = null,
    ): DownloadHandle {
        require(task.parallelism > 0)
        val items = task.items.map { item ->
            val destination = item.destination.toAbsolutePath().normalize()
            require(
                destination.fileName != null && !destination.fileName.toString()
                    .endsWith(".part", ignoreCase = true)
            ) {
                "Invalid download destination: $destination"
            }
            require(item.expectedSize == null || item.expectedSize >= 0)
            item.copy(destination = destination)
        }
        require(items.distinctBy { it.destination }.size == items.size) { "Duplicate download destination" }
        val handle = DownloadHandle(task.copy(items = items), scope, log, ::execute)
        if (networkGuard != null) {
            guardedHandles[handle] = GuardedHandle(handle, networkGuard)
            handle.invokeOnCompletion { guardedHandles.remove(handle) }
        }
        return handle
    }

    fun resumeFromMeteredApproval(handle: DownloadHandle) {
        guardedHandles[handle]?.resumeFromUserApproval() ?: handle.resume()
    }

    private fun currentNetworkType(): DownloadNetworkType =
        monitor?.current() ?: DownloadNetworkType.Unmetered

    private suspend fun execute(
        handle: DownloadHandle,
        attempt: TransferAttempt,
        mode: DownloadMode
    ) = coroutineScope {
        val ticker = launch {
            while (true) {
                delay(200.milliseconds)
                handle.tick(attempt)
            }
        }
        try {
            val task = handle.task
            val tracker = handle.tracker
            val verifyOnly = mode == DownloadMode.VerifyOnly
            runItems(
                task,
                attempt,
                task.items.indices.filter { handle.checks[it] == null }) { index, item ->
                val check =
                    transfer.check(item, attempt) { tracker.verificationBytes.addAndGet(it) }
                val reuse = !verifyOnly && check.status == DownloadItemStatus.Verified
                if (verifyOnly) handle.results[index] = check
                if (reuse) handle.results[index] = check.copy(status = DownloadItemStatus.Reused)
                handle.checks[index] = check
                tracker.checked(reuse)
            }
            if (verifyOnly) return@coroutineScope

            val pending =
                task.items.indices.filter { handle.checks[it]?.status != DownloadItemStatus.Verified }
            if (pending.isEmpty()) return@coroutineScope
            val sources = sourceSettings()
            handle.downloading(attempt, pending)
            if (guardedHandles[handle]?.pauseIfMeteredBeforeDownload() == true) {
                return@coroutineScope
            }
            runItems(task, attempt, pending.filter { handle.results[it] == null }) { index, item ->
                // The path was unlocked between stages. Another handle may have filled it.
                val check = transfer.check(item, attempt)
                val outcome = if (check.status == DownloadItemStatus.Verified) {
                    check.copy(status = DownloadItemStatus.Reused)
                } else {
                    try {
                        handle.log("[download] ${item.destination.fileName}")
                        val bytes = transfer.download(
                            item.copy(url = sources?.resolve(item.url) ?: item.url),
                            attempt,
                            handle.log,
                            onBytes = { tracker.networkBytes.addAndGet(it) },
                            onProgress = { tracker.fileProgress(index, it) },
                        )
                        DownloadItemResult(item, DownloadItemStatus.Downloaded, bytes)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        DownloadItemResult(
                            item,
                            DownloadItemStatus.Failed,
                            error = error.message ?: error.toString()
                        )
                    }
                }
                tracker.fileProgress(index, outcome.bytes)
                tracker.finished(outcome.status == DownloadItemStatus.Reused)
                handle.results[index] = outcome
            }
        } finally {
            ticker.cancel()
        }
    }

    private suspend fun runItems(
        task: DownloadTask,
        attempt: TransferAttempt,
        indices: List<Int>,
        action: suspend (Int, DownloadItem) -> Unit,
    ) = coroutineScope {
        val next = AtomicInteger()
        repeat(minOf(parallelism, task.parallelism, indices.size)) {
            launch {
                while (true) {
                    attempt.checkActive()
                    val offset = next.getAndIncrement()
                    if (offset >= indices.size) break
                    val index = indices[offset]
                    val item = task.items[index]
                    lockFor(item.destination).withLock {
                        slots.withPermit {
                            attempt.checkActive()
                            action(index, item)
                        }
                    }
                }
            }
        }
    }

    private fun lockFor(path: Path): Mutex {
        val key = path.parent.toFile().canonicalFile.toPath().resolve(path.fileName)
        return pathLocks[Math.floorMod(key.hashCode(), pathLocks.size)]
    }

    private inner class GuardedHandle(
        private val handle: DownloadHandle,
        private val guard: DownloadNetworkGuard,
    ) {
        private var pausedForMetered = false

        suspend fun pauseIfMeteredBeforeDownload(): Boolean {
            if (currentNetworkType() != DownloadNetworkType.Metered) return false
            if (!guard.shouldPauseOnMetered()) return false
            synchronized(this) {
                if (currentNetworkType() != DownloadNetworkType.Metered) return false
                if (handle.progress.value.state != DownloadState.Running) return false
                pausedForMetered = true
                handle.pause()
                guard.onPausedForMetered(handle)
                return true
            }
        }

        suspend fun onMeteredDetected() {
            val progress = handle.progress.value
            if (progress.state != DownloadState.Running || progress.phase != DownloadPhase.Downloading) return
            if (!guard.shouldPauseOnMetered()) return
            synchronized(this) {
                val current = handle.progress.value
                if (currentNetworkType() != DownloadNetworkType.Metered) return
                if (current.state != DownloadState.Running || current.phase != DownloadPhase.Downloading || pausedForMetered) {
                    return
                }
                pausedForMetered = true
                handle.pause()
                guard.onPausedForMetered(handle)
            }
        }

        fun onUnmeteredAvailable() {
            synchronized(this) {
                val wasPaused = pausedForMetered
                pausedForMetered = false
                val shouldNotify = wasPaused || handle.progress.value.state == DownloadState.Running
                if (wasPaused && handle.progress.value.state == DownloadState.Paused) {
                    handle.resume()
                }
                if (shouldNotify) {
                    guard.onUnmeteredAvailable(handle, wasPaused)
                }
            }
        }

        fun resumeFromUserApproval() {
            synchronized(this) {
                pausedForMetered = false
                handle.resume()
            }
        }
    }

    companion object {
        val shared by lazy { DownloadEngine() }
    }
}
