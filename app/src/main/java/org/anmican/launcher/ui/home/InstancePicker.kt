/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.anmican.launcher.ui.SceneDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import org.anmican.launcher.R
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.versions.VersionIcon
import org.anmican.launcher.version.InstalledInstance

@Composable
internal fun InstalledInstance.subtitle(): String {
    val loader = loaderName?.let { "$it ${loaderVersion.orEmpty()}".trim() } ?: stringResource(R.string.vanilla)
    return stringResource(R.string.minecraft_version, minecraftVersion ?: stringResource(R.string.unknown), loader)
}

@Composable
internal fun InstancePicker(
    state: LauncherUiState, storageAccess: Boolean, dismiss: () -> Unit,
    select: (String) -> Unit, manage: () -> Unit, install: () -> Unit
) {
    val versions = state.installedVersions
    val current = state.launchVersionId
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth(.94f)
                .padding(vertical = 8.dp),
            shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerLow
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.select_game_version),
                    Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.titleMedium
                )
                LazyColumn(
                    Modifier
                        .weight(1f, fill = false)
                        .selectableGroup(),
                    state = rememberLazyListState(versions.indexOfFirst { it.id == current }
                        .coerceAtLeast(0)),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!storageAccess || versions.isEmpty()) item {
                        Text(
                            when {
                                !storageAccess -> stringResource(R.string.grant_access_to_the_game_directory)
                                state.scanningInstalled -> stringResource(R.string.scanning_versions)
                                else -> stringResource(R.string.no_versions_installed)
                            }, Modifier.padding(8.dp)
                        )
                    } else items(versions, key = { it.id }) { version ->
                        val selected = current == version.id
                        val enabled = version.launchable && !state.busy && !state.scanningInstalled
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) colors.primaryContainer else colors.surface
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected,
                                        enabled = enabled,
                                        role = Role.RadioButton
                                    ) {
                                        if (!selected) select(version.id)
                                        dismiss()
                                    }
                                    .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                VersionIcon(
                                    version.loaderName
                                        ?: if (version.launchable) null else "unknown", 32.dp
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        version.id, style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (version.launchable) version.subtitle() else stringResource(R.string.instance_not_launchable),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (version.launchable) colors.onSurfaceVariant else colors.error
                                    )
                                }
                                RadioButton(selected, null, enabled = enabled)
                            }
                        }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { dismiss(); manage() }) { Text(stringResource(R.string.manage_versions)) }
                    FilledTonalButton(onClick = { dismiss(); install() }) { Text(stringResource(R.string.install_version)) }
                }
            }
        }
    }
}
