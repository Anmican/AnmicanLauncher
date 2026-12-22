/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.home.homeRouteSerializers
import org.anmican.launcher.ui.settings.settingsRouteSerializers
import org.anmican.launcher.ui.versions.VersionRoute
import org.anmican.launcher.ui.versions.versionRouteSerializers

internal interface Destination : NavKey {
    val primaryDestination: Destination
    val secondary get() = this != primaryDestination
}

internal val launcherRouteSerializers = SerializersModule {
    include(homeRouteSerializers)
    include(versionRouteSerializers)
    include(settingsRouteSerializers)
}

private val launcherBackStackConfiguration = SavedStateConfiguration {
    serializersModule = launcherRouteSerializers
}

@Composable
internal fun rememberLauncherBackStack(): NavBackStack<Destination> =
    rememberSerializable(
        serializer = serializer(),
        configuration = launcherBackStackConfiguration
    ) {
        NavBackStack(HomeRoute.Overview)
    }

internal fun NavBackStack<Destination>.openPage(destination: Destination) {
    if (last() != destination) add(destination)
}

internal fun NavBackStack<Destination>.selectPrimaryPage(page: LauncherPages) {
    val destination = page.destination
    Snapshot.withMutableSnapshot {
        val existing = indexOfLast { it == destination }
        when {
            existing < 0 -> add(destination)
            // Opening a different section from a detail page must preserve the caller,
            // even when the user visited that section earlier.
            existing > 0 && last().secondary && last().primaryDestination != destination -> {
                removeAt(existing)
                add(destination)
            }
            else -> while (lastIndex > existing) removeAt(lastIndex)
        }
    }
}

internal fun NavBackStack<Destination>.back() {
    if (size > 1) removeAt(lastIndex)
}

internal val LocalNavigator = staticCompositionLocalOf<LauncherNavigator> {
    error("Launcher navigation is unavailable outside LauncherApp")
}

internal class LauncherNavigator(
    private val stack: NavBackStack<Destination>,
    private val tasksVisible: MutableState<Boolean>,
    private val prepareInstall: () -> Unit,
) {
    val showTasks get() = tasksVisible.value
    val canGoBack get() = stack.size > 1

    fun open(destination: Destination) {
        if (destination == VersionRoute.Install && stack.last() != destination) prepareInstall()
        stack.openPage(destination)
    }

    fun selectPrimaryPage(page: LauncherPages) = stack.selectPrimaryPage(page)

    fun openTasks() { tasksVisible.value = true }
    fun closeTasks() { tasksVisible.value = false }

    fun back() {
        if (showTasks) closeTasks() else stack.back()
    }

    // Deletion can finish after the user has navigated elsewhere.
    fun popIfCurrent(destination: Destination) {
        if (stack.last() == destination) stack.back()
    }
}
