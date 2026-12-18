/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import org.anmican.launcher.ui.SceneAlertDialog as AlertDialog
import androidx.compose.material3.Button
import org.anmican.launcher.ui.SceneDropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.anmican.launcher.R
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.InstallTaskLog
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.VersionInstallTaskState
import org.anmican.launcher.version.messageRes

@Composable
internal fun InstallVersionPage(
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
    storageAccess: Boolean,
    onStoragePermission: () -> Unit,
    vm: VersionInstallViewModel = viewModel(),
    onDownloadSettings: () -> Unit,
    onOpenTasks: () -> Unit
) {
    val state by vm.state.collectAsState()
    val nameError = when {
        !snapshotReady -> R.string.reading_existing_version_names
        else -> GameInstance.validateName(state.instanceName)?.messageRes()
            ?: R.string.name_already_in_use.takeIf { directory.isNameOccupied(state.instanceName) }
    }
    val onInstall: () -> Unit = { if (storageAccess) vm.install() else onStoragePermission() }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val tasks by vm.tasks.collectAsState()
    val latest = tasks.lastOrNull { it.details is InstallTaskLog }
    var showLog by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = { choosing = true },
                        enabled = !state.versionBusy && state.versions.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Row(
                            Modifier
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VersionIcon(null, 32.dp)
                            Text(state.installTarget?.id?.let { "Minecraft $it" } ?: stringResource(R.string.select_game_version),
                                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Icon(painterResource(R.drawable.ic_down), null)
                        }
                    }
                    TextButton(onClick = onDownloadSettings) { Text(stringResource(R.string.download_source)) }
                    FilledTonalIconButton(
                        onClick = vm::refreshVersions,
                        enabled = !state.versionBusy
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_refresh),
                            contentDescription = stringResource(R.string.refresh_versions)
                        )
                    }
                }
            }
            VersionInstallStatus(state, vm::cancelInstall, onOpenTasks, vm::continueActiveOnMetered)
            if (state.installTarget != null) {
                Panel {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (loader in listOf(null) + org.anmican.launcher.version.loader.ModLoaders.adapters) {
                            FilterChip(
                                selected = state.loader == loader,
                                onClick = { vm.selectLoader(loader) },
                                enabled = !state.versionBusy,
                                leadingIcon = { VersionIcon(loader?.displayName, 20.dp) },
                                label = { Text(loader?.displayName ?: stringResource(R.string.vanilla)) }
                            )
                        }
                        if (state.loader != null) Column { LoaderBuildPicker(state, vm) }
                    }
                    OutlinedTextField(
                        value = state.instanceName,
                        onValueChange = vm::setInstanceName,
                        label = { Text(stringResource(R.string.instance_name)) },
                        singleLine = true,
                        enabled = !state.versionBusy,
                        isError = snapshotReady && nameError != null,
                        supportingText = if (nameError != null) ({ Text(stringResource(nameError)) }) else null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (!state.versionBusy && state.versions.isEmpty() && state.task == VersionInstallTaskState.Idle) {
                Text(stringResource(R.string.no_versions_hint))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (latest != null) TextButton(onClick = { vm.reopenModal(latest.id) }) { Text(stringResource(R.string.task_log)) }
            if (state.log.isNotEmpty()) TextButton(onClick = {
                showLog = true
            }) { Text(stringResource(R.string.version_lookup_log)) }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onInstall,
                enabled = state.canInstall && nameError == null,
                modifier = Modifier
                    .widthIn(min = 168.dp)
                    .heightIn(min = 48.dp)
            ) { Text(if (storageAccess) stringResource(R.string.install_this_version) else stringResource(R.string.grant_file_access)) }
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.select_minecraft_version), style = MaterialTheme.typography.titleMedium) },
        text = {
            val index =
                state.versions.indexOfFirst { it.id == state.installTarget?.id }.coerceAtLeast(0)
            LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = index)) {
                items(state.versions, key = { it.id.orEmpty() }) { version ->
                    val selected = state.installTarget?.id == version.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected, enabled = !state.versionBusy,
                                role = Role.RadioButton
                            ) {
                                vm.selectInstallTarget(version)
                                choosing = false
                            }
                            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(version.id.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } }
    )
    if (showLog) AlertDialog(
        onDismissRequest = { showLog = false },
        title = { Text(stringResource(R.string.version_lookup_log), style = MaterialTheme.typography.titleMedium) },
        text = {
            LazyColumn {
                items(state.log) {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { showLog = false }) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
private fun LoaderBuildPicker(state: VersionInstallUiState, vm: VersionInstallViewModel) {
    when (val catalogue = state.loaderCatalogue) {
        LoaderCatalogue.Loading -> {
            Text(stringResource(R.string.loading_versions, state.loader?.displayName.orEmpty()))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        is LoaderCatalogue.Failed -> {
            Text(
                stringResource(R.string.failed_to_load_versions, state.loader?.displayName.orEmpty(), catalogue.message),
                color = MaterialTheme.colorScheme.error
            )
            TextButton(onClick = vm::refreshLoader, enabled = !state.versionBusy) { Text(stringResource(R.string.retry)) }
        }

        is LoaderCatalogue.Available -> if (catalogue.builds.isEmpty()) {
            Text(stringResource(R.string.no_loader_for_this_minecraft_version, state.loader?.displayName.orEmpty()))
            TextButton(
                onClick = vm::refreshLoader,
                enabled = !state.versionBusy
            ) { Text(stringResource(R.string.refresh_loaders)) }
        } else {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }, enabled = !state.versionBusy) {
                    Text("${state.loader?.displayName} ${state.loaderBuild?.version.orEmpty()}")
                    Icon(painterResource(R.drawable.ic_down), null)
                }
                DropdownMenu(
                    expanded = expanded, onDismissRequest = { expanded = false },
                    modifier = Modifier.heightIn(max = 240.dp)
                ) {
                    catalogue.builds.forEach { build ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.loader_version, build.version, if (build.stable) stringResource(R.string.stable) else stringResource(R.string.preview))) },
                            onClick = { vm.selectLoaderBuild(build); expanded = false })
                    }
                }
            }
        }

        null -> Unit
    }
}

@Composable
internal fun VersionInstallStatus(
    state: VersionInstallUiState,
    onCancel: () -> Unit,
    onOpenTasks: () -> Unit,
    onContinueOnMetered: () -> Unit = {},
) {
    when (val task = state.task) {
        VersionInstallTaskState.LoadingVersions -> {
            Text(stringResource(R.string.loading_version_manifest), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        is VersionInstallTaskState.Installing -> {
            Text(task.description, style = MaterialTheme.typography.bodySmall)
            val fraction = task.fraction
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (!task.pausedForMetered) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Text(stringResource(R.string.background_progress_hint), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (task.pausedForMetered) {
                    TextButton(onClick = onContinueOnMetered) { Text(stringResource(R.string.continue_on_metered)) }
                }
                TextButton(onClick = onOpenTasks) { Text(stringResource(R.string.view_background_tasks)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel_task)) }
            }
        }

        is VersionInstallTaskState.Failed -> Text(
            task.message, color = MaterialTheme.colorScheme.error,
            maxLines = 2, style = MaterialTheme.typography.bodySmall
        )

        VersionInstallTaskState.Idle -> Unit
    }
    state.downloadMessage?.let {
        Text(
            it,
            maxLines = 2,
            style = MaterialTheme.typography.bodySmall
        )
    }
}
