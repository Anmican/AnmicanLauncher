/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version

import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadPhase
import org.anmican.launcher.download.DownloadProgress
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.download.formatTransferRate
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.version.files.InstallPhase

internal fun InstallPhase?.taskStage(): String =
    this?.label ?: appString(R.string.preparing_task)

internal fun DownloadProgress.taskFraction(): Float? =
    if (phase == DownloadPhase.Verifying) {
        if (total > 0) done.toFloat() / total else null
    } else {
        val totalBytes = bytesTotal
        if (totalBytes != null && totalBytes > 0) bytesDone.toFloat() / totalBytes
        else if (total > 0) done.toFloat() / total else null
    }?.coerceIn(0f, 1f)

internal fun DownloadProgress.taskDetail(): String {
    if (phase == DownloadPhase.Verifying) {
        return appString(R.string.verifying_files, done, total)
    }
    val bytes = bytesTotal?.let {
        "${formatByteCount(bytesDone)} / ${formatByteCount(it)}"
    } ?: formatByteCount(bytesDone)
    val speed = if (bytesPerSecond > 0) " · ${formatTransferRate(bytesPerSecond)}" else ""
    return appString(R.string.downloading_files, done, total, bytes, speed)
}

internal data class MeteredPauseStatus(
    val awaitingDecision: Boolean = false,
    val pausedForMetered: Boolean = false,
)

internal data class MeteredDownloadPrompt(
    val taskId: TaskId,
    val taskTitle: String,
)
