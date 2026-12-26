/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class DownloadEngine internal constructor(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(48, 2, TimeUnit.MINUTES))
        .dispatcher(Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 12
        })
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build(),
    private val parallelism: Int = 48,
    attempts: Int = 3,
    networkMonitor: DownloadNetworkMonitor? = null,
    internal val router: DownloadSourceRouter = DownloadSourceRouter(),
    stallWindowMs: Long = 8_000L,
    minStallBytesPerSecond: Long = 2_048L,
    splitThresholdBytes: Long = 1L * 1024 * 1024,
    minPieceBytes: Long = 256L * 1024,
    maxSegmentsPerFile: Int = 8,
    private val initialSpeedFloorBps: Long = 256L * 1024,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(parallelism)
    private val networkGeneration = AtomicLong(0L)
    private val speedFloor = SpeedFloorTracker(initialSpeedFloorBps)
    private val transfer = FileTransfer(
        client = client,
        attempts = attempts,
        router = router,
        networkGeneration = networkGeneration::get,
        onStaleTransferComplete = { client.connectionPool.evictAll() },
        stallWindowMs = stallWindowMs,
        minStallBytesPerSecond = minStallBytesPerSecond,
        splitThresholdBytes = splitThresholdBytes,
        minPieceBytes = minPieceBytes,
        maxSegmentsPerFile = maxSegmentsPerFile,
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
                    router.reset()
                    speedFloor.reset()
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

    /**
     * Mode 1: In-memory data/metadata fetch.
     *
     * When a mirror exists and the request body is replayable, both Official and Mirror are
     * attempted concurrently with Official authoritative: if Mirror succeeds first, its bytes are
     * returned immediately and [onUpdate] is invoked later if Official finishes with different bytes.
     */
    internal suspend fun fetch(
        url: String,
        expectedHash: ExpectedHash? = null,
        validate: ((ByteArray) -> Boolean)? = null,
        onUpdate: (suspend (ByteArray) -> Unit)? = null,
    ): ByteArray = fetch(Request.Builder().url(url).build(), expectedHash, validate, onUpdate)

    internal suspend fun fetch(
        request: Request,
        expectedHash: ExpectedHash? = null,
        validate: ((ByteArray) -> Boolean)? = null,
        onUpdate: (suspend (ByteArray) -> Unit)? = null,
    ): ByteArray {
        val (official, mirror) = router.candidatesForFetch(request.url.toString())
        val canDualSource = mirror != null && request.body?.isOneShot() != true
        if (!canDualSource) {
            return executeFetch(request, official, expectedHash, validate)
        }
        val officialDeferred = CompletableDeferred<Result<ByteArray>>()
        val mirrorDeferred = CompletableDeferred<Result<ByteArray>>()
        val officialJob = scope.launch {
            try {
                officialDeferred.complete(Result.success(executeFetch(request, official, expectedHash, validate)))
            } catch (cancelled: CancellationException) {
                officialDeferred.complete(Result.failure(cancelled))
                throw cancelled
            } catch (error: Exception) {
                officialDeferred.complete(Result.failure(error))
            }
        }
        val mirrorJob = scope.launch {
            try {
                mirrorDeferred.complete(Result.success(executeFetch(request, mirror, expectedHash, validate)))
            } catch (cancelled: CancellationException) {
                mirrorDeferred.complete(Result.failure(cancelled))
                throw cancelled
            } catch (error: Exception) {
                mirrorDeferred.complete(Result.failure(error))
            }
        }
        return try {
            val (firstIsOfficial, firstResult) = select<Pair<Boolean, Result<ByteArray>>> {
                officialDeferred.onAwait { true to it }
                mirrorDeferred.onAwait { false to it }
            }
            if (firstIsOfficial) {
                if (firstResult.isSuccess) {
                    mirrorJob.cancel()
                    firstResult.getOrThrow()
                } else {
                    mirrorDeferred.await().getOrElse { throw firstResult.exceptionOrNull()!! }
                }
            } else {
                if (firstResult.isSuccess) {
                    val mirrorBytes = firstResult.getOrThrow()
                    if (onUpdate == null || expectedHash != null) {
                        officialJob.cancel()
                    } else {
                        scope.launch {
                            val officialBytes = officialDeferred.await().getOrNull() ?: return@launch
                            if (!officialBytes.contentEquals(mirrorBytes)) {
                                runCatching { onUpdate(officialBytes) }.onFailure {
                                    DownloadLog.w("Metadata onUpdate callback failed for ${request.url}", it)
                                }
                            }
                        }
                    }
                    mirrorBytes
                } else {
                    officialDeferred.await().getOrThrow()
                }
            }
        } catch (cancelled: CancellationException) {
            officialJob.cancel()
            mirrorJob.cancel()
            throw cancelled
        }
    }

    private suspend fun executeFetch(
        template: Request,
        candidate: SourceCandidate,
        expectedHash: ExpectedHash?,
        validate: ((ByteArray) -> Boolean)?,
    ): ByteArray {
        if (!router.awaitRequestSlot(candidate)) throw IOException("BMCLAPI quota exhausted")
        val request = template.newBuilder().url(candidate.url).build()
        val startMs = System.nanoTime() / 1_000_000
        val call = client.newCall(request)
        return try {
            val bytes = suspendCancellableCoroutine<ByteArray> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWith(Result.failure(e))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resumeWith(runCatching {
                            response.use {
                                router.observeQuota(candidate, it)
                                if (candidate.kind != SourceKind.OFFICIAL) {
                                    val officialHost = normalizeOfficialUrl(template.url.toString()).toHttpUrlOrNull()?.host
                                    val candidateHost = candidate.url.toHttpUrlOrNull()?.host
                                    if (officialHost != null && !officialHost.equals(candidateHost, ignoreCase = true) &&
                                        it.request.url.host.equals(officialHost, ignoreCase = true)
                                    ) {
                                        router.recordMirrorRedirectToOfficial(candidate)
                                    }
                                }
                                check(it.isSuccessful) { "HTTP ${it.code}：${candidate.url}" }
                                checkNotNull(it.body).bytes()
                            }
                        })
                    }
                })
            }
            if (expectedHash != null && !expectedHash.algorithm.hexOf(bytes)
                    .equals(expectedHash.hex, ignoreCase = true)
            ) {
                error("Hash mismatch for ${candidate.url}")
            }
            if (validate != null && !validate(bytes)) {
                error("Invalid response from ${candidate.url}")
            }
            val elapsedMs = (System.nanoTime() / 1_000_000 - startMs).coerceAtLeast(1L)
            router.recordMetadataSuccess(candidate, template.url.toString(), elapsedMs)
            DownloadLog.d("FETCH ${candidate.url} [${candidate.kind}] ok (${bytes.size} B, ${elapsedMs}ms)")
            bytes
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val failureKind = when {
                error is SocketTimeoutException -> SourceFailureKind.SLOW
                candidate.kind == SourceKind.BMCLAPI && error.message?.let {
                    it.startsWith("HTTP 403") || it.startsWith("HTTP 429")
                } == true -> SourceFailureKind.RATE_LIMITED
                else -> SourceFailureKind.HARD
            }
            router.recordMetadataFailure(candidate, failureKind)
            DownloadLog.w("FETCH ${candidate.url} [${candidate.kind}] failed ($failureKind): ${error.message}")
            throw error
        }
    }

    /** Mode 2: Managed file transfer modeled after PCL2 (`ModNet.vb`). */
    fun submit(
        task: DownloadTask,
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
        val handle = DownloadHandle(task.copy(items = items), scope, ::execute)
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
        mode: DownloadMode,
    ) = coroutineScope {
        val ticker = launch {
            while (true) {
                delay(200.milliseconds)
                speedFloor.sample()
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
                task.items.indices.filter { handle.checks[it] == null },
            ) { index, item ->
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
                        val onBytes: (Long) -> Unit = { delta ->
                            tracker.networkBytes.addAndGet(delta)
                            speedFloor.addBytes(delta)
                        }
                        val bytes = if (transfer.canDynamicSplit(item)) {
                            transfer.downloadAdaptive(
                                item = item,
                                attempt = attempt,
                                slots = slots,
                                engineSpeedBps = speedFloor::currentSpeedBps,
                                speedFloorBps = speedFloor::floorBps,
                                onBytes = onBytes,
                                onProgress = { tracker.fileProgress(index, it) },
                            )
                        } else {
                            slots.withPermit {
                                attempt.checkActive()
                                transfer.download(
                                    item = item,
                                    attempt = attempt,
                                    onBytes = onBytes,
                                    onProgress = { tracker.fileProgress(index, it) },
                                )
                            }
                        }
                        DownloadItemResult(item, DownloadItemStatus.Downloaded, bytes)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        DownloadItemResult(
                            item,
                            DownloadItemStatus.Failed,
                            error = error.message ?: error.toString(),
                            failure = error.downloadFailure(),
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
                        attempt.checkActive()
                        action(index, item)
                    }
                }
            }
        }
    }

    private fun lockFor(path: Path): Mutex {
        val key = path.parent.toFile().canonicalFile.toPath().resolve(path.fileName)
        return pathLocks[Math.floorMod(key.hashCode(), pathLocks.size)]
    }

    /** Tracks engine-wide throughput and raises the dynamic split floor (`NetTaskSpeedLimitLow`). */
    private class SpeedFloorTracker(private val initialFloorBps: Long) {
        private val bytes = AtomicLong(0L)
        private val lock = Any()
        private var lastTimeMs: Long = nowMs()
        private var lastBytes: Long = 0L
        private val samples = ArrayDeque<Long>(10)
        @Volatile var currentSpeedBps: Long = 0L
            private set
        @Volatile var floorBps: Long = initialFloorBps
            private set

        fun addBytes(delta: Long) {
            bytes.addAndGet(delta)
        }

        fun sample() {
            synchronized(lock) {
                val now = nowMs()
                val elapsed = now - lastTimeMs
                if (elapsed <= 0L) return
                val total = bytes.get()
                val bps = maxOf(0L, (total - lastBytes) * 1000L / elapsed)
                lastTimeMs = now
                lastBytes = total
                currentSpeedBps = bps
                if (samples.size >= 10) samples.removeFirst()
                samples.addLast(bps)
                if (samples.size >= 5) {
                    val avg = samples.average()
                    val candidateFloor = (avg * 0.85).toLong()
                    if (candidateFloor > floorBps) {
                        floorBps = candidateFloor
                    }
                }
            }
        }

        fun reset() {
            synchronized(lock) {
                lastTimeMs = nowMs()
                lastBytes = bytes.get()
                samples.clear()
                currentSpeedBps = 0L
                floorBps = initialFloorBps
            }
        }

        private fun nowMs(): Long = System.nanoTime() / 1_000_000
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
