/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.components.probe.ProbeState
import org.anmican.launcher.ui.SceneAlertDialog

private enum class RecordDialog { Rename, Delete, Detail }

@Composable
internal fun ComponentRecordItem(
    name: String,
    removable: Boolean,
    builtIn: Boolean,
    probing: Boolean,
    probeState: ProbeState,
    enabled: Boolean,
    versionLabel: String? = null,
    passedLabel: String = stringResource(R.string.check_passed),
    probeReport: (() -> String)? = null,
    onTest: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: () -> Unit,
) {
    var dialog by rememberSaveable { mutableStateOf<RecordDialog?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    val dismiss = { dialog = null }
    val status = if (probing) stringResource(R.string.checking_progress) else when (probeState) {
        ProbeState.Pending -> stringResource(R.string.check_pending)
        is ProbeState.Ready -> passedLabel
        is ProbeState.Failed -> stringResource(R.string.check_failed_status)
        is ProbeState.Missing -> stringResource(R.string.files_missing)
    }
    val reason = if (probing) null else when (probeState) {
        is ProbeState.Failed -> probeState.reason
        is ProbeState.Missing -> probeState.reason
        else -> null
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FlowRow(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(min = 200.dp)
                    .padding(vertical = 4.dp),
            ) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (builtIn) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                stringResource(R.string.component_bundled),
                                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (reason == null) MaterialTheme.colorScheme.surfaceContainerHigh
                        else MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            listOfNotNull(status, versionLabel).joinToString(" · "),
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                if (reason != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (removable) {
                    IconButton(
                        onClick = {
                            renameText = name
                            dialog = RecordDialog.Rename
                        },
                        enabled = enabled,
                    ) {
                        Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.rename))
                    }
                    IconButton(
                        onClick = { dialog = RecordDialog.Delete },
                        enabled = enabled,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.delete),
                            tint = if (enabled) MaterialTheme.colorScheme.error else LocalContentColor.current,
                        )
                    }
                }
                IconButton(onClick = onTest, enabled = enabled && probeState !is ProbeState.Missing) {
                    Icon(painterResource(R.drawable.ic_probe), contentDescription = stringResource(R.string.check))
                }
                IconButton(onClick = { dialog = RecordDialog.Detail }) {
                    Icon(painterResource(R.drawable.ic_info), contentDescription = stringResource(R.string.details))
                }
            }
        }
    }
    if (dialog == RecordDialog.Rename) {
        SceneAlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.edit_name)) },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank() && renameText.length <= 160 && enabled,
                    onClick = {
                        onRename(renameText)
                        dismiss()
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (dialog == RecordDialog.Delete) {
        SceneAlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.delete_component)) },
            text = { Text(stringResource(R.string.delete_component_warning)) },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        onRemove()
                        dismiss()
                    },
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (dialog == RecordDialog.Detail) {
        SceneAlertDialog(
            onDismissRequest = dismiss,
            title = { Text(name) },
            text = {
                Text(
                    reason ?: probeReport?.invoke() ?: status,
                    Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
internal fun ComponentRecordCard(
    name: String,
    status: String,
    reason: String?,
    selected: Boolean,
    enabled: Boolean,
    showUnavailable: Boolean,
    onSelect: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FlowRow(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .widthIn(min = 200.dp)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                        onSelect()
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (reason == null) MaterialTheme.colorScheme.surfaceContainerHigh
                        else MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            status,
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (reason != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            reason,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showUnavailable) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.selection_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}
