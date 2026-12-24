/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.tasks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.anmican.launcher.R
import org.anmican.launcher.tasks.TaskLogSource

@Composable
internal fun TaskLogToolbar(
    failed: Boolean,
    errors: Boolean,
    lineCount: Int,
    newestFirst: Boolean,
    copied: Boolean,
    onSelectErrors: (Boolean) -> Unit,
    onToggleOrder: () -> Unit,
    onCopyLog: () -> Unit,
    onCopyErrors: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (failed) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceContainerHigh,
            ) {
                Row(
                    Modifier.padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    TaskSegmentButton(
                        label = stringResource(R.string.error_summary),
                        selected = errors,
                        onClick = { onSelectErrors(true) },
                    )
                    TaskSegmentButton(
                        label = "${stringResource(R.string.full_log)} ($lineCount)",
                        selected = !errors,
                        onClick = { onSelectErrors(false) },
                    )
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.task_logs_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(R.string.log_line_count, lineCount),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!errors) {
                TextButton(onClick = onToggleOrder) {
                    Text(
                        stringResource(
                            if (newestFirst) R.string.newest_first else R.string.oldest_first
                        )
                    )
                }
                TextButton(enabled = lineCount > 0, onClick = onCopyLog) {
                    Text(
                        stringResource(
                            if (copied) R.string.copied_to_clipboard else R.string.copy_log
                        )
                    )
                }
            } else {
                TextButton(onClick = onCopyErrors) {
                    Text(
                        stringResource(
                            if (copied) R.string.copied_to_clipboard else R.string.copy_error_summary
                        )
                    )
                }
            }
        }
    }
}

@Composable
internal fun TaskLogBody(
    log: TaskLogSource,
    showErrors: Boolean,
    displayedLines: List<String>,
    expandedReason: String?,
    onToggleReason: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    if (showErrors) {
        if (log.failures.isEmpty()) {
            Box(modifier) {
                TaskEmptyDetail(stringResource(R.string.no_error_details))
            }
        } else {
            LazyColumn(
                modifier,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(log.failures.entries.toList(), key = { it.key }) { (reason, records) ->
                    ErrorGroupCard(
                        reason = reason,
                        records = records,
                        expanded = expandedReason == reason,
                        onToggle = { onToggleReason(reason) },
                    )
                }
            }
        }
    } else {
        Surface(
            modifier,
            shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerLow,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
        ) {
            if (displayedLines.isEmpty()) {
                TaskEmptyDetail(stringResource(R.string.no_log_entries))
            } else {
                SelectionContainer {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(displayedLines) { line ->
                            LogLine(line)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskEmptyDetail(text: String) {
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TaskSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        tween(150),
        label = "taskSegmentContainer",
    )
    val content by animateColorAsState(
        if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        tween(150),
        label = "taskSegmentContent",
    )
    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = container,
        contentColor = content,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ErrorGroupCard(
    reason: String,
    records: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(180),
        label = "errorGroupChevron",
    )
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = colors.error,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    reason,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Surface(
                    shape = CircleShape,
                    color = colors.errorContainer.copy(alpha = 0.7f),
                    contentColor = colors.onErrorContainer,
                ) {
                    Text(
                        stringResource(R.string.error_group_count, records.size),
                        Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_down),
                    contentDescription = stringResource(
                        if (expanded) R.string.collapse else R.string.expand
                    ),
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.rotate(chevronRotation),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    Surface(
                        Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surface,
                    ) {
                        SelectionContainer {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                records.forEachIndexed { index, record ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            color = colors.outlineVariant.copy(alpha = 0.35f)
                                        )
                                    }
                                    Text(
                                        record,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                        ),
                                        color = colors.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogLine(line: String) {
    val colors = MaterialTheme.colorScheme
    val color = when {
        line.contains("✗") ||
            line.contains("失败") ||
            line.contains("failed", ignoreCase = true) ||
            line.contains("HTTP 4") ||
            line.contains("HTTP 5") ||
            line.contains("Exception") -> colors.error
        line.startsWith("[") -> colors.primary
        else -> colors.onSurface
    }
    Text(
        line,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        ),
        color = color,
    )
}
