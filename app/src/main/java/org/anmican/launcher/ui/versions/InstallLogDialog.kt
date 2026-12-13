/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.anmican.launcher.Messages
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.version.VanillaUpdate

internal fun TaskSnapshot.installLog(): InstallTaskLog? = when (val content = details) {
    is InstallTaskLog -> content
    is VanillaUpdateTaskDetails -> content.log
    else -> null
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
        title = { Text(Messages.updateVanillaConfiguration) },
        text = {
            Text(Messages.vanillaUpdatePrompt(update.instanceId, update.summary.id))
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = canConfirm) { Text(Messages.updateAndRepair) } },
        dismissButton = { TextButton(onClick = onSkip) { Text(Messages.skipForNow) } },
    )
}

@Composable
internal fun InstallLogDialog(
    task: TaskSnapshot,
    log: InstallTaskLog,
    onCancel: () -> Unit,
    dismiss: () -> Unit,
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
                        Text(if (errors) Messages.fullLog else Messages.errorSummary)
                    }
                    if (task.cancellable) TextButton(onClick = onCancel) { Text(Messages.cancelTask) }
                    TextButton(onClick = dismiss) { Text(if (task.finished) Messages.close else Messages.runInBackground) }
                }
                when (val state = task.state) {
                    is TaskState.Running -> InstallProgress(task.stage, state.message, state.fraction)
                    is TaskState.Cancelling -> InstallProgress(Messages.canceling, state.message, state.fraction)
                    is TaskState.Finished -> if (!failed) Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    is TaskState.PendingConfirmation -> Unit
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
                                    Text(Messages.logEntryCount(reason, records.size, if (expanded == reason) Messages.collapse else Messages.expand))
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
                    Text(Messages.newestFirst, style = MaterialTheme.typography.labelMedium)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(lines) { LogLine(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstallProgress(stage: String?, message: String?, fraction: Float?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stage ?: Messages.preparingTask, style = MaterialTheme.typography.bodyMedium)
        fraction?.let { Text("${(it * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium) }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun LogLine(line: String) {
    SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall) }
}
