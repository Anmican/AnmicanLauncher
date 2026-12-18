/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import org.anmican.launcher.ui.SceneAlertDialog as AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.anmican.launcher.ui.SceneDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.version.InstallTaskLog
import org.anmican.launcher.version.InstallTaskModal
import org.anmican.launcher.version.InstallTaskRunner
import org.anmican.launcher.version.MeteredPauseStatus
import org.anmican.launcher.version.VanillaUpdate
import org.anmican.launcher.version.VanillaUpdateModal
import org.anmican.launcher.version.VanillaUpdateTaskDetails
import org.anmican.launcher.version.isBusy

internal fun TaskSnapshot.installLog(): InstallTaskLog? = when (val content = details) {
    is InstallTaskLog -> content
    is VanillaUpdateTaskDetails -> content.log
    else -> null
}

@Composable
internal fun InstallTaskModalDialog(
    task: TaskSnapshot,
    modal: InstallTaskModal,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) = InstallOrMeteredDialog(
    task = task,
    log = modal.log,
    runner = modal.runner,
    onCancel = onCancel,
    onDismiss = onDismiss,
)

@Composable
internal fun VanillaUpdateModalDialog(
    task: TaskSnapshot,
    modal: VanillaUpdateModal,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (task.state is TaskState.PendingConfirmation) {
        val locks by modal.operations.locks.collectAsState()
        VanillaUpdateConfirmation(
            update = modal.update,
            canConfirm = !locks.isBusy(modal.update.instanceId),
            onConfirm = modal.onConfirm,
            onSkip = modal.onSkip,
            onMinimize = onDismiss,
        )
    } else {
        InstallOrMeteredDialog(
            task = task,
            log = modal.log,
            runner = modal.runner,
            onCancel = onCancel,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun InstallOrMeteredDialog(
    task: TaskSnapshot,
    log: InstallTaskLog,
    runner: InstallTaskRunner,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pauseFlow = remember(runner, task.id) { runner.meteredPauseStatus(task.id) }
    val pauseStatus = pauseFlow?.collectAsState()?.value ?: MeteredPauseStatus()
    if (pauseStatus.awaitingDecision && task.state is TaskState.Paused) {
        MeteredNetworkDownloadDialog(
            taskTitle = task.title,
            onWaitForWifi = { runner.waitForWifi(task.id) },
            onContinueOnMetered = { runner.continueOnMetered(task.id) },
            onCancel = onCancel,
        )
    } else {
        InstallLogDialog(
            task = task,
            log = log,
            onCancel = onCancel,
            dismiss = onDismiss,
            pausedForMetered = task.state is TaskState.Paused && pauseStatus.pausedForMetered,
            onContinueOnMetered = if (pauseFlow != null) {
                { runner.continueOnMetered(task.id) }
            } else null,
        )
    }
}

@Composable
internal fun VanillaUpdateConfirmation(
    update: VanillaUpdate,
    canConfirm: Boolean,
    onConfirm: () -> Unit,
    onSkip: () -> Unit,
    onMinimize: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onMinimize,
        title = { Text(stringResource(R.string.update_vanilla_configuration)) },
        text = {
            Text(stringResource(R.string.vanilla_update_prompt, update.instanceId, update.summary.id.orEmpty()))
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = canConfirm) { Text(stringResource(R.string.update_and_repair)) } },
        dismissButton = { TextButton(onClick = onSkip) { Text(stringResource(R.string.skip_for_now)) } },
    )
}

@Composable
internal fun MeteredNetworkDownloadDialog(
    taskTitle: String,
    onWaitForWifi: () -> Unit,
    onContinueOnMetered: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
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

@Composable
internal fun InstallLogDialog(
    task: TaskSnapshot,
    log: InstallTaskLog,
    onCancel: () -> Unit,
    dismiss: () -> Unit,
    pausedForMetered: Boolean = false,
    onContinueOnMetered: (() -> Unit)? = null,
) {
    val failed = task.state is TaskState.Failed
    var errors by remember(task.id, failed) { mutableStateOf(failed) }
    var expanded by remember(task.id) { mutableStateOf<String?>(null) }
    Dialog(dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(.92f)
                .fillMaxHeight(.94f),
            shape = MaterialTheme.shapes.large
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        task.title,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    if (failed) TextButton(onClick = { errors = !errors }) {
                        Text(if (errors) stringResource(R.string.full_log) else stringResource(R.string.error_summary))
                    }
                    if (task.cancellable) TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel_task)) }
                    TextButton(onClick = dismiss) { Text(if (task.finished) stringResource(R.string.close) else stringResource(R.string.run_in_background)) }
                }
                when (val state = task.state) {
                    is TaskState.Running -> InstallProgress(task.stage, state.message, state.fraction)
                    is TaskState.Paused -> InstallProgress(stringResource(R.string.paused), state.message, state.fraction, paused = true)
                    is TaskState.Cancelling -> InstallProgress(stringResource(R.string.canceling), state.message, state.fraction)
                    is TaskState.Finished -> if (!failed) Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    is TaskState.PendingConfirmation -> Unit
                }
                if (pausedForMetered && onContinueOnMetered != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onContinueOnMetered) { Text(stringResource(R.string.continue_on_metered)) }
                    }
                }
                if (errors) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            Text(
                                "${task.stage.orEmpty()} · ${(task.state as TaskState.Failed).message}",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        log.failures.forEach { (reason, records) ->
                            item {
                                TextButton(onClick = {
                                    expanded = if (expanded == reason) null else reason
                                }) {
                                    Text(stringResource(R.string.log_entry_count, reason, records.size, if (expanded == reason) stringResource(R.string.collapse) else stringResource(R.string.expand)))
                                }
                            }
                            if (expanded == reason) items(records) { LogLine(it) }
                        }
                    }
                } else {
                    val lines by produceState<List<String>>(emptyList(), log, task.finished) {
                        do {
                            value = withContext(Dispatchers.Default) { log.lines().asReversed() }
                            if (!task.finished) delay(1500)
                        } while (!task.finished)
                    }
                    Text(stringResource(R.string.newest_first), style = MaterialTheme.typography.labelMedium)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(lines) { LogLine(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstallProgress(
    stage: String?,
    message: String?,
    fraction: Float?,
    paused: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stage ?: stringResource(R.string.preparing_task), style = MaterialTheme.typography.bodyMedium)
        fraction?.let { Text("${(it * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium) }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (fraction != null) {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    } else if (!paused) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun LogLine(line: String) {
    SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall) }
}
