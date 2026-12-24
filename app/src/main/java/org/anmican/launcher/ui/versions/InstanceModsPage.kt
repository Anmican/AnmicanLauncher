/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.PageHeader
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.RefreshIconButton
import org.anmican.launcher.ui.SceneAlertDialog
import org.anmican.launcher.ui.home.subtitle
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.mods.InstalledMod
import org.anmican.launcher.version.mods.InstanceMods
import org.anmican.launcher.version.mods.LocalMod
import org.anmican.launcher.version.mods.ModGroup

@Composable
internal fun InstanceModsPage(
    instance: GameInstance,
    manager: InstanceMods,
) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val groups by manager.groups.collectAsState()
    var loadError by remember(manager) { mutableStateOf<String?>(null) }
    var importing by remember(manager) { mutableStateOf(false) }
    val actionMutex = remember(manager) { Mutex() }
    var removing by remember(manager) { mutableStateOf<InstalledMod?>(null) }

    fun runAction(showImportProgress: Boolean = false, action: suspend () -> Unit) {
        scope.launch {
            actionMutex.withLock {
                if (showImportProgress) importing = true
                try {
                    action()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Toast.makeText(
                        context,
                        failure.message ?: appString(R.string.mod_operation_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                } finally {
                    if (showImportProgress) importing = false
                }
            }
        }
    }

    var refresh by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(manager, refresh) {
        loadError = null
        refreshing = true
        try {
            manager.refreshGroups()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            loadError = failure.message ?: appString(R.string.mod_list_read_failed)
        } finally {
            refreshing = false
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { runAction(showImportProgress = true) { manager.importJar(it) } }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PageHeader(true, 160) { roomy ->
            Text(stringResource(R.string.manage_mods), style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                if (roomy) "·  ${instance.id}  ·  ${instance.subtitle()}" else instance.id,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            RefreshIconButton(
                refreshing = refreshing,
                onClick = { refresh++ },
                contentDescription = stringResource(R.string.mod_refresh),
                enabled = !importing && !refreshing,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val padding = PaddingValues(horizontal = 14.dp)
            if (instance.loaderName != null && instance.minecraftVersion != null) {
                Button(
                    onClick = { navigator.open(VersionRoute.ModDownloads(instance.id)) },
                    contentPadding = padding,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1BD96A),
                        contentColor = Color(0xFF072A18),
                    ),
                ) {
                    Icon(painterResource(R.drawable.ic_download_mod), null, Modifier.size(18.dp))
                    Text("  ${stringResource(R.string.mod_download_modrinth)}")
                }
            }
            OutlinedButton(
                onClick = { picker.launch(arrayOf("*/*")) },
                enabled = !importing,
                contentPadding = padding,
            ) {
                Icon(painterResource(R.drawable.ic_import), null, Modifier.size(18.dp))
                Text("  ${stringResource(R.string.mod_import_local)}")
            }
        }
        if (instance.loaderName == null || instance.minecraftVersion == null) {
            Text(stringResource(R.string.mod_requires_loader_hint), style = MaterialTheme.typography.bodySmall)
        }
        ModPageStatus(stringResource(R.string.mod_importing).takeIf { importing }, loadError)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            if (groups?.isEmpty() == true) {
                item { Text(stringResource(R.string.mod_folder_empty)) }
            }
            items(groups.orEmpty(), key = { it.key }) { group ->
                if (group.mods.size == 1) {
                    val mod = group.mods.single()
                    SingleModCard(
                        mod = mod,
                        manager = manager,
                        enabled = !importing,
                        onOpen = {
                            navigator.open(VersionRoute.ModDetail(instance.id, ModDetailSource.Local(mod.filename)))
                        },
                        onToggle = { checked ->
                            runAction { manager.setEnabled(mod.file, checked) }
                        },
                        onDelete = { removing = mod },
                    )
                } else {
                    MultiVersionModCard(
                        group = group,
                        manager = manager,
                        enabled = !importing,
                        onOpen = { mod ->
                            navigator.open(VersionRoute.ModDetail(instance.id, ModDetailSource.Local(mod.filename)))
                        },
                        onToggleGroup = { checked ->
                            val peers = group.mods.map { it.file }
                            runAction {
                                if (checked) manager.enableOnly(group.primary.file, peers)
                                else manager.disableGroup(peers)
                            }
                        },
                        onSelectVersion = { mod ->
                            val peers = group.mods.map { it.file }
                            runAction { manager.enableOnly(mod.file, peers) }
                        },
                        onDelete = { removing = it },
                    )
                }
            }
        }
    }

    removing?.let { mod ->
        SceneAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.mod_delete_title)) },
            text = { Text(stringResource(R.string.mod_delete_message, instance.id, mod.jarName)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    runAction { manager.remove(mod.file) }
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SingleModCard(
    mod: InstalledMod,
    manager: InstanceMods,
    enabled: Boolean,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val openLabel = stringResource(R.string.mod_open_details)
    val subtitle = listOfNotNull(
        mod.metadata.version?.takeIf { it.isNotBlank() },
        mod.jarName.takeIf { it != mod.displayName },
    ).joinToString(" · ")
    Panel(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClickLabel = openLabel, onClick = onOpen),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ModIcon(mod.displayName, local = { manager.icon(mod.file) }, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    mod.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = mod.enabled,
                enabled = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = mod.displayName },
            )
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.mod_delete_label, mod.jarName))
            }
        }
    }
}

@Composable
private fun MultiVersionModCard(
    group: ModGroup,
    manager: InstanceMods,
    enabled: Boolean,
    onOpen: (InstalledMod) -> Unit,
    onToggleGroup: (Boolean) -> Unit,
    onSelectVersion: (InstalledMod) -> Unit,
    onDelete: (InstalledMod) -> Unit,
) {
    val anyEnabled = group.enabledMods.isNotEmpty()
    val versionCount = stringResource(R.string.mod_version_count, group.mods.size)
    val openLabel = stringResource(R.string.mod_open_details)
    val primary = group.primary
    val headerSubtitle = when {
        group.hasConflict -> stringResource(R.string.mod_multi_version_conflict)
        anyEnabled -> listOfNotNull(primary.metadata.version, versionCount).joinToString(" · ")
        else -> versionCount
    }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ModIcon(group.displayName, local = { manager.icon(primary.file) }, size = 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        group.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        headerSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (group.hasConflict) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = anyEnabled,
                    enabled = enabled,
                    onCheckedChange = onToggleGroup,
                    modifier = Modifier.semantics { contentDescription = group.displayName },
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            group.mods.forEach { mod ->
                val label = listOfNotNull(
                    mod.metadata.version?.takeIf { it.isNotBlank() },
                    mod.jarName,
                ).joinToString(" · ")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable(enabled = enabled, onClickLabel = openLabel) { onOpen(mod) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RadioButton(
                        selected = mod.enabled,
                        enabled = enabled,
                        onClick = { onSelectVersion(mod) },
                    )
                    Text(
                        label,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (mod.enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { onDelete(mod) }, enabled = enabled) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            stringResource(R.string.mod_delete_label, mod.jarName),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
