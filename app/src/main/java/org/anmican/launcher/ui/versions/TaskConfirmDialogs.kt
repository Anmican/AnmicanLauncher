/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.SceneAlertDialog
import org.anmican.launcher.ui.tasks.TaskAction
import org.anmican.launcher.version.InstallTaskLog
import org.anmican.launcher.version.VanillaUpdate

internal fun installTaskActions(
    task: TaskSnapshot,
    launcherState: LauncherUiState,
    installation: VersionInstallUiState,
    installationVm: VersionInstallViewModel,
): List<TaskAction> = buildList {
    if (task.state is TaskState.Paused && installationVm.canContinueOnMetered(task.id)) {
        add(
            TaskAction(
                labelRes = R.string.continue_on_metered,
                showInList = true,
                onClick = { installationVm.continueOnMetered(task.id) },
            )
        )
    }
    val log = task.log as? InstallTaskLog
    val directory = log?.directory
    val canRepair = task.state is TaskState.Failed &&
        directory != null &&
        !launcherState.busy &&
        !installation.versionBusy &&
        !launcherState.scanningInstalled &&
        launcherState.installedVersions.any { it.directory == directory && it.minecraftVersion != null }
    if (canRepair) {
        add(
            TaskAction(
                labelRes = R.string.repair_instance,
                showInList = false,
                onClick = { installationVm.repair(log.instance, directory) },
            )
        )
    }
}

@Composable
internal fun VanillaUpdateConfirmation(
    update: VanillaUpdate,
    canConfirm: Boolean,
    onConfirm: () -> Unit,
    onSkip: () -> Unit,
) {
    SceneAlertDialog(
        onDismissRequest = onSkip,
        title = { Text(stringResource(R.string.update_vanilla_configuration)) },
        text = {
            Text(stringResource(R.string.vanilla_update_prompt, update.instanceId, update.summary.id.orEmpty()))
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = canConfirm) {
                Text(stringResource(R.string.update_and_repair))
            }
        },
        dismissButton = {
            TextButton(onClick = onSkip) {
                Text(stringResource(R.string.skip_for_now))
            }
        },
    )
}

@Composable
internal fun MeteredNetworkDownloadDialog(
    taskTitle: String,
    onWaitForWifi: () -> Unit,
    onContinueOnMetered: () -> Unit,
    onCancel: () -> Unit,
) {
    SceneAlertDialog(
        onDismissRequest = onWaitForWifi,
        title = { Text(stringResource(R.string.metered_network_title)) },
        text = { Text(stringResource(R.string.metered_network_download_prompt, taskTitle)) },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel_task)) }
                TextButton(onClick = onWaitForWifi) { Text(stringResource(R.string.wait_for_wifi)) }
                TextButton(onClick = onContinueOnMetered) { Text(stringResource(R.string.continue_on_metered)) }
            }
        },
    )
}
