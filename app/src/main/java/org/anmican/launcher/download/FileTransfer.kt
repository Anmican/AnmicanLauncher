/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.io.IOException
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
    private val networkGeneration: () -> Long = { 0L },
    private val onStaleTransferComplete: () -> Unit = {},
) {
    init {
        require(attempts > 0)
    }

    fun check(
        item: DownloadItem,
        attempt: TransferAttempt,
        onBytes: (Long) -> Unit = {}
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
        log: (String) -> Unit,
        onBytes: (Long) -> Unit,
        onProgress: (Long) -> Unit,
    ): Long {
        val target = item.destination
        val part = target.resolveSibling("${target.fileName}.part")
        Files.createDirectories(target.parent)
        var lastError: Exception? = null
        repeat(attempts) { index ->
            attempt.checkActive()
            try {
                return transfer(item, part, attempt, log, onBytes, onProgress)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                attempt.checkActive()
                lastError = error
                log(appString(R.string.get_failed, item.url, index + 1, attempts, error.message))
                if (index + 1 < attempts) delay(500L * (index + 1))
            }
        }
        throw IOException(appString(R.string.download_failed, item.url, target, lastError?.message), lastError)
    }

    private fun transfer(
        item: DownloadItem,
        part: Path,
        attempt: TransferAttempt,
        log: (String) -> Unit,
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

        val request = Request.Builder().url(item.url)
            .header("User-Agent", "AnmicanLauncher/0.2")
            .header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val call = client.newCall(request.build())
        attempt.register(call)
        val startGeneration = networkGeneration()
        try {
            call.execute().use { response ->
                if (offset > 0 && response.code == 416) {
                    Files.deleteIfExists(part)
                    throw IOException("HTTP 416")
                }
                if (response.code != 200 && response.code != 206) throw IOException("HTTP ${response.code}")
                val append = response.code == 206
                val total = if (append) rangeTotal(response, offset, item.expectedSize) ?: run {
                    if (offset > 0) Files.deleteIfExists(part)
                    throw IOException("Invalid Content-Range")
                } else item.expectedSize
                val finalUrl = response.request.url
                val redirect =
                    if (finalUrl != call.request().url) " (302 → ${finalUrl.host})" else ""
                val resumed = if (append) appString(R.string.resumed_from, offset) else ""
                log("GET ${item.url} -> ${item.destination.fileName} (HTTP ${response.code}$resumed)$redirect")
                var done = if (append) offset else 0L
                onProgress(done)
                val mode = if (append) APPEND else TRUNCATE_EXISTING
                response.body.byteStream().use { input ->
                    Files.newOutputStream(part, CREATE, WRITE, mode, NOFOLLOW_LINKS).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            attempt.checkActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            onBytes(count.toLong())
                            if (total != null && done + count > total) {
                                throw IOException("Response exceeds expected size $total")
                            }
                            output.write(buffer, 0, count)
                            done += count
                            onProgress(done)
                        }
                    }
                }
                if (total != null && done != total) throw IOException("Incomplete response: $done / $total")
            }
        } finally {
            attempt.unregister(call)
            if (networkGeneration() != startGeneration) onStaleTransferComplete()
        }
        return commit(part, item, attempt)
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
        onBytes: (Long) -> Unit = {}
    ): Boolean {
        if (item.expectedSize != null && size != item.expectedSize) return false
        val hash = item.expectedHash ?: return true
        return hash.algorithm.ofFile(file.toFile(), attempt::checkActive, onBytes)
            .equals(hash.hex, ignoreCase = true)
    }

    private companion object {
        val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
    }
}
