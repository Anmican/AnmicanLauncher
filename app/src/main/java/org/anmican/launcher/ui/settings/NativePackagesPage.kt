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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import org.anmican.launcher.ui.SceneAlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.anmican.launcher.R
import org.anmican.launcher.ui.tasks.rememberTaskOrigin
import org.anmican.launcher.ui.tasks.taskOrigin
import org.anmican.launcher.components.natives.JnaMavenCentral
import org.anmican.launcher.components.natives.NativePackageManifest
import org.anmican.launcher.components.natives.RuntimeNativePackages
import org.anmican.launcher.components.natives.NativeComponentManager

private sealed interface NativeDialog {
    data object Download : NativeDialog
    data class Notice(val text: String) : NativeDialog
    data class Replacements(val items: List<RuntimeNativePackages.ReplacementSuggestion>) : NativeDialog
}

private sealed interface NativeRemovalTarget : NativeDialog {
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

internal class NativePageActions {
    var request by mutableStateOf<Request?>(null)
    enum class Request { Zip, Jna }
    fun importZip() { request = Request.Zip }
    fun downloadJna() { request = Request.Jna }
}

@Composable
internal fun NativePackagesPage(actions: NativePageActions) {
    val context = LocalContext.current.applicationContext
    val manager = remember(context) { NativeComponentManager.get(context as android.app.Application) }
    val state by manager.state.collectAsState()
    var dialog by remember { mutableStateOf<NativeDialog?>(null) }
    val dismiss = { dialog = null }

    LaunchedEffect(manager) {
        manager.events.collect { event ->
            dialog = when (event) {
                is NativeComponentManager.Event.Notice -> NativeDialog.Notice(event.text)
                is NativeComponentManager.Event.Replacements -> NativeDialog.Replacements(event.items)
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) manager.importFromSettings {
            checkNotNull(context.contentResolver.openInputStream(uri)) { context.getString(R.string.cannot_open_zip) }
        }
    }
    LaunchedEffect(actions.request) {
        when (actions.request) {
            NativePageActions.Request.Zip -> picker.launch(arrayOf(
                "application/zip", "application/octet-stream", "application/x-zip-compressed",
            ))
            NativePageActions.Request.Jna -> dialog = NativeDialog.Download
            null -> return@LaunchedEffect
        }
        actions.request = null
    }

    val installed = state.records
    ComponentManagementLayout(
        busy = state.busy,
        progress = state.progress,
        message = state.initializationProblem,
    ) {
        if (!state.initializing && state.initializationProblem == null && installed.isEmpty()) {
            item { Text(stringResource(R.string.native_import_hint)) }
        }
        val groups = installed.groupBy { it.record.group ?: it.id }
        items(groups.values.toList(), key = { it.first().id }) { members ->
            NativeLibraryItem(members, state.busy) { dialog = it }
        }
    }

    when (val current = dialog) {
        null -> Unit
        is NativeDialog.Notice -> SceneAlertDialog(
            onDismissRequest = dismiss,
            text = { Text(current.text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.ok)) } },
        )
        NativeDialog.Download -> SceneAlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.download_jna)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Maven Central")
                    if (state.initializing) Text(stringResource(R.string.loading_libraries))
                    else JnaMavenCentral.releases.forEach { release ->
                        val present = installed.any { release.matches(it) &&
                            it.record.compatibleVersions.containsAll(release.compatibleVersions) }
                        Text("JNA ${release.version}", style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.native_compatible, release.compatibleVersions.joinToString(", ")))
                        val jnaOrigin = rememberTaskOrigin()
                        FilledTonalButton(
                            enabled = !present && !state.busy,
                            modifier = Modifier.taskOrigin(jnaOrigin),
                            onClick = {
                                jnaOrigin.capture()
                                dismiss()
                                manager.downloadJna(release.version)
                            },
                        ) {
                            Text(stringResource(when {
                                present -> R.string.jna_installed
                                installed.any(release::matches) -> R.string.jna_update_compatibility
                                else -> R.string.install
                            }))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.close)) } },
        )
        is NativeRemovalTarget -> SceneAlertDialog(
            onDismissRequest = dismiss,
            title = { Text(current.title) },
            text = { Text(stringResource(R.string.library_removal_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    dismiss()
                    manager.removeFromSettings(current.ids)
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
        )
        is NativeDialog.Replacements -> NativeReplacementDialog(
            current.items,
            onDismiss = dismiss,
            onRemove = {
                dismiss()
                manager.removeFromSettings(current.items.map { it.obsolete.id })
            },
        )
    }
}

@Composable
private fun NativeLibraryItem(
    members: List<RuntimeNativePackages.InstalledLibrary>,
    busy: Boolean,
    onRemove: (NativeRemovalTarget) -> Unit,
) {
    val record = members.first().record
    val group = record.group
    val isBundled = members.all { it.bundled }
    val title = group?.let { "${it.name} ${it.version}" } ?: record.name
    val summary = if (group == null) record.filename else stringResource(R.string.native_components, members.size)
    var details by remember { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isBundled) {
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
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            summary,
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (!isBundled) {
                IconButton(enabled = !busy, onClick = {
                    onRemove(if (group == null) NativeRemovalTarget.Single(members.single())
                        else NativeRemovalTarget.Group(group, members))
                }) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        stringResource(if (group == null) R.string.remove else R.string.remove_group),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
            IconButton(onClick = { details = true }) {
                Icon(painterResource(R.drawable.ic_info), stringResource(R.string.details))
            }
        }
    }
    if (details) SceneAlertDialog(
        onDismissRequest = { details = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                members.sortedBy { it.record.artifact }.forEachIndexed { index, library ->
                    if (index > 0) HorizontalDivider()
                    val item = library.record
                    Text(item.artifact, style = MaterialTheme.typography.titleSmall)
                    Text("${item.filename} · ${item.abi} · API ${item.minAndroidApi}+")
                    Text(stringResource(R.string.native_compatible, item.compatibleVersions.joinToString(", ")))
                    if (group != null && !library.bundled) TextButton(enabled = !busy, onClick = {
                        details = false
                        onRemove(NativeRemovalTarget.Single(library))
                    }) { Text(stringResource(R.string.remove)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { details = false }) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
internal fun NativeReplacementDialog(
    replacements: List<RuntimeNativePackages.ReplacementSuggestion>,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
) {
    SceneAlertDialog(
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
