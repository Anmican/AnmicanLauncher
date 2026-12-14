/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.download.DownloadPhase
import org.anmican.launcher.download.DownloadProgress
import org.anmican.launcher.download.formatByteCount
import org.anmican.launcher.download.formatTransferRate
import org.anmican.launcher.version.files.InstallPhase
import org.anmican.launcher.version.loader.LoaderBuild
import org.anmican.launcher.version.loader.ModLoader
import org.anmican.launcher.version.metadata.VersionManifest

sealed interface VersionInstallTaskState {
    data object Idle : VersionInstallTaskState
    data object LoadingVersions : VersionInstallTaskState
    data class Installing(
        val phase: InstallPhase? = null,
        val progress: DownloadProgress? = null,
        val pausedForMetered: Boolean = false,
        val pauseMessage: String? = null,
    ) :
        VersionInstallTaskState {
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
                    "${formatByteCount(value.bytesDone)} / ${
                        formatByteCount(it)
                    }"
                }
                    ?: formatByteCount(value.bytesDone)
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

sealed interface LoaderCatalogue {
    data object Loading : LoaderCatalogue
    data class Available(val builds: List<LoaderBuild>) : LoaderCatalogue
    data class Failed(val message: String) : LoaderCatalogue
}

data class VersionInstallUiState(
    val versions: List<VersionManifest.VersionSummary> = emptyList(),
    val installTarget: VersionManifest.VersionSummary? = null,
    val loader: ModLoader? = null,
    val loaderCatalogue: LoaderCatalogue? = null,
    val loaderBuild: LoaderBuild? = null,
    val instanceName: String = "",
    val activeInstance: String? = null,
    val managingInstances: Set<String> = emptySet(),
    val lastOperationInstance: String? = null,
    val operationRevision: Long = 0,
    val settingsReady: Boolean = false,
    val task: VersionInstallTaskState = VersionInstallTaskState.Idle,
    val downloadMessage: String? = null,
    val log: List<String> = emptyList(),
) {
    internal fun isBusy(name: String) = activeInstance.equals(name, ignoreCase = true) ||
        managingInstances.any { it.equals(name, ignoreCase = true) }

    val busy: Boolean get() = !settingsReady || task is VersionInstallTaskState.Installing
    val versionBusy: Boolean get() = busy || task is VersionInstallTaskState.LoadingVersions
    val canInstall: Boolean get() = !versionBusy && installTarget != null && (loader == null || loaderBuild != null)
    internal fun defaultInstanceName(): String {
        val game = installTarget?.id.orEmpty()
        return if (loader != null) loaderBuild?.let { "$game-${loader.displayName}-${it.version}" }
            ?: game else game
    }
}
