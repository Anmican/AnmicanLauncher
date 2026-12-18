/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import org.anmican.launcher.ui.SceneAlertDialog as AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.components.layout.ControlLayoutManager
import org.anmican.launcher.components.layout.ExportFormat
import org.anmican.launcher.components.layout.StoredControlLayout

private enum class LayoutDialog { Detail, Rename, Delete }

@Composable
internal fun rememberControlLayoutImporter(manager: ControlLayoutManager): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) manager.import(uri)
    }
    return {
        picker.launch(
            arrayOf(
                "application/json",
                "application/zip",
                "application/octet-stream",
                "text/plain",
                "*/*",
            ),
        )
    }
}

@Composable
internal fun ControlLayoutManagementPage(manager: ControlLayoutManager? = null) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val layoutManager = manager ?: remember(app) { ControlLayoutManager.get(app) }
    val state by layoutManager.state.collectAsState()
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }

    val jsonExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if (uri != null && id != null) {
            layoutManager.export(id, uri, ExportFormat.JSON)
        }
    }
    val zipExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if (uri != null && id != null) {
            layoutManager.export(id, uri, ExportFormat.ZIP)
        }
    }

    ComponentManagementLayout(
        busy = state.busy,
        progress = stringResource(R.string.updating_control_layouts),
        message = state.message,
    ) {
        items(state.layouts, key = { it.id }) { item ->
            val selected = (item.builtIn && state.selectedId == null) || state.selectedId == item.id
            ControlLayoutItem(
                item = item,
                selected = selected,
                enabled = !state.busy,
                onSelect = { layoutManager.select(item.id) },
                onRename = { layoutManager.rename(item.id, it) },
                onDelete = { layoutManager.delete(item.id) },
                onExport = {
                    val spec = runCatching { layoutManager.inspectExport(item.id) }.getOrNull()
                    if (spec != null) {
                        pendingExportId = item.id
                        when (spec.format) {
                            ExportFormat.JSON -> jsonExporter.launch(spec.suggestedFileName)
                            ExportFormat.ZIP -> zipExporter.launch(spec.suggestedFileName)
                        }
                    }
                },
            )
        }
        item(key = "layout-tip") {
            val layoutDirHint = "Android/data/${context.packageName}/files/control-layouts/"
            Text(
                buildString {
                    appendLine(stringResource(R.string.built_in_layout_hint))
                    appendLine(stringResource(R.string.layout_import_hint))
                    append(stringResource(R.string.layout_storage_hint, layoutDirHint))
                },
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ControlLayoutItem(
    item: StoredControlLayout,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
) {
    var dialog by rememberSaveable { mutableStateOf<LayoutDialog?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    val dismiss = { dialog = null }

    val status = if (!item.valid) {
        stringResource(R.string.file_unavailable)
    } else {
        buildList {
            add(if (item.builtIn) stringResource(R.string.built_in) else "v12")
            add(stringResource(R.string.layers, item.layerCount))
            add(stringResource(R.string.buttons, item.buttonCount))
            if (item.joystickCount > 0) add(stringResource(R.string.joysticks, item.joystickCount))
            if (item.resourceFileCount > 0) add(stringResource(R.string.assets, item.resourceFileCount))
        }.joinToString(" · ")
    }

    ComponentRecordCard(
        name = item.displayName,
        status = status,
        reason = item.errorMessage,
        selected = selected,
        enabled = enabled,
        showUnavailable = selected && !item.valid,
        onSelect = {
            if (item.valid) onSelect() else dialog = LayoutDialog.Detail
        },
    ) {
        IconButton(onClick = { dialog = LayoutDialog.Detail }) {
            Icon(painterResource(R.drawable.ic_info), contentDescription = stringResource(R.string.details))
        }
        if (!item.builtIn) {
            if (item.valid) {
                IconButton(
                    onClick = {
                        renameText = item.displayName
                        dialog = LayoutDialog.Rename
                    },
                    enabled = enabled,
                ) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.rename))
                }
            }
            IconButton(
                onClick = { dialog = LayoutDialog.Delete },
                enabled = enabled,
            ) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.delete),
                    tint = if (enabled) MaterialTheme.colorScheme.error else LocalContentColor.current,
                )
            }
        }
    }

    if (dialog == LayoutDialog.Detail) {
        val detailBody = if (!item.valid) {
            item.errorMessage ?: stringResource(R.string.cannot_read_layout)
        } else {
            buildString {
                appendLine(stringResource(R.string.source, if (item.builtIn) stringResource(R.string.built_in_default_layout) else stringResource(R.string.external_v12_layout)))
                if (item.internalName.isNotEmpty() && item.internalName != item.displayName) {
                    appendLine(stringResource(R.string.internal_name, item.internalName))
                }
                if (item.author.isNotEmpty()) appendLine(stringResource(R.string.author, item.author))
                if (item.versionName.isNotEmpty()) appendLine(stringResource(R.string.version, item.versionName))
                appendLine(stringResource(R.string.layout_stats, item.layerCount, item.buttonCount, item.textBoxCount, item.joystickCount, item.resourceFileCount))
                if (item.description.isNotEmpty()) {
                    appendLine()
                    append(item.description)
                }
            }.trim()
        }
        val exportLabel = if (item.builtIn || item.resourceFileCount > 0) stringResource(R.string.export_zip) else stringResource(R.string.export_json)
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(item.displayName) },
            text = {
                Text(detailBody, Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = dismiss) { Text(stringResource(R.string.close)) }
            },
            dismissButton = if (item.valid) {
                {
                    TextButton(enabled = enabled, onClick = {
                        dismiss()
                        onExport()
                    }) { Text(exportLabel) }
                }
            } else {
                null
            },
        )
    }

    if (dialog == LayoutDialog.Rename) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.rename_layout_folder)) },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank() && renameText.length <= 64 && enabled,
                    onClick = {
                        onRename(renameText)
                        dismiss()
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (dialog == LayoutDialog.Delete) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.delete_control_layout)) },
            text = { Text(stringResource(R.string.delete_layout_warning, item.displayName)) },
            confirmButton = {
                TextButton(
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        onDelete()
                        dismiss()
                    },
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
