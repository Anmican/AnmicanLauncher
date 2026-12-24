/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import org.anmican.launcher.tasks.TaskId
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
    private val focusedTaskId: MutableState<Long?> = mutableStateOf(null),
    private val taskDismissPop: MutableState<Boolean> = mutableStateOf(false),
    private val prepareInstall: () -> Unit,
) {
    val showTasks get() = tasksVisible.value
    val selectedTaskId: TaskId? get() = focusedTaskId.value?.let(::TaskId)
    val canGoBack get() = stack.size > 1
    val isTaskDismissPop get() = taskDismissPop.value

    fun clearTaskDismissPop() {
        taskDismissPop.value = false
    }

    fun open(destination: Destination) {
        taskDismissPop.value = false
        if (destination == VersionRoute.Install && stack.last() != destination) prepareInstall()
        stack.openPage(destination)
    }

    fun selectPrimaryPage(page: LauncherPages) {
        taskDismissPop.value = false
        stack.selectPrimaryPage(page)
    }

    fun openTasks(taskId: TaskId? = null) {
        focusedTaskId.value = taskId?.value
        tasksVisible.value = true
    }

    fun selectTask(taskId: TaskId?) {
        focusedTaskId.value = taskId?.value
    }

    fun closeTasks() {
        tasksVisible.value = false
        focusedTaskId.value = null
    }

    fun back() {
        if (showTasks) {
            if (focusedTaskId.value != null) {
                focusedTaskId.value = null
            } else {
                closeTasks()
            }
        } else {
            taskDismissPop.value = false
            stack.back()
        }
    }

    fun dismissForTask() {
        if (stack.size > 1) {
            Snapshot.withMutableSnapshot {
                taskDismissPop.value = true
                stack.back()
            }
        }
    }

    // Deletion can finish after the user has navigated elsewhere.
    fun popIfCurrent(destination: Destination) {
        if (stack.last() == destination) {
            taskDismissPop.value = false
            stack.back()
        }
    }
}
