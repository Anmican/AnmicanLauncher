/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings


import androidx.compose.runtime.State
import androidx.navigation3.runtime.EntryProviderScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.anmican.launcher.ui.Destination
import org.anmican.launcher.ui.LauncherViewModel

internal sealed interface SettingsRoute : Destination {
    override val primaryDestination get() = Overview

    @Serializable
    data object Overview : SettingsRoute

    @Serializable
    data object Java : SettingsRoute

    @Serializable
    data object Vulkan : SettingsRoute

    @Serializable
    data object Natives : SettingsRoute

    @Serializable
    data object GameDefaults : SettingsRoute

    @Serializable
    data object Downloads : SettingsRoute

    @Serializable
    data object Controls : SettingsRoute
}

internal val settingsRouteSerializers = SerializersModule {
    polymorphic(Destination::class) {
        subclass(SettingsRoute.Overview::class)
        subclass(SettingsRoute.Java::class)
        subclass(SettingsRoute.Vulkan::class)
        subclass(SettingsRoute.Natives::class)
        subclass(SettingsRoute.GameDefaults::class)
        subclass(SettingsRoute.Downloads::class)
        subclass(SettingsRoute.Controls::class)
    }
}

internal fun EntryProviderScope<Destination>.settingsEntries(
    vm: LauncherViewModel,
    storagePermission: State<Boolean>,
    onStoragePermission: () -> Unit,
    onCalibrateGamePadding: () -> Unit,
) {
    entry<SettingsRoute.Overview> {
        SettingsPage(
            SettingsCategory.Game,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
    entry<SettingsRoute.Java> {
        SettingsPage(
            SettingsCategory.Java,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
    entry<SettingsRoute.Vulkan> {
        SettingsPage(
            SettingsCategory.Vulkan,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
    entry<SettingsRoute.Natives> {
        SettingsPage(
            SettingsCategory.Natives,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
    entry<SettingsRoute.GameDefaults> {
        SettingsPage(
            SettingsCategory.Game,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
    entry<SettingsRoute.Downloads> {
        SettingsPage(
            SettingsCategory.Settings,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
    entry<SettingsRoute.Controls> {
        SettingsPage(
            SettingsCategory.Controls,
            vm,
            storagePermission.value,
            onStoragePermission,
            onCalibrateGamePadding
        )
    }
}
