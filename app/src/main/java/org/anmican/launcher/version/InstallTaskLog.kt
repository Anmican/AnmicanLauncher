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
        val reason = reason(message, null)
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
            { reason(it.error ?: result.error ?: appString(R.string.file_verification_failed), it.item.url) },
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

    private fun reason(message: String, url: String?): String {
        val host =
            Regex("""(?i)unable to resolve host ["']?([\w.-]+)""").find(message)?.groupValues?.get(1)
                ?: runCatching {
                    URI(
                        url ?: Regex("""https?://[^\s]+""").find(message)?.value.orEmpty()
                    ).host
                }.getOrNull()
        val server = when (host) {
            "resources.download.minecraft.net" -> appString(R.string.minecraft_asset_server)
            null -> appString(R.string.server)
            else -> host
        }
        val http = Regex("""(?i)HTTP[ :]+([45]\d\d)""").find(message)?.groupValues?.get(1)
        return when {
            message.contains("resolve host", true) || message.contains(
                "UnknownHost",
                true
            ) -> if (server.endsWith(appString(R.string.server))) appString(R.string.cannot_resolve_address, server) else appString(R.string.cannot_resolve_host_address, server)

            message.contains("timed out", true) || message.contains(
                "timeout",
                true
            ) -> appString(R.string.connection_to_timed_out, server)

            message.contains("failed to connect", true) -> appString(R.string.cannot_connect_to, server)
            http != null -> appString(R.string.returned_http, server, http)
            message.contains("No space left", true) -> appString(R.string.insufficient_storage)
            else -> message.substringAfterLast("，").take(160)
        }
    }
}
