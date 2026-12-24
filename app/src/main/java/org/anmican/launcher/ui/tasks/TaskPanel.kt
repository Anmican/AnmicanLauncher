/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.tasks

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskId
import org.anmican.launcher.tasks.TaskSnapshot
import org.anmican.launcher.tasks.TaskState
import org.anmican.launcher.ui.theme.success

internal data class TaskAction(
    @param:StringRes val labelRes: Int,
    val showInList: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
internal fun TaskPanel(
    maxContentWidth: Dp,
    tasks: List<TaskSnapshot>,
    selectedId: TaskId?,
    onSelect: (TaskId?) -> Unit,
    onCancel: (TaskId) -> Unit,
    onClearFinished: (Set<TaskId>) -> Unit,
    actionsFor: (TaskSnapshot) -> List<TaskAction> = { emptyList() },
) {
    val colors = MaterialTheme.colorScheme
    val (finished, active) = remember(tasks) { tasks.partition { it.finished } }
    val selectedTask = selectedId?.let { id -> tasks.firstOrNull { it.id == id } }
    LaunchedEffect(tasks, selectedId) {
        if (selectedId != null && tasks.none { it.id == selectedId }) {
            onSelect(null)
        }
    }
    var lastDetailTask by remember { mutableStateOf<TaskSnapshot?>(null) }
    if (selectedTask != null) {
        lastDetailTask = selectedTask
    }

    val wide = maxContentWidth >= 560.dp
    if (wide) {
        val listWidth = 296.dp
        val detailWidth = (minOf(maxContentWidth, 720.dp) - listWidth - 1.dp).coerceAtLeast(240.dp)
        Row(Modifier.fillMaxHeight()) {
            AnimatedVisibility(
                visible = selectedTask != null,
                enter = expandHorizontally(
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.End,
                ) + fadeIn(tween(160, delayMillis = 50)),
                exit = shrinkHorizontally(
                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.End,
                ) + fadeOut(tween(110)),
            ) {
                val detailTask = selectedTask ?: lastDetailTask
                if (detailTask != null) {
                    Row(Modifier.fillMaxHeight()) {
                        Box(
                            Modifier
                                .width(detailWidth)
                                .fillMaxHeight()
                                .padding(start = 4.dp, end = 14.dp),
                        ) {
                            TaskDetailPane(
                                task = detailTask,
                                alongsideList = true,
                                actions = actionsFor(detailTask),
                                onClose = { onSelect(null) },
                                onCancel = { onCancel(detailTask.id) },
                            )
                        }
                        VerticalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
            TaskListPane(
                active = active,
                finished = finished,
                selectedId = selectedTask?.id,
                onSelect = { id -> onSelect(if (id == selectedTask?.id) null else id) },
                onCancel = onCancel,
                actionsFor = actionsFor,
                onClearFinished = { onClearFinished(finished.map { it.id }.toSet()) },
                modifier = Modifier
                    .width(listWidth)
                    .fillMaxHeight()
                    .padding(start = 10.dp, end = 8.dp),
            )
        }
    } else {
        val narrowWidth = minOf(maxContentWidth, 336.dp)
        Box(
            Modifier
                .width(narrowWidth)
                .fillMaxHeight()
                .padding(horizontal = 4.dp),
        ) {
            AnimatedContent(
                targetState = selectedTask != null,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
                label = "narrowTaskView",
            ) { showingDetail ->
                val detailTask = selectedTask ?: lastDetailTask
                if (showingDetail && detailTask != null) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(onClick = { onSelect(null) }) {
                                Icon(
                                    painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = stringResource(R.string.back_to_task_list),
                                )
                            }
                            Text(
                                stringResource(R.string.back_to_task_list),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            TaskDetailPane(
                                task = detailTask,
                                alongsideList = false,
                                actions = actionsFor(detailTask),
                                onClose = null,
                                onCancel = { onCancel(detailTask.id) },
                            )
                        }
                    }
                } else {
                    TaskListPane(
                        active = active,
                        finished = finished,
                        selectedId = null,
                        onSelect = { onSelect(it) },
                        onCancel = onCancel,
                        actionsFor = actionsFor,
                        onClearFinished = { onClearFinished(finished.map { it.id }.toSet()) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskListPane(
    active: List<TaskSnapshot>,
    finished: List<TaskSnapshot>,
    selectedId: TaskId?,
    onSelect: (TaskId) -> Unit,
    onCancel: (TaskId) -> Unit,
    actionsFor: (TaskSnapshot) -> List<TaskAction>,
    onClearFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                TextButton(onClick = onClearFinished) {
                    Text(stringResource(R.string.clear_finished))
                }
            }
        }
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (active.isEmpty() && finished.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_background_tasks),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (active.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.running),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(active, key = { it.id.value }) { task ->
                    TaskListItem(
                        task = task,
                        selected = task.id == selectedId,
                        onClick = { onSelect(task.id) },
                        onCancel = { onCancel(task.id) },
                        quickActions = actionsFor(task).filter { it.showInList },
                    )
                }
            }
            if (finished.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.finished),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(finished.asReversed(), key = { it.id.value }) { task ->
                    TaskListItem(
                        task = task,
                        selected = task.id == selectedId,
                        onClick = { onSelect(task.id) },
                        onCancel = { onCancel(task.id) },
                        quickActions = emptyList(),
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskListItem(
    task: TaskSnapshot,
    selected: Boolean,
    onClick: () -> Unit,
    onCancel: () -> Unit,
    quickActions: List<TaskAction>,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
        tween(150),
        label = "taskListItemContainer",
    )
    val border = if (selected) {
        BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
    } else {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.4f))
    }
    val fraction = when (val state = task.state) {
        is TaskState.Running -> state.fraction
        is TaskState.Paused -> state.fraction
        is TaskState.Cancelling -> state.fraction
        is TaskState.Finished -> null
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = container,
        border = border,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TaskIconView(task.icon, 28.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TaskStatusBadge(task.state)
                        if (fraction != null && !task.finished) {
                            Text(
                                "${(fraction * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (task.cancellable) {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.cancel_task),
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (!task.finished) {
                task.stage?.let { stage ->
                    Text(
                        stage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                } else if (task.state is TaskState.Running || task.state is TaskState.Cancelling) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    )
                }
                quickActions.forEach { action ->
                    FilledTonalButton(
                        onClick = action.onClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 32.dp),
                    ) {
                        Text(
                            stringResource(action.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskStatusBadge(state: TaskState) {
    val colors = MaterialTheme.colorScheme
    val (labelRes, container, content) = when (state) {
        is TaskState.Running -> Triple(
            R.string.running,
            colors.primaryContainer,
            colors.onPrimaryContainer,
        )
        is TaskState.Paused -> Triple(
            R.string.paused,
            colors.secondaryContainer,
            colors.onSecondaryContainer,
        )
        is TaskState.Cancelling -> Triple(
            R.string.canceling,
            colors.surfaceContainerHigh,
            colors.onSurfaceVariant,
        )
        is TaskState.Succeeded -> Triple(
            R.string.completed,
            colors.success.copy(alpha = 0.14f),
            colors.success,
        )
        is TaskState.Failed -> Triple(
            R.string.failed,
            colors.errorContainer,
            colors.onErrorContainer,
        )
        is TaskState.Cancelled -> Triple(
            R.string.task_canceled,
            colors.surfaceContainerHigh,
            colors.onSurfaceVariant,
        )
    }
    Surface(
        shape = CircleShape,
        color = container,
        contentColor = content,
    ) {
        Text(
            stringResource(labelRes),
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}
