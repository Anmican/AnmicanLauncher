/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.runtime.State
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.mods.InstanceMods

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

    @Serializable
    data class Mods(val versionId: String) : VersionRoute

    @Serializable
    data class ModDownloads(val versionId: String) : VersionRoute

    @Serializable
    data class ModDetail(val versionId: String, val source: ModDetailSource) : VersionRoute
}

@Serializable
internal sealed interface ModDetailSource {
    @Serializable
    data class Local(val filename: String) : ModDetailSource

    @Serializable
    data class Online(val projectId: String) : ModDetailSource
}

internal val versionRouteSerializers = SerializersModule {
    polymorphic(Destination::class) {
        subclass(VersionRoute.Overview::class)
        subclass(VersionRoute.Install::class)
        subclass(VersionRoute.LaunchSettings::class)
        subclass(VersionRoute.Manage::class)
        subclass(VersionRoute.Mods::class)
        subclass(VersionRoute.ModDownloads::class)
        subclass(VersionRoute.ModDetail::class)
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
    entry<VersionRoute.Mods> { route ->
        InstanceModDestination(state, route.versionId) { instance, manager ->
            InstanceModsPage(
                instance, manager,
                onDownload = { onOpenPage(VersionRoute.ModDownloads(route.versionId)) },
                onOpenMod = { mod ->
                    onOpenPage(VersionRoute.ModDetail(route.versionId, ModDetailSource.Local(mod.filename)))
                },
            )
        }
    }
    entry<VersionRoute.ModDownloads> { route ->
        InstanceModDestination(state, route.versionId) { _, manager ->
            ModDownloadsPage(manager) { projectId ->
                onOpenPage(VersionRoute.ModDetail(route.versionId, ModDetailSource.Online(projectId)))
            }
        }
    }
    entry<VersionRoute.ModDetail> { route ->
        InstanceModDestination(state, route.versionId) { _, manager ->
            ModDetailPage(manager, route.source) { projectId ->
                onOpenPage(VersionRoute.ModDetail(route.versionId, ModDetailSource.Online(projectId)))
            }
        }
    }
    entry<VersionRoute.Manage> { route ->
        ManageVersionPage(
            state = state,
            vm = vm,
            versionId = route.versionId,
            installationVm = installationVm,
            onOpenTasks = onOpenTasks,
            onSettings = { onOpenPage(VersionRoute.LaunchSettings(it)) },
            onMods = { onOpenPage(VersionRoute.Mods(it)) },
            onDeleted = { onDeleted(route) },
        )
    }
}

@Composable
private fun InstanceModDestination(
    state: LauncherUiState,
    versionId: String,
    content: @Composable (InstalledInstance, InstanceMods) -> Unit,
) {
    val instance = state.installedVersions.firstOrNull { it.id == versionId }
    if (instance == null) {
        ModPageHeader(if (state.scanningInstalled) "正在读取实例…" else "实例不可用")
        return
    }
    val context = LocalContext.current.applicationContext
    val manager = remember(context, instance) { InstanceMods(context, instance) }
    key(instance.directory.toString()) { content(instance, manager) }
}
