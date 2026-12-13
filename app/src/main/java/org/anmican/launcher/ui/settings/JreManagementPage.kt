/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.anmican.launcher.Messages
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.jre.probedJavaVersion
import org.anmican.launcher.ui.LauncherViewModel

@Composable
internal fun rememberJreImporter(vm: LauncherViewModel, busy: Boolean): () -> Unit {
    val context = LocalContext.current
    var importUri by rememberSaveable { mutableStateOf<String?>(null) }
    var importName by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importUri = uri.toString()
            importName = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()?.substringBeforeLast(".tar.") ?: Messages.javaRuntime
        }
    }
    importUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { importUri = null },
            title = { Text(Messages.importJre) },
            text = {
                Column {
                    Text(Messages.jreImportHint)
                    OutlinedTextField(
                        importName,
                        { importName = it },
                        label = { Text(Messages.name) },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = importName.isNotBlank() && importName.length <= 160 && !busy,
                    onClick = {
                        vm.importJre(Uri.parse(uri), importName)
                        importUri = null
                    },
                ) { Text(Messages.importLabel) }
            },
            dismissButton = { TextButton(onClick = { importUri = null }) { Text(Messages.cancel) } },
        )
    }
    return { picker.launch(arrayOf("*/*")) }
}

@Composable
internal fun JreManagementPage(vm: LauncherViewModel) {
    val context = LocalContext.current
    val manager = JreComponentManager.get(context.applicationContext as Application)
    val state by manager.state.collectAsState()
    ComponentManagementLayout(
        busy = state.busy && state.probeId == null,
        progress = state.progress,
        message = state.initializationProblem
            ?: state.operationMessage.takeIf { state.probeId == null },
    ) {
        items(state.records, key = { it.id }) { record ->
            ComponentRecordItem(
                record = record,
                probing = state.operating && state.probeId == record.id,
                probeError = state.operationMessage.takeIf { state.probeId == record.id },
                environment = state.environment,
                selected = state.selectedId == record.id,
                enabled = !state.busy,
                versionLabel = record.details.version?.let { "Java $it" },
                probeReport = record.probe?.probedJavaVersion?.let { { Messages.jvmStartedJava + it } },
                onSelect = { vm.selectJre(record.id) },
                onTest = { selectAfter -> vm.testJre(record.id, selectAfter) },
                onRename = { vm.renameJre(record.id, it) },
                onRemove = { vm.removeJre(record.id) },
            )
        }
        items(manager.bundledNames) { name ->
            OutlinedButton(
                onClick = { vm.installBundledJre(name) },
                enabled = state.loaded && !state.busy
            ) {
                Text(Messages.importBundledJre(name))
            }
        }
    }
}
