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
import org.anmican.launcher.tasks.TaskModal
import org.anmican.launcher.version.files.InstallPhase

sealed interface VersionInstallTaskState {
    data object Idle : VersionInstallTaskState
    data object LoadingVersions : VersionInstallTaskState
    data class Installing(
        val phase: InstallPhase? = null,
        val progress: DownloadProgress? = null,
        val pausedForMetered: Boolean = false,
        val pauseMessage: String? = null,
    ) : VersionInstallTaskState {
        val fraction: Float?
            get() = progress?.let {
                if (it.phase == DownloadPhase.Verifying) {
                    if (it.total > 0) it.done.toFloat() / it.total else null
                } else {
                    val total = it.bytesTotal
                    if (total != null && total > 0) it.bytesDone.toFloat() / total
                    else if (it.total > 0) it.done.toFloat() / it.total else null
                }
            }?.coerceIn(0f, 1f)

        val stage: String get() = phase?.label ?: appString(R.string.preparing_task)

        val detail: String?
            get() {
                val value = progress ?: return null
                if (value.phase == DownloadPhase.Verifying) {
                    return appString(R.string.verifying_files, value.done, value.total)
                }
                val bytes = value.bytesTotal?.let {
                    "${formatByteCount(value.bytesDone)} / ${formatByteCount(it)}"
                } ?: formatByteCount(value.bytesDone)
                val speed =
                    if (value.bytesPerSecond > 0) " · ${formatTransferRate(value.bytesPerSecond)}" else ""
                return appString(R.string.downloading_files, value.done, value.total, bytes, speed)
            }

        val description: String
            get() = if (pausedForMetered) {
                pauseMessage ?: appString(R.string.waiting_for_wifi_auto_resume)
            } else {
                detail?.let { "$stage · $it" } ?: stage
            }
    }

    data class Failed(val message: String) : VersionInstallTaskState
}

internal data class VersionInstallOperationState(
    val task: VersionInstallTaskState = VersionInstallTaskState.Idle,
    val lastOperationInstance: String? = null,
    val message: String? = null,
)

internal data class MeteredPauseStatus(
    val awaitingDecision: Boolean = false,
    val pausedForMetered: Boolean = false,
)

internal class InstallTaskModal(
    val log: InstallTaskLog,
    val runner: InstallTaskRunner,
) : TaskModal

internal class VanillaUpdateModal(
    val update: VanillaUpdate,
    val log: InstallTaskLog,
    val runner: InstallTaskRunner,
    val operations: InstanceOperations,
    val onConfirm: () -> Unit,
    val onSkip: () -> Unit,
) : TaskModal
