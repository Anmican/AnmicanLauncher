/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import org.anmican.launcher.version.InstanceLock
import org.anmican.launcher.version.VersionInstallTaskState
import org.anmican.launcher.version.activeLock
import org.anmican.launcher.version.isBusy
import org.anmican.launcher.version.loader.LoaderBuild
import org.anmican.launcher.version.loader.ModLoaderProvider
import org.anmican.launcher.version.metadata.VersionManifest

internal enum class VersionChannel(val type: String) {
    RELEASE("release"), SNAPSHOT("snapshot");

    fun versionsIn(versions: List<VersionManifest.VersionSummary>) = versions.filter { it.type == type }

    companion object {
        fun preferred(versions: List<VersionManifest.VersionSummary>, previousId: String?) =
            versions.firstOrNull { previousId != null && it.id == previousId }
                ?: versions.firstOrNull { it.type == RELEASE.type }
                ?: versions.firstOrNull { it.type == SNAPSHOT.type }
    }
}

sealed interface LoaderCatalogue {
    data object Loading : LoaderCatalogue
    data class Available(val builds: List<LoaderBuild>) : LoaderCatalogue
    data class Failed(val message: String) : LoaderCatalogue
}

data class VersionInstallUiState(
    val versions: List<VersionManifest.VersionSummary> = emptyList(),
    val installTarget: VersionManifest.VersionSummary? = null,
    val loader: ModLoaderProvider? = null,
    val loaderCatalogue: LoaderCatalogue? = null,
    val loaderBuild: LoaderBuild? = null,
    val instanceName: String = "",
    val busyInstances: Map<String, InstanceLock> = emptyMap(),
    val lastOperationInstance: String? = null,
    val settingsReady: Boolean = false,
    val task: VersionInstallTaskState = VersionInstallTaskState.Idle,
    val downloadMessage: String? = null,
    val log: List<String> = emptyList(),
) {
    internal fun activeLock(name: String): InstanceLock? = busyInstances.activeLock(name)

    internal fun isBusy(name: String): Boolean = busyInstances.isBusy(name)

    val busy: Boolean get() = !settingsReady || task is VersionInstallTaskState.Installing
    val versionBusy: Boolean get() = busy || task is VersionInstallTaskState.LoadingVersions
    val canInstall: Boolean get() = !versionBusy && installTarget != null && (loader == null || loaderBuild != null)

    internal fun defaultInstanceName(): String {
        val game = installTarget?.id.orEmpty()
        val mod = loader?.displayName ?: return game
        val build = loaderBuild?.version ?: return game
        return "$game $mod $build"
    }
}
