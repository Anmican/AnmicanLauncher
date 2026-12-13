/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.anmican.launcher.Messages
import org.anmican.launcher.download.DownloadItemStatus
import org.anmican.launcher.download.DownloadResult
import org.anmican.launcher.tasks.TaskDetails

/** Owned by one task snapshot. Clearing/evicting the task releases its history. */
internal class InstallTaskLog(val instance: String) : TaskDetails {
    @Volatile
    var directory: Path? = null

    @Volatile
    var failures: Map<String, List<String>> = emptyMap()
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
    }

    fun lines(): List<String> {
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
        failures = mapOf(reason to listOf(message))
        return reason
    }

    fun failure(result: DownloadResult): String {
        val failed = result.items.filter {
            it.status != DownloadItemStatus.Downloaded && it.status != DownloadItemStatus.Reused &&
                    it.status != DownloadItemStatus.Verified
        }
        if (failed.isEmpty()) return failure(result.error ?: Messages.filePreparationIncomplete)
        failures = failed.groupBy(
            { reason(it.error ?: result.error ?: Messages.fileVerificationFailed, it.item.url) },
            { "${it.item.destination}\n${it.error ?: it.item.url}" },
        ).entries.sortedByDescending { it.value.size }.associate { it.toPair() }
        result.error?.let(::append)
        val more = if (failures.size > 1) Messages.acrossErrorTypes(failures.size) else ""
        return Messages.fileSummary(result.items.size - failed.size, failed.size, failures.keys.first(), more)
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
            "resources.download.minecraft.net" -> Messages.minecraftAssetServer
            null -> Messages.server
            else -> host
        }
        val http = Regex("""(?i)HTTP[ :]+([45]\d\d)""").find(message)?.groupValues?.get(1)
        return when {
            message.contains("resolve host", true) || message.contains(
                "UnknownHost",
                true
            ) -> if (server.endsWith(Messages.server)) Messages.cannotResolveAddress(server) else Messages.cannotResolveHostAddress(server)

            message.contains("timed out", true) || message.contains(
                "timeout",
                true
            ) -> Messages.connectionToTimedOut(server)

            message.contains("failed to connect", true) -> Messages.cannotConnectTo(server)
            http != null -> Messages.returnedHttp(server, http)
            message.contains("No space left", true) -> Messages.insufficientStorage
            else -> message.substringAfterLast("，").take(160)
        }
    }
}
