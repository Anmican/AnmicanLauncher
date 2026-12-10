/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.EntryProviderScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.anmican.launcher.ui.Destination
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.LauncherViewModel
import org.anmican.launcher.ui.settings.InstanceSettingsPage
import org.anmican.launcher.ui.settings.SettingsRoute

internal sealed interface VersionRoute : Destination {
    override val primaryDestination get() = Overview

    @Serializable
    data object Overview : VersionRoute

    @Serializable
    data object Install : VersionRoute

    @Serializable
    data class Manage(val versionId: String) : VersionRoute

    @Serializable
    data class LaunchSettings(val versionId: String) : VersionRoute
}

internal val versionRouteSerializers = SerializersModule {
    polymorphic(Destination::class) {
        subclass(VersionRoute.Overview::class)
        subclass(VersionRoute.Install::class)
        subclass(VersionRoute.LaunchSettings::class)
        subclass(VersionRoute.Manage::class)
    }
}

internal fun EntryProviderScope<Destination>.versionEntries(
    launcherState: State<LauncherUiState>,
    vm: LauncherViewModel,
    installationVm: VersionInstallViewModel,
    storagePermission: State<Boolean>,
    onStoragePermission: () -> Unit,
    onOpenPage: (Destination) -> Unit,
    onDeleted: (VersionRoute.Manage) -> Unit,
    onOpenTasks: () -> Unit,
) {
    val state by launcherState
    val storageAccess by storagePermission

    entry<VersionRoute.Overview> {
        VersionsPage(
            state = state,
            vm = vm,
            onInstall = {
                installationVm.prepareInstallForm()
                onOpenPage(VersionRoute.Install)
            },
            onManage = { onOpenPage(VersionRoute.Manage(it)) },
        )
    }
    entry<VersionRoute.Install> {
        InstallVersionPage(
            state.versionDirectory,
            !state.scanningInstalled,
            storageAccess,
            onStoragePermission,
            vm = installationVm,
            onDownloadSettings = { onOpenPage(SettingsRoute.Downloads) },
            onOpenTasks = onOpenTasks,
        )
    }
    entry<VersionRoute.LaunchSettings> { route ->
        InstanceSettingsPage(route.versionId)
    }
    entry<VersionRoute.Manage> { route ->
        ManageVersionPage(
            state = state,
            vm = vm,
            versionId = route.versionId,
            installationVm = installationVm,
            onOpenTasks = onOpenTasks,
            onSettings = { onOpenPage(VersionRoute.LaunchSettings(it)) },
            onDeleted = { onDeleted(route) },
        )
    }
}
