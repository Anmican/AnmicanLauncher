/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.settings.SettingsRoute
import org.anmican.launcher.ui.SceneAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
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
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.InstallTaskLog
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.VersionInstallTaskState
import org.anmican.launcher.version.loader.ModLoaders
import org.anmican.launcher.version.messageRes

@Composable
internal fun InstallVersionPage(
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
    vm: VersionInstallViewModel = viewModel(),
) {
    val navigator = LocalNavigator.current
    val state by vm.state.collectAsState()
    val nameError = when {
        !snapshotReady -> R.string.reading_existing_version_names
        else -> GameInstance.validateName(state.instanceName)?.messageRes()
            ?: R.string.name_already_in_use.takeIf { directory.isNameOccupied(state.instanceName) }
    }
    val tasks by vm.tasks.collectAsState()
    val latest = tasks.lastOrNull { it.details is InstallTaskLog }
    var showLog by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Allow narrow split-screen windows to pan without squeezing the columns.
        val contentWidth = maxOf(maxWidth, 540.dp)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).width(contentWidth).fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InstallPane(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InstallHeading(1, stringResource(R.string.install_game_step), Modifier.weight(1f))
                    FilledTonalIconButton(onClick = vm::refreshVersions, enabled = !state.versionBusy) {
                        Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.refresh_versions))
                    }
                }
                if (state.versions.isNotEmpty()) {
                    GameVersionPicker(state, vm)
                } else if (!state.versionBusy && state.task == VersionInstallTaskState.Idle) {
                    Text(stringResource(R.string.no_versions_hint))
                }
            }
            InstallPane(Modifier.weight(0.95f)) {
                InstallHeading(2, stringResource(R.string.install_loader))
                LoaderPicker(state, vm)
            }
            InstallPane(Modifier.weight(1.1f)) {
                InstallHeading(3, stringResource(R.string.install_summary))
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.installTarget?.let { target ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            VersionIcon(state.loader?.displayName, 26.dp)
                            Column {
                                Text(target.id.orEmpty(), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    listOfNotNull(
                                        state.loader?.displayName ?: stringResource(R.string.vanilla),
                                        state.loaderBuild?.version,
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedTextField(
                            value = state.instanceName,
                            onValueChange = vm::setInstanceName,
                            label = { Text(stringResource(R.string.instance_name)) },
                            singleLine = true,
                            enabled = !state.versionBusy,
                            isError = snapshotReady && nameError != null,
                            supportingText = if (nameError != null) ({ Text(stringResource(nameError)) }) else null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    VersionInstallStatus(state, vm::cancelInstall, vm::continueActiveOnMetered)
                    FlowRow {
                        TextButton(onClick = { navigator.open(SettingsRoute.Downloads) }) { Text(stringResource(R.string.download_source)) }
                        if (latest != null) {
                            TextButton(onClick = { vm.reopenModal(latest.id) }) { Text(stringResource(R.string.task_log)) }
                        }
                        if (state.log.isNotEmpty()) {
                            TextButton(onClick = { showLog = true }) { Text(stringResource(R.string.version_lookup_log)) }
                        }
                    }
                }
                Button(
                    onClick = vm::install,
                    enabled = state.canInstall && nameError == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.install_this_version)) }
            }
        }
    }
    if (showLog) SceneAlertDialog(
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
private fun InstallPane(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxHeight(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
private fun InstallHeading(step: Int, title: String, modifier: Modifier = Modifier) {
    Row(
        modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Text(step.toString(), Modifier.padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge)
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun GameVersionPicker(state: VersionInstallUiState, vm: VersionInstallViewModel) {
    val channels = remember(state.versions) {
        VersionChannel.entries.associateWith { it.versionsIn(state.versions) }
    }
    val target = state.installTarget ?: return
    val channel = VersionChannel.entries.firstOrNull { it.type == target.type } ?: return
    val versions = channels.getValue(channel)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((option, entries) in channels) {
            val title = when (option) {
                VersionChannel.RELEASE -> R.string.install_releases
                VersionChannel.SNAPSHOT -> R.string.install_snapshots
            }
            val active = channel == option
            Surface(
                modifier = Modifier.weight(1f),
                selected = active,
                enabled = entries.isNotEmpty() && !state.versionBusy,
                onClick = { if (!active) vm.selectInstallTarget(entries.first()) },
                shape = RoundedCornerShape(10.dp),
                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    Modifier.heightIn(min = 44.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    key(channel) {
        InstallChoiceList(
            entries = versions,
            selected = target,
            enabled = !state.versionBusy,
            label = { it.id.orEmpty() },
            detail = { it.releaseTime.orEmpty().substringBefore('T') },
            onSelect = vm::selectInstallTarget,
        )
    }
}

@Composable
private fun LoaderPicker(state: VersionInstallUiState, vm: VersionInstallViewModel) {
    val loader = state.loader
    val enabled = !state.versionBusy && state.installTarget != null
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (loader == null || choosing) {
        LazyColumn(Modifier.fillMaxWidth()) {
            items(listOf(null) + ModLoaders.adapters) { option ->
                val selected = loader == option
                Surface(
                    selected = selected,
                    enabled = enabled,
                    onClick = {
                        vm.selectLoader(option)
                        choosing = false
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VersionIcon(option?.displayName, 24.dp)
                        Text(option?.displayName ?: stringResource(R.string.vanilla), Modifier.weight(1f))
                        if (selected) Icon(painterResource(R.drawable.ic_check), null)
                    }
                }
            }
        }
    } else {
        Surface(
            onClick = { choosing = true },
            enabled = enabled,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VersionIcon(loader.displayName, 20.dp)
                Text(loader.displayName, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Icon(painterResource(R.drawable.ic_down), null)
            }
        }
        key(state.installTarget?.id, loader.id) { LoaderBuildPicker(state, vm) }
    }
}

@Composable
private fun <T> InstallChoiceList(
    entries: List<T>,
    selected: T?,
    enabled: Boolean,
    label: (T) -> String,
    detail: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = entries.indexOf(selected).coerceAtLeast(0))
    LazyColumn(Modifier.fillMaxWidth(), state = listState) {
        items(entries) { entry ->
            val checked = selected == entry
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (checked) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(checked, enabled = enabled, role = Role.RadioButton) { onSelect(entry) }
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioButton(selected = checked, onClick = null, enabled = enabled)
                    Column(Modifier.weight(1f)) {
                        Text(label(entry), style = MaterialTheme.typography.titleSmall)
                        Text(
                            detail(entry),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoaderBuildPicker(state: VersionInstallUiState, vm: VersionInstallViewModel) {
    when (val catalogue = state.loaderCatalogue) {
        LoaderCatalogue.Loading -> {
            Text(stringResource(R.string.loading_versions, state.loader?.displayName.orEmpty()))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        is LoaderCatalogue.Failed -> Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.failed_to_load_versions, state.loader?.displayName.orEmpty(), catalogue.message),
                color = MaterialTheme.colorScheme.error
            )
            TextButton(onClick = vm::refreshLoader, enabled = !state.versionBusy) { Text(stringResource(R.string.retry)) }
        }

        is LoaderCatalogue.Available -> if (catalogue.builds.isEmpty()) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.no_loader_for_this_minecraft_version, state.loader?.displayName.orEmpty()))
                TextButton(onClick = vm::refreshLoader, enabled = !state.versionBusy) {
                    Text(stringResource(R.string.refresh_loaders))
                }
            }
        } else {
            InstallChoiceList(
                entries = catalogue.builds,
                selected = state.loaderBuild,
                enabled = !state.versionBusy,
                label = { it.version },
                detail = { stringResource(if (it.stable) R.string.stable else R.string.preview) },
                onSelect = vm::selectLoaderBuild,
            )
        }

        null -> Unit
    }
}

@Composable
internal fun VersionInstallStatus(
    state: VersionInstallUiState,
    onCancel: () -> Unit,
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (task.pausedForMetered) {
                    TextButton(onClick = onContinueOnMetered) { Text(stringResource(R.string.continue_on_metered)) }
                }
                TextButton(onClick = LocalNavigator.current::openTasks) { Text(stringResource(R.string.view_background_tasks)) }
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
