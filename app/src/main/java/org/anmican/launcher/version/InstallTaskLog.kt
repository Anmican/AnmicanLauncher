/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadFailure
import org.anmican.launcher.download.DownloadItemStatus
import org.anmican.launcher.download.DownloadResult
import org.anmican.launcher.tasks.TaskLogSource

/** Owned by one task snapshot. Clearing/evicting the task releases its history. */
internal class InstallTaskLog(val instance: String) : TaskLogSource {
    @Volatile
    var directory: Path? = null

    @Volatile
    override var failures: Map<String, List<String>> = emptyMap()
        private set
    @Volatile
    override var revision: Int = 0
        private set
    private val chunks = mutableListOf<ByteArray>()
    private val recent = mutableListOf<String>()

    @Synchronized
    fun append(message: String) {
        recent.add(message)
        if (recent.size >= 128) {
            val buffer = ByteArrayOutputStream()
            GZIPOutputStream(buffer).bufferedWriter().use { writer ->
                recent.forEach { writer.appendLine(it) }
            }
            chunks.add(buffer.toByteArray())
            recent.clear()
        }
        revision++
    }

    override fun lines(): List<String> {
        val (archive, tail) = synchronized(this) { chunks.toList() to recent.toList() }
        return buildList {
            for (chunk in archive) GZIPInputStream(chunk.inputStream()).bufferedReader()
                .useLines { addAll(it) }
            addAll(tail)
        }
    }

    fun failure(message: String): String {
        append(message)
        val reason = message.take(160)
        synchronized(this) {
            failures = mapOf(reason to listOf(message))
            revision++
        }
        return reason
    }

    fun failure(result: DownloadResult): String {
        val failed = result.items.filter {
            it.status != DownloadItemStatus.Downloaded && it.status != DownloadItemStatus.Reused &&
                    it.status != DownloadItemStatus.Verified
        }
        if (failed.isEmpty()) return failure(result.error ?: appString(R.string.file_preparation_incomplete))
        val grouped = failed.groupBy(
            { reason(it.failure, it.item.url, it.error ?: result.error) },
            { "${it.item.destination}\n${it.error ?: it.item.url}" },
        ).entries.sortedByDescending { it.value.size }.associate { it.toPair() }
        synchronized(this) {
            failures = grouped
            revision++
        }
        result.error?.let(::append)
        val more = if (failures.size > 1) appString(R.string.across_error_types, failures.size) else ""
        return appString(R.string.file_summary, result.items.size - failed.size, failed.size, failures.keys.first(), more)
    }

    private fun reason(failure: DownloadFailure?, url: String, detail: String?): String {
        val host = runCatching { URI(url).host }.getOrNull()
        val server = when (host) {
            "resources.download.minecraft.net" -> appString(R.string.minecraft_asset_server)
            null -> appString(R.string.server)
            else -> host
        }
        return when (failure) {
            DownloadFailure.Dns -> if (host == null || host == "resources.download.minecraft.net") {
                appString(R.string.cannot_resolve_address, server)
            } else appString(R.string.cannot_resolve_host_address, server)
            DownloadFailure.Timeout -> appString(R.string.connection_to_timed_out, server)
            DownloadFailure.Connection -> appString(R.string.cannot_connect_to, server)
            DownloadFailure.StorageFull -> appString(R.string.insufficient_storage)
            is DownloadFailure.Http -> appString(R.string.returned_http, server, failure.code)
            null -> detail?.take(160) ?: appString(R.string.file_verification_failed)
        }
    }
}
