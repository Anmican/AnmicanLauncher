/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.io.IOException
import java.io.RandomAccessFile
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.anmican.launcher.R
import org.anmican.launcher.appString

internal class FileTransfer(
    private val client: OkHttpClient,
    private val attempts: Int,
    private val router: DownloadSourceRouter = DownloadSourceRouter(),
    private val networkGeneration: () -> Long = { 0L },
    private val onStaleTransferComplete: () -> Unit = {},
    private val stallWindowMs: Long = 8_000L,
    private val minStallBytesPerSecond: Long = 2_048L,
    internal val splitThresholdBytes: Long = 1L * 1024 * 1024,
    internal val minPieceBytes: Long = 256L * 1024,
    internal val maxSegmentsPerFile: Int = 8,
) {
    init {
        require(attempts > 0)
    }

    fun canDynamicSplit(item: DownloadItem): Boolean {
        val size = item.expectedSize ?: return false
        if (size < splitThresholdBytes || item.expectedHash == null) return false
        val part = item.destination.resolveSibling("${item.destination.fileName}.part")
        if (!Files.notExists(part, NOFOLLOW_LINKS)) return false
        val primary = router.candidatesForFile(item.url, allowUntrustedFileMirror = true).first()
        return primary.allowsDynamicSplit()
    }

    fun check(
        item: DownloadItem,
        attempt: TransferAttempt,
        onBytes: (Long) -> Unit = {},
    ): DownloadItemResult {
        val file = item.destination
        return try {
            val attrs = Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            val size = attrs.size()
            val status = when {
                !attrs.isRegularFile -> DownloadItemStatus.Invalid
                item.expectedSize == null && item.expectedHash == null -> DownloadItemStatus.Unverifiable
                !matches(file, size, item, attempt, onBytes) -> DownloadItemStatus.Invalid
                else -> DownloadItemStatus.Verified
            }
            DownloadItemResult(item, status, size)
        } catch (_: NoSuchFileException) {
            DownloadItemResult(item, DownloadItemStatus.Missing)
        } catch (error: IOException) {
            DownloadItemResult(item, DownloadItemStatus.Failed, error = error.message)
        }
    }

    suspend fun download(
        item: DownloadItem,
        attempt: TransferAttempt,
        onBytes: (Long) -> Unit,
        onProgress: (Long) -> Unit,
    ): Long {
        val target = item.destination
        val part = target.resolveSibling("${target.fileName}.part")
        Files.createDirectories(target.parent)
        val candidates = router.candidatesForFile(
            item.url,
            allowUntrustedFileMirror = item.expectedHash != null,
        )
        val totalAttempts = maxOf(attempts, candidates.size)
        val schedule = List(totalAttempts) { index -> candidates[index % candidates.size] }
        val notFoundUrls = mutableSetOf<String>()
        var lastCandidateUrl: String? = null
        var lastError: Exception? = null

        for ((index, candidate) in schedule.withIndex()) {
            attempt.checkActive()
            coroutineContext.ensureActive()
            if (candidate.url in notFoundUrls && notFoundUrls.size < candidates.size) {
                continue
            }
            if (lastCandidateUrl != null && lastCandidateUrl == candidate.url) {
                delay(300L)
            }
            lastCandidateUrl = candidate.url
            router.awaitPacing(candidate)
            if (router.isLimited(candidate)) continue
            val enforceStall = index < schedule.lastIndex
            try {
                return transferSingle(item, candidate, part, attempt, enforceStall, onBytes, onProgress)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                attempt.checkActive()
                coroutineContext.ensureActive()
                lastError = error
                val failureKind = classifyFailure(candidate, error)
                if (error is HttpStatusException && error.code == 404) {
                    notFoundUrls += candidate.url
                }
                if (isRedirectedToOfficialError(item.url, candidate, error)) {
                    router.recordMirrorRedirectToOfficial(candidate)
                } else {
                    router.recordFailure(candidate, failureKind)
                }
                val nextNote = if (index + 1 < schedule.size) {
                    "switching/retrying (${index + 1}/${schedule.size})"
                } else {
                    "exhausted (${index + 1}/${schedule.size})"
                }
                DownloadLog.w("GET ${candidate.url} [${candidate.kind}] failed ($failureKind), $nextNote: ${error.message}")
            }
        }
        throw IOException(appString(R.string.download_failed, item.url, target, lastError?.message), lastError)
    }

    /**
     * PCL2-style dynamic work-stealing downloader (`ModNet.vb`).
     *
     * Starts with a single segment covering `[0, totalSize - 1]`. Whenever overall engine speed
     * falls below [speedFloorBps], a lightweight splitter steals the trailing 40% of the largest
     * active segment (if `>= minPieceBytes`) and dispatches it on the next healthy candidate.
     * Already-written bytes are preserved on failure so the backup source resumes only the gap.
     */
    suspend fun downloadAdaptive(
        item: DownloadItem,
        attempt: TransferAttempt,
        slots: Semaphore,
        engineSpeedBps: () -> Long,
        speedFloorBps: () -> Long,
        onBytes: (Long) -> Unit,
        onProgress: (Long) -> Unit,
    ): Long {
        val totalSize = checkNotNull(item.expectedSize)
        val target = item.destination
        val segPart = target.resolveSibling("${target.fileName}.seg.part")
        Files.createDirectories(target.parent)
        val candidates = router.candidatesForFile(item.url, allowUntrustedFileMirror = true)
        val segLock = Any()
        val segments = mutableListOf<Segment>()
        val disabledUrls = mutableSetOf<String>()
        val supportsRange = AtomicBoolean(true)
        val rangeUnsupportedFatal = AtomicBoolean(false)
        val unrecoveredError = AtomicReference<Exception?>(null)
        val writtenTotal = AtomicLong(0L)
        val activeWorkers = AtomicInteger(0)
        val retriesUsed = AtomicInteger(0)
        val maxRetries = maxOf(attempts * candidates.size, 2)
        val allSettled = CompletableDeferred<Unit>()
        var deletePart = true

        fun nextCandidateIndex(startIndex: Int, requireSplitAllowed: Boolean): Int? {
            for (offset in candidates.indices) {
                val idx = (startIndex + offset) % candidates.size
                val cand = candidates[idx]
                if (cand.url in disabledUrls || router.isLimited(cand)) continue
                if (requireSplitAllowed && !cand.allowsDynamicSplit()) continue
                return idx
            }
            return null
        }

        try {
            withContext(Dispatchers.IO) {
                deleteQuietly(segPart)
                RandomAccessFile(segPart.toFile(), "rw").use { it.setLength(totalSize) }
            }
            val channel = withContext(Dispatchers.IO) {
                FileChannel.open(segPart, CREATE, WRITE, READ, NOFOLLOW_LINKS)
            }
            try {
                coroutineScope {
                    fun spawnSegment(segment: Segment) {
                        synchronized(segLock) { segments += segment }
                        activeWorkers.incrementAndGet()
                        launch {
                            var fatalRange = false
                            try {
                                runSegmentWorker(
                                    item = item,
                                    candidate = candidates[segment.sourceIndex],
                                    channel = channel,
                                    totalSize = totalSize,
                                    segment = segment,
                                    segLock = segLock,
                                    attempt = attempt,
                                    slots = slots,
                                    supportsRange = supportsRange,
                                    writtenTotal = writtenTotal,
                                    onBytes = onBytes,
                                    onProgress = onProgress,
                                    enforceStall = synchronized(segLock) {
                                        disabledUrls.size < candidates.size - 1 || retriesUsed.get() < maxRetries - 1
                                    },
                                )
                                router.recordFileSuccess(candidates[segment.sourceIndex])
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: RangeUnsupportedSignal) {
                                fatalRange = true
                                rangeUnsupportedFatal.set(true)
                            } catch (error: Exception) {
                                attempt.checkActive()
                                coroutineContext.ensureActive()
                                val candidate = candidates[segment.sourceIndex]
                                val failureKind = classifyFailure(candidate, error)
                                if (isRedirectedToOfficialError(item.url, candidate, error)) {
                                    router.recordMirrorRedirectToOfficial(candidate)
                                } else {
                                    router.recordFailure(candidate, failureKind)
                                }
                                val resumeStart: Long
                                val oldEnd: Long
                                val recoveryIdx: Int?
                                synchronized(segLock) {
                                    segment.state = SegmentState.FAILED
                                    resumeStart = segment.start + segment.done.get()
                                    oldEnd = segment.endInclusive
                                    segment.endInclusive = resumeStart - 1L
                                    if (isFatalForFileSource(candidate, error, failureKind)) {
                                        disabledUrls += candidate.url
                                    }
                                    recoveryIdx = nextCandidateIndex(segment.sourceIndex + 1, requireSplitAllowed = false)
                                }
                                if (resumeStart <= oldEnd) {
                                    if (recoveryIdx != null && retriesUsed.incrementAndGet() <= maxRetries) {
                                        DownloadLog.w("SEG $resumeStart-$oldEnd ${candidate.url} [${candidate.kind}] failed ($failureKind), resuming on ${candidates[recoveryIdx].kind}: ${error.message}")
                                        spawnSegment(Segment(resumeStart, oldEnd, recoveryIdx))
                                    } else {
                                        unrecoveredError.compareAndSet(null, error)
                                    }
                                }
                            } finally {
                                if (fatalRange || unrecoveredError.get() != null) {
                                    allSettled.complete(Unit)
                                } else if (activeWorkers.decrementAndGet() == 0) {
                                    allSettled.complete(Unit)
                                }
                            }
                        }
                    }

                    // Launch initial single segment covering [0, totalSize - 1].
                    spawnSegment(Segment(0L, totalSize - 1L, 0))

                    // Lightweight splitter modeled on PCL2's NetManager.ThreadStarter.
                    val splitter = launch {
                        while (!allSettled.isCompleted) {
                            delay(200L)
                            if (allSettled.isCompleted || !supportsRange.get() || rangeUnsupportedFatal.get()) break
                            if (unrecoveredError.get() != null) break
                            if (engineSpeedBps() >= speedFloorBps()) continue
                            if (slots.availablePermits <= 0) continue

                            val splitSegment: Segment? = synchronized(segLock) {
                                val active = segments.filter {
                                    it.state == SegmentState.PREPARING || it.state == SegmentState.DOWNLOADING
                                }
                                if (active.isEmpty() || active.size >= maxSegmentsPerFile) return@synchronized null
                                val preparing = active.count { it.state == SegmentState.PREPARING }
                                val downloading = active.count { it.state == SegmentState.DOWNLOADING }
                                if (preparing > downloading) return@synchronized null

                                val largest = active.maxByOrNull { it.undone } ?: return@synchronized null
                                val undone = largest.undone
                                if (undone < minPieceBytes) return@synchronized null
                                val nextIdx = nextCandidateIndex(largest.sourceIndex + 1, requireSplitAllowed = true)
                                    ?: return@synchronized null
                                val steal = (undone * 4L) / 10L
                                if (steal <= 0L) return@synchronized null
                                val oldEnd = largest.endInclusive
                                val splitStart = oldEnd - steal + 1L
                                if (splitStart <= largest.start + largest.done.get()) return@synchronized null
                                largest.endInclusive = splitStart - 1L
                                Segment(splitStart, oldEnd, nextIdx)
                            }
                            if (splitSegment != null) {
                                DownloadLog.d("SPLIT ${item.destination.fileName} ${splitSegment.start}-${splitSegment.endInclusive} -> ${candidates[splitSegment.sourceIndex].kind}")
                                spawnSegment(splitSegment)
                            }
                        }
                    }

                    allSettled.await()
                    splitter.cancel()
                }
            } finally {
                withContext(Dispatchers.IO) {
                    try {
                        channel.close()
                    } catch (_: IOException) {
                    }
                }
            }

            if (rangeUnsupportedFatal.get()) {
                throw RangeUnsupportedSignal()
            }
            unrecoveredError.get()?.let { error ->
                throw IOException(appString(R.string.download_failed, item.url, target, error.message), error)
            }
            if (writtenTotal.get() != totalSize) {
                throw IOException("Incomplete adaptive download: ${writtenTotal.get()} / $totalSize")
            }
            val committed = withContext(Dispatchers.IO) { commit(segPart, item, attempt) }
            deletePart = false
            return committed
        } catch (_: RangeUnsupportedSignal) {
            deleteQuietly(segPart)
            deletePart = false
            DownloadLog.i("Server ignored Range for ${item.destination.fileName}, falling back to single-stream download")
            return download(item, attempt, onBytes, onProgress)
        } finally {
            if (deletePart) deleteQuietly(segPart)
        }
    }

    private suspend fun runSegmentWorker(
        item: DownloadItem,
        candidate: SourceCandidate,
        channel: FileChannel,
        totalSize: Long,
        segment: Segment,
        segLock: Any,
        attempt: TransferAttempt,
        slots: Semaphore,
        supportsRange: AtomicBoolean,
        writtenTotal: AtomicLong,
        onBytes: (Long) -> Unit,
        onProgress: (Long) -> Unit,
        enforceStall: Boolean,
    ) = slots.withPermit {
        router.awaitPacing(candidate)
        if (router.isLimited(candidate)) throw IOException("BMCLAPI quota exhausted")
        withContext(Dispatchers.IO) {
            val start = segment.start
            val initialEnd = synchronized(segLock) { segment.endInclusive }
            if (start > initialEnd) {
                segment.state = SegmentState.FINISHED
                return@withContext
            }
            val request = Request.Builder().url(candidate.url)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=$start-$initialEnd")
                .build()
            val call = client.newCall(request)
            attempt.register(call)
            val jobReg = coroutineContext.job.invokeOnCompletion { if (it != null) call.cancel() }
            val startGeneration = networkGeneration()
            try {
                call.execute().use { response ->
                    recordIfRedirectedToOfficial(item.url, candidate, response)
                    if (response.code == 200) {
                        if (start == 0L) {
                            // Server ignores Range; stream the entire file once without splitting.
                            supportsRange.set(false)
                        } else {
                            throw RangeUnsupportedSignal()
                        }
                    } else if (response.code == 206) {
                        val match = CONTENT_RANGE.matchEntire(response.header("Content-Range").orEmpty())
                            ?: throw IOException("Invalid Content-Range")
                        val rStart = match.groupValues[1].toLongOrNull()
                        val rEnd = match.groupValues[2].toLongOrNull()
                        val rTotal = match.groupValues[3].toLongOrNull()
                        if (rStart != start || rEnd == null || rEnd < start || rTotal != totalSize) {
                            throw IOException("Unexpected Content-Range: ${response.header("Content-Range")}")
                        }
                    } else {
                        throw HttpStatusException(response.code, "HTTP ${response.code}")
                    }

                    segment.state = SegmentState.DOWNLOADING
                    var windowStartMs = nowMs()
                    var windowBytes = 0L
                    val buffer = ByteArray(32 * 1024)
                    response.body.byteStream().use { input ->
                        while (true) {
                            attempt.checkActive()
                            coroutineContext.ensureActive()
                            val remainingBeforeRead = synchronized(segLock) {
                                segment.endInclusive - (segment.start + segment.done.get()) + 1L
                            }
                            if (remainingBeforeRead <= 0L) break
                            val readMax = minOf(buffer.size.toLong(), remainingBeforeRead).toInt()
                            val count = input.read(buffer, 0, readMax)
                            if (count < 0) break
                            val writePos: Long
                            val toWrite: Int
                            synchronized(segLock) {
                                val endNow = segment.endInclusive
                                val posNow = segment.start + segment.done.get()
                                val remNow = endNow - posNow + 1L
                                if (remNow <= 0L) {
                                    writePos = -1L
                                    toWrite = 0
                                } else {
                                    writePos = posNow
                                    toWrite = minOf(count.toLong(), remNow).toInt()
                                    segment.done.addAndGet(toWrite.toLong())
                                }
                            }
                            if (toWrite <= 0) break
                            val bb = ByteBuffer.wrap(buffer, 0, toWrite)
                            var cursor = writePos
                            while (bb.hasRemaining()) {
                                cursor += channel.write(bb, cursor).toLong()
                            }
                            val toWriteLong = toWrite.toLong()
                            windowBytes += toWriteLong
                            onBytes(toWriteLong)
                            onProgress(writtenTotal.addAndGet(toWriteLong))
                            if (enforceStall) {
                                val currentMs = nowMs()
                                val windowElapsed = currentMs - windowStartMs
                                if (windowElapsed >= stallWindowMs) {
                                    val bps = windowBytes * 1000L / windowElapsed
                                    if (bps < minStallBytesPerSecond) {
                                        call.cancel()
                                        throw SlowTransferException("Slow segment (${bps} B/s < ${minStallBytesPerSecond} B/s)")
                                    }
                                    windowStartMs = currentMs
                                    windowBytes = 0L
                                }
                            }
                        }
                    }
                    val missing = synchronized(segLock) {
                        segment.endInclusive - (segment.start + segment.done.get()) + 1L
                    }
                    if (missing > 0L) {
                        throw IOException("Incomplete segment: missing $missing bytes")
                    }
                    segment.state = SegmentState.FINISHED
                }
            } finally {
                jobReg.dispose()
                attempt.unregister(call)
                if (networkGeneration() != startGeneration) onStaleTransferComplete()
            }
        }
    }

    private fun isFatalForFileSource(
        candidate: SourceCandidate,
        error: Exception,
        kind: SourceFailureKind,
    ): Boolean {
        if (kind == SourceFailureKind.SLOW) return true
        if (error is HttpStatusException) {
            return when (error.code) {
                404, 502, 416 -> true
                403, 429 -> candidate.kind != SourceKind.BMCLAPI
                else -> false
            }
        }
        return false
    }

    private fun classifyFailure(candidate: SourceCandidate, error: Exception): SourceFailureKind = when {
        error is SlowTransferException || error is SocketTimeoutException -> SourceFailureKind.SLOW
        candidate.kind == SourceKind.BMCLAPI && error is HttpStatusException &&
            (error.code == 403 || error.code == 429) -> SourceFailureKind.RATE_LIMITED
        else -> SourceFailureKind.HARD
    }

    private suspend fun transferSingle(
        item: DownloadItem,
        candidate: SourceCandidate,
        part: Path,
        attempt: TransferAttempt,
        enforceStall: Boolean,
        onBytes: (Long) -> Unit,
        onProgress: (Long) -> Unit,
    ): Long {
        // A whole-file hash proves that a retained partial belongs to the requested content.
        val size = if (Files.isRegularFile(part, NOFOLLOW_LINKS)) Files.size(part) else 0L
        val offset =
            size.takeIf { item.expectedHash != null && (item.expectedSize == null || it <= item.expectedSize) }
                ?: 0L
        onProgress(offset)
        if (offset > 0 && offset == item.expectedSize) {
            return commit(part, item, attempt)
        }

        val request = Request.Builder().url(candidate.url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val call = client.newCall(request.build())
        attempt.register(call)
        val jobReg = coroutineContext.job.invokeOnCompletion { if (it != null) call.cancel() }
        val startGeneration = networkGeneration()
        try {
            call.execute().use { response ->
                recordIfRedirectedToOfficial(item.url, candidate, response)
                if (offset > 0 && response.code == 416) {
                    Files.deleteIfExists(part)
                    throw HttpStatusException(416, "HTTP 416")
                }
                if (response.code != 200 && response.code != 206) {
                    throw HttpStatusException(response.code, "HTTP ${response.code}")
                }
                val append = response.code == 206
                val total = if (append) rangeTotal(response, offset, item.expectedSize) ?: run {
                    if (offset > 0) Files.deleteIfExists(part)
                    throw IOException("Invalid Content-Range")
                } else item.expectedSize
                val finalUrl = response.request.url
                val redirect = if (finalUrl != call.request().url) " (302 → ${finalUrl.host})" else ""
                val resumed = if (append) " (resumed from $offset)" else ""
                DownloadLog.d("GET ${candidate.url} [${candidate.kind}] -> ${item.destination.fileName} (HTTP ${response.code}$resumed)$redirect")
                var done = if (append) offset else 0L
                onProgress(done)
                val mode = if (append) APPEND else TRUNCATE_EXISTING
                var windowStartMs = nowMs()
                var windowBytes = 0L
                response.body.byteStream().use { input ->
                    Files.newOutputStream(part, CREATE, WRITE, mode, NOFOLLOW_LINKS).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            attempt.checkActive()
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            val countLong = count.toLong()
                            windowBytes += countLong
                            onBytes(countLong)
                            if (total != null && done + count > total) {
                                Files.deleteIfExists(part)
                                throw IOException("Response exceeds expected size $total")
                            }
                            output.write(buffer, 0, count)
                            done += count
                            onProgress(done)
                            if (enforceStall) {
                                val currentMs = nowMs()
                                val windowElapsed = currentMs - windowStartMs
                                if (windowElapsed >= stallWindowMs) {
                                    val bps = windowBytes * 1000L / windowElapsed
                                    if (bps < minStallBytesPerSecond) {
                                        call.cancel()
                                        throw SlowTransferException("Slow transfer (${bps} B/s < ${minStallBytesPerSecond} B/s)")
                                    }
                                    windowStartMs = currentMs
                                    windowBytes = 0L
                                }
                            }
                        }
                    }
                }
                if (total != null && done != total) {
                    throw IOException("Incomplete response: $done / $total")
                }
            }
        } finally {
            jobReg.dispose()
            attempt.unregister(call)
            if (networkGeneration() != startGeneration) onStaleTransferComplete()
        }
        val committed = commit(part, item, attempt)
        router.recordFileSuccess(candidate)
        return committed
    }

    private fun rangeTotal(response: Response, offset: Long, expectedSize: Long?): Long? {
        if (offset == 0L) return null
        val match =
            CONTENT_RANGE.matchEntire(response.header("Content-Range").orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (start != offset || end < start || end != total - 1) return null
        return total.takeIf { expectedSize == null || it == expectedSize }
    }

    private fun commit(part: Path, item: DownloadItem, attempt: TransferAttempt): Long {
        val size = Files.size(part)
        if (!matches(part, size, item, attempt)) {
            Files.deleteIfExists(part)
            throw IOException(appString(R.string.size_or_hash_mismatch, item.destination))
        }
        attempt.checkActive()
        Files.move(part, item.destination, REPLACE_EXISTING)
        return size
    }

    private fun matches(
        file: Path,
        size: Long,
        item: DownloadItem,
        attempt: TransferAttempt,
        onBytes: (Long) -> Unit = {},
    ): Boolean {
        if (item.expectedSize != null && size != item.expectedSize) return false
        val hash = item.expectedHash ?: return true
        return hash.algorithm.ofFile(file.toFile(), attempt::checkActive, onBytes)
            .equals(hash.hex, ignoreCase = true)
    }

    private fun deleteQuietly(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (_: IOException) {
        }
    }

    private fun recordIfRedirectedToOfficial(originalUrl: String, candidate: SourceCandidate, response: Response) {
        if (candidate.kind == SourceKind.OFFICIAL) return
        router.observeQuota(candidate, response)
        val officialHost = normalizeOfficialUrl(originalUrl).toHttpUrlOrNull()?.host ?: return
        val candidateHost = candidate.url.toHttpUrlOrNull()?.host ?: return
        if (officialHost.equals(candidateHost, ignoreCase = true)) return
        if (response.request.url.host.equals(officialHost, ignoreCase = true)) {
            router.recordMirrorRedirectToOfficial(candidate)
        }
    }

    private fun isRedirectedToOfficialError(originalUrl: String, candidate: SourceCandidate, error: Exception): Boolean {
        if (candidate.kind == SourceKind.OFFICIAL) return false
        val officialHost = normalizeOfficialUrl(originalUrl).toHttpUrlOrNull()?.host ?: return false
        val candidateHost = candidate.url.toHttpUrlOrNull()?.host ?: return false
        if (officialHost.equals(candidateHost, ignoreCase = true)) return false
        return error.message?.contains(officialHost, ignoreCase = true) == true
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    private enum class SegmentState { PREPARING, DOWNLOADING, FINISHED, FAILED }

    private class Segment(
        val start: Long,
        @Volatile var endInclusive: Long,
        val sourceIndex: Int,
    ) {
        val done = AtomicLong(0L)
        @Volatile var state: SegmentState = SegmentState.PREPARING
        val undone: Long
            get() = endInclusive - (start + done.get()) + 1L
    }

    private class HttpStatusException(val code: Int, message: String) : IOException(message)
    private class SlowTransferException(message: String) : IOException(message)
    private class RangeUnsupportedSignal : RuntimeException()

    private companion object {
        const val USER_AGENT = "Anmican/AnmicanLauncher (https://github.com/Anmican/AnmicanLauncher)"
        val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
    }
}
