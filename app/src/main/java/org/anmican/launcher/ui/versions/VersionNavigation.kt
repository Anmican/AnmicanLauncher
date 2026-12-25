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
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.EntryProviderScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.anmican.launcher.R
import org.anmican.launcher.ui.Destination
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.LauncherViewModel
import org.anmican.launcher.ui.settings.InstanceSettingsPage
import org.anmican.launcher.version.GameInstance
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
) {
    val state by launcherState

    entry<VersionRoute.Overview> {
        VersionsPage(
            state = state,
            vm = vm,
            installationVm = installationVm,
        )
    }
    entry<VersionRoute.Install> {
        InstallVersionPage(
            state.versionDirectory,
            !state.scanningInstalled,
            vm = installationVm,
        )
    }
    entry<VersionRoute.LaunchSettings> { route ->
        val instance = state.installedVersions.firstOrNull { it.id == route.versionId }
        key(instance) { InstanceSettingsPage(instance) }
    }
    entry<VersionRoute.Mods> { route ->
        InstanceModDestination(state, route.versionId) { instance, manager ->
            InstanceModsPage(instance, manager)
        }
    }
    entry<VersionRoute.ModDownloads> { route ->
        InstanceModDestination(state, route.versionId) { instance, manager ->
            ModDownloadsPage(manager, instance.id)
        }
    }
    entry<VersionRoute.ModDetail> { route ->
        InstanceModDestination(state, route.versionId) { instance, manager ->
            ModDetailPage(manager, instance.id, route.source)
        }
    }
    entry<VersionRoute.Manage> { route ->
        VersionsPage(
            state = state,
            vm = vm,
            installationVm = installationVm,
            initialSelectedId = route.versionId,
        )
    }
}

@Composable
private fun InstanceModDestination(
    state: LauncherUiState,
    versionId: String,
    content: @Composable (GameInstance, InstanceMods) -> Unit,
) {
    val instance = state.installedVersions.firstOrNull { it.id == versionId }
    if (instance == null) {
        ModPageHeader(
            stringResource(
                if (state.scanningInstalled) R.string.mod_loading_instance
                else R.string.mod_instance_unavailable
            )
        )
        return
    }
    val context = LocalContext.current.applicationContext
    val manager = remember(context, instance) { InstanceMods(context, instance) }
    key(instance) { content(instance, manager) }
}
