/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.ui.LaunchCheckItem
import org.anmican.launcher.ui.LaunchCheckStatus
import org.anmican.launcher.ui.LaunchError
import org.anmican.launcher.ui.LaunchFixAction
import org.anmican.launcher.ui.theme.success
import org.anmican.launcher.version.files.ResourceCategory
import org.anmican.launcher.version.files.ResourceProblemKind
import org.anmican.launcher.version.files.ResourceVerificationIssue

internal fun formatResourceIssueSummary(issues: List<ResourceVerificationIssue>): String {
    val singleCategory = issues.map { it.category }.distinct().singleOrNull()
    return if (singleCategory != null) {
        val kinds = issues.map { it.kind }.distinct()
        if (kinds.size == 1) {
            appString(R.string.single_issue_summary, issues.size, singleCategory.label, kinds.single().label)
        } else {
            val breakdown = ResourceProblemKind.entries.mapNotNull { kind ->
                val count = issues.count { it.kind == kind }
                if (count > 0) appString(R.string.issue_kind_count, kind.label, count) else null
            }.joinToString(appString(R.string.list_separator))
            appString(R.string.category_issue_summary, issues.size, singleCategory.label, breakdown)
        }
    } else {
        val breakdown = ResourceCategory.entries.mapNotNull { category ->
            val count = issues.count { it.category == category }
            if (count > 0) appString(R.string.issue_category_count, category.label, count) else null
        }.joinToString(appString(R.string.list_separator))
        appString(R.string.issue_summary, issues.size, breakdown)
    }
}

@Composable
internal fun LaunchReadinessDialog(
    items: List<LaunchCheckItem>,
    onAction: (LaunchFixAction) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth(.92f),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.launch_readiness_title)) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items.forEach { item ->
                    LaunchReadinessCard(
                        item = item,
                        onAction = { action ->
                            onDismiss()
                            onAction(action)
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun LaunchReadinessCard(
    item: LaunchCheckItem,
    onAction: (LaunchFixAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val status = item.status
    val summaryColor = when (status) {
        is LaunchCheckStatus.Ready -> colors.success
        is LaunchCheckStatus.Blocked -> if (status.isError) colors.error else colors.onSurfaceVariant
        is LaunchCheckStatus.Busy -> colors.onSurfaceVariant
    }
    Surface(
        color = colors.surface.copy(alpha = .7f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (status) {
                is LaunchCheckStatus.Ready -> Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.success,
                )

                is LaunchCheckStatus.Busy -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )

                is LaunchCheckStatus.Blocked -> Icon(
                    painterResource(if (status.isError) R.drawable.ic_warning else R.drawable.ic_tune),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (status.isError) colors.error else colors.primary,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = type.titleSmall)
                Text(
                    text = status.summary,
                    style = type.bodySmall,
                    color = summaryColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                status.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(
                        text = detail,
                        style = type.bodySmall,
                        color = if (status is LaunchCheckStatus.Blocked && status.isError) colors.error
                        else colors.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val action = item.action
            if (action != null) {
                TextButton(onClick = { onAction(action) }) {
                    Text(
                        if (item.ready) stringResource(R.string.view)
                        else item.actionLabel ?: stringResource(R.string.manage)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ResourceErrorDialog(
    error: LaunchError.ResourceVerification,
    canRepair: Boolean,
    onDismiss: () -> Unit,
    onRepair: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(.92f)
                .padding(vertical = 8.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainerLow,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_warning),
                        null,
                        Modifier.size(20.dp),
                        tint = colors.error,
                    )
                    Text(
                        error.summary,
                        style = type.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    formatResourceIssueSummary(error.issues),
                    style = type.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                LazyColumn(
                    Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(
                        error.issues,
                        key = { index, issue -> "$index:${issue.path}" }) { _, issue ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surface,
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    issue.displayName,
                                    style = type.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${stringResource(issue.category.labelRes)} · ${issue.reason}",
                                    style = type.bodySmall,
                                    color = colors.error,
                                )
                                val pathText = issue.path.toString().replace('\\', '/')
                                if (pathText != issue.displayName) {
                                    SelectionContainer {
                                        Text(
                                            pathText,
                                            style = type.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
                    if (canRepair) {
                        FilledTonalButton(onClick = onRepair) { Text(stringResource(R.string.repair_version)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GeneralLaunchErrorDialog(
    error: LaunchError.General,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth(.92f),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.launch_failed)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        text = {
            SelectionContainer {
                Text(
                    error.detail,
                    Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
    )
}
