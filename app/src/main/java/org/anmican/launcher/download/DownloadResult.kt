/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

enum class DownloadItemStatus { Verified, Missing, Invalid, Unverifiable, Reused, Downloaded, Failed, Cancelled }

sealed interface DownloadFailure {
    data object Dns : DownloadFailure
    data object Timeout : DownloadFailure
    data object Connection : DownloadFailure
    data object StorageFull : DownloadFailure
    data class Http(val code: Int) : DownloadFailure
}

internal class HttpStatusException(val code: Int) : java.io.IOException("HTTP $code")

internal fun Throwable.downloadFailure(): DownloadFailure? =
    generateSequence(this) { it.cause }.firstNotNullOfOrNull {
        when (it) {
            is java.net.UnknownHostException -> DownloadFailure.Dns
            is java.net.SocketTimeoutException -> DownloadFailure.Timeout
            is java.net.ConnectException -> DownloadFailure.Connection
            is HttpStatusException -> DownloadFailure.Http(it.code)
            is android.system.ErrnoException -> if (it.errno == android.system.OsConstants.ENOSPC) DownloadFailure.StorageFull else null
            else -> null
        }
    }

data class DownloadItemResult(
    val item: DownloadItem,
    val status: DownloadItemStatus,
    val bytes: Long = 0,
    val error: String? = null,
    val failure: DownloadFailure? = null,
)

data class DownloadResult(
    val items: List<DownloadItemResult>,
    val cancelled: Boolean,
    val networkBytes: Long,
    val transferElapsedMs: Long,
    val error: String? = null,
) {
    val ok: Boolean
        get() = !cancelled && error == null && items.all {
            when (it.status) {
                DownloadItemStatus.Verified, DownloadItemStatus.Reused, DownloadItemStatus.Downloaded -> true
                else -> false
            }
        }
    val reusedCount: Int get() = items.count { it.status == DownloadItemStatus.Reused }
    val downloadedCount: Int get() = items.count { it.status == DownloadItemStatus.Downloaded }
    val averageBytesPerSecond: Long
        get() = if (transferElapsedMs > 0) networkBytes * 1000 / transferElapsedMs else 0
}
