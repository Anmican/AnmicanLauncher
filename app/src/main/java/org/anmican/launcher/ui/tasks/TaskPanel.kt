/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.theme.success

@Composable
internal fun TaskPanel(
    tasks: List<TaskSnapshot>,
    onCancel: (TaskId) -> Unit,
    onClearFinished: (Set<TaskId>) -> Unit,
    onOpenModal: (TaskId) -> Unit,
    actions: @Composable (TaskSnapshot) -> Unit = {},
) {
    val (finished, active) = tasks.partition { it.finished }
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.background_tasks),
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (finished.isNotEmpty()) {
                TextButton(onClick = { onClearFinished(finished.map { it.id }.toSet()) }) {
                    Text(stringResource(R.string.clear_finished))
                }
            }
        }
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (tasks.isEmpty()) {
                item { Text(stringResource(R.string.no_background_tasks), style = MaterialTheme.typography.bodyMedium) }
            }
            if (active.isNotEmpty()) {
                item { Text(stringResource(R.string.running), style = MaterialTheme.typography.labelLarge) }
                items(active, key = { it.id.value }) { TaskCard(it, onCancel, onOpenModal, actions) }
            }
            if (finished.isNotEmpty()) {
                item { Text(stringResource(R.string.finished), style = MaterialTheme.typography.labelLarge) }
                items(finished.asReversed(), key = { it.id.value }) {
                    TaskCard(
                        it,
                        onCancel,
                        onOpenModal,
                        actions
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCard(
    task: TaskSnapshot,
    onCancel: (TaskId) -> Unit,
    onOpenModal: (TaskId) -> Unit,
    actions: @Composable (TaskSnapshot) -> Unit
) {
    val state = task.state
    val (status, color) = when (state) {
        is TaskState.PendingConfirmation -> stringResource(R.string.pending) to MaterialTheme.colorScheme.primary
        is TaskState.Running -> stringResource(R.string.running) to MaterialTheme.colorScheme.primary
        is TaskState.Paused -> stringResource(R.string.paused) to MaterialTheme.colorScheme.secondary
        is TaskState.Cancelling -> stringResource(R.string.canceling) to MaterialTheme.colorScheme.onSurfaceVariant
        is TaskState.Succeeded -> stringResource(R.string.completed) to MaterialTheme.colorScheme.success
        is TaskState.Failed -> stringResource(R.string.failed) to MaterialTheme.colorScheme.error
        is TaskState.Cancelled -> stringResource(R.string.task_canceled) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val (message, fraction) = when (state) {
        is TaskState.PendingConfirmation -> state.message to null
        is TaskState.Running -> state.message to state.fraction
        is TaskState.Paused -> state.message to state.fraction
        is TaskState.Cancelling -> state.message to state.fraction
        is TaskState.Finished -> state.message to null
    }
    val modifier = Modifier.fillMaxWidth()
    Card(
        if (task.modal is ComposeTaskModal) {
            modifier.clickable(onClickLabel = stringResource(R.string.open_task_details)) { onOpenModal(task.id) }
        } else modifier
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(task.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(status, color = color, style = MaterialTheme.typography.labelMedium)
            }
            if (!task.finished) {
                task.stage?.let { stage ->
                    Text(stringResource(R.string.current_stage, stage), style = MaterialTheme.typography.bodyMedium)
                }
                if (task.completedStages.isNotEmpty()) {
                    Text(
                        stringResource(R.string.completed_stages) + task.completedStages.joinToString(stringResource(R.string.list_separator)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state is TaskState.Failed) {
                task.stage?.let {
                    Text(
                        stringResource(R.string.failed_stage, it),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (state is TaskState.Running || state is TaskState.Cancelling ||
                (state is TaskState.Paused && fraction != null)
            ) {
                if (fraction == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            actions(task)
            if (task.cancellable) {
                TextButton(
                    onClick = { onCancel(task.id) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(stringResource(R.string.cancel_task))
                }
            }
        }
    }
}
