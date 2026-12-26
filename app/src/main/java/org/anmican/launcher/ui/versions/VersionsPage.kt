/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.anmican.launcher.ui.userMessage
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.settings.InstanceSettingsData
import org.anmican.launcher.ui.LauncherUiState
import org.anmican.launcher.ui.LauncherViewModel
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.PageHeader
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.RefreshIconButton
import org.anmican.launcher.ui.SceneAlertDialog
import org.anmican.launcher.ui.Skeleton
import org.anmican.launcher.ui.UiSection
import org.anmican.launcher.ui.home.subtitle
import org.anmican.launcher.ui.landscape.Landscape
import org.anmican.launcher.ui.landscape.LocalOpenLandscapeEditor
import org.anmican.launcher.ui.landscape.rememberLandscapeImage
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
    state: LauncherUiState,
    vm: LauncherViewModel,
    installationVm: VersionInstallViewModel,
    initialSelectedId: String? = null,
) {
    val navigator = LocalNavigator.current
    val installation by installationVm.state.collectAsState()
    val edit = LocalOpenLandscapeEditor.current
    val haptics = LocalHapticFeedback.current
    val repairOrigin = rememberTaskOrigin()
    val onInstall = { navigator.open(VersionRoute.Install) }
    val query = rememberTextFieldState()
    val visible = if (state.installedVersions.size <= 3) {
        state.installedVersions
    } else {
        state.installedVersions.filter { it.id.contains(query.text.trim(), ignoreCase = true) }
    }

    var focusedId by rememberSaveable(initialSelectedId) {
        mutableStateOf(initialSelectedId ?: state.launchVersionId ?: state.installedVersions.firstOrNull()?.id)
    }
    val selectedVersion = state.installedVersions.firstOrNull { it.id == focusedId }
        ?: state.installedVersions.firstOrNull { it.id == state.launchVersionId }
        ?: state.installedVersions.firstOrNull()

    var showRename by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var editedName by rememberSaveable { mutableStateOf("") }
    val activeTarget = selectedVersion
    val activeName = activeTarget?.id.orEmpty()
    val nameError = GameInstance.validateName(editedName)?.messageRes()
        ?: R.string.name_already_in_use.takeIf {
            editedName != activeName && state.versionDirectory.isNameOccupied(editedName)
        }
    val dialogCanModify = activeTarget != null &&
        !state.busy && !installation.isBusy(activeName) && !state.scanningInstalled

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageHeader(true, 224) { roomy ->
            val enabled = !state.busy && !state.scanningInstalled
            ImportPackButton(
                directory = state.versionDirectory,
                snapshotReady = state.installedVersionsReady,
                enabled = enabled,
            )
            if (roomy) {
                androidx.compose.material3.Button(onClick = onInstall, enabled = enabled) {
                    Text(stringResource(R.string.install_game))
                }
            } else {
                FilledTonalIconButton(onClick = onInstall, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.install_game))
                }
            }
            RefreshIconButton(
                refreshing = state.scanningInstalled,
                onClick = vm::refreshInstalledVersions,
                contentDescription = stringResource(R.string.refresh_local_versions),
                enabled = enabled,
            )
            if (roomy) {
                if (state.installedVersions.size > 3) {
                    BasicTextField(
                        state = query,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorator = { field ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.text.isEmpty()) {
                                    Text(
                                        stringResource(R.string.version_count, visible.size) +
                                            "  ·  " + stringResource(R.string.instance_name),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                field()
                            }
                        },
                    )
                } else if (state.installedVersionsReady) {
                    Text(
                        stringResource(R.string.version_count, state.installedVersions.size),
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return@Column
        }
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(0.40f)
                    .fillMaxHeight()
                    .selectableGroup(),
                contentPadding = PaddingValues(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.installedVersionsReady) {
                    items(4) {
                        Skeleton(
                            Modifier
                                .fillMaxWidth()
                                .height(68.dp),
                            shape = RoundedCornerShape(14.dp),
                        )
                    }
                }
                items(visible, key = { it.id }) { version ->
                    val isFocused = selectedVersion?.id == version.id
                    val isActive = state.launchVersionId == version.id
                    val canSelect = version.launchable && !state.busy && !state.scanningInstalled &&
                        !installation.isBusy(version.id)
                    VersionListCard(
                        version = version,
                        focused = isFocused,
                        active = isActive,
                        onClick = {
                            if (!isFocused) {
                                focusedId = version.id
                            } else if (!isActive && canSelect) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.selectInstalled(version.id)
                            }
                        },
                    )
                }
            }
            AnimatedContent(
                targetState = selectedVersion?.id,
                modifier = Modifier
                    .weight(0.60f)
                    .fillMaxHeight(),
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(initialScale = 0.97f, animationSpec = tween(180))) togetherWith
                        fadeOut(tween(120))
                },
                label = "version-detail",
            ) { targetId ->
                val target = state.installedVersions.firstOrNull { it.id == targetId }
                if (target == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (!state.installedVersionsReady) {
                            Skeleton(
                                Modifier.fillMaxSize(),
                                shape = RoundedCornerShape(20.dp),
                            )
                        }
                    }
                    return@AnimatedContent
                }
                val name = target.id
                val operating = installation.isBusy(name)
                val canModify = !state.busy && !operating && !state.scanningInstalled
                val editLabel = stringResource(R.string.landscape_edit)
                val issue = target.configurationError?.userMessage(R.string.cannot_read_version_json) ?: target.unsupportedReason
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .combinedClickable(
                                enabled = canModify && edit != null,
                                onClickLabel = null,
                                onClick = {},
                                onLongClickLabel = editLabel,
                                hapticFeedbackEnabled = false,
                                onLongClick = if (canModify && edit != null) ({
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val _ = edit(target)
                                }) else null,
                            ),
                    ) {
                        Landscape(
                            target.id,
                            rememberLandscapeImage(target),
                            Modifier.fillMaxSize(),
                        )
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0.10f),
                                        0.45f to Color.Black.copy(alpha = 0.20f),
                                        1f to Color.Black.copy(alpha = 0.68f),
                                    ),
                                ),
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp),
                        ) {
                            Surface(
                                onClick = { more = true },
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.36f),
                                contentColor = Color.White,
                                modifier = Modifier
                                    .size(36.dp)
                                    .taskOrigin(repairOrigin),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painterResource(R.drawable.ic_more_vert),
                                        contentDescription = stringResource(R.string.more_actions),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                if (edit != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.landscape_edit)) },
                                        enabled = canModify,
                                        onClick = {
                                            more = false
                                            val _ = edit(target)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.repair_version)) },
                                    enabled = !state.busy && !installation.versionBusy && target.minecraftVersion != null,
                                    onClick = {
                                        more = false
                                        repairOrigin.capture()
                                        if (vm.repairVersion(name)) navigator.dismissForTask()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.rename_version_action)) },
                                    enabled = canModify,
                                    onClick = {
                                        more = false
                                        editedName = name
                                        showRename = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.delete_version),
                                            color = colors.error,
                                        )
                                    },
                                    enabled = canModify,
                                    onClick = {
                                        more = false
                                        showDelete = true
                                    },
                                )
                            }
                        }
                        Text(
                            target.id,
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 18.dp, end = 18.dp, bottom = 14.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = canModify) {
                                    editedName = name
                                    showRename = true
                                },
                        )
                    }
                    if (issue != null) {
                        Text(
                            issue,
                            color = colors.error,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    Row(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        VersionTile(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            icon = R.drawable.ic_tune,
                            label = R.string.launch_settings,
                            enabled = canModify,
                            onClick = { navigator.open(VersionRoute.LaunchSettings(name)) },
                        )
                        if (target.loader != null) {
                            VersionTile(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                icon = R.drawable.ic_layers,
                                label = R.string.manage_mods,
                                enabled = canModify,
                                onClick = { navigator.open(VersionRoute.Mods(name)) },
                            )
                        }
                    }
                    Surface(
                        onClick = { showExport = true },
                        enabled = canModify && target.minecraftVersion != null,
                        shape = MaterialTheme.shapes.large,
                        color = colors.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp),
                    ) {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_download_mod),
                                contentDescription = null,
                                tint = colors.primary,
                            )
                            Text(
                                stringResource(R.string.pack_export),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                painterResource(R.drawable.ic_next),
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRename && activeTarget != null) {
        SceneAlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(stringResource(R.string.rename_version)) },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text(stringResource(R.string.version_name)) },
                    singleLine = true,
                    enabled = dialogCanModify,
                    isError = nameError != null,
                    supportingText = { Text(stringResource(nameError ?: R.string.version_name_hint)) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = dialogCanModify && editedName != activeName && nameError == null,
                    onClick = {
                        vm.renameVersion(activeTarget, editedName) { renamed ->
                            showRename = false
                            focusedId = renamed
                        }
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (showDelete && activeTarget != null) {
        SceneAlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.confirm_version_deletion)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.delete_version_warning, activeName))
                    Text(
                        activeTarget.directory.toString(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = dialogCanModify,
                    onClick = {
                        showDelete = false
                        val deletedId = activeTarget.id
                        vm.deleteVersion(activeTarget) {
                            if (initialSelectedId != null && deletedId == initialSelectedId) {
                                navigator.popIfCurrent(VersionRoute.Manage(initialSelectedId))
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (showExport && activeTarget != null) {
        ExportPackDialog(activeTarget) { showExport = false }
    }
}

@Composable
private fun VersionTile(
    modifier: Modifier,
    icon: Int,
    label: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp),
            )
            Text(
                stringResource(label),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VersionListCard(
    version: GameInstance,
    focused: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        border = if (focused) {
            BorderStroke(2.dp, colors.primary)
        } else {
            BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(
                selected = focused,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Box(Modifier.fillMaxSize()) {
            Landscape(
                version.id,
                rememberLandscapeImage(version),
                Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 0.72f),
                            0.65f to Color.Black.copy(alpha = 0.45f),
                            1f to Color.Black.copy(alpha = 0.26f),
                        ),
                    ),
            )
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                VersionIcon(
                    version.loaderName ?: if (version.launchable) null else "unknown",
                    28.dp,
                )
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        version.id,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        version.subtitle(),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (active) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = stringResource(R.string.selected_version),
                        tint = colors.onPrimary,
                        modifier = Modifier.size(22.dp).background(colors.primary, CircleShape).padding(3.dp),
                    )
                } else if (!version.launchable) {
                    Icon(
                        painterResource(R.drawable.ic_warning),
                        contentDescription = null,
                        tint = colors.errorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun InstanceSettingsPanel(
    instance: GameInstance,
    enabled: Boolean,
) {
    val navigator = LocalNavigator.current
    val app = LocalContext.current.applicationContext as AnmicanApplication
    val scope = rememberCoroutineScope()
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
    var showGameBridgeInfo by rememberSaveable(instance.id) { mutableStateOf(false) }
    Panel {
        InstanceSwitch(
            label = stringResource(R.string.check_for_vanilla_updates_automatically),
            checked = options?.autoCheckVanillaUpdates,
            enabled = enabled,
            onChange = { next -> save(rescan = true) { it.copy(autoCheckVanillaUpdates = next) } },
        )
        InstanceSwitch(
            label = stringResource(R.string.touch_passthrough),
            checked = options?.touchPassthrough,
            enabled = enabled,
            onChange = { next -> save { it.copy(touchPassthrough = next) } },
            onInfo = { showTouchPassthroughInfo = true },
        )
        InstanceSwitch(
            label = stringResource(R.string.game_bridge),
            checked = options?.gameBridgeEnabled,
            enabled = enabled,
            onChange = { next -> save { it.copy(gameBridgeEnabled = next) } },
            onInfo = { showGameBridgeInfo = true },
        )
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
                                VersionRoute.ModDetail(instance.id, ModDetailSource.Online(TOUCH_CONTROLLER_ID)),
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
    if (showGameBridgeInfo) {
        SceneAlertDialog(
            onDismissRequest = { showGameBridgeInfo = false },
            title = { Text(stringResource(R.string.game_bridge)) },
            text = { Text(stringResource(R.string.game_bridge_hint)) },
            confirmButton = {
                TextButton(onClick = { showGameBridgeInfo = false }) {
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
