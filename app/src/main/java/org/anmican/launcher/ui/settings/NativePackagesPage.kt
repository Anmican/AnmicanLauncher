/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.anmican.launcher.R
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.runtimeNativePackages
import org.anmican.launcher.ui.Panel

private sealed interface NativeRemovalTarget {
    @get:Composable val title: String
    val ids: List<String>

    data class Single(val library: RuntimeNativePackages.InstalledLibrary) : NativeRemovalTarget {
        @get:Composable override val title: String get() = stringResource(R.string.confirm_library_removal, library.record.name)
        override val ids: List<String> get() = listOf(library.id)
    }

    data class Group(
        val group: NativePackageManifest.Group,
        val members: List<RuntimeNativePackages.InstalledLibrary>,
    ) : NativeRemovalTarget {
        @get:Composable override val title: String get() = stringResource(R.string.remove_the_entire_group, group.name, group.version)
        override val ids: List<String> get() = members.map { it.id }
    }
}

@Composable
internal fun NativePackagesPage() {
    val context = LocalContext.current.applicationContext
    val storage = remember(context) { context.runtimeNativePackages() }
    val bundled = remember(context) { storage.bundledArchives(context.assets) }
    val scope = rememberCoroutineScope()
    var libraries by remember { mutableStateOf<List<RuntimeNativePackages.InstalledLibrary>?>(null) }
    var removalTarget by remember { mutableStateOf<NativeRemovalTarget?>(null) }
    var pendingReplacements by remember { mutableStateOf<List<RuntimeNativePackages.ReplacementSuggestion>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun <T> perform(onSuccess: (T) -> Unit = {}, action: () -> T) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                onSuccess(withContext(Dispatchers.IO) { action() })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: context.getString(R.string.native_library_operation_failed)
            } finally {
                busy = false
            }
        }
    }

    fun performImport(importer: () -> RuntimeNativePackages.ImportResult) {
        perform(onSuccess = { result ->
            if (result.replacements.isNotEmpty()) {
                pendingReplacements = result.replacements
            }
        }, action = importer)
    }

    LaunchedEffect(storage) {
        RuntimeNativePackages.changes.collect {
            libraries = withContext(Dispatchers.IO) { storage.installed() }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) performImport {
            checkNotNull(context.contentResolver.openInputStream(uri)) { context.getString(R.string.cannot_open_zip) }
                .use(storage::importArchive)
        }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.native_libraries), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.native_import_hint))
        FilledTonalButton(
            onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
            enabled = !busy,
        ) { Text(if (busy) stringResource(R.string.working) else stringResource(R.string.import_zip)) }
        bundled.forEach { fileName ->
            OutlinedButton(
                onClick = { performImport { storage.installBundled(context.assets, fileName) } },
                enabled = !busy,
            ) { Text(stringResource(R.string.import_bundled_libraries, fileName)) }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val installed = libraries
        if (installed == null) Text(stringResource(R.string.loading_libraries))
        if (installed?.isEmpty() == true) Text(stringResource(R.string.no_libraries_imported))
        if (installed != null && installed.isNotEmpty()) {
            val grouped = linkedMapOf<NativePackageManifest.Group, MutableList<RuntimeNativePackages.InstalledLibrary>>()
            val standalone = mutableListOf<RuntimeNativePackages.InstalledLibrary>()
            for (library in installed) {
                val group = library.record.group
                if (group != null) grouped.getOrPut(group) { mutableListOf() } += library
                else standalone += library
            }

            grouped.forEach { (group, members) ->
                Panel {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val header = members.first().record
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${group.name} ${group.version}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(R.string.android_api_components, header.abi, header.minAndroidApi, members.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { removalTarget = NativeRemovalTarget.Group(group, members) },
                                enabled = !busy,
                            ) { Text(stringResource(R.string.remove_group)) }
                        }
                        members.sortedBy { it.record.artifact }.forEach { library ->
                            HorizontalDivider()
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(library.record.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${library.record.artifact}  (${library.record.compatibleVersions.joinToString(" / ")})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = { removalTarget = NativeRemovalTarget.Single(library) },
                                    enabled = !busy,
                                ) { Text(stringResource(R.string.remove)) }
                            }
                        }
                    }
                }
            }

            standalone.forEach { library ->
                Panel {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(library.record.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${library.record.abi} · Android API ${library.record.minAndroidApi}+",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "${library.record.artifact}  (${library.record.compatibleVersions.joinToString(" / ")})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(
                            onClick = { removalTarget = NativeRemovalTarget.Single(library) },
                            enabled = !busy,
                        ) { Text(stringResource(R.string.remove)) }
                    }
                }
            }
        }
    }

    removalTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removalTarget = null },
            title = { Text(target.title) },
            text = { Text(stringResource(R.string.library_removal_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    val ids = target.ids
                    removalTarget = null
                    perform { ids.forEach(storage::remove) }
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { removalTarget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (pendingReplacements.isNotEmpty()) {
        NativeReplacementDialog(
            pendingReplacements,
            onDismiss = { pendingReplacements = emptyList() },
            onRemove = {
                val obsoleteIds = pendingReplacements.map { it.obsolete.id }
                pendingReplacements = emptyList()
                perform { obsoleteIds.forEach(storage::remove) }
            },
        )
    }
}

@Composable
internal fun NativeReplacementDialog(
    replacements: List<RuntimeNativePackages.ReplacementSuggestion>,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.remove_older_libraries)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.superseded_libraries_hint))
                replacements.forEach { suggestion ->
                    Text(
                        "• ${suggestion.obsolete.record.name} (${suggestion.obsolete.record.artifact})\n" +
                            stringResource(R.string.replacement, suggestion.replacedBy.record.name) +
                            stringResource(R.string.reason, suggestion.reason),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_old_versions)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.keep_for_now)) } },
    )
}
