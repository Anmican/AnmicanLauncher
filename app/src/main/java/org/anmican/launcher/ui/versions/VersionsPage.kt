/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.R
import org.anmican.launcher.settings.InstanceSettingsData
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.LauncherViewModel
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.RefreshIconButton
import org.anmican.launcher.ui.Skeleton
import org.anmican.launcher.ui.SceneAlertDialog
import org.anmican.launcher.ui.UiSection
import org.anmican.launcher.ui.home.subtitle
import org.anmican.launcher.ui.tasks.rememberTaskOrigin
import org.anmican.launcher.ui.tasks.taskOrigin
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.messageRes

private const val TOUCH_CONTROLLER_ID = "U7KwGAnT"

// Reserve room for controls and padding, then scale the title space with the font.
internal fun versionColumns(widthDp: Float, fontScale: Float): Int =
    if (widthDp >= 2 * (104 + 208 * fontScale.coerceAtLeast(1f)) + 10) 2 else 1

@Composable
internal fun VersionsPage(
    state: LauncherUiState, vm: LauncherViewModel,
) {
    val navigator = LocalNavigator.current
    val onInstall = { navigator.open(VersionRoute.Install) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        org.anmican.launcher.ui.PageHeader(true, 104) { roomy ->
            val enabled = !state.busy && !state.scanningInstalled
            if (roomy) Button(onClick = onInstall, enabled = enabled) { Text(stringResource(R.string.install_version)) }
            else FilledTonalIconButton(onClick = onInstall, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.install_version))
            }
            RefreshIconButton(
                refreshing = state.scanningInstalled,
                onClick = vm::refreshInstalledVersions,
                contentDescription = stringResource(R.string.refresh_local_versions),
                enabled = enabled,
            )
            if (roomy) {
                if (state.installedVersionsReady) {
                    Text(
                        stringResource(R.string.version_count, state.installedVersions.size),
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Skeleton(Modifier.width(56.dp).height(12.dp))
                }
            }
        }
        if (state.installedVersionsReady && state.installedVersions.isEmpty()) {
            UiSection(stringResource(R.string.no_game_versions_yet), stringResource(R.string.first_install_hint)) {
                Text(
                    stringResource(R.string.version_isolation_hint),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val fontScale = LocalDensity.current.fontScale
            val columns = versionColumns(maxWidth.value, fontScale)
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.selectableGroup(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!state.installedVersionsReady) {
                    items(columns) {
                        Skeleton(
                            Modifier.fillMaxWidth().height(68.dp + 20.dp * fontScale),
                            shape = MaterialTheme.shapes.medium,
                        )
                    }
                }
                items(state.installedVersions, key = { it.id }) { version ->
                    val selected = state.launchVersionId == version.id
                    val colors = MaterialTheme.colorScheme
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(
                                selected, role = Role.RadioButton,
                                enabled = !state.busy && version.launchable
                            ) { vm.selectInstalled(version.id) }) {
                        Column(
                            Modifier.padding(
                                start = 16.dp,
                                end = 12.dp,
                                top = 6.dp,
                                bottom = 14.dp
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                VersionIcon(
                                    version.loaderName
                                        ?: if (version.launchable) null else "unknown", 32.dp
                                )
                                Text(
                                    version.id,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (selected) Icon(
                                    painterResource(R.drawable.ic_check), stringResource(R.string.selected_version),
                                    Modifier.size(18.dp), tint = colors.primary
                                )
                                IconButton(
                                    onClick = { navigator.open(VersionRoute.Manage(version.id)) },
                                    enabled = !state.busy
                                ) {
                                    Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.manage_version, version.id))
                                }
                            }
                            Text(
                                version.subtitle(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                            (version.configurationError ?: version.unsupportedReason)?.let {
                                Text(
                                    it,
                                    color = colors.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ManageVersionPage(
    state: LauncherUiState,
    vm: LauncherViewModel,
    versionId: String,
    installationVm: VersionInstallViewModel,
) {
    val navigator = LocalNavigator.current
    val installation by installationVm.state.collectAsState()
    var name by rememberSaveable(versionId) { mutableStateOf(versionId) }
    val version = state.installedVersions.firstOrNull { it.id == name }
    var showRename by rememberSaveable(name) { mutableStateOf(false) }
    var showDelete by rememberSaveable(name) { mutableStateOf(false) }
    var showExport by rememberSaveable(name) { mutableStateOf(false) }
    var editedName by rememberSaveable(name) { mutableStateOf(name) }
    val nameError = GameInstance.validateName(editedName)?.messageRes()
        ?: R.string.name_already_in_use.takeIf {
            editedName != name && state.versionDirectory.isNameOccupied(
                editedName
            )
        }
    val operating = installation.isBusy(name)
    val canModify = !state.busy && !operating && !state.scanningInstalled && version != null
    org.anmican.launcher.ui.InstancePage(stringResource(R.string.manage_versions), name, rememberScrollState(), summary = {
        Panel {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VersionIcon(version?.loaderName, 36.dp)
                Column {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    version?.let {
                        Text(it.subtitle(), style = MaterialTheme.typography.bodyMedium)
                        (it.configurationError ?: it.unsupportedReason)?.let { problem ->
                            Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(
                    version?.directory?.toString().orEmpty(),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }) {
        if (version != null) {
            key(version) { InstanceSettingsPanel(version, canModify) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ManageAction(
                stringResource(R.string.launch_settings),
                R.drawable.ic_tune,
                canModify,
                first = true,
                click = { navigator.open(VersionRoute.LaunchSettings(name)) }
            )
            if (version?.loader != null) {
                ManageAction(stringResource(R.string.manage_mods), R.drawable.ic_layers, canModify) {
                    navigator.open(VersionRoute.Mods(name))
                }
            }
            ManageAction(
                stringResource(R.string.pack_export),
                R.drawable.ic_download_mod,
                canModify && version.minecraftVersion != null,
            ) { showExport = true }
            val repairOrigin = rememberTaskOrigin()
            ManageAction(
                stringResource(R.string.repair_version), R.drawable.ic_refresh,
                !state.busy && !installation.versionBusy && version?.minecraftVersion != null,
                modifier = Modifier.taskOrigin(repairOrigin),
            ) {
                repairOrigin.capture()
                if (vm.repairVersion(name)) navigator.dismissForTask()
            }
            ManageAction(stringResource(R.string.rename_version_action), R.drawable.ic_edit, canModify, last = true) {
                editedName = name
                showRename = true
            }
        }
        ManageAction(
            stringResource(R.string.delete_version),
            R.drawable.ic_delete,
            canModify,
            first = true,
            last = true,
            danger = true
        ) { showDelete = true }
    }
    if (showRename) {
        SceneAlertDialog(
            onDismissRequest = { showRename = false }, title = { Text(stringResource(R.string.rename_version)) },
            text = {
                OutlinedTextField(
                    value = editedName, onValueChange = { editedName = it },
                    label = { Text(stringResource(R.string.version_name)) }, singleLine = true, enabled = canModify,
                    isError = nameError != null,
                    supportingText = { Text(stringResource(nameError ?: R.string.version_name_hint)) })
            },
            confirmButton = {
                TextButton(
                    enabled = canModify && editedName != name && nameError == null,
                    onClick = {
                        vm.renameVersion(checkNotNull(version), editedName) { renamed ->
                            showRename = false
                            name = renamed
                        }
                    }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showDelete) {
        SceneAlertDialog(
            onDismissRequest = { showDelete = false }, title = { Text(stringResource(R.string.confirm_version_deletion)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.delete_version_warning, name))
                    Text(
                        version?.directory?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canModify,
                    onClick = {
                        showDelete = false
                        vm.deleteVersion(checkNotNull(version)) {
                            navigator.popIfCurrent(VersionRoute.Manage(versionId))
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text(stringResource(R.string.cancel)) } })
    }
    if (showExport && version != null) {
        ExportPackDialog(version) { showExport = false }
    }
}

@Composable
private fun InstanceSettingsPanel(
    instance: GameInstance,
    enabled: Boolean,
) {
    val navigator = LocalNavigator.current
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as org.anmican.launcher.AnmicanApplication
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun save(rescan: Boolean = false, change: (InstanceSettingsData) -> InstanceSettingsData) {
        scope.launch {
            try {
                instance.settings.updateData { change(it) }
                if (rescan) app.versionInstaller.requestUpdateScan()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.widget.Toast.makeText(app, error.message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val setting by produceState<Result<InstanceSettingsData>?>(null, instance) {
        try {
            instance.settings.data.collect { value = Result.success(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            value = Result.failure(error)
        }
    }
    val options = setting?.getOrNull()
    var showTouchPassthroughInfo by rememberSaveable(instance.id) { mutableStateOf(false) }
    Panel {
        InstanceSwitch(
            stringResource(R.string.check_for_vanilla_updates_automatically),
            options?.autoCheckVanillaUpdates, enabled,
            { enabled -> save(rescan = true) { it.copy(autoCheckVanillaUpdates = enabled) } },
        )
        InstanceSwitch(
            label = stringResource(R.string.touch_passthrough),
            checked = options?.touchPassthrough,
            enabled = enabled,
            onChange = { enabled -> save { it.copy(touchPassthrough = enabled) } },
            onInfo = { showTouchPassthroughInfo = true },
        )
        InstanceSwitch(
            stringResource(R.string.game_bridge),
            options?.gameBridgeEnabled, enabled,
            { enabled -> save { it.copy(gameBridgeEnabled = enabled) } },
        )
        Text(stringResource(R.string.game_bridge_hint), style = MaterialTheme.typography.bodySmall)
        if (setting?.isFailure == true) {
            Text(
                stringResource(R.string.cannot_read_instance_settings),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (showTouchPassthroughInfo) {
        SceneAlertDialog(
            onDismissRequest = { showTouchPassthroughInfo = false },
            title = { Text(stringResource(R.string.touch_passthrough)) },
            text = { Text(stringResource(R.string.touch_passthrough_hint)) },
            dismissButton = if (instance.loader != null) {
                {
                    TextButton(
                        enabled = enabled,
                        onClick = {
                            showTouchPassthroughInfo = false
                            navigator.open(
                                VersionRoute.ModDetail(instance.id, ModDetailSource.Online(TOUCH_CONTROLLER_ID))
                            )
                        },
                    ) { Text(stringResource(R.string.touch_controller_details)) }
                }
            } else null,
            confirmButton = {
                TextButton(onClick = { showTouchPassthroughInfo = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

@Composable
private fun InstanceSwitch(
    label: String,
    checked: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    onInfo: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall)
            if (onInfo != null) {
                IconButton(onClick = onInfo, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_info),
                        contentDescription = stringResource(R.string.details),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Switch(
            checked = checked == true,
            onCheckedChange = onChange,
            enabled = enabled && checked != null,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun ManageAction(
    label: String, icon: Int, enabled: Boolean, first: Boolean = false,
    last: Boolean = false, danger: Boolean = false, modifier: Modifier = Modifier, click: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val top = if (first) 20.dp else 6.dp
    val bottom = if (last) 20.dp else 6.dp
    Surface(
        onClick = click, enabled = enabled, modifier = modifier,
        shape = RoundedCornerShape(top, top, bottom, bottom),
        color = colors.surfaceContainerLow,
        contentColor = if (!enabled) colors.outline else if (danger) colors.error else colors.onSurface
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(painterResource(icon), null)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(R.drawable.ic_next), null)
        }
    }
}
