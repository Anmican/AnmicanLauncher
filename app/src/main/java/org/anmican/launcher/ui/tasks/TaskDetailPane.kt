/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.tasks

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.theme.success

@Composable
internal fun TaskDetailPane(
    task: TaskSnapshot,
    alongsideList: Boolean,
    actions: List<TaskAction>,
    onClose: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val failed = task.state is TaskState.Failed
    val log = task.log
    var errors by remember(task.id, failed) { mutableStateOf(failed) }
    var newestFirst by remember(task.id) { mutableStateOf(true) }
    var expanded by remember(task.id, failed) {
        mutableStateOf(if (failed && log != null) log.failures.keys.singleOrNull() else null)
    }
    var copied by remember(task.id, errors) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    val chronologicalLines by produceState<List<String>>(emptyList(), log, task.finished) {
        if (log == null) {
            value = emptyList()
            return@produceState
        }
        var seenRevision = -1
        while (true) {
            val currentRevision = log.revision
            if (currentRevision != seenRevision) {
                value = withContext(Dispatchers.Default) { log.lines() }
                seenRevision = currentRevision
            }
            if (task.finished) {
                val finalRevision = log.revision
                if (finalRevision != seenRevision) {
                    value = withContext(Dispatchers.Default) { log.lines() }
                }
                break
            }
            delay(400)
        }
    }
    val displayedLines = remember(chronologicalLines, newestFirst) {
        if (newestFirst) chronologicalLines.asReversed() else chronologicalLines
    }
    val copyLogLabel = stringResource(R.string.copy_log)
    val copyErrorLabel = stringResource(R.string.copy_error_summary)
    val copyLogAction = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(
            ClipData.newPlainText(copyLogLabel, chronologicalLines.joinToString("\n"))
        )
        copied = true
    }
    val copyErrorAction = {
        if (log != null) {
            val summary = buildString {
                val failedState = task.state as TaskState.Failed
                val header = listOfNotNull(
                    task.stage?.takeIf { it.isNotBlank() },
                    failedState.message,
                ).joinToString(" · ")
                appendLine(header)
                log.failures.forEach { (reason, records) ->
                    appendLine()
                    appendLine("$reason (${records.size})")
                    records.forEach { appendLine(it) }
                }
            }.trimEnd()
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText(copyErrorLabel, summary))
            copied = true
        }
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (alongsideList) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (log != null) {
                    TaskLogToolbar(
                        failed = failed,
                        errors = errors,
                        lineCount = chronologicalLines.size,
                        newestFirst = newestFirst,
                        copied = copied,
                        onSelectErrors = { errors = it },
                        onToggleOrder = { newestFirst = !newestFirst },
                        onCopyLog = copyLogAction,
                        onCopyErrors = copyErrorAction,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (onClose != null) {
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.close),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            val detailActions = actions.filterNot { it.showInList }
            val hasDetailCard = TaskSummaryCard(
                task = task,
                compact = true,
                actions = detailActions,
                showCancel = false,
                onCancel = onCancel,
            )
            if (log == null && !hasDetailCard) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    TaskEmptyDetail(stringResource(R.string.no_log_entries))
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskIconView(task.icon, 36.dp)
                Text(
                    task.title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TaskStatusBadge(task.state)
                if (onClose != null) {
                    IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.close),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            TaskSummaryCard(
                task = task,
                compact = false,
                actions = actions,
                showCancel = task.cancellable,
                onCancel = onCancel,
            )
            if (log != null) {
                TaskLogToolbar(
                    failed = failed,
                    errors = errors,
                    lineCount = chronologicalLines.size,
                    newestFirst = newestFirst,
                    copied = copied,
                    onSelectErrors = { errors = it },
                    onToggleOrder = { newestFirst = !newestFirst },
                    onCopyLog = copyLogAction,
                    onCopyErrors = copyErrorAction,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (log != null) {
            TaskLogBody(
                log = log,
                showErrors = errors && failed,
                displayedLines = displayedLines,
                expandedReason = expanded,
                onToggleReason = { reason ->
                    expanded = if (expanded == reason) null else reason
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TaskSummaryCard(
    task: TaskSnapshot,
    compact: Boolean,
    actions: List<TaskAction>,
    showCancel: Boolean,
    onCancel: () -> Unit,
): Boolean {
    val colors = MaterialTheme.colorScheme
    val state = task.state
    val activeMessage = when (state) {
        is TaskState.Running -> state.message
        is TaskState.Paused -> state.message
        is TaskState.Cancelling -> state.message
        is TaskState.Finished -> null
    }
    if (compact) {
        val hasContent = when (state) {
            is TaskState.Failed -> true
            is TaskState.Succeeded -> state.message.isNotBlank()
            is TaskState.Cancelled -> state.message.isNotBlank()
            is TaskState.Running, is TaskState.Paused, is TaskState.Cancelling ->
                !activeMessage.isNullOrBlank() || task.completedStages.isNotEmpty()
        }
        if (!hasContent && actions.isEmpty() && !showCancel) return false
    }

    val container = when (state) {
        is TaskState.Failed -> colors.errorContainer.copy(alpha = 0.45f)
        is TaskState.Succeeded -> colors.success.copy(alpha = 0.10f)
        else -> colors.surfaceContainerLow
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = container,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 12.dp else 14.dp,
                    vertical = if (compact) 10.dp else 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            when (state) {
                is TaskState.Running, is TaskState.Paused, is TaskState.Cancelling -> {
                    if (compact) {
                        if (!activeMessage.isNullOrBlank()) {
                            Text(
                                activeMessage,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (task.completedStages.isNotEmpty()) {
                            CompletedStagesChips(task.completedStages)
                        }
                    } else {
                        val (stage, fraction, paused) = when (state) {
                            is TaskState.Running -> Triple(task.stage, state.fraction, false)
                            is TaskState.Paused -> Triple(stringResource(R.string.paused), state.fraction, true)
                            is TaskState.Cancelling -> Triple(stringResource(R.string.canceling), state.fraction, false)
                        }
                        TaskProgressDetail(
                            stage = stage,
                            message = activeMessage,
                            fraction = fraction,
                            completedStages = task.completedStages,
                            paused = paused,
                        )
                    }
                }
                is TaskState.Finished -> TaskOutcomeContent(task.stage, state)
            }
            if (actions.isNotEmpty() || showCancel) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    actions.forEach { action ->
                        FilledTonalButton(onClick = action.onClick) {
                            Text(stringResource(action.labelRes))
                        }
                    }
                    if (showCancel) {
                        OutlinedButton(onClick = onCancel) {
                            Text(stringResource(R.string.cancel_task))
                        }
                    }
                }
            }
        }
    }
    return true
}

@Composable
private fun TaskOutcomeContent(stage: String?, state: TaskState.Finished) {
    val colors = MaterialTheme.colorScheme
    when (state) {
        is TaskState.Succeeded -> Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = colors.success,
                modifier = Modifier.size(18.dp),
            )
            Text(state.message, style = MaterialTheme.typography.bodyMedium)
        }
        is TaskState.Failed -> {
            val summary = listOfNotNull(
                stage?.takeIf { it.isNotBlank() },
                state.message,
            ).joinToString(" · ")
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = colors.error,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                )
                SelectionContainer {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error,
                    )
                }
            }
        }
        is TaskState.Cancelled -> Text(
            state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun TaskProgressDetail(
    stage: String?,
    message: String?,
    fraction: Float?,
    completedStages: List<String>,
    paused: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stage ?: stringResource(R.string.preparing_task),
            style = MaterialTheme.typography.titleSmall,
        )
        fraction?.let {
            Text(
                "${(it * 100).toInt()}%",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                color = colors.primary,
            )
        }
    }
    if (fraction != null) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
        )
    } else if (!paused) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
        )
    }
    message?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
        )
    }
    if (completedStages.isNotEmpty()) {
        CompletedStagesChips(completedStages)
    }
}

@Composable
private fun CompletedStagesChips(completedStages: List<String>) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        completedStages.forEach { completed ->
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        completed,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
