/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui

import org.anmican.launcher.R
import org.anmican.launcher.account.AccountManager
import org.anmican.launcher.appString
import org.anmican.launcher.components.common.operation.ComponentReadiness
import org.anmican.launcher.game.LauncherRunState
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.home.HomeRoute
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.version.InstanceLock
import org.anmican.launcher.version.activeLock
import org.anmican.launcher.version.metadata.MinecraftVersion
import org.anmican.launcher.version.metadata.NativeRequirements

internal data class InstanceLaunchRequirements(
    val instanceId: String,
    val minJavaMajor: Int,
    val minecraftVersion: MinecraftVersion?,
    val nativeRequirements: NativeRequirements,
    val preferredJreId: String? = null,
    val preferredVulkanId: String? = null,
)

internal sealed interface InstanceRequirementsState {
    data object None : InstanceRequirementsState
    data class Loading(val instanceId: String) : InstanceRequirementsState
    data class Ready(val requirements: InstanceLaunchRequirements) : InstanceRequirementsState
    data class Failed(val instanceId: String, val message: String) : InstanceRequirementsState
}

internal sealed interface LaunchFixAction {
    data class Navigate(val destination: Destination) : LaunchFixAction
    data object GrantStorage : LaunchFixAction
    data object SelectVersion : LaunchFixAction
    data object OpenTasks : LaunchFixAction
}

internal sealed interface LaunchCheckStatus {
    val summary: String
    val detail: String? get() = null

    data class Ready(override val summary: String) : LaunchCheckStatus
    data class Busy(override val summary: String, override val detail: String? = null) : LaunchCheckStatus
    data class Blocked(
        override val summary: String,
        override val detail: String? = null,
        val isError: Boolean = false,
    ) : LaunchCheckStatus
}

internal data class LaunchCheckItem(
    val title: String,
    val status: LaunchCheckStatus,
    val action: LaunchFixAction? = null,
    val actionLabel: String? = null,
) {
    val ready: Boolean get() = status is LaunchCheckStatus.Ready
}

internal data class LaunchGateState(
    val targetInstanceId: String? = null,
    val items: List<LaunchCheckItem> = emptyList(),
) {
    val blockers: List<LaunchCheckItem> get() = items.filterNot { it.ready }
    val orderedItems: List<LaunchCheckItem> get() = blockers + items.filter { it.ready }
    val canLaunch: Boolean get() = targetInstanceId != null && blockers.isEmpty()
    val primaryBlocker: LaunchCheckItem? get() = blockers.firstOrNull()
}

internal fun evaluateLaunchGate(
    ui: LauncherUiState,
    storageAccess: Boolean,
    instanceLocks: Map<String, InstanceLock>,
    tasks: List<TaskSnapshot>,
    hasAccountCatalog: Boolean,
    accountName: String?,
    accountOperation: AccountManager.Operation,
    java: ComponentReadiness,
    vulkan: ComponentReadiness,
    natives: ComponentReadiness,
    javaDestination: Destination = SettingsRoute.Java,
    vulkanDestination: Destination = SettingsRoute.Vulkan,
    javaFixLabel: String = appString(R.string.set_up_java),
    vulkanFixLabel: String = appString(R.string.check_driver),
    requirementsMatchSelection: Boolean = true,
): LaunchGateState {
    val items = mutableListOf<LaunchCheckItem>()

    when (val run = ui.runState) {
        is LauncherRunState.Preparing -> items += LaunchCheckItem(
            title = appString(R.string.launch_check_launcher),
            status = LaunchCheckStatus.Busy(appString(R.string.launching), appString(run.progressRes)),
        )

        is LauncherRunState.Running -> items += LaunchCheckItem(
            title = appString(R.string.launch_check_launcher),
            status = LaunchCheckStatus.Busy(appString(R.string.game_running)),
        )

        LauncherRunState.Idle,
        is LauncherRunState.LaunchFailed,
        is LauncherRunState.ExitedAbnormally,
        -> Unit
    }

    if (!ui.settingsReady) {
        items += LaunchCheckItem(
            title = appString(R.string.launch_check_launcher),
            status = LaunchCheckStatus.Busy(appString(R.string.blocker_settings_loading)),
        )
    }

    if (!storageAccess) {
        items += LaunchCheckItem(
            title = appString(R.string.launch_check_storage),
            status = LaunchCheckStatus.Blocked(
                summary = appString(R.string.grant_folder_access),
                detail = appString(R.string.file_access_required),
            ),
            action = LaunchFixAction.GrantStorage,
            actionLabel = appString(R.string.grant_folder_access),
        )
    }

    val targetId = ui.launchVersionId
    when {
        ui.scanningInstalled -> items += LaunchCheckItem(
            title = appString(R.string.launch_check_instance),
            status = LaunchCheckStatus.Busy(appString(R.string.scanning_versions)),
        )

        targetId != null && !requirementsMatchSelection -> items += LaunchCheckItem(
            title = appString(R.string.launch_check_instance),
            status = LaunchCheckStatus.Busy(appString(R.string.checking_environment)),
        )

        targetId == null -> if (ui.settingsReady && storageAccess) {
            items += LaunchCheckItem(
                title = appString(R.string.launch_check_instance),
                status = LaunchCheckStatus.Blocked(appString(R.string.select_version)),
                action = LaunchFixAction.SelectVersion,
                actionLabel = appString(R.string.select_version),
            )
        }

        else -> {
            val lock = instanceLocks.activeLock(targetId)
            items += if (lock != null) {
                val task = lock.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
                val detail = when (val taskState = task?.state) {
                    is TaskState.Paused -> taskState.message
                    is TaskState.Running -> taskState.message ?: task.stage
                    is TaskState.Cancelling -> taskState.message ?: task.stage
                    else -> null
                }?.takeIf { it.isNotBlank() }
                LaunchCheckItem(
                    title = appString(R.string.launch_check_instance),
                    status = LaunchCheckStatus.Busy(appString(lock.labelRes), detail = detail),
                    action = if (lock.taskId != null) LaunchFixAction.OpenTasks else null,
                    actionLabel = if (lock.taskId != null) appString(R.string.blocker_open_tasks) else null,
                )
            } else {
                LaunchCheckItem(
                    title = appString(R.string.launch_check_instance),
                    status = LaunchCheckStatus.Ready(targetId),
                    action = LaunchFixAction.SelectVersion,
                    actionLabel = appString(R.string.select_version),
                )
            }
        }
    }

    items += when {
        !hasAccountCatalog -> LaunchCheckItem(
            title = appString(R.string.accounts),
            status = LaunchCheckStatus.Busy(appString(R.string.loading_accounts)),
        )

        accountOperation != AccountManager.Operation.Idle -> LaunchCheckItem(
            title = appString(R.string.accounts),
            status = LaunchCheckStatus.Busy(appString(R.string.updating_account)),
        )

        accountName == null -> LaunchCheckItem(
            title = appString(R.string.accounts),
            status = LaunchCheckStatus.Blocked(appString(R.string.select_account)),
            action = LaunchFixAction.Navigate(HomeRoute.Accounts),
            actionLabel = appString(R.string.select_account),
        )

        else -> LaunchCheckItem(
            title = appString(R.string.accounts),
            status = LaunchCheckStatus.Ready(accountName),
            action = LaunchFixAction.Navigate(HomeRoute.Accounts),
        )
    }

    items += java.toCheckItem(
        title = appString(R.string.java_runtime),
        destination = javaDestination,
        fixLabel = javaFixLabel,
    )
    items += vulkan.toCheckItem(
        title = appString(R.string.vulkan_drivers),
        destination = vulkanDestination,
        fixLabel = vulkanFixLabel,
    )
    items += natives.toCheckItem(
        title = appString(R.string.native_libraries),
        destination = SettingsRoute.Natives,
        fixLabel = appString(R.string.manage_libraries),
    )

    return LaunchGateState(
        targetInstanceId = targetId.takeIf { requirementsMatchSelection },
        items = items,
    )
}

private fun ComponentReadiness.toCheckItem(
    title: String,
    destination: Destination,
    fixLabel: String,
): LaunchCheckItem = when (this) {
    is ComponentReadiness.Ready -> LaunchCheckItem(
        title = title,
        status = LaunchCheckStatus.Ready(summary),
        action = LaunchFixAction.Navigate(destination),
    )

    is ComponentReadiness.Busy -> LaunchCheckItem(
        title = title,
        status = LaunchCheckStatus.Busy(summary, detail),
        action = LaunchFixAction.Navigate(destination),
        actionLabel = appString(R.string.manage),
    )

    is ComponentReadiness.Unavailable -> LaunchCheckItem(
        title = title,
        status = LaunchCheckStatus.Blocked(summary, detail, isError = isError),
        action = LaunchFixAction.Navigate(destination),
        actionLabel = if (isError) appString(R.string.manage) else fixLabel,
    )
}
