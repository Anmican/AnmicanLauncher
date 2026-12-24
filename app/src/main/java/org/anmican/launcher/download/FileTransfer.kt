/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.CancellationException
import kotlinx.coroutines.delay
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
    private val stallWindowMs: Long = 6_000L,
    private val minStallBytesPerSecond: Long = 8_192L,
) {
    init {
        require(attempts > 0)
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
            if (candidate.url in notFoundUrls && notFoundUrls.size < candidates.size) {
                continue
            }
            if (lastCandidateUrl != null && lastCandidateUrl == candidate.url) {
                delay(300L)
            }
            lastCandidateUrl = candidate.url
            router.awaitPacing(candidate)
            val enforceStall = index < schedule.lastIndex
            try {
                return transfer(item, candidate, part, attempt, enforceStall, onBytes, onProgress)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                attempt.checkActive()
                lastError = error
                val failureKind = classifyFailure(candidate, error)
                if (error is HttpStatusException && error.code == 404) {
                    notFoundUrls += candidate.url
                }
                router.recordFailure(candidate, failureKind)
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

    private fun classifyFailure(candidate: SourceCandidate, error: Exception): SourceFailureKind = when {
        error is SlowTransferException || error is SocketTimeoutException -> SourceFailureKind.SLOW
        candidate.kind == SourceKind.BMCLAPI && error is HttpStatusException &&
            (error.code == 403 || error.code == 429) -> SourceFailureKind.RATE_LIMITED
        else -> SourceFailureKind.HARD
    }

    private fun transfer(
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
            .header("User-Agent", "AnmicanLauncher/0.2")
            .header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val call = client.newCall(request.build())
        attempt.register(call)
        val startGeneration = networkGeneration()
        val startMs = nowMs()
        var transferred = 0L
        try {
            call.execute().use { response ->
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
                            val count = input.read(buffer)
                            if (count < 0) break
                            val countLong = count.toLong()
                            transferred += countLong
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
            attempt.unregister(call)
            if (networkGeneration() != startGeneration) onStaleTransferComplete()
        }
        val committed = commit(part, item, attempt)
        router.recordFileSuccess(candidate, transferred, (nowMs() - startMs).coerceAtLeast(1L))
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

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    private class HttpStatusException(val code: Int, message: String) : IOException(message)
    private class SlowTransferException(message: String) : IOException(message)

    private companion object {
        val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
    }
}
