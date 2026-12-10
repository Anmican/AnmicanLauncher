/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

enum class DownloadState { Created, Running, Paused, Cancelling, Completed, Cancelled }
enum class DownloadPhase { Verifying, Downloading }

data class DownloadProgress(
    val state: DownloadState = DownloadState.Created,
    val phase: DownloadPhase = DownloadPhase.Verifying,
    val done: Int = 0,
    val total: Int = 0,
    val reused: Int = 0,
    val bytesDone: Long = 0,
    val bytesTotal: Long? = null,
    val networkBytes: Long = 0,
    val bytesPerSecond: Long = 0,
)

fun formatByteCount(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

fun formatTransferRate(bytesPerSecond: Long): String = formatByteCount(bytesPerSecond) + "/s"
